package com.pixeltide

import android.animation.ValueAnimator
import android.graphics.Color
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Moves the liquid and works out every visible dot. Knows nothing about OpenGL:
 * [dots] holds one RGBA value per dot, A being the size of its square in pixels.
 * Used from one thread at a time.
 */
class Scene {
    var width = 0; private set
    var height = 0; private set
    private var look = Look()

    lateinit var liquid: Liquid; private set
    var cell = 1; private set
    var cols = 0; private set
    var rows = 0; private set
    var dots = ByteArray(0); private set
    /** Blurred light around the surface, one byte per liquid cell. */
    var haze = ByteArray(0); private set
    private var lit = FloatArray(0)
    private var near = FloatArray(0); private var spare = FloatArray(0)

    val tint = floatArrayOf(255f, 255f, 255f)
    private var target = Color.WHITE
    var glow = 0f; private set
    private var waiting = false; private var since = 0f

    private var slowX = 0f; private var slowY = 1f; private var lastTurn = 0f
    private var clock = 0f; private var awake = 10f

    /* Drawing costs battery, so it slows down, then stops, as soon as nothing needs it. */
    private var quiet = 0f                       // seconds since the phone moved or anything changed
    private var lively = 0f                      // seconds of full speed still owed to a big movement
    private var feltX = 0f; private var feltY = 1f; private var restX = 0f; private var restY = 0f
    /** Battery saver is on: half the frames, no idle lapping, quicker to rest. */
    var frugal = false

    /** Nothing changes any more: the last picture can stay up, glow included, until [feel] or [alert] stirs it. */
    val resting: Boolean get() {
        val after = (if (frugal) 3f else REST_AFTER) + if (waiting) GLOW_SETTLES else 0f
        return quiet > after && (liquid.speed < 5f || quiet > after + 8)
    }
    /** Seconds until the next frame is worth drawing. */
    val interval get() = if (lively > 0f && !frugal) 1 / 60f else 1 / 30f

    fun stir() { quiet = 0f }

    private var rate = 120f; private var cost = 0f; private var sinceTuned = 0f

    val fade get() = smooth(0f, .5f, awake)

    fun resize(w: Int, h: Int) {
        if (w <= 0 || h <= 0 || (w == width && h == height)) return
        width = w; height = h; layout(); pour()
    }

    fun setLook(l: Look) {
        val old = look; look = l; stir()
        if (width == 0 || l == old) return
        if (l.dots != old.dots) layout()
        if (l.level != old.level) pour()
    }

    private fun layout() {
        cell = max(3, (min(width, height) / look.dots.toFloat()).roundToInt())
        cols = (width + cell - 1) / cell; rows = (height + cell - 1) / cell
        lit = FloatArray(cols * rows); dots = ByteArray(cols * rows * 4)
    }

    private fun pour() {
        val short = min(width, height)
        val w = (SHORT * width / short.toFloat()).roundToInt().coerceAtMost(LONGEST)
        val h = (SHORT * height / short.toFloat()).roundToInt().coerceAtMost(LONGEST)
        val effort = if (::liquid.isInitialized) liquid.effort else 24
        liquid = Liquid(w, h, look.level / 100f).also { it.effort = effort }
        near = FloatArray(w * h); spare = FloatArray(w * h); haze = ByteArray(w * h)
    }

    /** The screen just came on: fade in from black. */
    fun wake() { awake = 0f; waiting = false; glow = 0f; stir() }

    /** Colour of the app that is waiting, or null. */
    fun alert(colour: Int?) {
        if (colour == null) { if (waiting) stir(); waiting = false; return }
        if (colour != target) stir()
        target = colour
        if (waiting) return
        waiting = true; since = 0f; stir(); lively = 2f
        if (glow < .05f) { tint[0] = Color.red(colour).toFloat(); tint[1] = Color.green(colour).toFloat(); tint[2] = Color.blue(colour).toFloat() }
        val g = hypot(slowX, slowY)
        if (g > .2f && ValueAnimator.areAnimatorsEnabled()) liquid.swell(slowX / g, slowY / g)
    }

