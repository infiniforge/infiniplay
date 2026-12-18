// GPL-3.0-or-later. Ingress runs on the same emulation thread as the frame loop.
#include <jni.h>
#include "play_touch_input.h"

PlayTouchInput playTouchInput;
std::atomic<uint64_t> playEmulatedFrames{0};

extern "C" JNIEXPORT jlong JNICALL
Java_com_infiniplay_NativeScreens_emulatedFrames(JNIEnv*, jclass) {
    return static_cast<jlong>(playEmulatedFrames.load(std::memory_order_relaxed));
}

extern "C" JNIEXPORT void JNICALL
Java_com_infiniplay_NativeScreens_touchButton(JNIEnv*, jclass, jint slot, jint key,
                                             jboolean held, jboolean latched, jint rate, jboolean cancelTap) {
    playTouchInput.setButton(slot, key, held, latched, rate, cancelTap);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_infiniplay_NativeScreens_buttonPressMask(JNIEnv*, jclass) {
    return static_cast<jlong>(playTouchInput.buttonPressMask());
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_infiniplay_NativeScreens_fireRateMask(JNIEnv*, jclass) {
    return static_cast<jlong>(playTouchInput.fireRateMask());
}

extern "C" JNIEXPORT void JNICALL
Java_com_infiniplay_NativeScreens_touchPad(JNIEnv*, jclass, jint pad, jfloat x, jfloat y, jboolean fourWay) {
    playTouchInput.setPad(pad, x, y, fourWay);
}

extern "C" JNIEXPORT void JNICALL
Java_com_infiniplay_NativeScreens_resetTouchInput(JNIEnv*, jclass) {
    playTouchInput.reset();
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_infiniplay_NativeScreens_directionMask(JNIEnv*, jclass) {
    return static_cast<jlong>(playTouchInput.directionMask());
}
