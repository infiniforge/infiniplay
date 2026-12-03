#!/usr/bin/env python3
"""Check the pinned core's real YM2413 output with an original Z80 tone program."""
from pathlib import Path
import ctypes as C,importlib.util,tempfile
spec=importlib.util.spec_from_file_location('probe',Path(__file__).with_name('test-native-cores.py'))
p=importlib.util.module_from_spec(spec);spec.loader.exec_module(p)
C.CDLL(str(p.LIBS/'libc++_shared.so'),mode=C.RTLD_GLOBAL)
with tempfile.TemporaryDirectory() as tmp:
 d=Path(tmp);rom=bytearray(32768);program=bytearray.fromhex('f331f0df')
 def out(port,value):program.extend([0x3e,value,0xd3,port])
 out(0xf2,1) # FM sound enabled, PSG muted.
 for register,value in [(0x30,0x10),(0x10,0x80),(0x20,0x15)]:
  out(0xf0,register);out(0xf1,value)
 program.extend([0x18,0xfe]);rom[:len(program)]=program
 rom[0x7ff0:0x7ff8]=b'TMR SEGA';rom[0x7fff]=0x40
 path=d/'original.sms';path.write_bytes(rom)
 peaks={}
 for mode in ('enabled','disabled','auto'):
  core=p.Core('genesis',d,{'genesis_plus_gx_system_hw':'master system','genesis_plus_gx_ym2413':mode})
  peak=[0]
  def samples(data,frames):
   pcm=C.cast(data,C.POINTER(C.c_int16));peak[0]=max(peak[0],max(abs(pcm[i]) for i in range(frames*2))) if frames else peak[0]
   core.samples+=frames;return frames
  callback=p.BATCH(samples);core.lib.retro_set_audio_sample_batch(callback)
  try:
   assert core.load(path)
   core.run();peaks[mode]=peak[0]
   assert path.read_bytes()==rom
  finally:core.close()
 assert peaks['enabled']>100,peaks
 assert peaks['disabled']==0,peaks
 print('YM2413: original FM-only tone, On produces audio; Off silent; Auto boots; state/source checks pass',peaks)
