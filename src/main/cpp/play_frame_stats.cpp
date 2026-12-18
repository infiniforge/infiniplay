#include "play_frame_stats.h"
#include <jni.h>
PlayFrameStats playFrameStats;
extern "C" JNIEXPORT jlongArray JNICALL
Java_com_infiniplay_NativeScreens_frameStats(JNIEnv* env,jclass) {
    const auto stats=playFrameStats.snapshot();
    jlong values[7];for(size_t i=0;i<stats.size();++i)values[i]=stats[i];
    auto result=env->NewLongArray(7);
    if(result)env->SetLongArrayRegion(result,0,7,values);
    return result;
}
