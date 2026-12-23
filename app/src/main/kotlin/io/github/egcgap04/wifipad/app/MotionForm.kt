package io.github.egcgap04.wifipad.app

import android.app.Activity
import android.hardware.SensorManager
import android.os.Build
import android.view.View
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView

/** The part of the connect screen, in [activity], that sets what moving the phone does. Saves every change. */
class MotionForm(private val activity: Activity) {
    private val store = MotionStore(activity)
    private val group: RadioGroup = activity.findViewById(R.id.motion)
    private val sensitivityText: TextView = activity.findViewById(R.id.sensitivity_text)
    private val sensitivityBar: SeekBar = activity.findViewById(R.id.sensitivity)
    private val buttons = mapOf(
        MotionMode.OFF to R.id.motion_off,
        MotionMode.STEER to R.id.motion_steer,
        MotionMode.AIM to R.id.motion_aim,
    ).mapValues { (_, id) -> activity.findViewById<RadioButton>(id) }

    init {
        val sensors = activity.getSystemService(SensorManager::class.java)
        for ((mode, button) in buttons) {
            if (mode == MotionMode.OFF || mode.sensorOf(sensors) != null) continue
            button.isEnabled = false
            button.text = activity.getString(R.string.motion_no_sensor, button.text)
        }
        // The saved mode may need a sensor that is not there: backups can come from another phone.
        val saved = store.mode.takeIf { buttons.getValue(it).isEnabled } ?: MotionMode.OFF
        sensitivityText.labelFor = R.id.sensitivity
        sensitivityBar.min = MotionStore.MIN_SENSITIVITY / SENSITIVITY_STEP
        sensitivityBar.max = MotionStore.MAX_SENSITIVITY / SENSITIVITY_STEP
        group.check(buttons.getValue(saved).id)
        showSensitivity(saved)

        group.setOnCheckedChangeListener { _, _ ->
            store.mode = selected
            showSensitivity(selected)
        }
        sensitivityBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                // Also called when the bar moves because the mode changed.
                if (!fromUser) return
                store.setSensitivity(selected, progress * SENSITIVITY_STEP)
                showSensitivity(selected)
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        })
    }

    private val selected get() = buttons.entries.first { it.value.id == group.checkedRadioButtonId }.key

    /** Each mode has its own sensitivity; without one, there is nothing to set. */
    private fun showSensitivity(mode: MotionMode) {
        val visibility = if (mode == MotionMode.OFF) View.GONE else View.VISIBLE
        sensitivityText.visibility = visibility
        sensitivityBar.visibility = visibility
        if (mode == MotionMode.OFF) return
        val percent = store.sensitivityOf(mode)
        sensitivityBar.progress = percent / SENSITIVITY_STEP
        sensitivityText.text = activity.getString(R.string.sensitivity, percent)
        // Otherwise, screen readers say how far along the bar it is, which is another percentage.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            sensitivityBar.stateDescription = activity.getString(R.string.size, percent)
        }
    }

    private companion object {
        /** How much the sensitivity changes with each step of the bar, as a percentage of the original. */
        const val SENSITIVITY_STEP = 10
    }
}
