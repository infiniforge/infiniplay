package com.infiniplay

import android.content.Context
import com.infiniplay.core.Console
import org.json.JSONObject

enum class VideoShaderChoice(val title: String) {
    PIXEL("Pixel scaling"), SMOOTH("Smooth shading"), LCD("LCD"), CRT("CRT");
    companion object { fun from(value: String?) = values().firstOrNull { it.name == value } ?: PIXEL }
}

data class VideoShaderConfig(
    val choice: VideoShaderChoice = VideoShaderChoice.PIXEL,
    val subpixel: String = "none", val gapTone: String = "lightest", val monoDark: String = "black", val monoLight: String = "green",
    val crtMask: String = "shadow_mask", val crtOrientation: String = "vertical", val crtOrder: String = "rgb",
)

/** Console-specific logical panel profiles for the selectable LCD treatment. */
object VideoShaderProfiles {
    data class Panel(val width: Int, val height: Int, val color: Boolean, val bits: String,
                     val subpixel: String, val gap: String, val tint: String, val dark: String = "black", val colorBits: String = "8")
    fun panel(system: Console, screen: Int): Panel = when (system) {
        Console.MEGACHIP -> Panel(256,192,true,"8","none","lightest","neutral")
        Console.GB -> Panel(160,144,false,"2","none","lightest","green","dark_green")
        Console.GBC -> Panel(160,144,true,"4","rgb_vertical","lightest","green",colorBits="5")
        Console.GAMEGEAR -> Panel(160,144,true,"4","rgb_vertical","lightest","neutral",colorBits="4")
        Console.LYNX -> Panel(160,102,true,"4","rgb_vertical","darkest","neutral",colorBits="4")
        Console.GBA -> Panel(240,160,true,"4","rgb_vertical","darkest","neutral",colorBits="5")
        Console.NGP -> Panel(160,152,false,"4","none","lightest","gray")
        Console.NGPC -> Panel(160,152,true,"4","rgb_vertical","darkest","neutral",colorBits="4")
        Console.WONDERSWAN -> Panel(224,144,false,"4","none","lightest","gray")
        Console.WONDERSWANCOLOR -> Panel(224,144,true,"4","rgb_vertical","darkest","neutral",colorBits="4")
        Console.DS -> Panel(256,192,true,"8",if(screen==0) "rgb_vertical" else "bgr_vertical","darkest","neutral",colorBits="6")
        Console.THREEDS -> if (screen == 0) Panel(400,240,true,"8","rgb_vertical","darkest","neutral")
            else Panel(320,240,true,"8","rgb_vertical","darkest","neutral")
        Console.VMU -> Panel(48,32,false,"1","none","lightest","light_green","dark_gray_green")
        Console.PSP -> Panel(480,272,true,"8","rgb_vertical","darkest","neutral")
        // Virtual Boy uses red LEDs rather than an LCD; this is a red monochrome panel-style simulation.
        Console.VIRTUALBOY -> Panel(384,224,false,"1","none","darkest","red","dark_red")
        else -> Panel(256,224,true,"4","rgb_vertical","darkest","neutral")
    }
    fun defaults(system: Console, screen: Int, choice: VideoShaderChoice = VideoShaderChoice.PIXEL): VideoShaderConfig {
        val p = panel(system, screen)
        return VideoShaderConfig(choice, p.subpixel, p.gap, p.dark, p.tint)
    }
}

/** Shader selections are scoped to a game and displayed screen, and survive relaunches. */
class VideoShaderStore(context: Context) {
    private val preferences = context.getSharedPreferences("video-shaders", Context.MODE_PRIVATE)
    private fun key(game: String, screen: Int) = "$game:$screen"
    fun get(game: String, system: Console, screen: Int): VideoShaderConfig {
        val profile = VideoShaderProfiles.defaults(system, screen)
        val json = runCatching { JSONObject(preferences.getString(key(game, screen), "{}") ?: "{}") }.getOrDefault(JSONObject())
        return VideoShaderConfig(VideoShaderChoice.from(json.optString("choice", "PIXEL")),
            json.optString("subpixel", profile.subpixel), json.optString("gapTone", profile.gapTone),
            json.optString("monoDark", profile.monoDark), json.optString("monoLight", profile.monoLight),
            json.optString("crtMask", "shadow_mask"),
            json.optString("crtOrientation", "vertical"), json.optString("crtOrder", "rgb"))
    }
    fun put(game: String, screen: Int, value: VideoShaderConfig) {
        preferences.edit().putString(key(game, screen), JSONObject().put("choice", value.choice.name)
            .put("subpixel", value.subpixel).put("gapTone", value.gapTone).put("monoDark", value.monoDark).put("monoLight", value.monoLight)
            .put("crtMask", value.crtMask).put("crtOrientation", value.crtOrientation).put("crtOrder", value.crtOrder).toString()).apply()
    }
}
