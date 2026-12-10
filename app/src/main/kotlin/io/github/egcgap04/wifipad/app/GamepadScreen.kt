package io.github.egcgap04.wifipad.app

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout

/**
 * The [GamepadView] with the edit button and the editor panel on top, in the areas that
 * [GamepadLayout] keeps free for them.
 */
class GamepadScreen(context: Context, attrs: AttributeSet?) : FrameLayout(context, attrs) {
    @SuppressLint("DrawAllocation") // It only runs when the size changes or the editor opens or closes.
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec).toFloat()
        val height = MeasureSpec.getSize(heightMeasureSpec).toFloat()
        val layout = GamepadLayout(width, height)
        place(findViewById(R.id.edit), layout.editButton)
        place(findViewById(R.id.editor), layout.center)
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    @SuppressLint("RtlHardcoded") // The gamepad does not change with the text direction.
    private fun place(view: View, area: Area) {
        // Changed in place: the new values are read by super.onMeasure(), without another layout pass.
        (view.layoutParams as LayoutParams).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            leftMargin = area.left.toInt()
            topMargin = area.top.toInt()
            width = (area.right - area.left).toInt()
            height = (area.bottom - area.top).toInt()
        }
    }
}
