#include <jni.h>
#include <dlfcn.h>
#include <EGL/egl.h>
#include <string>
#include <cstdio>
#include <stdexcept>
#include <signal.h>
#include "ext/libretro.h"
static std::string directory;
static retro_hw_render_callback render{};
static uintptr_t framebuffer(){return 0;}
static bool environment(unsigned cmd,void* data) {
 switch(cmd) {
 case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
  *static_cast<const char**>(data)=directory.c_str();return true;
 case RETRO_ENVIRONMENT_GET_PREFERRED_HW_RENDER:*static_cast<unsigned*>(data)=RETRO_HW_CONTEXT_OPENGLES3;return true;
 case RETRO_ENVIRONMENT_SET_HW_RENDER:{auto hw=static_cast<retro_hw_render_callback*>(data);hw->get_current_framebuffer=framebuffer;hw->get_proc_address=eglGetProcAddress;render=*hw;return hw->context_type==RETRO_HW_CONTEXT_OPENGLES3 || hw->context_type==RETRO_HW_CONTEXT_OPENGLES_VERSION;}
 case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT:case RETRO_ENVIRONMENT_SET_VARIABLES:case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:return true;
 case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:*static_cast<bool*>(data)=false;return true;
 default:return false;
 }
}
extern "C" JNIEXPORT jstring JNICALL Java_com_infiniplay_ModernCoreSmoke_probe(JNIEnv* env,jclass,jstring library,jstring root,jstring executable) {
 auto libPath=env->GetStringUTFChars(library,nullptr);auto rootPath=env->GetStringUTFChars(root,nullptr);auto exePath=env->GetStringUTFChars(executable,nullptr);directory=rootPath;
 std::string error;
 EGLDisplay display=eglGetDisplay(EGL_DEFAULT_DISPLAY);EGLSurface surface=EGL_NO_SURFACE;EGLContext context=EGL_NO_CONTEXT;
 try {
  if(!eglInitialize(display,nullptr,nullptr))throw std::runtime_error("No EGL display");
  const EGLint attrs[]={EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES3_BIT,EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_DEPTH_SIZE,24,EGL_STENCIL_SIZE,8,EGL_NONE};
  EGLConfig config;EGLint count;if(!eglChooseConfig(display,attrs,&config,1,&count) || !count)throw std::runtime_error("No GLES3 config");
  const EGLint size[]={EGL_WIDTH,640,EGL_HEIGHT,480,EGL_NONE},version[]={EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE};
  surface=eglCreatePbufferSurface(display,config,size);context=eglCreateContext(display,config,EGL_NO_CONTEXT,version);
  if(!eglMakeCurrent(display,surface,surface,context))throw std::runtime_error("No GLES context");
  void* lib=dlopen(libPath,RTLD_NOW|RTLD_LOCAL);if(!lib)throw std::runtime_error(dlerror());
  auto symbol=[&](const char* name){auto value=dlsym(lib,name);if(!value)throw std::runtime_error(name);return value;};
  reinterpret_cast<void(*)(retro_environment_t)>(symbol("retro_set_environment"))(environment);
  reinterpret_cast<void(*)(retro_video_refresh_t)>(symbol("retro_set_video_refresh"))([](const void*,unsigned,unsigned,size_t){});
  reinterpret_cast<void(*)(retro_audio_sample_t)>(symbol("retro_set_audio_sample"))([](int16_t,int16_t){});
  reinterpret_cast<void(*)(retro_audio_sample_batch_t)>(symbol("retro_set_audio_sample_batch"))([](const int16_t*,size_t count)->size_t{return count;});
  reinterpret_cast<void(*)(retro_input_poll_t)>(symbol("retro_set_input_poll"))([](){});
  reinterpret_cast<void(*)(retro_input_state_t)>(symbol("retro_set_input_state"))([](unsigned,unsigned,unsigned,unsigned)->int16_t{return 0;});
  struct sigaction baseline{};sigaction(SIGSEGV,nullptr,&baseline);
  reinterpret_cast<void(*)()>(symbol("retro_init"))();
  if(exePath[0]) {
  fprintf(stderr,"ART stage: load\n");retro_game_info game{exePath,nullptr,0,nullptr};
  if(!reinterpret_cast<bool(*)(const retro_game_info*)>(symbol("retro_load_game"))(&game))throw std::runtime_error("Core rejected generated executable");
  fprintf(stderr,"ART stage: context reset\n");if(!render.context_reset)throw std::runtime_error("No GLES context callback");render.context_reset();
  for(int i=0;i<10;i++)reinterpret_cast<void(*)()>(symbol("retro_run"))();
  auto ram=reinterpret_cast<void*(*)(unsigned)>(symbol("retro_get_memory_data"))(RETRO_MEMORY_SYSTEM_RAM);
  if(!ram || *reinterpret_cast<uint32_t*>(static_cast<char*>(ram)+0x100200)!=0x4946504c)throw std::runtime_error("Original PS2 CPU program did not execute");
  fprintf(stderr,"ART stage: teardown\n");
  if(render.context_destroy)render.context_destroy();
  reinterpret_cast<void(*)()>(symbol("retro_unload_game"))();
  }
  reinterpret_cast<void(*)()>(symbol("retro_deinit"))();
  struct sigaction restored{};sigaction(SIGSEGV,nullptr,&restored);
  if(restored.sa_sigaction!=baseline.sa_sigaction)throw std::runtime_error("Core did not restore the Android signal handler");
  dlclose(lib);
 }catch(const std::exception& e){error=e.what();}
 eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
 if(context!=EGL_NO_CONTEXT)eglDestroyContext(display,context);if(surface!=EGL_NO_SURFACE)eglDestroySurface(display,surface);eglTerminate(display);
 env->ReleaseStringUTFChars(library,libPath);env->ReleaseStringUTFChars(root,rootPath);env->ReleaseStringUTFChars(executable,exePath);return env->NewStringUTF(error.c_str());
}
