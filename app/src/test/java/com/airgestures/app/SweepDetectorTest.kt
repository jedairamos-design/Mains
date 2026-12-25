package com.airgestures.app

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Random sweeps with a shaky hand, natural speeding up and slowing down, and all sorts of frame rates. */
class SweepDetectorTest {
    private val random = Random(7)
    private val finger = Photos.poses.getValue(Pose.POINT)

    private fun between(low: Double, high: Double) = random.nextDouble(low, high).toFloat()

    /** Runs pause, sweep right, pause, travel back, pause. Returns what was detected. */
    private fun sweepAndReturn(frame: Long, millis: Long, length: Float): List<Gesture> {
        val detector = SweepDetector()
        val found = mutableListOf<Gesture>()
        var now = 10_000L
        val slope = between(-0.3, 0.3)
        fun glide(from: Float, to: Float, duration: Long) {
            val start = now
            while (now - start < duration) {
                now += frame + random.nextLong(-5, 6)
                val p = ((now - start).toFloat() / duration).coerceAtMost(1f)
                val x = from + (to - from) * p * p * (3 - 2 * p)
                val hand = finger.moved(-x + between(-0.03, 0.03), x * slope + between(-0.03, 0.03))
                detector.onFrame(now, hand)?.let(found::add)
            }
        }
        glide(0f, 0f, 300)
        glide(0f, length, millis)
        glide(length, length, 250)
        glide(length, 0f, millis)
        glide(0f, 0f, 250)
        return found
    }

    @Test fun `shaky sweeps are found once, in the right direction`() {
        val runs = 2_000
        val results = List(runs) {
            sweepAndReturn(random.nextLong(30, 71), random.nextLong(200, 500), between(1.8, 3.0))
        }
        val right = results.count { it == listOf(Gesture.SWEEP_RIGHT) }
        println("Correct: $right of $runs. Others: ${results.filter { it != listOf(Gesture.SWEEP_RIGHT) }.groupingBy { it }.eachCount()}")
        assertTrue("only $right of $runs were right", right >= runs * 0.95)
        // When a sweep is missed, the hand travelling back can count instead. That has to stay rare.
        val wrong = results.count { found -> found.any { it != Gesture.SWEEP_RIGHT } }
        assertTrue("$wrong of $runs went the wrong way", wrong <= runs * 0.005)
    }

    @Test fun `a finger that is only shaking never sweeps`() {
        repeat(500) { assertEquals(emptyList<Gesture>(), sweepAndReturn(random.nextLong(30, 71), 1_000, 0.5f)) }
    }
}
