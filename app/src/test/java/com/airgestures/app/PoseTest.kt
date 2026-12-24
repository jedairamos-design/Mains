package com.airgestures.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Replays landmarks taken from labelled photos (MediaPipe's rock-paper-scissors sample and its
 * test images). Each photo was placed in a 480x640 frame at two sizes and read by the hand model
 * this app ships. Each row of hands.csv is label, photo@size, then 21 x,y pairs.
 */
class PoseTest {
    private val hands: Map<String, List<Pair<String, Hand>>> =
        javaClass.getResourceAsStream("/hands.csv")!!.bufferedReader().readLines()
            .map { it.split(",") }
            .groupBy({ it[0] }) { row -> row[1] to Hand(FloatArray(42) { row[it + 2].toFloat() }) }

    private fun count(label: String, pose: Pose?) = hands.getValue(label).count { it.second.pose() == pose }

    private fun share(label: String, pose: Pose) = count(label, pose).toDouble() / hands.getValue(label).size

    @Test fun `every pinch photo is a pinch`() = assertEquals(hands.getValue("pinch").size, count("pinch", Pose.PINCH))

    @Test fun `nothing else is ever a pinch`() {
        val wrong = (hands - "pinch").flatMap { (label, rows) ->
            rows.filter { it.second.pose() == Pose.PINCH }.map { "$label/${it.first}" }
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
        fun near(label: String) = hands.getValue(label).single { it.first.endsWith("@1.0") }.second.pose()
        assertEquals(Pose.POINT, near("pointing_up"))
        assertEquals(Pose.THUMBS_UP, near("thumbs_up"))
        assertEquals(Pose.FIST, near("fist"))
        assertEquals(null, near("thumbs_down"))
    }

    @Test fun `fists never wake the app up`() = assertEquals(0, count("rock", Pose.OPEN_PALM))

    @Test fun `a sideways palm does not wake the app up`() {
        val palm = hands.getValue("paper").first { it.second.pose() == Pose.OPEN_PALM }.second
        val sideways = Hand(FloatArray(42) { if (it % 2 == 0) palm.y(it / 2) else palm.x(it / 2) })
        assertEquals(null, sideways.pose())
    }

    @Test fun `a hand far from the camera is ignored`() {
        val near = hands.getValue("pinch").first().second
        val far = Hand(FloatArray(42) { near.xy[it] * 0.05f })
        assertEquals(null, far.pose())
    }
}
