#!/usr/bin/env python3
"""Exercise Dolphin-style geometry-only timing changes through the compiled host."""
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
HOST = ROOT / "third_party/libretrodroid/libretrodroid/src/main/cpp"
LIBS = Path(os.environ.get("PLAY_TEST_LIBS", ROOT / "build/native/jni/arm64-v8a")).resolve()
CORE = r"""
#include "libretro.h"
#include <cassert>

static retro_environment_t environment;
static double settled;
static unsigned runs, queries;
static bool running;
static void context() {}

extern "C" {
void probe_target(double hz) {
    settled = hz;
    runs = queries = 0;
}
unsigned probe_queries() { return queries; }
unsigned probe_runs() { return runs; }
void retro_init() {}
void retro_deinit() {}
unsigned retro_api_version() { return RETRO_API_VERSION; }
void retro_get_system_info(retro_system_info* info) {
    *info = {"Dolphin", "timing probe", "dol", true, false};
}
void retro_get_system_av_info(retro_system_av_info* info) {
    assert(!running && "The host must query timing after retro_run returns");
    ++queries;
    *info = {{16,16,16,16,1.0f}, {runs && settled != 25 ? settled : 2*settled, 48000}};
}
void retro_set_environment(retro_environment_t value) { environment = value; }
void retro_set_video_refresh(retro_video_refresh_t) {}
void retro_set_audio_sample(retro_audio_sample_t) {}
void retro_set_audio_sample_batch(retro_audio_sample_batch_t) {}
void retro_set_input_poll(retro_input_poll_t) {}
void retro_set_input_state(retro_input_state_t) {}
bool retro_load_game(const retro_game_info*) {
    retro_hw_render_callback hw{};
    hw.context_type = RETRO_HW_CONTEXT_OPENGLES3;
    hw.context_reset = hw.context_destroy = context;
    return environment(RETRO_ENVIRONMENT_SET_HW_RENDER, &hw);
}
void retro_unload_game() {}
void retro_run() {
    running = true;
    if (++runs == 1) {
        // A full explicit update must win over a stale AV getter when a
        // geometry-only event follows during the very same retro_run call.
        if (settled == 25) {
            retro_system_av_info actual = {{16,16,16,16,1.0f}, {25,48000}};
            assert(environment(RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO, &actual));
        }
        // Only the geometry is a valid payload for this notification. Deliberately
        // put unrelated values after it to catch accidental full-AV interpretation.
        struct { retro_game_geometry geometry; retro_system_timing unrelated; }
            event = {{16,16,16,16,1.0f}, {17, 8000}};
        assert(environment(RETRO_ENVIRONMENT_SET_GEOMETRY, &event.geometry));
    }
    running = false;
}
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
"""

