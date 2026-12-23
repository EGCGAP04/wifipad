package io.github.egcgap04.wifipad.app

import android.view.Surface
import io.github.egcgap04.wifipad.protocol.GamepadState.Companion.AXIS_MAX
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GyroAimTest {
    /** Turning the phone to the [right] and [up], in degrees per second, held at [rotation]. */
    private fun turning(right: Float, up: Float, rotation: Int = Surface.ROTATION_90, sensitivity: Int = 100): Pair<Int, Int> {
        // Around the axes of the screen: up is a positive turn around X, and right a negative one around Y.
        val aroundX = Math.toRadians(up.toDouble()).toFloat()
        val aroundY = -Math.toRadians(right.toDouble()).toFloat()
        return when (rotation) {
            Surface.ROTATION_90 -> GyroAim(sensitivity).axes(aroundY, -aroundX, rotation)
            else -> GyroAim(sensitivity).axes(-aroundY, aroundX, rotation)
        }
    }

    private fun length(axes: Pair<Int, Int>) = hypot(axes.first.toDouble(), axes.second.toDouble())

    @Test
    fun `follows the phone on both long sides`() {
        for (rotation in listOf(Surface.ROTATION_90, Surface.ROTATION_270)) {
            val (right, level) = turning(50f, 0f, rotation)
            assertTrue(right > 0 && level == 0, "right, rotation $rotation")
            assertEquals(-right to 0, turning(-50f, 0f, rotation), "left, rotation $rotation")
            assertEquals(0 to -right, turning(0f, 50f, rotation), "up, rotation $rotation")
            assertEquals(0 to right, turning(0f, -50f, rotation), "down, rotation $rotation")
        }
    }

    @Test
    fun `follows the numbers of the sensor`() {
        // At rotation 90 the X axis of the sensor points up: seen from above, positive is turning left.
        val (left, _) = GyroAim().axes(1f, 0f, Surface.ROTATION_90)
        assertTrue(left < 0)
        // And its Y axis points left: seen from the left side, positive is tilting the top away, to aim down.
        val (_, down) = GyroAim().axes(0f, 1f, Surface.ROTATION_90)
        assertTrue(down > 0)
    }

    @Test
    fun `holding still does not aim`() {
        assertEquals(0 to 0, turning(0f, 0f))
        assertEquals(0 to 0, turning(1.3f, -1.3f))
    }

    @Test
    fun `slow turns get past the dead zone of the games`() {
        assertTrue(length(turning(2.1f, 0f)) in AXIS_MAX * 0.2..AXIS_MAX * 0.21)
    }

    @Test
    fun `faster turns move the stick more, up to the edge`() {
        val lengths = listOf(3f, 10f, 40f, 80f, 119f).map { length(turning(it, 0f)) }
        assertEquals(lengths.sorted().distinct(), lengths)
        for (speed in listOf(120.1f, 500f, 2000f)) {
            assertTrue(abs(turning(speed, 0f).first - AXIS_MAX) <= 1, "$speed°/s")
        }
    }

    @Test
    fun `diagonals keep their direction and stay in the circle`() {
        for (speed in listOf(5f, 60f, 500f)) {
            val axes = turning(speed, speed)
            assertTrue(abs(axes.first + axes.second) <= 1, "$speed: $axes")
            assertTrue(length(axes) <= AXIS_MAX, "$speed: $axes")
        }
    }

    @Test
    fun `the sensitivity changes how fast is all the way`() {
        for ((sensitivity, full) in listOf(50 to 240f, 100 to 120f, 200 to 60f, 300 to 40f)) {
            assertTrue(turning(full + 0.1f, 0f, sensitivity = sensitivity).first >= AXIS_MAX - 1, "$sensitivity%")
            assertTrue(turning(full * 0.95f, 0f, sensitivity = sensitivity).first < AXIS_MAX * 0.97, "$sensitivity%")
            assertEquals(0 to 0, turning(1.9f, 0f, sensitivity = sensitivity), "$sensitivity%: holding still")
        }
    }
}
