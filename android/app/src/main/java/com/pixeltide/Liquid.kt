package com.pixeltide

import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * FLIP liquid on the same dot grid it is drawn on. Units: 1 = one dot, y points down.
 * Pure Kotlin, so it runs in plain JVM tests. A port of prototype/index.html.
 */
class Liquid {
    private var u = FloatArray(N); private var v = FloatArray(N)
    private val pu = FloatArray(N); private val pv = FloatArray(N)
    private val du = FloatArray(N); private val dv = FloatArray(N)
    private val s = FloatArray(N) { k ->
        val i = k / NY; val j = k % NY
        if (i in 1..W && j in 1..H) 1f else 0f
    }
    private val rho = FloatArray(N)
    private val type = IntArray(N)
    private val head = IntArray(N)
    private var rest = 0f

    val count: Int
    val px: FloatArray; val py: FloatArray
    private val vx: FloatArray; private val vy: FloatArray
    private val next: IntArray

    /** Mean particle speed, in dots per second. */
    var speed = 0f; private set

    init {
        val xs = ArrayList<Float>(); val ys = ArrayList<Float>()
        var y = NY - 1 - R; var row = 0
        while (y > NY - 1 - H * FILL) {
            var x = 1 + R + (row % 2) * R
            while (x < NX - 1 - R) { xs.add(x); ys.add(y); x += 2 * R }
            y -= sqrt(3f) * R; row++
        }
        count = xs.size
        px = xs.toFloatArray(); py = ys.toFloatArray()
        vx = FloatArray(count); vy = FloatArray(count); next = IntArray(count)
    }

    /** How full a dot is, 1 = at rest density. Columns and rows from 0. */
    fun fill(col: Int, row: Int) = if (rest > 0f) rho[(col + 1) * NY + row + 1] / rest else 0f

    fun speedAt(col: Int, row: Int): Float { val k = (col + 1) * NY + row + 1; return hypot(u[k], v[k]) }

    /** gx, gy: gravity in g, in screen axes. spin: change in turn rate (rad/s, clockwise). */
    fun step(dt: Float, gx: Float, gy: Float, spin: Float) {
        val cx = NX / 2f; val cy = NY / 2f
        val damp = exp(-dt * (.5f + 1.6f * (1 - min(1f, hypot(gx, gy)))))
        var total = 0f
        for (p in 0 until count) {
            vx[p] = ((vx[p] + gx * G * dt + spin * (py[p] - cy)) * damp).coerceIn(-MAX, MAX)
            vy[p] = ((vy[p] + gy * G * dt - spin * (px[p] - cx)) * damp).coerceIn(-MAX, MAX)
            px[p] += vx[p] * dt; py[p] += vy[p] * dt
        }
        walls(); spread()
        for (k in 0 until N) type[k] = if (s[k] > 0f) AIR else SOLID
        for (p in 0 until count) type[px[p].toInt() * NY + py[p].toInt()] = WATER
        toGrid(0f, .5f, u, du, vx); toGrid(.5f, 0f, v, dv, vy)
        for (i in 0 until NX) for (j in 0 until NY) {
            val k = i * NY + j
            if (s[k] == 0f || (i > 0 && s[k - NY] == 0f)) u[k] = 0f
            if (s[k] == 0f || (j > 0 && s[k - 1] == 0f)) v[k] = 0f
        }
        u.copyInto(pu); v.copyInto(pv)
        density(); pressure()
        toParticles(0f, .5f, NY, u, pu, vx); toParticles(.5f, 0f, 1, v, pv, vy)
        for (p in 0 until count) total += hypot(vx[p], vy[p])
        speed = total / count
    }

    /** One soft bulge rising against gravity (unit vector gx, gy). */
    fun swell(gx: Float, gy: Float) {
        val cx = NX / 2f; val cy = NY / 2f
        for (p in 0 until count) {
            val across = (px[p] - cx) * gy - (py[p] - cy) * gx
            val push = 60f * exp(-across * across / 22f)
            vx[p] -= gx * push; vy[p] -= gy * push
        }
    }

    private fun walls() {
        val right = NX - 1 - R; val bottom = NY - 1 - R; val lo = 1 + R
        for (p in 0 until count) {
            if (px[p] < lo) { px[p] = lo; vx[p] = 0f } else if (px[p] > right) { px[p] = right; vx[p] = 0f }
            if (py[p] < lo) { py[p] = lo; vy[p] = 0f } else if (py[p] > bottom) { py[p] = bottom; vy[p] = 0f }
        }
    }

