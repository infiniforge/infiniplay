#!/usr/bin/env python3
"""Exercise the selected gun devices on generated NES/SNES programs through real cores."""
from pathlib import Path
import ctypes as C
import importlib.util
import struct, subprocess, tempfile, zlib
spec=importlib.util.spec_from_file_location('native_probe',Path(__file__).with_name('test-native-cores.py'))
probe=importlib.util.module_from_spec(spec);spec.loader.exec_module(probe)
runtime=C.CDLL(str(probe.LIBS/'libc++_shared.so'),mode=C.RTLD_GLOBAL)
def with_crc(content, offset, target):
    """Make original test bytes exercise a known CRC row, without game content."""
    content=bytearray(content);content[offset:offset+4]=bytes(4)
    base=zlib.crc32(content);basis={}
    for bit in range(32):
        changed=bytearray(content);changed[offset+bit//8]^=1<<(bit%8)
        value=zlib.crc32(changed)^base;mask=1<<bit
        while value:
            pivot=value.bit_length()-1
            if pivot not in basis:
                basis[pivot]=(value,mask);break
            row,rowmask=basis[pivot];value^=row;mask^=rowmask
    delta=target^base;mask=0
    while delta:
        row,rowmask=basis[delta.bit_length()-1];delta^=row;mask^=rowmask
    content[offset:offset+4]=mask.to_bytes(4,'little')
    assert zlib.crc32(content)==target
    return content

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

    # Exercise actual content recognition rather than just selected controllers.
    cases=[]
    nes2=bytearray(rom);nes2[7]=8;nes2[15]=8
    cases.append(('fceumm','nes2.nes',nes2,(1<<16)|258))
    nes_crc=bytearray(rom);nes_crc[16:]=with_crc(nes_crc[16:],0x100,0x24598791)
    cases.append(('fceumm','nes-crc.nes',nes_crc,(1<<16)|258))
    cases.append(('fceumm','unknown.nes',rom,0))
    cases.append(('genesis','phaser.sms',with_crc(sms,0x100,0x5fc74d2a),260))
    cases.append(('genesis','unknown.sms',sms,0))
    for title,device in [('MENACER',516),('LETHAL ENFORCERS',772),('INFINI TEST',0)]:
        content=bytearray(md);content[0x150:0x180]=title.encode().ljust(48,b' ')
        cases.append(('genesis',title+'.md',content,((1<<16)|device) if device else 0))
    for title,device in [('SUPER SCOPE 6',260),('LETHAL ENFORCERS',516),('INFINI TEST',0)]:
        content=bytearray(snes.read_bytes());content[0x7fc0:0x7fd5]=title.encode().ljust(21,b' ')
        cases.append(('snes9x',title+'.sfc',content,((1<<16)|device) if device else 0))
    # CRC-only matches outside the older core's title compatibility list.
    for crc,device in [(0x52948f3c,260),(0xaa6ee29c,516)]:
        content=with_crc(snes.read_bytes(),0x7000,crc)
        cases.append(('snes9x',hex(crc)+'.sfc',content,(1<<16)|device))
    for name,filename,content,expected in cases:
        path=folder/filename;path.write_bytes(content)
        options={'genesis_plus_gx_gun_input':'lightgun','fceumm_zapper_mode':'clightgun'}
        core=probe.Core(name,folder,options)
        try:
            assert core.load(path),(name,filename,'load')
            query=core.lib.play_detect_lightgun;query.restype=C.c_int
            actual=query();assert actual==expected,(name,filename,hex(actual),hex(expected))
            # Manual Off must not destroy the recommendation used when returning to Auto.
            core.lib.retro_set_controller_port_device(0,1)
            core.lib.retro_set_controller_port_device(1,1)
            assert query()==expected,(name,filename,'override lost recommendation')
            if expected:
                port=expected>>16;device=expected&0xffff;seen=set()
                def automatic_input(p,d,i,k):
                    seen.add((p,d,k));return 0
                callback=probe.INPUT(automatic_input);core.lib.retro_set_input_state(callback)
                core.lib.retro_set_controller_port_device(port,device)
                for _ in range(4):core.lib.retro_run()
                assert any(p==port and (d&255)==4 and k==13 for p,d,k in seen),(name,filename,'Auto did not poll gun')
        finally:core.close()
        print(f'PASS Auto {name} {filename}: detected {expected:#x}, preserved through manual Off')
