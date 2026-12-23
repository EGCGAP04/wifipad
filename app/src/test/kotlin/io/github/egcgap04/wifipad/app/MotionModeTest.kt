package io.github.egcgap04.wifipad.app

import kotlin.test.Test
import kotlin.test.assertEquals

class MotionModeTest {
    @Test
    fun `the saved names do not change`() {
        assertEquals(listOf("OFF", "STEER", "AIM"), MotionMode.entries.map { it.name })
    }
}
