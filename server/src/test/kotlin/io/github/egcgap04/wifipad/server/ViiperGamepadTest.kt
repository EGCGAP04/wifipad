package io.github.egcgap04.wifipad.server

import io.github.egcgap04.wifipad.protocol.GamepadState
import kotlin.test.Test
import kotlin.test.assertEquals

class ViiperGamepadTest {
    private fun hex(state: GamepadState) = encodeXbox360(state).toHexString(HexFormat { bytes.byteSeparator = " " })

    @Test
    fun `encodes a state`() {
        val state = GamepadState(GamepadState.A or GamepadState.START, lx = 32767, ly = -32768, ry = 1000, lt = 255)
        assertEquals("10 10 00 00 ff 00 ff 7f ff 7f 00 00 18 fc 00 00 00 00 00 00", hex(state))
        assertEquals("00 ".repeat(20).trim(), hex(GamepadState.NEUTRAL))
    }

    @Test
    fun `opposite directions of the D-pad cancel out`() {
        val all = GamepadState.DPAD_UP or GamepadState.DPAD_DOWN or GamepadState.DPAD_LEFT or GamepadState.DPAD_RIGHT
        assertEquals(hex(GamepadState.NEUTRAL), hex(GamepadState(all)))
        assertEquals(hex(GamepadState(GamepadState.DPAD_UP)), hex(GamepadState(all xor GamepadState.DPAD_DOWN)))
    }
}
