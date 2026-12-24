package com.pixeltide

import android.app.WallpaperColors
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.os.Build
import android.service.wallpaper.WallpaperService
import android.view.Choreographer
import android.view.Display
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.ViewConfiguration
import kotlin.math.hypot

class TideWallpaper : WallpaperService() {
    override fun onCreateEngine(): Engine = Tide()

    private inner class Tide : Engine(), Choreographer.FrameCallback, SharedPreferences.OnSharedPreferenceChangeListener {
        private val context: Context = this@TideWallpaper
        private val scene = Scene().apply { place = Place.load(context) }
        private val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        private val tilt = Tilt(context) { display?.rotation ?: Surface.ROTATION_0 }
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var running = false; private var ready = false
        private var last = 0L
        private var slept = true
        private var woke = 0L

        private val screen = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { slept = true }
        }

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            setTouchEventsEnabled(true)
            registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_OFF))
            Place.prefs(context).registerOnSharedPreferenceChangeListener(this)
        }

        override fun onDestroy() {
            pause()
            unregisterReceiver(screen)
            Place.prefs(context).unregisterOnSharedPreferenceChangeListener(this)
            super.onDestroy()
        }

        override fun onSharedPreferenceChanged(p: SharedPreferences, key: String?) { scene.place = Place.load(context) }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            scene.resize(width, height); ready = true
            if (isVisible) resume()
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) = paint()
        override fun onSurfaceDestroyed(holder: SurfaceHolder) { ready = false; pause() }
        override fun onVisibilityChanged(visible: Boolean) { if (visible) resume() else pause() }

        private fun resume() {
            if (running || !ready) return
            running = true; last = 0L
            if (slept) { slept = false; woke = System.currentTimeMillis(); scene.wake() }
            tilt.start()
            Choreographer.getInstance().postFrameCallback(this)
        }

        private fun pause() {
            if (!running) return
            running = false
            tilt.stop(); Choreographer.getInstance().removeFrameCallback(this)
        }

        override fun doFrame(now: Long) {
            if (!running) return
            Choreographer.getInstance().postFrameCallback(this)
            if (last == 0L) { last = now; return }
            // About 60 frames a second, or 30 when it is only lapping, to spare the battery.
            val gone = (now - last) / 1e9f
            if (gone < if (scene.calm) .030f else .0145f) return
            last = now
            scene.alert(if (isPreview) null else Waiting.colour(woke))
            scene.advance(gone, tilt.gx, tilt.gy, tilt.turn)
            paint()
        }

        private fun paint() {
            if (!ready) return
            val canvas = try { surfaceHolder.lockHardwareCanvas() } catch (_: IllegalStateException) { null } ?: return
            try { scene.draw(canvas) } finally { surfaceHolder.unlockCanvasAndPost(canvas) }
        }

        private var downX = 0f; private var downY = 0f
        override fun onTouchEvent(e: MotionEvent) {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y }
                MotionEvent.ACTION_UP ->
                    if (hypot(e.x - downX, e.y - downY) < slop && scene.bounds().contains(e.x, e.y)) Waiting.markSeen(System.currentTimeMillis())
            }
        }

        @android.annotation.TargetApi(Build.VERSION_CODES.O_MR1)
        override fun onComputeColors() = WallpaperColors(Color.valueOf(Color.BLACK), Color.valueOf(Color.WHITE), null)
    }
}
