#include "play_private_vfs.h"
#include "play_diagnostics.h"
#include <jni.h>
#include <unistd.h>
#include <sys/stat.h>
#include <dirent.h>
#include <cerrno>
#include <cstring>
#include <algorithm>
#include <limits>
#include <memory>
#include <mutex>
#include <atomic>
#include <string>
#include <unordered_map>
#include <vector>

namespace {
struct Backing {bool callback=false;int fd;int64_t length;Backing(int f,int64_t n):fd(f),length(n){} ~Backing(){if(fd>=0)::close(fd);}};
struct View {std::shared_ptr<Backing> backing;std::string path;int64_t position=0;std::mutex lock;};
struct Directory {DIR* dir;std::string path,name;};
std::mutex mutex;
std::unordered_map<std::string,std::shared_ptr<Backing>> files;
std::unordered_map<retro_vfs_file_handle*,std::shared_ptr<View>> views;
std::atomic<retro_vfs_interface*> backend{nullptr};
retro_vfs_interface* fallbackVfs(){return backend.load(std::memory_order_acquire);}
// V4 appends stat_64 to the stable V3 prefix (Libretro public ABI).
struct Vfs4 {retro_vfs_interface prefix{};int (*stat64)(const char*,int64_t*)=nullptr;};
Vfs4 extendedApi{};
retro_vfs_interface& api=extendedApi.prefix;
JavaVM* jvm=nullptr;jclass readerClass=nullptr,eventClass=nullptr;
jmethodID readerMethod=nullptr,eventMethod=nullptr;std::mutex callbacks;
struct JavaScope {
 JNIEnv* env=nullptr;bool attached=false;
 JavaScope(){if(jvm && jvm->GetEnv((void**)&env,JNI_VERSION_1_6)!=JNI_OK){attached=jvm->AttachCurrentThread(&env,nullptr)==JNI_OK;}}
 ~JavaScope(){if(attached)jvm->DetachCurrentThread();}
};
void activity(const std::string& path) {
 std::lock_guard<std::mutex> lock(callbacks);if(!eventClass)return;
 JavaScope java;if(!java.env)return;auto name=java.env->NewStringUTF(path.c_str());
 java.env->CallStaticVoidMethod(eventClass,eventMethod,name,JNI_FALSE);java.env->DeleteLocalRef(name);
 if(java.env->ExceptionCheck())java.env->ExceptionClear();
}
std::string localPath(const char* p) {
    std::string path=p?p:"";const std::string prefix="content://com.infiniplay.emulator-vfs";
    return path.compare(0,prefix.size(),prefix)==0?path.substr(prefix.size()):path;
}
std::string normalized(const char* p) {
    std::string path=localPath(p);if(path.find("://")!=std::string::npos)return path;
    std::vector<std::string> parts;size_t start=0;
    while(start<path.size()) {auto end=path.find('/',start);if(end==std::string::npos)end=path.size();auto part=path.substr(start,end-start);
        if(part=="..") {if(!parts.empty())parts.pop_back();} else if(!part.empty() && part!=".")parts.push_back(part);start=end+1;}
    std::string result=path.empty() || path[0]!='/'?"":"/";
    for(auto& part:parts){if(!result.empty() && result.back()!='/')result+='/';result+=part;}return result;
}
std::shared_ptr<View> view(retro_vfs_file_handle* h) {std::lock_guard<std::mutex> guard(mutex);auto i=views.find(h);return i==views.end()?nullptr:i->second;}
std::shared_ptr<Backing> backing(const char* p) {std::lock_guard<std::mutex> guard(mutex);auto i=files.find(normalized(p));return i==files.end()?nullptr:i->second;}
const char* getPath(retro_vfs_file_handle* h) {auto v=view(h);return v?v->path.c_str():(fallbackVfs() && fallbackVfs()->get_path?fallbackVfs()->get_path(h):nullptr);}
retro_vfs_file_handle* openFile(const char* path,unsigned mode,unsigned hints) {
    auto resolved=localPath(path);path=resolved.c_str();
    auto data=backing(path);if(!data)return fallbackVfs() && fallbackVfs()->open?fallbackVfs()->open(path,mode,hints):nullptr;
    if(mode&RETRO_VFS_FILE_ACCESS_WRITE)return nullptr;
    auto v=std::make_shared<View>();v->backing=data;v->path=normalized(path);
    auto h=reinterpret_cast<retro_vfs_file_handle*>(v.get());std::lock_guard<std::mutex> guard(mutex);views[h]=v;return h;
}
int closeFile(retro_vfs_file_handle* h) {
    {std::lock_guard<std::mutex> guard(mutex);auto i=views.find(h);if(i!=views.end()){views.erase(i);return 0;}}
    return fallbackVfs() && fallbackVfs()->close?fallbackVfs()->close(h):-1;
}
int64_t sizeFile(retro_vfs_file_handle* h) {auto v=view(h);return v?v->backing->length:(fallbackVfs() && fallbackVfs()->size?fallbackVfs()->size(h):-1);}
int64_t tellFile(retro_vfs_file_handle* h) {auto v=view(h);if(!v)return fallbackVfs() && fallbackVfs()->tell?fallbackVfs()->tell(h):-1;std::lock_guard<std::mutex> guard(v->lock);return v->position;}
int64_t seekFile(retro_vfs_file_handle* h,int64_t offset,int where) {
    auto v=view(h);if(!v)return fallbackVfs() && fallbackVfs()->seek?fallbackVfs()->seek(h,offset,where):-1;
    std::lock_guard<std::mutex> guard(v->lock);
    int64_t from=where==RETRO_VFS_SEEK_POSITION_START?0:where==RETRO_VFS_SEEK_POSITION_CURRENT?v->position:where==RETRO_VFS_SEEK_POSITION_END?v->backing->length:-1;
    if(from<0)return -1;__int128 next=(__int128)from+offset;
    if(next<0 || next>std::numeric_limits<int64_t>::max())return -1;v->position=(int64_t)next;return v->position;
}
int64_t readFile(retro_vfs_file_handle* h,void* bytes,uint64_t length) {
    auto v=view(h);if(!v)return fallbackVfs() && fallbackVfs()->read?fallbackVfs()->read(h,bytes,length):-1;
    std::lock_guard<std::mutex> guard(v->lock);
    if(v->position>=v->backing->length)return 0;
    size_t n=(size_t)std::min<uint64_t>({length,(uint64_t)(v->backing->length-v->position),(uint64_t)std::numeric_limits<ssize_t>::max()});
    if(v->backing->callback) {
        std::lock_guard<std::mutex> lock(callbacks);JavaScope java;
        if(!readerClass || !java.env)return -1;
        // Cores such as Dolphin expect fread-style completion for large blocks.
        // Keep JNI and provider transfers bounded while filling the caller's buffer.
        const auto chunk=std::min<size_t>(n,64*1024);
        auto data=java.env->NewByteArray(chunk);auto path=java.env->NewStringUTF(v->path.c_str());
        if(!data || !path){if(java.env->ExceptionCheck())java.env->ExceptionClear();if(data)java.env->DeleteLocalRef(data);if(path)java.env->DeleteLocalRef(path);return -1;}
        size_t done=0;bool failed=false;
        while(done<n) {
            jint wanted=static_cast<jint>(std::min<size_t>(n-done,chunk));
            jint got=java.env->CallStaticIntMethod(readerClass,readerMethod,path,(jlong)v->position,data,wanted);
            if(java.env->ExceptionCheck()){java.env->ExceptionDescribe();java.env->ExceptionClear();got=-1;}
            if(got<0 || got>wanted){failed=true;break;}
            if(got==0)break;
            java.env->GetByteArrayRegion(data,0,got,static_cast<jbyte*>(bytes)+done);
            if(java.env->ExceptionCheck()){java.env->ExceptionClear();failed=true;break;}
            v->position+=got;done+=got;
        }
        java.env->DeleteLocalRef(data);java.env->DeleteLocalRef(path);return done?static_cast<int64_t>(done):failed?-1:0;
    }
    activity(v->path);
    ssize_t got;do {got=pread(v->backing->fd,bytes,n,(off_t)v->position);}while(got<0 && errno==EINTR);
    if(got>0)v->position+=got;
    if(got<0)playDiagnosticCoreLog(3,("PCM VFS read failed: "+v->path+" errno="+std::to_string(errno)).c_str());
    return got;
}
int64_t writeFile(retro_vfs_file_handle* h,const void* data,uint64_t n) {if(view(h))return -1;return fallbackVfs() && fallbackVfs()->write?fallbackVfs()->write(h,data,n):-1;}
int flushFile(retro_vfs_file_handle* h) {if(view(h))return 0;return fallbackVfs() && fallbackVfs()->flush?fallbackVfs()->flush(h):-1;}
int removeFile(const char* p) {if(backing(p))return -1;return fallbackVfs() && fallbackVfs()->remove?fallbackVfs()->remove(p):-1;}
int renameFile(const char* a,const char* b) {if(backing(a)||backing(b))return -1;return fallbackVfs() && fallbackVfs()->rename?fallbackVfs()->rename(a,b):-1;}
int64_t truncateFile(retro_vfs_file_handle* h,int64_t n) {if(view(h))return -1;return fallbackVfs() && fallbackVfs()->truncate?fallbackVfs()->truncate(h,n):-1;}
int stat64File(const char* p,int64_t* size) {
    auto b=backing(p);if(b){if(size)*size=b->length;return RETRO_VFS_STAT_IS_VALID;}
    struct stat st{};if(::stat(localPath(p).c_str(),&st)!=0)return 0;if(size)*size=st.st_size;
    return RETRO_VFS_STAT_IS_VALID|(S_ISDIR(st.st_mode)?RETRO_VFS_STAT_IS_DIRECTORY:0)|(S_ISCHR(st.st_mode)?RETRO_VFS_STAT_IS_CHARACTER_SPECIAL:0);
}
int statFile(const char* p,int32_t* size) {
    auto b=backing(p);if(b){if(size)*size=(int32_t)std::min<int64_t>(b->length,INT32_MAX);return RETRO_VFS_STAT_IS_VALID;}
    struct stat st{};if(::stat(localPath(p).c_str(),&st)!=0)return 0;if(size)*size=(int32_t)std::min<int64_t>(st.st_size,INT32_MAX);
    return RETRO_VFS_STAT_IS_VALID|(S_ISDIR(st.st_mode)?RETRO_VFS_STAT_IS_DIRECTORY:0)|(S_ISCHR(st.st_mode)?RETRO_VFS_STAT_IS_CHARACTER_SPECIAL:0);
}
int mkdirFile(const char* p) {return ::mkdir(p,0700);}
retro_vfs_dir_handle* openDirectory(const char* p,bool) {DIR* dir=::opendir(p);if(!dir)return nullptr;return reinterpret_cast<retro_vfs_dir_handle*>(new Directory{dir,p,""});}
bool readDirectory(retro_vfs_dir_handle* h) {auto d=reinterpret_cast<Directory*>(h);auto e=::readdir(d->dir);if(!e)return false;d->name=e->d_name;return true;}
const char* directoryName(retro_vfs_dir_handle* h) {return reinterpret_cast<Directory*>(h)->name.c_str();}
bool directoryIsDir(retro_vfs_dir_handle* h) {auto d=reinterpret_cast<Directory*>(h);struct stat s{};return ::stat((d->path+"/"+d->name).c_str(),&s)==0 && S_ISDIR(s.st_mode);}
int closeDirectory(retro_vfs_dir_handle* h) {auto d=reinterpret_cast<Directory*>(h);int result=::closedir(d->dir);delete d;return result;}
}
bool playHasPrivateFiles() {std::lock_guard<std::mutex> guard(mutex);return !files.empty();}
bool playSetPrivateFiles(const char* const* paths,const int* descriptors,const int64_t* lengths,size_t count) {
    std::unordered_map<std::string,std::shared_ptr<Backing>> replacement;
    for(size_t i=0;i<count;i++) {
        if(!paths[i] || descriptors[i]<0 || lengths[i]<0)return false;
        int fd=dup(descriptors[i]);if(fd<0)return false;
        replacement[normalized(paths[i])]=std::make_shared<Backing>(fd,lengths[i]);
    }
    std::lock_guard<std::mutex> guard(mutex);files.swap(replacement);return true;
}
retro_vfs_interface* playPrivateVfsInterface(retro_vfs_interface* fallback) {
    if(fallback)backend.store(fallback,std::memory_order_release);
    static std::once_flag initialized;
    std::call_once(initialized,[] {
    extendedApi.stat64=stat64File;
    api.get_path=getPath;api.open=openFile;api.close=closeFile;api.size=sizeFile;api.tell=tellFile;api.seek=seekFile;api.read=readFile;api.write=writeFile;
    api.flush=flushFile;api.remove=removeFile;api.rename=renameFile;api.truncate=truncateFile;api.stat=statFile;api.mkdir=mkdirFile;
    api.opendir=openDirectory;api.readdir=readDirectory;api.dirent_get_name=directoryName;api.dirent_is_dir=directoryIsDir;api.closedir=closeDirectory;
    });return &api;
}
extern "C" JNIEXPORT void JNICALL Java_com_infiniplay_NativeScreens_privateFiles(JNIEnv* env,jclass,jobjectArray names,jintArray fds,jlongArray sizes) {
    if(!names || !fds || !sizes){playSetPrivateFiles(nullptr,nullptr,nullptr,0);return;}
    auto n=env->GetArrayLength(names);if(n!=env->GetArrayLength(fds) || n!=env->GetArrayLength(sizes) || n>512)return;
    std::vector<std::string> strings;std::vector<const char*> paths;std::vector<int> descriptors(n);std::vector<int64_t> lengths(n);
    auto fd=env->GetIntArrayElements(fds,nullptr);auto size=env->GetLongArrayElements(sizes,nullptr);
    for(int i=0;i<n;i++){auto name=(jstring)env->GetObjectArrayElement(names,i);auto text=env->GetStringUTFChars(name,nullptr);strings.emplace_back(text);env->ReleaseStringUTFChars(name,text);env->DeleteLocalRef(name);descriptors[i]=fd[i];lengths[i]=size[i];}
    env->ReleaseIntArrayElements(fds,fd,JNI_ABORT);env->ReleaseLongArrayElements(sizes,size,JNI_ABORT);
    for(auto& text:strings)paths.push_back(text.c_str());
    if(!playSetPrivateFiles(paths.data(),descriptors.data(),lengths.data(),n))
        env->ThrowNew(env->FindClass("java/io/IOException"),"Cannot retain CD PCM descriptors");
}

