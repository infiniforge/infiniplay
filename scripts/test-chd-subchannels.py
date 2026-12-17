#!/usr/bin/env python3
"""Generated CD-FLAC fixture round-trips raw sectors and nonstandard SUB through bundled readers."""
from pathlib import Path
import ctypes as C, os, subprocess, tempfile, struct, binascii, math
root=Path(__file__).resolve().parents[1]
encoder=root/'libraries/libinfinivault/vault-android/build/chdNative/arm64-v8a/libinfinichd.so'
libraries=root/'build/native/jni/arm64-v8a'
C.CDLL(str(libraries/'libc++_shared.so'),mode=C.RTLD_GLOBAL)
with tempfile.TemporaryDirectory(prefix='chd-subchannels-',dir=root/'build') as temporary:
    work=Path(temporary); original=bytearray()
    for sector_index in range(240):
        sector=bytearray(2352)
        if sector_index<80:
            sector[1:11]=bytes([255])*10;sector[15]=1
            sector[16:30]=b'SEGADISCSYSTEM';sector[16+0x20b]=0x64
        else:
            for sample in range(588):
                value=int(math.sin((sector_index*588+sample)*.03)*9000)
                struct.pack_into('<hh',sector,sample*4,value,-value)
        sub=bytearray(96);q=bytearray(12)
        q[0]=0x41 if sector_index<80 else 1;q[1]=sector_index//80+1;q[2]=1
        def bcd(value):return (value//10)*16+value%10
        for at,frame in [(3,sector_index%80),(7,sector_index+150)]:
            q[at:at+3]=bytes([bcd(frame//4500),bcd(frame//75%60),bcd(frame%75)])
        q[10:12]=(binascii.crc_hqx(q[:10],0)^65535).to_bytes(2,'big')
        sub[12:24]=q
        if sector_index==5:sub[24]=0x53
        if sector_index==6:sub[22]^=1
        original+=sector+sub
    raw=work/'disc.raw';raw.write_bytes(original)
    cue=work/'disc.cue'
    cue.write_text('FILE "disc.raw" BINARY\n TRACK 01 MODE1/2352 RW\n INDEX 01 00:00:00\n'
                   ' TRACK 02 AUDIO RW\n INDEX 01 00:01:05\n TRACK 03 AUDIO RW\n INDEX 01 00:02:10\n')
    chd=work/'disc.chd'
    env=os.environ.copy();env['LD_LIBRARY_PATH']=str(encoder.parent)
    subprocess.run([str(encoder),'createcd','-i',str(cue),'-o',str(chd),'-c','cdfl','-np','1'],
                   env=env,check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
    subprocess.run([str(encoder),'verify','-i',str(chd)],env=env,check=True,
                   stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
    hunk_bytes=struct.unpack_from('>I',chd.read_bytes(),56)[0]
    expected=bytearray(original)
    for start in range(80*2448,len(expected),2448):
        for at in range(start,start+2352,2):expected[at],expected[at+1]=expected[at+1],expected[at]
    for name in ('genesis','pce','pcsx'):
        core=C.CDLL(str(libraries/('lib'+name+'.so')))
        core.chd_open.argtypes=[C.c_char_p,C.c_int,C.c_void_p,C.POINTER(C.c_void_p)]
        core.chd_read.argtypes=[C.c_void_p,C.c_uint32,C.c_void_p]
        core.chd_close.argtypes=[C.c_void_p]
        handle=C.c_void_p()
        assert core.chd_open(str(chd).encode(),1,None,C.byref(handle))==0,name
        try:
            # Deliberately include backward seeks and track transitions.
            for hunk in [20,0,10,29,9,19,1,10]:
                data=C.create_string_buffer(hunk_bytes)
                assert core.chd_read(handle,hunk,data)==0,(name,hunk)
                assert data.raw==expected[hunk*hunk_bytes:(hunk+1)*hunk_bytes],(name,hunk,'changed bytes')
        finally:core.chd_close(handle)
        print(name+': random CHD reads preserve data, FLAC audio, extra R-W and invalid Q bytes')
    from importlib import util
    spec=util.spec_from_file_location("chd_native_checks",root/"scripts/test-native-cores.py")
    native=util.module_from_spec(spec);spec.loader.exec_module(native)
    core=native.Core("saturn",work,{})
    class Disc(C.Structure):pass
    Read=C.CFUNCTYPE(C.c_bool,C.POINTER(Disc),C.c_void_p,C.c_int32)
    Destroy=C.CFUNCTYPE(None,C.POINTER(Disc))
    Disc._fields_=[("read",Read),("pw",Read),("toc",C.c_void_p),("destroy",Destroy)]
    core.lib.CDAccess_Open.argtypes=[C.c_char_p,C.c_bool]
    core.lib.CDAccess_Open.restype=C.POINTER(Disc)
    disc=core.lib.CDAccess_Open(str(chd).encode(),False)
    assert disc,"Saturn rejected CD-FLAC CHD"
    try:
        for frame in (0,79,80,159,160,239,5,6):
            output=C.create_string_buffer(2448)
            assert disc.contents.read(disc,output,frame)
            assert output.raw[:2352]==original[frame*2448:frame*2448+2352],("saturn",frame)
            sub=original[frame*2448+2352:(frame+1)*2448]
            interleaved=bytearray(96)
            for channel in range(8):
                for bit in range(96):
                    interleaved[bit]|=((sub[channel*12+bit//8]>>(7-bit%8))&1)<<(7-channel)
            assert output.raw[2352:]==interleaved,("saturn subchannels",frame)
        gaps=work/'gaps.cue'
        gaps.write_text('FILE "disc.raw" BINARY\n TRACK 01 MODE1/2352 RW\n INDEX 01 00:00:00\n'
                        ' TRACK 02 AUDIO RW\n INDEX 00 00:01:00\n INDEX 01 00:01:05\n'
                        ' TRACK 03 AUDIO RW\n INDEX 00 00:02:05\n INDEX 01 00:02:10\n')
        gapped=work/'gaps.chd'
        subprocess.run([str(encoder),'createcd','-i',str(gaps),'-o',str(gapped),'-c','cdfl','-np','1'],
                       env=env,check=True,stdout=subprocess.DEVNULL,stderr=subprocess.DEVNULL)
        gap_disc=core.lib.CDAccess_Open(str(gapped).encode(),False)
        assert gap_disc,"Saturn rejected stored CHD pregaps"
        try:
            for frame in (0,74,75,79,80,154,155,159,160,239):
                output=C.create_string_buffer(2448)
                assert gap_disc.contents.read(gap_disc,output,frame)
                assert output.raw[:2352]==original[frame*2448:frame*2448+2352],("stored pregap",frame)
        finally:gap_disc.contents.destroy(gap_disc)
    finally:disc.contents.destroy(disc);core.close(loaded=False)
    print("saturn: CHD reader preserves sector bytes at track transitions and random seeks")
    class File(C.Structure):
        _fields_=[("fp",C.c_void_p),("size",C.c_size_t),("pos",C.c_int64)]
    class Track(C.Structure):
        _fields_=[("number",C.c_uint8),("type",C.c_int),("file",C.c_uint8),
                  ("lba",C.c_uint32),("frames",C.c_uint32),("offset",C.c_size_t),
                  ("mode",C.c_uint16),("payload",C.c_uint8)]
    class Image(C.Structure):
        _fields_=[("fp",C.c_void_p),("pos",C.c_int64),("chd",C.c_void_p),
                  ("sectorSize",C.c_int),("sectorOffset",C.c_int),("blocks",C.c_size_t),
                  ("fileCount",C.c_int),("files",File*100),("trackCount",C.c_int),
                  ("swap",C.c_bool),("tracks",Track*100)]
    core=native.Core("opera",work,{})
    image=Image()
    core.lib.retro_cdimage_open_chd.argtypes=[C.c_char_p,C.POINTER(Image)]
    core.lib.retro_cdimage_close.argtypes=[C.POINTER(Image)]
    core.lib.retro_cdimage_read_sector.argtypes=[C.POINTER(Image),C.c_size_t,C.c_void_p,C.c_size_t]
    core.lib.retro_cdimage_read_sector.restype=C.c_ssize_t
    assert core.lib.retro_cdimage_open_chd(str(chd).encode(),C.byref(image))==0
    try:
        for frame in (0,79,5,6):
            data=C.create_string_buffer(2048)
            assert core.lib.retro_cdimage_read_sector(C.byref(image),frame,data,2048)==2048
            assert data.raw==original[frame*2448+16:frame*2448+16+2048],("opera",frame)
    finally:core.lib.retro_cdimage_close(C.byref(image));core.close(loaded=False)
    print("opera: CHD data-sector addressing matches original bytes")
print('Generated CHD preservation checks passed')
