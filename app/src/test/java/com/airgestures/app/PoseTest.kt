package com.airgestures.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Replays the poses in [Photos]. */
class PoseTest {
    private val hands = Photos.byLabel

    private fun count(label: String, pose: Pose?) = hands.getValue(label).count { it.second.pose == pose }

    private fun share(label: String, pose: Pose) = count(label, pose).toDouble() / hands.getValue(label).size

    @Test fun `every pinch photo is a pinch`() = assertEquals(hands.getValue("pinch").size, count("pinch", Pose.PINCH))

    @Test fun `nothing else is ever a pinch`() {
        val wrong = (hands - "pinch").flatMap { (label, rows) ->
            rows.filter { it.second.pose == Pose.PINCH }.map { "$label/${it.first}" }
        }
        assertEquals(emptyList<String>(), wrong)
        assertTrue("the fists, the hardest lookalikes, must be in the set", hands.getValue("rock").size > 100)
    }

    @Test fun `peace signs and fists are mostly recognised`() {
        assertTrue(share("scissors", Pose.PEACE) > 0.85)
        assertTrue(share("rock", Pose.FIST) > 0.75)
    }

    @Test fun `clear photos get the right name`() {
        // The larger size only: in these photos the hand is small, so the other one is out of range.
        assertEquals(Pose.POINT, Photos.near("pointing_up").pose)
        assertEquals(Pose.THUMBS_UP, Photos.near("thumbs_up").pose)
        assertEquals(Pose.FIST, Photos.near("fist").pose)
        assertEquals(null, Photos.near("thumbs_down").pose)
    }

    @Test fun `fists never wake the app up`() = assertEquals(0, count("rock", Pose.OPEN_PALM))

    @Test fun `a sideways palm does not wake the app up`() {
        val palm = hands.getValue("paper").first { it.second.pose == Pose.OPEN_PALM }.second
        val sideways = Hand(FloatArray(42) { if (it % 2 == 0) palm.y(it / 2) else palm.x(it / 2) })
        assertEquals(null, sideways.pose)
    }

    @Test fun `a hand far from the camera is ignored`() {
        val near = hands.getValue("pinch").first().second
        val far = Hand(FloatArray(42) { near.xy[it] * 0.05f })
        assertEquals(null, far.pose)
    }

    @Test fun `only a pointed finger moves the pointer`() {
        assertTrue(Photos.near("pointing_up").pointing)
        for (label in listOf("rock", "paper", "pinch", "fist", "thumbs_up")) {
            assertEquals(label, 0, hands.getValue(label).count { it.second.pointing })
        }
    }
}
