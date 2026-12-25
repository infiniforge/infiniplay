#!/usr/bin/env python3
"""Check ARM64 packaging, 16 KiB ELF segments and portable native dependencies."""
from pathlib import Path
import sys,zipfile,tempfile,subprocess,struct,re,os,json
ROOT=Path(__file__).resolve().parents[1]
apk=Path(sys.argv[1]) if len(sys.argv)>1 else ROOT/'InfiniPlay-debug.apk'
expected={'vemulator','vecx','jaguar','opera','saturn','jaxe','cadmium_mega','quicknes','gambatte','fceumm','genesis','picodrive','pce','handy','stella','atari800','prosystem','snes9x','vb','geolith','mgba','ngp','wswan','pcsx','desmume','mupen64plus','ppsspp','citra','flycast','dolphin','play_ps2','xemu','libretrodroid'}
names={'lib'+name+'.so'for name in expected}
xemu_dependencies=json.loads((ROOT/'build/standalone-cores/xemu-dependencies.json').read_text())
assert xemu_dependencies.pop('xemu_libretro.so')=='libxemu.so'
assert all(re.fullmatch(r'libplay_xemu_[a-zA-Z0-9_]+\.so',name) for name in xemu_dependencies.values())
names.update(xemu_dependencies.values())
# Explicitly declared Vault/Store/Sound native payloads; retain an exact inventory.
names.update({'libc++_shared.so','lib7-Zip-JBinding.so','libzstd-jni-1.5.7-11.so',
 'libinfiniext.so','libinfiniopenmpt.so','libopenmpt.so','libmpg123.so','libvorbis.so',
 'libvorbisfile.so','libogg.so','libinfinivlcpcm.so','libinfinismaf.so','libvlc.so','libvlcjni.so'})
allowed={'libc.so','libm.so','libdl.so','libz.so','liblog.so','libandroid.so','libEGL.so','libGLESv2.so','libGLESv3.so','libOpenSLES.so','libmediandk.so','libvulkan.so'}
def dex_defines_class(data, descriptor):
    def uint(offset):
        return struct.unpack_from('<I', data, offset)[0]

    # Follow class_defs -> type_ids -> string_ids. A type reference alone
    # does not make a manifest component available to Android at startup.
    strings, types = uint(60), uint(68)
    count, classes = uint(96), uint(100)
    for i in range(count):
        type_id = uint(classes + 32 * i)
        offset = uint(strings + 4 * uint(types + 4 * type_id))
        while data[offset] & 0x80:
            offset += 1
        if data.startswith(descriptor + b'\0', offset + 1):
            return True
    return False

with zipfile.ZipFile(apk) as z,tempfile.TemporaryDirectory(prefix='apk-check-',dir=ROOT/'build') as temp:
    startup_provider = b'Lcom/infinifolder/storage/SharedFileProvider;'
    dex_files = (z.read(name) for name in z.namelist() if re.fullmatch(r'classes\d*\.dex', name))
    assert any(dex_defines_class(data, startup_provider) for data in dex_files), (
        'APK is missing the shared file provider declared in its manifest'
    )
    native={name for name in z.namelist()if name.startswith('lib/')and name.endswith('.so')}
    required={'lib/arm64-v8a/'+name for name in names} | {'lib/arm64-v8a/libinfinichd.so'}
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
        if name.endswith('/liblibretrodroid.so'):
            for entry in ('touchButton', 'touchPad', 'resetTouchInput'):
                assert ('Java_com_infiniplay_NativeScreens_' + entry).encode() in data, ('Missing touch input host entry', entry)
        if name.endswith('/libc++_shared.so') and os.environ.get('TERMUX_VERSION'):
            def build_id(path):
                notes=subprocess.check_output(['readelf','-n',str(path)],text=True)
                return re.search(r'Build ID: (\w+)',notes).group(1)
            assert build_id(file)==build_id(ROOT/'build/native/jni/arm64-v8a/libc++_shared.so'), 'APK selected an older duplicate C++ runtime'
    import json
    assets=json.loads(z.read('assets/cores/ppsspp/manifest.json'))
    assert assets['revision'] and 'PPSSPP/compat.ini' in assets['files'] and 'PPSSPP/flash0/font/ltn0.pgf' in assets['files']
    assert all('assets/cores/ppsspp/'+path in z.namelist() for path in assets['files'])
    controller_root = ROOT / 'src/main/assets'
    controller_files = {
        'assets/' + path.relative_to(controller_root).as_posix(): path
        for path in (controller_root / 'controllers').rglob('*') if path.is_file()
    }
    packed_controllers = {
        name for name in z.namelist() if name.startswith('assets/controllers/') and not name.endswith('/')
    }
    assert controller_files.keys() == packed_controllers, (
        'Controller asset inventory mismatch', sorted(controller_files.keys() - packed_controllers),
        sorted(packed_controllers - controller_files.keys()),
    )
    for name, path in controller_files.items():
        assert z.read(name) == path.read_bytes(), ('Controller asset bytes differ', name)
    controller_layouts = json.loads(z.read('assets/controllers/layouts.json'))
    for profile in controller_layouts['profiles'].values():
        for control in profile['controls'].values():
            assert 'assets/controllers/' + control['svg'] in packed_controllers, control['svg']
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
print('APK verified: bundled cores, host, archive/audio libraries, ARM64, 16 KiB pages, portable native dependencies, controller artwork, shared file provider, Libretro acknowledgments and no broad storage permissions')
