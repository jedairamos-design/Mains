package com.airgestures.app

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

class SweepDetectorTest {
    private val palm = Photos.poses.getValue(Pose.OPEN_PALM)

    /** Each clip sweeps one way and then travels back, which must not count. */
    @Test fun `recorded sweeps are found once, in the right direction, even in dim light`() {
        for (gesture in listOf(Gesture.SWEEP_RIGHT, Gesture.SWEEP_LEFT, Gesture.SWEEP_UP)) {
            val clips = Recordings.byKind.getValue(gesture.name.lowercase())
            assertEquals(24, clips.size)
            for (clip in clips) {
                val detector = SweepDetector()
                assertEquals(clip.name, listOf(gesture), clip.frames.mapNotNull { (time, hand) -> detector.onFrame(10_000 + time, hand) })
            }
        }
    }

    @Test fun `recorded pointing never sweeps while the finger is the pointer`() {
        for (clip in Recordings.byKind.getValue("glide") + Recordings.byKind.getValue("tap")) {
            val detector = SweepDetector()
            assertEquals(clip.name, emptyList<Gesture>(), clip.frames.mapNotNull { (time, hand) -> detector.onFrame(10_000 + time, hand) })
        }
    }

    @Test fun `a shaking hand never sweeps`() {
        val random = Random(7)
        repeat(300) {
            val detector = SweepDetector()
            var now = 10_000L
            repeat(60) {
                now += random.nextLong(25, 71)
                val hand = palm.moved(random.nextFloat() * 0.5f, random.nextFloat() * 0.5f)
                assertEquals(null, detector.onFrame(now, hand))
            }
        }
    }

    /** Rests for half a second, then drops two palms, then either stays or leaves the picture. */
    private fun drop(stays: Boolean): List<Gesture> {
        val detector = SweepDetector()
        return (0L..1_500L step 33).mapNotNull { time ->
            val down = ((time - 500) / 300f).coerceIn(0f, 1f) * 2
            detector.onFrame(10_000 + time, if (!stays && down == 2f) null else palm.moved(0f, down))
        }
    }

    @Test fun `sweeping down counts, but putting the hand away does not`() {
        assertEquals(listOf(Gesture.SWEEP_DOWN), drop(stays = true))
        assertEquals(emptyList<Gesture>(), drop(stays = false))
    }
}
