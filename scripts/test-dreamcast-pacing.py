#!/usr/bin/env python3
"""Check guest time independently of video refresh counts, without retail content."""
from pathlib import Path
from importlib import util
import ctypes as C,struct,tempfile
ROOT=Path(__file__).resolve().parents[1]
def mod(name,file):
 spec=util.spec_from_file_location(name,ROOT/'scripts'/file);m=util.module_from_spec(spec);spec.loader.exec_module(m);return m
N=mod('native','test-native-cores.py');E=mod('egl','profile-egl.py');M=mod('modern','test-modern-cores.py')
words=[];literals=[]
def emit(w):words.append(w)
def lit(reg,value):literals.append((len(words),reg,value));emit(0)
def store(addr,value):lit(0,addr);lit(1,value);emit(0x2012)
store(0xffd80008,0xffffffff);store(0xffd8000c,0xffffffff);store(0xffd80010,0)
lit(0,0xffd80004);lit(1,1);emit(0x2010)
lit(0,0xffd8000c);lit(2,0x8c050000)
loop=len(words);emit(0x6102);emit(0x2212);emit(0xa000|((loop-(len(words)+2))&4095));emit(9)
if len(words)%2:emit(9)
for at,reg,value in literals:
 offset=len(words)*2;words[at]=0xd000|(reg<<8)|((offset-((at*2+4)&~3))//4);words.extend([value&65535,value>>16])
C.CDLL(str(N.LIBS/'libc++_shared.so'),mode=C.RTLD_GLOBAL)
with tempfile.TemporaryDirectory(dir=ROOT/'build',prefix='dc-clock-') as tmp:
 path=Path(tmp)/'original.elf';path.write_bytes(M.elf(42,0x8c010000,words,2));hw=E.Hardware()
 mode='enabled'
 core=N.Core('flycast',Path(tmp),{'reicast_hle_bios':'enabled','reicast_vblank_pacing':mode,'reicast_threaded_rendering':'enabled'},hw)
 frames=[0,0]
 cb=N.VIDEO(lambda data,w,h,p:frames.__setitem__(bool(data),frames[bool(data)]+1));core.callbacks.append(cb);core.lib.retro_set_video_refresh(cb)
 for port in range(4):core.lib.retro_set_controller_port_device(port,1 if port==0 else 0)
 loaded=core.load(path)
 try:
  assert loaded;hw.reset()
  for _ in range(60):core.lib.retro_run()
  pointer=core.lib.retro_get_memory_data(2);counter=C.c_uint32.from_address(pointer+0x50000).value
  seconds=(0xffffffff-counter)/12500000
  # A busy device can time out waiting for a core interval; it must never run ahead.
  assert 0.25<seconds<1.1, '60 paced calls must not over-advance guest time: '+str(seconds)
  assert frames[0]>=30 and frames[1]==0, 'Fixture should exercise a screen with no new images'
  audio_seconds=core.samples/44100.0
  assert abs(audio_seconds-seconds)<0.1, 'Generated audio time disagrees with guest hardware clock: '+str(audio_seconds)
  print('PASS Dreamcast pacing: 60 no-draw intervals advance %.3f guest seconds, measured by the emulated SH4 timer, with duplicate video callbacks and matching generated-audio time' % seconds,flush=True)
 finally:core.close(loaded);hw.close();hw.release()
