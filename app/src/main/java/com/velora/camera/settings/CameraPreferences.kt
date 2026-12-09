package com.velora.camera.settings

import android.content.Context

class CameraPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("velora_camera_settings", Context.MODE_PRIVATE)

    var grid: String
        get() = prefs.getString("grid", "THIRDS") ?: "THIRDS"
        set(value) { prefs.edit().putString("grid", value).apply() }

    var horizon: Boolean
        get() = prefs.getBoolean("horizon", true)
        set(value) { prefs.edit().putBoolean("horizon", value).apply() }

    var haptics: Boolean
        get() = prefs.getBoolean("haptics", true)
        set(value) { prefs.edit().putBoolean("haptics", value).apply() }

    var shutterSound: Boolean
        get() = prefs.getBoolean("shutter_sound", false)
        set(value) { prefs.edit().putBoolean("shutter_sound", value).apply() }

    var mirrorFront: Boolean
        get() = prefs.getBoolean("mirror_front", true)
        set(value) { prefs.edit().putBoolean("mirror_front", value).apply() }

    var lastMode: String
        get() = prefs.getString("last_mode", "PHOTO") ?: "PHOTO"
        set(value) { prefs.edit().putString("last_mode", value).apply() }

    fun reset() {
        prefs.edit().clear().apply()
    }
}
