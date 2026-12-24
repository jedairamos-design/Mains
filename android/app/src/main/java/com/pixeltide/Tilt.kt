package com.pixeltide

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.view.Surface

/** Gravity, shakes and turning, in screen axes (x right, y down). */
class Tilt(context: Context, private val handler: Handler? = null, private val rotation: () -> Int) : SensorEventListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    var gx = 0f; private set
    var gy = 1f; private set
    var turn = 0f; private set

    fun start() {
        for (type in intArrayOf(Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE))
            sensors.getDefaultSensor(type)?.let { sensors.registerListener(this, it, 10_000, handler) }
    }

    fun stop() { sensors.unregisterListener(this); turn = 0f }

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type == Sensor.TYPE_GYROSCOPE) turn = -e.values[2]
        else feel(e.values[0], e.values[1], rotation())
    }

    /** The accelerometer reads the push that holds the phone up, so gravity is its opposite. */
    internal fun feel(x: Float, y: Float, rotation: Int) {
        val right: Float; val up: Float
        when (rotation) {
            Surface.ROTATION_90 -> { right = -y; up = x }
            Surface.ROTATION_180 -> { right = -x; up = -y }
            Surface.ROTATION_270 -> { right = y; up = -x }
            else -> { right = x; up = y }
        }
        gx += ((-right / 9.81f).coerceIn(-2.2f, 2.2f) - gx) * .6f
        gy += ((up / 9.81f).coerceIn(-2.2f, 2.2f) - gy) * .6f
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
