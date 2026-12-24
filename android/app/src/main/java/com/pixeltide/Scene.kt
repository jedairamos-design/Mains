package com.pixeltide

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Everything on the wallpaper: moves the liquid and draws it. Main thread only. */
class Scene {
    val liquid = Liquid()
    var place = Place()
    private var width = 0; private var height = 0

    private val lit = FloatArray(Liquid.W * Liquid.H)
    private var slowX = 0f; private var slowY = 1f; private var lastTurn = 0f
    private var clock = 0f
    private var awake = 10f
    private var waiting = false; private var since = 0f; private var glow = 0f
    private val tint = floatArrayOf(255f, 255f, 255f)
    private var target = Color.WHITE

    /** Nothing much is moving, so frames can come less often. */
    val calm get() = liquid.speed < 3f && awake > 2f && !waiting && glow < .01f

    fun resize(w: Int, h: Int) { width = w; height = h }

    /** The screen just came on: fade in from black. */
    fun wake() { awake = 0f; waiting = false; glow = 0f }

    /** Colour of the app that is waiting, or null. */
    fun alert(colour: Int?) {
        if (colour == null) { waiting = false; return }
        target = colour
        if (!waiting) {
            waiting = true; since = 0f
            if (glow < .05f) { tint[0] = Color.red(colour).toFloat(); tint[1] = Color.green(colour).toFloat(); tint[2] = Color.blue(colour).toFloat() }
            val g = hypot(slowX, slowY)
            if (g > .2f && ValueAnimator.areAnimatorsEnabled()) liquid.swell(slowX / g, slowY / g)
        }
    }

    fun bounds(): RectF {
        val p = pitch(); val cx = place.x * width; val cy = place.y * height
        return RectF(cx - Liquid.W * p / 2, cy - Liquid.H * p / 2, cx + Liquid.W * p / 2, cy + Liquid.H * p / 2)
    }

    private fun pitch() = min(width, height) * place.size / Liquid.W

    /** gx, gy: gravity in g in screen axes, y down. turn: clockwise turn rate, rad/s. */
    fun advance(seconds: Float, gx: Float, gy: Float, turn: Float) {
        val dt = seconds.coerceIn(0f, .034f)
        if (dt == 0f) return
        clock = (clock + dt) % LAP; awake += dt; since += dt
        val g = hypot(gx, gy)
        val still = !ValueAnimator.areAnimatorsEnabled()
        val lap = if (still) 0f else .01f * sin(clock * LAP_RATE) * min(1f, g)
        val ease = 1 - exp(-dt / .22f)
        slowX += (gx - slowX) * ease; slowY += (gy - slowY) * ease
        // Quick changes in tilt, and shakes, hit harder; the extra fades so it still ends level.
        val ax = gx + gy * lap + KICK * (gx - slowX)
        val ay = gy - gx * lap + KICK * (gy - slowY)
        val steps = ceil(dt * 180f - .01f).toInt().coerceIn(1, 6)
        val spin = (turn - lastTurn).coerceIn(-9f, 9f) * 1.4f / steps
        lastTurn = turn
        repeat(steps) { liquid.step(dt / steps, ax, ay, spin) }

        val follow = 1 - exp(-dt * 31f)
        for (i in 0 until Liquid.W) for (j in 0 until Liquid.H) {
            val k = i * Liquid.H + j
            lit[k] += (smooth(.3f, .72f, liquid.fill(i, j)) - lit[k]) * follow
        }
        val breath = if (still) .8f else .66f + .34f * cos((since - 1.6f) * 1.35f)
        val want = if (waiting) smooth(.25f, 1.6f, since) * breath else 0f
        glow += (want - glow) * (1 - exp(-dt * 5))
        val mix = 1 - exp(-dt * 4)
        tint[0] += (Color.red(target) - tint[0]) * mix
        tint[1] += (Color.green(target) - tint[1]) * mix
        tint[2] += (Color.blue(target) - tint[2]) * mix
    }

    private val dot = Paint()
    private val points = Paint().apply { strokeCap = Paint.Cap.SQUARE; style = Paint.Style.STROKE }
    private val soft = Paint(Paint.FILTER_BITMAP_FLAG)
    private var spots = FloatArray(2 * max(Liquid.W * Liquid.H, 512))

