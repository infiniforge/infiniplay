package com.infiniplay

import android.content.res.AssetManager
import android.graphics.Picture
import android.util.Log
import com.caverock.androidsvg.SVG
import com.infiniplay.core.Console
import com.infiniplay.core.PadLayout
import com.infiniplay.core.ControllerPlacement
import org.json.JSONObject

/** The packaged reference surfaces are independent of the overlay's emulator key bindings. */
internal class ControllerArtwork(private val assets: AssetManager) {
    data class Surface(
        val svg: String,
        val bounds: ControllerPlacement.Bounds,
        val rotation: Float,
        val zIndex: Int,
    )

    private val index by lazy {
        runCatching { JSONObject(assets.open("controllers/layouts.json").bufferedReader().use { it.readText() }) }
            .onFailure { Log.w("InfiniPlay", "Could not load controller artwork layouts", it) }
            .getOrNull()
    }
    private val surfaces = mutableMapOf<String, Map<String, Surface>>()
    private val pictures = mutableMapOf<String, Picture?>()

    fun surfaces(system: Console): Map<String, Surface> =
        surfaces(index?.getJSONObject("consoles")?.optString(system.name).orEmpty())

    fun surfaces(profile: String): Map<String, Surface> = surfaces.getOrPut(profile) {
        val controls = index?.getJSONObject("profiles")?.optJSONObject(profile)
            ?.getJSONObject("controls") ?: return@getOrPut emptyMap()
        controls.keys().asSequence().associateWith { id ->
            val entry = controls.getJSONObject(id)
            Surface(
                entry.getString("svg"),
                ControllerPlacement.Bounds(entry.getDouble("x"), entry.getDouble("y"),
                    entry.getDouble("width"), entry.getDouble("height")),
                entry.getDouble("rotation").toFloat(),
                entry.getInt("zIndex"),
            )
        }
    }

    fun picture(surface: Surface): Picture? = picture(surface.svg) {
        SVG.getFromAsset(assets, "controllers/${surface.svg}")
    }

    fun fallback(control: PadLayout.Control): Picture? {
        val shape = if (control.label() == "Joystick") "stick"
            else control.kind().name.lowercase()
        return fallback(shape, control.color())
    }

    fun fallback(shape: String, colorValue: Int): Picture? {
        val color = "%06x".format(colorValue and 0xffffff)
        return picture("fallback/$shape/$color") {
            val source = assets.open("controllers/fallback/$shape.svg").bufferedReader().use { it.readText() }
            SVG.getFromString(source.replace("#765432", "#$color"))
        }
    }

    private fun picture(key: String, load: () -> SVG): Picture? {
        if (pictures.containsKey(key)) return pictures[key]
        // AndroidSVG normalizes viewBox and clip paths into Android drawing commands.
        return runCatching {
            val svg = load()
            val box = svg.documentViewBox
            val scale = 256f / maxOf(box.width(), box.height())
            svg.setDocumentWidth("100%")
            svg.setDocumentHeight("100%")
            svg.renderToPicture(
                (box.width() * scale).toInt().coerceAtLeast(1),
                (box.height() * scale).toInt().coerceAtLeast(1),
            )
        }.onFailure { Log.w("InfiniPlay", "Could not render controller SVG $key", it) }
            .getOrNull().also { pictures[key] = it }
    }
}
