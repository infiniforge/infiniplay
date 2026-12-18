#include <jni.h>
#include <dlfcn.h>
#include <mutex>
#include <vector>
namespace {
std::mutex lock;void* library=nullptr;
using Read=int(*)(unsigned char*,size_t);Read lcd=nullptr,card=nullptr;
void close(){lcd=nullptr;card=nullptr;if(library)dlclose(library);library=nullptr;}
}
extern "C" JNIEXPORT jboolean JNICALL Java_com_infiniplay_NativeScreens_vmuConnect(JNIEnv* env,jclass,jstring path) {
    std::lock_guard<std::mutex> guard(lock);close();
    const char* name=env->GetStringUTFChars(path,nullptr);if(!name)return false;
    library=dlopen(name,RTLD_NOW|RTLD_NOLOAD);env->ReleaseStringUTFChars(path,name);
    if(!library)return false;
    lcd=reinterpret_cast<Read>(dlsym(library,"play_vmu_lcd"));card=reinterpret_cast<Read>(dlsym(library,"play_vmu_card"));
    auto clear=reinterpret_cast<void(*)()>(dlsym(library,"play_vmu_clear_lcd"));
    if(!lcd || !card || !clear){close();return false;}clear();return true;
}
extern "C" JNIEXPORT void JNICALL Java_com_infiniplay_NativeScreens_vmuClose(JNIEnv*,jclass){std::lock_guard<std::mutex> guard(lock);close();}
static jbyteArray read(JNIEnv* env,bool fullCard) {
    std::lock_guard<std::mutex> guard(lock);Read copy=fullCard?card:lcd;if(!copy)return nullptr;
    std::vector<unsigned char> data(fullCard?128*1024:48*32);
    if(!copy(data.data(),data.size()))return nullptr;
    auto result=env->NewByteArray(data.size());if(result)env->SetByteArrayRegion(result,0,data.size(),reinterpret_cast<const jbyte*>(data.data()));return result;
}
extern "C" JNIEXPORT jbyteArray JNICALL Java_com_infiniplay_NativeScreens_vmuLcd(JNIEnv* env,jclass){return read(env,false);}
extern "C" JNIEXPORT jbyteArray JNICALL Java_com_infiniplay_NativeScreens_vmuCard(JNIEnv* env,jclass){return read(env,true);}
