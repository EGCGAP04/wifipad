package io.github.egcgap04.wifipad.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import io.github.egcgap04.wifipad.protocol.GamepadState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Draws the controls and turns touches into a [GamepadState] or, while [isEditing], into changes to the
 * layout. The logic lives in [GamepadLayout], [TouchTracker] and [LayoutEditor]; this class only draws
 * and forwards `MotionEvent`s.
 */
class GamepadView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) :
    View(context, attrs) {

    private val mutableState = MutableStateFlow(GamepadState.NEUTRAL)

    /** The current state, updated on every touch or movement of the phone that changes it. */
    val state: StateFlow<GamepadState> = mutableState.asStateFlow()

    private var tracker: TouchTracker? = null

    /** Moves the controls; null while not editing. To use it from outside the view, call [edit]. */
    var editor: LayoutEditor? = null
        private set

    /** Called after every touch or [edit] that may have changed the [editor]. */
    var onEditorChange: () -> Unit = {}

    /** The layout on screen; null until the view has a size. */
    private val layout: GamepadLayout? get() = editor?.layout ?: tracker?.layout

    /** The pieces that the user changed; see [GamepadLayout]. While editing, with the changes so far. */
    var placements: Map<Piece, Placement> = emptyMap()
        get() = editor?.layout?.placements ?: field
        set(value) {
            field = value
            layOutControls(width, height)
        }

    /** While editing, touches move the controls and [state] stays neutral. Stopping discards the changes. */
    var isEditing = false
        set(value) {
            field = value
            editor = null
            layOutControls(width, height)
        }

    /**
     * A message in the middle of the screen, where it does not cover the controls; null for none. It is
     * hidden while editing.
     */
    var notice: CharSequence? = null
        set(value) {
            field = value
            layOutNotice()
            invalidate()
        }

    private val background = context.getColor(R.color.gamepad_background)
    private val density = resources.displayMetrics.density
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * density
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    private val noticeText = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = NOTICE_COLOR }

    /** The outline of the D-pad cross and the lines of [notice], built once instead of on every frame. */
    private val dpadOutline = Path()
    private var noticeLines: StaticLayout? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = layOutControls(w, h)

    private fun layOutControls(w: Int, h: Int) {
        if (w == 0 || h == 0) return
        val layout = GamepadLayout(w.toFloat(), h.toFloat(), placements)
        // Fingers on the old layout do not match the new one: start over.
        if (isEditing) editor = LayoutEditor(layout, ViewConfiguration.get(context).scaledTouchSlop.toFloat())
        tracker = TouchTracker(layout)
        layOutNotice()
        update()
    }

    /** Makes a [change] with the [editor], if editing. */
    fun edit(change: LayoutEditor.() -> Unit) {
        editor?.change()
        update()
    }

    /** Moves the left stick to [axis] on X, unless a finger holds it. Does nothing while editing. */
    fun steer(axis: Int) {
        if (isEditing) return
        tracker?.steering = axis
        publish()
    }

    /** Adds [axes], as (x, y), to what the fingers do with the right stick. Does nothing while editing. */
    fun aim(axes: Pair<Int, Int>) {
        if (isEditing) return
        tracker?.aim = axes
        publish()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val handler: TouchHandler = editor ?: tracker ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = event.actionIndex
                handler.down(event.getPointerId(i), event.getX(i), event.getY(i), event.eventTime)
                if (event.actionMasked == MotionEvent.ACTION_DOWN) performClick()
            }
            // A move event carries every pointer, not just the one that moved.
            MotionEvent.ACTION_MOVE -> for (i in 0 until event.pointerCount) {
                handler.move(event.getPointerId(i), event.getX(i), event.getY(i))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
                handler.up(event.getPointerId(event.actionIndex))
            MotionEvent.ACTION_CANCEL -> handler.cancel()
        }
        if (isEditing) update() else publish()
        return true
    }

    // Touches are not clicks, but accessibility services expect performClick() on ACTION_DOWN.
    override fun performClick(): Boolean = super.performClick()

    /** After a change in the [layout]. */
    private fun update() {
        layout?.let { buildCross(it.dpad) }
        publish()
        invalidate()
        if (isEditing) onEditorChange()
    }

    private fun publish() {
        val new = tracker?.state ?: GamepadState.NEUTRAL
        val old = mutableState.value
        if (new != old) {
            // Respects the system touch feedback setting, and needs no VIBRATE permission.
            if (new.hasNewPress(old)) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            mutableState.value = new
            invalidate()
        }
    }

    private fun layOutNotice() {
        val layout = layout
        val notice = notice
        noticeLines = if (layout == null || notice == null) {
            null
        } else {
            noticeText.textSize = layout.noticeTextSize
            val width = (layout.center.right - layout.center.left).toInt()
            StaticLayout.Builder.obtain(notice, 0, notice.length, noticeText, width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .build()
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(background)
        val layout = layout ?: return
        val state = mutableState.value
        editor?.selected?.let { piece ->
            fill.color = SELECTED_COLOR
            canvas.drawCircle(layout[piece].x, layout[piece].y, layout[piece].reach, fill)
        }
        drawStick(canvas, layout.leftStick, state.lx, state.ly, state.isPressed(GamepadState.L3))
        drawStick(canvas, layout.rightStick, state.rx, state.ry, state.isPressed(GamepadState.R3))
        drawDPad(canvas, layout.dpad, state)
        for (button in layout.buttons) {
            drawRound(canvas, button, button.label, colorOf(button.button), state.isPressed(button.button))
        }
        for (trigger in layout.triggers) {
            val pressed = (if (trigger.isLeft) state.lt else state.rt) > 0
            drawRound(canvas, trigger, trigger.label, NEUTRAL_COLOR, pressed)
        }
        if (!isEditing) noticeLines?.let { drawNotice(canvas, layout.center, it) }
    }

    /** Centered in its area. */
    private fun drawNotice(canvas: Canvas, area: Area, lines: StaticLayout) {
        canvas.save()
        canvas.translate(area.left, (area.top + area.bottom - lines.height) / 2)
        lines.draw(canvas)
        canvas.restore()
    }

    private fun drawStick(canvas: Canvas, stick: Stick, axisX: Int, axisY: Int, clicked: Boolean) {
        if (clicked) {
            fill.color = CLICKED_STICK_COLOR
            canvas.drawCircle(stick.x, stick.y, stick.radius, fill)
        }
        outline.color = NEUTRAL_COLOR
        canvas.drawCircle(stick.x, stick.y, stick.radius, outline)
        // The knob center travels within the base circle, like the axes within the unit circle.
        val knobX = stick.x + axisX.toFloat() / GamepadState.AXIS_MAX * stick.radius
        val knobY = stick.y + axisY.toFloat() / GamepadState.AXIS_MAX * stick.radius
        fill.color = NEUTRAL_COLOR
        canvas.drawCircle(knobX, knobY, stick.radius * 0.4f, fill)
    }

    /**
     * A plus sign that fits in the D-pad circle: each arm is [ARM_WIDTH] of the radius wide and
     * reaches [ARM_LENGTH] of it from the center.
     */
    private fun buildCross(dpad: DPad) {
        val a = dpad.radius * ARM_WIDTH / 2
        val l = dpad.radius * ARM_LENGTH
        dpadOutline.reset()
        // (x, y) pairs, clockwise from the top left corner of the up arm.
        val corners = floatArrayOf(
            -a, -l, a, -l, a, -a, // up
            l, -a, l, a, a, a, // right
            a, l, -a, l, -a, a, // down
            -l, a, -l, -a, -a, -a, // left
        )
        dpadOutline.moveTo(dpad.x + corners[0], dpad.y + corners[1])
        for (i in 2 until corners.size step 2) {
            dpadOutline.lineTo(dpad.x + corners[i], dpad.y + corners[i + 1])
        }
        dpadOutline.close()
    }

    private fun drawDPad(canvas: Canvas, dpad: DPad, state: GamepadState) {
        val a = dpad.radius * ARM_WIDTH / 2
        val l = dpad.radius * ARM_LENGTH
        val x = dpad.x
        val y = dpad.y
        fill.color = NEUTRAL_COLOR
        if (state.isPressed(GamepadState.DPAD_UP)) canvas.drawRect(x - a, y - l, x + a, y - a, fill)
        if (state.isPressed(GamepadState.DPAD_DOWN)) canvas.drawRect(x - a, y + a, x + a, y + l, fill)
        if (state.isPressed(GamepadState.DPAD_LEFT)) canvas.drawRect(x - l, y - a, x - a, y + a, fill)
        if (state.isPressed(GamepadState.DPAD_RIGHT)) canvas.drawRect(x + a, y - a, x + l, y + a, fill)
        outline.color = NEUTRAL_COLOR
        canvas.drawPath(dpadOutline, outline)
    }

    /** A button or a trigger: a circle with a label, filled while pressed. */
    private fun drawRound(canvas: Canvas, control: Control, label: String, color: Int, pressed: Boolean) {
        if (pressed) {
            fill.color = color
            canvas.drawCircle(control.x, control.y, control.radius, fill)
        }
        outline.color = color
        canvas.drawCircle(control.x, control.y, control.radius, outline)

        text.color = if (pressed) background else color
        // Two letters (LB, RT...) need a smaller font to fit.
        text.textSize = control.radius * if (label.length > 1) 0.75f else 1f
        // drawText takes the baseline: shift it so the text is centered vertically.
        val baseline = control.y - (text.ascent() + text.descent()) / 2
        canvas.drawText(label, control.x, baseline, text)
    }

    private companion object {
        val NEUTRAL_COLOR = Color.rgb(0x9e, 0x9e, 0x9e)
        val CLICKED_STICK_COLOR = Color.argb(0x60, 0x9e, 0x9e, 0x9e)
        val SELECTED_COLOR = Color.argb(0x50, 0x80, 0xcb, 0xc4)
        val NOTICE_COLOR = Color.rgb(0xff, 0xb7, 0x4d)

        // The corner of an arm is at (ARM_LENGTH, ARM_WIDTH / 2): √(0.95² + 0.3²) < 1, inside the circle.
        const val ARM_WIDTH = 0.6f
        const val ARM_LENGTH = 0.95f

        // Xbox colors.
        fun colorOf(button: Int) = when (button) {
            GamepadState.A -> Color.rgb(0x4c, 0xaf, 0x50)
            GamepadState.B -> Color.rgb(0xf4, 0x43, 0x36)
            GamepadState.X -> Color.rgb(0x21, 0x96, 0xf3)
            GamepadState.Y -> Color.rgb(0xff, 0xc1, 0x07)
            else -> NEUTRAL_COLOR
        }
    }
}
