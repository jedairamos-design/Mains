package com.pixeltide

import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * FLIP liquid on a hidden grid, coarser than the visible dots, which only sample it.
 * Units: 1 = one grid cell, y points down. level: the share of the grid that is full.
 * Speeds and forces scale with the grid, so a coarser one moves the same on screen.
 * Pure Kotlin, so it runs in plain JVM tests. A port of prototype/full.html.
 */
class Liquid(val w: Int, val h: Int, level: Float) {
    private val scale = min(w, h) / 40f
    private val g = G * scale
    private val fastest = MAX * scale
    private val nx = w + 2
    private val ny = h + 2
    private val n = nx * ny
    private var u = FloatArray(n); private var v = FloatArray(n)
    private val pu = FloatArray(n); private val pv = FloatArray(n)
    private val du = FloatArray(n); private val dv = FloatArray(n)
    private val s = FloatArray(n) { k ->
        val i = k / ny; val j = k % ny
        if (i in 1..w && j in 1..h) 1f else 0f
    }
    private val rho = FloatArray(n)
    private val type = IntArray(n)
    private val head = IntArray(n)
    private val forward = intArrayOf(0, 1, ny - 1, ny, ny + 1)
    private var rest = 0f

    /** Pressure rounds per step. Fewer is cheaper and a little squashier. */
    var effort = 24

    val count: Int
    val px: FloatArray; val py: FloatArray
    private val vx: FloatArray; private val vy: FloatArray
    private val next: IntArray

    /** Mean particle speed, in 40ths of the short side per second. */
    var speed = 0f; private set

    init {
        val xs = ArrayList<Float>(); val ys = ArrayList<Float>()
        var y = ny - 1 - R; var row = 0
        while (y > ny - 1 - h * level) {
            var x = 1 + R + (row % 2) * R
            while (x < nx - 1 - R) { xs.add(x); ys.add(y); x += 2 * R }
            y -= sqrt(3f) * R; row++
        }
        count = xs.size
        px = xs.toFloatArray(); py = ys.toFloatArray()
        vx = FloatArray(count); vy = FloatArray(count); next = IntArray(count)
        repeat(20) { step(1 / 180f, 0f, 1f, 0f) }
    }

    /** How full a cell is, 1 = at rest density. Columns and rows from 0. */
    fun fill(col: Int, row: Int) = rho[(col + 1) * ny + row + 1] / rest

    fun speedAt(col: Int, row: Int): Float { val k = (col + 1) * ny + row + 1; return hypot(u[k], v[k]) / scale }

    /** gx, gy: gravity in g, in screen axes. spin: change in turn rate (rad/s, clockwise). */
    fun step(dt: Float, gx: Float, gy: Float, spin: Float) {
        val cx = nx / 2f; val cy = ny / 2f
        val damp = exp(-dt * (.45f + 1.6f * (1 - min(1f, hypot(gx, gy)))))
        var total = 0f
        for (p in 0 until count) {
            vx[p] = ((vx[p] + gx * g * dt + spin * (py[p] - cy)) * damp).coerceIn(-fastest, fastest)
            vy[p] = ((vy[p] + gy * g * dt - spin * (px[p] - cx)) * damp).coerceIn(-fastest, fastest)
            px[p] += vx[p] * dt; py[p] += vy[p] * dt
        }
        walls(); spread()
        for (k in 0 until n) type[k] = if (s[k] > 0f) AIR else SOLID
        for (p in 0 until count) type[px[p].toInt() * ny + py[p].toInt()] = WATER
        toGrid(0f, .5f, u, du, vx); toGrid(.5f, 0f, v, dv, vy)
        for (i in 0 until nx) for (j in 0 until ny) {
            val k = i * ny + j
            if (s[k] == 0f || (i > 0 && s[k - ny] == 0f)) u[k] = 0f
            if (s[k] == 0f || (j > 0 && s[k - 1] == 0f)) v[k] = 0f
        }
        u.copyInto(pu); v.copyInto(pv)
        density(); pressure()
        toParticles(0f, .5f, ny, u, pu, vx); toParticles(.5f, 0f, 1, v, pv, vy)
        for (p in 0 until count) total += hypot(vx[p], vy[p])
        speed = total / count / scale
    }

    /** One soft bulge rising against gravity (unit vector gx, gy). */
    fun swell(gx: Float, gy: Float) {
        val cx = nx / 2f; val cy = ny / 2f
        for (p in 0 until count) {
            val across = (px[p] - cx) * gy - (py[p] - cy) * gx
            val push = 55f * scale * exp(-across * across / (40f * scale * scale))
            vx[p] -= gx * push; vy[p] -= gy * push
        }
    }

