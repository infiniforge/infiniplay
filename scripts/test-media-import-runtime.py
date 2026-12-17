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
# Descriptor-free, numbered ISO/MP3 set, delivered by the same storage owner.
loose=work/'numbered';loose.mkdir()
iso=bytearray(2048*300);iso[:14]=b'SEGADISCSYSTEM';iso[0x20b]=0x64
(loose/'Track 01.iso').write_bytes(iso)
for n in [2,3]:shutil.copyfile(audio/'track-mp3.mp3',loose/f'Track {n:02d}.mp3')
with zipfile.ZipFile(work/'numbered.zip','w',compression=zipfile.ZIP_DEFLATED)as z:
 for f in sorted(loose.iterdir()):z.write(f,f.name)
# Generated CloneCD set: a raw data track and audio track with a stored pregap.
clone=work/'clonecd';clone.mkdir()
stem='Disc [EU] '+('long-name-'*12)
starts=[0,450];controls=[4,0];sectors=750
image=bytearray(sectors*2352);image[:12]=bytes([0]+[255]*10+[0]);image[15]=1
image[16:30]=b'SEGADISCSYSTEM'
image[16+0x20b]=0x64
(clone/(stem+'.img')).write_bytes(image)
ccd='[CloneCD]\nVersion=3\n[Disc]\nTocEntries=5\nSessions=1\nDataTracksScrambled=0\nCDTextLength=0\n'
for i,point,pmin,start,control in [(0,0xa0,1,0,0),(1,0xa1,2,0,0),(2,0xa2,0,sectors,0),(3,1,0,0,4),(4,2,0,450,0)]:
 ccd+=f'[Entry {i}]\nSession=1\nADR=1\nControl={control}\nPoint=0x{point:x}\nPMin={pmin}\nPLBA={start}\n'
(clone/(stem+'.ccd')).write_text(ccd)
def bcd(n):return (n//10)*16+n%10
def msf(q,at,n):q[at:at+3]=bytes([bcd(n//4500),bcd(n//75%60),bcd(n%75)])
with (clone/(stem+'.sub')).open('wb')as output:
 for lba in range(sectors):
  track=1 if lba>=300 else 0;gap=track==1 and lba<450
  q=bytearray(12);q[0]=(controls[track]<<4)|1;q[1]=bcd(track+1);q[2]=0 if gap else 1
  msf(q,3,starts[track]-lba-1 if gap else lba-starts[track]);msf(q,7,lba+150)
  crc=0
  for byte in q[:10]:
   crc^=byte<<8
   for bit in range(8):crc=((crc<<1)^(0x1021 if crc&0x8000 else 0))&65535
  crc^=65535;q[10]=crc>>8;q[11]=crc&255
  record=bytearray(96);record[12:24]=q
  if gap:record[:12]=bytes([255])*12
  output.write(record)
extra=work/'clonecd-extra';extra.mkdir()
for source in clone.iterdir():shutil.copyfile(source,extra/source.name)
with (extra/(stem+'.sub')).open('r+b') as sub:
 sub.seek(24);sub.write(bytes([0x53]))
 sub.seek(96+22);sub.write(bytes([0]))
# Share one solid LZMA block, like the reported archive.
clone_archive=work/'clonecd.7z'
subprocess.run(['7zz','a','-t7z','-m0=lzma','-ms=on','-mqs=off',str(clone_archive),
                *[stem+'.'+extension for extension in ['img','ccd','sub']]],cwd=clone,check=True,capture_output=True)
listing=subprocess.run(['7zz','l','-slt',str(clone_archive)],check=True,capture_output=True,text=True).stdout
assert 'Solid = +' in listing and 'Blocks = 1' in listing,'CloneCD fixture must be solid'
apk=work/'runtime.apk'
shutil.copyfile(Path(os.environ.get('INFINIPLAY_APK',ROOT/'InfiniPlay-debug.apk')),apk);apk.chmod(0o444)
native=work/'native';native.mkdir()
with zipfile.ZipFile(apk) as z:
 for name in z.namelist():
  if name.startswith('lib/arm64-v8a/')and name.endswith('.so'):
   target=native/Path(name).name;target.write_bytes(z.read(name));target.chmod(0o555 if target.name=="libinfinichd.so" else 0o444)
probe=work/'libcd_audio_probe.so'
subprocess.run(['clang++','-shared','-fPIC','-std=c++17',str(ROOT/'scripts/cd-audio-vfs-probe.cpp'),
 '-I'+str(ROOT/'src/main/cpp'),'-I'+str(ROOT/'third_party/libretrodroid/libretrodroid/src/main/cpp'),
 '-I'+str(ROOT/'third_party/libretrodroid/libretrodroid/src/main/cpp/libretro/libretro-common/include'),
 '-I'+str(Path(os.environ['PREFIX'])/'include'),'-L'+str(native),'-llibretrodroid','-ldl','-o',str(probe)],check=True)
subprocess.run(['patchelf','--remove-rpath',str(probe)],check=True);probe.chmod(0o444)
sources={str(p):hashlib.sha256(p.read_bytes()).hexdigest()for p in [*archives.iterdir(),*audio.iterdir(),*audio_archives.iterdir(),*clone.iterdir(),clone_archive,*loose.iterdir(),work/'numbered.zip',work/'original.nrg']}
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
