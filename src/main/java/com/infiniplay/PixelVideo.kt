package com.infiniplay

import android.opengl.EGL14
import android.opengl.GLES30 as GL
import android.util.Log
import com.infiniplay.core.Console
import org.infiniforge.fx.api.*
import org.infiniforge.fx.gles.GlesFxEngine

/** Final InfiniFX pass shared by every Libretro session and every displayed screen. */
object PixelVideo {
    private var context: android.opengl.EGLContext? = null
    private var engine: GlesFxEngine? = null
    private var target: FxRenderTarget? = null
    private var intermediate: FxRenderTarget? = null
    private var frame = 0L
    private var lastTimestamp = 0L
    private var lastError: String? = null
    private var diagnosticFrames = 0L
    @Volatile private var outputWidth = 1
    @Volatile private var outputHeight = 1
    @Volatile private var console = Console.NES
    @Volatile private var sourceRects = listOf(floatArrayOf(0f, 0f, 1f, 1f))
    @Volatile private var destinationRects = listOf(floatArrayOf(0f, 0f, 1f, 1f))
    @Volatile private var settings = listOf(VideoShaderConfig())

    /** UI thread publishes presentation geometry and per-screen choices; GL thread consumes snapshots. */
    @JvmStatic fun configure(width: Int, height: Int, system: Console,
                             source: Array<FloatArray>, destination: Array<FloatArray>,
                             configs: Array<VideoShaderConfig>) {
        outputWidth = width.coerceAtLeast(1); outputHeight = height.coerceAtLeast(1); console = system
        sourceRects = source.map { it.copyOf() }.ifEmpty { listOf(floatArrayOf(0f,0f,1f,1f)) }
        destinationRects = destination.map { it.copyOf() }.ifEmpty { listOf(floatArrayOf(0f,0f,1f,1f)) }
        settings = configs.toList().ifEmpty { listOf(VideoShaderConfig()) }
    }

    @JvmStatic fun update(screen: Int, value: VideoShaderConfig) {
        val next = settings.toMutableList()
        while (next.size <= screen) next.add(VideoShaderConfig())
        next[screen] = value
        settings = next
    }

    /** Called on the GL thread when Libretro creates a new EGL surface. */
    @JvmStatic fun newSurface() {
        context = null; engine = null; target = null; intermediate = null; frame = 0L; lastTimestamp = 0L; lastError = null; diagnosticFrames = 0L
    }

    /** Drop temporal effect history after restoring a core state on the GL thread. */
    @JvmStatic fun discontinuity() {
        engine?.resetHistory(FxDiscontinuity.RESET)
        frame = 0L
        lastTimestamp = 0L
    }

