#!/usr/bin/env python3
"""Exercise the selected gun devices on generated NES/SNES programs through real cores."""
from pathlib import Path
import ctypes as C
import importlib.util
import struct, subprocess, tempfile
spec=importlib.util.spec_from_file_location('native_probe',Path(__file__).with_name('test-native-cores.py'))
probe=importlib.util.module_from_spec(spec);spec.loader.exec_module(probe)
runtime=C.CDLL(str(probe.LIBS/'libc++_shared.so'),mode=C.RTLD_GLOBAL)
with tempfile.TemporaryDirectory() as directory:
    folder=Path(directory)
    rom=bytearray(b'NES\x1a'+bytes([1,1])+bytes(10)+bytes(24576))
    rom[16:21]=bytes.fromhex('78d84c0280')
    rom[16+16384-6:16+16384]=struct.pack('<HHH',0x8000,0x8000,0x8000)
    nes=folder/'gun.nes';nes.write_bytes(rom)
    generator=folder/'generator'
    subprocess.run(['clang',str(probe.ROOT/'third_party/snes9x/tools/gen_framehash_rom.c'),'-o',str(generator)],check=True)
    snes=folder/'gun.sfc';subprocess.run([str(generator),str(snes)],check=True,stdout=subprocess.DEVNULL)
    sms=bytearray(32768);sms[:6]=bytes.fromhex('2130c03418fd');sms[0x7ff0:0x7ff8]=b'TMR SEGA';sms[0x7fff]=0x40
    phaser=folder/'gun.sms';phaser.write_bytes(sms)
    md=bytearray(65536);md[:8]=struct.pack('>II',0xff0000,0x200);md[0x100:0x110]=b'SEGA GENESIS    ';md[0x1f0:0x1f3]=b'USA';md[0x200:0x202]=bytes.fromhex('60fe')
    genesis=folder/'gun.md';genesis.write_bytes(md)
    for name,path,device,options in [('fceumm',nes,258,{'fceumm_zapper_mode':'clightgun','fceumm_show_crosshair':'enabled'}),('snes9x',snes,260,{}),('snes9x',snes,516,{}),('genesis',phaser,260,{'genesis_plus_gx_gun_input':'lightgun','genesis_plus_gx_gun_cursor':'enabled'}),('genesis',genesis,516,{'genesis_plus_gx_gun_input':'lightgun','genesis_plus_gx_gun_cursor':'enabled'}),('genesis',genesis,772,{'genesis_plus_gx_gun_input':'lightgun','genesis_plus_gx_gun_cursor':'enabled'})]:
        core=probe.Core(name,folder,options)
        port=0 if path==phaser else 1
        seen=set()
        def input_state(port,kind,index,key):
            seen.add((port,kind,key))
            return {13:-16384,14:16384,2:1}.get(key,0) if (kind&255)==4 else 0
        callback=probe.INPUT(input_state)
        core.lib.retro_set_input_state(callback)
        try:
            assert core.load(path)
            core.lib.retro_set_controller_port_device(port,device)
            for _ in range(4):core.lib.retro_run()
            assert any(p==port and (d&255)==4 and k==13 for p,d,k in seen),(name,device,seen)
            assert any(p==port and (d&255)==4 and k==14 for p,d,k in seen),(name,device,seen)
            assert any(p==port and (d&255)==4 and k==2 for p,d,k in seen),(name,device,seen)
            assert not any((d&255)==4 and k in (0,1) for p,d,k in seen),'Legacy relative gun coordinates still used'
        finally:core.close()
        print(f'PASS {name} device {device}: absolute aim and trigger queried on controller port {port+1}')
