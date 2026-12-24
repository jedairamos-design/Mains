package com.airgestures.app

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView

/** A small label over whatever app is open, so you know the phone has noticed your hand. Main thread only. */
class StatusPill(private val context: Context) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var view: TextView? = null

    fun show(text: String, forMillis: Long) {
        // The app's own screen already shows the state.
        if (MainActivity.visible || !Settings.canDrawOverlays(context)) return
        val label = view ?: create().also {
            windows.addView(it, layout())
            view = it
        }
        label.text = text
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed(::hide, forMillis)
    }

    fun hide() {
        handler.removeCallbacksAndMessages(null)
        view?.let(windows::removeView)
        view = null
    }

    private fun create() = TextView(context).apply {
        setTextColor(Color.rgb(0x12, 0x16, 0x1C))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setPadding(dp(20), dp(10), dp(20), dp(10))
        background = GradientDrawable().apply {
            setColor(Color.rgb(0xFF, 0xC7, 0x2E))
            cornerRadius = dp(24).toFloat()
        }
    }

    private fun layout() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        y = dp(24)
        // Touches pass through; Android requires some transparency for that.
        alpha = 0.8f
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()
}
