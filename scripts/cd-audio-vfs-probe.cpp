// Debug-only ART probe. Links the APK's own host and exercises its real VFS over Android PCM proxy FDs.
#include "play_private_vfs.h"
#include "environment.h"
#include <jni.h>
#include <dlfcn.h>
#include <string>
#include <cstring>
#include <cstdio>
#include <cstdarg>
#include <thread>
#include <chrono>
#include <vector>
static void coreLog(enum retro_log_level,const char* fmt,...) {va_list args;va_start(args,fmt);vfprintf(stderr,fmt,args);va_end(args);fflush(stderr);}
static retro_vfs_interface api;
static retro_vfs_file_handle* (*originalOpen)(const char*,unsigned,unsigned);
static int virtualOpens;
static std::string target;
static retro_vfs_file_handle* countedOpen(const char* p,unsigned m,unsigned h) {
    auto result=originalOpen(p,m,h);if(result && target==p)virtualOpens++;return result;
}
static bool environment(unsigned cmd,void* data) {
    if(cmd==RETRO_ENVIRONMENT_GET_LOG_INTERFACE){static_cast<retro_log_callback*>(data)->log=coreLog;return true;}
    if(cmd!=RETRO_ENVIRONMENT_GET_VFS_INTERFACE)return false;
    auto info=static_cast<retro_vfs_interface_info*>(data);
    if(!Environment::callback_environment(cmd,data))return false;
    api=*info->iface;originalOpen=api.open;api.open=countedOpen;info->iface=&api;return true;
}
extern "C" JNIEXPORT jstring JNICALL Java_com_infiniplay_MediaImportSmoke_probeVfs(JNIEnv* env,jclass,jstring input,jstring cue,jstring engine,jboolean raw) {
    auto path=env->GetStringUTFChars(input,nullptr);auto manifest=env->GetStringUTFChars(cue,nullptr);auto corePath=env->GetStringUTFChars(engine,nullptr);
    std::string error;
    retro_vfs_file_handle *a=nullptr,*b=nullptr;
    auto vfs=playPrivateVfsInterface(nullptr);
    do {
        retro_vfs_interface_info info{5,nullptr};
        if(Environment::callback_environment(RETRO_ENVIRONMENT_GET_VFS_INTERFACE,&info)) {error="Accepted unsupported VFS v5";break;}
        info={4,nullptr};
        if(!Environment::callback_environment(RETRO_ENVIRONMENT_GET_VFS_INTERFACE,&info) || !info.iface || info.required_interface_version!=4) {error="VFS v4 negotiation failed";break;}
        vfs=info.iface;
        a=vfs->open(path,RETRO_VFS_FILE_ACCESS_READ,0);b=vfs->open(path,RETRO_VFS_FILE_ACCESS_READ,0);
        if(!a || !b){error="Could not open PCM through frontend VFS";break;}
        auto size=vfs->size(a);
        struct Vfs4 {retro_vfs_interface prefix;int (*stat64)(const char*,int64_t*);};
        int64_t statSize=0;auto extended=reinterpret_cast<Vfs4*>(vfs);
        if(!extended->stat64 || !(extended->stat64(path,&statSize)&RETRO_VFS_STAT_IS_VALID) || statSize!=size){error="VFS v4 64-bit stat failed";break;}
        const std::string xboxAlias=std::string("content://com.infiniplay.emulator-vfs")+path;
        auto aliased=vfs->open(xboxAlias.c_str(),RETRO_VFS_FILE_ACCESS_READ,0);
        if(!aliased || vfs->size(aliased)!=size){if(aliased)vfs->close(aliased);error="Xbox private VFS alias failed";break;}
        vfs->close(aliased);
        if(size<=44 || (size-(raw?0:44))%2352){error="Incorrect CD sector/PCM size";break;}
        char head[44];
        if(vfs->read(a,head,44)!=44 || (!raw && (memcmp(head,"RIFF",4) || memcmp(head+8,"WAVE",4)))){error="Missing WAVE header through Android proxy";break;}
        if(vfs->tell(b)!=0 || vfs->seek(a,-4096,RETRO_VFS_SEEK_POSITION_END)!=size-4096){error="Independent VFS cursors/late seek failed";break;}
        if(size>=192*1024) {
            std::vector<char> block(192*1024);
            if(vfs->seek(b,0,RETRO_VFS_SEEK_POSITION_START)!=0 || vfs->read(b,block.data(),block.size())!=(int64_t)block.size()){error="Large VFS read did not complete through bounded transfers";break;}
            vfs->seek(b,0,RETRO_VFS_SEEK_POSITION_START);
        }
        char tail[4096];if(vfs->read(a,tail,sizeof(tail))!=sizeof(tail) || vfs->read(a,tail,1)!=0){error="Late positional read or EOF failed";break;}
        std::vector<char> samples((size_t)std::min<int64_t>(4096,size-44));
        if(vfs->seek(b,raw?0:44,RETRO_VFS_SEEK_POSITION_START)!=(raw?0:44) || vfs->read(b,samples.data(),samples.size())!=(int64_t)samples.size()){error="Independent early read failed";break;}
        bool nonzero=false;for(int attempt=0;attempt<500;attempt++) {
            vfs->seek(b,raw?0:44,RETRO_VFS_SEEK_POSITION_START);vfs->read(b,samples.data(),samples.size());
            for(auto sample:samples)nonzero|=sample!=0;if(nonzero)break;
            std::this_thread::sleep_for(std::chrono::milliseconds(10));
        }
        if(!nonzero){error="Queued decoded tone did not become ready";break;}
        int32_t bytes=0;
        if(!(vfs->stat(path,&bytes)&RETRO_VFS_STAT_IS_VALID) || bytes!=size || vfs->write(b,head,1)!=-1 || vfs->truncate(b,0)!=-1 || vfs->open(path,RETRO_VFS_FILE_ACCESS_WRITE,0)){error="Size/read-only contract failed";break;}
        auto core=dlopen(corePath,RTLD_NOW|RTLD_LOCAL);
        if(!core){error=dlerror();break;}
        auto setEnvironment=reinterpret_cast<void(*)(retro_environment_t)>(dlsym(core,"retro_set_environment"));
        auto load=reinterpret_cast<int(*)(const char*,char*)>(dlsym(core,"cdd_load"));
        auto unload=reinterpret_cast<void(*)()>(dlsym(core,"cdd_unload"));
        target=path;virtualOpens=0;setEnvironment(environment);char header[0x210]{};int loaded=load(manifest,header);unload();
        if(raw && !memcmp(head+16,"SEGADISCSYSTEM",14) && (loaded!=1 || memcmp(header,"SEGADISCSYSTEM",14)))
            error="Actual Sega CD reader lost the raw data boot header through VFS";
        if(virtualOpens==0)error="Actual Genesis CD reader did not open the PCM through VFS";
        dlclose(core);
        if(raw && error.empty())for(auto name:{"libpce.so","libsaturn.so"}) {
            auto coreFile=std::string(corePath);coreFile=coreFile.substr(0,coreFile.find_last_of('/')+1)+name;
            fprintf(stderr,"Checking raw CD sectors with %s\n",name);fflush(stderr);
            auto discCore=dlopen(coreFile.c_str(),RTLD_NOW|RTLD_LOCAL);
            if(!discCore){error=dlerror();break;}
            auto log=reinterpret_cast<retro_log_printf_t*>(dlsym(discCore,"log_cb"));if(log)*log=coreLog;
            struct Disc {bool(*read)(Disc*,uint8_t*,int32_t);bool(*pw)(Disc*,uint8_t*,int32_t);bool(*toc)(Disc*,void*);void(*destroy)(Disc*);};
            auto hybrid=reinterpret_cast<void(*)(retro_environment_t,retro_log_printf_t)>(dlsym(discCore,"vfs_hybrid_init"));
            if(hybrid)hybrid(environment,nullptr);
            else {
                retro_vfs_interface_info info{3,vfs};
                reinterpret_cast<void(*)(const retro_vfs_interface_info*)>(dlsym(discCore,"filestream_vfs_init"))(&info);
            }
            auto factory=reinterpret_cast<Disc*(*)(const char*,bool)>(dlsym(discCore,"CDAccess_Open"));
            fprintf(stderr,"Opening CD descriptor\n");fflush(stderr);
            auto disc=factory(manifest,false);
            fprintf(stderr,"Reading CD sector\n");fflush(stderr);
            if(!disc)error=std::string(name)+" CD descriptor rejected";
            else {
                uint8_t sector[2448]{};char expected[2352]{};
                vfs->seek(b,0,RETRO_VFS_SEEK_POSITION_START);vfs->read(b,expected,sizeof(expected));
                if(!disc->read(disc,sector,0) || memcmp(sector,expected,2352))error=std::string(name)+" raw PCM sector differs from original samples";
                disc->destroy(disc);
            }
            dlclose(discCore);if(!error.empty())break;
        }
    }while(false);
    if(a)vfs->close(a);if(b)vfs->close(b);
    env->ReleaseStringUTFChars(input,path);env->ReleaseStringUTFChars(cue,manifest);env->ReleaseStringUTFChars(engine,corePath);
    return error.empty()?nullptr:env->NewStringUTF(error.c_str());
}

