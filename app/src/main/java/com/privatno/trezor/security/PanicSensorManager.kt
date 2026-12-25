package com.privatno.trezor.security

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/**
 * Face-Down Panic Lock:
 * Kada korisnik okrene mobitel ekranom prema dolje (z < -8.2 m/s² nakon što je bio okrenut prema gore),
 * trenutno poziva [onPanicTriggered] za gašenje videa/zvuka i zaključavanje trezora.
 */
class PanicSensorManager(
    context: Context,
    private val onPanicTriggered: () -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var wasFaceUp = false
    private var faceDownSinceMs = 0L
    private var active = false

    fun start() {
        if (active || accelerometer == null) return
        wasFaceUp = false
        faceDownSinceMs = 0L
        active = true
        sensorManager?.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        if (!active) return
        active = false
        sensorManager?.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!active || event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val z = event.values[2]
        if (z > 2.5f) {
            wasFaceUp = true
            faceDownSinceMs = 0L
        } else if (wasFaceUp && z < -8.2f) {
            val now = System.currentTimeMillis()
            if (faceDownSinceMs == 0L) {
                faceDownSinceMs = now
            } else if (now - faceDownSinceMs >= 200L) {
                wasFaceUp = false
                faceDownSinceMs = 0L
                onPanicTriggered()
            }
        } else {
            faceDownSinceMs = 0L
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
