#!/usr/bin/env python3
"""Run frame and touchscreen input checks against the compiled InfiniPlay host."""
import os
from pathlib import Path
import subprocess

root = Path(__file__).resolve().parents[1]
out = root / "build/touch-host"
out.mkdir(parents=True, exist_ok=True)
core = out / "frame-core.cpp"
core.write_text(r"""
#include "libretro.h"
#include "play_touch_input.h"

static unsigned trace, frames;

extern "C" {
unsigned play_probe_trace() { return trace; }
unsigned play_probe_frames() { return frames; }
void retro_run() {
    trace = (trace << 1) | playTouchInput.direction(22, false, false);
    ++frames;
}
void retro_init() {}
void retro_deinit() {}
unsigned retro_api_version() { return RETRO_API_VERSION; }
void retro_cheat_reset() {}
void retro_cheat_set(unsigned, bool, const char*) {}
void retro_get_system_info(retro_system_info*) {}
void retro_get_system_av_info(retro_system_av_info*) {}
void retro_set_controller_port_device(unsigned, unsigned) {}
void retro_reset() {}
size_t retro_serialize_size() { return 0; }
bool retro_serialize(void*, size_t) { return false; }
bool retro_unserialize(const void*, size_t) { return false; }
size_t retro_get_memory_size(unsigned) { return 0; }
void* retro_get_memory_data(unsigned) { return nullptr; }
bool retro_load_game(const retro_game_info*) { return true; }
void retro_unload_game() {}
void retro_set_video_refresh(retro_video_refresh_t) {}
void retro_set_environment(retro_environment_t) {}
void retro_set_audio_sample(retro_audio_sample_t) {}
void retro_set_audio_sample_batch(retro_audio_sample_batch_t) {}
void retro_set_input_poll(retro_input_poll_t) {}
void retro_set_input_state(retro_input_state_t) {}
}
""")
source = out / "probe.cpp"
source.write_text(r'''
#include "libretrodroid.h"
#include "play_touch_input.h"
#include "play_frame_stats.h"
#include "libretro.h"
#include <android/input.h>
#include <cassert>
#include <dlfcn.h>
#include <iostream>

int main(int argc, char** argv) {
    assert(argc == 2);
    libretrodroid::Input input;
    auto joy = [&](int id) { return input.getInputState(0, RETRO_DEVICE_JOYPAD, 0, id) != 0; };
    auto analog = [&](int stick, int axis) { return input.getInputState(0, RETRO_DEVICE_ANALOG, stick, axis); };
    auto& touch = playTouchInput;
    touch.reset();
    touch.setFps(60);

    // A down/up pair queued between core frames yields one press. A consumed swipe
    // cancels an unobserved tap. Physical input remains independently held.
    touch.setButton(0, 96, true, false, 0, false);
    touch.setButton(0, 96, false, false, 0, false);
    assert(!joy(RETRO_DEVICE_ID_JOYPAD_A) && touch.buttonPressMask() == 0);
    touch.advance();
    assert(joy(RETRO_DEVICE_ID_JOYPAD_A) && touch.buttonPressMask() == 1);
    assert(joy(RETRO_DEVICE_ID_JOYPAD_A));
    touch.advance();
    assert(!joy(RETRO_DEVICE_ID_JOYPAD_A) && touch.buttonPressMask() == 0);
    touch.setButton(0, 96, true, false, 0, false);
    touch.setButton(0, 96, false, false, 0, true);
    touch.advance();
    assert(!joy(RETRO_DEVICE_ID_JOYPAD_A) && touch.buttonPressMask() == 0);
    touch.setButton(0, 96, false, true, 0, true);
    for (int frame = 0; frame < 10; ++frame) {
        touch.advance();
        assert(joy(RETRO_DEVICE_ID_JOYPAD_A) && touch.buttonPressMask() == 1);
    }
    input.onKeyEvent(0, AKEY_EVENT_ACTION_DOWN, 96);
    touch.reset();
    assert(joy(RETRO_DEVICE_ID_JOYPAD_A) && touch.buttonPressMask() == 0);
    input.onKeyEvent(0, AKEY_EVENT_ACTION_UP, 96);
    assert(!joy(RETRO_DEVICE_ID_JOYPAD_A));

    // Rate alone never starts firing. The same pulse scheduler serves a held
    // Rapid Fire button and an Auto Press button at their independent rates.
    for (double fps : {50, 60}) {
        for (int manualRate : {4, 8, 12}) {
            touch.reset();
            touch.setFps(fps);
            touch.setButton(0, 96, false, false, manualRate, true);
            touch.setButton(63, 97, false, false, 12, true);
            int ratePulsesA = 0, ratePulsesB = 0;
            uint64_t previousRate = 0;
            for (int frame = 0; frame < fps * 5; ++frame) {
                touch.advance();
                assert(touch.buttonPressMask() == 0);
                assert(!joy(RETRO_DEVICE_ID_JOYPAD_A) && !joy(RETRO_DEVICE_ID_JOYPAD_B));
                const uint64_t rate = touch.fireRateMask();
                const uint64_t rising = rate & ~previousRate;
                ratePulsesA += rising & 1;
                ratePulsesB += rising >> 63;
                previousRate = rate;
            }
            assert(std::abs(ratePulsesA - manualRate * 5) <= 1 && std::abs(ratePulsesB - 60) <= 1);
            touch.setButton(0, 96, true, false, manualRate, false);
            touch.setButton(63, 97, false, true, 12, true);
            int aPulses = 0, bPulses = 0;
            bool lastA = false, lastB = false;
            for (int frame = 0; frame < fps * 5; ++frame) {
                touch.advance();
                bool a = joy(RETRO_DEVICE_ID_JOYPAD_A), b = joy(RETRO_DEVICE_ID_JOYPAD_B);
                assert(touch.buttonPressMask() == (uint64_t(a) | (uint64_t(b) << 63)));
                aPulses += a && !lastA;
                bPulses += b && !lastB;
                lastA = a;
                lastB = b;
            }
            assert(std::abs(aPulses - manualRate * 5) <= 1 && std::abs(bPulses - 60) <= 1);
            touch.setButton(0, 96, false, false, manualRate, false);
            touch.setButton(63, 97, false, false, 12, true);
            touch.advance();
            assert(touch.buttonPressMask() == 0);
            // A tap between frames still delivers one press at a selected rate.
            touch.setButton(0, 96, true, false, manualRate, false);
            touch.setButton(0, 96, false, false, manualRate, false);
            touch.advance();
            assert(touch.buttonPressMask() == 1 && joy(RETRO_DEVICE_ID_JOYPAD_A));
            touch.advance();
            assert(touch.buttonPressMask() == 0 && !joy(RETRO_DEVICE_ID_JOYPAD_A));
        }
    }

    // Pressing and releasing a button leaves the ring's phase alone.
    touch.reset();
    touch.setFps(60);
    touch.setButton(0, 96, false, false, 12, true);
    for (int frame = 0; frame < 3; ++frame) {
        touch.advance();
        assert(touch.fireRateMask() == 1 && touch.buttonPressMask() == 0);
    }
    touch.setButton(0, 96, true, false, 12, false);
    touch.advance();
    assert(touch.fireRateMask() == 0 && touch.buttonPressMask() == 1);
    touch.setButton(0, 96, false, false, 12, false);
    touch.advance();
    assert(touch.fireRateMask() == 0 && touch.buttonPressMask() == 0);
    touch.advance();
    assert(touch.fireRateMask() == 1 && touch.buttonPressMask() == 0);
    touch.setButton(0, 96, false, true, 0, true);
    touch.advance();
    assert(touch.fireRateMask() == 0 && touch.buttonPressMask() == 1);

    touch.reset();
    assert(touch.buttonPressMask() == 0 && touch.fireRateMask() == 0);

    // Independent fractional accumulators produce regularly spaced diagonal inputs.
    touch.reset();
    touch.setPad(0, .25, -.75);
    int ups = 0, rights = 0;
    for (int frame = 1; frame <= 120; ++frame) {
        touch.advance();
        assert(joy(RETRO_DEVICE_ID_JOYPAD_RIGHT) == (frame % 4 == 0));
        assert(!joy(RETRO_DEVICE_ID_JOYPAD_LEFT) && !joy(RETRO_DEVICE_ID_JOYPAD_DOWN));
        ups += joy(RETRO_DEVICE_ID_JOYPAD_UP);
        rights += joy(RETRO_DEVICE_ID_JOYPAD_RIGHT);
    }
    assert(ups == 90 && rights == 30);
    touch.setPad(0, 1, 0);
    for (int frame = 0; frame < 12; ++frame) {
        touch.advance();
        assert(joy(RETRO_DEVICE_ID_JOYPAD_RIGHT) && !joy(RETRO_DEVICE_ID_JOYPAD_UP));
    }
    touch.setPad(0, 0, 0);
    assert(!joy(RETRO_DEVICE_ID_JOYPAD_RIGHT));
    touch.setPad(0, .75, 0);
    touch.advance();
    touch.setPad(0, -.5, 0);
    touch.advance();
    assert(!joy(RETRO_DEVICE_ID_JOYPAD_RIGHT) && !joy(RETRO_DEVICE_ID_JOYPAD_LEFT));
    touch.advance();
    assert(joy(RETRO_DEVICE_ID_JOYPAD_LEFT));
    touch.setPad(0, 0, 0);
    touch.setPad(0, -.5, 0);
    touch.advance();
    assert(!joy(RETRO_DEVICE_ID_JOYPAD_LEFT));

    // Four-way transitions are atomic at the core, including PWM remnants.
    touch.reset();
    for (int frame=0; frame<1200; ++frame) {
        double x = frame%4<2 ? .6 : -.6;
        double y = frame%4<2 ? -.8 : .3;
        touch.setPad(0,x,y,true);
        touch.advance();
        int horizontal=joy(RETRO_DEVICE_ID_JOYPAD_LEFT)+joy(RETRO_DEVICE_ID_JOYPAD_RIGHT);
        int vertical=joy(RETRO_DEVICE_ID_JOYPAD_UP)+joy(RETRO_DEVICE_ID_JOYPAD_DOWN);
        assert(horizontal+vertical<=1);
    }
    // Shared key IDs must resolve to the active WonderSwan Y lane.
    touch.reset();touch.setPad(2,0,-1);touch.advance();
    assert(joy(RETRO_DEVICE_ID_JOYPAD_R2)); // Android 105: Y1/up
    assert(touch.directionMask() == (uint64_t{1} << 10));
    touch.reset();touch.setPad(3,1,-1);touch.advance();
    assert(analog(RETRO_DEVICE_INDEX_ANALOG_RIGHT,RETRO_DEVICE_ID_ANALOG_X)==32767);
    assert(analog(RETRO_DEVICE_INDEX_ANALOG_RIGHT,RETRO_DEVICE_ID_ANALOG_Y)==-32767);
    touch.reset();
    // Native analog stays proportional and the Virtual Boy's second lane is independent.
    input.onMotionEvent(0, libretrodroid::Input::MOTION_SOURCE_ANALOG_LEFT, .42f, -.61f);
    touch.setPad(0, 1, 0);
    touch.setPad(1, -1, -1);
    touch.advance();
    assert(analog(RETRO_DEVICE_INDEX_ANALOG_LEFT, RETRO_DEVICE_ID_ANALOG_X) == int(.42f * 32767));
    assert(analog(RETRO_DEVICE_INDEX_ANALOG_LEFT, RETRO_DEVICE_ID_ANALOG_Y) == int(-.61f * 32767));
    assert(joy(RETRO_DEVICE_ID_JOYPAD_RIGHT));
    assert(joy(RETRO_DEVICE_ID_JOYPAD_L2) && joy(RETRO_DEVICE_ID_JOYPAD_R2));
    assert(!joy(RETRO_DEVICE_ID_JOYPAD_L3) && !joy(RETRO_DEVICE_ID_JOYPAD_R3));
    input.onKeyEvent(0, AKEY_EVENT_ACTION_DOWN, 21);
    assert(joy(RETRO_DEVICE_ID_JOYPAD_LEFT) && !joy(RETRO_DEVICE_ID_JOYPAD_RIGHT));
    input.onKeyEvent(0, AKEY_EVENT_ACTION_UP, 21);

    // N64 C inputs and the Atari 5200 keyboard remain on their existing Libretro channels.
    touch.setButton(0, 1004, true, false, 0, false);
    touch.setButton(1, 2049, false, true, 0, true);
    touch.advance();
    assert(analog(RETRO_DEVICE_INDEX_ANALOG_RIGHT, RETRO_DEVICE_ID_ANALOG_X) == 32767);
    assert(input.getInputState(0, RETRO_DEVICE_KEYBOARD, 0, 49));
    touch.reset();
    touch.advance();
    assert(!joy(RETRO_DEVICE_ID_JOYPAD_RIGHT) && !joy(RETRO_DEVICE_ID_JOYPAD_L2));
    assert(analog(RETRO_DEVICE_INDEX_ANALOG_RIGHT, RETRO_DEVICE_ID_ANALOG_X) == 0);
    assert(!input.getInputState(0, RETRO_DEVICE_KEYBOARD, 0, 49));
    // One host step at 4x speed runs four core frames. A real retro_run probe
    // must see 0001 on each step, proving advancement happens inside the loop.
    auto& host = libretrodroid::LibretroDroid::getInstance();
    host.create(3, argv[1], ".", ".", {}, {}, 60, false, false, false, false, {}, "en");
    void* core = dlopen(argv[1], RTLD_NOW | RTLD_NOLOAD);
    assert(core);
    auto trace = reinterpret_cast<unsigned (*)()>(dlsym(core, "play_probe_trace"));
    auto frames = reinterpret_cast<unsigned (*)()>(dlsym(core, "play_probe_frames"));
    assert(trace && frames);
    touch.setPad(0, .25, 0);
    host.setFrameSpeed(4);
    playFrameStats.reset();
    host.step();
    host.step();
    assert(frames() == 8 && trace() == 0x11);
    auto timing = playFrameStats.snapshot();
    assert(timing[3] == 8 && std::abs(timing[2] - 133333333LL) < 100);
    host.handleAudioCallback(nullptr, 44100); // Count generated samples even with output disabled/absent.
    timing = playFrameStats.snapshot();
    assert(timing[5] == 1000000000LL && timing[6] == 44100);
    dlclose(core);
    host.destroy();
    assert(!touch.steering(22));
    std::cout << "PASS compiled host: taps, independent fire-rate indicators and autofire, frame-distributed diagonals, "
              << "opposing directions, native analog, mappings, reset and real batched retro_run calls\n";
}
''')
host = root / "third_party/libretrodroid/libretrodroid/src/main/cpp"
libs = Path(os.environ.get("PLAY_TEST_LIBS", root / "build/native/jni/arm64-v8a"))
includes = [
    "-I" + str(host), "-I" + str(host / "libretro/libretro-common/include"),
    "-I" + str(host / "oboe/include"), "-I" + str(root / "src/main/cpp"),
]
link = ["-L" + str(libs), "-llibretrodroid", "-Wl,--allow-shlib-undefined"]
subprocess.run([
    "clang++", "-std=c++17", *includes, "-fPIC", "-shared", str(core), *link,
    "-o", str(out / "frame-core.so"),
], check=True)
subprocess.run([
    "clang++", "-std=c++17", *includes, str(source), *link, "-ldl", "-o", str(out / "probe"),
], check=True)
env = dict(os.environ, LD_LIBRARY_PATH=str(libs) + ":" + os.environ.get("LD_LIBRARY_PATH", ""))
subprocess.run([str(out / "probe"), str(out / "frame-core.so")], env=env, check=True)