extern "C" JNIEXPORT jbyteArray JNICALL Java_com_infiniplay_MediaImportSmoke_probeData(JNIEnv* env,jclass,jstring input) {
 const char* path=env->GetStringUTFChars(input,nullptr);auto api=playPrivateVfsInterface(nullptr);
 auto stream=api->open(path,RETRO_VFS_FILE_ACCESS_READ,0);env->ReleaseStringUTFChars(input,path);
 if(!stream)return nullptr;
 char data[32]{};auto n=api->read(stream,data,sizeof(data));api->close(stream);
 if(n!=sizeof(data))return nullptr;
 auto result=env->NewByteArray(sizeof(data));env->SetByteArrayRegion(result,0,sizeof(data),(jbyte*)data);return result;
}

extern "C" JNIEXPORT jbyteArray JNICALL Java_com_infiniplay_MediaImportSmoke_probeRange(JNIEnv* env,jclass,jstring input,jlong offset,jint length) {
    if(offset<0 || length<=0 || length>1024*1024)return nullptr;
    retro_vfs_interface_info info{4,nullptr};
    if(!Environment::callback_environment(RETRO_ENVIRONMENT_GET_VFS_INTERFACE,&info))return nullptr;
    const char* path=env->GetStringUTFChars(input,nullptr);
    auto file=info.iface->open(path,RETRO_VFS_FILE_ACCESS_READ,0);
    env->ReleaseStringUTFChars(input,path);
    if(!file)return nullptr;
    std::vector<char> data(length);jbyteArray result=nullptr;
    if(info.iface->seek(file,offset,RETRO_VFS_SEEK_POSITION_START)==offset && info.iface->read(file,data.data(),length)==length) {
        result=env->NewByteArray(length);
        if(result)env->SetByteArrayRegion(result,0,length,reinterpret_cast<const jbyte*>(data.data()));
    }
    info.iface->close(file);return result;
}
