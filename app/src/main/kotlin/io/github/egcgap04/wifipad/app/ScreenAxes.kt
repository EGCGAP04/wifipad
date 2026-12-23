package io.github.egcgap04.wifipad.app

import android.view.Surface

/**
 * Sensors measure along the axes of the phone in its natural position, and those do not rotate with the
 * screen. This turns their [x] and [y] into the axes of the screen as the user sees it: X points right
 * and Y points up. Z always points out of the screen.
 *
 * [rotation] is the one of `Display.getRotation()`.
 */
class ScreenAxes(x: Float, y: Float, rotation: Int) {
    val x = when (rotation) {
        Surface.ROTATION_90 -> -y
        Surface.ROTATION_180 -> -x
        Surface.ROTATION_270 -> y
        else -> x
    }
    val y = when (rotation) {
        Surface.ROTATION_90 -> x
        Surface.ROTATION_180 -> -y
        Surface.ROTATION_270 -> -x
        else -> y
    }
}
