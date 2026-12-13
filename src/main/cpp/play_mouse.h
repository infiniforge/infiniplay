// GPL-3.0-or-later. Thread-safe relative mouse input for Genesis Plus GX.
#pragma once
#include <jni.h>
#include <array>
#include <algorithm>
#include <mutex>

struct PlayMouseState { int dx=0,dy=0,buttons=0,wheel=0; };
static std::array<PlayMouseState,4> playMouseStates{};
static std::mutex playMouseMutex;

extern "C" JNIEXPORT void JNICALL Java_com_infiniplay_NativeScreens_mouse(
    JNIEnv*, jclass, jint port, jint dx, jint dy, jint buttons, jint wheel) {
  if (port < 0 || port >= 4) return;
  std::lock_guard<std::mutex> lock(playMouseMutex);
  auto& state=playMouseStates[port];
  state.dx=std::max(-32768,std::min(32767,state.dx+dx));
  state.dy=std::max(-32768,std::min(32767,state.dy+dy));
  state.buttons=buttons;
  state.wheel|=wheel;
}

extern "C" JNIEXPORT void JNICALL Java_com_infiniplay_NativeScreens_resetMouse(JNIEnv*,jclass) {
  std::lock_guard<std::mutex> lock(playMouseMutex);
  playMouseStates={};
}

static int playMouseRead(unsigned port,unsigned id) {
  if(port>=playMouseStates.size()) return 0;
  std::lock_guard<std::mutex> lock(playMouseMutex);
  auto& state=playMouseStates[port];
  switch(id) {
    case RETRO_DEVICE_ID_MOUSE_X: { int v=state.dx; state.dx=0; return v; }
    case RETRO_DEVICE_ID_MOUSE_Y: { int v=state.dy; state.dy=0; return v; }
    case RETRO_DEVICE_ID_MOUSE_LEFT: return (state.buttons & (1<<RETRO_DEVICE_ID_MOUSE_LEFT)) != 0;
    case RETRO_DEVICE_ID_MOUSE_RIGHT: return (state.buttons & (1<<RETRO_DEVICE_ID_MOUSE_RIGHT)) != 0;
    case RETRO_DEVICE_ID_MOUSE_WHEELUP: { int v=(state.wheel & (1<<RETRO_DEVICE_ID_MOUSE_WHEELUP)) != 0; state.wheel &= ~(1<<RETRO_DEVICE_ID_MOUSE_WHEELUP); return v; }
    case RETRO_DEVICE_ID_MOUSE_WHEELDOWN: { int v=(state.wheel & (1<<RETRO_DEVICE_ID_MOUSE_WHEELDOWN)) != 0; state.wheel &= ~(1<<RETRO_DEVICE_ID_MOUSE_WHEELDOWN); return v; }
    case RETRO_DEVICE_ID_MOUSE_MIDDLE: return (state.buttons & (1<<RETRO_DEVICE_ID_MOUSE_MIDDLE)) != 0;
    default: return 0;
  }
}
