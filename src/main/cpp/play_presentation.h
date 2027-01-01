// Preserve the core's GLES state across frontend presentation in a shared context.
#pragma once
#include <GLES3/gl3.h>
#include <jni.h>
#include <algorithm>
#include <array>
#include <cstdio>
#include "play_diagnostics.h"

static bool playVideoDiagnostics = false, playVideoSample = false, playVideoHardware = false;
static unsigned long long playVideoFrames = 0, playVideoErrorCount = 0;
extern "C" JNIEXPORT void JNICALL Java_com_infiniplay_NativeScreens_videoDiagnostics(JNIEnv*,jclass,jboolean enabled) {
    playVideoDiagnostics = enabled;
    playVideoFrames = playVideoErrorCount = 0;
}
static void playVideoErrors(const char* stage) {
    if (!playVideoHardware) return;
    for (int i=0;i<8;++i) {
        const GLenum error=glGetError();
        if (error==GL_NO_ERROR) break;
        ++playVideoErrorCount;
        if (playVideoDiagnostics && (playVideoErrorCount<=8 || playVideoSample)) {
            char line[180];std::snprintf(line,sizeof(line),"video.gl stage=%s frame=%llu error=0x%x count=%llu",stage,playVideoFrames,error,playVideoErrorCount);
            playDiagnosticCoreLog(2,line);
        }
    }
}
static void playVideoTrace(const char* stage,GLuint texture,int width,int height) {
    if (!playVideoSample) return;
    GLint draw=0,read=0,viewport[4]{},program=0;
    glGetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING,&draw);glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING,&read);
    glGetIntegerv(GL_VIEWPORT,viewport);glGetIntegerv(GL_CURRENT_PROGRAM,&program);
    GLuint sampleBuffer=0;
    if (texture) {
        glGenFramebuffers(1,&sampleBuffer);glBindFramebuffer(GL_READ_FRAMEBUFFER,sampleBuffer);
        glFramebufferTexture2D(GL_READ_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,texture,0);
    } else glBindFramebuffer(GL_READ_FRAMEBUFFER,0);
    const GLenum status=glCheckFramebufferStatus(GL_READ_FRAMEBUFFER);
    unsigned char pixels[5][4]{};
    if (status==GL_FRAMEBUFFER_COMPLETE && width>0 && height>0) {
        const int fractions[5][2]={{1,1},{1,3},{2,2},{3,1},{3,3}};
        for(int i=0;i<5;++i)glReadPixels(std::min(width-1,width*fractions[i][0]/4),std::min(height-1,height*fractions[i][1]/4),1,1,GL_RGBA,GL_UNSIGNED_BYTE,pixels[i]);
    }
    glBindFramebuffer(GL_READ_FRAMEBUFFER,read);
    if(sampleBuffer)glDeleteFramebuffers(1,&sampleBuffer);
    char line[640];std::snprintf(line,sizeof(line),
        "video.present stage=%s frame=%llu texture=%u size=%dx%d draw=%d read=%d viewport=%d,%d,%d,%d program=%d status=0x%x samples=%02x%02x%02x,%02x%02x%02x,%02x%02x%02x,%02x%02x%02x,%02x%02x%02x",
        stage,playVideoFrames,texture,width,height,draw,read,viewport[0],viewport[1],viewport[2],viewport[3],program,status,
        pixels[0][0],pixels[0][1],pixels[0][2],pixels[1][0],pixels[1][1],pixels[1][2],pixels[2][0],pixels[2][1],pixels[2][2],pixels[3][0],pixels[3][1],pixels[3][2],pixels[4][0],pixels[4][1],pixels[4][2]);
    playDiagnosticCoreLog(1,line);playVideoErrors(stage);
}
class PlayPresentationState {
    bool active;
    GLint vertexArray{},arrayBuffer{},program{},draw{},read{},viewport[4]{},scissor[4]{},activeTexture{},packBuffer{},unpackBuffer{};
    GLint packAlignment{},packRowLength{},packSkipPixels{},packSkipRows{};
    GLint textures[3]{},samplers[3]{};
    GLboolean mask[4]{};
    GLfloat clearColor[4]{};
    static constexpr std::array<GLenum,9> capabilities{GL_BLEND,GL_CULL_FACE,GL_DEPTH_TEST,GL_STENCIL_TEST,GL_SCISSOR_TEST,GL_DITHER,GL_RASTERIZER_DISCARD,GL_POLYGON_OFFSET_FILL,GL_SAMPLE_COVERAGE};
    GLboolean enabled[capabilities.size()]{};
public:
    explicit PlayPresentationState(bool hardware):active(hardware) {
        if(!active)return;
        playVideoHardware=true;
        ++playVideoFrames;playVideoSample=playVideoDiagnostics && (playVideoFrames<=2 || playVideoFrames==60 || playVideoFrames==180 || playVideoFrames%600==0);
        playVideoErrors("core-boundary");
        glGetIntegerv(GL_VERTEX_ARRAY_BINDING,&vertexArray);glGetIntegerv(GL_ARRAY_BUFFER_BINDING,&arrayBuffer);
        glGetIntegerv(GL_CURRENT_PROGRAM,&program);glGetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING,&draw);glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING,&read);
        glGetIntegerv(GL_VIEWPORT,viewport);glGetIntegerv(GL_SCISSOR_BOX,scissor);glGetIntegerv(GL_ACTIVE_TEXTURE,&activeTexture);
        glGetBooleanv(GL_COLOR_WRITEMASK,mask);glGetFloatv(GL_COLOR_CLEAR_VALUE,clearColor);
        glGetIntegerv(GL_PIXEL_PACK_BUFFER_BINDING,&packBuffer);glGetIntegerv(GL_PIXEL_UNPACK_BUFFER_BINDING,&unpackBuffer);
        glGetIntegerv(GL_PACK_ALIGNMENT,&packAlignment);glGetIntegerv(GL_PACK_ROW_LENGTH,&packRowLength);glGetIntegerv(GL_PACK_SKIP_PIXELS,&packSkipPixels);glGetIntegerv(GL_PACK_SKIP_ROWS,&packSkipRows);
        for(unsigned i=0;i<capabilities.size();++i){enabled[i]=glIsEnabled(capabilities[i]);glDisable(capabilities[i]);}
        for(int i=0;i<3;++i){glActiveTexture(GL_TEXTURE0+i);glGetIntegerv(GL_TEXTURE_BINDING_2D,&textures[i]);glGetIntegerv(GL_SAMPLER_BINDING,&samplers[i]);glBindSampler(i,0);}
        glActiveTexture(GL_TEXTURE0);glBindVertexArray(0);glBindBuffer(GL_ARRAY_BUFFER,0);
        glBindBuffer(GL_PIXEL_PACK_BUFFER,0);glBindBuffer(GL_PIXEL_UNPACK_BUFFER,0);
        glPixelStorei(GL_PACK_ALIGNMENT,4);glPixelStorei(GL_PACK_ROW_LENGTH,0);glPixelStorei(GL_PACK_SKIP_PIXELS,0);glPixelStorei(GL_PACK_SKIP_ROWS,0);
        glColorMask(GL_TRUE,GL_TRUE,GL_TRUE,GL_TRUE);
        if(playVideoSample){char line[320];std::snprintf(line,sizeof(line),"video.core-state frame=%llu vao=%d program=%d draw=%d viewport=%d,%d,%d,%d sampler=%d,%d,%d mask=%d%d%d%d blend=%d cull=%d stencil=%d discard=%d",playVideoFrames,vertexArray,program,draw,viewport[0],viewport[1],viewport[2],viewport[3],samplers[0],samplers[1],samplers[2],mask[0],mask[1],mask[2],mask[3],enabled[0],enabled[1],enabled[3],enabled[6]);playDiagnosticCoreLog(1,line);}
    }
    ~PlayPresentationState(){
        if(!active)return;
        playVideoErrors("host-present");
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER,draw);glBindFramebuffer(GL_READ_FRAMEBUFFER,read);
        glViewport(viewport[0],viewport[1],viewport[2],viewport[3]);glScissor(scissor[0],scissor[1],scissor[2],scissor[3]);glUseProgram(program);
        for(int i=0;i<3;++i){glActiveTexture(GL_TEXTURE0+i);glBindTexture(GL_TEXTURE_2D,textures[i]);glBindSampler(i,samplers[i]);}
        glActiveTexture(activeTexture);glBindVertexArray(vertexArray);glBindBuffer(GL_ARRAY_BUFFER,arrayBuffer);
        glBindBuffer(GL_PIXEL_PACK_BUFFER,packBuffer);glBindBuffer(GL_PIXEL_UNPACK_BUFFER,unpackBuffer);
        glPixelStorei(GL_PACK_ALIGNMENT,packAlignment);glPixelStorei(GL_PACK_ROW_LENGTH,packRowLength);glPixelStorei(GL_PACK_SKIP_PIXELS,packSkipPixels);glPixelStorei(GL_PACK_SKIP_ROWS,packSkipRows);
        glColorMask(mask[0],mask[1],mask[2],mask[3]);glClearColor(clearColor[0],clearColor[1],clearColor[2],clearColor[3]);
        for(unsigned i=0;i<capabilities.size();++i){if(enabled[i])glEnable(capabilities[i]);else glDisable(capabilities[i]);}
        playVideoSample=false;playVideoHardware=false;
    }
};
