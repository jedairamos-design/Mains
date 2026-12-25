package com.airgestures.app

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Spots a hand sweeping left, right, up or down.
 *
 * A fast hand blurs, and the model then misreads its shape or loses it for several frames. So a
 * sweep is judged by where the hand was at its last pause and where it is now, whatever was or was
 * not seen in between, and by the shape it had in most frames and at the end, not in every one.
 *
 * Three habits of real hands would otherwise misfire:
 * - Raising a hand into view looks like a sweep up, so a sweep has to start from a pause.
 * - Dropping the hand looks like a sweep down, so that one only counts if the hand stays in view.
 * - After a sweep the hand travels back, which looks like the opposite sweep. That one is ignored
 *   for [RETURN_MS], or until the hand is gone.
 */
class SweepDetector {
    private class Spot(val time: Long, val hand: Hand, val fits: Boolean, val resting: Boolean)

    /** Whether a pointed finger sweeps too. Not while it moves the pointer. */
    var withFinger = false

    private val path = ArrayDeque<Spot>()
    private var lastSweep: Gesture? = null
    private var lastSweepAt = 0L
    private var downSince = 0L

    fun reset() {
        path.clear()
        lastSweep = null
        downSince = 0
    }

    fun onFrame(now: Long, hand: Hand?): Gesture? {
        if (hand == null) {
            if (path.isNotEmpty() && now - path.last().time > LOST_MS) reset()
            return null
        }
        while (path.isNotEmpty() && now - path.first().time > MEMORY_MS) path.removeFirst()
        path += Spot(now, hand, hand.open || withFinger && hand.pointing, isResting(now, hand))
        if (now - lastSweepAt > RETURN_MS) lastSweep = null

        if (downSince > 0) {
            if (now - downSince < STAY_MS) return null
            downSince = 0
            return finish(now, Gesture.SWEEP_DOWN)
        }
        if (!path.last().fits || path.count { it.fits } * 2 < path.size) return null

        val start = path.lastOrNull { it.resting } ?: return null
        val time = now - start.time
        if (time !in 1..SWEEP_MS) return null
        val sweep = direction(start.hand.centreX, start.hand.centreY, hand.centreX, hand.centreY, hand.palm)
            // A wrist can swing a finger a long way while the hand itself hardly moves.
            ?: (if (withFinger && hand.pointing && start.hand.pointing) {
                direction(start.hand.tipX, start.hand.tipY, hand.tipX, hand.tipY, hand.palm)
            } else null)
            ?: return null
        if (sweep == Gesture.SWEEP_DOWN) {
            downSince = now
            return null
        }
        return finish(now, sweep)
    }

    private fun finish(now: Long, sweep: Gesture): Gesture? {
        val last = path.last()
        path.clear()
        path += last
        if (lastSweep != null && sweep == lastSweep?.opposite()) return null
        lastSweep = sweep
        lastSweepAt = now
        return sweep
    }

    private fun isResting(now: Long, hand: Hand): Boolean {
        val recent = path.filter { now - it.time <= REST_MS + 60 }
        return recent.isNotEmpty() && now - recent.first().time >= REST_MS && recent.all {
            hypot(it.hand.centreX - hand.centreX, it.hand.centreY - hand.centreY) < REST_RADIUS * hand.palm
        }
    }

    private fun direction(fromX: Float, fromY: Float, toX: Float, toY: Float, palm: Float): Gesture? {
        // The camera faces the user, so their left-to-right runs right-to-left in the picture.
        val dx = (fromX - toX) / palm
        val dy = (toY - fromY) / palm
        return when {
            abs(dx) > SWEEP_LENGTH && abs(dx) > STRAIGHTNESS * abs(dy) ->
                if (dx > 0) Gesture.SWEEP_RIGHT else Gesture.SWEEP_LEFT
            abs(dy) > SWEEP_LENGTH && abs(dy) > STRAIGHTNESS * abs(dx) ->
                if (dy > 0) Gesture.SWEEP_DOWN else Gesture.SWEEP_UP
            else -> null
        }
    }

    private fun Gesture.opposite() = when (this) {
        Gesture.SWEEP_RIGHT -> Gesture.SWEEP_LEFT
        Gesture.SWEEP_LEFT -> Gesture.SWEEP_RIGHT
        Gesture.SWEEP_UP -> Gesture.SWEEP_DOWN
        else -> Gesture.SWEEP_UP
    }

    companion object {
        /** Lengths are in palms, so they mean the same near and far. A palm is about 10 cm. */
        const val SWEEP_LENGTH = 1.1f
        const val REST_RADIUS = 0.2f
        const val STRAIGHTNESS = 1.5f

        const val SWEEP_MS = 600L
        const val REST_MS = 60L
        const val MEMORY_MS = 1_000L
        const val LOST_MS = 450L
        const val STAY_MS = 200L
        const val RETURN_MS = 2_000L
    }
}
