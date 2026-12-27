package com.infiniplay

import com.infiniplay.core.Console
import org.infiniforge.fx.api.*
import org.junit.Assert.*
import org.junit.Test

/** Exercise the actual app parameter maps against the pinned public library. */
class DisplayCompatibilityTest {
    private fun graph(config: VideoShaderConfig, panel: VideoShaderProfiles.Panel): FxGraph {
        val method = PixelVideo::class.java.getDeclaredMethod("graph", VideoShaderConfig::class.java, VideoShaderProfiles.Panel::class.java)
        method.isAccessible = true
        return method.invoke(PixelVideo, config, panel) as FxGraph
    }

    @Test fun allConsolePanelParametersRemainSupported() {
        for (system in Console.values()) for (screen in 0..1) {
            val panel = VideoShaderProfiles.panel(system, screen)
            for (choice in listOf(VideoShaderChoice.LCD, VideoShaderChoice.CRT)) {
                val config = VideoShaderProfiles.defaults(system, screen, choice)
                FxGraphValidator.validate(graph(config, panel), BuiltinFx.byId)
            }
        }
    }

    @Test fun savedMonochromeColorsReachBothLibraryEndpoints() {
        val config = VideoShaderConfig(choice = VideoShaderChoice.LCD, monoDark = "dark_red", monoLight = "light_amber")
        val graph = graph(config, VideoShaderProfiles.panel(Console.VMU, 0))
        val params = graph.nodes.single().parameters
        val light = FxParameterValue.VectorValue(listOf(1f, .48f, .08f))
        assertEquals(light, params["grayscaleLightColor"])
        assertEquals(light, params["grayscaleTint"])
        assertEquals(FxParameterValue.VectorValue(listOf(.14f, .008f, .004f)), params["grayscaleDarkColor"])
        FxGraphValidator.validate(graph, BuiltinFx.byId)
    }

    @Test fun savedBgrPhosphorOrderRemainsSupported() {
        val graph = graph(VideoShaderConfig(choice = VideoShaderChoice.CRT, crtOrder = "bgr"), VideoShaderProfiles.panel(Console.NES, 0))
        assertEquals(FxParameterValue.EnumValue("bgr"), graph.nodes.single().parameters["subpixelOrder"])
        FxGraphValidator.validate(graph, BuiltinFx.byId)
    }
}
