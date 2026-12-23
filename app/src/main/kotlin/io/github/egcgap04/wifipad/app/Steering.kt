package io.github.egcgap04.wifipad.app

import io.github.egcgap04.wifipad.protocol.GamepadState
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.exp
import kotlin.math.sign
import kotlin.math.sqrt

/**
 * Makes the phone a steering wheel: turns what the accelerometer measures into the X axis of a stick.
 *
 * What counts is how much the screen leans to a side, as the angle between its horizontal axis and the
 * horizon. So it works with the phone upright or reclined, and there is nothing to calibrate. The more
 * reclined, though, the less it leans for the same turn of the wheel.
 *
 * [sensitivity] is a percentage: with 200, leaning half of [FULL_DEGREES] is already full lock.
 */
class Steering(sensitivity: Int = 100) {
    private val fullDegrees = FULL_DEGREES * 100 / sensitivity

    // The direction that points up, along the axes of the phone. It is smoothed before converting it to
    // the screen, so turning the screen around does not mix samples with opposite signs.
    private var upX = 0f
    private var upY = 0f
    private var upZ = 0f
    private var lastTime: Long? = null

    /**
     * The axis for a sample ([x], [y], [z]) of the accelerometer taken at [time], in nanoseconds, with
     * the screen at [rotation] (`Display.getRotation()`).
     */
    fun update(x: Float, y: Float, z: Float, rotation: Int, time: Long): Int {
        val seconds = lastTime?.let { (time - it) / 1e9f }
        lastTime = time
        // How much of the new sample to take: all of the first one, and more the older the last one is.
        val weight = if (seconds == null) 1f else 1 - exp(-seconds.coerceAtLeast(0f) / SMOOTHING_SECONDS)
        upX += (x - upX) * weight
        upY += (y - upY) * weight
        upZ += (z - upZ) * weight

        val length = sqrt(upX * upX + upY * upY + upZ * upZ)
        if (length == 0f) return 0
        // Positive with the right side of the screen higher than the left one: that is steering left.
        val lean = Math.toDegrees(asin(ScreenAxes(upX, upY, rotation).x / length).toDouble()).toFloat()
        val turn = ((abs(lean) - DEAD_ZONE_DEGREES) / (fullDegrees - DEAD_ZONE_DEGREES)).coerceIn(0f, 1f)
        return (-sign(lean) * turn * GamepadState.AXIS_MAX).toInt()
    }

    companion object {
        /** Leaning this much or more is full lock, with the original sensitivity. */
        const val FULL_DEGREES = 45f

        /** Leaning less than this is going straight: nobody holds a phone perfectly level. */
        const val DEAD_ZONE_DEGREES = 3f

        /** The time constant of the low-pass filter: enough to hide the shaking of the hands without a visible delay. */
        private const val SMOOTHING_SECONDS = 0.08f
    }
}
