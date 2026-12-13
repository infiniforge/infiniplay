#!/usr/bin/env python3
"""Probe new packaged cores using only original generated programs."""
from pathlib import Path
import ctypes as C, importlib.util, tempfile, struct
spec=importlib.util.spec_from_file_location('probes',Path(__file__).with_name('test-native-cores.py'))
p=importlib.util.module_from_spec(spec);spec.loader.exec_module(p)
runtime=C.CDLL(str(p.LIBS/'libc++_shared.so'),mode=C.RTLD_GLOBAL)
with tempfile.TemporaryDirectory() as tmp:
 d=Path(tmp)
 # Original 6809 infinite loop and reset vectors; no console BIOS/game payload.
 image=bytearray(8192);image[:2]=bytes.fromhex('20fe');image[-16:]=struct.pack('>8H',*([0xe000]*8))
 path=d/'original.vec';path.write_bytes(bytes(32768))
 core=p.Core('vecx',d)
 try:
  assert not core.load(path), 'Vectrex must reject missing system ROM'
  (d/'vecx.bin').write_bytes(image)
  assert core.load(path)
  core.run()
  assert path.read_bytes()==bytes(32768)
 finally:core.close()
 print('Vectrex: firmware gate, generated 6809 program, video/audio and state round trip passed',flush=True)
 for suffix,prefix in [('ch8',''),('sc8','00ff'),('xo8','00fff301')]:
  # Clear, draw a sprite, loop; SCHIP high-resolution and XO dual planes.
  start=0x200+len(bytes.fromhex(prefix))
  code=bytes.fromhex(prefix+'00e060006100a220d015')+struct.pack('>H',0x1000+start+10)
  data=code.ljust(32,b'\0')+bytes.fromhex('f0909090f0')
  path=d/('original.'+suffix);path.write_bytes(data)
  core=p.Core('jaxe',d)
  try:
   assert core.load(path)
   core.run()
   assert path.read_bytes()==data
  finally:core.close()
  print('JAXE: original '+suffix+' video/audio/state/source preservation passed')
 cart=bytearray(1024*1024);struct.pack_into('>I',cart,0x404,0x802000);cart[0x2000:0x2002]=bytes.fromhex('60fe')
 path=d/'original.j64';path.write_bytes(cart)
 core=p.Core('jaguar',d)
 try:
  assert core.load(path)
  core.run(audio=False)
  assert path.read_bytes()==cart
 finally:core.close()
 print('Jaguar: original looping 68000 cartridge frames/state/source preservation passed')
 path=d/'blank.iso';path.write_bytes(bytes(2048*512))
 core=p.Core('opera',d)
 try:
  core.lib.retro_set_controller_port_device.argtypes=[C.c_uint,C.c_uint]
  core.lib.lr_input_device_get.argtypes=[C.c_uint]
  core.lib.opera_pbus_buf.restype=C.c_void_p
  # Opera starts with no pad; mirror the session's explicit single-pad setup.
  assert core.lib.lr_input_device_get(0)==0
  for port in range(4):core.lib.retro_set_controller_port_device(port,1 if port==0 else 0)
  assert core.lib.lr_input_device_get(0)==1
  # Inspect the real peripheral bus after each Libretro input press/release.
  for key,expected in [(4,b'\x88\x00'),(5,b'\x90\x00'),(6,b'\x82\x00'),(7,b'\x84\x00'),
                       (1,b'\x81\x00'),(0,b'\x80\x80'),(8,b'\x80\x40'),
                       (10,b'\x80\x04'),(11,b'\x80\x08'),(3,b'\x80\x20'),(2,b'\x80\x10')]:
   core.keys={key};core.lib.lr_input_update(1)
   assert C.string_at(core.lib.opera_pbus_buf(),2)==expected,(key,'3DO input mismatch')
   core.keys=set();core.lib.lr_input_update(1)
   assert C.string_at(core.lib.opera_pbus_buf(),2)==b'\x80\x00'
  print('Opera: explicit joypad connection, all 11 directional/button inputs and releases reach actual peripheral bus',flush=True)
  assert core.load(path)
  core.run()
  assert path.stat().st_size==2048*512
 finally:core.close()
 print('Opera: open-source boot with blank generated disc frames/audio/state passed; no game compatibility claim')
 core=p.Core('saturn',d)
 try:
  assert not core.load(path), 'Saturn unexpectedly loaded content without its required BIOS'
 finally:core.close(False)
 print('Saturn: initialization and content rejection without BIOS passed')
