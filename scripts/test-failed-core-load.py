#!/usr/bin/env python3
"""Exercise failed hardware loads and subsequent software loads in the real host."""
from pathlib import Path
import os
import subprocess

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'build/failed-core-load'
OUT.mkdir(parents=True, exist_ok=True)
(OUT / 'core.cpp').write_text(r'''
#include "libretro.h"
#include <cassert>
static retro_environment_t environment;
static bool reject = true;
static unsigned deinits, unloads, resets, destroys;
static void reset() { ++resets; }
static void destroy() { ++destroys; }
extern "C" {
void probe_reject(bool value) { reject=value; }
unsigned probe_count(unsigned i) { return i==0?deinits:i==1?unloads:i==2?resets:destroys; }
void retro_init() {}
void retro_deinit() { ++deinits; }
unsigned retro_api_version() { return RETRO_API_VERSION; }
void retro_get_system_info(retro_system_info* info) { *info={"failure fixture","1","bin",true,false}; }
void retro_get_system_av_info(retro_system_av_info* info) { *info={{16,16,16,16,1.0f},{60,44100}}; }
void retro_set_environment(retro_environment_t value) { environment=value; }
void retro_set_video_refresh(retro_video_refresh_t) {}
void retro_set_audio_sample(retro_audio_sample_t) {}
void retro_set_audio_sample_batch(retro_audio_sample_batch_t) {}
void retro_set_input_poll(retro_input_poll_t) {}
void retro_set_input_state(retro_input_state_t) {}
bool retro_load_game(const retro_game_info*) {
    if (!reject) return true;
    retro_hw_render_callback hardware{};
    hardware.context_type=RETRO_HW_CONTEXT_OPENGLES3;
    hardware.context_reset=reset; hardware.context_destroy=destroy;
    assert(environment(RETRO_ENVIRONMENT_SET_HW_RENDER,&hardware));
    static retro_disk_control_callback disk{};
    assert(environment(RETRO_ENVIRONMENT_SET_DISK_CONTROL_INTERFACE,&disk));
    return false;
}
void retro_unload_game() { ++unloads; }
void retro_run() {}
void retro_reset() {}
void retro_set_controller_port_device(unsigned,unsigned) {}
void retro_cheat_reset() {}
void retro_cheat_set(unsigned,bool,const char*) {}
size_t retro_serialize_size() { return 0; }
bool retro_serialize(void*,size_t) { return false; }
bool retro_unserialize(const void*,size_t) { return false; }
size_t retro_get_memory_size(unsigned) { return 0; }
void* retro_get_memory_data(unsigned) { return nullptr; }
}
''')
(OUT / 'probe.cpp').write_text(r'''
#include "libretrodroid.h"
#include "environment.h"
#include <cassert>
#include <dlfcn.h>
#include <fcntl.h>
#include <iostream>
#include <stdexcept>
extern "C" bool playHostHasSurface();
int main(int argc,char** argv) {
    assert(argc==2);
    void* library=dlopen(argv[1],RTLD_NOW); assert(library);
    auto reject=reinterpret_cast<void(*)(bool)>(dlsym(library,"probe_reject"));
    auto count=reinterpret_cast<unsigned(*)(unsigned)>(dlsym(library,"probe_count"));
    assert(reject && count);
    auto& host=libretrodroid::LibretroDroid::getInstance();
    auto& env=Environment::getInstance();
    auto create=[&] { host.create(3,argv[1],".",".",{},{},60,false,true,false,false,{},"en"); };
    auto clear=[&] {
        assert(!playHostHasSurface());
        assert(!env.getHwContextReset() && !env.getHwContextDestroy());
        assert(!env.isUseHwAcceleration() && !env.getRetroDiskControlCallback());
    };
    // All three public loading paths must unwind without unloading an absent game.
    for (unsigned mode=0;mode<3;++mode) {
        reject(true); create(); bool failed=false;
        try {
            if (mode==0) host.loadGameFromPath("/dev/null");
            if (mode==1) { int8_t byte=0;host.loadGameFromBytes(&byte,1); }
            if (mode==2) {
                std::vector<libretrodroid::VFSFile> files;
                files.emplace_back("fixture.bin",open("/dev/null",O_RDONLY));
                host.loadGameFromVirtualFiles(std::move(files));
            }
        } catch (const std::runtime_error&) { failed=true; }
        assert(failed); clear();
        assert(count(0)==mode*2+1 && count(1)==mode && count(2)==0 && count(3)==0);
        host.destroy(); host.destroy(); clear(); // Cleanup is safe even after failure.
        reject(false); create(); clear();
        host.loadGameFromPath("/dev/null"); clear();
        // No graphics context is marked ready until onSurfaceCreated succeeds.
        host.destroy(); clear();
        assert(count(0)==mode*2+2 && count(1)==mode+1 && count(2)==0 && count(3)==0);
    }
    dlclose(library);
    std::cout<<"PASS compiled host: three rejected hardware load paths, callback revocation, idempotent cleanup and subsequent software sessions\n";
}
''')
HOST = ROOT / 'third_party/libretrodroid/libretrodroid/src/main/cpp'
LIBS = Path(os.environ.get('PLAY_TEST_LIBS', ROOT / 'build/native/jni/arm64-v8a'))
include = ['-I'+str(HOST), '-I'+str(HOST/'libretro/libretro-common/include'), '-I'+str(HOST/'oboe/include')]
link = ['-L'+str(LIBS), '-llibretrodroid', '-Wl,--allow-shlib-undefined']
subprocess.run(['clang++','-std=c++17',*include,'-shared','-fPIC',str(OUT/'core.cpp'),'-o',str(OUT/'core.so')],check=True)
subprocess.run(['clang++','-std=c++17',*include,str(OUT/'probe.cpp'),*link,'-ldl','-o',str(OUT/'probe')],check=True)
env = dict(os.environ, LD_LIBRARY_PATH=str(LIBS)+':'+os.environ.get('LD_LIBRARY_PATH',''))
subprocess.run([str(OUT/'probe'),str(OUT/'core.so')],env=env,check=True,timeout=30)
