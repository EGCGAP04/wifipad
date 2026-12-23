package io.github.egcgap04.wifipad.app

import io.github.egcgap04.wifipad.protocol.GamepadState
import kotlin.math.hypot

/**
 * Aims by turning the phone: turns what the gyroscope measures into the axes of a stick.
 *
 * In most games the right stick sets how fast the camera turns, and the gyroscope measures how fast the
 * phone does, so one maps to the other. With the phone still the stick is centered, wherever it points:
 * there is nothing to calibrate, and errors do not add up.
 *
 * [sensitivity] is a percentage: with 200, turning at half of [FULL_SPEED] is already the stick all the way.
 */
class GyroAim(sensitivity: Int = 100) {
    private val fullSpeed = FULL_SPEED * 100 / sensitivity

    /**
     * The axes of the stick, as (x, y), for a sample of the gyroscope: how fast the phone turns around its
     * [x] and [y] axes, in radians per second, with the screen at [rotation] (`Display.getRotation()`).
     *
     * Turning around the axis that comes out of the screen, like a steering wheel, does not aim.
     */
    fun axes(x: Float, y: Float, rotation: Int): Pair<Int, Int> {
        // The sensor counts turns as positive counterclockwise, seen from the positive end of each axis.
        // From above, turning left is; from the right side, tilting the top towards the user is, and then
        // the back of the phone points up. On a stick, right is positive and up is negative.
        val turn = ScreenAxes(x, y, rotation)
        val right = -turn.y
        val down = -turn.x
        val radians = hypot(right, down)
        val speed = Math.toDegrees(radians.toDouble()).toFloat()
        if (speed < STILL_SPEED) return 0 to 0
        val tilt = START + (1 - START) * ((speed - STILL_SPEED) / (fullSpeed - STILL_SPEED)).coerceAtMost(1f)
        val scale = tilt * GamepadState.AXIS_MAX / radians
        // Truncate, as in Stick: rounding could leave the circle.
        return (right * scale).toInt() to (down * scale).toInt()
    }

    companion object {
        /** Degrees per second: turning this fast or more is the stick all the way, with the original sensitivity. */
        const val FULL_SPEED = 120f

        /** Turning slower than this is holding still: hands are never completely steady. */
        const val STILL_SPEED = 2f

        /**
         * Where the stick starts from, as a fraction of its range. Games ignore the stick near its center,
         * usually up to 20 or 25%: without this, slow turns would do nothing.
         */
        const val START = 0.2f
    }
}
