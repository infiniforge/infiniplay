// GPL-3.0-or-later. Touch light-gun state, updated and polled on the emulation GL thread.
#pragma once
#include <jni.h>
#include <array>
#include <cmath>
struct PlayLightGun { float x=.5f,y=.5f; bool pressed=false,offscreen=true; };
static std::array<PlayLightGun,4> playLightGuns{};
extern "C" JNIEXPORT void JNICALL Java_com_infiniplay_NativeScreens_gun(JNIEnv*,jclass,jint port,jfloat x,jfloat y,jboolean pressed) {
  if(port<0 || port>=4) return;
  auto& gun=playLightGuns[port]; gun.pressed=pressed;
  // Releasing the touch retains the cursor at the last aim point.
  if(!pressed) return;
  gun.offscreen=!std::isfinite(x)||!std::isfinite(y)||x<0||x>1||y<0||y>1;
  if(!gun.offscreen) {gun.x=x;gun.y=y;}
}
extern "C" JNIEXPORT void JNICALL Java_com_infiniplay_NativeScreens_resetGuns(JNIEnv*,jclass) {
  playLightGuns={};
}

#include <dlfcn.h>
// Query only an already loaded core; never load another binary for detection.
extern "C" JNIEXPORT jint JNICALL Java_com_infiniplay_NativeScreens_detectGun(JNIEnv* env,jclass,jstring path) {
  if(!path) return 0;
  const char* name=env->GetStringUTFChars(path,nullptr);
  if(!name) return 0;
  void* handle=dlopen(name,RTLD_NOW|RTLD_NOLOAD);
  env->ReleaseStringUTFChars(path,name);
  if(!handle) return 0;
  auto query=reinterpret_cast<int(*)()>(dlsym(handle,"play_detect_lightgun"));
  int result=query ? query() : 0;
  dlclose(handle);
  return result;
}
