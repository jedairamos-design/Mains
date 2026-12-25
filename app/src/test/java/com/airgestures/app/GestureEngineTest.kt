package com.airgestures.app

import com.airgestures.app.GestureEngine.Event
import org.junit.Assert.assertEquals
import org.junit.Test

class GestureEngineTest {
    private val engine = GestureEngine().apply {
        enabled = Gesture.entries.toSet() - Gesture.POINT
        keepsReady = enabled - Gesture.PINCH
    }
    private var now = 10_000L
    private val finger = Photos.poses.getValue(Pose.POINT)
    private val palm = Photos.poses.getValue(Pose.OPEN_PALM)

    private fun frames(millis: Long, hand: (progress: Float) -> Hand?): List<Event> = buildList {
        val count = (millis / FRAME).toInt()
        repeat(count) { i ->
            engine.onFrame(now, hand((i + 1f) / count))?.let(::add)
            now += FRAME
        }
    }

    private fun hold(pose: Pose?, millis: Long) = frames(millis) { pose?.let(Photos.poses::getValue) }

    /** Moves a hand between two places, given in palms from the user's own point of view. */
    private fun move(hand: Hand, fromX: Float, fromY: Float, toX: Float, toY: Float, millis: Long = 300) =
        frames(millis) { p -> hand.moved(-(fromX + (toX - fromX) * p), fromY + (toY - fromY) * p) }
    private fun rest(hand: Hand, x: Float, y: Float, millis: Long = 200) = move(hand, x, y, x, y, millis)

    private fun wake() = assertEquals(listOf(Event.Ready), hold(Pose.OPEN_PALM, 1_000))
    private fun triggered(vararg gestures: Gesture) = gestures.map { Event.Triggered(it) }
    private val nothing = emptyList<Event>()

    // Held gestures

    @Test fun `palm then pinch triggers once`() {
        wake()
        assertEquals(triggered(Gesture.PINCH), hold(Pose.PINCH, 5_000))
    }

    @Test fun `nothing happens without a palm`() {
        assertEquals(nothing, hold(Pose.PINCH, 5_000) + hold(null, 1_000))
        assertEquals(nothing, rest(finger, 0f, 0f) + move(finger, 0f, 0f, 3f, 0f))
    }

    @Test fun `a palm that flashes past does nothing`() {
        hold(Pose.OPEN_PALM, 200)
        assertEquals(nothing, hold(Pose.PINCH, 2_000))
    }

    @Test fun `a pinch that flashes past does nothing`() {
        wake()
        assertEquals(nothing, hold(Pose.PINCH, 200) + hold(null, 1_000))
    }

    @Test fun `ready runs out`() {
        wake()
        hold(null, GestureEngine.READY_WINDOW_MS + 500)
        assertEquals(nothing, hold(Pose.PINCH, 2_000))
    }

    @Test fun `one palm is enough for back, back, home`() {
        wake()
        val events = hold(Pose.THUMBS_UP, 800) + hold(null, 600) +
            hold(Pose.THUMBS_UP, 800) + hold(null, 600) + hold(Pose.FIST, 1_000)
        assertEquals(triggered(Gesture.THUMBS_UP, Gesture.THUMBS_UP, Gesture.FIST), events)
    }

    @Test fun `opening an app ends the session, so a relaxing hand does not go home`() {
        wake()
        assertEquals(triggered(Gesture.PINCH), hold(Pose.PINCH, 600))
        assertEquals(nothing, hold(Pose.FIST, 2_000))
    }

    @Test fun `a hand relaxing into a fist after back or a sweep does not go home`() {
        wake()
        assertEquals(triggered(Gesture.THUMBS_UP), hold(Pose.THUMBS_UP, 800) + hold(Pose.FIST, 3_000))
        hold(null, 6_000)
        wake()
        assertEquals(triggered(Gesture.SWEEP_RIGHT), move(palm, 0f, 0f, 2f, 0f) + hold(Pose.FIST, 3_000))
    }

    @Test fun `opening the hand after a sweep makes a fist go home`() {
        wake()
        val events = move(palm, 0f, 0f, 2f, 0f) + hold(Pose.OPEN_PALM, 600) + hold(Pose.FIST, 1_000)
        assertEquals(triggered(Gesture.SWEEP_RIGHT, Gesture.FIST), events)
    }

    @Test fun `dropped frames do not break a hold`() {
        wake()
        assertEquals(triggered(Gesture.PINCH), hold(Pose.PINCH, 160) + hold(null, 200) + hold(Pose.PINCH, 320))
    }

    @Test fun `a gesture with no action is ignored and leaves the app ready`() {
        engine.enabled = setOf(Gesture.PINCH)
        wake()
        assertEquals(nothing, hold(Pose.FIST, 1_000))
        assertEquals(triggered(Gesture.PINCH), hold(Pose.PINCH, 1_000))
    }

