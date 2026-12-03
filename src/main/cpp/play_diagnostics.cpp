#include "play_diagnostics.h"
#include <jni.h>
#include <cstdio>
#include <cstring>
#include <mutex>
#include <string>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

namespace {
std::mutex guard;
std::string path;
time_t interval=0;
unsigned lines=0, errors=0, suppressed=0;
}
void playDiagnosticCoreLog(int level,const char *message) {
    std::lock_guard<std::mutex> lock(guard);
    if(path.empty())return;
    timespec now{};clock_gettime(CLOCK_REALTIME,&now);
    if(interval!=now.tv_sec) {interval=now.tv_sec;lines=0;errors=0;}
    if((level>=2 ? errors++>=32 : lines++>=64)) {++suppressed;return;}
    struct stat status{};
    if(stat(path.c_str(),&status)==0 && status.st_size>256*1024) {
        const auto previous=path+".previous";
        rename(path.c_str(),previous.c_str());
    }
    FILE *out=fopen(path.c_str(),"a");
    if(!out)return;
    if(suppressed) {fprintf(out,"[rate limit: %u messages omitted]\n",suppressed);suppressed=0;}
    fprintf(out,"%lld.%03ld pid=%d level=%d %.*s\n",(long long)now.tv_sec,now.tv_nsec/1000000,(int)getpid(),level,2047,message?message:"");
    fclose(out);
}
extern "C" JNIEXPORT void JNICALL Java_com_infiniplay_NativeScreens_debugLog(JNIEnv *env,jclass,jstring location) {
    const char *value=location?env->GetStringUTFChars(location,nullptr):nullptr;
    {
        std::lock_guard<std::mutex> lock(guard);
        path=value?value:"";interval=0;lines=0;errors=0;suppressed=0;
    }
    if(value)env->ReleaseStringUTFChars(location,value);
    playDiagnosticCoreLog(1,"Native core logging started");
}
