package com.pixeltide

import android.app.Activity
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

/** The liquid full screen, exactly where it will sit, with the few controls above it. */
class SettingsActivity : Activity() {
    private lateinit var tide: TideView
    private lateinit var allow: Button
    private var shown = 0

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        // Draw behind the system bars, so positions match the wallpaper.
        if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        else @Suppress("DEPRECATION") window.decorView.run {
            systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        tide = TideView(this)
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panel.addView(text(R.string.hint))
        panel.addView(button(R.string.set, true) { choose() })
        allow = button(R.string.allow, false) { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        panel.addView(allow)
        val size = SeekBar(this).apply {
            max = 100; contentDescription = getString(R.string.size); minimumHeight = dp(48)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, byPerson: Boolean) {
                    if (byPerson) tide.place = tide.place.copy(size = Place.SMALLEST + value / 100f * (Place.LARGEST - Place.SMALLEST))
                }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = tide.place.save(this@SettingsActivity)
            })
        }
        fun showSize() { size.progress = ((tide.place.size - Place.SMALLEST) / (Place.LARGEST - Place.SMALLEST) * 100).toInt() }
        showSize()
        panel.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(text(R.string.size)); addView(size, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        })
        panel.addView(LinearLayout(this).apply {
            val half = { LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f) }
            addView(button(R.string.test, false) { tide.test(SAMPLES[shown++ % SAMPLES.size]) }, half())
            addView(button(R.string.reset, false) { tide.place = Place(); tide.place.save(this@SettingsActivity); showSize() },
                half().apply { marginStart = dp(8) })
        })

        val root = FrameLayout(this)
        root.addView(tide, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))
        root.setOnApplyWindowInsetsListener { _, insets ->
            @Suppress("DEPRECATION") panel.setPadding(dp(20), insets.systemWindowInsetTop + dp(12), dp(20), 0)
            insets
        }
        // Out of the way while placing the liquid.
        tide.dragging = { panel.animate().alpha(if (it) .15f else 1f).setDuration(150).start() }
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        tide.start()
        val on = Settings.Secure.getString(contentResolver, "enabled_notification_listeners").orEmpty().split(':')
            .any { ComponentName.unflattenFromString(it)?.packageName == packageName }
        allow.setText(if (on) R.string.allowed else R.string.allow)
    }

    override fun onPause() { tide.stop(); super.onPause() }

    private fun choose() {
        val direct = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(this, TideWallpaper::class.java))
        for (intent in listOf(direct, Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)))
            try { startActivity(intent); return } catch (_: ActivityNotFoundException) {} catch (_: SecurityException) {}
        Toast.makeText(this, R.string.no_picker, Toast.LENGTH_LONG).show()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun text(id: Int) = TextView(this).apply {
        setText(id); textSize = 16f; setTextColor(0xFFBDBDBD.toInt()); setPadding(0, dp(8), dp(12), dp(8))
    }

    private fun button(id: Int, strong: Boolean, act: () -> Unit) = Button(this).apply {
        setText(id); isAllCaps = false; textSize = 16f; typeface = Typeface.DEFAULT_BOLD; stateListAnimator = null
        setTextColor(if (strong) Color.BLACK else Color.WHITE)
        background = GradientDrawable().apply {
            cornerRadius = dp(4).toFloat()
            if (strong) setColor(Color.WHITE) else { setColor(Color.BLACK); setStroke(dp(1), 0xFF5A5A5A.toInt()) }
        }
        minHeight = dp(48)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) }
        setOnClickListener { act() }
    }

    private companion object {
        val SAMPLES = intArrayOf(0xFF25D366.toInt(), 0xFFEA4335.toInt(), 0xFFE1306C.toInt(), 0xFF26A5E4.toInt())
    }
}
