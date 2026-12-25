package com.airgestures.app

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Spots a pointed finger sweeping left, right, up or down.
 *
 * Three habits of real hands would otherwise misfire, and each has a rule here:
 * - Raising a pointed finger into view looks like a sweep up, so the finger must rest briefly first.
 * - After a sweep the hand travels back, which looks like the opposite sweep. That one is ignored
 *   until the finger folds away or [RETURN_MS] passes.
 * - The model sometimes jumps to something else, so one big leap does not count as movement.
 */
class SweepDetector {
    private class Spot(val time: Long, val x: Float, val y: Float)

    private val path = ArrayDeque<Spot>()
    private var rested = false
    private var lastPointing = 0L
    private var lastSweep: Gesture? = null
    private var lastSweepAt = 0L

    fun reset() {
        restart()
        lastSweep = null
    }

    private fun restart() {
        path.clear()
        rested = false
    }

    fun onFrame(now: Long, hand: Hand?): Gesture? {
        if (hand == null || !hand.pointing) {
            if (now - lastPointing > LOST_MS) reset()
            return null
        }
        lastPointing = now
        if (now - lastSweepAt > RETURN_MS) lastSweep = null

        // The camera faces the user, so their left-to-right runs right-to-left in the picture.
        path += Spot(now, -hand.tipX, hand.tipY)

        // A sweep runs from one pause to beyond SWEEP_LENGTH, so every pause starts the path afresh.
        val recent = path.takeLast(path.size - path.indexOfLast { now - it.time >= REST_MS }.coerceAtLeast(0))
        val resting = now - recent.first().time >= REST_MS &&
            recent.all { hypot(it.x - path.last().x, it.y - path.last().y) < REST_RADIUS * hand.palm }
        if (resting) rested = true
        if (resting || !rested) {
            path.clear()
            path += recent
            return null
        }

        while (now - path.first().time > SWEEP_MS) path.removeFirst()
        val dx = path.last().x - path.first().x
        val dy = path.last().y - path.first().y
        val sweep = when {
            abs(dx) > SWEEP_LENGTH * hand.palm && abs(dx) > STRAIGHTNESS * abs(dy) ->
                if (dx > 0) Gesture.SWEEP_RIGHT else Gesture.SWEEP_LEFT
            abs(dy) > SWEEP_LENGTH * hand.palm && abs(dy) > STRAIGHTNESS * abs(dx) ->
                if (dy > 0) Gesture.SWEEP_DOWN else Gesture.SWEEP_UP
            else -> return null
        }
        val biggestStep = path.zipWithNext { a, b -> hypot(b.x - a.x, b.y - a.y) }.max()
        restart()
        if (biggestStep > MAX_STEP_SHARE * hypot(dx, dy) || sweep == lastSweep?.opposite()) return null
        lastSweep = sweep
        lastSweepAt = now
        return sweep
    }

    private fun Gesture.opposite() = when (this) {
        Gesture.SWEEP_RIGHT -> Gesture.SWEEP_LEFT
        Gesture.SWEEP_LEFT -> Gesture.SWEEP_RIGHT
        Gesture.SWEEP_UP -> Gesture.SWEEP_DOWN
        else -> Gesture.SWEEP_UP
    }

    companion object {
        /** Lengths are in palms, so they mean the same near and far. A palm is about 10 cm. */
        const val SWEEP_LENGTH = 1.3f
        const val REST_RADIUS = 0.12f
        const val STRAIGHTNESS = 1.7f
        const val MAX_STEP_SHARE = 0.75f

        const val SWEEP_MS = 600L
        const val REST_MS = 100L
        const val LOST_MS = 200L
        const val RETURN_MS = 2_000L
    }
}
