package io.github.egcgap04.wifipad.app

import kotlin.math.hypot

/**
 * Moves the pieces of a [GamepadLayout] with one finger. A piece only goes where it fits: if it does
 * not fit under the finger, it waits in the last place where it did.
 *
 * A finger has to travel [touchSlop] pixels to start moving a piece, so selecting it does not move it.
 */
class LayoutEditor(
    private val width: Float,
    private val height: Float,
    placements: Map<Piece, Placement>,
    private val touchSlop: Float,
) : TouchHandler {
    /** The pieces changed so far, and the ones that already were. */
    var placements = placements
        private set

    var layout = GamepadLayout(width, height, placements)
        private set

    /** The last piece touched. */
    var selected: Piece? = null
        private set

    /** The finger on [selected]; the others do nothing. */
    private var pointer: Int? = null

    /** Whether [pointer] is already moving the piece. */
    private var moving = false

    /** Where the finger went down. */
    private var downX = 0f
    private var downY = 0f

    /** How far the center of the piece was from the finger when it started [moving]. */
    private var offsetX = 0f
    private var offsetY = 0f

    override fun down(pointerId: Int, x: Float, y: Float, time: Long) {
        if (pointer != null) return
        selected = layout.pieceAt(x, y) ?: return
        pointer = pointerId
        moving = false
        downX = x
        downY = y
    }

    override fun move(pointerId: Int, x: Float, y: Float) {
        val piece = selected ?: return
        if (pointerId != pointer) return
        if (!moving) {
            if (hypot(x - downX, y - downY) < touchSlop) return
            moving = true
            offsetX = layout[piece].x - x
            offsetY = layout[piece].y - y
        }
        place(
            piece,
            Placement(
                ((x + offsetX) / width).coerceIn(0f, 1f),
                ((y + offsetY) / height).coerceIn(0f, 1f),
                placements[piece]?.percent ?: 100,
            ),
        )
    }

    override fun up(pointerId: Int) {
        if (pointerId == pointer) pointer = null
    }

    override fun cancel() {
        pointer = null
    }

    private fun place(piece: Piece, placement: Placement) {
        val changed = placements + (piece to placement)
        val layout = GamepadLayout(width, height, changed)
        if (!layout.fits(piece)) return
        placements = changed
        this.layout = layout
    }
}
