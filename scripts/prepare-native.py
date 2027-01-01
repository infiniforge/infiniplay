#!/usr/bin/env python3
"""Generate the small documented host patch without modifying pinned library checkouts."""
from pathlib import Path
import re
def write(path,text):
    if not path.is_file() or path.read_text()!=text:
        path.write_text(text)
ROOT=Path(__file__).resolve().parents[1]
out=ROOT/'build/native-source';out.mkdir(parents=True,exist_ok=True)
generated_input_header=out/'input.h'
if generated_input_header.exists(): generated_input_header.unlink()
source=ROOT/'third_party/libretrodroid/libretrodroid/src/main/cpp/video.cpp'
s=source.read_text()
needle='        glDrawArrays(GL_TRIANGLES, 0, 6);'
assert s.count(needle)==1, 'Pinned host draw path changed'
s=s.replace('#include "video.h"', '#include "video.h"\n#include "play_presentation.h"\n#include "play_screens.h"')
s=s.replace("    isDirty = false;", "    const bool playFreshStereoFrame = isDirty;\n    isDirty = false;", 1)
s=s.replace("    const bool playFreshStereoFrame = isDirty;\n    isDirty = false;", "    const bool playFreshStereoFrame = isDirty;\n    PlayPresentationState playArrayState(rendersInVideoCallback());\n    isDirty = false;", 1)
s=s.replace('    printGLString("Version", GL_VERSION);', '    playStereoActive = false;\n    printGLString("Version", GL_VERSION);', 1)
s=s.replace(needle,'''        if (isLastPass && playStereoDraw(renderer->getTexture(),getTextureWidth(),getTextureHeight(),shader.gvPositionHandle,shader.gvCoordinateHandle,vertices[1]<vertices[3],playFreshStereoFrame)) {
        } else if (isLastPass && playScreenCount==2) {
            playDrawScreens(shader.gvPositionHandle,shader.gvCoordinateHandle,vertices[1]<vertices[3]);
        } else glDrawArrays(GL_TRIANGLES,0,6);''')
# Sample only a few hardware frames; no full-frame downloads or per-frame logging.
s=s.replace('    updateProgram();\n    for (int i = 0;', '    playVideoTrace("core-texture",renderer->getTexture(),getTextureWidth(),getTextureHeight());\n    updateProgram();\n    for (int i = 0;', 1)
s=s.replace('        glDisableVertexAttribArray(shader.gvPositionHandle);', '        playVideoTrace("screen",0,videoLayout.getScreenWidth(),videoLayout.getScreenHeight());\n        glDisableVertexAttribArray(shader.gvPositionHandle);', 1)
# Core VBO bindings must not turn host client-array pointers into buffer offsets.
needle='        glVertexAttribPointer(shader.gvPositionHandle, 2, GL_FLOAT, GL_FALSE, 0, vertices.data());'
assert s.count(needle)==1, 'Pinned host vertex setup changed'
s=s.replace(needle,'        glBindBuffer(GL_ARRAY_BUFFER, 0);\n'+needle)
write(out/'video.cpp',s)
# Read only the explicit upstream source lists, not every implementation file.
for name,prefix in [('quicknes','.'),('gambatte','libgambatte/src')]:
    root=ROOT/'third_party'/name
    s=(root/'Makefile.common').read_text()
    source_lines=[]
    for match in re.finditer(r'^SOURCES_C(?:XX)?\s*:=\s*\\\n(.*?)(?=\n\s*\n|\Z)',s,re.M|re.S):
        source_lines += re.findall(r'\$\(CORE_DIR\)/[^\s\\]+\.(?:cpp|c)',match.group(1))
    if name=='gambatte':
        source_lines += re.findall(r'\$\(LIBRETRO_COMM_DIR\)/[^\s\\]+\.c',s)
    paths=[]
    for item in source_lines:
        item=item.replace('$(CORE_DIR)',prefix).replace('$(LIBRETRO_COMM_DIR)','libgambatte/libretro-common')
        p=(root/item).resolve();assert p.is_file(), p
        paths.append(str(p))
    write(out/(name+'-sources.cmake'),'set('+name.upper()+'_SOURCES\n'+''.join('  "'+p+'"\n' for p in dict.fromkeys(paths))+')\n')
    assert len(paths)>20, name

