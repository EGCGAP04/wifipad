package io.github.egcgap04.wifipad.app

import io.github.egcgap04.wifipad.protocol.GamepadState
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A round control on screen, in pixels. A touch within [hitRadius] of the center grabs it: a bit
 * more than what is drawn, because fingers are not precise.
 */
sealed class Control(val x: Float, val y: Float, val radius: Float) {
    val hitRadius get() = radius * HIT_SCALE

    fun distanceTo(px: Float, py: Float) = hypot(px - x, py - y)

    fun hits(px: Float, py: Float) = distanceTo(px, py) <= hitRadius

    private companion object {
        const val HIT_SCALE = 1.3f
    }
}

/** A stick; [click] is the button it presses when pushed in (`L3` or `R3`). */
class Stick(x: Float, y: Float, radius: Float, val click: Int) : Control(x, y, radius) {
    /**
     * The axis value for a finger at [px] on the X axis (or [py] on Y), with the offset from the
     * center clamped to the unit circle. Up is negative, as on screen and in the protocol.
     */
    fun axisX(px: Float, py: Float) = axis(px - x, py - y)

    fun axisY(px: Float, py: Float) = axis(py - y, px - x)

    private fun axis(along: Float, across: Float): Int {
        val length = hypot(along, across)
        val scale = if (length > radius) length else radius
        // Truncate: rounding could push a diagonal just outside the circle (23170² · 2 > 32767²).
        return (along / scale * GamepadState.AXIS_MAX).toInt()
    }
}

/**
 * A D-pad. Unlike a button, it follows the finger: the direction comes from the angle to the center,
 * so sliding the finger changes it without lifting.
 */
class DPad(x: Float, y: Float, radius: Float) : Control(x, y, radius) {
    /**
     * The D-pad bits for a finger at ([px], [py]): one of 8 sectors of 45°, where diagonals press
     * two directions, or none within [DEAD_ZONE] of the center. Opposite directions never come
     * together.
     */
    fun directionsAt(px: Float, py: Float): Int {
        val dx = px - x
        val dy = py - y
        if (hypot(dx, dy) < radius * DEAD_ZONE) return 0
        // Screen Y grows downwards: flip it so the angle goes counterclockwise from the right.
        val sector = (atan2(-dy, dx) / (PI / 4)).roundToInt()
        return SECTORS[sector.mod(SECTORS.size)]
    }

    companion object {
        /** The size of the dead zone, as a fraction of the radius. */
        const val DEAD_ZONE = 0.25f

        private val SECTORS = intArrayOf(
            GamepadState.DPAD_RIGHT,
            GamepadState.DPAD_RIGHT or GamepadState.DPAD_UP,
            GamepadState.DPAD_UP,
            GamepadState.DPAD_UP or GamepadState.DPAD_LEFT,
            GamepadState.DPAD_LEFT,
            GamepadState.DPAD_LEFT or GamepadState.DPAD_DOWN,
            GamepadState.DPAD_DOWN,
            GamepadState.DPAD_DOWN or GamepadState.DPAD_RIGHT,
        )
    }
}

/** A button that sets [button] (a `GamepadState` bit) while pressed. */
class Button(x: Float, y: Float, radius: Float, val button: Int, val label: String) :
    Control(x, y, radius)

/**
 * A trigger: the screen does not measure pressure, so it is either released (0) or fully pressed
 * (`TRIGGER_MAX`).
 */
class Trigger(x: Float, y: Float, radius: Float, val isLeft: Boolean, val label: String) :
    Control(x, y, radius)

/** A rectangle on screen, in pixels. */
class Area(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    /** How far ([x], [y]) is from the area; 0 inside it. */
    fun distanceTo(x: Float, y: Float) = hypot(x - x.coerceIn(left, right), y - y.coerceIn(top, bottom))
}

/** A [Piece] on screen: its center, how far it is drawn from there, in pixels, and its controls. */
class PlacedPiece(val x: Float, val y: Float, val reach: Float, val controls: List<Control>)

/**
 * Where each control goes on a screen of [width] × [height] pixels. The pieces in [placements] go where
 * the user put them, and the others in their original place.
 *
 * Every control is drawn inside the screen. [fits] tells if a piece is also clear of the others, of the
 * [center] and of the [editButton]: it always is in the original layout, and [LayoutEditor] only
 * accepts changes that keep it so. But a layout made on a screen with another shape may break it.
 */
class GamepadLayout(val width: Float, val height: Float, placements: Map<Piece, Placement> = emptyMap()) {
    // Sizes depend on `unit`, the side of the square that fits in each half of the screen, and
    // positions on the screen size. It also works in portrait, just smaller.
    private val unit = min(width / 2, height)

