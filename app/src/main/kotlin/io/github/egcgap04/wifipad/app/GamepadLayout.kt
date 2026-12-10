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

/**
 * Where each control goes on a screen of [width] × [height] pixels. The pieces in [placements] go where
 * the user put them, and the others in their original place.
 *
 * Every control is drawn inside the screen. [fits] tells if a piece is also clear of the others and of
 * the [center]: it always is in the original layout, and the editor only accepts changes that keep it
 * so. But a layout made on a screen with another shape may break it.
 */
class GamepadLayout(val width: Float, val height: Float, placements: Map<Piece, Placement> = emptyMap()) {
    // Sizes depend on `unit`, the side of the square that fits in each half of the screen, and
    // positions on the screen size. It also works in portrait, just smaller.
    private val unit = min(width / 2, height)

    private val pieces: Map<Piece, List<Control>> = Piece.entries.associateWith { piece ->
        val placement = placements[piece]
        val size = unit * (placement?.percent ?: 100) / 100
        // Even at MAX_PERCENT every piece is smaller than the screen, so these ranges are never empty.
        val radius = size * piece.reach
        val x = (width * (placement?.x ?: piece.x)).coerceIn(radius, width - radius)
        val y = (height * (placement?.y ?: piece.y)).coerceIn(radius, height - radius)
        when (piece) {
            Piece.LEFT_STICK -> listOf(Stick(x, y, radius, GamepadState.L3))
            Piece.RIGHT_STICK -> listOf(Stick(x, y, radius, GamepadState.R3))
            Piece.DPAD -> listOf(DPad(x, y, radius))
            Piece.FACE_BUTTONS -> faceButtons(x, y, size)
            Piece.LB -> listOf(Button(x, y, radius, GamepadState.LB, "LB"))
            Piece.RB -> listOf(Button(x, y, radius, GamepadState.RB, "RB"))
            Piece.LT -> listOf(Trigger(x, y, radius, isLeft = true, "LT"))
            Piece.RT -> listOf(Trigger(x, y, radius, isLeft = false, "RT"))
            Piece.BACK -> listOf(Button(x, y, radius, GamepadState.BACK, "⧉"))
            Piece.GUIDE -> listOf(Button(x, y, radius, GamepadState.GUIDE, "⌂"))
            Piece.START -> listOf(Button(x, y, radius, GamepadState.START, "≡"))
        }
    }

    val leftStick = controlsOf(Piece.LEFT_STICK).single() as Stick
    val rightStick = controlsOf(Piece.RIGHT_STICK).single() as Stick
    val dpad = controlsOf(Piece.DPAD).single() as DPad
    val controls: List<Control> = pieces.values.flatten()
    val sticks = listOf(leftStick, rightStick)
    val buttons = controls.filterIsInstance<Button>()
    val triggers = controls.filterIsInstance<Trigger>()

    /** The space below Back, Guide and Start that controls leave free, to write a notice. */
    val center = Area(width * 0.3f, height * 0.28f, width * 0.7f, height * 0.52f)
    val noticeTextSize = unit * 0.045f

    /** The controls of [piece]. */
    fun controlsOf(piece: Piece): List<Control> = pieces.getValue(piece)

    /** Whether [piece] is drawn clear of the other pieces and of the [center]. */
    fun fits(piece: Piece): Boolean {
        val margin = unit * MARGIN
        val others = pieces.filterKeys { it != piece }.values.flatten()
        return controlsOf(piece).all { control ->
            center.distanceTo(control.x, control.y) >= control.radius + margin &&
                others.all { control.distanceTo(it.x, it.y) >= control.radius + it.radius + margin }
        }
    }

    /**
     * The control under a touch at ([x], [y]), if any. Where two hit areas cross, it is the one whose
     * center is the closest in proportion to its size.
     */
    fun controlAt(x: Float, y: Float): Control? =
        controls.filter { it.hits(x, y) }.minByOrNull { it.distanceTo(x, y) / it.radius }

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
