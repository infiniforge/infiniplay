#!/usr/bin/env python3
"""Actual Genesis Plus GX CUE reader: original generated fixture only, no BIOS/game."""
from pathlib import Path
import ctypes as C,subprocess,os,tempfile
ROOT=Path(__file__).resolve().parents[1]
libs=ROOT/'build/native/jni/arm64-v8a'
C.CDLL(str(libs/'libc++_shared.so'),mode=C.RTLD_GLOBAL)
core=C.CDLL(str(libs/'libgenesis.so'))
core.cdd_load.argtypes=[C.c_char_p,C.c_void_p];core.cdd_load.restype=C.c_int
classes=[ROOT/'play-core/build/classes/java/test',ROOT/'play-core/build/classes/java/main',ROOT/'libraries/libinfinivault/disc-core/build/classes/java/main']
with tempfile.TemporaryDirectory(prefix='cd-path-',dir=ROOT/'build') as directory:
 paths=subprocess.check_output(['java','-cp',os.pathsep.join(map(str,classes)),'com.infiniplay.core.CdBootSmoke',directory],text=True).splitlines()
 results=[]
 for path in paths:
  header=C.create_string_buffer(0x210)
  try:results.append((core.cdd_load(path.encode(),header),header.raw.startswith(b'SEGADISCSYSTEM')))
  finally:core.cdd_unload()
 assert results[0]==(0,False),('Fixture no longer reproduces the legacy filename failure',results)
 assert results[1]==(1,True),('Private short CUE aliases did not preserve a bootable Sega CD data header',results)
 print('Sega CD: actual CUE reader rejects long original name; accepts the same bytes with short private aliases')

 assert results[2]==(1,True),('Normalized cdrdao TOC did not preserve a bootable Sega CD data header',results)
 print('cdrdao TOC: normalized raw data/audio and gaps accepted by actual Sega CD CUE reader')
