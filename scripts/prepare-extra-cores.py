#!/usr/bin/env python3
"""Evaluate pinned upstream build manifests, then generate out-of-tree CMake sources/flags."""
from pathlib import Path
import subprocess,shlex
def write(path,text):
    if not path.is_file() or path.read_text()!=text:
        path.write_text(text)
ROOT=Path(__file__).resolve().parents[1];OUT=ROOT/'build/native-source';OUT.mkdir(parents=True,exist_ok=True)
CORES={'genesis':'Makefile.libretro','picodrive':'Makefile.libretro','pce':'Makefile','handy':'Makefile','stella':'Makefile','atari800':'Makefile','prosystem':'Makefile','snes9x':'Makefile.libretro','vb':'Makefile','geolith':'libretro/Makefile','ngp':'Makefile','wswan':'Makefile','pcsx':'Makefile.libretro','desmume':'desmume/src/frontend/libretro/Makefile.libretro','mupen64plus':'Makefile'}
cmake=[]
for name,makefile in CORES.items():
 root=ROOT/'third_party'/name
 makepath=root/makefile;root=makepath.parent;makefile=makepath.name
 capture=OUT/(name+'.variables')
 probe=OUT/(name+'.mk')
 probe.write_text('''.PHONY: play-manifest
play-manifest:
\t$(file >CAPTURE,sources=$(SOURCES_C) $(SOURCES_CXX) $(SOURCES) $(OBJS) $(SOURCES_ASM))
\t$(file >>CAPTURE,flags=$(CFLAGS) $(CXXFLAGS) $(INCFLAGS) $(INCDIRS) $(LIBRETRO_CFLAGS) $(CPPFLAGS))
\t@:
'''.replace('CAPTURE',str(capture)))
 args=['make','--no-print-directory','-s','-f',makefile,'-f',str(probe),'play-manifest','platform=unix','ARCH=arm64','CC=clang','CXX=clang++','NO_ARM_ASM=1','use_sh2drc=0','use_svpdrc=0','PLATFORM_TREMOR=1','PLATFORM_ZLIB=1']
 if name=='pcsx':args += ['DYNAREC=ari64','BUILTIN_GPU=neon','HAVE_PHYSICAL_CDROM=0','USE_ASYNC_CDROM=0','USE_ASYNC_GPU=0','USE_ASYNC_SPU=0','NDRC_THREAD=0']
 if name=='desmume':args += ['DESMUME_OPENGL=0','DESMUME_OPENGL_CORE=0','DESMUME_JIT=0','DESMUME_JIT_ARM=0','HAVE_LIBFAT=1']
 if name=='mupen64plus':args += ['FORCE_GLES3=1','WITH_DYNAREC=aarch64','HAVE_PARALLEL_RDP=0','HAVE_PARALLEL_RSP=0','HAVE_THR_AL=0']
 result=subprocess.run(args,cwd=root,text=True,stdout=subprocess.PIPE,stderr=subprocess.PIPE)
 if result.returncode:raise RuntimeError(name+': '+result.stderr)
 data=dict(line.split('=',1)for line in capture.read_text().splitlines())
 sources=[]
 for item in shlex.split(data['sources']):
    p=root/item
    if p.suffix=='.o':
        candidates=[p.with_suffix(ext) for ext in ('.c','.cpp','.cxx','.S','.s')];p=next((x for x in candidates if x.is_file()),p)
    if p.suffix not in ('.c','.cpp','.cxx','.S','.s'):continue
    assert p.is_file(), (name,p)
    sources.append(p.resolve())
 assert len(sources)>5,(name,sources)
 flags=[]
 tokens=shlex.split(data['flags']);i=0
 while i<len(tokens):
    token=tokens[i];i+=1
    if token=='-I':token+=tokens[i];i+=1
    if token.startswith('-I'):token='-I'+str((root/token[2:]).resolve())
    elif not(token.startswith('-D')or token in ('-fno-strict-aliasing','-fwrapv','-fno-common','-fsigned-char','-funsigned-char','-fno-strict-overflow')):continue
    if 'GIT_VERSION' in token:continue
    if name=='desmume' and token=='-DHAVE_OPENGL':continue
    flags.append(token)
 if name=='snes9x':
    patched=[]
    for source in sources:
        if source.name=='libretro.c' and source.parent.name=='libretro':
            text=source.read_text()
            for state,device in [('retro_scope_state','RETRO_DEVICE_LIGHTGUN_SUPER_SCOPE'),('retro_justifier_state[0]','RETRO_DEVICE_LIGHTGUN_JUSTIFIER')]:
                for axis,size in [(0,256),(1,224)]:
                    letter='X' if axis==0 else 'Y'
                    old=f'input_vars.{state}[{axis}] += input_cb(port, {device}, 0, RETRO_DEVICE_ID_LIGHTGUN_{letter});'
                    assert old in text,old
                    extent='255' if axis==0 else '(PPU.ScreenHeight - 1)'
                    new=f'input_vars.{state}[{axis}] = input_cb(port, {device}, 0, RETRO_DEVICE_ID_LIGHTGUN_IS_OFFSCREEN) ? -1 : ((int32_t)input_cb(port, {device}, 0, RETRO_DEVICE_ID_LIGHTGUN_SCREEN_{letter}) + 32767) * {extent} / 65534;'
                    text=text.replace(old,new)
            text=text.replace('MAKE_BUTTON(2, RETRO_DEVICE_ID_JOYPAD_START), \"Justifier1 Start\"', 'MAKE_BUTTON(2, RETRO_DEVICE_ID_LIGHTGUN_START), \"Justifier1 Start\"')
            for kind in ('CTL_SUPERSCOPE','CTL_JUSTIFIER'):
                # This older frontend does not clear its joypad fast-path flag when switching devices.
                import re
                text=re.sub(r'(S9xSetController\(port, '+kind+r', [^;]+;)',r'\1\n            Settings.NormalControls = 0;',text)
            text=text.replace('retro_devices[port] = RETRO_DEVICE_LIGHTGUN_JUSTIFIER;',
                'retro_devices[port] = RETRO_DEVICE_LIGHTGUN_JUSTIFIER;\n            S9xMapPointer(BTN_POINTER, S9xGetCommandT("Pointer Justifier1"));')
            generated=OUT/'lightgun-snes-libretro.c';write(generated,text);patched.append(generated.resolve())
        else:patched.append(source)
    sources=patched
 if name=='genesis':
    patched=[]
    for source in sources:
        if source.name in ('system.c','vdp_ctrl.c'):
            text=source.read_text()
            original='(work_ram[0x1ffb] & cart.special & HW_3D_GLASSES)'
            assert original in text
            text=text.replace(original,'0 /* InfiniPlay captures both shutter eyes */')
            if source.name=='system.c':
                text+='\n__attribute__((visibility("default"))) int play_stereo_eye(void) { return (cart.special & HW_3D_GLASSES) ? ((work_ram[0x1ffb]&1) ? 0 : 1) : -1; }\n'
            generated=OUT/('stereo-'+source.name);write(generated,text);patched.append(generated.resolve())
        else:patched.append(source)
    sources=patched
 cmake.append('add_library('+name+' SHARED\n'+''.join('  "'+str(p)+'"\n'for p in dict.fromkeys(sources))+')\n')
 cmake.append('target_compile_options('+name+' PRIVATE\n'+''.join('  [=['+f+']=]\n'for f in dict.fromkeys(flags))+')\n')
 cmake.append('target_link_libraries('+name+' PRIVATE m z)\n')
 print(name,len(set(sources)),'sources')
write(OUT/'extra-cores.cmake','\n'.join(cmake))
