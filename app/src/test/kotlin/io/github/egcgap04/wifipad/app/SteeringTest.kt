package io.github.egcgap04.wifipad.app

import android.view.Surface
import io.github.egcgap04.wifipad.protocol.GamepadState.Companion.AXIS_MAX
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SteeringTest {
    private val rotations = listOf(Surface.ROTATION_90, Surface.ROTATION_270)

    /**
     * What the accelerometer measures with the phone still: turned [clockwise] like a steering wheel, and
     * [reclined] from upright (0°) to flat on a table (90°).
     */
    private fun held(clockwise: Double, reclined: Double = 0.0, rotation: Int = Surface.ROTATION_90): FloatArray {
        val wheel = Math.toRadians(clockwise)
        val back = Math.toRadians(reclined)
        // Along the axes of the screen: right, up and out of it.
        val right = -sin(wheel) * cos(back) * G
        val up = cos(wheel) * cos(back) * G
        val out = sin(back) * G
        return when (rotation) {
            Surface.ROTATION_90 -> doubleArrayOf(up, -right, out)
            else -> doubleArrayOf(-up, right, out)
        }.map { it.toFloat() }.toFloatArray()
    }

    private fun Steering.update(sample: FloatArray, rotation: Int = Surface.ROTATION_90, time: Long = 0) =
        update(sample[0], sample[1], sample[2], rotation, time)

    private fun axisAt(clockwise: Double, reclined: Double = 0.0, rotation: Int = Surface.ROTATION_90) =
        Steering().update(held(clockwise, reclined, rotation), rotation)

    @Test
    fun `turning clockwise steers right on both long sides`() {
        for (rotation in rotations) {
            assertTrue(axisAt(20.0, rotation = rotation) > 0, "right, rotation $rotation")
            assertTrue(axisAt(-20.0, rotation = rotation) < 0, "left, rotation $rotation")
        }
    }

    @Test
    fun `the top of the phone going up steers right at rotation 90`() {
        // With the numbers of the sensor: its X axis points up, and then its Y axis (the top) also starts to.
        assertTrue(Steering().update(floatArrayOf(8f, 5f, 0f)) > 0)
        assertTrue(Steering().update(floatArrayOf(8f, -5f, 0f)) < 0)
        assertTrue(Steering().update(floatArrayOf(-8f, 5f, 0f), Surface.ROTATION_270) < 0)
    }

    @Test
    fun `goes straight while almost level`() {
        for (angle in listOf(0.0, 2.9, -2.9)) assertEquals(0, axisAt(angle), "$angle°")
        // It starts from 0 right outside, without a jump.
        assertTrue(axisAt(3.5) in 1..AXIS_MAX / 50)
    }

    @Test
    fun `goes straight at any recline`() {
        for (reclined in listOf(0.0, 30.0, 60.0, 90.0, 120.0)) assertEquals(0, axisAt(0.0, reclined), "$reclined°")
    }

    @Test
    fun `reaches full lock and stays there`() {
        assertTrue(axisAt(24.0) in AXIS_MAX * 49 / 100..AXIS_MAX * 51 / 100)
        for (angle in listOf(45.1, 60.0, 90.0)) {
            assertEquals(AXIS_MAX, axisAt(angle), "$angle°")
            assertEquals(-AXIS_MAX, axisAt(-angle), "-$angle°")
        }
    }

    @Test
    fun `still steers when reclined`() {
        assertTrue(axisAt(30.0, reclined = 45.0) > AXIS_MAX / 3)
        // Flat on the table there is no wheel to turn, but a side can still go down.
        val rightSideDown = floatArrayOf(0f, (G * sin(Math.toRadians(30.0))).toFloat(), (G * cos(Math.toRadians(30.0))).toFloat())
        assertTrue(Steering().update(rightSideDown) > AXIS_MAX / 2)
    }

    @Test
    fun `hides the shaking of the hands`() {
        val steering = Steering()
        val axes = (0 until 120).map { i -> steering.update(held(if (i % 2 == 0) 22.0 else 26.0), time = i * SAMPLE_NS) }
        val settled = axes.drop(60)
        assertTrue(settled.max() - settled.min() < AXIS_MAX / 50, "${settled.min()}..${settled.max()}")
    }

    @Test
    fun `follows a turn in a fraction of a second`() {
        val steering = Steering()
        steering.update(held(0.0), time = 0)
        val axes = (1..15).map { i -> steering.update(held(45.1), time = i * SAMPLE_NS) }
        assertEquals(axes.sorted(), axes)
        assertTrue(axes.last() > AXIS_MAX * 9 / 10, "after ${15 * SAMPLE_NS / 1_000_000} ms: ${axes.last()}")
    }

    @Test
    fun `turning the phone around does not mix its two sides`() {
        for (angle in listOf(0.0, 20.0)) {
            val steering = Steering()
            val turned = held(angle, rotation = Surface.ROTATION_270)
            // The phone is already on its other side, and the screen follows some samples later.
            for (i in 0..60) steering.update(turned, Surface.ROTATION_90, i * SAMPLE_NS)
            val first = steering.update(turned, Surface.ROTATION_270, 61 * SAMPLE_NS)
            assertEquals(axisAt(angle, rotation = Surface.ROTATION_270), first, "$angle°: right from the first sample")
        }
    }

    @Test
    fun `survives odd samples`() {
        assertEquals(0, Steering().update(floatArrayOf(0f, 0f, 0f)))
        val steering = Steering()
        steering.update(held(20.0), time = SAMPLE_NS)
        // The clock does not go back, but a repeated or older time should not break it.
        for (time in listOf(SAMPLE_NS, 0)) assertTrue(abs(steering.update(held(-20.0), time = time)) <= AXIS_MAX)
    }

    @Test
    fun `the sensitivity changes how much is full lock`() {
        for ((sensitivity, full) in listOf(50 to 90.0, 100 to 45.0, 200 to 22.5, 300 to 15.0)) {
            val steering = { angle: Double -> Steering(sensitivity).update(held(angle)) }
            assertTrue(steering(full) >= AXIS_MAX - 100, "$sensitivity%: ${steering(full)}")
            assertTrue(steering(full * 0.9) < AXIS_MAX * 0.93, "$sensitivity%")
            assertEquals(0, steering(2.9), "$sensitivity%: almost level")
        }
    }

    private companion object {
        const val G = 9.81
        const val SAMPLE_NS = 16_000_000L
    }
}
