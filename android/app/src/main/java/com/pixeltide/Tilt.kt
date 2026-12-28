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

    /** Called for each reading while only watching, with the seconds between readings. */
    var onWatch: (Float) -> Unit = {}
    private var watching = false

    /** Full detail, for a moving liquid. */
    fun start() {
        stop()
        for (type in intArrayOf(Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_GYROSCOPE)) listen(type, 20_000)
    }

    /** Just enough to notice the phone being moved. The gyro, the thirstier of the two, is off. */
    fun watch() { stop(); watching = true; listen(Sensor.TYPE_ACCELEROMETER, WATCH_MS * 1000) }

    fun stop() { sensors.unregisterListener(this); turn = 0f; watching = false }

    private fun listen(type: Int, micros: Int) {
        sensors.getDefaultSensor(type)?.let { sensors.registerListener(this, it, micros, handler) }
    }

    override fun onSensorChanged(e: SensorEvent) {
        if (e.sensor.type == Sensor.TYPE_GYROSCOPE) turn = -e.values[2]
        else {
            feel(e.values[0], e.values[1], rotation())
            if (watching) onWatch(WATCH_MS / 1000f)
        }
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

    private companion object { const val WATCH_MS = 100 }
}