    private fun walls() {
        val right = nx - 1 - R; val bottom = ny - 1 - R; val lo = 1 + R
        for (p in 0 until count) {
            if (px[p] < lo) { px[p] = lo; vx[p] = 0f } else if (px[p] > right) { px[p] = right; vx[p] = 0f }
            if (py[p] < lo) { py[p] = lo; vy[p] = 0f } else if (py[p] > bottom) { py[p] = bottom; vy[p] = 0f }
        }
    }

    /** Pushes particles apart. Each pair once: a cell with itself and its four forward neighbours. */
    private fun spread() {
        val reach = 4 * R * R
        head.fill(-1)
        for (p in 0 until count) {
            val c = px[p].toInt() * ny + py[p].toInt()
            next[p] = head[c]; head[c] = p
        }
        for (c in ny + 1 until n - ny - 1) {
            if (head[c] < 0) continue
            for (m in 0..4) {
                val there = head[c + forward[m]]
                if (there < 0) continue
                var p = head[c]
                while (p >= 0) {
                    var q = if (m == 0) next[p] else there
                    while (q >= 0) {
                        val dx = px[q] - px[p]; val dy = py[q] - py[p]
                        val d = dx * dx + dy * dy
                        if (d <= reach && d > 0f) {
                            val k = R / sqrt(d) - .5f
                            px[p] -= dx * k; py[p] -= dy * k; px[q] += dx * k; py[q] += dy * k
                        }
                        q = next[q]
                    }
                    p = next[p]
                }
            }
        }
        for (p in 0 until count) {
            px[p] = px[p].coerceIn(1 + R, nx - 1 - R); py[p] = py[p].coerceIn(1 + R, ny - 1 - R)
        }
    }

    private fun toGrid(ox: Float, oy: Float, f: FloatArray, weight: FloatArray, vel: FloatArray) {
        f.fill(0f); weight.fill(0f)
        for (p in 0 until count) {
            val x = px[p] - ox; val y = py[p] - oy
            val i = min(x.toInt(), nx - 2); val j = min(y.toInt(), ny - 2)
            val tx = x - i; val ty = y - j
            val a = i * ny + j; val q = vel[p]
            val wa = (1 - tx) * (1 - ty); val wb = tx * (1 - ty); val wc = tx * ty; val we = (1 - tx) * ty
            f[a] += q * wa; weight[a] += wa
            f[a + ny] += q * wb; weight[a + ny] += wb
            f[a + ny + 1] += q * wc; weight[a + ny + 1] += wc
            f[a + 1] += q * we; weight[a + 1] += we
        }
        for (k in 0 until n) if (weight[k] > 0f) f[k] /= weight[k]
    }

    private fun toParticles(ox: Float, oy: Float, back: Int, f: FloatArray, was: FloatArray, vel: FloatArray) {
        for (p in 0 until count) {
            val x = px[p] - ox; val y = py[p] - oy
            val i = min(x.toInt(), nx - 2); val j = min(y.toInt(), ny - 2)
            val tx = x - i; val ty = y - j
            val a = i * ny + j; val b = a + ny; val c = b + 1; val e = a + 1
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
            val i = x.toInt(); val j = y.toInt(); val tx = x - i; val ty = y - j; val a = i * ny + j
            rho[a] += (1 - tx) * (1 - ty); rho[a + ny] += tx * (1 - ty)
            rho[a + ny + 1] += tx * ty; rho[a + 1] += (1 - tx) * ty
        }
        if (rest == 0f) {
            var t = 0f; var c = 0
            for (k in 0 until n) if (type[k] == WATER) { t += rho[k]; c++ }
            rest = t / c
        }
    }

    private fun pressure() {
        repeat(effort) {
            for (i in 1..w) for (j in 1..h) {
                val k = i * ny + j
                if (type[k] != WATER) continue
                val l = s[k - ny]; val r = s[k + ny]; val t = s[k - 1]; val b = s[k + 1]
                val open = l + r + t + b
                if (open == 0f) continue
                var div = u[k + ny] - u[k] + v[k + 1] - v[k]
                val crowd = rho[k] - rest
                if (crowd > 0f) div -= crowd
                val q = -div / open * 1.9f
                u[k] -= l * q; u[k + ny] += r * q; v[k] -= t * q; v[k + 1] += b * q
            }
        }
    }

    companion object {
        private const val R = .3f
        private const val G = 330f
        private const val MAX = 160f
        private const val AIR = 0
        private const val WATER = 1
        private const val SOLID = 2
    }
}
