package com.airgestures.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Build
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout

/**
 * The circle that follows the finger, drawn over everything. Touches go straight through it.
 * Only an accessibility service can both show this and tap. Main thread only.
 */
class PointerOverlay {
    private var owner: NavigationService? = null
    private var root: FrameLayout? = null
    private var circle: Circle? = null

    /** Moves the circle, or takes it away if [state] is null. */
    fun show(state: Pointer.State?) {
        val service = NavigationService.instance.value
        // Android takes the window down with the service that showed it.
        if (service != owner) remove()
        if (state == null || service == null) return hide()
        val root = root ?: add(service)
        val circle = circle ?: return
        val x = state.x * root.width - circle.width / 2f
        val y = state.y * root.height - circle.height / 2f
        circle.holding = state.holding
        if (root.visibility == View.VISIBLE && root.width > 0) {
            // Frames arrive slower than the screen refreshes, so glide from one to the next.
            circle.animate().translationX(x).translationY(y).setDuration(GLIDE_MS).setInterpolator(LinearInterpolator())
        } else {
            circle.translationX = x
            circle.translationY = y
            root.visibility = View.VISIBLE
        }
    }

    /** Taps the screen under the pointer. Returns false if that is not possible right now. */
    fun tap(x: Float, y: Float): Boolean {
        val root = root ?: return false
        val corner = IntArray(2).also(root::getLocationOnScreen)
        circle?.flash()
        return owner?.tap(corner[0] + x * root.width, corner[1] + y * root.height) ?: false
    }

    fun hide() {
        root?.visibility = View.GONE
    }

    fun remove() {
        root?.let {
            try {
                windows(it.context).removeView(it)
            } catch (_: IllegalArgumentException) {
                // Already taken down, because accessibility was turned off meanwhile.
            }
        }
        root = null
        circle = null
        owner = null
    }

    private fun add(service: NavigationService): FrameLayout {
        val circle = Circle(service)
        val root = FrameLayout(service).apply {
            visibility = View.INVISIBLE
            addView(circle, circle.size, circle.size)
        }
        val layout = LayoutParams(
            LayoutParams.MATCH_PARENT,
            LayoutParams.MATCH_PARENT,
            LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCHABLE or
                LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        // Reach the whole screen, including beside the camera cutout and under the system bars.
        if (Build.VERSION.SDK_INT >= 30) {
            layout.layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            layout.fitInsetsTypes = 0
        } else {
            layout.layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        windows(service).addView(root, layout)
        this.root = root
        this.circle = circle
        owner = service
        return root
    }

    private fun windows(context: Context) = context.getSystemService(WindowManager::class.java)

    private class Circle(context: Context) : View(context) {
        private val dp = resources.displayMetrics.density
        val size = (64 * dp).toInt()

        /** How much of the ring is filled while holding still. */
        var holding = 0f
            set(value) {
                if (field != value) invalidate()
                field = value
            }

        private val ink = Color.rgb(0x12, 0x16, 0x1C)
        private val signal = Color.rgb(0xFF, 0xC7, 0x2E)
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = signal }

        override fun onDraw(canvas: Canvas) {
            val middle = width / 2f
            val radius = 20 * dp
            // A dark edge under the yellow keeps it visible on light and dark screens alike.
            ring.color = ink
            ring.strokeWidth = 7 * dp
            canvas.drawCircle(middle, middle, radius, ring)
            ring.color = signal
            ring.strokeWidth = 4 * dp
            canvas.drawCircle(middle, middle, radius, ring)
            fill.color = ink
            canvas.drawCircle(middle, middle, 4.5f * dp, fill)
            fill.color = signal
            canvas.drawCircle(middle, middle, 3 * dp, fill)
            if (holding > 0) {
                fill.alpha = 150
                val wedge = radius - 2 * dp
                canvas.drawArc(middle - wedge, middle - wedge, middle + wedge, middle + wedge, -90f, 360 * holding, true, fill)
                fill.alpha = 255
            }
        }

        /** Squeezes for a moment, so a tap can be seen as well as felt. */
        fun flash() {
            scaleX = 0.6f
            scaleY = 0.6f
            animate().scaleX(1f).scaleY(1f).setDuration(200)
        }
    }

    private companion object {
        const val GLIDE_MS = 45L
    }
}