extern "C" JNIEXPORT void JNICALL Java_com_infiniplay_NativeScreens_privateReaders(JNIEnv* env,jclass,jclass type,jobjectArray names,jlongArray sizes) {
 std::lock_guard<std::mutex> callbackLock(callbacks);env->GetJavaVM(&jvm);
 if(readerClass)env->DeleteGlobalRef(readerClass);readerClass=type?(jclass)env->NewGlobalRef(type):nullptr;
 readerMethod=type?env->GetStaticMethodID(type,"read","(Ljava/lang/String;J[BI)I"):nullptr;
 if(!type || !names || !sizes)return;
 jsize n=env->GetArrayLength(names);if(n!=env->GetArrayLength(sizes)||n>512)return;
 std::lock_guard<std::mutex> lock(mutex);
 auto lengths=env->GetLongArrayElements(sizes,nullptr);
 for(int i=0;i<n;i++){
  auto name=(jstring)env->GetObjectArrayElement(names,i);auto value=env->GetStringUTFChars(name,nullptr);
  auto b=std::make_shared<Backing>(-1,lengths[i]);b->callback=true;files[normalized(value)]=b;
  env->ReleaseStringUTFChars(name,value);env->DeleteLocalRef(name);
 }
 env->ReleaseLongArrayElements(sizes,lengths,JNI_ABORT);
}
extern "C" JNIEXPORT void JNICALL Java_com_infiniplay_NativeScreens_discEvents(JNIEnv* env,jclass,jclass type) {
 std::lock_guard<std::mutex> lock(callbacks);env->GetJavaVM(&jvm);
 if(eventClass)env->DeleteGlobalRef(eventClass);eventClass=type?(jclass)env->NewGlobalRef(type):nullptr;
 eventMethod=type?env->GetStaticMethodID(type,"read","(Ljava/lang/String;Z)V"):nullptr;
}
