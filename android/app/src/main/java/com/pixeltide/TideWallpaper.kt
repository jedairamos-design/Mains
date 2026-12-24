package com.pixeltide

import android.annotation.TargetApi
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Color
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.service.wallpaper.WallpaperService
import android.view.Display
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.ViewConfiguration
import kotlin.math.hypot

class TideWallpaper : WallpaperService() {
    override fun onCreateEngine(): Engine = Tide()

    private inner class Tide : Engine(), SharedPreferences.OnSharedPreferenceChangeListener {
        private val context: Context = this@TideWallpaper
        private val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private lateinit var player: Player

        private val screen = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = player.screenOff()
        }

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            val preview = isPreview
            player = Player(context, { display?.rotation ?: Surface.ROTATION_0 }) { woke -> if (preview) null else Waiting.colour(woke) }
            player.look(Look.load(context))
            setTouchEventsEnabled(true)
            registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_OFF))
            Look.prefs(context).registerOnSharedPreferenceChangeListener(this)
        }

        override fun onDestroy() {
            unregisterReceiver(screen)
            Look.prefs(context).unregisterOnSharedPreferenceChangeListener(this)
            player.close()
            super.onDestroy()
        }

        override fun onSharedPreferenceChanged(p: SharedPreferences, key: String?) = player.look(Look.load(context))
        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = player.surface(holder.surface, width, height)
        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) = player.redraw()
        override fun onSurfaceDestroyed(holder: SurfaceHolder) = player.surfaceGone()
        override fun onVisibilityChanged(visible: Boolean) = player.visible(visible)

        private fun seen() = Waiting.markSeen(System.currentTimeMillis())

        /** A tap on an empty part of the home screen, from launchers that say so. */
        override fun onCommand(action: String?, x: Int, y: Int, z: Int, extras: Bundle?, wantsResult: Boolean): Bundle? {
            if (action == WallpaperManager.COMMAND_TAP) seen()
            return null
        }

        private var downX = 0f; private var downY = 0f
        override fun onTouchEvent(e: MotionEvent) {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.x; downY = e.y }
                MotionEvent.ACTION_UP -> if (hypot(e.x - downX, e.y - downY) < slop) player.ifWet(e.x, e.y) { seen() }
            }
        }

        @TargetApi(Build.VERSION_CODES.O_MR1)
        override fun onComputeColors() = WallpaperColors(Color.valueOf(Color.BLACK), Color.valueOf(Color.WHITE), null)
    }
}
