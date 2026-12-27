#!/usr/bin/env python3
"""Build the pinned Xbox Libretro frontend and stage its declared native dependencies."""
from pathlib import Path
import argparse,os,subprocess,re,shutil,json,fcntl,importlib.util
ROOT=Path(__file__).resolve().parents[1]
parser=argparse.ArgumentParser();parser.add_argument('--ndk');parser.add_argument('--configure-only',action='store_true');args=parser.parse_args()
out=ROOT/'build/xemu-configure';out.mkdir(parents=True,exist_ok=True)
lock=(out/'build.lock').open('w');fcntl.flock(lock,fcntl.LOCK_EX)
source_root=ROOT/'third_party/xemu'
view_spec=importlib.util.spec_from_file_location('source_view',Path(__file__).with_name('source-view.py'))
view_module=importlib.util.module_from_spec(view_spec);view_spec.loader.exec_module(view_module)
source=view_module.source_view(source_root,ROOT/'build/native-source/xemu-complete')
if args.ndk and not os.environ.get('PLAY_XEMU_PREFIX'):raise SystemExit('Set PLAY_XEMU_PREFIX for the Android dependency prefix')
prefix=Path(os.environ.get('PLAY_XEMU_PREFIX',os.environ.get('PREFIX','')))
if not prefix.is_dir():raise SystemExit('Set PLAY_XEMU_PREFIX to the documented Android dependency prefix')
env=os.environ.copy();env['PIP_CACHE_DIR']=str(out/'pip-cache')
flags=['--target-list=i386-softmmu','--disable-werror','--disable-rust','--disable-docs','--disable-tools','--disable-guest-agent']
for option in ('gtk','sdl','sdl-image','vnc','spice','curses','virglrenderer','libusb','usb-redir','curl','gnutls','nettle','gcrypt','bzip2','zstd','lzo','libnfs','libiscsi','linux-aio','linux-io-uring','slirp','pa','pipewire','alsa','jack','oss','sndio'):
 flags.append('--disable-'+option)
flags+=['--audio-drv-list=','--extra-cflags=-DXBOX=1 -Wno-error -I'+str(ROOT/'third_party/flycast/core/deps/Vulkan-Headers/include'),'--extra-ldflags=-L'+str(prefix/'lib')+' -L/system/lib64 -Wl,-z,max-page-size=16384','-Dlibretro=true','-Db_staticpic=true']
if args.ndk:
 toolchain=Path(args.ndk)/'toolchains/llvm/prebuilt/linux-x86_64/bin'
 flags+=['--cross-prefix=','--cc='+str(toolchain/'aarch64-linux-android29-clang'),'--cxx='+str(toolchain/'aarch64-linux-android29-clang++'),'--host-cc=cc','--cpu=aarch64']
 env.update(PKG_CONFIG_LIBDIR=str(prefix/'lib/pkgconfig'),PKG_CONFIG_PATH=str(prefix/'lib/pkgconfig'))
 for name,tool in [('AR','llvm-ar'),('RANLIB','llvm-ranlib'),('NM','llvm-nm'),('STRIP','llvm-strip')]:env[name]=str(toolchain/tool)
else:
 if 'TERMUX_VERSION' not in os.environ:raise SystemExit('Pass --ndk and PLAY_XEMU_PREFIX for an NDK build')
 for name,expected in json.loads((ROOT/'xemu-termux-dependencies.json').read_text()).items():
  version=subprocess.check_output(['dpkg-query','-W','-f','${Version}',name],text=True).strip()
  if version!=expected:raise SystemExit('Xbox build dependency changed: '+name+' '+version+' (expected '+expected+')')
revision=subprocess.check_output(['git','rev-parse','HEAD'],cwd=source_root,text=True).strip()
# Package upgrades can move versioned linker inputs without changing our flags.
# QEMU's configure recreates Meson's dependency cache; fingerprint those inputs
# so a restored build cannot retain a removed Vulkan loader filename.
native_inputs={}
if not args.ndk:
 native_inputs['packages']=json.loads((ROOT/'xemu-termux-dependencies.json').read_text())
 native_inputs['vulkan_loader']=str((prefix/'lib/libvulkan.so').resolve())