    @JvmStatic fun render(name: Int, width: Int, height: Int, sourceBottomLeft: Boolean): Int {
        if (name <= 0 || width <= 0 || height <= 0) return 0
        val sampled = BuildConfig.DEBUG && console in setOf(Console.GAMECUBE, Console.WII) && (++diagnosticFrames <= 2L || diagnosticFrames == 60L || diagnosticFrames == 180L || diagnosticFrames % 600L == 0L)
        return try {
            val current = EGL14.eglGetCurrentContext()
            if (context != current || engine == null) {
                context = current; engine = GlesFxEngine(); target = null; intermediate = null; frame = 0L; lastTimestamp = 0L
            }
            val outW = outputWidth.coerceAtMost(8192).coerceAtLeast(1)
            val outH = outputHeight.coerceAtMost(8192).coerceAtLeast(1)
            val output = ensureTarget(target, outW, outH).also { target = it }
            val screenImage = ensureTarget(intermediate, outW, outH).also { intermediate = it }
            val oldFramebuffer = IntArray(1); GL.glGetIntegerv(GL.GL_FRAMEBUFFER_BINDING, oldFramebuffer, 0)
            GL.glBindFramebuffer(GL.GL_FRAMEBUFFER, output.framebufferName)
            GL.glViewport(0, 0, outW, outH); GL.glClearColor(0f,0f,0f,1f); GL.glClear(GL.GL_COLOR_BUFFER_BIT)
            GL.glBindFramebuffer(GL.GL_FRAMEBUFFER, oldFramebuffer[0])

            val now = System.nanoTime().coerceAtLeast(0L)
            val delta = if (lastTimestamp == 0L) 0f else ((now-lastTimestamp).coerceAtLeast(0L)/1_000_000_000f)
            lastTimestamp = now
            val sourceRectsNow = sourceRects
            val destinationRectsNow = destinationRects
            val configsNow = settings
            val screens = maxOf(sourceRectsNow.size, destinationRectsNow.size, configsNow.size).coerceAtMost(2)
            if (sampled) PlayDiagnostics.event("video.fx", "frame=$diagnosticFrames input=$name ${width}x$height output=${outW}x$outH target=${output.framebufferName}/${output.attachedTextureName} flip=$sourceBottomLeft source=${sourceRectsNow.joinToString { it.joinToString() }} destination=${destinationRectsNow.joinToString { it.joinToString() }} shaders=${configsNow.joinToString { it.choice.name }}")
            for (screen in 0 until screens) {
                val src = sourceRectsNow.getOrElse(screen) { sourceRectsNow.last() }
                val dst = destinationRectsNow.getOrElse(screen) { destinationRectsNow.last() }
                val config = configsNow.getOrElse(screen) { configsNow.last() }
                val content = if (sourceBottomLeft) FxRect(src[0],1f-src[3],src[2],1f-src[1])
                    else FxRect(src[0],src[1],src[2],src[3])
                // The final native quad flips V for top-left-origin cores. Keep the
                // destination in matching GL coordinates so it lands at the same top edge.
                val display = if (sourceBottomLeft) FxRect(dst[0],1f-dst[3],dst[2],1f-dst[1])
                    else FxRect(dst[0],dst[1],dst[2],dst[3])
                val panel = VideoShaderProfiles.panel(console, screen)
                val sampling = if (config.choice == VideoShaderChoice.SMOOTH || config.choice == VideoShaderChoice.CRT)
                    FxSampling.LINEAR else FxSampling.NEAREST
                val graph = graph(config, panel)
                val input = FxTexture(name,width,height,alphaMode=FxAlphaMode.OPAQUE,sampling=sampling)
                val full = FxRect(0f,0f,1f,1f)
                val effectGeometry = FxGeometry(width,height,outW,outH,contentRect=content,displayRect=full)
                val effectTarget = screenImage.copy(viewport=full)
                val effected = engine!!.render(graph,FxFrameInput(now,delta,++frame,effectGeometry,input),effectTarget)
                if (effected !is FxRenderResult.Success) { report(effected.toString()); return 0 }

                // Place the completed screen image exactly once. Rendering the effect
                // against a sub-viewport makes display shaders sample and scale in a
                // different coordinate space from the non-shader path.
                val composedInput = FxTexture(screenImage.attachedTextureName!!,outW,outH,
                    alphaMode=FxAlphaMode.OPAQUE,sampling=sampling)
                val placement = FxGeometry(outW,outH,outW,outH,contentRect=full,displayRect=display)
                val composed = engine!!.render(FxGraph("screen-placement",emptyList(),emptyList()),
                    FxFrameInput(now,delta,++frame,placement,composedInput),output)
                if (composed !is FxRenderResult.Success) { report(composed.toString()); return 0 }
            }
            if (sampled) PlayDiagnostics.event("video.fx.ready", "frame=$diagnosticFrames texture=${output.attachedTextureName} viewport=${outW}x$outH")
            output.attachedTextureName!!
        } catch (error: Exception) { report(error.toString()); 0 }
    }

