package com.airgestures.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionTest {
    @Test fun `every action survives being stored`() {
        for (action in Command.entries + Action.Nothing + Action.OpenApp("com.example")) {
            assertEquals(action, Action.parse(action.id))
        }
        assertEquals(Action.Nothing, Action.parse("something from a newer version"))
    }

    @Test fun `actions chosen in version 1 still work`() {
        assertEquals(Command.PLAY_PAUSE, Action.parse("media:play_pause"))
        assertEquals(Command.NEXT_TRACK, Action.parse("media:next"))
        assertTrue(Gesture.entries.map { it.name }.containsAll(listOf("PINCH", "PEACE", "POINT", "THUMBS_UP", "FIST")))
    }

    @Test fun `opening an app ends the session, navigation does not`() {
        val settings = Settings(mapOf(Gesture.PINCH to Action.OpenApp("a"), Gesture.FIST to Command.HOME, Gesture.POINT to Action.Nothing), true)
        assertEquals(setOf(Gesture.PINCH, Gesture.FIST), settings.enabled)
        assertEquals(setOf(Gesture.FIST), settings.keepsReady)
        assertTrue(settings.needsNavigation)
    }
}
