package com.velora.camera

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.media.MediaActionSound
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Toast
import com.velora.camera.camera.CameraEngine
import com.velora.camera.sensor.HorizonController
import com.velora.camera.settings.CameraPreferences
import com.velora.camera.ui.CameraUiScreen

class MainActivity : Activity(), CameraEngine.Listener, CameraUiScreen.Callbacks {
    private lateinit var preferences: CameraPreferences
    private lateinit var screen: CameraUiScreen
    private lateinit var camera: CameraEngine
    private lateinit var horizon: HorizonController
    private var frontCamera = false
    private var mediaSound: MediaActionSound? = null
    private val permissionRequest = 120

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.BLACK
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            )

        preferences = CameraPreferences(this)
        screen = CameraUiScreen(this, preferences, this)
        setContentView(screen.view())
        camera = CameraEngine(this, screen.textureView, this)
        horizon = HorizonController(this) { degrees -> if (preferences.horizon) runOnUiThread { screen.updateRoll(degrees) } }
        if (preferences.shutterSound) {
            mediaSound = MediaActionSound().also { it.load(MediaActionSound.SHUTTER_CLICK) }
        }
        ensurePermissionsAndStart()
    }

    override fun onResume() {
        super.onResume()
        if (::horizon.isInitialized) horizon.start()
        if (::camera.isInitialized && hasPermissions()) camera.start(frontCamera)
    }

    override fun onPause() {
        if (::horizon.isInitialized) horizon.stop()
        if (::camera.isInitialized) camera.close()
        super.onPause()
    }

    private fun ensurePermissionsAndStart() {
        val missing = ArrayList<String>()
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.CAMERA)
        }
        if (Build.VERSION.SDK_INT <= 28 && checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            missing.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), permissionRequest)
    }

    private fun hasPermissions(): Boolean {
        val cameraGranted = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val storageGranted = Build.VERSION.SDK_INT > 28 || checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        return cameraGranted && storageGranted
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == permissionRequest) {
            if (hasPermissions()) camera.start(frontCamera)
            else Toast.makeText(this, "Izin kamera dan penyimpanan diperlukan untuk mengambil foto.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onTakePhoto() {
        if (preferences.shutterSound) {
            if (mediaSound == null) mediaSound = MediaActionSound().also { it.load(MediaActionSound.SHUTTER_CLICK) }
            mediaSound?.play(MediaActionSound.SHUTTER_CLICK)
        }
        camera.takePhoto()
    }

    override fun onStartVideo() {
        camera.startVideoRecording()
    }

    override fun onStopVideo() {
        camera.stopVideoRecording()
    }

    override fun onSwitchCamera() {
        if (camera.isRecordingVideo()) {
            Toast.makeText(this, "Hentikan video sebelum mengganti kamera", Toast.LENGTH_SHORT).show()
            return
        }
        frontCamera = !frontCamera
        screen.setFrontCamera(frontCamera)
        camera.switchCamera(frontCamera)
    }

    override fun onZoom(value: Float) {
        camera.setZoom(value)
    }

    override fun onFlash(value: Int) {
        camera.setFlash(value)
    }

    override fun onExposure(value: Int) {
        camera.setExposureCompensation(value)
    }

    override fun onFocus(x: Float, y: Float, width: Int, height: Int) {
        camera.focusAt(x, y, width, height)
    }

    override fun onCameraReady(maxZoom: Float, minExposure: Int, maxExposure: Int) {
        runOnUiThread { screen.setCameraCapabilities(maxZoom, minExposure, maxExposure) }
    }

    override fun onPhotoSaved(uri: String?) {
        runOnUiThread { if (uri != null) screen.showPhotoSaved() else screen.showMessage("Foto gagal disimpan") }
    }

    override fun onVideoSaved(uri: String?) {
        runOnUiThread { if (uri != null) screen.showVideoSaved() else screen.showMessage("Video gagal disimpan") }
    }

    override fun onVideoRecordingChanged(recording: Boolean) {
        runOnUiThread { screen.setRecording(recording) }
    }

    override fun onCameraError(message: String) {
        runOnUiThread { screen.setRecording(false); screen.showMessage(message) }
    }

    override fun onFocusChanged(x: Float, y: Float, success: Boolean) {}

    override fun onDestroy() {
        try { mediaSound?.release() } catch (_: Exception) {}
        super.onDestroy()
    }
}
