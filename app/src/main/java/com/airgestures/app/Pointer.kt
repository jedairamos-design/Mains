package com.airgestures.app

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot

/** [reach] is how far the finger travels to cross the short side of the screen, in palms of about 10 cm. */
enum class PointerSpeed(val title: String, val reach: Float) {
    SLOW("Slow", 2f),
    NORMAL("Normal", 1.2f),
    FAST("Fast", 0.8f),
}

/**
 * Turns a pointed finger into a pointer on the screen.
 *
 * It works like a mouse, not a laser: the pointer moves as far as the finger moves, in palms, from
 * wherever it was. That way the whole screen is within reach at any distance from the camera, and
 * folding the finger to move the hand somewhere comfortable leaves the pointer where it is.
 *
 * A tap is either a quick dip of the fingertip or touching it with the thumb. Both drag the
 * fingertip along, so the tap lands where the pointer was just before.
 */
class Pointer {
    /** Where the pointer is, as shares of the screen's width and height. */
    data class State(val x: Float, val y: Float, /** How far a hold-still tap has come, 0 to 1. */ val holding: Float)

    private class Spot(val time: Long, val tipX: Float, val tipY: Float, val thumbApart: Boolean, val x: Float, val y: Float)

    /** Whether holding still taps too. */
    var tapByHolding = false

    var speed = PointerSpeed.NORMAL

    /** Whether the screen is wider than it is tall. */
    var wide = false

    /** How far the finger travels to cross the screen each way, in palms. */
    private val reachX get() = speed.reach * if (wide) LONG_SIDE else 1f
    private val reachY get() = speed.reach * if (wide) 1f else LONG_SIDE

    var state: State? = null
        private set

    private var x = 0.5f
    private var y = 0.5f
    private var size = 0f
    private var lastFrame = 0L
    private var lastPointing = 0L
    private var pointingSince = 0L
    private var otherSince = 0L

    /** The fingertip's path in palms, and where it last was in the picture. */
    private var tipX = 0f
    private var tipY = 0f
    private var lastTipX = 0f
    private var lastTipY = 0f

    private val smoothX = Smoother()
    private val smoothY = Smoother()
    private var anchored = false
    private val path = ArrayDeque<Spot>()
    private var lastTap = 0L
    private var thumbTouching = false

    private var holdX = 0f
    private var holdY = 0f
    private var holdSince = 0L
    private var holdUsed = false

    /** Feed one frame. Returns true if it completes a tap, at the place [state] then gives. */
    fun onFrame(now: Long, hand: Hand?): Boolean {
        val pointing = hand != null && if (state == null) hand.pointing && hand.pose != Pose.PEACE else hand.pointing
        if (now - lastFrame > LOST_MS) hide()
        if (hand != null) lastFrame = now

        if (pointing) {
            if (now - lastPointing > REGRIP_MS) {
                pointingSince = now
                anchored = false
                path.clear()
            }
            lastPointing = now
            otherSince = 0
        } else if (hand?.pose != null && hand.pose != Pose.POINT) {
            // A different gesture on purpose. Anything unclear is taken as a finger halfway through a tap.
            if (otherSince == 0L) otherSince = now
            if (now - otherSince > OTHER_MS) hide()
        }
        if (state == null) {
            if (!pointing || now - pointingSince < SHOW_MS) return false
            if (now - lastTap > FORGET_MS && now - lastShown > FORGET_MS) { x = 0.5f; y = 0.5f }
            state = State(x, y, 0f)
            startHold(now)
        }
        lastShown = now
        if (hand == null) return false

        size = if (size == 0f) hand.palm else size + (hand.palm - size) * 0.1f
        // Adds up movement in palms. Dividing positions instead would turn every wobble in the
        // measured size into movement. Mirrored, because the camera faces the user.
        if (path.isNotEmpty()) {
            tipX -= (hand.tipX - lastTipX) / size
            tipY += (hand.tipY - lastTipY) / size
        }
        lastTipX = hand.tipX
        lastTipY = hand.tipY
        if (pointing) move(now)
        while (path.isNotEmpty() && now - path.first().time > MEMORY_MS) path.removeFirst()
        path += Spot(now, tipX, tipY, hand.thumbGap > THUMB_APART, x, y)

        val at = if (now - lastTap < TAP_PAUSE_MS) null else dip(now) ?: thumbTouch(now, hand) ?: held(now)
        if (at != null) {
            x = at.first
            y = at.second
            lastTap = now
            anchored = false
            path.clear()
            startHold(now)
            holdUsed = true
        }
        state = State(x, y, holding(now))
        return at != null
    }

    fun hide() {
        state = null
        anchored = false
        path.clear()
        thumbTouching = false
        otherSince = 0
        size = 0f
    }

