package com.pixeltide

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import android.view.Choreographer
import android.view.Surface
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Runs the liquid on a surface, on a thread of its own, so the launcher never waits for it.
 * alert: the waiting app's colour, given when the screen last woke. Called on that thread.
 */
class Player(context: Context, rotation: () -> Int, private val alert: (woke: Long) -> Int?) : Choreographer.FrameCallback {
    private val thread = HandlerThread("tide", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)
    private val tilt = Tilt(context, handler, rotation)
    private val scene = Scene()
    private val screen by lazy(LazyThreadSafetyMode.NONE) { Screen() }
    private var visible = false; private var ready = false; private var running = false
    private var last = 0L
    private var slept = true
    private var woke = 0L

    fun look(look: Look) { handler.post { scene.setLook(look) } }

    fun surface(surface: Surface, width: Int, height: Int) = safely {
        screen.attach(surface); scene.resize(width, height); ready = true; update()
    }

    /** Returns once nothing touches the surface any more. */
    fun surfaceGone() = wait { ready = false; update(); screen.detach() }

    fun visible(on: Boolean) = safely { visible = on; update() }

    /** Next time it shows counts as waking up. */
    fun screenOff() { handler.post { slept = true } }

    fun wakeNow() { handler.post { woke = System.currentTimeMillis(); scene.wake() } }

    /** Draws once before returning, so there is no empty frame. */
    fun redraw() = wait { if (ready) screen.draw(scene) }

    /** Calls back, on the player's thread, if there is liquid at this point. */
    fun ifWet(x: Float, y: Float, then: () -> Unit) { handler.post { if (scene.wet(x, y)) then() } }

    fun close() { wait { visible = false; ready = false; update(); screen.close() }; thread.quitSafely() }

    private fun update() {
        val run = visible && ready
        if (run == running) return
        running = run
        if (run) {
            last = 0L
            if (slept) { slept = false; woke = System.currentTimeMillis(); scene.wake() }
            tilt.start(); Choreographer.getInstance().postFrameCallback(this)
        } else { tilt.stop(); Choreographer.getInstance().removeFrameCallback(this) }
    }

    override fun doFrame(now: Long) {
        if (!running) return
        Choreographer.getInstance().postFrameCallback(this)
        if (last == 0L) { last = now; return }
        // About 60 frames a second, or 30 when it is only lapping, to spare the battery.
        val gone = (now - last) / 1e9f
        if (gone < if (scene.calm) .030f else .0145f) return
        last = now
        scene.alert(alert(woke)); scene.feel(gone, tilt.gx, tilt.gy, tilt.turn)
        if (scene.resting) return
        scene.advance(gone, tilt.gx, tilt.gy, tilt.turn)
        screen.draw(scene)
    }

    private fun safely(work: () -> Unit) { handler.post { guard(work) } }

    private fun wait(work: () -> Unit) {
        val done = CountDownLatch(1)
        if (handler.post { try { guard(work) } finally { done.countDown() } }) done.await(2, TimeUnit.SECONDS)
    }

    /** A graphics driver that refuses should leave a black wallpaper, not a crashing one. */
    private fun guard(work: () -> Unit) = try { work() } catch (e: IllegalStateException) { Log.e("PixelTide", "Cannot draw", e); Unit } catch (e: IllegalArgumentException) { Log.e("PixelTide", "Cannot draw", e); Unit }
}