# FCEUmm: same explicit base configuration as Makefile.common (no HD/NTSC extras).
root=ROOT/'third_party/fceumm'
s=(root/'Makefile.common').read_text()
base=s[s.index('SOURCES_C +=',s.index('endif',s.index('ifeq ($(HAVE_NTSC)'))):].split('ifeq ($(HAVE_HDPACK)',1)[0]
compat=s.split('ifneq ($(STATIC_LINKING)',1)[1]
paths=list((root/'src/boards').glob('*.c'))+list((root/'src/input').glob('*.c'))
for item in re.findall(r'\$\(CORE_DIR\)/[^\s\\]+\.c',base)+re.findall(r'\$\(LIBRETRO_COMM_DIR\)/[^\s\\]+\.c',compat):
    paths.append(root/item.replace('$(CORE_DIR)','src').replace('$(LIBRETRO_COMM_DIR)','src/drivers/libretro/libretro-common'))
assert all(p.is_file() for p in paths)
# Observe expansion-port OUT1 without replacing controller behavior.
nes_input=root/'src/input.c'
text=nes_input.read_text()
needle4016='static DECLFW(B4016)\n{'
assert needle4016 in text
text=text.replace(needle4016,'static int play_glasses_out1 = 0;\n__attribute__((visibility("default"))) int play_stereo_eye(void) { return play_glasses_out1; }\n'+needle4016+'\n    play_glasses_out1 = (V >> 1) & 1;')
write(out/'stereo-nes-input.c',text)
paths=[out/'stereo-nes-input.c' if p==nes_input else p for p in paths]
write(out/'fceumm-sources.cmake' ,'set(FCEUMM_SOURCES\n'+''.join('  "'+str(p.resolve())+'"\n' for p in paths)+')\n')

import subprocess
subprocess.run(["python3",str(ROOT/"scripts/prepare-extra-cores.py")],check=True)
subprocess.run(["python3",str(ROOT/"scripts/apply-n64-bob.py")],check=True)

# Advance exactly once per core frame, including frames batched by fast-forward.
source=ROOT/'third_party/libretrodroid/libretrodroid/src/main/cpp/libretrodroid.cpp'
s=source.read_text().replace('#include "libretrodroid.h"', '#include "libretrodroid.h"\n#include "play_touch_input.h"\n#include "play_vulkan.h"\n#include "play_diagnostics.h"\n#include "play_frame_stats.h"\n#include <cstdio>')
# Failed loads must revoke callbacks before releasing their library. A later
# software core must never inherit Dolphin's hardware context or disk callbacks.
s=s.replace('#include "play_frame_stats.h"', '#include "play_frame_stats.h"\nstatic std::atomic<bool> playHostSurfaceReady{false};\nextern "C" bool playHostHasSurface() { return playHostSurfaceReady.load(); }\nextern "C" JNIEXPORT jboolean JNICALL Java_com_infiniplay_NativeScreens_surfaceReady(JNIEnv*, jclass) { return playHostHasSurface(); }', 1)
needle='    LOGD("Performing libretrodroid create");'
assert s.count(needle)==1
s=s.replace(needle, needle+'\n    Environment::getInstance().deinitialize();\n    VFS::getInstance().deinitialize();')
needle='        LOGE("Cannot load game. Leaving.");'
assert s.count(needle)==3, 'Pinned content load paths changed'
s=s.replace(needle, needle+"""
        // A rejected load has no game to unload or hardware context to destroy.
        core->retro_deinit();
        Environment::getInstance().deinitialize();
        VFS::getInstance().deinitialize();
        resetGlobalVariables();
""")
needle='        Environment::getInstance().getHwContextReset()();\n    }'
assert s.count(needle)==1
s=s.replace(needle, needle+'\n    playHostSurfaceReady = true;')
# Prefer the host VFS header to the identically named libretro-common header.
s=s.replace('#include "vfs/vfs.h"','#include "'+str(source.parent/'vfs/vfs.h')+'"')
needle='    for (size_t i = 0; i < frames * frameSpeed; i++)\n        core->retro_run();'
assert s.count(needle)==1
s=s.replace(needle, '''    for (size_t i = 0; i < frames * frameSpeed; i++) {
        playTouchInput.advance();
        core->retro_run();
        playEmulatedFrames.fetch_add(1, std::memory_order_relaxed);
        playFrameStats.completed();
    }''')
