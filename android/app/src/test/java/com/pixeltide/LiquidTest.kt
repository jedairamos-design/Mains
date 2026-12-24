package com.pixeltide

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidTest {
    private fun Liquid.run(seconds: Float, gx: Float, gy: Float) = repeat((seconds * 180).toInt()) { step(1 / 180f, gx, gy, 0f) }
    private fun Liquid.centre() = Pair(px.average().toFloat() - (w + 2) / 2f, py.average().toFloat() - (h + 2) / 2f)

    @Test fun settlesLevelOnWhicheverSideIsDown() {
        for ((g, want) in listOf((0f to 1f) to (0f to 26.4f), (1f to 0f) to (12.4f to 0f), (0f to -1f) to (0f to -26.4f), (-1f to 0f) to (-12.4f to 0f))) {
            val l = Liquid(40, 88, .4f); l.run(12f, g.first, g.second)
            val (x, y) = l.centre()
            assertEquals("x for $g", want.first, x, 1.8f); assertEquals("y for $g", want.second, y, 2.5f)
            assertTrue("still moving at ${l.speed}", l.speed < 9f)
        }
    }

    @Test fun reactsQuickly() {
        val l = Liquid(40, 88, .4f); l.run(1f, 0f, 1f); l.run(.35f, .5f, .87f)
        assertTrue("moved ${l.centre().first}", l.centre().first > 1f)
    }

    @Test fun staysInsideAndFiniteWhenShaken() {
        val l = Liquid(40, 88, .4f)
        repeat(1800) { val a = it * .7f; l.step(1 / 60f, 5 * kotlin.math.sin(a), 5 * kotlin.math.cos(a * 1.3f), if (it % 7 == 0) 9f else -3f) }
        for (p in 0 until l.count) {
            assertTrue(l.px[p] >= 1f && l.px[p] <= l.w + 1f); assertTrue(l.py[p] >= 1f && l.py[p] <= l.h + 1f)
        }
    }
}
