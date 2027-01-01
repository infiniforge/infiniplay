package com.infiniplay

import android.opengl.EGL14
import android.opengl.GLES30 as GL
import android.util.Log
import com.infiniplay.core.Console
import org.infiniforge.fx.api.*
import org.infiniforge.fx.gles.*

/** Called by the app-owned final-pass bridge on Libretro's GL thread. */
object StereoVideo {
    val modes = listOf(FxStereoMode.FLAT_LEFT,FxStereoMode.ANAGLYPH,FxStereoMode.PARALLEL,FxStereoMode.CROSS_EYE,FxStereoMode.CARDBOARD,FxStereoMode.VIEWPOINT)
    val labels = listOf("Flat","Anaglyph","Parallel","Cross-eye","Cardboard","Tilt")
    @Volatile var enabled = false
    @Volatile var selected = 0
    @Volatile var position = .5f
    @Volatile var nesShutter = 0
    @Volatile var nesGlasses: FxAnaglyph? = null
    @Volatile var detected = false
        private set
    @Volatile var onDetectionChanged: ((Boolean) -> Unit)? = null
    var system = Console.VIRTUALBOY
    private var context: android.opengl.EGLContext? = null
    private var renderer: GlesStereoRenderer? = null
    private var pairer: GlesStereoFramePairer? = null
    private var output: FxRenderTarget? = null
    private var presentable = false
    private var frame = 0L
    private var failure: String? = null
    fun newSurface() { context=null;renderer=null;pairer=null;output=null;frame=0;failure=null;presentable=false }
    fun resetDetection() { updateDetected(false) }
    fun setNesSourceConfigured(configured: Boolean) { if(system==Console.NES) updateDetected(configured) }
    private fun updateDetected(value: Boolean) {
        if(detected==value)return
        detected=value
        onDetectionChanged?.invoke(value)
    }
    fun discontinuity() { pairer?.reset();renderer?.invalidate();presentable=false }
    @JvmStatic fun render(name: Int,w: Int,h: Int,eye: Int,fresh: Boolean): Int { return try {
        if(context != EGL14.eglGetCurrentContext()) {
            context=EGL14.eglGetCurrentContext();renderer=GlesStereoRenderer();pairer=GlesStereoFramePairer();output=null;frame=0;presentable=false
        }
        if(!fresh) return if(presentable) output?.attachedTextureName ?: 0 else 0
        val version=++frame
        val texture=FxTexture(name,w,h,alphaMode=FxAlphaMode.OPAQUE)
        val input = when(system) {
            Console.VIRTUALBOY -> {
                updateDetected(true)
                FxStereoInput.SideBySide(texture,contentVersion=version)
            }
            Console.MASTERSYSTEM, Console.NES -> {
                if(system==Console.MASTERSYSTEM && eye in 0..1) updateDetected(true)
                if(system==Console.NES && nesShutter==0) {
                    if(nesGlasses!=null) updateDetected(true)
                    FxStereoInput.Anaglyph(texture,nesGlasses ?: return 0,version)
                } else {
                val taggedEye=if(system==Console.NES && nesShutter==2 && eye>=0) 1-eye else eye
                val signal=when(taggedEye) { 0->FxStereoEye.LEFT;1->FxStereoEye.RIGHT;else->null }
                val captured=pairer!!.capture(version,signal,texture)
                if(captured is GlesStereoCapture.Ready) captured.input else return if(signal!=null && presentable) output?.attachedTextureName ?: 0 else 0
                }
            }
            else -> FxStereoInput.Anaglyph(texture,nesGlasses ?: return 0,version)
        }
        val mode=modes[selected.coerceIn(modes.indices)]
        val packed=mode in listOf(FxStereoMode.PARALLEL,FxStereoMode.CROSS_EYE)
        val (ew,eh)=input.eyeSize()
        val ow=if(packed) ew*2 else ew
        val old=output
        if(old==null || old.width!=ow || old.height!=eh) {
            old?.let { GL.glDeleteTextures(1,intArrayOf(it.attachedTextureName!!),0);GL.glDeleteFramebuffers(1,intArrayOf(it.framebufferName),0) }
            val binding=IntArray(1);GL.glGetIntegerv(GL.GL_FRAMEBUFFER_BINDING,binding,0)
            val tex=IntArray(1);val fbo=IntArray(1)
            GL.glGenTextures(1,tex,0);GL.glBindTexture(GL.GL_TEXTURE_2D,tex[0])
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MIN_FILTER,GL.GL_LINEAR);GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MAG_FILTER,GL.GL_LINEAR)
            GL.glTexImage2D(GL.GL_TEXTURE_2D,0,GL.GL_RGBA8,ow,eh,0,GL.GL_RGBA,GL.GL_UNSIGNED_BYTE,null)
            GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_S,GL.GL_CLAMP_TO_EDGE);GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_T,GL.GL_CLAMP_TO_EDGE)
            GL.glGenFramebuffers(1,fbo,0);GL.glBindFramebuffer(GL.GL_FRAMEBUFFER,fbo[0]);GL.glFramebufferTexture2D(GL.GL_FRAMEBUFFER,GL.GL_COLOR_ATTACHMENT0,GL.GL_TEXTURE_2D,tex[0],0)
            output=FxRenderTarget(fbo[0],ow,eh,tex[0],alphaMode=FxAlphaMode.OPAQUE)
            GL.glBindFramebuffer(GL.GL_FRAMEBUFFER,binding[0])
        }
        val result=renderer!!.render(input,output!!,FxStereoOptions(mode,glasses=FxAnaglyph.RED_CYAN,viewPosition=position))
        if(result is FxRenderResult.Success) {
            decorateOutput(output!!, system==Console.VIRTUALBOY && mode in listOf(FxStereoMode.FLAT_LEFT,FxStereoMode.PARALLEL,FxStereoMode.CROSS_EYE), packed)
            presentable=true;output!!.attachedTextureName!!
        } else { report(result.toString());0 }
    } catch(error: Exception) { report(error.toString());0 }
    }
    /** Keep the converted red intensity and alpha; remove green/blue from both packed eyes. */
    private fun decorateOutput(target: FxRenderTarget, red: Boolean, divider: Boolean) {
        if(!red && !divider) return
        val box=IntArray(4).also { GL.glGetIntegerv(GL.GL_SCISSOR_BOX,it,0) }
        val framebuffer=IntArray(1).also { GL.glGetIntegerv(GL.GL_DRAW_FRAMEBUFFER_BINDING,it,0) }[0]
        val mask=IntArray(4).also { GL.glGetIntegerv(GL.GL_COLOR_WRITEMASK,it,0) }
        val clear=FloatArray(4).also { GL.glGetFloatv(GL.GL_COLOR_CLEAR_VALUE,it,0) }
        val scissor=GL.glIsEnabled(GL.GL_SCISSOR_TEST)
        try {
            GL.glBindFramebuffer(GL.GL_DRAW_FRAMEBUFFER,target.framebufferName)
            GL.glDisable(GL.GL_SCISSOR_TEST)
            if(red) {
                GL.glColorMask(false,true,true,false)
                GL.glClearColor(0f,0f,0f,0f)
                GL.glClear(GL.GL_COLOR_BUFFER_BIT)
            }
            if(divider) {
                GL.glEnable(GL.GL_SCISSOR_TEST)
                GL.glScissor(target.width/2-1,0,2,target.height)
                GL.glColorMask(true,true,true,true)
                GL.glClearColor(0f,0f,0f,1f)
                GL.glClear(GL.GL_COLOR_BUFFER_BIT)
            }
        } finally {
            GL.glColorMask(mask[0]!=0,mask[1]!=0,mask[2]!=0,mask[3]!=0)
            GL.glClearColor(clear[0],clear[1],clear[2],clear[3])
            GL.glScissor(box[0],box[1],box[2],box[3])
            if(scissor) GL.glEnable(GL.GL_SCISSOR_TEST) else GL.glDisable(GL.GL_SCISSOR_TEST)
            GL.glBindFramebuffer(GL.GL_DRAW_FRAMEBUFFER,framebuffer)
        }
    }
    private fun report(message: String) { if(message!=failure) {failure=message;Log.e("InfiniPlayStereo",message)} }
}
