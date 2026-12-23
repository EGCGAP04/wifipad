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

/**
 * Keeps in [SharedPreferences][android.content.SharedPreferences] what moving the phone does, and how
 * much of it.
 */
class MotionStore(context: Context) {
    private val prefs = context.getSharedPreferences("motion", Context.MODE_PRIVATE)

    var mode: MotionMode
        get() = MotionMode.entries.find { it.name == prefs.getString(KEY_MODE, null) } ?: MotionMode.OFF
        set(value) = prefs.edit().putString(KEY_MODE, value.name).apply()

    /** As a percentage of the original: with more, a smaller movement of the phone does the same. */
    fun sensitivityOf(mode: MotionMode): Int =
        prefs.getInt(KEY_SENSITIVITY + mode.name, 100).coerceIn(MIN_SENSITIVITY, MAX_SENSITIVITY)

    fun setSensitivity(mode: MotionMode, percent: Int) =
        prefs.edit().putInt(KEY_SENSITIVITY + mode.name, percent).apply()

    companion object {
        const val MIN_SENSITIVITY = 50
        const val MAX_SENSITIVITY = 300

        private const val KEY_MODE = "mode"

        /** Followed by the name of the mode. */
        private const val KEY_SENSITIVITY = "sensitivity_"
    }
}