needle='    fpsSync = std::make_unique<FPSSync>(system_av_info.timing.fps, screenRefreshRate);'
assert s.count(needle)==1
s=s.replace(needle, '    playTouchInput.setFps(system_av_info.timing.fps);\n    playFrameStats.setRate(system_av_info.timing.fps);\n    playFrameStats.setSampleRate(system_av_info.timing.sample_rate);\n    playFrameStats.consumeRateChange();\n    playFrameStats.takeTimingRefresh();\n'+needle)
needle='void LibretroDroid::pause() {'
assert s.count(needle)==1
s=s.replace(needle, needle+'\n    playTouchInput.reset();')
needle='void LibretroDroid::resetGlobalVariables() {'
assert s.count(needle)==1
s=s.replace(needle, needle+'\n    playHostSurfaceReady = false;\n    playTouchInput.reset();\n    playFrameStats.reset();')
needle='void LibretroDroid::destroy() {\n    std::lock_guard<std::mutex> lock(coreLock);'
assert s.count(needle)==1
s=s.replace(needle, needle+'\n    playHostSurfaceReady = false;\n    playTouchInput.reset();\n    if (!core) return;')
needle='        video->onNewFrame(data, width, height, pitch);'
assert s.count(needle)==1
s=s.replace(needle,'        data = playVulkanFrame(data, width, height, pitch);\n        playFrameStats.video(data != nullptr);\n'+needle)
# Flycast builds its Maple devices while loading content, before the GL surface exists.
needle='    core->retro_init();'
assert s.count(needle)==1
s=s.replace(needle,needle+"""
    retro_system_info playControllerInfo{};
    core->retro_get_system_info(&playControllerInfo);
    if (playControllerInfo.library_name && std::string(playControllerInfo.library_name) == "Flycast") {
        for (unsigned port = 0; port < 4; ++port)
            core->retro_set_controller_port_device(port, port == 0 ? RETRO_DEVICE_JOYPAD : RETRO_DEVICE_NONE);
        playDiagnosticCoreLog(1, "Flycast controllers initialized before content: Port A joypad, Ports B-D disconnected");
    }
""")
# Honor runtime PAL/NTSC or core interval changes before the next paced step.
needle='    unsigned frames = 1;'
assert s.count(needle)==1
s=s.replace(needle,"""    const auto playApplyTiming = [&] {
        if (!playFrameStats.consumeRateChange()) return;
        const double fps = playFrameStats.getRate();
        fpsSync = std::make_unique<FPSSync>(fps, screenRefreshRate);
        playTouchInput.setFps(fps);
        char message[180];
        std::snprintf(message,sizeof(message),"timing.applied target_hz=%.6f display_hz=%.3f speed=%u",fps,screenRefreshRate,frameSpeed);
        playDiagnosticCoreLog(1,message);
    };
    playApplyTiming();
"""+needle)
# Dolphin's first VI settle reports geometry only. Query the full public AV
# contract after the callback unwinds; SET_GEOMETRY's payload has no timing.
needle='    if (video && !video->rendersInVideoCallback()) {'
assert s.count(needle)==1
s=s.replace(needle,"""    if (playFrameStats.takeTimingRefresh()) {
        retro_system_av_info refreshed{};
        core->retro_get_system_av_info(&refreshed);
        playFrameStats.setRate(refreshed.timing.fps);
        playFrameStats.setSampleRate(refreshed.timing.sample_rate);
    }
"""+needle)
# Finish the old scheduler's wait before replacing it. A fresh FPSSync has no
# deadline until advanceFrames(), so waiting on it can overflow TimePoint::min.
needle='    if (fpsSync) {\n        fpsSync->wait();\n    }'
assert s.count(needle)==1
s=s.replace(needle,needle+'\n    playApplyTiming();')
needle='size_t LibretroDroid::handleAudioCallback(const int16_t *data, size_t frames) {'
assert s.count(needle)==1
s=s.replace(needle,needle+'\n    playFrameStats.audio(frames);')
needle='void LibretroDroid::callback_audio_sample(int16_t left, int16_t right) {'
assert s.count(needle)==1
s=s.replace(needle,needle+'\n    playFrameStats.audio(1);')
write(out/'libretrodroid.cpp',s)