    fun draw(canvas: Canvas) {
        canvas.drawColor(Color.BLACK)
        if (width == 0) return
        val fade = smooth(0f, .5f, awake)
        backdrop(canvas, fade)
        if (glow > .004f) halo(canvas, glow * .27f * fade)
        val p = pitch(); val b = bounds(); val unit = p / 22.7f
        val x0 = b.left + p / 2; val y0 = b.top + p / 2
        var empty = 0
        for (i in 0 until Liquid.W) for (j in 0 until Liquid.H) {
            val l = lit[i * Liquid.H + j]
            val x = x0 + i * p; val y = y0 + j * p
            if (l < .12f) { spots[empty++] = x; spots[empty++] = y; continue }
            var near = 0f
            for (a in i - 2..i + 2) for (c in j - 2..j + 2)
                near += if (a < 0 || c < 0 || a >= Liquid.W || c >= Liquid.H) 1f else lit[a * Liquid.H + c]
            val deep = smooth(.6f, 1f, near / 25)
            val fast = min(1f, liquid.speedAt(i, j) / 55)
            // Surface looks like the clock's hour dots (small, white), body like its minute dots.
            val size = max(1, ((8 + 4.5f * deep) * (.45f + .55f * l) * unit).roundToInt())
            dot.color = hue((236 - (158 - 25 * glow) * deep + 90 * fast * deep) * (.3f + .7f * l) * fade, glow * (.45f + .55f * deep))
            val left = (x - size / 2f).roundToInt().toFloat(); val top = (y - size / 2f).roundToInt().toFloat()
            canvas.drawRect(left, top, left + size, top + size, dot)
        }
        points.strokeWidth = max(1f, 2 * unit); points.color = grey(38 * fade)
        canvas.drawPoints(spots, 0, empty, points)
    }

    /** The faint dot grid that fades in toward the bottom of the screen. */
    private fun backdrop(canvas: Canvas, fade: Float) {
        val unit = width / 909f; val gap = 33.7f * unit; val top = height * .744f
        points.strokeWidth = max(1f, 2 * unit)
        var y = top
        while (y < height) {
            var n = 0; var x = gap / 2
            while (x < width && n + 1 < spots.size) { spots[n++] = x; spots[n++] = y; x += gap }
            points.color = grey((14 + 22 * (y - top) / (height - top)) * fade)
            canvas.drawPoints(spots, 0, n, points)
            y += gap
        }
    }

    /* The glow: a tiny blurred copy of the liquid, enlarged. */
    private val hw = Liquid.W + 2 * M; private val hh = Liquid.H + 2 * M
    private val haze = Bitmap.createBitmap(hw, hh, Bitmap.Config.ARGB_8888)
    private var ha = FloatArray(hw * hh); private var hb = FloatArray(hw * hh)
    private val pixels = IntArray(hw * hh)

    private fun halo(canvas: Canvas, strength: Float) {
        ha.fill(0f)
        for (i in 0 until Liquid.W) for (j in 0 until Liquid.H) ha[(j + M) * hw + i + M] = lit[i * Liquid.H + j]
        repeat(3) { blur(1, hw, hw, hh); blur(hw, hh, 1, hw) }
        val rgb = Color.rgb(tint[0].toInt(), tint[1].toInt(), tint[2].toInt()) and 0xFFFFFF
        for (q in pixels.indices) pixels[q] = ((ha[q] * 255 * strength).toInt().coerceIn(0, 255) shl 24) or rgb
        haze.setPixels(pixels, 0, hw, 0, 0, hw, hh)
        val b = bounds(); val pad = M * pitch()
        b.inset(-pad, -pad)
        canvas.drawBitmap(haze, null, b, soft)
    }

    private fun blur(stride: Int, len: Int, lineStride: Int, lines: Int) {
        for (q in 0 until lines) for (i in 0 until len) {
            var t = 0f
            for (z in max(0, i - 2)..min(len - 1, i + 2)) t += ha[q * lineStride + z * stride]
            hb[q * lineStride + i * stride] = t / 5
        }
        val swap = ha; ha = hb; hb = swap
    }

    /** Same brightness, pulled toward the app's colour. */
    private fun hue(bright: Float, amount: Float): Int {
        val m = min(1f, amount * 1.3f); val top = max(1f, max(tint[0], max(tint[1], tint[2])))
        fun c(t: Float) = (bright * (1 - m + m * t / top * 1.15f)).toInt().coerceIn(0, 255)
        return Color.rgb(c(tint[0]), c(tint[1]), c(tint[2]))
    }

    private fun grey(b: Float): Int { val c = b.toInt().coerceIn(0, 255); return Color.rgb(c, c, c) }

    private fun smooth(a: Float, b: Float, v: Float): Float { val t = ((v - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    private companion object {
        const val M = 9
        const val KICK = 1.3f
        const val LAP_RATE = 4.6f
        const val LAP = (2 * Math.PI / LAP_RATE * 1000).toFloat()
    }
}
