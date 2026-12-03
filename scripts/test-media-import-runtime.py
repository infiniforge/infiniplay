#!/usr/bin/env python3
"""Use generated fixtures and the APK's own DEX/native libraries under Android ART."""
from pathlib import Path
import base64,hashlib,os,shutil,subprocess,tarfile,zipfile
ROOT=Path(__file__).resolve().parents[1]
work=ROOT/'build/media-import-runtime'
if work.exists():shutil.rmtree(work)
work.mkdir(parents=True)
rom=b'NES\x1a'+bytes(12)+bytes((i*17)&255 for i in range(16384))
(work/'fixture.nes').write_bytes(rom)
archives=work/'archives';archives.mkdir()
for label,method in [('stored',zipfile.ZIP_STORED),('deflated',zipfile.ZIP_DEFLATED)]:
 with zipfile.ZipFile(archives/(label+'.zip'),'w',compression=method) as z:
  z.writestr('readme.txt','Generated media fixture');z.writestr('a/game.nes',rom);z.writestr('z/later.sms',b'ignored')
for label,mode in [('plain.tar','w'),('compressed.tar.gz','w:gz'),('compressed.tar.bz2','w:bz2'),('compressed.tar.xz','w:xz')]:
 with tarfile.open(archives/label,mode) as t:t.add(work/'fixture.nes',arcname='a/game.nes')
# Original RAR4 stored-entry fixture generated from the same NES bytes, with valid header/data CRCs.
import struct,zlib
rar=bytearray(b'Rar!\x1a\x07\x00')
def rar_header(kind,flags,body):
 header=struct.pack('<BHH',kind,flags,7+len(body))+body
 return struct.pack('<H',zlib.crc32(header)&0xffff)+header
rar+=rar_header(0x73,0,bytes(6))
name=b'a/game.nes'
body=struct.pack('<IIBIIBBHI',len(rom),len(rom),3,zlib.crc32(rom),0,20,0x30,len(name),0o100644)+name
rar+=rar_header(0x74,0x8000,body)+rom+rar_header(0x7b,0,b'')
(archives/'stored.rar').write_bytes(rar)
classes=[ROOT/'play-core/build/classes/java/test',ROOT/'play-core/build/classes/java/main',ROOT/'libraries/libinfinivault/disc-core/build/classes/java/main']
subprocess.run(['java','-cp',os.pathsep.join(map(str,classes)),'com.infiniplay.core.NrgSmoke',str(work)],check=True,capture_output=True)
audio=work/'audio';audio.mkdir();audio_archives=work/'audio-archives';audio_archives.mkdir()
for ext in ['wav','mp3','flac','aiff','ogg','opus','m4a','aac','wma','wv','native-wav','native-ogg','long-flac']:
 native=ext.startswith('native-') or ext=='long-flac'
 suffix=ext.split('-')[-1] if native else ext
 target=audio/('track-'+ext+'.'+suffix)
 subprocess.run(['ffmpeg','-nostdin','-v','error','-y','-f','lavfi','-i','sine=frequency=440:sample_rate='+('44100' if native else '22050'),'-t','120' if ext=='long-flac' else '0.25','-ac','2' if native else '1',str(target)],check=True)
 cue=audio/(ext+'.cue');cue.write_text(f'FILE "{target.name}" WAVE\n TRACK 01 AUDIO\n INDEX 01 00:00:00\n')
 with zipfile.ZipFile(audio_archives/(cue.name+'.zip'),'w',compression=zipfile.ZIP_DEFLATED) as z:
  z.write(cue,cue.name);z.write(target,target.name)
apk=work/'runtime.apk'
shutil.copyfile(Path(os.environ.get('INFINIPLAY_APK',ROOT/'InfiniPlay-debug.apk')),apk);apk.chmod(0o444)
native=work/'native';native.mkdir()
with zipfile.ZipFile(apk) as z:
 for name in z.namelist():
  if name.startswith('lib/arm64-v8a/')and name.endswith('.so'):
   target=native/Path(name).name;target.write_bytes(z.read(name));target.chmod(0o444)
probe=work/'libcd_audio_probe.so'
subprocess.run(['clang++','-shared','-fPIC','-std=c++17',str(ROOT/'scripts/cd-audio-vfs-probe.cpp'),
 '-I'+str(ROOT/'src/main/cpp'),'-I'+str(ROOT/'third_party/libretrodroid/libretrodroid/src/main/cpp'),
 '-I'+str(ROOT/'third_party/libretrodroid/libretrodroid/src/main/cpp/libretro/libretro-common/include'),
 '-I'+str(Path(os.environ['PREFIX'])/'include'),'-L'+str(native),'-llibretrodroid','-ldl','-o',str(probe)],check=True)
subprocess.run(['patchelf','--remove-rpath',str(probe)],check=True);probe.chmod(0o444)
sources={str(p):hashlib.sha256(p.read_bytes()).hexdigest()for p in [*archives.iterdir(),*audio.iterdir(),*audio_archives.iterdir(),work/'original.nrg']}
env=os.environ.copy();env['CLASSPATH']=str(apk)
# Termux's preload alters ART startup; the native paths come only from the checked APK.
env.pop('LD_PRELOAD',None);env.pop('LD_LIBRARY_PATH',None)
with (work/'runtime.log').open('w')as log:
 result=subprocess.run(['/system/bin/app_process64','-Djava.library.path='+str(native),'/system/bin','com.infiniplay.MediaImportSmoke',str(work),str(probe),str(native/'libgenesis.so')],env=env,stdout=log,stderr=subprocess.STDOUT,timeout=180)
evidence=(work/'evidence.txt').read_text()if(work/'evidence.txt').exists()else 'No runtime evidence; inspect '+str(work/'runtime.log')
print(evidence)
assert result.returncode==0 and evidence.endswith('COMPLETE\n'), 'Android media import probe failed'
assert all(hashlib.sha256(Path(p).read_bytes()).hexdigest()==digest for p,digest in sources.items()),'Source changed'
print('Android archive/CD-audio/positional NRG import probe and source hashes passed')
