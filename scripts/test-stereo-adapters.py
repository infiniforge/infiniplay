#!/usr/bin/env python3
"""Probe the generated NES shutter observer with original 6502 programs."""
import ctypes as C
import importlib.util
import struct
import tempfile
from pathlib import Path
spec=importlib.util.spec_from_file_location('native_probe',Path(__file__).with_name('test-native-cores.py'))
probe=importlib.util.module_from_spec(spec);spec.loader.exec_module(probe)
runtime=C.CDLL(str(probe.LIBS/'libc++_shared.so'),mode=C.RTLD_GLOBAL)
with tempfile.TemporaryDirectory() as directory:
    folder=Path(directory)
    for value in (0,2,0,2):
        rom=bytearray(b'NES\x1a'+bytes([1,1])+bytes(10)+bytes(24576))
        # LDA #value / STA $4016 / JMP $8005. Both reset and interrupt vectors enter our program.
        rom[16:24]=bytes([0xa9,value,0x8d,0x16,0x40,0x4c,0x05,0x80])
        rom[16+16384-6:16+16384]=struct.pack('<HHH',0x8000,0x8000,0x8000)
        path=folder/'shutter.nes';path.write_bytes(rom)
        core=probe.Core('fceumm',folder)
        try:
            assert core.load(path)
            for _ in range(3):core.lib.retro_run()
            core.lib.play_stereo_eye.restype=C.c_int
            assert core.lib.play_stereo_eye()==value//2
        finally:core.close()
    core=probe.Core('genesis',folder,{'genesis_plus_gx_system_hw':'master system'})
    try:
        core.lib.play_stereo_eye.restype=C.c_int
        assert core.lib.play_stereo_eye()==-1, 'ordinary SMS content must not be treated as stereo'
    finally:core.close(False)
print('PASS generated FCEUmm OUT1 observer and ordinary-SMS exclusion')
