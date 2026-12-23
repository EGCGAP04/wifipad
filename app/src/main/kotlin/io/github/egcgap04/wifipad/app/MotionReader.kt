package io.github.egcgap04.wifipad.app

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

/** Reads the sensor of [mode], if it uses one and the phone has it, and moves the sticks of [gamepad]. */
class MotionReader(context: Context, private val mode: MotionMode, private val gamepad: GamepadView) :
    SensorEventListener {

    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor = mode.sensorOf(manager)
    private var steering = Steering()

    fun start() {
        steering = Steering()
        // The events come on the main thread, like the touches.
        if (sensor != null) manager.registerListener(this, sensor, PERIOD_US)
    }

    fun stop() {
        manager.unregisterListener(this)
        gamepad.steer(0)
        gamepad.aim(0 to 0)
    }

    override fun onSensorChanged(event: SensorEvent) {
        // Read every time: the activity gets no callback when the phone is turned from one long side to the other.
        val rotation = gamepad.display?.rotation ?: return
        val (x, y, z) = event.values
        when (mode) {
            MotionMode.OFF -> Unit
            MotionMode.STEER -> gamepad.steer(steering.update(x, y, z, rotation, event.timestamp))
            MotionMode.AIM -> gamepad.aim(GyroAim.axes(x, y, rotation))
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    private companion object {
        /** One sample per packet. Faster than 200 Hz would need a permission. */
        const val PERIOD_US = UdpSender.PERIOD_MS.toInt() * 1000
    }
}
