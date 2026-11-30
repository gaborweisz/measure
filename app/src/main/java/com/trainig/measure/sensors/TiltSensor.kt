package com.trainig.measure.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Tilt of the phone relative to a flat (horizontal) table.
 * [x] and [y] are the normalised gravity components in the screen plane, for a bubble level.
 */
data class Tilt(val degrees: Float, val x: Float, val y: Float, val z: Float = 0f) {
    val level: Boolean get() = degrees < MAX_TILT_DEG

    companion object {
        const val MAX_TILT_DEG = 10f
    }
}

object TiltSensor {
    fun flow(context: Context): Flow<Tilt> = callbackFlow {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val sensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sensor == null) {
            // No sensor: report level so capture isn't blocked forever.
            trySend(Tilt(0f, 0f, 0f))
            awaitClose { }
            return@callbackFlow
        }
        val g = FloatArray(3)
        var init = false
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val alpha = if (e.sensor.type == Sensor.TYPE_GRAVITY) 1f else 0.2f
                for (i in 0..2) g[i] = if (!init) e.values[i] else g[i] + alpha * (e.values[i] - g[i])
                init = true
                val norm = sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2])
                if (norm < 1e-3f) return
                val deg = Math.toDegrees(acos((abs(g[2]) / norm).toDouble().coerceIn(-1.0, 1.0))).toFloat()
                trySend(Tilt(deg, g[0] / norm, g[1] / norm, g[2] / norm))
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        awaitClose { sm.unregisterListener(listener) }
    }
}