# A rejected Android output stream leaves emulation running with dropped samples.
source=ROOT/'third_party/libretrodroid/libretrodroid/src/main/cpp/audio.cpp'
s=source.read_text()
needle='    fifoBuffer->write(data, frames * 2);'
assert s.count(needle)==1, 'Pinned host audio callback changed'
s=s.replace('#include "audio.h"', '#include "audio.h"\n#include <chrono>')
s=s.replace(needle, """    // Report core output separately from Android stream state, without retaining PCM.
    static auto lastReport = std::chrono::steady_clock::now();
    static uint64_t inputFrames = 0, nonzeroBatches = 0;
    inputFrames += frames;
    for (size_t i = 0; i < frames * 2; ++i) {
        if (data[i] != 0) { ++nonzeroBatches; break; }
    }
    auto now = std::chrono::steady_clock::now();
    if (now - lastReport >= std::chrono::seconds(10)) {
        LOGI("Audio input: frames=%llu nonzero_batches=%llu requested=%d state=%s",
             (unsigned long long)inputFrames, (unsigned long long)nonzeroBatches,
             (int)startRequested, stream ? oboe::convertToText(stream->getState()) : "absent");
        inputFrames = nonzeroBatches = 0;
        lastReport = now;
    }
    if (fifoBuffer) fifoBuffer->write(data, frames * 2);""")
# A stopped AAudio stream can be stolen while the app is backgrounded. In that
# case requestStart fails synchronously and Oboe's callback never repairs it.
needle = """void Audio::start() {
    startRequested = true;
    if (stream != nullptr)
        stream->requestStart();
}"""
assert s.count(needle) == 1
s=s.replace(needle, """void Audio::start() {
    startRequested = true;
    if (stream != nullptr) {
        auto result = stream->requestStart();
        LOGI("Audio requestStart: %s state=%s", oboe::convertToText(result), oboe::convertToText(stream->getState()));
        if (result == oboe::Result::OK) return;
        // Close before replacing callback-owned buffers. Resume calls this
        // before the emulation thread starts producing samples again.
        stream->close();
        stream.reset();
    }
    LOGI("Audio rebuilding output stream for resume");
    framesToSubmit = 0.0;
    errorIntegral = 0.0;
    if (!initializeStream()) return;
    auto result = stream->requestStart();
    LOGI("Audio restart: %s state=%s", oboe::convertToText(result), oboe::convertToText(stream->getState()));
}""")
for operation in ('Stop',):
    needle = f'        stream->request{operation}();'
    assert s.count(needle) == 1
    s=s.replace(needle, '{\n            auto result = stream->request'+operation+'();\n            LOGI("Audio request'+operation+': %s state=%s", oboe::convertToText(result), oboe::convertToText(stream->getState()));\n        }')
write(out/'audio.cpp',s)

