package io.github.egcgap04.wifipad.app

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** The gamepad screen: sends the state while it is in the foreground. */
class GamepadActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var sender: UdpSender
    private var sending: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = GamepadView(this)
        // Only while the view is on screen: the screen can turn off again once the gamepad is left.
        view.keepScreenOn = true
        setContentView(view)
        val settings = ConnectionStore(this).load()
        sender = UdpSender(settings.host, settings.port, view.state)
    }

    override fun onResume() {
        super.onResume()
        val previous = sending
        sending = scope.launch {
            // Let the previous sender finish its neutral packet, so it does not arrive after ours.
            previous?.join()
            sender.run()
        }
    }

    override fun onPause() {
        // The sender sends a neutral state when cancelled.
        sending?.cancel()
        super.onPause()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    /** Immersive fullscreen: the bars come back for a moment with a swipe from the edge. */
    private fun hideSystemBars() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.apply {
                // Also the keyboard: if it was still opening on the previous screen, it can end up over the gamepad.
                hide(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }
}
