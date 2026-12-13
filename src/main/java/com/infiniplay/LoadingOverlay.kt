package com.infiniplay

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/** A separate modal window covers even Folder's SurfaceView with setZOrderOnTop(true). */
internal class LoadingOverlay(private val activity: Activity) {
    private val dialog = Dialog(activity)
    private val card = LinearLayout(activity)
    private val title = TextView(activity)
    private val mediaTitle = TextView(activity)
    fun mediaName(name:String?) {
        val filename=name?.substringAfterLast('/')?.substringAfterLast('\\').orEmpty()
        val extension=filename.lastIndexOf('.')
        mediaTitle.text=if(extension>0)filename.substring(0,extension) else filename
        mediaTitle.visibility=if(filename.isBlank())View.GONE else View.VISIBLE
    }
    private val spinner = ProgressBar(activity)
    private val stepProgress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal)
    private val detail = TextView(activity)
    private var cancelAction:(()->Unit)?=null
    private val cancelButton=android.widget.Button(activity).apply {
        text="Cancel";visibility=View.GONE
        setOnClickListener {isEnabled=false;text="Canceling…";cancelAction?.invoke()}
    }
    fun cancellation(action:(()->Unit)?) {
        if(cancelAction!==action){cancelButton.isEnabled=true;cancelButton.text="Cancel"}
        cancelAction=action;cancelButton.visibility=if(action==null)View.GONE else View.VISIBLE
    }
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var pendingShow = false
    private var coverColor = Color.TRANSPARENT
    private val reveal = Runnable {
        pendingShow = false
        if (!activity.isFinishing && !activity.isDestroyed) {
            dialog.show()
            dialog.window?.apply {
                clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                setDimAmount(0f)
                setBackgroundDrawable(ColorDrawable(coverColor))
                decorView.setPadding(0, 0, 0, 0)
                setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            }
        }
    }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()

    init {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCancelable(false)
        dialog.setCanceledOnTouchOutside(false)
        val cover =
            FrameLayout(activity).apply {
                isClickable = true
                isFocusable = true
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            }
        card.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(28), dp(28), dp(24))
        }
        spinner.apply {
            isIndeterminate = true
            contentDescription = "Loading"
        }
        title.apply {
            textSize = 19f
            maxLines = 4
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            gravity = Gravity.CENTER
            maxWidth = dp(280)
            setPadding(0, dp(20), 0, 0)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        mediaTitle.apply {
            textSize=21f;setTypeface(typeface,android.graphics.Typeface.BOLD)
            maxLines=3;maxWidth=dp(280);gravity=Gravity.CENTER
            ellipsize=android.text.TextUtils.TruncateAt.MIDDLE
            setPadding(0,0,0,dp(16));visibility=View.GONE
        }
        card.addView(mediaTitle,LinearLayout.LayoutParams(-2,-2))
        card.addView(spinner, LinearLayout.LayoutParams(dp(64), dp(64)))
        card.addView(title, LinearLayout.LayoutParams(-2, -2))
        stepProgress.max = 1000
        stepProgress.visibility = View.GONE
        card.addView(stepProgress, LinearLayout.LayoutParams(dp(240), dp(8)).apply { topMargin=dp(16) })
        detail.gravity=Gravity.CENTER
        detail.setPadding(0,dp(8),0,0)
        card.addView(detail, LinearLayout.LayoutParams(-2,-2))
        if(org.infiniforge.bug.InfiniBug.enabled(activity))card.addView(
            org.infiniforge.bug.InfiniBug.button(activity).apply {
                setOnClickListener {PlayDiagnostics.share(activity,dialog.window ?: activity.window)}
            },LinearLayout.LayoutParams(-2,-2))
        card.addView(cancelButton,LinearLayout.LayoutParams(-2,-2))
        cover.addView(card, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        dialog.setContentView(cover)
    }

    fun show(label: String, completed: Long? = null, total: Long? = null) {
        if (activity.isFinishing || activity.isDestroyed) return
        val dark =
            when (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) {
                Configuration.UI_MODE_NIGHT_YES -> true
                Configuration.UI_MODE_NIGHT_NO -> false
                else -> Color.luminance(PlayUi.background) < .5f
            }
        title.text = label
        val measured = completed != null && total != null && total > 0
        stepProgress.visibility = if(measured) View.VISIBLE else View.GONE
        spinner.visibility = if(measured) View.GONE else View.VISIBLE
        if(measured) {
            val done = completed ?: 0L
            val expected = total ?: 1L
            stepProgress.progress=(done.toDouble()/expected*1000).toInt().coerceIn(0,1000)
            detail.text="${android.text.format.Formatter.formatShortFileSize(activity,done)} / ${android.text.format.Formatter.formatShortFileSize(activity,expected)} (${stepProgress.progress/10}%)"
        }
        detail.visibility=if(measured) View.VISIBLE else View.GONE
        detail.setTextColor(if(dark) Color.WHITE else 0xff18242c.toInt())
        stepProgress.progressTintList=ColorStateList.valueOf(PlayUi.accent)
        title.setTextColor(if (dark) Color.WHITE else 0xff18242c.toInt())
        mediaTitle.setTextColor(if (dark) Color.WHITE else 0xff18242c.toInt())
        spinner.indeterminateTintList =
            ColorStateList.valueOf(if (dark) PlayUi.accent else 0xff087d70.toInt())
        card.background =
            GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(if (dark) 0xff24313c.toInt() else 0xfff6f8fa.toInt())
            }
        coverColor=if(dark) 0x80000000.toInt() else 0x80ffffff.toInt()
        if (!dialog.isShowing && !pendingShow) {
            pendingShow=true
            // Keep fast transitions from flashing modal windows. Repeated step updates
            // keep the original deadline and the latest progress text.
            handler.postDelayed(reveal,250L)
        }
    }

    fun hide() {
        handler.removeCallbacks(reveal)
        pendingShow=false
        if (dialog.isShowing) dialog.dismiss()
    }
}
