package com.airgestures.app

import kotlin.math.hypot
import kotlin.math.max

/** The hand shapes the app understands. [OPEN_PALM] wakes it up, the rest are used by [Gesture]. */
enum class Pose { OPEN_PALM, PINCH, PEACE, POINT, THUMBS_UP, FIST }

/** Everything that can have an action. Names are storage keys, so do not rename them. */
enum class Gesture(val title: String, val howTo: String, val pose: Pose, val isSweep: Boolean = false) {
    SWEEP_RIGHT("Sweep right", "Pause, then sweep your open hand from left to right", Pose.OPEN_PALM, true),
    SWEEP_LEFT("Sweep left", "Pause, then sweep your open hand from right to left", Pose.OPEN_PALM, true),
    SWEEP_UP("Sweep up", "Pause, then sweep your open hand upwards", Pose.OPEN_PALM, true),
    SWEEP_DOWN("Sweep down", "Pause, then sweep your open hand downwards and keep it in view", Pose.OPEN_PALM, true),
    FIST("Fist", "Close your open hand, thumb tucked in", Pose.FIST),
    THUMBS_UP("Thumbs up", "Closed hand, thumb pointing up", Pose.THUMBS_UP),
    PEACE("Peace sign", "Index and middle fingers out, the rest folded", Pose.PEACE),
    PINCH("Pinch", "Touch thumb and index finger, keep the other fingers up", Pose.PINCH),
    POINT("Point", "Index finger out, held still", Pose.POINT);

    companion object {
        val sweeps = entries.filter { it.isSweep }
        val held = entries - sweeps.toSet()
        fun of(pose: Pose) = held.find { it.pose == pose }
    }
}

/**
 * 21 hand landmarks as x,y pairs, in MediaPipe order: wrist, then four joints each for thumb,
 * index, middle, ring and little finger. Both axes use the image height as their unit, so
 * distances are true to shape, and y points down.
 */
class Hand(val xy: FloatArray) {
    init { require(xy.size == 42) }

    fun x(i: Int) = xy[i * 2]
    fun y(i: Int) = xy[i * 2 + 1]
    private fun dist(a: Int, b: Int) = hypot(x(a) - x(b), y(a) - y(b))

    /** Size reference. Takes the larger of palm length and width so a tilted hand still measures up. */
    val palm = max(max(dist(WRIST, MIDDLE), dist(INDEX, LITTLE) * 1.2f), 1e-6f)

    /** How far a fingertip is from the wrist compared with its knuckle: about 0.8 folded, 1.9 straight. */
    private fun reach(knuckle: Int) = dist(knuckle + 3, WRIST) / max(dist(knuckle, WRIST), 1e-6f)

    /** How far a fingertip is from its own knuckle, in palms: about 0.5 folded, 1 straight. */
    private fun length(knuckle: Int) = dist(knuckle + 3, knuckle) / palm

    /** The fingertip the pointer follows. */
    val tipX get() = x(INDEX_TIP)
    val tipY get() = y(INDEX_TIP)

    /** A point that stays put while the fingers move, for telling whether the hand is still. */
    val centreX get() = x(MIDDLE)
    val centreY get() = y(MIDDLE)

    /** Distance between the tips of thumb and index finger, in palms. */
    val thumbGap get() = dist(THUMB_TIP, INDEX_TIP) / palm

    /**
     * Whether the index finger stands out from the others. Looser than [Pose.POINT], because a
     * moving finger blurs and reads as shorter. Aimed at the phone, the whole hand foreshortens and
     * reach stops telling fingers apart, but the index finger still looks the longest.
     */
    val pointing: Boolean by lazy(LazyThreadSafetyMode.NONE) {
        val index = reach(INDEX)
        palm >= MIN_PALM && (
            index > 1.3f && index - maxOf(reach(MIDDLE), reach(RING), reach(LITTLE)) > 0.35f ||
                length(INDEX) > 0.5f && length(INDEX) - maxOf(length(MIDDLE), length(RING), length(LITTLE)) > 0.15f
            )
    }

    /** Whether thumb and index fingertip touch out in front, not folded together as in a fist. */
    val thumbTouching get() = thumbGap < 0.22f && length(INDEX) > 0.55f

    /** Whether all four fingers are out. Looser than [Pose.OPEN_PALM], and at any angle. */
    val open: Boolean by lazy(LazyThreadSafetyMode.NONE) {
        palm >= MIN_PALM && minOf(reach(INDEX), reach(MIDDLE), reach(RING), reach(LITTLE)) > 1.35f
    }

    /**
     * Names the pose, or null if it is none of them. The thresholds were measured on about 500
     * labelled photos at two distances, which PoseTest replays. They use image-plane distances only: the model's
     * depth estimate puts the fingertips of a real pinch as far apart as those of a loose hand.
     */
    val pose: Pose? by lazy(LazyThreadSafetyMode.NONE) { findPose() }

    private fun findPose(): Pose? {
        if (palm < MIN_PALM) return null
        val pinchGap = thumbGap
        val index = reach(INDEX)
        val middle = reach(MIDDLE)
        val ring = reach(RING)
        val little = reach(LITTLE)

        // A fist also brings thumb and index together. What sets a pinch apart is that the index
        // finger bends to meet the thumb while the other three stay up.
        if (pinchGap < 0.25f && index < OUT && minOf(middle, ring, little) > 1.45f) return Pose.PINCH

        val fingers = listOf(index, middle, ring, little)
        if (fingers.all { it > OUT }) {
            val upright = y(WRIST) - y(MIDDLE_TIP) > palm
            return if (pinchGap > 0.5f && upright) Pose.OPEN_PALM else null
        }
        if (index > OUT && ring < FOLDED && little < FOLDED) {
            if (middle > OUT) return Pose.PEACE
            if (middle < FOLDED) return Pose.POINT
        }
        if (fingers.all { it < FOLDED }) {
            val highestFinger = (INDEX..20).minOf { y(it) }
            if (highestFinger - y(THUMB_TIP) > 0.3f * palm) return Pose.THUMBS_UP
            if (dist(THUMB_TIP, INDEX) / palm < 0.75f) return Pose.FIST
        }
        return null
    }

    companion object {
        private const val WRIST = 0
        private const val THUMB_TIP = 4
        private const val INDEX = 5
        private const val INDEX_TIP = 8
        private const val MIDDLE = 9
        private const val MIDDLE_TIP = 12
        private const val RING = 13
        private const val LITTLE = 17

        private const val OUT = 1.5f
        private const val FOLDED = 1.3f

        /** Ignores hands further than roughly a metre away, such as people in the background. */
        private const val MIN_PALM = 0.07f

        /** Joints joined up for drawing. */
        val BONES = listOf(
            intArrayOf(0, 1, 2, 3, 4),
            intArrayOf(0, 5, 6, 7, 8),
            intArrayOf(5, 9, 10, 11, 12),
            intArrayOf(9, 13, 14, 15, 16),
            intArrayOf(13, 17, 18, 19, 20),
            intArrayOf(0, 17),
        )
    }
}