configuration=json.dumps({'revision':revision,'flags':flags,'prefix':str(prefix),'ndk':args.ndk,'native_inputs':native_inputs},sort_keys=True)
marker=out/'.infiniplay-configuration.json'
if not (out/'build.ninja').is_file() or not marker.is_file() or marker.read_text()!=configuration:
 subprocess.run([str(source/'configure'),*flags],cwd=out,env=env,check=True)
 marker.write_text(configuration)
# QEMU's link probe can see new Bionic symbols on the build phone despite an
# older public API header. Select its existing portable fallbacks, no vendor edits.
config=out/'config-host.h';text=config.read_text()
for name in ('CONFIG_CLOSE_RANGE','CONFIG_GETRANDOM','HAVE_COPY_FILE_RANGE'):text=text.replace('#define '+name,'#undef '+name)
if config.read_text()!=text:config.write_text(text)
if args.configure_only:raise SystemExit(0)
python=out/'pyvenv/bin/python3'
python_deps=out/'python-deps'
if not (python_deps/'yaml/__init__.py').is_file():
 subprocess.run([str(python),'-m','pip','install','--disable-pip-version-check','--no-deps','--target',str(python_deps),'PyYAML==6.0.5'],check=True)
env['PYTHONPATH']=str(python_deps)+(os.pathsep+env['PYTHONPATH'] if env.get('PYTHONPATH') else '')
subprocess.run([str(python),'-c','import yaml'],env=env,check=True)
subprocess.run(['ninja','-C',str(out),'-j'+os.environ.get('PLAY_NATIVE_JOBS','2'),'xemu_libretro.so'],env=env,check=True)
stage=ROOT/'build/standalone-cores/jni/arm64-v8a';stage.mkdir(parents=True,exist_ok=True)
platform={'libc.so','libm.so','libdl.so','libz.so','liblog.so','libandroid.so','libEGL.so','libGLESv2.so','libGLESv3.so','libvulkan.so','libc++_shared.so'}
# Package public Termux/vcpkg dependency binaries under private names so they
# cannot collide with another bundled library's ABI. No external runtime paths.
mapping={};pending=[('xemu_libretro.so',out/'xemu_libretro.so')];staged={}
def dynamic(path):return subprocess.check_output(['readelf','-d',str(path)],text=True)
while pending:
 name,path=pending.pop()
 if name in staged:continue
 target=stage/('libxemu.so' if name=='xemu_libretro.so' else 'libplay_xemu_'+re.sub(r'[^a-zA-Z0-9_]','_',name)+'.so')
 mapping[name]=target.name;shutil.copy2(path,target);staged[name]=target
 for dep in re.findall(r'\(NEEDED\).*\[([^]]+)\]',dynamic(path)):
  if dep in platform:continue
  candidates=[prefix/'lib'/dep]
  if not candidates[0].is_file():
   candidates=[p for p in (prefix/'lib').glob('*.so*') if p.is_file() and re.search(r'\(SONAME\).*\['+re.escape(dep)+r'\]',dynamic(p))]
  if not candidates or not candidates[0].is_file():raise SystemExit('Missing Xbox native dependency: '+dep)
  pending.append((dep,candidates[0]))
strip_tool=str(toolchain/'llvm-strip') if args.ndk else 'llvm-strip'
for target in staged.values():
 subprocess.run([strip_tool,'--strip-unneeded',str(target)],check=True)
 subprocess.run(['patchelf','--page-size','16384','--remove-rpath',str(target)],check=True)
 subprocess.run(['patchelf','--page-size','16384','--set-soname',target.name,str(target)],check=True)
 for dep in re.findall(r'\(NEEDED\).*\[([^]]+)\]',dynamic(target)):
  if dep in mapping:subprocess.run(['patchelf','--page-size','16384','--replace-needed',dep,mapping[dep],str(target)],check=True)
for stale in stage.glob('libplay_xemu_*.so'):
 if stale.name not in mapping.values():stale.unlink()
(ROOT/'build/standalone-cores/xemu-dependencies.json').write_text(json.dumps(mapping,indent=2)+'\n')
print('Staged Xbox core and',len(mapping)-1,'native dependencies')
