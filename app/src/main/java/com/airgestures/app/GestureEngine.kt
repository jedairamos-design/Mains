package com.airgestures.app

/**
 * Decides whether the user *means* a gesture, from a stream of per-frame poses.
 *
 * A pose alone proves little: scratching your nose passes for a pinch. So the engine wants an open
 * palm first (unless [requirePalm] is off), then a pose held still, and then the hand to let go of
 * that pose before anything can trigger again.
 */
class GestureEngine {
    enum class Phase { IDLE, READY, RELEASE }

    sealed interface Event {
        data object Ready : Event
        data class Triggered(val pose: Pose) : Event
    }

    var requirePalm = true

    /** Poses that have an action. Others are ignored, so they cannot use up the ready window. */
    var enabled: Set<Pose> = emptySet()

    var phase = Phase.IDLE
        private set

    private var held: Pose? = null
    private var heldSince = 0L
    private var heldSeen = 0L
    private var readyUntil = 0L
    private var triggered: Pose? = null
    private var triggeredSeen = 0L

    fun reset() {
        phase = Phase.IDLE
        held = null
        triggered = null
    }

    /** Feed one camera frame. [now] is any clock in milliseconds that never goes backwards. */
    fun onFrame(now: Long, pose: Pose?): Event? {
        if (phase == Phase.RELEASE) {
            if (pose == triggered) triggeredSeen = now
            if (now - triggeredSeen < RELEASE_MS) return null
            reset()
        }

        trackHold(now, pose)
        val heldFor = if (held == null) 0 else heldSeen - heldSince

        if (!requirePalm) {
            phase = Phase.READY
        } else if (held == Pose.OPEN_PALM && heldFor >= PALM_HOLD_MS) {
            val wasIdle = phase == Phase.IDLE
            phase = Phase.READY
            readyUntil = now + READY_WINDOW_MS
            return if (wasIdle) Event.Ready else null
        } else if (phase == Phase.READY && now > readyUntil) {
            phase = Phase.IDLE
        }

        val candidate = held
        val needed = if (requirePalm) TRIGGER_HOLD_MS else TRIGGER_HOLD_NO_PALM_MS
        if (phase == Phase.READY && candidate in enabled && heldFor >= needed) {
            phase = Phase.RELEASE
            triggered = candidate
            triggeredSeen = now
            held = null
            return Event.Triggered(candidate!!)
        }
        return null
    }

    /** The model drops a frame now and then, so a short gap does not restart the hold. */
    private fun trackHold(now: Long, pose: Pose?) {
        when {
            pose != null && pose == held && now - heldSeen <= GAP_MS -> heldSeen = now
            pose != null -> { held = pose; heldSince = now; heldSeen = now }
            held != null && now - heldSeen > GAP_MS -> held = null
        }
    }

    companion object {
        const val PALM_HOLD_MS = 400L
        const val TRIGGER_HOLD_MS = 300L
        const val TRIGGER_HOLD_NO_PALM_MS = 700L
        const val READY_WINDOW_MS = 4_000L
        const val RELEASE_MS = 500L
        const val GAP_MS = 350L
    }
}