    /** Notices movement. Call every frame, also while resting. */
    fun feel(dt: Float, gx: Float, gy: Float, turn: Float) {
        quiet += dt; lively -= dt
        // Smoothed, so the tremor of a hand holding the phone still does not count.
        val ease = 1 - exp(-dt / .15f)
        feltX += (gx - feltX) * ease; feltY += (gy - feltY) * ease
        val jolt = abs(gx - feltX) + abs(gy - feltY)
        if (abs(feltX - restX) + abs(feltY - restY) > .06f || jolt > .15f || abs(turn) > .35f) { restX = feltX; restY = feltY; quiet = 0f }
        if (jolt > .1f || abs(turn) > .8f || (width > 0 && liquid.speed > 14f)) lively = .4f
    }

    /** True if there is liquid under this point of the screen. */
    fun wet(x: Float, y: Float): Boolean {
        if (cols == 0) return false
        val c = (x / cell).toInt().coerceIn(0, cols - 1); val r = (y / cell).toInt().coerceIn(0, rows - 1)
        return lit[r * cols + c] > .3f
    }

    /** gx, gy: gravity in g in screen axes, y down. turn: clockwise turn rate, rad/s. */
    fun advance(seconds: Float, gx: Float, gy: Float, turn: Float) {
        val dt = seconds.coerceIn(0f, .034f)
        if (dt == 0f || width == 0) return
        clock = (clock + dt) % LAP; awake += dt; since += dt; sinceTuned += dt
        val g = hypot(gx, gy)
        val still = !ValueAnimator.areAnimatorsEnabled()
        // The lapping dies away before the liquid rests, so it never stops in mid-wave.
        val lap = if (still || frugal) 0f else .012f * sin(clock * LAP_RATE) * min(1f, g) * (1 - smooth(REST_AFTER - 4, REST_AFTER - 1, quiet))
        val ease = 1 - exp(-dt / .22f)
        slowX += (gx - slowX) * ease; slowY += (gy - slowY) * ease
        // Quick changes in tilt, and shakes, hit harder; the extra fades so it still ends level.
        val ax = gx + gy * lap + KICK * (gx - slowX)
        val ay = gy - gx * lap + KICK * (gy - slowY)
        val steps = ceil(dt * (if (lively > 0f) rate else 90f) - .1f).toInt().coerceIn(1, 6)
        val spin = (turn - lastTurn).coerceIn(-9f, 9f) * 1.1f / steps
        lastTurn = turn
        val start = System.nanoTime()
        repeat(steps) { liquid.step(dt / steps, ax, ay, spin) }
        tune((System.nanoTime() - start) / 1e6f / (dt * 60))

        // A few slow breaths, then a steady glow, which costs nothing to keep up.
        val breath = .66f + if (still) .14f else .34f * cos((since - 1.6f) * 1.35f) * (1 - smooth(GLOW_SETTLES, GLOW_SETTLES + 4, since))
        val want = if (waiting) smooth(.25f, 1.6f, since) * breath else 0f
        glow += (want - glow) * (1 - exp(-dt * 5))
        val mix = 1 - exp(-dt * 4)
        tint[0] += (Color.red(target) - tint[0]) * mix
        tint[1] += (Color.green(target) - tint[1]) * mix
        tint[2] += (Color.blue(target) - tint[2]) * mix
        shade(dt)
    }

    /** Slower phones get fewer, cheaper steps. ms: cost for one 60th of a second. */
    private fun tune(ms: Float) {
        cost += (ms - cost) * .05f
        if (cost < 9f || sinceTuned < 1.5f) return
        sinceTuned = 0f
        if (rate > 90f) rate = 90f else if (liquid.effort > 12) liquid.effort -= 6
    }

