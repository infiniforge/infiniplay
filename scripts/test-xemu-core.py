#!/usr/bin/env python3
"""Check Xbox native dependency loading and Libretro initialization, without firmware."""
from pathlib import Path
from importlib import util
import ctypes as C, tempfile
ROOT=Path(__file__).resolve().parents[1]
stage=ROOT/'build/standalone-cores/jni/arm64-v8a'
C.CDLL(str(ROOT/'build/native/jni/arm64-v8a/libc++_shared.so'),mode=C.RTLD_GLOBAL)
pending=list(stage.glob('libplay_xemu_*.so'));loaded=[]
while pending:
 before=len(pending);errors={}
 for path in pending[:]:
  try:loaded.append(C.CDLL(str(path),mode=C.RTLD_GLOBAL));pending.remove(path)
  except OSError as error:errors[path.name]=str(error)
 if len(pending)==before:raise RuntimeError(errors)
spec=util.spec_from_file_location('native',ROOT/'scripts/test-native-cores.py');N=util.module_from_spec(spec);spec.loader.exec_module(N)
with tempfile.TemporaryDirectory(prefix='xemu-core-',dir=ROOT/'build') as directory:
 core=N.Core('xemu',Path(directory),{'xemu_renderer':'vulkan'})
 assert b'xemu' in core.info.name.lower(),core.info.name
 assert b'iso' in core.info.extensions,core.info.extensions
 assert core.lib.retro_api_version()==1
 core.close(loaded=False)
print('PASS xemu: packaged dependency closure loads, Libretro API v1, init/system-info/deinit; no BIOS or retail-game claim')
