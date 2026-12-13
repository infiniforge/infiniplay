#!/usr/bin/env python3
"""Check ARM64 packaging, 16 KiB ELF segments and portable native dependencies."""
from pathlib import Path
import sys,zipfile,tempfile,subprocess,struct,re,os
ROOT=Path(__file__).resolve().parents[1]
apk=Path(sys.argv[1]) if len(sys.argv)>1 else ROOT/'InfiniPlay-debug.apk'
expected={'vecx','jaguar','opera','saturn','jaxe','quicknes','gambatte','fceumm','genesis','picodrive','pce','handy','stella','atari800','prosystem','snes9x','vb','geolith','mgba','ngp','wswan','pcsx','desmume','mupen64plus','ppsspp','citra','libretrodroid'}
names={'lib'+name+'.so'for name in expected}
# Explicitly declared Vault/Store/Sound native payloads; retain an exact inventory.
names.update({'libc++_shared.so','lib7-Zip-JBinding.so','libzstd-jni-1.5.7-11.so',
 'libinfiniext.so','libinfiniopenmpt.so','libopenmpt.so','libmpg123.so','libvorbis.so',
 'libvorbisfile.so','libogg.so','libinfinivlcpcm.so','libinfinismaf.so','libvlc.so','libvlcjni.so'})
allowed={'libc.so','libm.so','libdl.so','libz.so','liblog.so','libandroid.so','libEGL.so','libGLESv2.so','libGLESv3.so','libOpenSLES.so','libmediandk.so'}
with zipfile.ZipFile(apk) as z,tempfile.TemporaryDirectory(prefix='apk-check-',dir=ROOT/'build') as temp:
    native={name for name in z.namelist()if name.startswith('lib/')and name.endswith('.so')}
    required={'lib/arm64-v8a/'+name for name in names}
    assert native==required,(native-required,required-native)
    for name in sorted(native):
        data=z.read(name);assert data[:6]==b'\x7fELF\x02\x01'and struct.unpack_from('<H',data,18)[0]==183,name
        offset=struct.unpack_from('<Q',data,32)[0];size,count=struct.unpack_from('<HH',data,54)
        for i in range(count):
            segment=struct.unpack_from('<IIQQQQQQ',data,offset+i*size)
            if segment[0]==1:assert segment[7]>=16384 and segment[2]%16384==segment[3]%16384,(name,'unaligned LOAD')
        file=Path(temp)/Path(name).name;file.write_bytes(data);dynamic=subprocess.check_output(['readelf','-d',str(file)],text=True)
        deps=set(re.findall(r'\(NEEDED\).*\[([^]]+)\]',dynamic));assert deps<=allowed|names,(name,deps-(allowed|names))
        assert 'libc++_shared.so'not in deps or 'lib/arm64-v8a/libc++_shared.so'in native,(name,'missing C++ runtime')
        assert '/data/data/'not in dynamic,(name,'local runtime path')
        if name.endswith('/libc++_shared.so') and os.environ.get('TERMUX_VERSION'):
            def build_id(path):
                notes=subprocess.check_output(['readelf','-n',str(path)],text=True)
                return re.search(r'Build ID: (\w+)',notes).group(1)
            assert build_id(file)==build_id(ROOT/'build/native/jni/arm64-v8a/libc++_shared.so'), 'APK selected an older duplicate C++ runtime'
    import json
    assets=json.loads(z.read('assets/cores/ppsspp/manifest.json'))
    assert assets['revision'] and 'PPSSPP/compat.ini' in assets['files'] and 'PPSSPP/flash0/font/ltn0.pgf' in assets['files']
    assert all('assets/cores/ppsspp/'+path in z.namelist() for path in assets['files'])
    manifest=z.read('AndroidManifest.xml')
    for permission in ('MANAGE_EXTERNAL_STORAGE','READ_EXTERNAL_STORAGE','WRITE_EXTERNAL_STORAGE'):
        name='android.permission.'+permission
        assert name.encode()not in manifest and name.encode('utf-16le')not in manifest,('Unexpected storage permission',name)
    assert 'classes.dex'in z.namelist()and 'assets/notices.txt'in z.namelist()
    notices=z.read('assets/notices.txt').decode()
    assert 'Thank you to the Libretro project'in notices and 'Libretro API header license'in notices
    for label in ('PCSX-ReARMed','DeSmuME','PPSSPP','Citra','Boost Software License','Android Open Source Project','Jump3r'):
        assert label in notices, ('Missing core attribution/license',label)
    assert 'META-INF/libinfinisound/JUMP3R-LICENSE.txt' in z.namelist(), 'Missing MP3 encoder license'
print('APK verified: bundled cores, host, archive/audio libraries, ARM64, 16 KiB pages, portable native dependencies, Libretro acknowledgments and no broad storage permissions')