    private var lastShown = 0L

    private fun move(now: Long) {
        if (!anchored) {
            smoothX.start(now, tipX)
            smoothY.start(now, tipY)
            anchored = true
            return
        }
        val dx = smoothX.next(now, tipX)
        val dy = smoothY.next(now, tipY)
        x = (x + dx / reachX).coerceIn(0f, 1f)
        y = (y + dy / reachY).coerceIn(0f, 1f)
    }

    /** A fingertip that was still, went down and came straight back. Returns where the pointer was. */
    private fun dip(now: Long): Pair<Float, Float>? {
        val end = path.last()
        for (i in path.indices.reversed()) {
            val start = path[i]
            val time = now - start.time
            if (time < DIP_MIN_MS) continue
            if (time > DIP_MAX_MS) return null
            if (hypot(end.tipX - start.tipX, end.tipY - start.tipY) > DIP_RETURN) continue
            val deepest = path.subList(i, path.size).maxBy { it.tipY }
            val depth = deepest.tipY - start.tipY
            if (depth < DIP_DEPTH || abs(deepest.tipX - start.tipX) > depth) continue
            val before = path.filter { it.time < start.time && start.time - it.time <= DIP_STILL_MS + 60 }
            if (before.isEmpty() || start.time - before.first().time < DIP_STILL_MS) continue
            if (before.any { hypot(it.tipX - start.tipX, it.tipY - start.tipY) > DIP_STILL }) continue
            return before.first().x to before.first().y
        }
        return null
    }

    private fun thumbTouch(now: Long, hand: Hand): Pair<Float, Float>? {
        if (path.last().thumbApart) thumbTouching = false
        if (thumbTouching || !hand.thumbTouching) return null
        val apart = path.lastOrNull { it.thumbApart } ?: return null
        thumbTouching = true
        if (now - apart.time > DIP_MAX_MS) return null
        // The fingertip starts towards the thumb well before the two count as close.
        val before = path.lastOrNull { it.time <= apart.time - THUMB_LEAD_MS } ?: path.first()
        return before.x to before.y
    }

    private fun startHold(now: Long) {
        holdX = x
        holdY = y
        holdSince = now
        holdUsed = false
    }

    private fun held(now: Long): Pair<Float, Float>? {
        if (hypot((x - holdX) * reachX, (y - holdY) * reachY) > HOLD_RADIUS) startHold(now)
        return if (tapByHolding && !holdUsed && now - holdSince >= HOLD_MS) holdX to holdY else null
    }

    private fun holding(now: Long) = when {
        !tapByHolding || holdUsed -> 0f
        // The first moment shows nothing, or every pause would flicker.
        else -> ((now - holdSince - HOLD_QUIET_MS).toFloat() / (HOLD_MS - HOLD_QUIET_MS)).coerceIn(0f, 1f)
    }

    /** One Euro filter: steady when the finger is slow, quick to follow when it is fast. */
    private class Smoother {
        private var time = 0L
        private var raw = 0f
        private var speed = 0f
        private var value = 0f

        fun start(now: Long, at: Float) {
            time = now
            raw = at
            value = at
            speed = 0f
        }

        /** Returns how far the smoothed value moved. */
        fun next(now: Long, at: Float): Float {
            val seconds = ((now - time) / 1000f).coerceAtLeast(0.001f)
            speed += ((at - raw) / seconds - speed) * share(1f, seconds)
            val step = (at - value) * share(STEADINESS + QUICKNESS * abs(speed), seconds)
            time = now
            raw = at
            value += step
            return step
        }

        private fun share(cutoff: Float, seconds: Float) = 1 / (1 + 1 / (2 * PI.toFloat() * cutoff * seconds))
    }

    companion object {
        /** The long side takes this much more travel. Less than its true length, to spare the arm. */
        const val LONG_SIDE = 1.5f

        const val DIP_DEPTH = 0.2f
        const val DIP_RETURN = 0.12f
        const val DIP_STILL = 0.08f
        const val DIP_STILL_MS = 60L
        const val DIP_MIN_MS = 80L
        const val DIP_MAX_MS = 600L
        const val TAP_PAUSE_MS = 300L

        const val THUMB_APART = 0.45f
        const val THUMB_LEAD_MS = 130L

        const val HOLD_MS = 1_200L
        const val HOLD_QUIET_MS = 300L
        const val HOLD_RADIUS = 0.12f

        private const val SHOW_MS = 100L
        private const val LOST_MS = 500L
        private const val OTHER_MS = 250L
        private const val REGRIP_MS = 500L
        private const val MEMORY_MS = 900L
        private const val FORGET_MS = 5_000L

        private const val STEADINESS = 1.2f
        private const val QUICKNESS = 3f
    }
}