    private fun graph(config: VideoShaderConfig, panel: VideoShaderProfiles.Panel): FxGraph {
        val effect: String
        val parameters: Map<String,FxParameterValue>
        when (config.choice) {
            VideoShaderChoice.PIXEL, VideoShaderChoice.SMOOTH -> return FxGraph("${config.choice.name.lowercase()}-scale",emptyList(),emptyList())
            VideoShaderChoice.LCD -> {
                effect="display:lcd"
                fun monochromeColor(color: String): List<Float> = when(color) {
                    "black" -> listOf(0f,0f,0f); "dark_green" -> listOf(.06f,.14f,.06f)
                    "dark_gray_green" -> listOf(.12f,.15f,.11f); "dark_gray" -> listOf(.12f,.12f,.12f)
                    "dark_amber" -> listOf(.18f,.07f,.015f); "dark_red" -> listOf(.14f,.008f,.004f)
                    "green", "light_green" -> listOf(.48f,.64f,.36f)
                    "gray", "light_gray" -> listOf(.72f,.72f,.68f)
                    "light_amber" -> listOf(1f,.48f,.08f); "red", "light_red" -> listOf(.95f,.08f,.05f)
                    else -> listOf(1f,1f,1f)
                }
                val tint = monochromeColor(config.monoLight)
                val darkTint = monochromeColor(config.monoDark)
                parameters=mapOf(
                    "logicalWidth" to FxParameterValue.IntValue(panel.width),
                    "logicalHeight" to FxParameterValue.IntValue(panel.height),
                    "mode" to FxParameterValue.EnumValue(if(panel.color) "color" else "grayscale"),
                    "grayscaleBits" to FxParameterValue.EnumValue(panel.bits),
                    "colorBits" to FxParameterValue.EnumValue(panel.colorBits),
                    "grayscaleTint" to FxParameterValue.VectorValue(tint),
                    "grayscaleLightColor" to FxParameterValue.VectorValue(tint),
                    "grayscaleDarkColor" to FxParameterValue.VectorValue(darkTint),
                    "subpixelLayout" to FxParameterValue.EnumValue(config.subpixel),
                    "pixelGap" to FxParameterValue.FloatValue(.06f),
                    "pixelGapTone" to FxParameterValue.EnumValue(config.gapTone),
                )
            }
            VideoShaderChoice.CRT -> {
                effect="display:crt"
                parameters=mapOf(
                    "mask" to FxParameterValue.EnumValue(config.crtMask),
                    "orientation" to FxParameterValue.EnumValue(config.crtOrientation),
                    "subpixelOrder" to FxParameterValue.EnumValue(config.crtOrder),
                    "maskStrength" to FxParameterValue.FloatValue(.72f),
                    "maskPitch" to FxParameterValue.FloatValue(2.5f),
                )
            }
        }
        return FxGraph("${config.choice.name.lowercase()}-${panel.width}x${panel.height}",
            listOf(FxNode("effect",effect,parameters)),
            listOf(FxConnection(FxGraph.SOURCE_NODE_ID,"effect","image")),"effect")
    }

    private fun ensureTarget(existing: FxRenderTarget?, width: Int, height: Int): FxRenderTarget {
        if (existing?.width == width && existing.height == height) return existing
        existing?.let { old ->
            GL.glDeleteFramebuffers(1,intArrayOf(old.framebufferName),0)
            old.attachedTextureName?.let { GL.glDeleteTextures(1,intArrayOf(it),0) }
        }
        val oldFramebuffer=IntArray(1); GL.glGetIntegerv(GL.GL_FRAMEBUFFER_BINDING,oldFramebuffer,0)
        val texture=IntArray(1); val framebuffer=IntArray(1)
        GL.glGenTextures(1,texture,0); GL.glBindTexture(GL.GL_TEXTURE_2D,texture[0])
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MIN_FILTER,GL.GL_NEAREST)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_MAG_FILTER,GL.GL_NEAREST)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_S,GL.GL_CLAMP_TO_EDGE)
        GL.glTexParameteri(GL.GL_TEXTURE_2D,GL.GL_TEXTURE_WRAP_T,GL.GL_CLAMP_TO_EDGE)
        GL.glTexImage2D(GL.GL_TEXTURE_2D,0,GL.GL_RGBA8,width,height,0,GL.GL_RGBA,GL.GL_UNSIGNED_BYTE,null)
        GL.glGenFramebuffers(1,framebuffer,0); GL.glBindFramebuffer(GL.GL_FRAMEBUFFER,framebuffer[0])
        GL.glFramebufferTexture2D(GL.GL_FRAMEBUFFER,GL.GL_COLOR_ATTACHMENT0,GL.GL_TEXTURE_2D,texture[0],0)
        val status=GL.glCheckFramebufferStatus(GL.GL_FRAMEBUFFER); GL.glBindFramebuffer(GL.GL_FRAMEBUFFER,oldFramebuffer[0])
        check(status==GL.GL_FRAMEBUFFER_COMPLETE) { "InfiniFX video framebuffer is incomplete (0x${status.toString(16)})" }
        return FxRenderTarget(framebuffer[0],width,height,texture[0],alphaMode=FxAlphaMode.OPAQUE)
    }

    private fun report(message: String) { if(message!=lastError) { lastError=message; Log.e("InfiniPlayPixelVideo",message) } }
}

/** GLRetroView callback: optional stereo conversion, then full-resolution per-screen effects. */
object GameVideo {
    @JvmStatic fun render(name: Int,width: Int,height: Int,eye: Int,fresh: Boolean,sourceBottomLeft: Boolean): Int {
        val stereo=if(StereoVideo.enabled) StereoVideo.render(name,width,height,eye,fresh) else 0
        val source=if(stereo>0) stereo else name
        return PixelVideo.render(source,width,height,sourceBottomLeft).takeIf { it>0 } ?: stereo
    }
}
