#!/usr/bin/env python3
"""Verify the APK's actual CHIP-8 policy DEX and packaged native Mega/JAXE cores."""
from pathlib import Path
from importlib import util
import ctypes as C,hashlib,json,os,subprocess,zipfile
ROOT=Path(__file__).resolve().parents[1];out=ROOT/'build/chip8-apk';out.mkdir(exist_ok=True)
apk=ROOT/'build/outputs/apk/debug/InfiniPlay-debug.apk';native=out/'native';native.mkdir(exist_ok=True)
runtime=out/'runtime.apk'
if runtime.exists():runtime.chmod(0o644)
with zipfile.ZipFile(apk) as z,zipfile.ZipFile(runtime,'w') as dest:
 for name in z.namelist():
  if name.startswith('classes') and name.endswith('.dex'):dest.writestr(name,z.read(name))
 for name in ('libcadmium_mega.so','libjaxe.so','libc++_shared.so'):
  p=native/name
  if p.exists():p.chmod(0o644)
  p.write_bytes(z.read('lib/arm64-v8a/'+name));p.chmod(0o444)
runtime.chmod(0o444)
C.CDLL(str(native/'libc++_shared.so'),mode=C.RTLD_GLOBAL)
spec=util.spec_from_file_location('chip8_checks',ROOT/'scripts/test-chip8-speed.py');m=util.module_from_spec(spec);spec.loader.exec_module(m)
class Info(C.Structure):_fields_=[('name',C.c_char_p),('version',C.c_char_p),('extensions',C.c_char_p),('fullpath',C.c_bool),('extract',C.c_bool)]
class Geometry(C.Structure):_fields_=[('width',C.c_uint),('height',C.c_uint),('maxw',C.c_uint),('maxh',C.c_uint),('aspect',C.c_float)]
class Timing(C.Structure):_fields_=[('fps',C.c_double),('rate',C.c_double)]
class AV(C.Structure):_fields_=[('geometry',Geometry),('timing',Timing)]
lib=C.CDLL(str(native/'libcadmium_mega.so'));info=Info();av=AV()
lib.retro_get_system_info(C.byref(info));lib.retro_get_system_av_info(C.byref(av))
assert info.version==b'77fe529-adapter2' and not info.fullpath
assert (av.geometry.width,av.geometry.height,av.timing.fps,av.timing.rate)==(256,192,50,44100)
results=[m.probe(native/'libcadmium_mega.so',True),m.probe(native/'libjaxe.so',False)]
source=out/'Chip8ApkSmoke.java';source.write_text('''package com.infiniplay.core;
public class Chip8ApkSmoke {
 public static void main(String[] args) {
  if(MediaSystem.fromFilename("infinifarm-b16.megachip.ch8",null)!=Console.MEGACHIP)throw new AssertionError("Mega ROM routing");
  if(!CoreCatalog.get("cadmium_mega").file().equals("libcadmium_mega.so"))throw new AssertionError("Packaged core selection");
  if(CoreCatalog.get("cadmium_mega").system()!=Console.MEGACHIP)throw new AssertionError("Mega profile");
  if(Chip8Speed.fromProgress(0)!=60 || Chip8Speed.fromProgress(1000)!=500000)throw new AssertionError("Clock bounds");
  for(String core:new String[]{"jaxe","jaxe_schip","jaxe_xo","cadmium_mega"})if(!Chip8Speed.supported(core))throw new AssertionError(core);
  if(Chip8Speed.defaultRate("jaxe",null)!=1000 || Chip8Speed.defaultRate("cadmium_mega",null)!=500000)throw new AssertionError("Defaults");
  byte[] h={0x12,0x0a,'I','F','A','R','M','8',1,2};
  if(Chip8Speed.defaultRate("jaxe_xo",h)!=50000)throw new AssertionError("InfiniFarm default");
  if(PadLayout.defaults(Console.MEGACHIP,true).size()!=16)throw new AssertionError("Mega keypad");
  System.out.println("PASS APK ART: Mega routing/core/keypad, all four speed profiles, range and defaults");
 }
}''')
classes=out/'classes';classes.mkdir(exist_ok=True);dex=out/'dex';dex.mkdir(exist_ok=True)
subprocess.run(['javac','--release','17','-cp',str(ROOT/'play-core/build/classes/java/main'),'-d',str(classes),str(source)],check=True)
sdk=Path(os.environ.get('ANDROID_HOME',Path.home()/'android-sdk'));d8=sorted((sdk/'build-tools').glob('*/d8'))[-1]
(dex/'classes.dex').unlink(missing_ok=True)
subprocess.run([str(d8),'--output',str(dex),str(classes/'com/infiniplay/core/Chip8ApkSmoke.class')],check=True)
(dex/'classes.dex').chmod(0o444)
env=os.environ.copy();env['CLASSPATH']=str(runtime)+os.pathsep+str(dex/'classes.dex');env.pop('LD_PRELOAD',None);env.pop('LD_LIBRARY_PATH',None)
subprocess.run(['/system/bin/app_process64','/system/bin','com.infiniplay.core.Chip8ApkSmoke'],env=env,check=True,timeout=30)
report=dict(apkSha256=hashlib.sha256(apk.read_bytes()).hexdigest(),nativeVersion=info.version.decode(),dimensions=[256,192],fps=50,sampleRate=44100,artPolicy=True,native=results)
(out/'verification.json').write_text(json.dumps(report,indent=2)+'\n');print(json.dumps(report,indent=2))
