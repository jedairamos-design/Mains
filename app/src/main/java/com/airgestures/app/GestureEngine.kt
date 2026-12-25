package com.airgestures.app

import kotlin.math.hypot

/**
 * Decides whether the user *means* a gesture, from a stream of hands.
 *
 * A shape alone proves little: scratching your nose passes for a pinch. So the engine wants an open
 * palm first (unless [requirePalm] is off). After that it stays ready while gestures keep coming, so
 * one palm is enough to go back, back, home. Held gestures must also be let go before the next one.
 */
class GestureEngine {
    enum class Phase { IDLE, READY, RELEASE }

    sealed interface Event {
        data object Ready : Event
        data class Triggered(val gesture: Gesture) : Event

        /** The pointer tapped, at these shares of the screen's width and height. */
        data class Tapped(val x: Float, val y: Float) : Event
    }

    var requirePalm = true

    /** Gestures that have an action. Others are ignored. */
    var enabled: Set<Gesture> = emptySet()

    /** Enabled gestures after which more are expected, so no new palm is needed. */
    var keepsReady: Set<Gesture> = emptySet()

    var phase = Phase.IDLE
        private set

    /** Whether a pointed finger moves a pointer. If not, it can sweep, like an open hand. */
    var usePointer = false

    val pointer = Pointer()
    private val sweeps = SweepDetector()
    private var readyUntil = 0L

    private var held: Pose? = null
    private var heldSince = 0L
    private var heldSeen = 0L
    private var heldX = 0f
    private var heldY = 0f

    /**
     * Whether a fist would be deliberate. Hands relax into a fist after any other gesture, so it
     * only counts once the hand has been held open, or was out of sight, since then.
     */
    private var fistCounts = true
    private var lastHand = 0L

    private var triggered: Gesture? = null
    private var triggeredSeen = 0L

    fun reset() {
        phase = Phase.IDLE
        held = null
        triggered = null
        sweeps.reset()
        pointer.hide()
    }

    /** Feed one camera frame. [now] is any clock in milliseconds that never goes backwards. */
    fun onFrame(now: Long, hand: Hand?): Event? {
        val pose = hand?.pose
        if (hand != null) lastHand = now
        if (now - lastHand > GAP_MS) fistCounts = true

        if (phase == Phase.RELEASE) {
            if (pose == triggered?.pose) triggeredSeen = now
            if (now - triggeredSeen < RELEASE_MS) return null
            val stayReady = triggered in keepsReady
            reset()
            if (stayReady) stayReady(now)
        }

        trackHold(now, hand)
        val heldFor = if (held == null) 0 else heldSeen - heldSince
        if (held == Pose.OPEN_PALM && heldFor >= PALM_HOLD_MS) fistCounts = true
        if (held != Pose.OPEN_PALM && held != Pose.FIST && heldFor >= HOLD_MS) fistCounts = false

        // Fed all the time, because a sweep may start with the very palm that wakes the app.
        sweeps.withFinger = !usePointer
        val sweep = sweeps.onFrame(now, hand)

        if (!requirePalm) {
            phase = Phase.READY
        } else if (held == Pose.OPEN_PALM && heldFor >= PALM_HOLD_MS) {
            val wasIdle = phase == Phase.IDLE
            stayReady(now)
            if (wasIdle) return Event.Ready
        } else if (phase == Phase.READY && now > readyUntil) {
            phase = Phase.IDLE
        }
        if (phase != Phase.READY) {
            pointer.hide()
            return null
        }

        if (usePointer) {
            val tapped = pointer.onFrame(now, hand)
            pointer.state?.let {
                stayReady(now)
                fistCounts = false
                if (tapped) return Event.Tapped(it.x, it.y)
            }
        } else {
            pointer.hide()
        }

        if (sweep != null && sweep in enabled) {
            held = null
            fistCounts = false
            if (sweep in keepsReady) stayReady(now) else reset()
            return Event.Triggered(sweep)
        }

        val candidate = held?.let(Gesture::of) ?: return null
        if (candidate == Gesture.POINT && usePointer) return null
        if (candidate !in enabled || heldFor < holdTime(candidate)) return null
        if (candidate == Gesture.FIST && !fistCounts) return null
        phase = Phase.RELEASE
        triggered = candidate
        triggeredSeen = now
        fistCounts = false
        held = null
        return Event.Triggered(candidate)
    }

    private fun stayReady(now: Long) {
        phase = Phase.READY
        readyUntil = now + READY_WINDOW_MS
    }

    private fun holdTime(gesture: Gesture) = when {
        !requirePalm -> HOLD_NO_PALM_MS
        // A relaxing hand closes into a fist, and a finger about to sweep is a point.
        gesture == Gesture.FIST || gesture == Gesture.POINT -> HOLD_LONG_MS
        else -> HOLD_MS
    }

    private fun trackHold(now: Long, hand: Hand?) {
        val pose = hand?.pose
        if (pose == null) {
            // The model drops a frame now and then, so a short gap does not restart the hold.
            if (held != null && now - heldSeen > GAP_MS) held = null
            return
        }
        // Showing a palm is allowed to be a wave. Everything else has to be held still, which
        // keeps hands that are just passing by from triggering anything.
        val moved = pose != Pose.OPEN_PALM &&
            hypot(hand.centreX - heldX, hand.centreY - heldY) > STILL_RADIUS * hand.palm
        if (pose != held || now - heldSeen > GAP_MS || moved) {
            held = pose
            heldSince = now
            heldX = hand.centreX
            heldY = hand.centreY
        }
        heldSeen = now
    }

    companion object {
        const val PALM_HOLD_MS = 400L
        const val HOLD_MS = 300L
        const val HOLD_LONG_MS = 600L
        const val HOLD_NO_PALM_MS = 700L
        const val READY_WINDOW_MS = 5_000L
        const val RELEASE_MS = 400L
        const val GAP_MS = 350L

        /** How far a held hand may drift, in palms. */
        const val STILL_RADIUS = 0.5f
    }
}
