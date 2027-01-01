// Package-level ART regression for the InfiniPlay GameCube graphics path.
#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <jni.h>
#include <cstdio>
#include <cstdlib>

namespace {
constexpr int width = 640, height = 1280;
EGLDisplay display;
EGLSurface surface;
EGLContext context;
void fail(JNIEnv* env, const char* message) {
    env->ThrowNew(env->FindClass("java/lang/AssertionError"), message);
}
}

extern "C" JNIEXPORT void JNICALL Java_com_infiniplay_DolphinArtSmoke_start(
        JNIEnv* env, jclass) {
    display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    EGLConfig config;
    EGLint count;
    const EGLint attributes[] = {EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE,
        EGL_OPENGL_ES3_BIT, EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8,
        EGL_DEPTH_SIZE, 24, EGL_STENCIL_SIZE, 8, EGL_NONE};
    const EGLint size[] = {EGL_WIDTH, width, EGL_HEIGHT, height, EGL_NONE};
    const EGLint version[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    if (!eglInitialize(display, nullptr, nullptr) ||
        !eglChooseConfig(display, attributes, &config, 1, &count) || !count)
        return fail(env, "No GLES3 pbuffer configuration");
    surface = eglCreatePbufferSurface(display, config, size);
    context = eglCreateContext(display, config, EGL_NO_CONTEXT, version);
    if (!eglMakeCurrent(display, surface, surface, context))
        return fail(env, "No GLES3 pbuffer");
}

// Sample block centers. These avoid the animated marker, checkerboard and border.
static bool bars(int y, const char* label) {
    GLubyte row[width*4]{};
    glReadPixels(0, y, width, 1, GL_RGBA, GL_UNSIGNED_BYTE, row);
    bool match = true;
    fprintf(stderr, "%s RGB:", label);
    for (int i = 0; i < 8; ++i) {
        auto* p = row + 4*(40+i*80);
        fprintf(stderr, " (%d,%d,%d)", p[0], p[1], p[2]);
        for (int channel = 0; channel < 3; ++channel)
            if (std::abs(p[channel] - 36*i) > 4) match = false;
    }
    fprintf(stderr, "\n");
    return match;
}

extern "C" JNIEXPORT jboolean JNICALL Java_com_infiniplay_DolphinArtSmoke_sample(
        JNIEnv*, jclass, jint texture, jboolean fx) {
    GLint read;
    GLuint fbo;
    glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING, &read);
    glGenFramebuffers(1, &fbo);
    glBindFramebuffer(GL_READ_FRAMEBUFFER, fbo);
    glFramebufferTexture2D(GL_READ_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
    bool ok = glCheckFramebufferStatus(GL_READ_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE &&
              bars(fx ? height-120 : 360, fx ? "PixelVideo" : "Dolphin");
    glBindFramebuffer(GL_READ_FRAMEBUFFER, read);
    glDeleteFramebuffers(1, &fbo);
    return ok;
}

extern "C" JNIEXPORT void JNICALL Java_com_swordfish_libretrodroid_LibretroDroid_step(JNIEnv*, jclass, jobject);
extern "C" JNIEXPORT void JNICALL Java_com_infiniplay_DolphinArtSmoke_draw(JNIEnv* env, jobject self) {
    int errors = 0;
    for (int n = 0; n < 60; ++n) {
        Java_com_swordfish_libretrodroid_LibretroDroid_step(env, nullptr, self);
        if (env->ExceptionCheck()) return;
        GLenum error = glGetError();
        if (error && errors++ < 3)
            fprintf(stderr, "GL after host step %d: 0x%x\n", n, error);
    }
    GLint read = 0;
    glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING, &read);
    glBindFramebuffer(GL_READ_FRAMEBUFFER, 0);
    // The fitted 640x480 game occupies the top of a 640x1280 portrait screen.
    bool match = bars(height-120, "Portrait screen");
    glBindFramebuffer(GL_READ_FRAMEBUFFER, read);
    if (errors || glGetError()) return fail(env, "GLES error during display or readback");
    if (!match) return fail(env, "Missing grayscale bars in the portrait game area");
}

extern "C" JNIEXPORT void JNICALL Java_com_infiniplay_DolphinArtSmoke_stop(JNIEnv*, jclass) {
    eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    eglDestroyContext(display, context);
    eglDestroySurface(display, surface);
    eglTerminate(display);
}