    private val pieces: Map<Piece, PlacedPiece> = Piece.entries.associateWith { piece ->
        val placement = placements[piece]
        val size = unit * (placement?.percent ?: 100) / 100
        // Even at MAX_PERCENT every piece is smaller than the screen, so these ranges are never empty.
        val reach = size * piece.reach
        val x = (width * (placement?.x ?: piece.x)).coerceIn(reach, width - reach)
        val y = (height * (placement?.y ?: piece.y)).coerceIn(reach, height - reach)
        val controls = when (piece) {
            Piece.LEFT_STICK -> listOf(Stick(x, y, reach, GamepadState.L3))
            Piece.RIGHT_STICK -> listOf(Stick(x, y, reach, GamepadState.R3))
            Piece.DPAD -> listOf(DPad(x, y, reach))
            Piece.FACE_BUTTONS -> faceButtons(x, y, size)
            Piece.LB -> listOf(Button(x, y, reach, GamepadState.LB, "LB"))
            Piece.RB -> listOf(Button(x, y, reach, GamepadState.RB, "RB"))
            Piece.LT -> listOf(Trigger(x, y, reach, isLeft = true, "LT"))
            Piece.RT -> listOf(Trigger(x, y, reach, isLeft = false, "RT"))
            Piece.BACK -> listOf(Button(x, y, reach, GamepadState.BACK, "⧉"))
            Piece.GUIDE -> listOf(Button(x, y, reach, GamepadState.GUIDE, "⌂"))
            Piece.START -> listOf(Button(x, y, reach, GamepadState.START, "≡"))
        }
        PlacedPiece(x, y, reach, controls)
    }

    val leftStick = get(Piece.LEFT_STICK).controls.single() as Stick
    val rightStick = get(Piece.RIGHT_STICK).controls.single() as Stick
    val dpad = get(Piece.DPAD).controls.single() as DPad
    val controls: List<Control> = pieces.values.flatMap { it.controls }
    val sticks = listOf(leftStick, rightStick)
    val buttons = controls.filterIsInstance<Button>()
    val triggers = controls.filterIsInstance<Trigger>()

    /** The space below Back, Guide and Start that controls leave free: for a notice, or for the editor. */
    val center = Area(width * 0.3f, height * 0.28f, width * 0.7f, height * 0.52f)
    val noticeTextSize = unit * 0.045f

    /** The space above Guide that controls leave free, for the button that opens the editor. */
    val editButton = Area(width * 0.46f, 0f, width * 0.54f, height * 0.13f)

    operator fun get(piece: Piece): PlacedPiece = pieces.getValue(piece)

    /** Whether [piece] is drawn clear of the other pieces, of the [center] and of the [editButton]. */
    fun fits(piece: Piece): Boolean {
        val margin = unit * MARGIN
        val others = controls - get(piece).controls.toSet()
        return get(piece).controls.all { control ->
            listOf(center, editButton).all { it.distanceTo(control.x, control.y) >= control.radius + margin } &&
                others.all { control.distanceTo(it.x, it.y) >= control.radius + it.radius + margin }
        }
    }

    /**
     * The control under a touch at ([x], [y]), if any. Where two hit areas cross, it is the one whose
     * center is the closest in proportion to its size.
     */
    fun controlAt(x: Float, y: Float): Control? =
        controls.filter { it.hits(x, y) }.minByOrNull { it.distanceTo(x, y) / it.radius }

    /** The piece of [controlAt], if any. The space between the face buttons also counts as theirs. */
    fun pieceAt(x: Float, y: Float): Piece? {
        val control = controlAt(x, y)
        if (control != null) return Piece.entries.first { control in get(it).controls }
        val faceButtons = get(Piece.FACE_BUTTONS)
        return Piece.FACE_BUTTONS.takeIf { hypot(x - faceButtons.x, y - faceButtons.y) <= faceButtons.reach }
    }

    /** Around ([x], [y]), in the Xbox positions: Y on top, A at the bottom, X on the left, B on the right. */
    private fun faceButtons(x: Float, y: Float, size: Float): List<Button> {
        val gap = size * 0.15f
        val radius = size * 0.07f
        return listOf(
            Button(x, y - gap, radius, GamepadState.Y, "Y"),
            Button(x, y + gap, radius, GamepadState.A, "A"),
            Button(x - gap, y, radius, GamepadState.X, "X"),
            Button(x + gap, y, radius, GamepadState.B, "B"),
        )
    }

    private companion object {
        /** The least space between two drawings, in units: a bit more than the width of their outlines. */
        const val MARGIN = 0.01f
    }
}
