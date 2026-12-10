package io.github.egcgap04.wifipad.app

import kotlin.math.hypot

/**
 * Moves the pieces of a [GamepadLayout] with one finger, and resizes the last one touched. A piece only
 * goes where it fits: if it does not fit under the finger, it waits in the last place where it did.
 *
 * A finger has to travel [touchSlop] pixels to start moving a piece, so selecting it does not move it.
 */
class LayoutEditor(layout: GamepadLayout, private val touchSlop: Float) : TouchHandler {
    /** With the changes so far. */
    var layout = layout
        private set

    /** The last piece touched. */
    var selected: Piece? = null
        private set

    /** The size of [selected], as a percentage of the original; null if there is none. */
    val percent: Int? get() = selected?.let { placementOf(it).percent }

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
        val placement = placementOf(piece).copy(
            x = ((x + offsetX) / layout.width).coerceIn(0f, 1f),
            y = ((y + offsetY) / layout.height).coerceIn(0f, 1f),
        )
        layout = layoutWith(piece, placement) ?: return
    }

    override fun up(pointerId: Int) {
        if (pointerId == pointer) pointer = null
    }

    override fun cancel() {
        pointer = null
    }

    /** Whether [selected] fits with its size changed by [delta], as a percentage of the original. */
    fun canResize(delta: Int): Boolean = resized(delta) != null

    /** Changes the size of [selected] by [delta], if it fits. Next to the edge of the screen, it grows inwards. */
    fun resize(delta: Int) {
        layout = resized(delta) ?: return
    }

    private fun resized(delta: Int): GamepadLayout? {
        val piece = selected ?: return null
        val placement = placementOf(piece)
        val percent = placement.percent + delta
        if (percent !in Placement.MIN_PERCENT..Placement.MAX_PERCENT) return null
        return layoutWith(piece, placement.copy(percent = percent))
    }

    /** Back to the original layout. */
    fun reset() {
        layout = GamepadLayout(layout.width, layout.height)
        selected = null
        pointer = null
    }

    private fun placementOf(piece: Piece) =
        layout.placements[piece] ?: Placement(piece.x, piece.y, percent = 100)

    /** The current layout with [piece] at [placement], or null if it does not fit there. */
    private fun layoutWith(piece: Piece, placement: Placement): GamepadLayout? =
        GamepadLayout(layout.width, layout.height, layout.placements + (piece to placement))
            .takeIf { it.fits(piece) }
}