    private fun shade(dt: Float) {
        val w = liquid.w; val h = liquid.h; val l = liquid
        for (j in 0 until h) for (i in 0 until w) near[j * w + i] = smooth(.3f, .72f, l.fill(i, j))
        repeat(2) { blur(1, w, w, h); blur(w, h, 1, w) }
        for (k in near.indices) haze[k] = (near[k] * (1 - .8f * smooth(.5f, 1f, near[k])) * 255).toInt().toByte()

        val follow = 1 - exp(-dt * 31f); val fade = fade
        val big = cell * .56f; val little = cell * .36f; val speck = max(1, (cell * .12f).roundToInt())
        val top = max(1f, max(tint[0], max(tint[1], tint[2])))
        val tr = tint[0] / top * 1.2f; val tg = tint[1] / top * 1.2f; val tb = tint[2] / top * 1.2f
        for (r in 0 until rows) {
            val y = ((r + .5f) / rows * h - .5f).coerceIn(0f, h - 1f); val j = min(y.toInt(), h - 2); val ty = y - j
            for (c in 0 until cols) {
                val x = ((c + .5f) / cols * w - .5f).coerceIn(0f, w - 1f); val i = min(x.toInt(), w - 2); val tx = x - i
                val wa = (1 - tx) * (1 - ty); val wb = tx * (1 - ty); val wc = tx * ty; val we = (1 - tx) * ty
                val full = l.fill(i, j) * wa + l.fill(i + 1, j) * wb + l.fill(i + 1, j + 1) * wc + l.fill(i, j + 1) * we
                val m = j * w + i
                val around = near[m] * wa + near[m + 1] * wb + near[m + w + 1] * wc + near[m + w] * we
                val t = r * cols + c
                // Well inside the liquid a thin spot is noise, not a hole.
                lit[t] += (max(smooth(.34f, .66f, full), smooth(.7f, .84f, around)) - lit[t]) * follow
                val on = lit[t]
                if (on < .12f) { // empty: every other dot shows as a faint speck
                    val b = if (r and 1 == 1 || c and 1 == 1) 0f else 26 * fade
                    put(t, b, b, b, speck); continue
                }
                // Skin: small white dots, like the clock's hours. Below it grey, then darker, so icons stay readable.
                val deep = smooth(.52f, .74f, around); val far = smooth(.7f, 1f, around)
                val fast = min(1f, l.speedAt(i, j) / 70)
                val b = (236 - 150 * deep - 38 * far * deep + 85 * fast * deep) * (.3f + .7f * on) * fade
                val g = (glow * 1.25f * (1 - .72f * far)).coerceIn(0f, 1f)
                put(t, b * (1 - g + g * tr), b * (1 - g + g * tg), b * (1 - g + g * tb),
                    max(1, ((little + (big - little) * deep) * (.5f + .5f * on)).roundToInt()))
            }
        }
    }

    private fun put(t: Int, r: Float, g: Float, b: Float, size: Int) {
        val k = t * 4
        dots[k] = r.toInt().coerceIn(0, 255).toByte(); dots[k + 1] = g.toInt().coerceIn(0, 255).toByte()
        dots[k + 2] = b.toInt().coerceIn(0, 255).toByte(); dots[k + 3] = min(255, size).toByte()
    }

    /** Ignores what lies beyond the screen, so the liquid does not look thin at its edges. */
    private fun blur(stride: Int, len: Int, lineStride: Int, lines: Int) {
        for (q in 0 until lines) for (i in 0 until len) {
            val from = max(0, i - 3); val to = min(len - 1, i + 3)
            var t = 0f
            for (z in from..to) t += near[q * lineStride + z * stride]
            spare[q * lineStride + i * stride] = t / (to - from + 1)
        }
        val swap = near; near = spare; spare = swap
    }

    private fun smooth(a: Float, b: Float, v: Float): Float { val t = ((v - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }

    companion object {
        private const val SHORT = 32
        private const val LONGEST = 90
        private const val KICK = 1.3f
        const val REST_AFTER = 6f
        private const val GLOW_SETTLES = 7f
        private const val LAP_RATE = 4.6f
        private const val LAP = (2 * Math.PI / LAP_RATE * 1000).toFloat()
    }
}
