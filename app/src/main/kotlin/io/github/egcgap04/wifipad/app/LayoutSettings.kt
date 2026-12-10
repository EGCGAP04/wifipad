package io.github.egcgap04.wifipad.app

import android.content.Context

/**
 * A control, or a group of them, that moves and grows as one. [x] and [y] are its original center, as
 * a fraction of the screen, and [reach] is how far it is drawn from there, in `GamepadLayout` units.
 *
 * As on an Xbox gamepad, the left stick sits above the D-pad and the right stick below the face
 * buttons. The triggers go in the top corners with the bumpers next to them, and Back, Guide and
 * Start in the middle, smaller and apart from each other, so they are not pressed by accident.
 *
 * [LayoutStore] saves the names: renaming one loses its saved place.
 */
enum class Piece(val x: Float, val y: Float, val reach: Float) {
    LEFT_STICK(0.17f, 0.5f, 0.19f),
    RIGHT_STICK(0.66f, 0.78f, 0.19f),
    DPAD(0.34f, 0.78f, 0.14f),

    /** A, B, X and Y: they are too close to each other to grow separately. */
    FACE_BUTTONS(0.83f, 0.5f, 0.22f),
    LB(0.2f, 0.12f, 0.07f),
    RB(0.8f, 0.12f, 0.07f),
    LT(0.07f, 0.12f, 0.07f),
    RT(0.93f, 0.12f, 0.07f),
    BACK(0.42f, 0.2f, 0.05f),
    GUIDE(0.5f, 0.2f, 0.05f),
    START(0.58f, 0.2f, 0.05f),
}

/**
 * Where the user put a [Piece]: its center, as a fraction of the screen, and its size, as a percentage
 * of the original. It does not depend on the resolution.
 */
data class Placement(val x: Float, val y: Float, val percent: Int) {
    init {
        require(isValid(x, y, percent)) { "Invalid placement: $x, $y, $percent%" }
    }

    /** The text that [parse] reads. */
    fun format() = "$x $y $percent"

    companion object {
        const val MIN_PERCENT = 70
        const val MAX_PERCENT = 200

        /** Returns the placement in [text], or null if it is not a valid one. */
        fun parse(text: String): Placement? {
            val parts = text.split(' ')
            if (parts.size != 3) return null
            val x = parts[0].toFloatOrNull() ?: return null
            val y = parts[1].toFloatOrNull() ?: return null
            val percent = parts[2].toIntOrNull() ?: return null
            return if (isValid(x, y, percent)) Placement(x, y, percent) else null
        }

        private fun isValid(x: Float, y: Float, percent: Int) =
            x in 0f..1f && y in 0f..1f && percent in MIN_PERCENT..MAX_PERCENT
    }
}

/**
 * Keeps the pieces that the user changed in [SharedPreferences][android.content.SharedPreferences],
 * one entry per [Piece]. The ones without a valid entry stay as in the original layout.
 */
class LayoutStore(context: Context) {
    private val prefs = context.getSharedPreferences("layout", Context.MODE_PRIVATE)

    fun load(): Map<Piece, Placement> = buildMap {
        for (piece in Piece.entries) {
            prefs.getString(piece.name, null)?.let(Placement::parse)?.let { put(piece, it) }
        }
    }

    fun save(placements: Map<Piece, Placement>) {
        val editor = prefs.edit().clear()
        for ((piece, placement) in placements) editor.putString(piece.name, placement.format())
        editor.apply()
    }
}