    @Test fun `a fist passing by is not held`() {
        wake()
        val fist = Photos.poses.getValue(Pose.FIST)
        assertEquals(nothing, frames(1_500) { fist.moved(4 * it, 0f) })
    }

    @Test fun `without palm first a held pinch triggers, and must be let go to repeat`() {
        engine.requirePalm = false
        assertEquals(triggered(Gesture.PINCH), hold(Pose.PINCH, 5_000))
        hold(null, 1_000)
        assertEquals(triggered(Gesture.PINCH), hold(Pose.PINCH, 2_000))
    }

    // Sweeps

    @Test fun `an open hand sweeps the way the user sees it`() {
        for ((gesture, x, y) in listOf(
            Triple(Gesture.SWEEP_RIGHT, 2f, 0f), Triple(Gesture.SWEEP_LEFT, -2f, 0f),
            Triple(Gesture.SWEEP_UP, 0f, -2f), Triple(Gesture.SWEEP_DOWN, 0f, 2f),
        )) {
            wake()
            assertEquals(triggered(gesture), move(palm, 0f, 0f, x, y) + rest(palm, x, y, 400))
            hold(null, 6_000)
        }
    }

    @Test fun `moving right in the picture is a sweep left, because the camera faces the user`() {
        wake()
        assertEquals(triggered(Gesture.SWEEP_LEFT), frames(300) { palm.moved(2 * it, 0f) })
    }

    @Test fun `next, next, next ignores the hand travelling back`() {
        wake()
        val events = (1..3).flatMap {
            move(palm, 0f, 0f, 2f, 0f) + rest(palm, 2f, 0f) + move(palm, 2f, 0f, 0f, 0f) + rest(palm, 0f, 0f)
        }
        assertEquals(triggered(Gesture.SWEEP_RIGHT, Gesture.SWEEP_RIGHT, Gesture.SWEEP_RIGHT), events)
    }

    @Test fun `raising a hand into view is not a sweep`() {
        wake()
        hold(null, 700)
        assertEquals(nothing, move(palm, 0f, 3f, 0f, 0f) + rest(palm, 0f, 0f, 500))
    }

    @Test fun `slow, short and diagonal movements are not sweeps`() {
        wake()
        assertEquals(nothing, move(palm, 0f, 0f, 2f, 0f, 2_500) + rest(palm, 2f, 0f))
        assertEquals(nothing, move(palm, 2f, 0f, 2.9f, 0f) + rest(palm, 2.9f, 0f))
        assertEquals(nothing, move(palm, 2.9f, 0f, 4.9f, 2f) + rest(palm, 4.9f, 2f))
    }

    @Test fun `a hand lost to blur halfway still sweeps`() {
        wake()
        assertEquals(
            triggered(Gesture.SWEEP_RIGHT),
            move(palm, 0f, 0f, 0.3f, 0f, 80) + hold(null, 200) + rest(palm, 2f, 0f),
        )
    }

    @Test fun `with the pointer off a pointed finger sweeps`() {
        wake()
        assertEquals(triggered(Gesture.SWEEP_RIGHT), rest(finger, 0f, 0f, 1_200) + move(finger, 0f, 0f, 2f, 0f))
    }

    // Pointer

    @Test fun `with the pointer on a pointed finger moves and taps, and nothing else`() {
        engine.usePointer = true
        engine.enabled = Gesture.entries.toSet()
        wake()
        assertEquals(nothing, rest(finger, 0f, 0f, 1_000) + move(finger, 0f, 0f, 2f, 0f) + rest(finger, 2f, 0f))
        assertEquals(1f, engine.pointer.state!!.x, 0.02f)
        val tap = move(finger, 2f, 0f, 2f, 0.4f, 120) + move(finger, 2f, 0.4f, 2f, 0f, 120) + rest(finger, 2f, 0f)
        assertEquals(1, tap.size)
        assertEquals(1f, (tap.single() as Event.Tapped).x, 0.02f)
    }

    @Test fun `the pointer needs a palm first, then stays as long as the finger points`() {
        engine.usePointer = true
        rest(finger, 0f, 0f, 1_000)
        assertEquals(null, engine.pointer.state)
        wake()
        rest(finger, 0f, 0f, 20_000)
        assertEquals(0.5f, engine.pointer.state!!.x, 0.01f)
    }

    @Test fun `a hand relaxing after pointing does not go home`() {
        engine.usePointer = true
        wake()
        assertEquals(nothing, rest(finger, 0f, 0f, 1_000) + hold(Pose.FIST, 3_000))
        assertEquals(null, engine.pointer.state)
    }

    private companion object {
        /** Milliseconds between frames, as on a mid-range phone. */
        const val FRAME = 40L
    }
}
