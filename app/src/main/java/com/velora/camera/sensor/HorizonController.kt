package com.velora.camera.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.atan2

class HorizonController(context: Context, private val callback: (Float) -> Unit) : SensorEventListener {
    private val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val sensor = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    fun start() {
        if (sensor != null) manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun stop() {
        manager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        val x = event.values[0]
        val y = event.values[1]
        val degrees = Math.toDegrees(atan2(x.toDouble(), y.toDouble())).toFloat()
        callback(degrees.coerceIn(-45f, 45f))
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
