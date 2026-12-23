package io.github.egcgap04.wifipad.app

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager

/** What moving the phone does, and the [sensor] it needs. [MotionStore] saves the names: do not rename. */
enum class MotionMode(private val sensor: Int?) {
    OFF(null),

    /** The phone is a steering wheel; see [Steering]. */
    STEER(Sensor.TYPE_ACCELEROMETER),

    /** Turning the phone moves the right stick; see [GyroAim]. */
    AIM(Sensor.TYPE_GYROSCOPE);

    /** The sensor of this phone, or null if it lacks one or the mode uses none. */
    fun sensorOf(manager: SensorManager): Sensor? = sensor?.let(manager::getDefaultSensor)
}

/** Keeps the [MotionMode] in [SharedPreferences][android.content.SharedPreferences]. */
class MotionStore(context: Context) {
    private val prefs = context.getSharedPreferences("motion", Context.MODE_PRIVATE)

    fun load(): MotionMode = MotionMode.entries.find { it.name == prefs.getString(KEY_MODE, null) } ?: MotionMode.OFF

    fun save(mode: MotionMode) = prefs.edit().putString(KEY_MODE, mode.name).apply()

    private companion object {
        const val KEY_MODE = "mode"
    }
}
