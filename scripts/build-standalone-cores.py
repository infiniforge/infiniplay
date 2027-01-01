#!/usr/bin/env python3
"""Build large upstream CMake projects in isolated caches, without editing their sources."""
from pathlib import Path
import argparse, os, shutil, subprocess
from importlib import util
view_spec = util.spec_from_file_location("source_view", Path(__file__).with_name("source-view.py"))
view_module = util.module_from_spec(view_spec)
view_spec.loader.exec_module(view_module)
try:
    import fcntl
except ImportError:
    fcntl = None
ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument('--ndk')
parser.add_argument('--core', choices=['ppsspp','citra','flycast','dolphin','play_ps2','xemu'])
parser.add_argument('--configure-only', action='store_true')
args = parser.parse_args()
termux = not args.ndk and 'TERMUX_VERSION' in os.environ
base = ROOT / 'build/standalone-cores'
stage = base / 'jni/arm64-v8a'
stage.mkdir(parents=True, exist_ok=True)
common = ['-DCMAKE_POLICY_VERSION_MINIMUM=3.5', '-DCMAKE_BUILD_TYPE=Release',
          '-DCMAKE_POSITION_INDEPENDENT_CODE=ON', '-DBUILD_SHARED_LIBS=OFF',
          '-DCMAKE_SHARED_LINKER_FLAGS=-L/system/lib64 -Wl,-z,max-page-size=16384 -Wl,--no-undefined' if termux else '-DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384 -Wl,--no-undefined',
          '-DCMAKE_C_FLAGS_RELEASE=-O2 -DNDEBUG', '-DCMAKE_CXX_FLAGS_RELEASE=-O2 -DNDEBUG']
if termux:
    prefix = Path(os.environ['PREFIX'])
    shim = base/'ndk-compat/sources/android/cpufeatures'
    shim.parent.mkdir(parents=True, exist_ok=True)
    if not shim.exists(): shim.symlink_to(ROOT/'third_party/ndk-cpufeatures', target_is_directory=True)
    common += ['-DANDROID_PLATFORM_LEVEL=26', '-DPLAY_TERMUX=ON', '-DANDROID_NDK='+str(base/'ndk-compat'), '-DANDROID=ON', '-DANDROID_ABI=arm64-v8a', '-DANDROID_PLATFORM=android-26',
               '-DCMAKE_C_FLAGS=-DANDROID -I'+str(prefix/'include'), '-DCMAKE_CXX_FLAGS=-DANDROID -I'+str(prefix/'include'),
               '-DCMAKE_LIBRARY_PATH=/system/lib64', '-DCMAKE_INSTALL_PREFIX='+str(base/'install')]
else:
    if not args.ndk: raise SystemExit('Pass --ndk /path/to/android-ndk for desktop builds')
    common += ['-DCMAKE_TOOLCHAIN_FILE='+str(Path(args.ndk)/'build/cmake/android.toolchain.cmake'),
               '-DANDROID_ABI=arm64-v8a', '-DANDROID_PLATFORM=android-26', '-DANDROID_STL=c++_static']
