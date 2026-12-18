#!/usr/bin/env python3
"""Original LC86 program: input to LCD, audio callbacks, repeat sessions; no proprietary content."""
from pathlib import Path
from importlib import util
import ctypes as C,tempfile
ROOT=Path(__file__).resolve().parents[1]
s=util.spec_from_file_location('native',ROOT/'scripts/test-native-cores.py');N=util.module_from_spec(s);s.loader.exec_module(N)
C.CDLL(str(N.LIBS/'libc++_shared.so'),mode=C.RTLD_GLOBAL)
# MOV d9,#i; load P3 and write its active-low input mask into first LCD row.
program=bytearray()
def mov(address,value):program.extend((0x22|(address>>8),address&255,value))
for a,v in [(0x107,0),(0x108,0),(0x122,0),(0x125,0),(0x120,8),(0x10e,0x80),(0x11b,180),(0x11a,210),(0x118,0x50)]:mov(a,v)
loop=len(program);program.extend((0x03,0x4c,0x13,0x80)) # LD ACC,d9 then ST d9,ACC
program.extend((0x01,(loop-(len(program)+2))&255))
program.extend(bytes(512-len(program)))
with tempfile.TemporaryDirectory(dir=ROOT/'build',prefix='vmu.test.') as tmp:
 path=Path(tmp)/'original.vms';path.write_bytes(program)
 for session in range(3):
  core=N.Core('vemulator',Path(tmp),{'enable_flash_write':'disabled'})
  seen=[];pcm=[];tone=[]
  def video(data,w,h,pitch):
   assert (w,h)==(48,32)
   seen.append(C.string_at(data,pitch*h))
  def audio(data,frames):
   pcm.append(frames);tone.extend(C.cast(data,C.POINTER(C.c_int16))[:frames*2]);return frames
  v=N.VIDEO(video);a=N.BATCH(audio);core.callbacks.extend((v,a))
  core.lib.retro_set_video_refresh(v);core.lib.retro_set_audio_sample_batch(a)
  loaded=False
  try:
   loaded=core.load(path);assert loaded
   for _ in range(10):core.lib.retro_run()
   baseline=seen[-1]
   core.keys={8,4} # A and Up
   for _ in range(10):core.lib.retro_run()
   assert seen[-1]!=baseline,'VMU program did not reflect buttons in LCD pixels'
   assert len(seen)==20 and sum(pcm)>=20*546,'VMU did not produce continuous video/audio callbacks'
   assert min(tone)==0 and max(tone)>0, 'VMU timer tone did not reach audio batch callback'
   assert core.lib.retro_serialize_size()==0,'Unexpected standalone state support'
   assert path.read_bytes()==program,'VMU source modified'
  finally:core.close(loaded)
 print('PASS VMU: original LC86 program, A/Up input reflected on 48x32 LCD, batched audio, 3 consecutive sessions and source preservation')