source=ROOT/'third_party/libretrodroid/libretrodroid/src/main/cpp/input.cpp'
s=source.read_text().replace('#include "input.h"','#include "input.h"\n#include "play_keyboard.h"\n#include "play_lightgun.h"\n#include "play_touch_input.h"')
s=s.replace('#include "../../libretro-common/include/libretro.h"','#include "../../libretro-common/include/libretro.h"\n#include "play_mouse.h"')
needle='namespace libretrodroid {'
assert s.count(needle)==1
s=s.replace(needle,needle+'\n\nstatic std::unordered_set<int> playKeyboardEvents;')
needle='    if (port >= 4 || port < 0) return 0;'
assert s.count(needle)==1
s=s.replace(needle,'    if (device == RETRO_DEVICE_KEYBOARD)\n        return id < 512 && ((port < 4 && (playKeyboard[port][id] || (port == 0 && playTouchInput.pressed(2000 + id)))) || playKeyboardEvents.count(id) > 0 || (id == RETROK_TILDE && playKeyboardEvents.count(RETROK_BACKQUOTE) > 0));\n    if (port >= 4) return 0;')
s=s.replace('    if (port >= 4) return 0;','    if (port >= 4) return 0;\n    if (device == RETRO_DEVICE_MOUSE) return (int16_t)playMouseRead(port,id);',1)
keyboard='''static int playConvertAndroidToLibretroKeyboardKey(int keyCode) {
    if (keyCode >= AKEYCODE_A && keyCode <= AKEYCODE_Z)
        return RETROK_a + keyCode - AKEYCODE_A;
    if (keyCode >= AKEYCODE_0 && keyCode <= AKEYCODE_9)
        return RETROK_0 + keyCode - AKEYCODE_0;
    if (keyCode >= AKEYCODE_F1 && keyCode <= AKEYCODE_F12)
        return RETROK_F1 + keyCode - AKEYCODE_F1;
    switch (keyCode) {
        case AKEYCODE_SPACE: return RETROK_SPACE;
        case AKEYCODE_COMMA: return RETROK_COMMA;
        case AKEYCODE_PERIOD: return RETROK_PERIOD;
        case AKEYCODE_MINUS: return RETROK_MINUS;
        case AKEYCODE_EQUALS: return RETROK_EQUALS;
        case AKEYCODE_LEFT_BRACKET: return RETROK_LEFTBRACKET;
        case AKEYCODE_RIGHT_BRACKET: return RETROK_RIGHTBRACKET;
        case AKEYCODE_BACKSLASH: return RETROK_BACKSLASH;
        case AKEYCODE_SEMICOLON: return RETROK_SEMICOLON;
        case AKEYCODE_APOSTROPHE: return RETROK_QUOTE;
        case AKEYCODE_GRAVE: return RETROK_BACKQUOTE;
        case AKEYCODE_SLASH: return RETROK_SLASH;
        case AKEYCODE_AT: return RETROK_AT;
        case AKEYCODE_ENTER:
        case AKEYCODE_NUMPAD_ENTER: return RETROK_RETURN;
        case AKEYCODE_DEL: return RETROK_BACKSPACE;
        case AKEYCODE_FORWARD_DEL: return RETROK_DELETE;
        case AKEYCODE_ESCAPE: return RETROK_ESCAPE;
        case AKEYCODE_TAB: return RETROK_TAB;
        case AKEYCODE_HOME: return RETROK_HOME;
        case AKEYCODE_MOVE_END: return RETROK_END;
        case AKEYCODE_INSERT: return RETROK_INSERT;
        case AKEYCODE_PAGE_UP: return RETROK_PAGEUP;
        case AKEYCODE_PAGE_DOWN: return RETROK_PAGEDOWN;
        case AKEYCODE_DPAD_UP: return RETROK_UP;
        case AKEYCODE_DPAD_DOWN: return RETROK_DOWN;
        case AKEYCODE_DPAD_LEFT: return RETROK_LEFT;
        case AKEYCODE_DPAD_RIGHT: return RETROK_RIGHT;
        case AKEYCODE_SHIFT_LEFT: return RETROK_LSHIFT;
        case AKEYCODE_SHIFT_RIGHT: return RETROK_RSHIFT;
        case AKEYCODE_CTRL_LEFT: return RETROK_LCTRL;
        case AKEYCODE_CTRL_RIGHT: return RETROK_RCTRL;
        case AKEYCODE_ALT_LEFT: return RETROK_LALT;
        case AKEYCODE_ALT_RIGHT: return RETROK_RALT;
        case AKEYCODE_CAPS_LOCK: return RETROK_CAPSLOCK;
        default: return -1;
    }
}

'''
needle='void Input::onKeyEvent(unsigned int port, int action, int keyCode) {'
assert s.count(needle)==1
s=s.replace(needle,keyboard+needle)
needle='void Input::onKeyEvent(unsigned int port, int action, int keyCode) {\n    int retroKeyCode = convertAndroidToLibretroKey(keyCode);'
assert s.count(needle)==1
s=s.replace(needle,'''void Input::onKeyEvent(unsigned int port, int action, int keyCode) {
    if (port == 4) {
        int retroKeyCode = playConvertAndroidToLibretroKeyboardKey(keyCode);
        if (retroKeyCode < 0) return;
        if (action == AKEY_EVENT_ACTION_DOWN) playKeyboardEvents.insert(retroKeyCode);
        else if (action == AKEY_EVENT_ACTION_UP) playKeyboardEvents.erase(retroKeyCode);
        return;
    }
    if (port >= 4) return;
    int retroKeyCode = convertAndroidToLibretroKey(keyCode);''')
