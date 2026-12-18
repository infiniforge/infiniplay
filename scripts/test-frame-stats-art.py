#!/usr/bin/env python3
"""Verify the APK's counter JNI contract under Android ART."""
from pathlib import Path
import os,subprocess,zipfile,shutil
root=Path(__file__).resolve().parents[1]
out=root/'build/frame-stats-art';out.mkdir(exist_ok=True)
source=out/'FrameStatsSmoke.java'
source.write_text('''package com.infiniplay;
public class FrameStatsSmoke {
 public static void main(String[] args) {
  System.load(args[0]);
  long[] stats=NativeScreens.frameStats();
  if(stats.length!=7 || stats[0]!=0 || stats[1]!=0 || stats[2]!=0 || stats[3]!=0 || stats[4]!=60000 || stats[5]!=0 || stats[6]!=0)
   throw new AssertionError(java.util.Arrays.toString(stats));
  if(NativeScreens.vmuLcd()!=null || NativeScreens.vmuCard()!=null)throw new AssertionError("VMU before connection");
  if(NativeScreens.vmuConnect(args[1]))throw new AssertionError("Unloaded core accepted");
  System.load(args[1]);
  for(int i=0;i<2;i++) {
   if(!NativeScreens.vmuConnect(args[1]))throw new AssertionError("Packaged VMU adapter exports missing");
   byte[] lcd=NativeScreens.vmuLcd();
   if(lcd==null || lcd.length!=1536 || NativeScreens.vmuCard()!=null)throw new AssertionError("VMU JNI bounds or uninitialized card");
   NativeScreens.vmuClose();
   if(NativeScreens.vmuLcd()!=null)throw new AssertionError("VMU bridge remained connected");
  }
  System.out.println("PASS APK VMU JNI: absent core, packaged adapter connection, LCD bounds and repeated teardown under ART");
  System.out.println("PASS APK frame-statistics JNI: seven counters and initial timing under ART");
 }
}''')
classes=out/'classes';classes.mkdir(exist_ok=True);dex=out/'dex';dex.mkdir(exist_ok=True);native=out/'native';native.mkdir(exist_ok=True)
subprocess.run(['javac','-d',str(classes),str(root/'src/main/java/com/infiniplay/NativeScreens.java'),str(source)],check=True)
sdk=Path(os.environ.get('ANDROID_HOME',Path.home()/'android-sdk'));d8=sorted((sdk/'build-tools').glob('*/d8'))[-1]
(dex/'classes.dex').unlink(missing_ok=True)
subprocess.run([str(d8),'--output',str(dex),str(classes/'com/infiniplay/FrameStatsSmoke.class')],check=True)
(dex/'classes.dex').chmod(0o444)
apk=out/'runtime.apk'
if apk.exists():apk.chmod(0o644)
shutil.copy2(root/'build/outputs/apk/debug/InfiniPlay-debug.apk',apk);apk.chmod(0o444)
with zipfile.ZipFile(apk) as z:
 for name in ['liblibretrodroid.so','libc++_shared.so','libflycast.so']:
  target=native/name
  if target.exists():target.chmod(0o644)
  target.write_bytes(z.read('lib/arm64-v8a/'+name));target.chmod(0o444)
env=os.environ.copy();env['CLASSPATH']=str(apk)+os.pathsep+str(dex/'classes.dex')
env.pop('LD_PRELOAD',None);env.pop('LD_LIBRARY_PATH',None)
subprocess.run(['/system/bin/app_process64','-Djava.library.path='+str(native),'/system/bin','com.infiniplay.FrameStatsSmoke',str(native/'liblibretrodroid.so'),str(native/'libflycast.so')],env=env,check=True,timeout=30)
