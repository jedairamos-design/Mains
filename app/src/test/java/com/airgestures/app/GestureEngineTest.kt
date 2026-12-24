package com.airgestures.app

import com.airgestures.app.GestureEngine.Event
import org.junit.Assert.assertEquals
import org.junit.Test

class GestureEngineTest {
    private val engine = GestureEngine().apply { enabled = setOf(Pose.PINCH) }
    private var now = 10_000L

    /** Holds a pose for a while at 20 frames per second and returns what happened. */
    private fun hold(pose: Pose?, millis: Long): List<Event> = buildList {
        repeat((millis / 50).toInt()) {
            engine.onFrame(now, pose)?.let(::add)
            now += 50
        }
    }

    private val pinched = Event.Triggered(Pose.PINCH)

    @Test fun `palm then pinch triggers once`() {
        assertEquals(listOf(Event.Ready), hold(Pose.OPEN_PALM, 1_000))
        assertEquals(listOf(pinched), hold(Pose.PINCH, 5_000))
    }

    @Test fun `pinch without a palm does nothing`() = assertEquals(emptyList<Event>(), hold(Pose.PINCH, 5_000))

    @Test fun `a palm that flashes past does nothing`() {
        hold(Pose.OPEN_PALM, 200)
        assertEquals(emptyList<Event>(), hold(Pose.PINCH, 2_000))
    }

    @Test fun `a pinch that flashes past does nothing`() {
        hold(Pose.OPEN_PALM, 1_000)
        assertEquals(emptyList<Event>(), hold(Pose.PINCH, 200) + hold(null, 1_000))
    }

    @Test fun `ready runs out`() {
        hold(Pose.OPEN_PALM, 1_000)
        hold(null, GestureEngine.READY_WINDOW_MS + 500)
        assertEquals(emptyList<Event>(), hold(Pose.PINCH, 2_000))
    }

    @Test fun `each trigger needs a new palm`() {
        hold(Pose.OPEN_PALM, 1_000)
        hold(Pose.PINCH, 1_000)
        hold(null, 1_000)
        assertEquals(emptyList<Event>(), hold(Pose.PINCH, 2_000))
        assertEquals(listOf(Event.Ready, pinched), hold(Pose.OPEN_PALM, 1_000) + hold(Pose.PINCH, 1_000))
    }

    @Test fun `dropped frames do not break a hold`() {
        hold(Pose.OPEN_PALM, 1_000)
        assertEquals(listOf(pinched), hold(Pose.PINCH, 150) + hold(null, 200) + hold(Pose.PINCH, 300))
    }

    @Test fun `a gesture with no action is ignored and leaves the app ready`() {
        hold(Pose.OPEN_PALM, 1_000)
        assertEquals(emptyList<Event>(), hold(Pose.FIST, 1_000))
        assertEquals(listOf(pinched), hold(Pose.PINCH, 1_000))
    }

    @Test fun `without palm first a held pinch triggers, and must be let go to repeat`() {
        engine.requirePalm = false
        assertEquals(listOf(pinched), hold(Pose.PINCH, 5_000))
        hold(null, 1_000)
        assertEquals(listOf(pinched), hold(Pose.PINCH, 2_000))
    }
}
