// Exercise the compiled shared host presenter, without test-side graphics-state fixes.
#include "video.h"
#include <GLES3/gl3.h>
using namespace libretrodroid;
static Video* video;
extern "C" void createVideo(){
 video=new Video({true,640,480,true,true,3,1},{ShaderManager::Type::SHADER_DEFAULT,{}},true,0,false,false,{0,0,1,1},{});
 video->updateScreenSize(640,480);video->updateAspectRatio(4.f/3.f);
}
extern "C" uintptr_t framebuffer(){return video->getCurrentFramebuffer();}
extern "C" void present(const void* data,unsigned w,unsigned h,size_t pitch){video->onNewFrame(data,w,h,pitch);video->renderFrame();}
