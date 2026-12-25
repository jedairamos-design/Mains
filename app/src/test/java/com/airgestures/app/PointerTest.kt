package com.airgestures.app

import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PointerTest {
    private val pointer = Pointer()
    private val finger = Photos.near("pointing_up")
    private val random = Random(3)
    private var now = 10_000L
    private val taps = mutableListOf<Pointer.State>()

    private fun play(millis: Long, hand: (progress: Float) -> Hand?) {
        val count = (millis / 33).toInt()
        repeat(count) { i ->
            now += 33
            if (pointer.onFrame(now, hand((i + 1f) / count)?.shaky())) taps += pointer.state!!
        }
    }

    /** The model's readings wobble by a percent or two of a palm even on a still hand. */
    private fun Hand.shaky() = Hand(FloatArray(42) { xy[it] + palm * (random.nextFloat() - 0.5f) * 0.03f })

    /** Bends the index finger at its knuckle, which pulls the fingertip down and in. */
    private fun Hand.bent(share: Float) = Hand(xy.copyOf().also { p ->
        for (joint in 6..8) for (axis in 0..1) {
            val knuckle = xy[10 + axis]
            p[joint * 2 + axis] = knuckle + (xy[joint * 2 + axis] - knuckle) * (1 - share)
        }
    })

    /** Moves the thumb tip onto the index fingertip and the fingertip towards it. */
    private fun Hand.thumbTouching(share: Float) = Hand(xy.copyOf().also { p ->
        for (axis in 0..1) {
            val meet = (xy[8 + axis] + xy[16 + axis]) / 2
            for (tip in listOf(8, 16)) p[tip + axis] = xy[tip + axis] + (meet - xy[tip + axis]) * share
        }
    })

    /** Moves the finger by palms, from the user's own point of view. */
    private fun move(fromX: Float, fromY: Float, toX: Float, toY: Float, millis: Long) = play(millis) { p ->
        val e = p * p * (3 - 2 * p)
        finger.moved(-(fromX + (toX - fromX) * e), fromY + (toY - fromY) * e)
    }
    private fun rest(millis: Long = 400) = play(millis) { finger }
    private val at get() = pointer.state!!

    // On the model's own readings

    @Test fun `recorded taps are all found, where the pointer was`() {
        val clips = Recordings.byKind.getValue("tap")
        assertEquals(24, clips.size)
        for (clip in clips) {
            val pointer = Pointer()
            val taps = mutableListOf<Pointer.State>()
            var before: Pointer.State? = null
            for ((time, hand) in clip.frames) {
                if (pointer.onFrame(10_000 + time, hand)) taps += pointer.state!!
                if (time < 990) before = pointer.state
            }
            assertEquals(clip.name, 2, taps.size)
            assertTrue(clip.name, abs(taps[0].x - before!!.x) < 0.02f && abs(taps[0].y - before.y) < 0.02f)
        }
    }

    @Test fun `recorded movements never tap`() {
        for (clip in Recordings.byKind.getValue("glide")) {
            val pointer = Pointer()
            assertFalse(clip.name, clip.frames.any { (time, hand) -> pointer.onFrame(10_000 + time, hand) })
            assertNotNull(clip.name, pointer.state)
        }
    }

    // Moving

    @Test fun `it appears in the middle and goes the way the user moves`() {
        rest()
        assertEquals(0.5f, at.x, 0.03f)
        assertEquals(0.5f, at.y, 0.03f)
        move(0f, 0f, 0.4f, 0.5f, 600)
        play(300) { finger.moved(-0.4f, 0.5f) }
        assertEquals(0.5f + 0.4f / PointerSpeed.NORMAL.reach, at.x, 0.05f)
        assertEquals(0.5f + 0.5f / (PointerSpeed.NORMAL.reach * Pointer.LONG_SIDE), at.y, 0.05f)
    }

    @Test fun `slower speeds move it less for the same finger movement`() {
        val moved = PointerSpeed.entries.map { speed ->
            pointer.hide()
            pointer.speed = speed
            rest(200)
            val from = at.x
            move(0f, 0f, 0.3f, 0f, 500)
            play(300) { finger.moved(-0.3f, 0f) }
            val distance = at.x - from
            assertEquals(speed.name, 0.3f / speed.reach, distance, 0.04f)
            move(0.3f, 0f, 0f, 0f, 500)
            distance
        }
        assertEquals("slow, normal, fast", moved.sorted(), moved)
    }

    @Test fun `recorded taps work and movements do not tap at every speed`() {
        for (speed in PointerSpeed.entries) for ((kind, expected) in listOf("tap" to 2, "glide" to 0)) {
            for (clip in Recordings.byKind.getValue(kind)) {
                val pointer = Pointer().also { it.speed = speed }
                val found = clip.frames.count { (time, hand) -> pointer.onFrame(10_000 + time, hand) }
                assertEquals("$speed ${clip.name}", expected, found)
            }
        }
    }

    @Test fun `slow is steadier on screen`() {
        fun wobble(speed: PointerSpeed): Float {
            pointer.hide()
            pointer.speed = speed
            rest(1_000)
            val spots = buildList { repeat(90) { rest(33); add(at.x) } }
            return spots.max() - spots.min()
        }
        assertTrue(wobble(PointerSpeed.SLOW) < wobble(PointerSpeed.NORMAL))
    }

    @Test fun `every corner is within reach and it stops at the edge`() {
        rest()
        move(0f, 0f, 1.2f, 1.6f, 800)
        assertTrue(at.x > 0.97f && at.y > 0.97f)
        // Pushing past the edge must not have to be undone.
        move(1.2f, 1.6f, 0.0f, 0.0f, 800)
        assertTrue("$at", at.x < 0.1f && at.y < 0.2f)
    }

    @Test fun `it holds steady enough to hit a button`() {
        rest(1_000)
        val spots = buildList { repeat(60) { rest(33); add(at) } }
        assertTrue(spots.maxOf { it.x } - spots.minOf { it.x } < 0.03f)
        assertTrue(spots.maxOf { it.y } - spots.minOf { it.y } < 0.02f)
    }

    @Test fun `folding the finger to move the hand leaves it where it was`() {
        rest()
        move(0f, 0f, 0.4f, 0f, 500)
        val before = at
        play(200) { null }
        play(600) { null }
        play(400) { finger.moved(1f, 1f) }
        assertEquals(before.x, at.x, 0.06f)
        assertEquals(before.y, at.y, 0.06f)
    }

    @Test fun `an open hand puts it away`() {
        rest()
        play(400) { Photos.poses.getValue(Pose.OPEN_PALM) }
        assertEquals(null, pointer.state)
    }

    // Tapping

    @Test fun `bending only the finger taps`() {
        for (share in listOf(0.3f, 0.5f, 0.8f)) for (millis in listOf(200L, 350L, 500L)) {
            rest()
            val before = at
            taps.clear()
            play(millis) { finger.bent(share * sin(Math.PI.toFloat() * it)) }
            rest()
            assertEquals("bent $share for $millis ms", 1, taps.size)
            assertEquals(before.x, taps[0].x, 0.03f)
            assertEquals(before.y, taps[0].y, 0.03f)
        }
    }

    @Test fun `touching with the thumb taps once`() {
        rest()
        val before = at
        play(200) { finger.thumbTouching(it) }
        play(500) { finger.thumbTouching(1f) }
        play(200) { finger.thumbTouching(1 - it) }
        rest()
        assertEquals(1, taps.size)
        assertEquals(before.x, taps[0].x, 0.03f)
        assertEquals(before.y, taps[0].y, 0.03f)
    }

    @Test fun `random moving about never taps`() {
        rest()
        var x = 0f
        var y = 0f
        repeat(500) {
            val toX = random.nextFloat() - 0.5f
            val toY = random.nextFloat() - 0.5f
            move(x, y, toX, toY, random.nextLong(250, 900))
            x = toX
            y = toY
            play(random.nextLong(250, 600)) { finger.moved(-x, y) }
        }
        assertEquals(0, taps.size)
    }

    @Test fun `holding still taps once if that is on, and only then`() {
        rest(3_000)
        assertEquals(0, taps.size)
        pointer.tapByHolding = true
        rest(4_000)
        assertEquals(1, taps.size)
        move(0f, 0f, 0.4f, 0f, 400)
        play(1_600) { finger.moved(-0.4f, 0f) }
        assertEquals(2, taps.size)
    }
}
