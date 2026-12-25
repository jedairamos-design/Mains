package com.airgestures.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp

/** Draws a hand as joined-up bones. [place] maps hand coordinates to pixels. */
fun DrawScope.drawHand(hand: Hand, color: Color, strokeWidth: Float, place: (Float, Float) -> Offset) {
    val path = Path()
    for (bone in Hand.BONES) bone.forEachIndexed { i, joint ->
        val at = place(hand.x(joint), hand.y(joint))
        if (i == 0) path.moveTo(at.x, at.y) else path.lineTo(at.x, at.y)
    }
    drawPath(path, color, style = Stroke(strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Fills the palm and fattens the fingers, so the shape still reads at icon size. */
private fun DrawScope.drawSolidHand(hand: Hand, color: Color, fingerWidth: Float, place: (Float, Float) -> Offset) {
    val palm = Path()
    PALM.forEachIndexed { i, joint ->
        val at = place(hand.x(joint), hand.y(joint))
        if (i == 0) palm.moveTo(at.x, at.y) else palm.lineTo(at.x, at.y)
    }
    palm.close()
    drawPath(palm, color)
    drawHand(hand, color, fingerWidth, place)
}

private val PALM = intArrayOf(0, 1, 2, 5, 9, 13, 17)

/** A pose as an icon: a real hand making it, as the camera saw it. */
@Composable
fun PoseIcon(pose: Pose, color: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) { drawPose(pose, color, this.size.minDimension, Offset.Zero) }
}

/** A gesture as an icon. Sweeps get an arrow alongside a smaller hand. */
@Composable
fun GestureIcon(gesture: Gesture, color: Color, size: Dp, modifier: Modifier = Modifier) {
    if (!gesture.isSweep) return PoseIcon(gesture.pose, color, size, modifier)
    Canvas(modifier.size(size)) {
        val side = this.size.minDimension
        val upright = gesture == Gesture.SWEEP_UP || gesture == Gesture.SWEEP_DOWN
        // An open hand is wide, so it has to shrink further to leave room for an arrow beside it.
        val hand = side * if (upright) 0.6f else 0.7f
        drawPose(gesture.pose, color, hand, if (upright) Offset(0f, side * 0.2f) else Offset(side * 0.15f, side * 0.3f))
        val (from, to) = when (gesture) {
            Gesture.SWEEP_RIGHT -> Offset(0.1f, 0.12f) to Offset(0.9f, 0.12f)
            Gesture.SWEEP_LEFT -> Offset(0.9f, 0.12f) to Offset(0.1f, 0.12f)
            Gesture.SWEEP_UP -> Offset(0.82f, 0.9f) to Offset(0.82f, 0.1f)
            else -> Offset(0.82f, 0.1f) to Offset(0.82f, 0.9f)
        }
        drawArrow(from * side, to * side, color, side * 0.07f)
    }
}

private fun DrawScope.drawArrow(from: Offset, to: Offset, color: Color, width: Float) {
    val along = (to - from) / (to - from).getDistance() * (width * 2.2f)
    val across = Offset(-along.y, along.x)
    drawLine(color, from, to, width, StrokeCap.Round)
    drawLine(color, to, to - along + across, width, StrokeCap.Round)
    drawLine(color, to, to - along - across, width, StrokeCap.Round)
}

private fun DrawScope.drawPose(pose: Pose, color: Color, side: Float, at: Offset) {
    val stroke = side * 0.11f
    val room = side - stroke
    drawSolidHand(PoseShapes.getValue(pose), color, stroke) { x, y ->
        at + Offset(stroke / 2 + x * room, stroke / 2 + y * room)
    }
}

/** Landmarks read off sample photos, scaled to fit a 1 by 1 square. */
private val PoseShapes: Map<Pose, Hand> = mapOf(
    Pose.OPEN_PALM to shape(
        0.71f, 0.93f, 0.46f, 0.86f, 0.25f, 0.76f, 0.10f, 0.64f, 0.00f, 0.53f,
        0.42f, 0.49f, 0.31f, 0.33f, 0.27f, 0.23f, 0.24f, 0.15f, 0.56f, 0.45f,
        0.52f, 0.25f, 0.50f, 0.14f, 0.49f, 0.07f, 0.72f, 0.46f, 0.72f, 0.28f,
        0.72f, 0.18f, 0.73f, 0.11f, 0.86f, 0.51f, 0.93f, 0.39f, 0.97f, 0.31f,
        1.00f, 0.24f,
    ),
    Pose.PINCH to shape(
        0.39f, 1.00f, 0.54f, 0.93f, 0.65f, 0.82f, 0.75f, 0.74f, 0.86f, 0.71f,
        0.61f, 0.56f, 0.75f, 0.48f, 0.82f, 0.56f, 0.86f, 0.65f, 0.52f, 0.51f,
        0.56f, 0.28f, 0.60f, 0.13f, 0.62f, 0.00f, 0.41f, 0.53f, 0.40f, 0.31f,
        0.40f, 0.17f, 0.41f, 0.04f, 0.31f, 0.60f, 0.22f, 0.46f, 0.17f, 0.36f,
        0.14f, 0.26f,
    ),
    Pose.PEACE to shape(
        0.46f, 0.99f, 0.61f, 1.00f, 0.68f, 0.95f, 0.57f, 0.96f, 0.44f, 0.95f,
        0.64f, 0.61f, 0.73f, 0.36f, 0.77f, 0.20f, 0.80f, 0.06f, 0.48f, 0.58f,
        0.40f, 0.31f, 0.34f, 0.15f, 0.29f, 0.00f, 0.35f, 0.63f, 0.26f, 0.57f,
        0.30f, 0.76f, 0.34f, 0.88f, 0.26f, 0.73f, 0.20f, 0.74f, 0.24f, 0.89f,
        0.29f, 0.98f,
    ),
    Pose.POINT to shape(
        0.63f, 1.00f, 0.48f, 0.91f, 0.38f, 0.73f, 0.39f, 0.57f, 0.44f, 0.46f,
        0.38f, 0.51f, 0.31f, 0.26f, 0.28f, 0.12f, 0.28f, 0.00f, 0.51f, 0.53f,
        0.51f, 0.38f, 0.52f, 0.55f, 0.53f, 0.67f, 0.62f, 0.56f, 0.64f, 0.42f,
        0.61f, 0.57f, 0.60f, 0.68f, 0.72f, 0.61f, 0.72f, 0.52f, 0.68f, 0.61f,
        0.65f, 0.69f,
    ),
    Pose.THUMBS_UP to shape(
        0.22f, 1.00f, 0.18f, 0.69f, 0.25f, 0.41f, 0.37f, 0.19f, 0.37f, 0.00f,
        0.64f, 0.38f, 0.71f, 0.50f, 0.61f, 0.60f, 0.52f, 0.63f, 0.76f, 0.52f,
        0.76f, 0.64f, 0.64f, 0.71f, 0.56f, 0.74f, 0.81f, 0.70f, 0.78f, 0.77f,
        0.69f, 0.83f, 0.60f, 0.86f, 0.82f, 0.87f, 0.81f, 0.92f, 0.73f, 0.96f,
        0.65f, 0.98f,
    ),
    Pose.FIST to shape(
        0.38f, 1.00f, 0.69f, 0.77f, 0.91f, 0.49f, 0.85f, 0.24f, 0.57f, 0.24f,
        0.68f, 0.21f, 0.72f, 0.00f, 0.72f, 0.25f, 0.68f, 0.34f, 0.47f, 0.24f,
        0.50f, 0.08f, 0.54f, 0.37f, 0.53f, 0.39f, 0.28f, 0.30f, 0.32f, 0.14f,
        0.38f, 0.41f, 0.36f, 0.43f, 0.09f, 0.37f, 0.18f, 0.26f, 0.23f, 0.41f,
        0.19f, 0.44f,
    ),
)

private fun shape(vararg xy: Float) = Hand(xy)
