#!/usr/bin/env python3
"""Run public Libretro clocks, native Mega palette/PCM and reset against generated ROMs."""
from pathlib import Path
import ctypes as C,json,sys
ROOT=Path(__file__).resolve().parents[1]
class Game(C.Structure):_fields_=[('path',C.c_char_p),('data',C.c_void_p),('size',C.c_size_t),('meta',C.c_char_p)]
class Var(C.Structure):_fields_=[('key',C.c_char_p),('value',C.c_char_p)]
ENV=C.CFUNCTYPE(C.c_bool,C.c_uint,C.c_void_p);VIDEO=C.CFUNCTYPE(None,C.c_void_p,C.c_uint,C.c_uint,C.c_size_t);AUDIO=C.CFUNCTYPE(None,C.c_int16,C.c_int16);BATCH=C.CFUNCTYPE(C.c_size_t,C.POINTER(C.c_int16),C.c_size_t);POLL=C.CFUNCTYPE(None);INPUT=C.CFUNCTYPE(C.c_int16,C.c_uint,C.c_uint,C.c_uint,C.c_uint)
class Core:
 def __init__(self,path,mega,automatic=False):
  self.lib=C.CDLL(str(path));self.mega=mega;self.rate=b'60';self.auto=b'enabled' if automatic else b'disabled';self.dirty=False;self.keys=set();self.nonzero=[];self.colors=set();self.frames=0;self.shutdown=False
  self.save_dir=ROOT/'build/chip8-governor-test'/('mega' if mega else 'jaxe');self.save_dir.mkdir(parents=True,exist_ok=True);self.save_dir_bytes=str(self.save_dir).encode()
  def env(cmd,data):
   if cmd==15:
    var=C.cast(data,C.POINTER(Var)).contents
    if var.key in (b'jaxe_cpu_requency',b'infiniplay_mega_ips'):var.value=self.rate;return True
    if var.key in (b'infiniplay_chip8_auto',b'infiniplay_mega_auto'):var.value=self.auto;return True
    if var.key==b'infiniplay_mega_seed':var.value=b'731';return True
    if var.key and var.key.startswith(b'jaxe_quirk_'):var.value=b'disabled';return True
    return False
   if cmd==17:C.cast(data,C.POINTER(C.c_bool))[0]=self.dirty;self.dirty=False;return True
   if cmd==10:return C.cast(data,C.POINTER(C.c_int))[0]==1
   if cmd==31:C.cast(data,C.POINTER(C.c_char_p))[0]=self.save_dir_bytes;return True
   if cmd==7:self.shutdown=True;return True
   return cmd in (3,16,18,35)
  def video(data,w,h,pitch):
   assert (w,h)==((256,192) if mega else (128,64))
   if data:self.colors.update(C.cast(data,C.POINTER(C.c_uint32))[y*pitch//4+x] for y,x in [(1,1),(0,0)])
   self.frames+=1
  def batch(data,n):self.nonzero.append(any(data[i] for i in range(2*n)));return n
  self.callbacks=[ENV(env),VIDEO(video),AUDIO(lambda l,r:None),BATCH(batch),POLL(lambda:None),INPUT(lambda p,d,i,k:int(k in self.keys))]
  for name,fn in zip(('environment','video_refresh','audio_sample','audio_sample_batch','input_poll','input_state'),self.callbacks):getattr(self.lib,'retro_set_'+name)(fn)
  self.lib.retro_load_game.argtypes=[C.POINTER(Game)];self.lib.retro_load_game.restype=C.c_bool
  self.lib.retro_get_memory_data.restype=C.c_void_p;self.lib.retro_get_memory_size.restype=C.c_size_t
  self.lib.retro_serialize_size.restype=C.c_size_t;self.lib.retro_serialize.argtypes=[C.c_void_p,C.c_size_t]
  self.lib.retro_init()
 def load(self,rom,extension='ch8'):
  self.buffer=C.create_string_buffer(bytes(rom));g=Game(('generated.'+extension).encode(),C.cast(self.buffer,C.c_void_p),len(rom),None);assert self.lib.retro_load_game(C.byref(g));self.nonzero=[]
 def run(self,n):
  for _ in range(n):self.lib.retro_run()
  assert not self.shutdown
 def memory(self,addr):
  if self.mega:return C.c_uint8.from_address(self.lib.retro_get_memory_data(2)+addr-512).value
  n=self.lib.retro_serialize_size();buf=C.create_string_buffer(n);assert self.lib.retro_serialize(buf,n);return buf.raw[addr]
 def speed(self,n):self.rate=str(n).encode();self.dirty=True
 def close(self):self.lib.retro_unload_game();self.lib.retro_deinit()
def words(*ops):return b''.join(x.to_bytes(2,'big') for x in ops)
def probe(path,mega):
 c=Core(path,mega);fps=50 if mega else 60
 c.load(words(0x6000,0x7001,0xa300,0xf055,0x1202));c.run(fps)
 assert c.memory(0x300)==15,(mega,'low clock',c.memory(0x300))
 c.speed(500000);c.run(fps)
 assert c.memory(0x300)==((500060//4)&255),(mega,'live high clock',c.memory(0x300))
 if not mega:
  # A JAXE snapshot includes CPU frequency. Reapply the session preference after
  # restoring, as the Activity does through the public host variable interface.
  n=c.lib.retro_serialize_size();snapshot=C.create_string_buffer(n)
  assert c.lib.retro_serialize(snapshot,n)
  c.speed(60);c.run(fps)
  c.lib.retro_unserialize.argtypes=[C.c_void_p,C.c_size_t];c.lib.retro_unserialize.restype=C.c_bool
  assert c.lib.retro_unserialize(snapshot,n)
  c.speed(60);c.run(fps)
  assert c.memory(0x300)==((500120//4)&255),'saved clock overrode explicit preference'
 # The timer expires at its architectural cadence at both extremes.
 for rate in (60,500000):
  c.speed(rate);c.load(words(0x603c,0xf015,0xa300,0xf107,0xf155,0x1204));c.run(fps*3)
  assert c.memory(0x301)==0,(mega,'timer remained set',rate)
 if mega:
  c.load(words(0xa300,0x6000,0xf055,0x7001,0xf055,0x1206));c.run(1)
  saved_value=c.memory(0x300);snapshot_size=c.lib.retro_serialize_size()
  assert snapshot_size>0,'Mega-Chip does not expose its complete state snapshot size'
  snapshot=C.create_string_buffer(snapshot_size);assert c.lib.retro_serialize(snapshot,snapshot_size),'Mega-Chip state serialization failed'
  c.run(1);assert c.memory(0x300)!=saved_value,'Mega-Chip probe did not advance after snapshot'
  c.lib.retro_unserialize.argtypes=[C.c_void_p,C.c_size_t];c.lib.retro_unserialize.restype=C.c_bool
  assert c.lib.retro_unserialize(snapshot,snapshot_size),'Mega-Chip state restore failed'
  assert c.memory(0x300)==saved_value,'Mega-Chip snapshot did not restore RAM'
  c.run(1);assert c.memory(0x300)!=saved_value,'Mega-Chip did not resume from restored CPU state'
  # Exercise the full 16-entry byte stack: nine nested calls leave SP at 18,
  # which is valid even though it exceeds the entry count.
  nested=[]
  for level in range(9):nested.extend((0x2200 | (0x204+level*4),0x6000))
  nested.append(0x1224)
  c.load(words(*nested));c.run(1)
  snapshot_size=c.lib.retro_serialize_size();snapshot=C.create_string_buffer(snapshot_size)
  assert c.lib.retro_serialize(snapshot,snapshot_size),'Mega-Chip deep-call state serialization failed'
  assert c.lib.retro_unserialize(snapshot,snapshot_size),'Mega-Chip valid 18-byte stack state was rejected'
  large_rom=bytearray(words(0x1200))+bytes(8192-2)
  c.load(large_rom);c.run(1)
  snapshot_size=c.lib.retro_serialize_size();snapshot=C.create_string_buffer(snapshot_size)
  assert c.lib.retro_serialize(snapshot,snapshot_size),'Mega-Chip large-ROM state serialization failed'
  assert c.lib.retro_unserialize(snapshot,snapshot_size),'Mega-Chip state with ROM larger than its small-ROM cache was rejected'
  c.load(words(0xa400,0xc0ff,0xf055,0x6101,0xf11e,0x1202));c.run(1)
  randoms=[c.memory(0x400+i) for i in range(1000)]
  assert randoms[:256]!=randoms[256:512],'256-byte random cycle repeated'
  assert any(a<4 and b&3==0 for a,b in zip(randoms,randoms[1:])),'rejection sampling locked the next birth roll'
  c.load(words(0x0011,0x6000,0x7001,0xa300,0xf055,0x00e0,0x1204));c.run(5)
  assert c.memory(0x300)==5,'Mega CLS did not yield exactly one frame'
  c.load(words(0x0011,0x0101,0x2345,0x600a,0xf055,0x120a));c.run(1)
  assert c.memory(0x12345)==10,'24-bit addressing above 64 KiB failed'
  c.load(words(0x0011,0xf00a,0xa300,0xf055,0x1208))
  c.run(2);assert c.memory(0x300)==0
  c.keys={11};c.run(2);assert c.memory(0x300)==0,'key wait did not wait for release'
  c.keys=set();c.run(2);assert c.memory(0x300)==10,'key latch lost across frames'
  for looping in (False,True):
   rom=bytearray(words(0x0011,0x0100,0x0280,0x0203,0x0301,0x0401,0x0100,0x028c,0x6001,0x6101,0xd010,0x00e0,0x0100,0x0290,0x0600 if looping else 0x0601,0x6f0f,0xef9e,0x1220,0x0700,0x1226))
   rom.extend(bytes(0x80-len(rom)));rom.extend(bytes.fromhex('ff87ceebff96643cffe53935'));rom.extend(bytes([3,0,0,0]));rom.extend(bytes.fromhex('3e800000a000'));rom.extend(bytes([140,116])*80)
   c.load(rom);c.run(4);assert 0xe53935 in c.colors,'native color missing';assert any(c.nonzero),'PCM missing'
   assert c.nonzero[-1]==looping,('loop/one shot',c.nonzero)
   if looping:c.keys={15};c.run(2);assert not c.nonzero[-1],'0700 stop failed';c.keys=set()
   c.lib.retro_reset();c.run(2);assert any(c.nonzero[-2:]),'reset did not restart ROM'
 c.close();return dict(core='Mega-Chip' if mega else 'JAXE',clockRange=[60,500000],liveClock=True,timers=True,paletteChecked=mega,pcmChecked=mega,keyWaitChecked=mega,extendedAddressChecked=mega,randomCorrelationChecked=mega,stateClockChecked=True)
def auto_probe(path,mega,extension='ch8'):
 c=Core(path,mega,True)
 default=500000 if mega else 1000
 c.rate=b'1000'
 # Forty productive instructions precede a 60 Hz delay-timer poll loop.
 # The loop's FX07/SE/JUMP instructions must not inflate the productive count.
 prefix=[0x600a,0xf015]+[0x7101]*40
 poll_pc=0x200+len(prefix)*2
 ops=prefix+[0xf107,0x3100,0x1000|poll_pc,0x1200]
 c.load(words(*ops),extension);c.run(900 if not mega else 750)
 status=c.save_dir/'chip8-auto-ips.txt'
 assert status.is_file(),'automatic governor did not publish its current IPS'
 learned=int(status.read_text().strip())
 assert 60<=learned<1000,(mega,'timer-synchronized ROM did not converge from its initial IPS',learned)
 # A ROM without FX15/FX07 evidence must retain its architecture default.
 default=500000 if mega else 1000
 fallback=Core(path,mega,True);fallback.rate=str(default).encode();fallback.load(words(0x6001,0x7001,0x1202),extension);fallback.run(120)
 assert int((fallback.save_dir/'chip8-auto-ips.txt').read_text().strip())==default,(mega,'timerless ROM changed fallback')
 if mega:
  # Mega video is 50 Hz, while delay/sound timers still advance 60 ticks/s.
  c.auto=b'disabled';c.speed(500000)
  c.load(words(0xa300,0x6000,0x6107,0xf155,0x6033,0xf015,0xf107,0x3100,0x120c,0xa300,0xf155,0x120e))
  c.run(44)
  assert c.memory(0x301)==0,'Mega delay timer did not reach 60 Hz cadence across 50 Hz frames'
 c.close();fallback.close()
 return dict(core='Mega-Chip' if mega else 'JAXE',automatic=True,learnedIps=learned,timerlessFallback=default,busyWaitSkipped=True)
if __name__=='__main__':
 libdir=ROOT/'build/native/jni/arm64-v8a'
 runtime=libdir/'libc++_shared.so'
 if runtime.exists():C.CDLL(str(runtime),mode=C.RTLD_GLOBAL)
 result=[probe(libdir/'libjaxe.so',False),probe(Path(sys.argv[1]).resolve() if len(sys.argv)>1 else libdir/'libcadmium_mega.so',True),auto_probe(libdir/'libjaxe.so',False,'ch8'),auto_probe(libdir/'libjaxe.so',False,'sc8'),auto_probe(libdir/'libjaxe.so',False,'xo8'),auto_probe(Path(sys.argv[1]).resolve() if len(sys.argv)>1 else libdir/'libcadmium_mega.so',True,'mc8')]
 print(json.dumps(result,indent=2));(ROOT/'build/chip8-speed-verification.json').write_text(json.dumps(result,indent=2)+'\n')
