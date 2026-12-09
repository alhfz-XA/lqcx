package com.velora.camera.ui

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.ArrayAdapter
import android.widget.Switch
import android.widget.TextView
import com.velora.camera.settings.CameraPreferences

class SettingsSheet(
    private val activity: Activity,
    private val prefs: CameraPreferences,
    private val onChanged: () -> Unit
) {
    fun show() {
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(12))
        }
        val scroll = ScrollView(activity)
        scroll.addView(body)
        addSection(body, "VIEWFINDER")
        addSpinner(body, "Composition grid", arrayOf("Off", "Rule of thirds · 3×3", "4×4", "Golden ratio · Phi", "Diagonal cross"),
            when (prefs.grid) { "OFF" -> 0; "FOUR" -> 2; "PHI" -> 3; "DIAGONAL" -> 4; else -> 1 }) { position ->
            prefs.grid = when (position) { 0 -> "OFF"; 2 -> "FOUR"; 3 -> "PHI"; 4 -> "DIAGONAL"; else -> "THIRDS" }
            onChanged()
        }
        addToggle(body, "Horizon level", "Accelerometer guide on the viewfinder", prefs.horizon) {
            prefs.horizon = it
            onChanged()
        }
        addSection(body, "CAPTURE")
        addToggle(body, "Haptic feedback", "Short tactile confirmation for controls", prefs.haptics) {
            prefs.haptics = it
            onChanged()
        }
        addToggle(body, "Shutter sound", "Use the system camera click sound", prefs.shutterSound) {
            prefs.shutterSound = it
            onChanged()
        }
        addToggle(body, "Mirror front preview preference", "Remember the selfie preview preference", prefs.mirrorFront) {
            prefs.mirrorFront = it
            onChanged()
        }
        addSection(body, "ABOUT THIS BUILD")
        body.addView(TextView(activity).apply {
            text = "JPEG photo capture, Camera2 autofocus, digital zoom, exposure compensation, and silent 1080p-class video are enabled where the camera reports support. Multi-frame HDR, RAW/DNG, temporal denoise, and gyro EIS are not represented as active controls in this build."
            setTextColor(Color.rgb(91, 105, 124))
            textSize = 12f
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(0, dp(4), 0, dp(10))
        })
        var currentDialog: AlertDialog? = null
        val reset = GlassButton(activity, "RESET PREFERENCES", 12f)
        reset.setTextColor(Color.rgb(56, 72, 92))
        reset.setOnClickListener {
            AlertDialog.Builder(activity)
                .setMessage("Reset all camera preferences to their defaults?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Reset") { _, _ -> currentDialog?.dismiss(); prefs.reset(); onChanged(); show() }
                .show()
        }
        body.addView(reset, LinearLayout.LayoutParams(-1, dp(44)))

        val dialog = AlertDialog.Builder(activity)
            .setTitle("Camera settings")
            .setView(scroll)
            .setPositiveButton("Done", null)
            .create()
        currentDialog = dialog
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(LiquidGlassDrawable(dp(24).toFloat(), 244, 250))
            dialog.window?.setLayout((activity.resources.displayMetrics.widthPixels * .92f).toInt(),
                (activity.resources.displayMetrics.heightPixels * .78f).toInt())
        }
        dialog.show()
        dialog.window?.setBackgroundDrawable(LiquidGlassDrawable(dp(24).toFloat(), 244, 250))
        dialog.window?.setLayout((activity.resources.displayMetrics.widthPixels * .92f).toInt(),
            (activity.resources.displayMetrics.heightPixels * .78f).toInt())
    }

    private fun addSection(parent: LinearLayout, title: String) {
        parent.addView(TextView(activity).apply {
            text = title
            textSize = 10f
            letterSpacing = .18f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Color.rgb(95, 118, 148))
            setPadding(0, dp(15), 0, dp(7))
        })
    }

    private fun addSpinner(parent: LinearLayout, title: String, values: Array<String>, selected: Int, callback: (Int) -> Unit) {
        val box = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(5), 0, dp(5)) }
        box.addView(TextView(activity).apply {
            text = title
            textSize = 14f
            setTextColor(Color.rgb(34, 47, 65))
        })
        val spinner = Spinner(activity)
        spinner.adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, values)
        spinner.setSelection(selected)
        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parentView: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parentView: android.widget.AdapterView<*>?, view: android.view.View?, position: Int, id: Long) {
                callback(position)
            }
        }
        box.addView(spinner)
        parent.addView(box)
    }

    private fun addToggle(parent: LinearLayout, title: String, summary: String, initial: Boolean, callback: (Boolean) -> Unit) {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val labels = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        labels.addView(TextView(activity).apply {
            text = title
            textSize = 14f
            setTextColor(Color.rgb(34, 47, 65))
        })
        labels.addView(TextView(activity).apply {
            text = summary
            textSize = 11f
            setTextColor(Color.rgb(108, 120, 137))
        })
        row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        val toggle = Switch(activity).apply {
            isChecked = initial
            setOnCheckedChangeListener { _, checked -> callback(checked) }
        }
        row.addView(toggle)
        parent.addView(row)
    }

    private fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density + .5f).toInt()
}