configs = {
 'flycast': ['-DCMAKE_PROJECT_flycast_libretro_INCLUDE='+str(ROOT/'src/main/cpp/standalone-overrides.cmake'), '-DLIBRETRO=ON', '-DUSE_GLES=ON', '-DUSE_VULKAN=OFF', '-DUSE_OPENMP=OFF',
             '-DUSE_HOST_LIBZIP=OFF', '-DUSE_HOST_LIBCHDR=OFF', '-DUSE_LUA=OFF', '-DUSE_BREAKPAD=OFF'],
 'dolphin': ['-DLIBRETRO=ON', '-DENABLE_QT=OFF', '-DENABLE_NOGUI=OFF', '-DENABLE_TESTS=OFF',
             '-DENABLE_VULKAN=OFF', '-DENABLE_CUBEB=OFF', '-DENABLE_ALSA=OFF', '-DENABLE_PULSEAUDIO=OFF',
             '-DENABLE_SDL=OFF', '-DENABLE_LLVM=OFF', '-DUSE_MGBA=OFF', '-DUSE_RETRO_ACHIEVEMENTS=OFF',
             '-DUSE_DISCORD_PRESENCE=OFF', '-DUSE_UPNP=OFF', '-DENABLE_AUTOUPDATE=OFF',
             '-DENABLE_ANALYTICS=OFF', '-DENCODE_FRAMEDUMPS=OFF', '-DUSE_SYSTEM_LIBS=OFF'],
 'play_ps2': ['-DCMAKE_PROJECT_Play_INCLUDE='+str(ROOT/'src/main/cpp/standalone-overrides.cmake'), '-DBUILD_LIBRETRO_CORE=ON', '-DBUILD_PLAY=OFF', '-DBUILD_TESTS=OFF',
              '-DWITH_SYSTEM_ZLIB=ON', '-DTARGET_PLATFORM_ANDROID=ON', '-DUSE_GLES=ON', '-DENABLE_AMAZON_S3=OFF',
              '-DCMAKE_DISABLE_FIND_PACKAGE_ICUUC=ON', '-DCMAKE_DISABLE_FIND_PACKAGE_OpenSSL=ON', '-DCMAKE_DISABLE_FIND_PACKAGE_SQLite3=ON', '-DCMAKE_DISABLE_FIND_PACKAGE_BZip2=ON'],
 'ppsspp': ['-DCMAKE_DISABLE_FIND_PACKAGE_X11=ON', '-DLIBRETRO=ON', '-DUSING_GLES2=ON', '-DUSING_EGL=ON', '-DUSING_FBDEV=ON', '-DUSE_FFMPEG=ON',
            '-DUSE_SYSTEM_FFMPEG=OFF', '-DUSE_SYSTEM_SNAPPY=OFF', '-DUSE_SYSTEM_LIBPNG=OFF',
            '-DUSE_SYSTEM_LIBZIP=OFF', '-DUSE_SYSTEM_ZSTD=OFF', '-DUSE_SYSTEM_LIBCHDR=OFF',
            '-DUSE_SYSTEM_MINIUPNPC=OFF', '-DUSE_SYSTEM_RAPIDJSON=OFF', '-DUSING_X11_VULKAN=OFF',
            '-DUSE_WAYLAND_WSI=OFF', '-DHEADLESS=OFF', '-DUNITTEST=OFF', '-DATLAS_TOOL=OFF',
            '-DUSE_DISCORD=OFF', '-DARM64=ON'],
 'citra': ['-DCMAKE_PROJECT_citra_INCLUDE='+str(ROOT/'src/main/cpp/standalone-overrides.cmake'), '-DENABLE_LIBRETRO=ON', '-DENABLE_QT=OFF', '-DENABLE_SDL2=OFF', '-DENABLE_TESTS=OFF',
           '-DENABLE_WEB_SERVICE=OFF', '-DENABLE_SCRIPTING=OFF', '-DENABLE_CUBEB=OFF',
           '-DENABLE_OPENAL=OFF', '-DENABLE_LIBUSB=OFF', '-DENABLE_DEDICATED_ROOM=OFF',
           '-DCITRA_ENABLE_BUNDLE_TARGET=OFF', '-DENABLE_LTO=OFF', '-DCITRA_USE_PRECOMPILED_HEADERS=ON',
           '-DCITRA_WARNINGS_AS_ERRORS=OFF', '-DENABLE_OPT=OFF', '-DENABLE_COMPATIBILITY_LIST_DOWNLOAD=OFF']
}
for name, options in configs.items():
    if args.core and args.core != name: continue
    lock = (base/(name+'.lock')).open('w')
    if fcntl is not None: fcntl.flock(lock,fcntl.LOCK_EX)
    source = ROOT/'third_party'/name
    revision = subprocess.check_output(['git','rev-parse','HEAD'],cwd=source,text=True).strip()
    if name in ('flycast', 'dolphin', 'play_ps2'):
        # Large native cores may have locally deleted tracked build inputs in
        # initialized nested dependencies. Reconstruct them only in generated
        # source views, leaving third-party working trees and indexes untouched.
        source = view_module.source_view(source, ROOT/('build/native-source/'+name+'-complete'))
    if name == 'dolphin':
        # Dolphin's retro_deinit does not release the UI and input services that
        # retro_load_game can start before rejecting media. Do not call normal
        # unload here: no CPU thread or alternate signal stack has run yet.
        original = (source/'Source/Core/DolphinLibretro/Boot.cpp').read_text()
        start = original.index('bool retro_load_game(const struct retro_game_info* game)')
        end = original.index('bool retro_load_game_special(', start)
        load = original[start:end]
        init = '  Libretro::FrameTiming::Init();'
        input_init = '  Libretro::Input::Init(wsi);'
        assert load.count(init) == load.count(input_init) == 1, 'Pinned Dolphin init changed'
        assert load.index('  Libretro::Log::Init();') < load.index(init) < load.index(input_init)
        before, after = load.split(input_init)
        assert before.count('return false;') == 2 and after.count('return false;') == 1
        assert after.index('if (!BootManager::BootCore(') < after.index('return false;')
        before = before.replace('return false;', 'return play_failed_load(false);')
        after = after.replace('return false;', 'return play_failed_load(true);')
        before = before.replace(init, """  const auto play_failed_load = [](bool input_started) {
    if (input_started)
      Libretro::Input::Shutdown();
    Libretro::VR::Shutdown();
    Libretro::Log::Shutdown();
    if (input_started)
      UICommon::ShutdownControllers();
    UICommon::Shutdown();
    Libretro::ResetDiskControlState();
    return false;
  };

""" + init)
        patched = original[:start] + before + input_init + after + original[end:]
        adapter = ROOT/'build/native-source/play-dolphin-boot.cpp'
        if not adapter.exists() or adapter.read_text() != patched:
            adapter.write_text(patched)
        options = [*options,
                   '-DCMAKE_PROJECT_dolphin-emu_INCLUDE='+str(ROOT/'src/main/cpp/standalone-overrides.cmake'),
                   '-DPLAY_DOLPHIN_BOOT='+str(adapter)]
    if name == 'play_ps2':
        # Keep the relative Zstandard source path inside the completed view;
        # otherwise CMake follows the linked parent back into the incomplete checkout.
        build_cmake = source/'deps/Dependencies/build_cmake'
        original_build_cmake = (ROOT/'third_party/play_ps2/deps/Dependencies/build_cmake').resolve()
        if build_cmake.is_symlink():
            build_cmake.unlink()
            build_cmake.mkdir()
            for child in original_build_cmake.iterdir():
                target = build_cmake/child.name
                if child.name == 'zstd_zlibwrapper':
                    target.mkdir()
                    for item in child.iterdir():
                        if item.name != 'CMakeLists.txt': item.symlink_to(item.resolve(), target_is_directory=item.is_dir())
                    text = (child/'CMakeLists.txt').read_text()
                    text = text.replace('${CMAKE_CURRENT_SOURCE_DIR}/../../zstd', '${CMAKE_SOURCE_DIR}/deps/Dependencies/zstd')
                    (target/'CMakeLists.txt').write_text(text)
                else:
                    target.symlink_to(child.resolve(), target_is_directory=child.is_dir())
    if name == 'ppsspp':
        # Upstream's version script only recognizes .git directories, not submodule files.
        # Use its supported no-update marker with the authoritative pinned commit.
        version_file = base/name/'git-version.cpp'
        version_file.parent.mkdir(parents=True,exist_ok=True)
        version_source = 'const char *PPSSPP_GIT_VERSION = "'+revision+'";\n#define PPSSPP_GIT_VERSION_NO_UPDATE 1\n'
        if not version_file.exists() or version_file.read_text()!=version_source: version_file.write_text(version_source)
    if name == 'citra':
        # This upstream CMake assumes .git is a directory and installs a developer hook.
        # Use a source view with only that hook block removed; never modify the gitlink.
        complete = view_module.source_view(source, ROOT/'build/native-source/citra-complete')
        view = ROOT/'build/native-source/citra'
        view.mkdir(parents=True, exist_ok=True)
        for child in complete.iterdir():
            if child.name in ('.git', 'CMakeLists.txt'): continue
            target = view/child.name
            if target.is_symlink() and os.readlink(target) != str(child): target.unlink()
            if not target.exists(): target.symlink_to(child, target_is_directory=child.is_dir())
        cmake = (complete/'CMakeLists.txt').read_text()
        start = cmake.index('if(NOT EXISTS ${PROJECT_SOURCE_DIR}/.git/hooks/pre-commit)')
        end = cmake.index('endif()', start)+len('endif()')
        patched = cmake[:start]+cmake[end:]
        project_file = view/'CMakeLists.txt'
        if not project_file.exists() or project_file.read_text()!=patched: project_file.write_text(patched)
        gitdir = subprocess.check_output(['git','rev-parse','--absolute-git-dir'],cwd=source,text=True).strip()
        git_file = view/'.git'
        reference = 'gitdir: '+gitdir+'\n'
        if not git_file.exists() or git_file.read_text()!=reference: git_file.write_text(reference)
        # Bionic also exposes GNU strerror_r when _GNU_SOURCE is enabled.
        error_source = (complete/'src/common/error.cpp').read_text()
        needle = '#if defined(__GLIBC__) &&'
        assert error_source.count(needle)==1, 'Pinned Citra error adapter changed'
        error_source = error_source.replace(needle, '#if (defined(__GLIBC__) || defined(__BIONIC__)) &&')
        error_file = ROOT/'build/native-source/citra-error.cpp'
        if not error_file.exists() or error_file.read_text()!=error_source: error_file.write_text(error_source)
        options = [*options, '-DPLAY_PATCHED_CITRA_ERROR='+str(error_file)]
        metadata_changed = False
        for filename in ('GIT-COMMIT','GIT-TAG'):
            metadata = view/filename
            value = revision+'\n'
            if not metadata.exists() or metadata.read_text()!=value:
                metadata.write_text(value)
                metadata_changed = True
        # Citra's generated revision is part of its save-state header, so UNKNOWN is unsafe.
        if metadata_changed: (base/name/'src/common/scm_rev.cpp').unlink(missing_ok=True)
        source = view
    if name == 'play_ps2':
        original=(source/'Source/ui_libretro/main_libretro.cpp').read_text()
        needle='Framework::PathUtils::SetFilesDirPath(getenv("EXTERNAL_STORAGE"));'
        assert original.count(needle)==1, 'Pinned Play! directory contract changed'
        original=original.replace(needle, 'const char* saveDirectory = nullptr;\n\tg_environ_cb(RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY, &saveDirectory);\n\tif(!saveDirectory) throw std::runtime_error("Missing private save directory");\n\tFramework::PathUtils::SetFilesDirPath(saveDirectory);')
        needle='m_virtualMachine = new CPS2VM();'
        assert original.count(needle)==1, 'Pinned Play! VM setup changed'
        original=original.replace(needle, needle+'\n\tconst char* gameSaves = nullptr;\n\tg_environ_cb(RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY, &gameSaves);\n\tif(!gameSaves) throw std::runtime_error("Missing game save directory");\n\tfor(const auto& binding : std::vector<std::pair<const char*,const char*>>{{PREF_PS2_MC0_DIRECTORY,"mc0"},{PREF_PS2_MC1_DIRECTORY,"mc1"},{PREF_PS2_HDD_DIRECTORY,"hdd"},{PREF_PS2_HOST_DIRECTORY,"host"}}) {\n\t\tauto path=fs::path(gameSaves)/binding.second;\n\t\tFramework::PathUtils::EnsurePathExists(path);\n\t\tCAppConfig::GetInstance().SetPreferencePath(binding.first,path);\n\t}')
        adapter=ROOT/'build/native-source/play-ps2-main.cpp'
        adapter.parent.mkdir(parents=True,exist_ok=True)
        if not adapter.exists() or adapter.read_text()!=original: adapter.write_text(original)
        disk_source=(source/'Source/DiskUtils.cpp').read_text()
        needle='std::make_unique<Framework::CPosixFileStream>(imagePathString.c_str(), O_RDONLY)'
        assert disk_source.count(needle)==1, 'Pinned Play! image stream changed'
        disk_source=disk_source.replace(needle,'std::make_unique<Framework::CStdStream>(imagePathString.c_str(), "rb")')
        disk_adapter=ROOT/'build/native-source/play-ps2-disc.cpp'
        if not disk_adapter.exists() or disk_adapter.read_text()!=disk_source: disk_adapter.write_text(disk_source)
        ee_source=(source/'Source/ee/EeExecutor.cpp').read_text()
        needle='ptrdiff_t addr = reinterpret_cast<uint8*>(ptr) - m_ram;'
        assert ee_source.count(needle)==1, 'Pinned Play! protection handler changed'
        ee_source=ee_source.replace(needle, 'uintptr_t faultAddress = static_cast<uintptr_t>(ptr);\n\tuintptr_t ramAddress = reinterpret_cast<uintptr_t>(m_ram);\n#if defined(__ANDROID__) && defined(__aarch64__)\n\t// Android strips allocation tags from siginfo.si_addr.\n\tfaultAddress &= 0x00ffffffffffffffULL;\n\tramAddress &= 0x00ffffffffffffffULL;\n#endif\n\tptrdiff_t addr = static_cast<intptr_t>(faultAddress) - static_cast<intptr_t>(ramAddress);')
        ee_adapter=ROOT/'build/native-source/play-ps2-ee.cpp'
        if not ee_adapter.exists() or ee_adapter.read_text()!=ee_source: ee_adapter.write_text(ee_source)
        options=[*options,'-DPLAY_PS2_MAIN='+str(adapter),'-DPLAY_PS2_DISC='+str(disk_adapter),'-DPLAY_PS2_EE='+str(ee_adapter)]
    out = base / name
    subprocess.run(['cmake', '-S', str(source), '-B', str(out), '-G', 'Ninja', *common, *options], check=True)
    if args.configure_only:
        lock.close()
        continue
    core_target = {'play_ps2':'play_libretro'}.get(name, name+'_libretro')
    subprocess.run(['cmake', '--build', str(out), '--target', core_target, '--parallel', os.environ.get('PLAY_NATIVE_JOBS', '2')], check=True)
    files = list(out.rglob(core_target+'*.so'))
    assert len(files)==1, (name, files)
    target=stage/('lib'+name+'.so')
    shutil.copy2(files[0], target)
    if name in ('flycast','dolphin','play_ps2'):
        strip_tool='llvm-strip' if termux else str(Path(args.ndk)/'toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip')
        subprocess.run([strip_tool,'--strip-unneeded',str(target)],check=True)
    if termux: subprocess.run(['patchelf', '--remove-rpath', str(target)], check=True)
    lock.close()

if not args.core or args.core=='xemu':
    command=['python3',str(ROOT/'scripts/build-xemu-core.py')]
    if args.ndk: command+=['--ndk',args.ndk]
    if args.configure_only: command+=['--configure-only']
    subprocess.run(command,check=True)