# Retain app-owned light-gun translation and generated keyboard bridging.
s=s.replace('    switch (device) {', 'if ((device & RETRO_DEVICE_MASK) == RETRO_DEVICE_LIGHTGUN) {\n        const auto& gun=playLightGuns[port];\n        const bool trigger=gun.pressed || anyPressed(0,RETRO_DEVICE_ID_JOYPAD_A);\n        switch(id) {\n          case RETRO_DEVICE_ID_LIGHTGUN_SCREEN_X: return gun.offscreen ? -32768 : (int16_t)std::lround((gun.x*2-1)*32767);\n          case RETRO_DEVICE_ID_LIGHTGUN_SCREEN_Y: return gun.offscreen ? -32768 : (int16_t)std::lround((gun.y*2-1)*32767);\n          case RETRO_DEVICE_ID_LIGHTGUN_IS_OFFSCREEN: return gun.offscreen;\n          case RETRO_DEVICE_ID_LIGHTGUN_TRIGGER: return trigger;\n          case RETRO_DEVICE_ID_LIGHTGUN_RELOAD: return trigger && gun.offscreen;\n          case RETRO_DEVICE_ID_LIGHTGUN_AUX_A: return anyPressed(0,RETRO_DEVICE_ID_JOYPAD_B);\n          case RETRO_DEVICE_ID_LIGHTGUN_AUX_B: return anyPressed(0,RETRO_DEVICE_ID_JOYPAD_X) || anyPressed(0,RETRO_DEVICE_ID_JOYPAD_Y);\n          case RETRO_DEVICE_ID_LIGHTGUN_START: return anyPressed(0,RETRO_DEVICE_ID_JOYPAD_START);\n          case RETRO_DEVICE_ID_LIGHTGUN_SELECT: return anyPressed(0,RETRO_DEVICE_ID_JOYPAD_SELECT);\n          case RETRO_DEVICE_ID_LIGHTGUN_PAUSE: return anyPressed(0,RETRO_DEVICE_ID_JOYPAD_START);\n                    default: return 0;\n        }\n    }\n    '+'switch (device) {',1)
# Derive the reverse mapping from the pinned host instead of maintaining two key tables.
pairs=re.findall(r'case (AKEYCODE_\w+):\s+return (RETRO_DEVICE_ID_JOYPAD_\w+);',s)
assert len(pairs)==16
reverse='static int playAndroidButton(unsigned id) {\n    switch (id) {\n'
reverse+=''.join(f'        case {retro}: return {android};\n' for android,retro in pairs)
reverse+='        default: return 0;\n    }\n}\n\n'
marker='int16_t Input::getInputState('
assert s.count(marker)==1
s=s.replace(marker,reverse+marker)
start=s.index('        case RETRO_DEVICE_JOYPAD: {')
end=s.index('        case RETRO_DEVICE_ANALOG: {',start)
joypad=s[start:end]
body=joypad.removeprefix('        case RETRO_DEVICE_JOYPAD: {\n').removesuffix('        }\n\n')
s=s[:start]+'''        case RETRO_DEVICE_JOYPAD: {
            auto baseHeld = [&](unsigned id) -> bool {
'''+''.join('    '+line if line.strip() else line for line in body.splitlines(keepends=True))+'''            };
            const int key = playAndroidButton(id);
            if (port == 0 && playTouchInput.steering(key)) {
                const int opposite = convertAndroidToLibretroKey(playTouchInput.opposite(key));
                return playTouchInput.direction(key, baseHeld(id), baseHeld(opposite));
            }
            return baseHeld(id);
        }

'''+s[end:]
needle='return pads[port].pressedKeys.count(id) > 0;'
assert s.count(needle)==1
s=s.replace(needle,'return pads[port].pressedKeys.count(id) > 0 || (port == 0 && playTouchInput.pressed(playAndroidButton(id)));')
for axis,positive,negative in [('X',1004,1003),('Y',1002,1001)]:
    needle=f'return (int16_t) (pads[port].joypadRight{axis}Axis * MAX_RANGE_MOTION);'
    assert s.count(needle)==1
    s=s.replace(needle,f'''if (port == 0 && (playTouchInput.pressed({positive}) != playTouchInput.pressed({negative})))
                                return playTouchInput.pressed({positive}) ? MAX_RANGE_MOTION : -MAX_RANGE_MOTION;
                            '''+needle)
write(out/'input.cpp',s)

# PCSX consumes a generated version header; keep it out of the pinned checkout.
write(out/'revision.h', '#define REV "InfiniPlay-pinned"\n')

