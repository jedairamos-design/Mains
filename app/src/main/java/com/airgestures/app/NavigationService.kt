package com.airgestures.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Presses Home, Back and Recents and taps and swipes the screen, which only an accessibility service may do.
 * It is set up to receive no events and cannot read what is on screen.
 */
class NavigationService : AccessibilityService() {

    override fun onServiceConnected() { current.value = this }

    override fun onUnbind(intent: Intent?): Boolean {
        current.value = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        current.value = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    /** Swipes a finger across the middle of the screen. Positions are shares of its width and height. */
    fun swipe(fromX: Float, fromY: Float, toX: Float, toY: Float): Boolean {
        val screen = resources.displayMetrics
        val path = Path().apply {
            moveTo(fromX * screen.widthPixels, fromY * screen.heightPixels)
            lineTo(toX * screen.widthPixels, toY * screen.heightPixels)
        }
        return touch(path, SWIPE_MS)
    }

    /** Taps the screen at a place given in pixels. */
    fun tap(x: Float, y: Float): Boolean = touch(Path().apply { moveTo(x, y) }, TAP_MS)

    private fun touch(path: Path, millis: Long): Boolean {
        val stroke = GestureDescription.StrokeDescription(path, 0, millis)
        return dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
    }

    companion object {
        private const val SWIPE_MS = 150L
        private const val TAP_MS = 60L
        private val current = MutableStateFlow<NavigationService?>(null)

        /** The running service, or null while the user has it turned off. */
        val instance: StateFlow<NavigationService?> = current.asStateFlow()
    }
}
