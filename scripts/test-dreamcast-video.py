#!/usr/bin/env python3
"""Render an original SH4 framebuffer program through the compiled host, no proprietary media."""
from pathlib import Path
from importlib import util
import ctypes as C,struct,tempfile
ROOT=Path(__file__).resolve().parents[1]
import subprocess
out=ROOT/'build/dreamcast-video';out.mkdir(exist_ok=True)
libs=ROOT/'build/native/jni/arm64-v8a'
subprocess.run(['clang++','-std=c++17','-shared','-fPIC',
 '-I'+str(ROOT/'third_party/libretrodroid/libretrodroid/src/main/cpp'),
 '-I'+str(ROOT/'third_party/libretrodroid/libretrodroid/src/main/cpp/libretro/libretro-common/include'),
 str(ROOT/'scripts/dreamcast-video-host-probe.cpp'),'-L'+str(libs),'-llibretrodroid','-lGLESv3',
 '-Wl,--allow-shlib-undefined','-o',str(out/'libhost_probe.so')],check=True)
C.CDLL(str(libs/'libc++_shared.so'),mode=C.RTLD_GLOBAL)
C.CDLL(str(libs/'liblibretrodroid.so'),mode=C.RTLD_GLOBAL)
def mod(name,file):
 spec=util.spec_from_file_location(name,ROOT/'scripts'/file);m=util.module_from_spec(spec);spec.loader.exec_module(m);return m
N=mod('native','test-native-cores.py');E=mod('egl','profile-egl.py');M=mod('modern','test-modern-cores.py')
words=[];literals=[]
def emit(w):words.append(w)
def lit(reg,value):literals.append((len(words),reg,value));emit(0)
def store(addr,value):lit(0,addr);lit(1,value);emit(0x2012)
# Original SH4 code: fill framebuffer red, enable VGA scanout, keep it dirty.
store(0x8c020000,0x51a7c0de)
lit(0,0xa5000000);lit(1,0xf800);lit(2,640*480)
loop=len(words);emit(0x2011);emit(0x7002);emit(0x4210);emit(0x8b00|((loop-(len(words)+2))&255))
for addr,value in [(0xa05f8044,0x00800005),(0xa05f8050,0),(0xa05f8054,0),(0xa05f805c,319|(479<<10)|(1<<20)),(0xa05f80d0,0),(0xa05f80d8,0x020c0359),(0xa05f80e8,0)]:store(addr,value)
lit(0,0xa5000000);lit(1,0xf800)
loop=len(words);emit(0x2011);emit(0xa000|((loop-(len(words)+2))&4095));emit(9)
if len(words)%2:emit(9)
for at,reg,value in literals:
 offset=len(words)*2
 words[at]=0xd000|(reg<<8)|((offset-((at*2+4)&~3))//4)
 words.extend([value&65535,value>>16])
C.CDLL(str(N.LIBS/'libc++_shared.so'),mode=C.RTLD_GLOBAL)
with tempfile.TemporaryDirectory(dir=ROOT/'build',prefix='dc-visual-') as tmp:
 path=Path(tmp)/'original.elf';path.write_bytes(M.elf(42,0x8c010000,words,2))
 hw=E.Hardware();gl=C.CDLL('/system/lib64/libGLESv3.so')
 gl.glReadPixels.argtypes=[C.c_int,C.c_int,C.c_int,C.c_int,C.c_uint,C.c_uint,C.c_void_p]
 host=C.CDLL(str(out/'libhost_probe.so'))
 host.createVideo()
 host.framebuffer.restype=C.c_size_t
 host.present.argtypes=[C.c_void_p,C.c_uint,C.c_uint,C.c_size_t]
 hw.framebuffer=E.FRAMEBUFFER(host.framebuffer)
 core=N.Core('flycast',Path(tmp),{'reicast_hle_bios':'enabled','reicast_internal_resolution':'640x480'},hw)
 counts=[0,0];colors=[]
 def video(data,w,h,pitch):
  counts[bool(data)]+=1
  host.present(data,w,h,pitch)
  if data:
   px=(C.c_ubyte*4)();gl.glReadPixels(320,240,1,1,0x1908,0x1401,px);colors.append(tuple(px))
 cb=N.VIDEO(video);core.callbacks.append(cb);core.lib.retro_set_video_refresh(cb)
 loaded=False
 try:
  loaded=core.load(path)
  assert loaded;hw.reset()
  for _ in range(60):core.lib.retro_run()
  pointer=core.lib.retro_get_memory_data(2)
  assert pointer and C.c_uint32.from_address(pointer+0x20000).value==0x51a7c0de, 'Original SH4 program did not execute'
  assert counts[1]>=30, 'Flycast returned duplicated frames without rendering'
  red=sum(r>200 and g<20 and b<20 for r,g,b,a in colors)
  assert red>=30, 'Host displayed black instead of the generated red framebuffer: '+str(sorted(set(colors)))
  print('PASS Dreamcast visual: original SH4 framebuffer program, real core FBO and shared host presenter; '+str(red)+' red frames verified by GLES readback',flush=True)
 finally:
  core.close(loaded);hw.close();hw.release()
