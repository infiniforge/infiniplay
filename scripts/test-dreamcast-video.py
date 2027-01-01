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
# Original Maple DMA commands query Port A input, its VMU and disconnected Port B.
for addr,value in [
 (0x8c030000,0x00000001),(0x8c030004,0x0c040000),(0x8c030008,0x01002009),(0x8c03000c,0x01000000),
 (0x8c030010,0x00000000),(0x8c030014,0x0c040100),(0x8c030018,0x00000101),
 (0x8c03001c,0x00010000),(0x8c030020,0x0c040200),(0x8c030024,0x00006001),
 # Last Maple DMA sends a complete 48x32 monochrome LCD image to A1.
 (0x8c030028,0x80000032),(0x8c03002c,0x0c040300),(0x8c030030,0x3200010c),
 (0x8c030034,0x04000000),(0x8c030038,0),
 *[(0x8c03003c+i*4,0xffffffff) for i in range(48)],
 (0xa05f6ce8,1),(0xa05f6c04,0x0c030000),(0xa05f6c14,1),(0xa05f6c18,1)]:store(addr,value)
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
 core=N.Core('flycast',Path(tmp),{'reicast_hle_bios':'enabled','reicast_internal_resolution':'640x480','reicast_vblank_pacing':'enabled'},hw)
 counts=[0,0];colors=[]
 def video(data,w,h,pitch):
  counts[bool(data)]+=1
  host.present(data,w,h,pitch)
  if data:
   # The presenter restores the core's FBO. Inspect the screen without changing it.
   read=C.c_int();gl.glGetIntegerv(0x8CAA,C.byref(read))
   gl.glBindFramebuffer(0x8CA8,0)
   px=(C.c_ubyte*4)();gl.glReadPixels(320,240,1,1,0x1908,0x1401,px);colors.append(tuple(px))
   gl.glBindFramebuffer(0x8CA8,read.value)
 cb=N.VIDEO(video);core.callbacks.append(cb);core.lib.retro_set_video_refresh(cb)
 # Match the host's pre-content Flycast controller initialization.
 for port in range(4):core.lib.retro_set_controller_port_device(port,1 if port==0 else 0)
 core.keys.update({0,12}) # Dreamcast A and left trigger through standard joypad polling.
 loaded=False
 try:
  loaded=core.load(path)
  assert loaded;hw.reset()
  for _ in range(60):core.lib.retro_run()
  pointer=core.lib.retro_get_memory_data(2)
  assert pointer and C.c_uint32.from_address(pointer+0x20000).value==0x51a7c0de, 'Original SH4 program did not execute'
  condition=C.string_at(pointer+0x40000,16)
  assert condition[0]==8 and struct.unpack_from('<I',condition,4)[0]==0x01000000, 'No Maple controller on Port A: '+condition.hex()
  assert not (struct.unpack_from('<H',condition,8)[0]&4), 'Dreamcast A input did not reach the controller'
  assert condition[11]>240, 'Digital left trigger did not reach the controller'
  vmu=C.string_at(pointer+0x40100,8)
  assert vmu[0]==5 and struct.unpack_from('<I',vmu,4)[0]&0x02000000, 'VMU was not recognized in Port A slot 1: '+vmu.hex()
  assert C.c_uint32.from_address(pointer+0x40200).value==0xffffffff, 'Unused Port B should remain disconnected'
  core.lib.play_vmu_lcd.argtypes=[C.c_void_p,C.c_size_t]
  core.lib.play_vmu_card.argtypes=[C.c_void_p,C.c_size_t]
  lcd=(C.c_ubyte*1536)();card=(C.c_ubyte*131072)()
  assert core.lib.play_vmu_lcd(lcd,1536)==1 and bytes(lcd)==bytes([1])*1536, 'Live VMU LCD callback did not capture Maple pixels'
  assert core.lib.play_vmu_card(card,131072)==1, 'Maple VMU snapshot failed'
  assert bytes(card)[255*512:255*512+16]==bytes([0x55])*16, 'VMU snapshot is not a formatted card'
  assert core.lib.play_vmu_card(card,131071)==0 and core.lib.play_vmu_lcd(lcd,1535)==0
  state_size=core.lib.retro_serialize_size()
  assert 0<state_size<=128*1024*1024
  checkpoint=C.create_string_buffer(state_size)
  assert core.lib.retro_serialize(checkpoint,state_size), 'Dreamcast VMU checkpoint failed'
  C.c_uint32.from_address(pointer+0x20000).value=0
  assert core.lib.retro_unserialize(checkpoint,state_size), 'Dreamcast VMU checkpoint restoration failed'
  pointer=core.lib.retro_get_memory_data(2)
  assert C.c_uint32.from_address(pointer+0x20000).value==0x51a7c0de, 'Checkpoint did not restore Dreamcast RAM'
  restored_card=(C.c_ubyte*131072)()
  assert core.lib.play_vmu_card(restored_card,131072)==1 and bytes(restored_card)==bytes(card), 'Checkpoint changed the VMU card'
  assert counts[1]>=30, 'Flycast returned duplicated frames without rendering'
  red=sum(r>200 and g<20 and b<20 for r,g,b,a in colors)
  assert red>=30, 'Host displayed black instead of the generated red framebuffer: '+str(sorted(set(colors)))
  print('PASS Dreamcast visual: original SH4 framebuffer program, Port A controller/A/trigger/VMU and disconnected Port B, real core FBO and shared host presenter; '+str(red)+' red frames verified by GLES readback; live LCD/card and checkpoint restoration passed',flush=True)
 finally:
  core.close(loaded);hw.close();hw.release()
