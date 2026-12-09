package com.velora.camera.ui

import android.app.Activity
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.provider.MediaStore
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.velora.camera.camera.CameraEngine
import com.velora.camera.settings.CameraPreferences

class CameraUiScreen(
    private val activity: Activity,
    private val preferences: CameraPreferences,
    private val callbacks: Callbacks
) : ViewfinderOverlay.Listener {

    interface Callbacks {
        fun onTakePhoto()
        fun onStartVideo()
        fun onStopVideo()
        fun onSwitchCamera()
        fun onZoom(value: Float)
        fun onFlash(value: Int)
        fun onExposure(value: Int)
        fun onFocus(x: Float, y: Float, width: Int, height: Int)
    }

    val textureView = TextureView(activity)
    private val root = FrameLayout(activity)
    private val overlay = ViewfinderOverlay(activity)
    private lateinit var flashButton: TextView
    private lateinit var gridButton: TextView
    private lateinit var quickPanel: LinearLayout
    private lateinit var shutter: ShutterButton
    private lateinit var photoMode: TextView
    private lateinit var videoMode: TextView
    private var selectedMode = "PHOTO"
    private var frontFacing = false
    private var recording = false
    private var videoStartPending = false
    private var flash = CameraEngine.FLASH_OFF
    private var zoom = 1f
    private var maxSupportedZoom = 8f
    private var minExposure = 0
    private var maxExposure = 0

    init {
        build()
    }

    fun view(): View = root

    private fun build() {
        root.setBackgroundColor(Color.BLACK)
        root.addView(textureView, FrameLayout.LayoutParams(-1, -1))
        overlay.gridMode = preferences.grid
        overlay.showHorizon = preferences.horizon
        overlay.listener = this
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        addTopControls()
        addBottomControls()
    }

    private fun addTopControls() {
        val top = GlassButton(activity, "⌄", 25f)
        top.background = LiquidGlassDrawable(dp(28).toFloat(), 52, 180)
        val topParams = FrameLayout.LayoutParams(dp(56), dp(56), Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        topParams.topMargin = dp(26)
        root.addView(top, topParams)
        top.setOnClickListener { quickPanel.visibility = if (quickPanel.visibility == View.VISIBLE) View.GONE else View.VISIBLE }

        quickPanel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = LiquidGlassDrawable(dp(24).toFloat(), 46, 150)
            visibility = View.GONE
        }
        val rowOne = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val rowTwo = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        flashButton = makeSmallButton(flashLabel())
        flashButton.setOnClickListener { cycleFlash() }
        gridButton = makeSmallButton(gridLabel())
        gridButton.setOnClickListener { cycleGrid() }
        rowOne.addView(flashButton, weightParams())
        rowOne.addView(gridButton, weightParams())
        val pro = makeSmallButton("PRO")
        pro.setOnClickListener { showExposureControl() }
        val settings = makeSmallButton("SETTINGS")
        settings.setOnClickListener { SettingsSheet(activity, preferences) { refreshSettings() }.show() }
        rowTwo.addView(pro, weightParams())
        rowTwo.addView(settings, weightParams())
        quickPanel.addView(rowOne)
        quickPanel.addView(rowTwo)
        val params = FrameLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        params.leftMargin = dp(18)
        params.rightMargin = dp(18)
        params.topMargin = dp(82)
        root.addView(quickPanel, params)
    }

    private fun addBottomControls() {
        val bottom = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(18))
        }
        val zoomPanel = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = LiquidGlassDrawable(dp(24).toFloat(), 30, 125)
        }
        val one = makeZoomButton("1×")
        val two = makeZoomButton("2×")
        one.setOnClickListener { setZoom(1f) }
        two.setOnClickListener { setZoom(2f) }
        zoomPanel.addView(one, LinearLayout.LayoutParams(dp(64), dp(40)))
        zoomPanel.addView(two, LinearLayout.LayoutParams(dp(64), dp(40)))
        val zoomRow = FrameLayout(activity).apply { addView(zoomPanel, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)) }
        bottom.addView(zoomRow, LinearLayout.LayoutParams(-1, dp(52)))

        val actionRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val gallery = GlassButton(activity, "▧\nGALLERY", 12f)
        gallery.setOnClickListener {
            try { activity.startActivity(Intent(Intent.ACTION_VIEW, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)) }
            catch (_: Exception) { Toast.makeText(activity, "Galeri tidak tersedia", Toast.LENGTH_SHORT).show() }
        }
        val swap = GlassButton(activity, "↻\nFLIP", 12f)
        swap.setOnClickListener { callbacks.onSwitchCamera() }
        shutter = ShutterButton(activity)
        shutter.setOnClickListener { onShutterPressed() }
        val left = LinearLayout.LayoutParams(0, dp(72), 1f)
        val center = LinearLayout.LayoutParams(dp(92), dp(92))
        val right = LinearLayout.LayoutParams(0, dp(72), 1f)
        actionRow.addView(gallery, left)
        actionRow.addView(shutter, center)
        actionRow.addView(swap, right)
        bottom.addView(actionRow, LinearLayout.LayoutParams(-1, dp(100)))

        val modePanel = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(4), dp(4), dp(4))
            background = LiquidGlassDrawable(dp(22).toFloat(), 44, 145)
        }
        photoMode = makeModeButton("PHOTO")
        videoMode = makeModeButton("VIDEO")
        photoMode.setOnClickListener { setMode("PHOTO") }
        videoMode.setOnClickListener { setMode("VIDEO") }
        modePanel.addView(photoMode, LinearLayout.LayoutParams(dp(104), dp(38)))
        modePanel.addView(videoMode, LinearLayout.LayoutParams(dp(104), dp(38)))
        bottom.addView(modePanel, LinearLayout.LayoutParams(-2, dp(48)))

        val params = FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM)
        params.bottomMargin = dp(3)
        root.addView(bottom, params)
        refreshMode()
    }

    private fun onShutterPressed() {
        if (preferences.haptics) shutter.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
        if (selectedMode == "PHOTO") {
            callbacks.onTakePhoto()
        } else {
            if (recording) callbacks.onStopVideo()
            else if (!videoStartPending) {
                videoStartPending = true
                callbacks.onStartVideo()
            }
        }
    }

    fun setCameraCapabilities(maxZoom: Float, minEv: Int, maxEv: Int) {
        minExposure = minEv
        maxExposure = maxEv
        maxSupportedZoom = maxZoom.coerceAtLeast(1f)
        if (maxZoom < 2f) Toast.makeText(activity, "Zoom optik 2× tidak tersedia; zoom digital dibatasi perangkat", Toast.LENGTH_SHORT).show()
    }

    fun showPhotoSaved() {
        Toast.makeText(activity, "Foto disimpan ke DCIM/VeloraCamera", Toast.LENGTH_SHORT).show()
    }

    fun showVideoSaved() {
        Toast.makeText(activity, "Video disimpan ke DCIM/VeloraCamera", Toast.LENGTH_SHORT).show()
    }

    fun setRecording(value: Boolean) {
        recording = value
        videoStartPending = false
        shutter.setRecording(value)
        videoMode.text = if (value) "RECORDING" else "VIDEO"
    }

    fun showMessage(message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
    }

    fun updateRoll(degrees: Float) {
        overlay.setRoll(degrees)
    }

    fun setFrontCamera(front: Boolean) {
        frontFacing = front
        textureView.scaleX = if (frontFacing && preferences.mirrorFront) -1f else 1f
    }

    private fun cycleFlash() {
        flash = (flash + 1) % 4
        flashButton.text = flashLabel()
        callbacks.onFlash(flash)
    }

    private fun flashLabel(): String = when (flash) {
        CameraEngine.FLASH_AUTO -> "FLASH AUTO"
        CameraEngine.FLASH_ON -> "FLASH ON"
        CameraEngine.FLASH_TORCH -> "TORCH"
        else -> "FLASH OFF"
    }

    private fun cycleGrid() {
        preferences.grid = when (preferences.grid) {
            "OFF" -> "THIRDS"
            "THIRDS" -> "FOUR"
            "FOUR" -> "PHI"
            "PHI" -> "DIAGONAL"
            else -> "OFF"
        }
        refreshSettings()
    }

    private fun gridLabel(): String = "GRID " + when (preferences.grid) {
        "THIRDS" -> "3×3"
        "FOUR" -> "4×4"
        "PHI" -> "PHI"
        "DIAGONAL" -> "DIAG"
        else -> "OFF"
    }

    private fun refreshSettings() {
        overlay.gridMode = preferences.grid
        overlay.showHorizon = preferences.horizon
        setFrontCamera(frontFacing)
        gridButton.text = gridLabel()
    }

    private fun setZoom(value: Float) {
        zoom = value
        callbacks.onZoom(zoom)
    }

    private fun setMode(mode: String) {
        if (recording && mode != "VIDEO") {
            Toast.makeText(activity, "Hentikan rekaman sebelum mengganti mode", Toast.LENGTH_SHORT).show()
            return
        }
        selectedMode = mode
        preferences.lastMode = mode
        refreshMode()
    }

    private fun refreshMode() {
        val inactive = Color.argb(155, 225, 235, 248)
        photoMode.setTextColor(if (selectedMode == "PHOTO") Color.rgb(20, 29, 42) else inactive)
        photoMode.background = if (selectedMode == "PHOTO") LiquidGlassDrawable(dp(18).toFloat(), 205, 230) else LiquidGlassDrawable(dp(18).toFloat(), 14, 70)
        videoMode.setTextColor(if (selectedMode == "VIDEO") Color.rgb(20, 29, 42) else inactive)
        videoMode.background = if (selectedMode == "VIDEO") LiquidGlassDrawable(dp(18).toFloat(), 205, 230) else LiquidGlassDrawable(dp(18).toFloat(), 14, 70)
    }

    private fun showExposureControl() {
        if (minExposure == maxExposure) {
            Toast.makeText(activity, "Exposure compensation tidak didukung kamera ini", Toast.LENGTH_SHORT).show()
            return
        }
        val dialog = android.app.Dialog(activity)
        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(14))
            background = LiquidGlassDrawable(dp(26).toFloat(), 238, 245)
        }
        panel.addView(TextView(activity).apply {
            text = "EXPOSURE"
            textSize = 13f
            letterSpacing = .16f
            setTextColor(Color.rgb(30, 42, 58))
        })
        val bar = android.widget.SeekBar(activity).apply {
            max = maxExposure - minExposure
            progress = -minExposure
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) callbacks.onExposure(minExposure + progress)
                }
                override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {}
            })
        }
        panel.addView(bar, LinearLayout.LayoutParams(-1, dp(48)))
        val done = GlassButton(activity, "DONE", 12f).apply { setOnClickListener { dialog.dismiss() } }
        panel.addView(done, LinearLayout.LayoutParams(-1, dp(44)))
        dialog.setContentView(panel)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout((activity.resources.displayMetrics.widthPixels * .88f).toInt(), -2)
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout((activity.resources.displayMetrics.widthPixels * .88f).toInt(), -2)
    }

    private fun makeSmallButton(text: String): TextView = GlassButton(activity, text, 11f)
    private fun makeZoomButton(text: String): TextView = GlassButton(activity, text, 14f)
    private fun makeModeButton(text: String): TextView = GlassButton(activity, text, 11f)

    private fun weightParams(): LinearLayout.LayoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply {
        leftMargin = dp(4); rightMargin = dp(4); topMargin = dp(3); bottomMargin = dp(3)
    }

    override fun onTapFocus(x: Float, y: Float, width: Int, height: Int) {
        val focusX = if (frontFacing && preferences.mirrorFront) width - x else x
        callbacks.onFocus(focusX, y, width, height)
    }

    override fun onPinchZoom(scaleFactor: Float) {
        val next = (zoom * scaleFactor).coerceIn(1f, maxSupportedZoom)
        zoom = next
        callbacks.onZoom(next)
    }

    private fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density + .5f).toInt()
}

