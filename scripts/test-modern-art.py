#!/usr/bin/env python3
"""Run the packaged console libraries under ART, with original PS2 ELF when selected."""
from pathlib import Path
from importlib import util
import subprocess,os,shutil,struct,argparse,json
parser=argparse.ArgumentParser();parser.add_argument('--core',choices=['play_ps2','xemu'],default='play_ps2');args=parser.parse_args()
root=Path(__file__).resolve().parents[1];out=root/('build/'+args.core+'-art-test');out.mkdir(parents=True,exist_ok=True)
spec=util.spec_from_file_location('fixtures',root/'scripts/test-modern-cores.py');m=util.module_from_spec(spec);spec.loader.exec_module(m)
original=m.elf(8,0x100000,[0x3c080010,0x3c094946,0x3529504c,0xad090200,0x24030002,0x24040001,0x24050002,0x24060000,0x0000000c,0x3c081200,0x24090061,0xfd090000,0x3c09001b,0x3529f27f,0x0009483c,0xfd090080,0x24091400,0xfd090070,0x3c080010,0x35080300,0x3c0a1000,0x354a6000,0x79090000,0x7d490000,0x79090010,0x7d490000,0x08040016,0])
# Repeated packed GIF A+D writes to PRIM keep the GS frame stream active.
struct.pack_into('<QQQQ',original,0x1300,0x1000000000008001,0x0e,0,0)
(out/'original.elf').write_bytes(original)
source=out/'ModernCoreSmoke.java';source.write_text('''package com.infiniplay;
public class ModernCoreSmoke {
 static native String probe(String library,String root,String executable);
 public static void main(String[] args) {
  System.load(args[0]);System.load(args[1]);
  for(String name:new String[]{"game-a","game-b"}) {
   java.io.File game=new java.io.File(args[2],name);game.mkdirs();
   String error=probe(args[1],game.getPath(),args[3]);
   if(!error.isEmpty())throw new AssertionError(error);
  }
  System.out.println(args[4].equals("xemu") ? "PASS Xbox ART: packaged dependency loading, init/deinit and signal restoration across two sessions (no BIOS/game claim)" : "PASS PS2 ART: JVM attachment, original ELF, GLES reset, 10 frames per session, signal restoration and two-session teardown");
 }
}''')
classes=out/'classes';classes.mkdir(exist_ok=True);dex=out/'dex';dex.mkdir(exist_ok=True)
subprocess.run(['javac','-d',str(classes),str(source)],check=True)
sdk=Path(os.environ.get('ANDROID_HOME',Path.home()/'android-sdk'));d8=sorted((sdk/'build-tools').glob('*/d8'))[-1]
(dex/'classes.dex').unlink(missing_ok=True)
subprocess.run([str(d8),'--output',str(dex),str(classes/'com/infiniplay/ModernCoreSmoke.class')],check=True)
(dex/'classes.dex').chmod(0o444)
probe=out/'libprobe.so';
if probe.exists():probe.chmod(0o644)
subprocess.run(['clang++','-std=c++17','-fPIC','-shared','-Ithird_party/play_ps2/Source/ui_libretro','scripts/modern-core-art-probe.cpp','-L/system/lib64','-lEGL','-ldl','-Wl,--no-undefined','-Wl,-z,max-page-size=16384','-o',str(probe)],cwd=root,check=True)
native=out/'native';native.mkdir(exist_ok=True)
stage=root/'build/standalone-cores/jni/arm64-v8a'
names=list(json.loads((root/'build/standalone-cores/xemu-dependencies.json').read_text()).values()) if args.core=='xemu' else ['libplay_ps2.so']
for name,base in [(name,stage) for name in names]+[('libc++_shared.so',root/'build/native/jni/arm64-v8a')]:

 if (native/name).exists():(native/name).chmod(0o644)
 shutil.copy2(base/name,native/name);(native/name).chmod(0o444)
probe.chmod(0o444)
env=os.environ.copy();env['CLASSPATH']=str(dex/'classes.dex');env.pop('LD_PRELOAD',None);env.pop('LD_LIBRARY_PATH',None)
subprocess.run(['/system/bin/app_process64','-Djava.library.path='+str(native),'/system/bin','com.infiniplay.ModernCoreSmoke',str(probe),str(native/('lib'+args.core+'.so')),str(out),str(out/'original.elf') if args.core=='play_ps2' else '',args.core],env=env,check=True,timeout=120)
