package io.github.egcgap04.wifipad.app

import android.view.Surface
import kotlin.test.Test
import kotlin.test.assertEquals

class ScreenAxesTest {
    @Test
    fun `follows the rotation of the screen`() {
        // At ROTATION_90 the top of the phone (its Y axis) points left, and its right side (X) points up.
        val expected = mapOf(
            Surface.ROTATION_0 to (1f to 2f),
            Surface.ROTATION_90 to (-2f to 1f),
            Surface.ROTATION_180 to (-1f to -2f),
            Surface.ROTATION_270 to (2f to -1f),
        )
        for ((rotation, axes) in expected) {
            val screen = ScreenAxes(1f, 2f, rotation)
            assertEquals(axes, screen.x to screen.y, "rotation $rotation")
        }
    }
}
