package com.privatno.trezor.security

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.sqrt

/**
 * Panic senzor v3 (#40):
 * - Face-Down Panic Lock: okretanje mobitela ekranom prema dolje (z < -8.2 m/s² kroz 200ms)
 * - Shake-to-Lock: naglo dvostruko protresanje (> 21 m/s² unutar 450ms)
 */
class PanicSensorManager(
    context: Context,
    private val onPanicTriggered: () -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val accelerometer = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var wasFaceUp = false
    private var faceDownSinceMs = 0L
    private var lastShakePeakMs = 0L
    private var active = false

    @Volatile private var faceDownEnabled = true
    @Volatile private var shakeEnabled = false

    fun configure(faceDown: Boolean, shake: Boolean) {
        faceDownEnabled = faceDown
        shakeEnabled = shake
        if (faceDown || shake) start() else stop()
    }

    fun start() {
        if (active || accelerometer == null) return
        if (!faceDownEnabled && !shakeEnabled) return
        wasFaceUp = false
        faceDownSinceMs = 0L
        lastShakePeakMs = 0L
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
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val now = System.currentTimeMillis()

        // 1. Shake-to-Lock (#40)
        if (shakeEnabled) {
            val magnitude = sqrt(x * x + y * y + z * z)
            if (magnitude > 21.5f) {
                if (lastShakePeakMs > 0L && (now - lastShakePeakMs) in 80L..500L) {
                    lastShakePeakMs = 0L
                    onPanicTriggered()
                    return
                }
                lastShakePeakMs = now
            }
        }

        // 2. Face-Down Panic Lock
        if (faceDownEnabled) {
            if (z > 2.5f) {
                wasFaceUp = true
                faceDownSinceMs = 0L
            } else if (wasFaceUp && z < -8.2f) {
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
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
