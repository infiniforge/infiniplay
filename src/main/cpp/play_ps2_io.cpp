// Play!'s Framework streams retain their FILE* API; delegate reads to the host's
// public Libretro VFS through Bionic's stdio cookie interface, with no extraction.
#include "ext/libretro.h"
#ifndef PLAY_PS2_IO_PROBE
#include "android/JavaVM.h"
#include <signal.h>
static struct sigaction previousSegmentationHandler{};
extern "C" void play_ps2_init();
extern "C" void play_ps2_deinit();
extern "C" void retro_init() {
    sigaction(SIGSEGV,nullptr,&previousSegmentationHandler);
    play_ps2_init();
}
extern "C" void retro_deinit() {
    play_ps2_deinit();
    sigaction(SIGSEGV,&previousSegmentationHandler,nullptr);
}
extern "C" JNIEXPORT jint JNI_OnLoad(JavaVM* vm,void*) {
    Framework::CJavaVM::SetJavaVM(vm);return JNI_VERSION_1_6;
}
#endif
#include <cstdio>
#include <cstring>
#include <cerrno>
#include <algorithm>
#include <memory>
static retro_environment_t environment = nullptr;
extern "C" void play_ps2_set_environment(retro_environment_t);
extern "C" void retro_set_environment(retro_environment_t callback) {
    environment=callback;
    play_ps2_set_environment(callback);
}
namespace {
struct Cookie {retro_vfs_interface* vfs;retro_vfs_file_handle* file;};
int readCookie(void* opaque,char* bytes,int count) {
    auto c=static_cast<Cookie*>(opaque);int done=0;
    while(done<count) {
        auto n=c->vfs->read(c->file,bytes+done,count-done);
        if(n<0){errno=EIO;return done?done:-1;}
        if(!n)break;
        if(n>count-done){errno=EIO;return -1;}
        done+=static_cast<int>(n);
    }
    return done;
}
fpos_t seekCookie(void* opaque,fpos_t offset,int origin) {
    auto c=static_cast<Cookie*>(opaque);
    return c->vfs->seek(c->file,offset,origin==SEEK_SET?RETRO_VFS_SEEK_POSITION_START:origin==SEEK_CUR?RETRO_VFS_SEEK_POSITION_CURRENT:RETRO_VFS_SEEK_POSITION_END);
}
int closeCookie(void* opaque) {
    std::unique_ptr<Cookie> c(static_cast<Cookie*>(opaque));return c->vfs->close(c->file);
}
}
extern "C" FILE* __real_fopen(const char*,const char*);
extern "C" FILE* __wrap_fopen(const char* path,const char* mode) {
    if(environment && mode && mode[0]=='r' && !std::strchr(mode,'+')) {
        retro_vfs_interface_info info{3,nullptr};
        if(environment(RETRO_ENVIRONMENT_GET_VFS_INTERFACE,&info) && info.iface) {
            auto f=info.iface->open(path,RETRO_VFS_FILE_ACCESS_READ,RETRO_VFS_FILE_ACCESS_HINT_NONE);
            if(f) {
                auto c=new Cookie{info.iface,f};
                FILE* stream=funopen(c,readCookie,nullptr,seekCookie,closeCookie);
                if(!stream)closeCookie(c);
                return stream;
            }
        }
    }
    return __real_fopen(path,mode);
}