class GlassButton(context: Activity, text: String, textSize: Float) : TextView(context) {
    init {
        this.text = text
        this.textSize = textSize
        gravity = Gravity.CENTER
        setTextColor(Color.rgb(239, 246, 255))
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        setAllCaps(false)
        setPadding(dp(context, 10), dp(context, 5), dp(context, 10), dp(context, 5))
        background = LiquidGlassDrawable(dp(context, 18).toFloat(), 37, 150)
        minimumHeight = dp(context, 40)
        includeFontPadding = false
        elevation = dp(context, 2).toFloat()
    }
    private fun dp(context: Activity, value: Int): Int = (value * context.resources.displayMetrics.density + .5f).toInt()
}

private class ShutterButton(context: Activity) : View(context) {
    private val outer = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.argb(68, 255, 255, 255) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp(2f); color = Color.argb(225, 255, 255, 255) }
    private val center = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.WHITE }
    private val red = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Color.rgb(242, 68, 78) }
    private var recording = false

    fun setRecording(value: Boolean) { recording = value; invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(width, height) * .42f
        canvas.drawCircle(cx, cy, radius, outer)
        canvas.drawCircle(cx, cy, radius, ring)
        if (recording) {
            val r = radius * .48f
            val rect = RectF(cx - r, cy - r, cx + r, cy + r)
            canvas.drawRoundRect(rect, dp(7f), dp(7f), red)
        } else {
            canvas.drawCircle(cx, cy, radius * .75f, center)
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