# Capture core messages in bounded app-owned logs, without editing the vendor source.
source=ROOT/'third_party/libretrodroid/libretrodroid/src/main/cpp/environment.cpp'
s=source.read_text()
needle='void Environment::callback_retro_log(enum retro_log_level level, const char *fmt, ...) {'
assert s.count(needle)==1
s='#include "play_frame_stats.h"\n#include "play_diagnostics.h"\n#include "play_private_vfs.h"\n#include "play_vulkan.h"\n#include <cstdio>\n'+s
# Relocation changes quoted-include lookup: disambiguate the host VFS class
# from libretro-common's header with the same suffix.
s=s.replace('#include "vfs/vfs.h"','#include "'+str(ROOT/'third_party/libretrodroid/libretrodroid/src/main/cpp/vfs/vfs.h')+'"')
needle='    if (!useVirtualFileSystem) {'
assert s.count(needle)==1
s=s.replace(needle,'''    if (playHasPrivateFiles() || useVirtualFileSystem) {
        if (vfsInterfaceInfo->required_interface_version > 4) return false;
        vfsInterfaceInfo->required_interface_version = 4;
        static auto fallback = libretrodroid::VFS::getInterface();
        vfsInterfaceInfo->iface = playPrivateVfsInterface(fallback);
        return true;
    }
    if (!useVirtualFileSystem || vfsInterfaceInfo->required_interface_version > libretrodroid::VFS::SUPPORTED_VERSION) {''')
# Never approve a desktop-GL/Vulkan context while returning EGL/GLES callbacks.
needle='case RETRO_ENVIRONMENT_SET_HW_RENDER:'
assert s.count(needle)==1
s=s.replace(needle,'''case RETRO_ENVIRONMENT_SET_HW_SHARED_CONTEXT:
            // GLRetroView's current EGL context is the core's render context;
            // Dolphin creates its worker context sharing with this context.
            return useHWAcceleration && eglGetCurrentContext() != EGL_NO_CONTEXT;

        '''+needle)
needle='bool Environment::environment_handle_set_hw_render(struct retro_hw_render_callback* hw_render_callback) {'
assert s.count(needle)==1
s=s.replace(needle,needle+"\n    auto type = hw_render_callback->context_type;\n    if (type == RETRO_HW_CONTEXT_VULKAN) { if (!playVulkanRender(hw_render_callback)) return false; }\n    else if (type != RETRO_HW_CONTEXT_OPENGLES2 && type != RETRO_HW_CONTEXT_OPENGLES3 && type != RETRO_HW_CONTEXT_OPENGLES_VERSION) return false;")
s=s.replace('    useHWAcceleration = true;', '    useHWAcceleration = !playVulkanActive();')
needle='bool Environment::callback_environment(unsigned cmd, void *data) {'
assert s.count(needle)==1
s=s.replace(needle,needle+'\n    if (cmd == RETRO_ENVIRONMENT_SET_GEOMETRY && data) playFrameStats.geometryChanged();\n    if (cmd == RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO && data) { playFrameStats.timingProvided(); const auto& timing = static_cast<retro_system_av_info*>(data)->timing; playFrameStats.setRate(timing.fps); playFrameStats.setSampleRate(timing.sample_rate); }\n    if (playVulkanEnvironment(cmd, data)) return true;')
needle='void Environment::deinitialize() {'
assert s.count(needle)==1
s=s.replace(needle,needle+'\n    playVulkanRelease();')
needle='    va_start(argptr, fmt);'
assert s.count(needle)==1
s=s.replace(needle,needle+"\n    va_list copy; va_copy(copy,argptr); char message[2048];\n    vsnprintf(message,sizeof(message),fmt,copy); va_end(copy);\n    playDiagnosticCoreLog((int)level,message);")
# Each session owns its option overrides. Upstream retains the option map across
# deinitialize(), which can carry regional machine settings into another game.
needle='    callback_get_current_framebuffer = required_callback_get_current_framebuffer;'
assert s.count(needle)==1
s=s.replace(needle,'    variables.clear();\n    dirtyVariables = false;\n'+needle)
needle='bool Environment::callback_set_rumble_state'
before,after=s.split(needle,1)
pos=before.rfind('\n}')
before=before[:pos]+'\n    va_end(argptr);'+before[pos:]
s=before+needle+after
write(out/'environment.cpp',s)
