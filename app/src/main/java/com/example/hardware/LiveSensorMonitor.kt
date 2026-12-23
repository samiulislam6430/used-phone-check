package com.example.hardware

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

data class ProximityLightReading(
    val hasProximity: Boolean,
    val proximityCm: Float?,
    val proximityMaxRange: Float?,
    val hasLight: Boolean,
    val lightLux: Float?,
)

object LiveSensorMonitor {

    fun observeProximityAndLight(context: Context): Flow<ProximityLightReading> = callbackFlow {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val proxSensor = sm?.getDefaultSensor(Sensor.TYPE_PROXIMITY, true)
            ?: sm?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        val lightSensor = sm?.getDefaultSensor(Sensor.TYPE_LIGHT)

        var currentProx: Float? = null
        var currentLux: Float? = null
        val maxRange = proxSensor?.maximumRange

        fun emitState() {
            trySend(
                ProximityLightReading(
                    hasProximity = proxSensor != null,
                    proximityCm = currentProx,
                    proximityMaxRange = maxRange,
                    hasLight = lightSensor != null,
                    lightLux = currentLux,
                )
            )
        }

        emitState()

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                when (event.sensor.type) {
                    Sensor.TYPE_PROXIMITY -> currentProx = event.values.firstOrNull()
                    Sensor.TYPE_LIGHT -> currentLux = event.values.firstOrNull()
                }
                emitState()
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        if (proxSensor != null) {
            sm?.registerListener(listener, proxSensor, SensorManager.SENSOR_DELAY_FASTEST, 0)
        }
        if (lightSensor != null) {
            sm?.registerListener(listener, lightSensor, SensorManager.SENSOR_DELAY_FASTEST, 0)
        }

        awaitClose {
            sm?.unregisterListener(listener)
        }
    }

    fun observeBarometer(context: Context): Flow<Float?> = callbackFlow {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val pressureSensor = sm?.getDefaultSensor(Sensor.TYPE_PRESSURE)

        if (pressureSensor == null) {
            trySend(null)
            awaitClose { }
            return@callbackFlow
        }

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                event.values.firstOrNull()?.let { trySend(it) }
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        sm.registerListener(listener, pressureSensor, SensorManager.SENSOR_DELAY_GAME, 0)

        awaitClose {
            sm.unregisterListener(listener)
        }
    }
}
