#!/usr/bin/env python3
"""Native ABI/boot probes using generated original programs, no retail media or BIOS."""
from pathlib import Path
from importlib import util
import ctypes as C,struct,tempfile,subprocess,sys,shutil
ROOT=Path(__file__).resolve().parents[1]
def module(name,file):
 spec=util.spec_from_file_location(name,ROOT/'scripts'/file);m=util.module_from_spec(spec);spec.loader.exec_module(m);return m
N=module('native','test-native-cores.py');E=module('egl','profile-egl.py')
def elf(machine,entry,words,word_size=4):
 data=bytearray(8192);data[:16]=b'\x7fELF'+bytes([1,1,1])+bytes(9)
 struct.pack_into('<HHIIIIIHHHHHH',data,16,2,machine,1,entry,52,128,0,52,32,1,40,1,0)
 struct.pack_into('<IIIIIIII',data,52,1,4096,entry,entry,4096,4096,7,4096)
 for i,word in enumerate(words):struct.pack_into('<I' if word_size==4 else '<H',data,4096+i*word_size,word)
 return data

def probe(name):
 C.CDLL(str(N.LIBS/'libc++_shared.so'),mode=C.RTLD_GLOBAL)
 with tempfile.TemporaryDirectory(prefix='modern-core-',dir=ROOT/'build') as temp:
  root=Path(temp);hardware=E.Hardware()
  variables={'reicast_hle_bios':'enabled','reicast_internal_resolution':'640x480','dolphin_renderer':'Hardware'}
  core=N.Core(name,root,variables,hardware)
  N.check(core.info.name and core.info.extensions,'Missing Libretro system info')
  if name=='flycast':
   content=elf(42,0x8c010000,[0xaffe,0x0009],2);path=root/'original.elf'
  elif name=='play_ps2':
   content=elf(8,0x00100000,[0x08040000,0]);path=root/'original.elf'
  else:
   shutil.copytree(ROOT/'build/generated/core-assets/cores/dolphin/dolphin-emu',root/'dolphin-emu')
   content=bytearray(0x120);struct.pack_into('>I',content,0,0x100);struct.pack_into('>I',content,0x48,0x80003100);struct.pack_into('>I',content,0x90,0x20);struct.pack_into('>I',content,0xe0,0x80003100);struct.pack_into('>I',content,0x100,0x48000000);path=root/'original.dol'
  path.write_bytes(content)
  # A CPU-only loop deliberately leaves the video registers unconfigured.
  video=N.VIDEO(lambda data,w,h,pitch:None);core.callbacks.append(video);core.lib.retro_set_video_refresh(video)
  N.check(core.load(path),name+' rejected original test executable')
  hardware.reset()
  for _ in range(10):core.lib.retro_run()
  N.check(not core.shutdown,name+' requested shutdown')
  core.close();hardware.close();hardware.release()
  print('PASS',name,'native init, generated executable load, GLES reset, 10 core calls and teardown',flush=True)
if __name__=='__main__':
 if len(sys.argv)>1:probe(sys.argv[1])
 else:
  for name in ('flycast','dolphin'):subprocess.run([sys.executable,__file__,name],check=True,timeout=120)