    private fun spread() {
        val reach = 4 * R * R
        repeat(2) {
            head.fill(-1)
            for (p in 0 until count) {
                val c = px[p].toInt() * NY + py[p].toInt()
                next[p] = head[c]; head[c] = p
            }
            for (p in 0 until count) {
                val ci = px[p].toInt(); val cj = py[p].toInt()
                for (i in max(ci - 1, 0)..min(ci + 1, NX - 1)) for (j in max(cj - 1, 0)..min(cj + 1, NY - 1)) {
                    var q = head[i * NY + j]
                    while (q >= 0) {
                        if (q > p) {
                            var dx = px[q] - px[p]; var dy = py[q] - py[p]
                            val d2 = dx * dx + dy * dy
                            if (d2 <= reach && d2 > 0f) {
                                val d = sqrt(d2); val k = .5f * (2 * R - d) / d
                                dx *= k; dy *= k
                                px[p] -= dx; py[p] -= dy; px[q] += dx; py[q] += dy
                            }
                        }
                        q = next[q]
                    }
                }
                px[p] = px[p].coerceIn(1 + R, NX - 1 - R); py[p] = py[p].coerceIn(1 + R, NY - 1 - R)
            }
        }
        // A later pair can nudge an already clamped particle back over a wall.
        for (p in 0 until count) {
            px[p] = px[p].coerceIn(1 + R, NX - 1 - R); py[p] = py[p].coerceIn(1 + R, NY - 1 - R)
        }
    }

    private fun toGrid(ox: Float, oy: Float, f: FloatArray, w: FloatArray, vel: FloatArray) {
        f.fill(0f); w.fill(0f)
        for (p in 0 until count) {
            val x = px[p] - ox; val y = py[p] - oy
            val i = min(x.toInt(), NX - 2); val j = min(y.toInt(), NY - 2)
            val tx = x - i; val ty = y - j
            val a = i * NY + j; val q = vel[p]
            val wa = (1 - tx) * (1 - ty); val wb = tx * (1 - ty); val wc = tx * ty; val we = (1 - tx) * ty
            f[a] += q * wa; w[a] += wa
            f[a + NY] += q * wb; w[a + NY] += wb
            f[a + NY + 1] += q * wc; w[a + NY + 1] += wc
            f[a + 1] += q * we; w[a + 1] += we
        }
        for (k in 0 until N) if (w[k] > 0f) f[k] /= w[k]
    }

    private fun toParticles(ox: Float, oy: Float, back: Int, f: FloatArray, was: FloatArray, vel: FloatArray) {
        for (p in 0 until count) {
            val x = px[p] - ox; val y = py[p] - oy
            val i = min(x.toInt(), NX - 2); val j = min(y.toInt(), NY - 2)
            val tx = x - i; val ty = y - j
            val a = i * NY + j; val b = a + NY; val c = b + 1; val e = a + 1
            val wa = wet(a, back) * (1 - tx) * (1 - ty); val wb = wet(b, back) * tx * (1 - ty)
            val wc = wet(c, back) * tx * ty; val we = wet(e, back) * (1 - tx) * ty
            val d = wa + wb + wc + we
            if (d > 0f) {
                val pic = (wa * f[a] + wb * f[b] + wc * f[c] + we * f[e]) / d
                val old = (wa * was[a] + wb * was[b] + wc * was[c] + we * was[e]) / d
                vel[p] = .06f * pic + .94f * (vel[p] + pic - old)
            }
        }
    }

    private fun wet(k: Int, back: Int) =
        if (type[k] == WATER || (k >= back && type[k - back] == WATER)) 1f else 0f

    private fun density() {
        rho.fill(0f)
        for (p in 0 until count) {
            val x = px[p] - .5f; val y = py[p] - .5f
            val i = x.toInt(); val j = y.toInt(); val tx = x - i; val ty = y - j; val a = i * NY + j
            rho[a] += (1 - tx) * (1 - ty); rho[a + NY] += tx * (1 - ty)
            rho[a + NY + 1] += tx * ty; rho[a + 1] += (1 - tx) * ty
        }
        if (rest == 0f) {
            var t = 0f; var c = 0
            for (k in 0 until N) if (type[k] == WATER) { t += rho[k]; c++ }
            rest = t / c
        }
    }

    private fun pressure() {
        repeat(30) {
            for (i in 1..W) for (j in 1..H) {
                val k = i * NY + j
                if (type[k] != WATER) continue
                val l = s[k - NY]; val r = s[k + NY]; val t = s[k - 1]; val b = s[k + 1]
                val open = l + r + t + b
                if (open == 0f) continue
                var div = u[k + NY] - u[k] + v[k + 1] - v[k]
                val crowd = rho[k] - rest
                if (crowd > 0f) div -= crowd
                val q = -div / open * 1.9f
                u[k] -= l * q; u[k + NY] += r * q; v[k] -= t * q; v[k + 1] += b * q
            }
        }
    }

    companion object {
        const val W = 29
        const val H = 25
        private const val NX = W + 2
        private const val NY = H + 2
        private const val N = NX * NY
        private const val R = .3f
        private const val G = 300f
        private const val MAX = 150f
        private const val FILL = .43f
        private const val AIR = 0
        private const val WATER = 1
        private const val SOLID = 2
    }
}
