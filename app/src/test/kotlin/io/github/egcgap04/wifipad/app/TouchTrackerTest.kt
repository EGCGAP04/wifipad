package io.github.egcgap04.wifipad.app

import io.github.egcgap04.wifipad.protocol.GamepadState
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TouchTrackerTest {
    private val layout = GamepadLayout(2400f, 1080f)
    private val tracker = TouchTracker(layout)
    private val left = layout.leftStick
    private val right = layout.rightStick
    private fun button(bit: Int) = layout.buttons.single { it.button == bit }
    private val a = button(GamepadState.A)
    private val b = button(GamepadState.B)
    private val start = button(GamepadState.START)
    private val dpad = layout.dpad
    private val lt = layout.triggers.single { it.isLeft }
    private val rt = layout.triggers.single { !it.isLeft }

    /** Touches are a second apart unless a test says otherwise, so they are never double taps. */
    private var time = 0L

    private fun TouchTracker.down(id: Int, x: Float, y: Float) = down(id, x, y, time.also { time += 1000 })

    private fun TouchTracker.down(id: Int, control: Control) = down(id, control.x, control.y)

    /** A short tap on [stick] at [time]. */
    private fun tap(stick: Stick, time: Long) {
        tracker.down(9, stick.x, stick.y, time)
        tracker.up(9)
    }

    @Test
    fun `starts neutral`() {
        assertEquals(GamepadState.NEUTRAL, tracker.state)
    }

    @Test
    fun `each finger presses its own button`() {
        tracker.down(0, a)
        assertEquals(GamepadState.A, tracker.state.buttons)
        tracker.down(1, b)
        tracker.down(2, start)
        assertEquals(GamepadState.A or GamepadState.B or GamepadState.START, tracker.state.buttons)
        tracker.up(0)
        assertEquals(GamepadState.B or GamepadState.START, tracker.state.buttons)
        tracker.up(2)
        tracker.up(1)
        assertEquals(GamepadState.NEUTRAL, tracker.state)
    }

    @Test
    fun `a button stays pressed until its finger goes up`() {
        tracker.down(0, a)
        tracker.move(0, 0f, 0f)
        tracker.move(0, b.x, b.y)
        assertEquals(GamepadState.A, tracker.state.buttons, "sliding off or onto another button")
        tracker.up(0)
        assertEquals(0, tracker.state.buttons)
    }

    @Test
    fun `two fingers on the same button`() {
        tracker.down(0, a)
        tracker.down(1, a)
        tracker.up(0)
        assertEquals(GamepadState.A, tracker.state.buttons)
        tracker.up(1)
        assertEquals(0, tracker.state.buttons)
    }

    @Test
    fun `touches outside the controls are ignored`() {
        tracker.down(0, 0f, 0f)
        tracker.move(0, a.x, a.y)
        tracker.up(0)
        tracker.down(0, a)
        tracker.up(5)
        assertEquals(GamepadState(buttons = GamepadState.A), tracker.state)
    }

    @Test
    fun `the left stick follows its finger and centers when it goes up`() {
        tracker.down(0, left.x + left.radius / 2, left.y)
        assertEquals(GamepadState.AXIS_MAX / 2, tracker.state.lx)
        tracker.move(0, left.x, left.y - left.radius * 2)
        assertEquals(0, tracker.state.lx)
        assertEquals(-GamepadState.AXIS_MAX, tracker.state.ly, "clamped, up is negative")
        tracker.move(0, 0f, left.y)
        assertEquals(-GamepadState.AXIS_MAX, tracker.state.lx, "keeps following outside the stick")
        tracker.up(0)
        assertEquals(GamepadState.NEUTRAL, tracker.state)
    }

    @Test
    fun `the right stick moves the right axes`() {
        tracker.down(0, right.x, right.y + right.radius)
        tracker.move(0, right.x - right.radius / 2, right.y)
        assertEquals(GamepadState(rx = -GamepadState.AXIS_MAX / 2), tracker.state)
        tracker.up(0)
        assertEquals(GamepadState.NEUTRAL, tracker.state)
    }

    @Test
    fun `both sticks and a button at the same time`() {
        tracker.down(0, left.x + left.radius, left.y)
        tracker.down(1, right.x, right.y - right.radius)
        tracker.down(2, a)
        assertEquals(
            GamepadState(buttons = GamepadState.A, lx = GamepadState.AXIS_MAX, ry = -GamepadState.AXIS_MAX),
            tracker.state,
        )
        tracker.move(0, left.x - left.radius, left.y)
        tracker.up(1)
        tracker.up(2)
        assertEquals(GamepadState(lx = -GamepadState.AXIS_MAX), tracker.state)
    }

    @Test
    fun `only one finger holds each stick`() {
        tracker.down(0, left.x + left.radius, left.y)
        tracker.down(1, left.x - left.radius, left.y)
        tracker.move(1, left.x, left.y + left.radius)
        assertEquals(GamepadState(lx = GamepadState.AXIS_MAX), tracker.state)
        tracker.up(1)
        assertEquals(GamepadState(lx = GamepadState.AXIS_MAX), tracker.state, "the second finger never held it")
    }

    @Test
    fun `a double tap pushes the stick in while the finger stays down`() {
        tap(left, 0)
        tracker.down(0, left.x, left.y, TouchTracker.DOUBLE_TAP_MS)
        assertEquals(GamepadState(buttons = GamepadState.L3), tracker.state)
        tracker.move(0, left.x + left.radius, left.y)
        assertEquals(GamepadState(buttons = GamepadState.L3, lx = GamepadState.AXIS_MAX), tracker.state, "still moves")
        tracker.up(0)
        assertEquals(GamepadState.NEUTRAL, tracker.state)
    }

    @Test
    fun `a double tap on the right stick presses R3`() {
        tap(right, 1000)
        tracker.down(0, right.x, right.y, 1100)
        tracker.down(1, a)
        assertEquals(GamepadState(buttons = GamepadState.R3 or GamepadState.A), tracker.state)
    }

    @Test
    fun `touches too far apart are not a double tap`() {
        tap(left, 0)
        tracker.down(0, left.x, left.y, TouchTracker.DOUBLE_TAP_MS + 1)
        assertEquals(GamepadState.NEUTRAL, tracker.state)
    }

    @Test
    fun `grabbing the stick again right after moving it is not a double tap`() {
        // Held for two seconds, then grabbed again 50 ms after letting go.
        tracker.down(0, left.x, left.y, 0)
        tracker.move(0, left.x - left.radius, left.y)
        tracker.up(0)
        tracker.down(0, left.x + left.radius, left.y, 2050)
        assertEquals(GamepadState(lx = GamepadState.AXIS_MAX), tracker.state)
    }

    @Test
    fun `taps on different sticks are not a double tap`() {
        tap(left, 0)
        tracker.down(0, right.x, right.y, 100)
        assertEquals(GamepadState.NEUTRAL, tracker.state)
    }

    @Test
    fun `a third quick tap does not push the stick in again`() {
        tap(left, 0)
        tap(left, 100)
        tracker.down(0, left.x, left.y, 200)
        assertEquals(GamepadState.NEUTRAL, tracker.state)
    }

    @Test
    fun `the D-pad follows its finger`() {
        tracker.down(0, dpad.x, dpad.y - dpad.radius / 2)
        assertEquals(GamepadState.DPAD_UP, tracker.state.buttons)
        tracker.move(0, dpad.x + dpad.radius, dpad.y - dpad.radius)
        assertEquals(GamepadState.DPAD_UP or GamepadState.DPAD_RIGHT, tracker.state.buttons, "slides to a diagonal")
        tracker.move(0, dpad.x + dpad.radius * 3, dpad.y)
        assertEquals(GamepadState.DPAD_RIGHT, tracker.state.buttons, "keeps following outside the D-pad")
        tracker.move(0, dpad.x, dpad.y)
        assertEquals(0, tracker.state.buttons, "back to the center")
        tracker.move(0, dpad.x, dpad.y + dpad.radius)
        tracker.up(0)
        assertEquals(GamepadState.NEUTRAL, tracker.state)
    }

    @Test
    fun `only one finger holds the D-pad`() {
        tracker.down(0, dpad.x - dpad.radius / 2, dpad.y)
        tracker.down(1, dpad.x + dpad.radius / 2, dpad.y)
        tracker.move(1, dpad.x, dpad.y + dpad.radius)
        assertEquals(GamepadState.DPAD_LEFT, tracker.state.buttons)
        tracker.up(1)
        assertEquals(GamepadState.DPAD_LEFT, tracker.state.buttons, "the second finger never held it")
    }

    @Test
    fun `D-pad, sticks and buttons at the same time`() {
        tracker.down(0, dpad.x, dpad.y + dpad.radius / 2)
        tracker.down(1, a)
        tracker.down(2, left.x + left.radius, left.y)
        tracker.move(0, dpad.x - dpad.radius / 2, dpad.y)
        assertEquals(
            GamepadState(buttons = GamepadState.DPAD_LEFT or GamepadState.A, lx = GamepadState.AXIS_MAX),
            tracker.state,
        )
        tracker.up(1)
        tracker.up(0)
        assertEquals(GamepadState(lx = GamepadState.AXIS_MAX), tracker.state)
    }

    @Test
    fun `triggers are fully pressed or released`() {
        tracker.down(0, lt)
        assertEquals(GamepadState(lt = GamepadState.TRIGGER_MAX), tracker.state)
        tracker.down(1, rt)
        tracker.move(1, 0f, 0f)
        assertEquals(GamepadState(lt = GamepadState.TRIGGER_MAX, rt = GamepadState.TRIGGER_MAX), tracker.state)
        tracker.up(0)
        assertEquals(GamepadState(rt = GamepadState.TRIGGER_MAX), tracker.state)
        tracker.up(1)
        assertEquals(GamepadState.NEUTRAL, tracker.state)
    }

    @Test
    fun `bumpers and the middle buttons`() {
        val pressed = listOf(GamepadState.LB, GamepadState.RB, GamepadState.BACK, GamepadState.GUIDE, GamepadState.START)
        for ((id, bit) in pressed.withIndex()) tracker.down(id, button(bit))
        assertEquals(pressed.reduce(Int::or), tracker.state.buttons)
        for (id in pressed.indices) tracker.up(id)
        assertEquals(GamepadState.NEUTRAL, tracker.state)
    }

    @Test
    fun `a trigger and a bumper with both sticks`() {
        tracker.down(0, rt)
        tracker.down(1, button(GamepadState.LB))
        tracker.down(2, left.x, left.y - left.radius)
        tracker.down(3, right)
        tracker.move(3, right.x + right.radius * 2, right.y)
        assertEquals(
            GamepadState(
                buttons = GamepadState.LB,
                ly = -GamepadState.AXIS_MAX,
                rx = GamepadState.AXIS_MAX,
                rt = GamepadState.TRIGGER_MAX,
            ),
            tracker.state,
        )
    }

    @Test
    fun `cancel releases everything`() {
        tracker.down(0, left.x + left.radius, left.y)
        tracker.down(1, a)
        tracker.down(2, dpad)
        tracker.move(2, dpad.x, dpad.y - dpad.radius)
        tracker.down(3, lt)
        tracker.cancel()
        assertEquals(GamepadState.NEUTRAL, tracker.state)
        tracker.move(0, left.x, left.y + left.radius)
        assertEquals(GamepadState.NEUTRAL, tracker.state, "fingers from before the cancel are forgotten")
    }

    @Test
    fun `cancel forgets the first tap`() {
        tap(left, 0)
        tracker.cancel()
        tracker.down(0, left.x, left.y, 100)
        assertEquals(GamepadState.NEUTRAL, tracker.state)
    }

    @Test
    fun `steering moves the left stick only`() {
        tracker.steering = 12345
        assertEquals(GamepadState(lx = 12345), tracker.state)
        tracker.down(0, a)
        tracker.down(1, right.x + right.radius * 1.1f, right.y)
        assertEquals(GamepadState(buttons = GamepadState.A, lx = 12345, rx = GamepadState.AXIS_MAX), tracker.state)
        tracker.steering = 0
        assertEquals(0, tracker.state.lx)
    }

    @Test
    fun `a finger on the left stick wins over steering`() {
        tracker.steering = 12345
        tracker.down(0, left)
        assertEquals(0 to 0, tracker.state.lx to tracker.state.ly, "also in the center")
        tracker.move(0, left.x, left.y - left.radius)
        tracker.steering = -20000
        assertEquals(0 to -GamepadState.AXIS_MAX, tracker.state.lx to tracker.state.ly)
        tracker.up(0)
        assertEquals(GamepadState(lx = -20000), tracker.state)
    }

    @Test
    fun `cancelling the touches does not stop steering`() {
        tracker.steering = 12345
        tracker.down(0, left)
        tracker.cancel()
        assertEquals(GamepadState(lx = 12345), tracker.state)
    }

    @Test
    fun `aiming moves the right stick only`() {
        tracker.aim = 1000 to -2000
        tracker.down(0, left)
        tracker.down(1, a)
        assertEquals(GamepadState(buttons = GamepadState.A, rx = 1000, ry = -2000), tracker.state)
        tracker.aim = 0 to 0
        assertEquals(GamepadState(buttons = GamepadState.A), tracker.state)
    }

    @Test
    fun `aiming adds to the finger on the right stick`() {
        tracker.down(0, right)
        tracker.move(0, right.x + right.radius / 2, right.y)
        val finger = tracker.state.rx
        tracker.aim = 5000 to -3000
        assertEquals(finger + 5000 to -3000, tracker.state.rx to tracker.state.ry)
        tracker.aim = -finger to 0
        assertEquals(0 to 0, tracker.state.rx to tracker.state.ry, "one can undo the other")
        tracker.up(0)
        assertEquals(-finger to 0, tracker.state.rx to tracker.state.ry)
    }

    @Test
    fun `aiming and the finger together stay in the circle`() {
        tracker.down(0, right)
        tracker.move(0, right.x + right.radius * 2, right.y)
        val max = GamepadState.AXIS_MAX
        for (aim in listOf(10 to 0, 0 to 5000, max to 0, 0 to max, 23169 to -23169)) {
            tracker.aim = aim
            val (x, y) = tracker.state.rx.toDouble() to tracker.state.ry.toDouble()
            assertTrue(hypot(x, y) <= GamepadState.AXIS_MAX, "$aim: $x, $y")
            assertTrue(hypot(x, y) > GamepadState.AXIS_MAX - 3, "$aim: $x, $y")
        }
    }
}
