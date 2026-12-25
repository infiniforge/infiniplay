#!/usr/bin/env python3
"""Optional actual-ROM endurance probe; supply the user's ROM and build metadata."""
from pathlib import Path
from importlib import util
from array import array
import argparse,ctypes as C,hashlib,json,struct,sys,zlib
ROOT=Path(__file__).resolve().parents[1]
spec=util.spec_from_file_location('chip8_checks',ROOT/'scripts/test-chip8-speed.py');M=util.module_from_spec(spec);spec.loader.exec_module(M)
p=argparse.ArgumentParser();p.add_argument('rom',type=Path);p.add_argument('metadata',type=Path)
p.add_argument('--core',type=Path,default=ROOT/'build/native/jni/arm64-v8a/libcadmium_mega.so')
p.add_argument('--frames',type=int,default=45000);p.add_argument('--report',type=Path,default=ROOT/'build/mega-colony-native.json')
p.add_argument('--screen',type=Path);a=p.parse_args()
cfg=json.loads(a.metadata.read_text());assert cfg['target']=='megachip';labels=cfg['labels'];rom=a.rom.read_bytes()
runtime=a.core.parent/'libc++_shared.so'
if not runtime.exists():runtime=ROOT/'build/native/jni/arm64-v8a/libc++_shared.so'
if runtime.exists():C.CDLL(str(runtime),mode=C.RTLD_GLOBAL)
core=M.Core(a.core.resolve(),True);core.speed(500000);core.load(rom)
colors=set();images=set();dimensions=set();last=b'';frame=0
@M.VIDEO
def video(data,w,h,pitch):
 global last
 dimensions.add((w,h))
 if data and (w,h)==(256,192) and frame%50==0:
  last=C.string_at(data,pitch*h);pixels=array('I');pixels.frombytes(last)
  if sys.byteorder!='little':pixels.byteswap()
  colors.update(x&0xffffff for x in pixels);images.add(hashlib.sha256(last).digest())
core.callbacks[1]=video;core.lib.retro_set_video_refresh(video)
populations=set();previous=None;increases=decreases=extra=0;expected=None;transients=[]
for frame in range(a.frames):
 core.run(1)
 if frame<500:continue
 population=core.memory(labels['population'])//4
 assert 1<=population<=cfg['MAXANTS'],('population out of bounds',frame,population)
 populations.add(population)
 if previous is not None:
  increases+=max(0,population-previous);decreases+=max(0,previous-population)
 previous=population
 if frame%50:continue
 pointer=core.lib.retro_get_memory_data(2)+labels['terrain']-512
 def soil():return sum(x.bit_count() for x in C.string_at(pointer,cfg['TERRAIN_BYTES']))
 count=soil()
 if expected is None:expected=count;assert expected>cfg['WIDTH']*cfg['HEIGHT']//2
 if count!=expected:
  transients.append({'frame':frame,'soil':count})
  # A native frame can stop between source removal and destination write in a
  # guest operation. The ROM's invariant is defined at iteration boundaries.
  for _ in range(3):
   core.run(1);extra+=1;count=soil()
   if count==expected:break
  assert count==expected,('persistent soil deficit',frame,count,expected)
assert dimensions=={(256,192)} and {0x87ceeb,0xe53935,0}.issubset(colors),'native RGB output missing'
assert len(images)>5,'colony frames stopped changing'
if a.frames>=45000:
 assert increases>0 and decreases>0,('population growth/aging not observed',increases,decreases)
 assert any(core.nonzero),'actual colony produced no spawn/despawn PCM'
result=dict(core=str(a.core),romSha256=hashlib.sha256(rom).hexdigest(),seed=731,
 frames=a.frames+extra,emulatedSeconds=(a.frames+extra)/50,instructionCeiling=500000,
 soil=expected,populations=sorted(populations),observedIncreases=increases,observedDecreases=decreases,
 midOperationSamples=transients,settlingFrames=extra,colors=len(colors),distinctSampledFrames=len(images),
 nonzeroPcmBatches=sum(core.nonzero),shutdown=core.shutdown)
a.report.parent.mkdir(parents=True,exist_ok=True);a.report.write_text(json.dumps(result,indent=2)+'\n')
if a.screen:
 pixels=array('I');pixels.frombytes(last)
 if sys.byteorder!='little':pixels.byteswap()
 rows=[]
 for y in range(192):
  row=bytearray([0])
  for color in pixels[y*256:(y+1)*256]:row.extend([(color>>16)&255,(color>>8)&255,color&255])
  rows.append(row)
 def chunk(tag,data):return struct.pack('>I',len(data))+tag+data+struct.pack('>I',zlib.crc32(tag+data)&0xffffffff)
 a.screen.parent.mkdir(parents=True,exist_ok=True)
 a.screen.write_bytes(b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR',struct.pack('>IIBBBBB',256,192,8,2,0,0,0))+chunk(b'IDAT',zlib.compress(b''.join(rows)))+chunk(b'IEND',b''))
core.close();print(json.dumps(result,indent=2))
