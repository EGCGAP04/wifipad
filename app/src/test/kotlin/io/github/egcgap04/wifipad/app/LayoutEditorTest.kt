package io.github.egcgap04.wifipad.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class LayoutEditorTest {
    private val editor = editor()
    private val original = GamepadLayout(2400f, 1080f)
    private val dpad = original.dpad
    private val lb = original[Piece.LB]

    private fun editor(placements: Map<Piece, Placement> = emptyMap()) =
        LayoutEditor(GamepadLayout(2400f, 1080f, placements), touchSlop = 20f)

    private fun down(id: Int, x: Float, y: Float) = editor.down(id, x, y, time = 0)

    /** Puts a finger at [from] and slides it to [to] in small steps, as on a screen. */
    private fun drag(from: Pair<Float, Float>, to: Pair<Float, Float>) {
        down(0, from.first, from.second)
        for (i in 1..200) {
            val t = i / 200f
            editor.move(0, from.first + (to.first - from.first) * t, from.second + (to.second - from.second) * t)
        }
        editor.up(0)
    }

    private fun assertAt(x: Float, y: Float, piece: Piece, tolerance: Float = 0.01f) {
        assertEquals(x, editor.layout[piece].x, tolerance, "x of $piece")
        assertEquals(y, editor.layout[piece].y, tolerance, "y of $piece")
    }

    @Test
    fun `starts with the current layout and nothing selected`() {
        val placements = mapOf(Piece.LB to Placement(0.5f, 0.8f, 120))
        val editor = editor(placements)
        assertEquals(placements, editor.layout.placements)
        assertNull(editor.selected)
        assertEquals(1200f, editor.layout[Piece.LB].x)
    }

    @Test
    fun `a touch selects a piece without moving it`() {
        down(0, dpad.x + 50, dpad.y)
        editor.move(0, dpad.x + 50 + 19, dpad.y)
        editor.up(0)
        assertEquals(Piece.DPAD, editor.selected)
        assertTrue(editor.layout.placements.isEmpty())
    }

    @Test
    fun `a touch outside the pieces keeps the selection`() {
        down(0, dpad.x, dpad.y)
        editor.up(0)
        drag(1200f to 1000f, 1200f to 800f)
        assertEquals(Piece.DPAD, editor.selected)
        assertTrue(editor.layout.placements.isEmpty())
    }

    @Test
    fun `a piece follows the finger from where it was grabbed`() {
        down(0, dpad.x + 50, dpad.y - 30)
        // The first 20 pixels do not count.
        editor.move(0, dpad.x + 70, dpad.y - 30)
        assertAt(dpad.x, dpad.y, Piece.DPAD)
        editor.move(0, dpad.x + 170, dpad.y - 20)
        assertAt(dpad.x + 100, dpad.y + 10, Piece.DPAD)
        // Coming back close to the start moves it too.
        editor.move(0, dpad.x + 72, dpad.y - 30)
        assertAt(dpad.x + 2, dpad.y, Piece.DPAD)
        assertEquals(setOf(Piece.DPAD), editor.layout.placements.keys)
        assertEquals(100, editor.layout.placements.getValue(Piece.DPAD).percent)
    }

    @Test
    fun `moving a piece keeps its size and the other changes`() {
        val stick = Placement(0.16f, 0.5f, 110)
        val editor = editor(mapOf(Piece.LB to Placement(0.5f, 0.8f, 120), Piece.LEFT_STICK to stick))
        editor.down(0, 1200f, 864f, time = 0)
        editor.move(0, 1200f, 834f)
        editor.move(0, 1200f, 804f)
        assertEquals(834f, editor.layout[Piece.LB].y, 0.01f)
        assertEquals(120, editor.layout.placements.getValue(Piece.LB).percent)
        assertEquals(stick, editor.layout.placements[Piece.LEFT_STICK])
    }

    @Test
    fun `the face buttons move together, also from the space between them`() {
        val before = original[Piece.FACE_BUTTONS]
        down(0, before.x, before.y)
        editor.move(0, before.x, before.y + 20)
        editor.move(0, before.x + 30, before.y + 60)
        val after = editor.layout[Piece.FACE_BUTTONS]
        assertEquals(Piece.FACE_BUTTONS, editor.selected)
        for ((old, new) in before.controls zip after.controls) {
            assertEquals(old.x + 30, new.x, 0.01f)
            assertEquals(old.y + 40, new.y, 0.01f)
        }
    }

    @Test
    fun `a piece stops at the edge of the screen`() {
        drag(lb.x to lb.y, lb.x to -500f)
        assertAt(lb.x, lb.reach + 10.8f, Piece.LB)
    }

    @Test
    fun `a piece jumps over the ones in the way`() {
        // Straight down: the left stick is in the middle, and there is room for LB below it.
        drag(lb.x to lb.y, lb.x to 900f)
        // It ends where the finger is, less the 20 pixels of the touch slop.
        assertAt(lb.x, 880f, Piece.LB, tolerance = 5f)
    }

    @Test
    fun `a piece waits in the last place where it fits`() {
        val stick = original.leftStick
        drag(lb.x to lb.y, stick.x to stick.y)
        val end = editor.layout[Piece.LB]
        val gap = stick.distanceTo(end.x, end.y) - stick.radius - end.reach
        assertTrue(gap in 10.8f..14f, "right next to the stick: $gap")
        assertTrue(Piece.entries.all { editor.layout.fits(it) })
    }

    @Test
    fun `pieces never go into the reserved areas`() {
        val guide = original[Piece.GUIDE]
        drag(guide.x to guide.y, guide.x to 0f)
        assertTrue(editor.layout[Piece.GUIDE].y - guide.reach > original.editButton.bottom)
        drag(dpad.x to dpad.y, 1200f to 432f)
        assertTrue(editor.layout.fits(Piece.DPAD))
        assertTrue(editor.layout.dpad.y - dpad.radius > original.center.bottom)
    }

    @Test
    fun `a piece that already overlaps can be moved away`() {
        // As when a layout comes from a screen with another shape.
        val editor = editor(mapOf(Piece.LB to Placement(0.17f, 0.3f, 100)))
        assertTrue(!editor.layout.fits(Piece.LB))
        editor.down(0, 408f, 260f, time = 0)
        editor.move(0, 408f, 230f)
        editor.move(0, 428f, 90f)
        assertEquals(Piece.LB, editor.selected)
        assertTrue(editor.layout.fits(Piece.LB))
    }

    private fun select(piece: Piece) {
        down(0, editor.layout[piece].x, editor.layout[piece].y)
        editor.up(0)
    }

    @Test
    fun `resizes the selected piece in its place`() {
        select(Piece.DPAD)
        assertEquals(100, editor.percent)
        editor.resize(10)
        editor.resize(10)
        assertEquals(120, editor.percent)
        assertAt(dpad.x, dpad.y, Piece.DPAD)
        assertEquals(dpad.radius * 1.2f, editor.layout.dpad.radius, 0.01f)
        editor.resize(-40)
        assertEquals(80, editor.percent)
        assertAt(dpad.x, dpad.y, Piece.DPAD)
        assertEquals(setOf(Piece.DPAD), editor.layout.placements.keys)
    }

    @Test
    fun `resizes nothing until a piece is selected`() {
        assertNull(editor.percent)
        assertFalse(editor.canResize(10) || editor.canResize(-10))
        editor.resize(10)
        assertTrue(editor.layout.placements.isEmpty())
    }

    @Test
    fun `sizes stay in range`() {
        // RB has free space around once it is in the lower middle of the screen.
        val editor = editor(mapOf(Piece.RB to Placement(0.5f, 0.8f, 100)))
        editor.down(0, 1200f, 864f, time = 0)
        editor.up(0)
        repeat(20) { editor.resize(10) }
        assertEquals(Placement.MAX_PERCENT, editor.percent)
        assertFalse(editor.canResize(10))
        repeat(20) { editor.resize(-10) }
        assertEquals(Placement.MIN_PERCENT, editor.percent)
        assertFalse(editor.canResize(-10))
    }

    @Test
    fun `a piece stops growing next to another one`() {
        select(Piece.LEFT_STICK)
        while (editor.canResize(10)) editor.resize(10)
        val percent = editor.percent!! // A piece is selected.
        assertTrue(percent in 130..160, "$percent%")
        assertTrue(Piece.entries.all { editor.layout.fits(it) })
        val layout = editor.layout
        editor.resize(10)
        assertSame(layout, editor.layout)
    }

    @Test
    fun `next to the edge, a piece grows inwards and shrinks back`() {
        drag(lb.x to lb.y, lb.x to -500f)
        editor.resize(30)
        assertAt(lb.x, lb.reach * 1.3f + 10.8f, Piece.LB)
        editor.resize(-30)
        assertAt(lb.x, lb.reach + 10.8f, Piece.LB)
    }

    @Test
    fun `a piece keeps its size when it moves after growing`() {
        select(Piece.DPAD)
        editor.resize(20)
        drag(dpad.x to dpad.y, dpad.x + 100 to dpad.y)
        assertEquals(120, editor.percent)
        assertAt(dpad.x + 80, dpad.y, Piece.DPAD, tolerance = 5f)
    }

    @Test
    fun `reset goes back to the original layout`() {
        val editor = editor(mapOf(Piece.LB to Placement(0.5f, 0.8f, 120)))
        editor.down(0, dpad.x, dpad.y, time = 0)
        editor.resize(10)
        editor.reset()
        assertTrue(editor.layout.placements.isEmpty())
        assertNull(editor.selected)
        for (piece in Piece.entries) assertEquals(original[piece].x, editor.layout[piece].x)
        // The finger that was on the D-pad does not move it anymore.
        editor.move(0, dpad.x + 30, dpad.y)
        editor.move(0, dpad.x + 60, dpad.y)
        assertTrue(editor.layout.placements.isEmpty())
    }

    @Test
    fun `only one finger moves pieces at a time`() {
        val layout = editor.layout
        down(0, dpad.x, dpad.y)
        down(1, lb.x, lb.y)
        editor.move(1, lb.x + 200, lb.y)
        assertEquals(Piece.DPAD, editor.selected)
        assertSame(layout, editor.layout)
        // The second finger does not take over when the first one goes up.
        editor.up(0)
        editor.move(1, lb.x + 300, lb.y)
        assertSame(layout, editor.layout)
        editor.up(1)
        down(1, lb.x, lb.y)
        assertEquals(Piece.LB, editor.selected)
    }

    @Test
    fun `cancel releases the piece where it is`() {
        down(0, dpad.x, dpad.y)
        editor.move(0, dpad.x + 20, dpad.y)
        editor.move(0, dpad.x + 60, dpad.y)
        editor.cancel()
        editor.move(0, dpad.x + 90, dpad.y)
        assertAt(dpad.x + 40, dpad.y, Piece.DPAD)
    }
}
