package io.github.egcgap04.wifipad.app

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * The gamepad screen: sends the state while it is in the foreground, and tells if the PC is not
 * getting it. It is also where the controls are moved; meanwhile, it keeps sending a neutral state.
 */
class GamepadActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var sender: UdpSender
    private var sending: Job? = null

    private lateinit var gamepad: GamepadView
    private lateinit var motion: MotionReader
    private lateinit var editButton: View
    private lateinit var editorPanel: View

    /** What the back gesture does while editing, since Android 13; lazy because older versions lack the class. */
    @get:SuppressLint("NewApi")
    private val stopEditing by lazy {
        OnBackInvokedCallback { setEditing(false) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_gamepad)
        val layoutStore = LayoutStore(this)
        gamepad = findViewById(R.id.gamepad)
        gamepad.placements = layoutStore.load()
        editorPanel = findViewById(R.id.editor)
        editButton = findViewById(R.id.edit)
        editButton.setOnClickListener { setEditing(true) }
        gamepad.onEditorChange = ::updateEditorPanel
        findViewById<View>(R.id.smaller).setOnClickListener { gamepad.edit { resize(-SIZE_STEP) } }
        findViewById<View>(R.id.bigger).setOnClickListener { gamepad.edit { resize(SIZE_STEP) } }
        findViewById<View>(R.id.reset).setOnClickListener { gamepad.edit { reset() } }
        findViewById<View>(R.id.cancel).setOnClickListener { setEditing(false) }
        findViewById<View>(R.id.done).setOnClickListener {
            val placements = gamepad.placements
            layoutStore.save(placements)
            setEditing(false)
            gamepad.placements = placements
        }
        motion = MotionReader(this, MotionStore(this).load(), gamepad)
        val settings = ConnectionStore(this).load()
        sender = UdpSender(settings.host, settings.port, gamepad.state)
        scope.launch {
            sender.problem.collect { problem ->
                val notice = when (problem) {
                    null -> null
                    ConnectionProblem.NO_ANSWER -> getString(R.string.notice_no_answer)
                    ConnectionProblem.BUSY -> getString(R.string.notice_busy)
                }
                runOnUiThread { gamepad.notice = notice }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val previous = sending
        sending = scope.launch {
            // Let the previous sender finish its neutral packet, so it does not arrive after ours.
            previous?.join()
            sender.run()
        }
        motion.start()
    }

    override fun onPause() {
        motion.stop()
        // The sender sends a neutral state when cancelled.
        sending?.cancel()
        super.onPause()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    /** Opens or closes the editor. Closing it discards the changes. */
    private fun setEditing(editing: Boolean) {
        if (editing == gamepad.isEditing) return
        gamepad.isEditing = editing
        // It stays visible, so it is clear why no control can go there.
        editButton.isEnabled = !editing
        editButton.alpha = if (editing) 0.4f else 1f
        editorPanel.visibility = if (editing) View.VISIBLE else View.GONE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (editing) {
                onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, stopEditing)
            } else {
                onBackInvokedDispatcher.unregisterOnBackInvokedCallback(stopEditing)
            }
        }
    }

    private fun updateEditorPanel() {
        val editor = gamepad.editor ?: return
        val percent = editor.percent
        findViewById<View>(R.id.hint).visibility = if (percent == null) View.VISIBLE else View.GONE
        findViewById<View>(R.id.size_row).visibility = if (percent == null) View.GONE else View.VISIBLE
        if (percent != null) {
            val view = findViewById<TextView>(R.id.size)
            val text = getString(R.string.size, percent)
            // Screen readers announce every change, and this also runs while a control moves.
            if (view.text.toString() != text) view.text = text
        }
        findViewById<View>(R.id.smaller).isEnabled = editor.canResize(-SIZE_STEP)
        findViewById<View>(R.id.bigger).isEnabled = editor.canResize(SIZE_STEP)
        findViewById<View>(R.id.reset).isEnabled = editor.layout.placements.isNotEmpty()
    }

    /** Only called before Android 13; since then, see [stopEditing]. */
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (gamepad.isEditing) setEditing(false) else super.onBackPressed()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    /** Immersive fullscreen: the bars come back for a moment with a swipe from the edge. */
    @Suppress("DEPRECATION")
    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false) // Always so since Android 15, but not before.
            window.insetsController?.apply {
                // Also the keyboard: if it was still opening on the previous screen, it can end up over the gamepad.
                hide(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    private companion object {
        /** How much each tap changes the size of a control, as a percentage of the original. */
        const val SIZE_STEP = 10
    }
}
