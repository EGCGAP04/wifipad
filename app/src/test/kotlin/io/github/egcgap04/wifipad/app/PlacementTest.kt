package io.github.egcgap04.wifipad.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class PlacementTest {
    @Test
    fun `reads what it writes`() {
        for (placement in listOf(Placement(0.17f, 0.5f, 120), Placement(0f, 1f, 70), Placement(1f / 3, 1e-5f, 200))) {
            assertEquals(placement, Placement.parse(placement.format()))
        }
    }

    @Test
    fun `the saved format does not change`() {
        assertEquals("0.25 0.5 120", Placement(0.25f, 0.5f, 120).format())
        assertEquals(Placement(0.25f, 0.5f, 120), Placement.parse("0.25 0.5 120"))
        assertEquals(
            listOf("LEFT_STICK", "RIGHT_STICK", "DPAD", "FACE_BUTTONS", "LB", "RB", "LT", "RT", "BACK", "GUIDE", "START"),
            Piece.entries.map { it.name },
        )
    }

    @Test
    fun `rejects damaged text`() {
        for (text in listOf("", " ", "0.5 0.5", "0.5 0.5 100 1", "0.5 0.5 100 ", "a 0.5 100", "0.5 b 100", "0.5 0.5 c", "0.5 0.5 100.5", "0,5 0,5 100")) {
            assertNull(Placement.parse(text), text)
        }
    }

    @Test
    fun `rejects values out of range`() {
        for (text in listOf("-0.1 0.5 100", "0.5 1.1 100", "NaN 0.5 100", "0.5 Infinity 100", "0.5 0.5 69", "0.5 0.5 201", "0.5 0.5 -100")) {
            assertNull(Placement.parse(text), text)
        }
        assertFailsWith<IllegalArgumentException> { Placement(Float.NaN, 0.5f, 100) }
        assertFailsWith<IllegalArgumentException> { Placement(0.5f, 0.5f, 0) }
    }
}
