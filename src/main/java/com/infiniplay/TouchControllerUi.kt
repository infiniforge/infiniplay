package com.infiniplay

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import com.infiniplay.core.TouchController

internal class TouchModeToggle(
    context: Context,
    private val select: (TouchController.Mode) -> Unit,
) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val normal = tab("Normal", TouchController.Mode.NORMAL)
    private val fluid = tab("Fluid", TouchController.Mode.FLUID)

    init {
        orientation = HORIZONTAL
        setPadding(dp(2), dp(2), dp(2), dp(2))
        background = shape(0xcc111922.toInt())
        addView(normal, LayoutParams(dp(64), dp(44)))
        addView(fluid, LayoutParams(dp(64), dp(44)))
    }

    fun showMode(mode: TouchController.Mode) {
        if (normal.isSelected == (mode == TouchController.Mode.NORMAL) &&
            fluid.isSelected == (mode == TouchController.Mode.FLUID)) return
        normal.isSelected = mode == TouchController.Mode.NORMAL
        fluid.isSelected = mode == TouchController.Mode.FLUID
        for (tab in listOf(normal, fluid)) {
            tab.background = shape(if (tab.isSelected) 0xe63a6469.toInt() else Color.TRANSPARENT)
            tab.setTextColor(if (tab.isSelected) Color.WHITE else 0xffb7cbd0.toInt())
        }
    }

    private fun tab(label: String, mode: TouchController.Mode) =
        TextView(context).apply {
            text = label
            contentDescription = if (mode == TouchController.Mode.FLUID) "Fluid Controls" else "Normal Controls"
            textSize = 12f
            gravity = Gravity.CENTER
            isFocusable = true
            setOnClickListener {
                showMode(mode)
                select(mode)
            }
        }

    private fun shape(color: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(12).toFloat()
    }

    private fun dp(value: Int) = (value * density + .5f).toInt()
}

internal fun touchControllerDialog(
    activity: Activity,
    settings: TouchController.Settings,
    save: (TouchController.Settings) -> Unit,
    dismiss: () -> Unit,
) {
    val density = activity.resources.displayMetrics.density
    val padding = (20 * density).toInt()
    val box = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(padding, padding / 2, padding, 0)
    }
    var mode = settings.mode()
    box.addView(TouchModeToggle(activity) { mode = it }.apply { showMode(mode) },
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
    val simulation = Switch(activity).apply {
        text = "Analog Simulation"
        isChecked = settings.analogSimulation()
        minHeight = (48 * density).toInt()
    }
    box.addView(simulation)
    fun slider(label: String, current: Int, minimum: Int, maximum: Int): SeekBar {
        val title = TextView(activity).apply { text = "$label · $current%" }
        val bar = SeekBar(activity).apply {
            contentDescription = label
            max = maximum - minimum
            progress = current - minimum
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(view: SeekBar?, value: Int, fromUser: Boolean) {
                    val percent = value + minimum
                    title.text = "$label · $percent%"
                }

                override fun onStartTrackingTouch(view: SeekBar?) = Unit
                override fun onStopTrackingTouch(view: SeekBar?) = Unit
            })
        }
        box.addView(title)
        box.addView(bar)
        return bar
    }
    val deadZone = slider("Analog stick dead zone", settings.deadZone(), 0, 45)
    val sensitivity = slider("Sensitivity", settings.sensitivity(), 50, 400)
    box.addView(TextView(activity).apply { text = "Response curve" })
    val curve = Spinner(activity).apply {
        contentDescription = "Response curve"
        adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item,
            listOf("Linear", "Soft", "Quick"))
        setSelection(settings.curve().ordinal)
    }
    box.addView(curve)
    AlertDialog.Builder(activity)
        .setTitle("Touch controls")
        .setView(box)
        .setPositiveButton("Save") { _, _ ->
            save(TouchController.Settings(
                mode, simulation.isChecked, deadZone.progress, sensitivity.progress + 50,
                TouchController.Curve.values()[curve.selectedItemPosition],
            ))
        }
        .setNegativeButton("Cancel", null)
        .setOnDismissListener { dismiss() }
        .show()
}
