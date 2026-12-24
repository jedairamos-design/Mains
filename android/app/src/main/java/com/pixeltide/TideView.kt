package com.pixeltide

import android.content.Context
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View

/** The live wallpaper inside the settings screen. Drag it to place the liquid. */
class TideView(context: Context) : View(context) {
    private val scene = Scene().apply { place = Place.load(context) }
    private val tilt = Tilt(context) { display?.rotation ?: 0 }
    private var last = 0L
    private var demo = 0f; private var demoColour = 0
    var dragging: (Boolean) -> Unit = {}

    var place: Place
        get() = scene.place
        set(p) {
            // Keep the whole liquid on the screen.
            val size = p.size.coerceIn(Place.SMALLEST, Place.LARGEST)
            val halfX = size / 2
            val halfY = if (height > 0) size * width / height * Liquid.H / Liquid.W / 2 else .2f
            scene.place = Place(p.x.coerceIn(halfX, 1 - halfX), p.y.coerceIn(halfY, 1 - halfY), size)
        }

    fun test(colour: Int) { scene.wake(); demo = 8f; demoColour = colour }

    fun start() { tilt.start(); last = 0L; invalidate() }
    fun stop() = tilt.stop()

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) = scene.resize(w, h)

    override fun onDraw(canvas: Canvas) {
        val now = System.nanoTime()
        val gone = if (last == 0L) 0f else (now - last) / 1e9f
        last = now
        demo -= gone
        scene.alert(if (demo > 0) demoColour else null)
        scene.advance(gone, tilt.gx, tilt.gy, tilt.turn)
        scene.draw(canvas)
        postInvalidateOnAnimation()
    }

    private var x0 = 0f; private var y0 = 0f; private var from = Place(); private var held = false
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!scene.bounds().contains(e.x, e.y)) return false
                x0 = e.x; y0 = e.y; from = place; held = true; dragging(true)
            }
            MotionEvent.ACTION_MOVE -> place = from.copy(x = from.x + (e.x - x0) / width, y = from.y + (e.y - y0) / height)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (held) { held = false; place.save(context); dragging(false) }
        }
        return true
    }
}
