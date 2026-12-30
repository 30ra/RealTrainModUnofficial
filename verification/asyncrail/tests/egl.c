// SPDX-License-Identifier: LGPL-3.0-only
// Copyright (c) 2026 RTMU Optimization contributors.

#include <EGL/egl.h>
#include <jni.h>
static EGLDisplay display;
static EGLContext ctx;
static EGLSurface surf;
JNIEXPORT jint JNICALL Java_asyncrail_Graphics_open(JNIEnv *env,jclass cls){
    display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if(!eglInitialize(display,NULL,NULL) || !eglBindAPI(EGL_OPENGL_API))return eglGetError();
    EGLint cfg[]={EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_BIT,EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE};
    EGLConfig c;
    EGLint n;
    if(!eglChooseConfig(display,cfg,&c,1,&n) || !n)return -1;
    EGLint dims[]={EGL_WIDTH,128,EGL_HEIGHT,128,EGL_NONE};
    surf=eglCreatePbufferSurface(display,c,dims);
    EGLint opts[]={EGL_CONTEXT_MAJOR_VERSION,3,EGL_CONTEXT_MINOR_VERSION,2,EGL_CONTEXT_OPENGL_PROFILE_MASK,EGL_CONTEXT_OPENGL_CORE_PROFILE_BIT,EGL_NONE};
    ctx=eglCreateContext(display,c,EGL_NO_CONTEXT,opts);
    if(!eglMakeCurrent(display,surf,surf,ctx))return eglGetError();
    return 0;
}
JNIEXPORT void JNICALL Java_asyncrail_Graphics_close(JNIEnv *env,jclass cls){
    eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);
    eglDestroyContext(display,ctx);
    eglDestroySurface(display,surf);
    eglTerminate(display);
}