PROBE = r"""
#include "libretrodroid.h"
#include "play_frame_stats.h"
#include <EGL/egl.h>
#include <cassert>
#include <chrono>
#include <cmath>
#include <dlfcn.h>
#include <iostream>

int main(int argc, char** argv) {
    assert(argc == 2);
    auto display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    assert(eglInitialize(display,nullptr,nullptr));
    EGLConfig config;
    EGLint count;
    const EGLint attrs[] = {EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,
                            EGL_OPENGL_ES3_BIT,EGL_NONE};
    assert(eglChooseConfig(display,attrs,&config,1,&count) && count);
    const EGLint size[] = {EGL_WIDTH,16,EGL_HEIGHT,16,EGL_NONE};
    const EGLint version[] = {EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE};
    auto surface = eglCreatePbufferSurface(display,config,size);
    auto context = eglCreateContext(display,config,EGL_NO_CONTEXT,version);
    assert(surface && context && eglMakeCurrent(display,surface,surface,context));

    auto* lib = dlopen(argv[1],RTLD_NOW);
    assert(lib);
    auto target = reinterpret_cast<void(*)(double)>(dlsym(lib,"probe_target"));
    auto queries = reinterpret_cast<unsigned(*)()>(dlsym(lib,"probe_queries"));
    auto runs = reinterpret_cast<unsigned(*)()>(dlsym(lib,"probe_runs"));
    assert(target && queries && runs);

    auto& host = libretrodroid::LibretroDroid::getInstance();
    auto test = [&](double hz, float screen, unsigned speed) {
        const unsigned expectedQueries = hz == 25 ? 0 : 1;
        target(hz);
        std::cout << "Loading " << 2*hz << " Hz fixture, display " << screen << std::endl;
        host.create(3,argv[1],".",".",{},{},screen,false,false,false,false,{},"en");
        host.loadGameFromPath("/dev/null");
        host.onSurfaceCreated();
        host.onSurfaceChanged(16,16);
        host.setFrameSpeed(speed);
        const unsigned before = queries();
        assert(before && std::abs(playFrameStats.getRate()-2*hz) < 0.001);
        std::cout << "Processing first timing event" << std::endl;
        host.step();
        std::cout << "Timing " << 2*hz << " -> " << playFrameStats.getRate()
                  << " Hz, screen " << screen << " Hz, speed " << speed << "x" << std::endl;
        assert(std::abs(playFrameStats.getRate()-hz) < 0.001);
        assert(queries() == before+expectedQueries && runs() == speed);
        const auto start = playFrameStats.snapshot();
        const auto now = std::chrono::steady_clock::now();
        constexpr int steps = 24;
        for (int n = 0; n < steps; ++n) host.step();
        const double wall = std::chrono::duration<double>(
            std::chrono::steady_clock::now()-now).count();
        const auto end = playFrameStats.snapshot();
        const auto calls = end[3]-start[3];
        assert(queries() == before+expectedQueries && "No AV polling between geometry events");
        assert(end[4] == std::llround(hz*1000) && end[3] == runs());
        assert(end[2]-start[2] == calls * std::llround(1e9/hz));
        assert(calls >= steps*speed && calls % speed == 0);
        if (screen == 60) {
            // The OS supplies vsync in this mode. Each step must run exactly
            // the requested multiplier, even after switching away from 119 Hz.
            assert(calls == steps*speed);
        } else {
            // On a 90 Hz surface neither mode uses vsync. Detect a synchronizer
            // still running at the pre-boot double rate without relying on exact sleeps.
            assert(wall >= 0.80 * steps/hz);
        }
        std::cout << "PASS " << calls << " calls in " << wall << " s; "
                  << queries()-before << " AV requery" << std::endl;
        host.destroy();
    };
    test(60000.0/1001.0,90,1);
    test(50,90,2);
    test(60000.0/1001.0,60,2);
    test(25,90,1);
    dlclose(lib);
    eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
    eglDestroyContext(display,context);
    eglDestroySurface(display,surface);
    eglTerminate(display);
}
"""

with tempfile.TemporaryDirectory(prefix="runtime-timing-", dir=ROOT/"build") as temp:
    work = Path(temp)
    (work/"core.cpp").write_text(CORE)
    (work/"probe.cpp").write_text(PROBE)
    includes = ["-I"+str(p) for p in (ROOT/"src/main/cpp", HOST, HOST/"oboe/include",
                                      HOST/"libretro/libretro-common/include")]
    subprocess.run(["clang++","-std=c++17",*includes,"-fPIC","-shared",str(work/"core.cpp"),
                    "-o",str(work/"core.so")],check=True)
    # Link Android's system EGL explicitly. The Termux linker also sees Mesa.
    subprocess.run(["clang++","-std=c++17",*includes,str(work/"probe.cpp"),"-L"+str(LIBS),
                    "-llibretrodroid","/system/lib64/libEGL.so","-ldl","-Wl,--allow-shlib-undefined",
                    "-o",str(work/"probe")],check=True)
    env = dict(os.environ, LD_LIBRARY_PATH=str(LIBS)+":/system/lib64:"+os.environ.get("LD_LIBRARY_PATH",""))
    subprocess.run([str(work/"probe"),str(work/"core.so")],env=env,check=True,timeout=20)
