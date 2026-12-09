package com.velora.camera.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs

class ViewfinderOverlay(context: Context) : View(context) {
    interface Listener {
        fun onTapFocus(x: Float, y: Float, width: Int, height: Int)
        fun onPinchZoom(scaleFactor: Float)
    }

    var listener: Listener? = null
    var gridMode: String = "THIRDS"
        set(value) { field = value; invalidate() }
    var showHorizon: Boolean = true
        set(value) { field = value; invalidate() }
    private var rollDegrees = 0f
    private var focusX = -1f
    private var focusY = -1f
    private var focusVisible = false
    private var lastDownX = 0f
    private var lastDownY = 0f
    private var moved = false
    private var scaling = false
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(112, 255, 255, 255)
        strokeWidth = dp(0.8f)
        style = Paint.Style.STROKE
    }
    private val focusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(255, 214, 85)
        strokeWidth = dp(1.6f)
        style = Paint.Style.STROKE
    }
    private val horizonPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(205, 218, 241, 255)
        strokeWidth = dp(1.5f)
        style = Paint.Style.STROKE
    }
    private val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            scaling = true
            return true
        }
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            listener?.onPinchZoom(detector.scaleFactor)
            return true
        }
        override fun onScaleEnd(detector: ScaleGestureDetector) {
            postDelayed({ scaling = false }, 80)
        }
    })

    fun setRoll(value: Float) {
        rollDegrees = value
        invalidate()
    }

    fun showFocus(x: Float, y: Float) {
        focusX = x
        focusY = y
        focusVisible = true
        invalidate()
        postDelayed({ focusVisible = false; invalidate() }, 1100)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        linePaint.color = Color.argb(105, 255, 255, 255)
        when (gridMode) {
            "THIRDS" -> drawGrid(canvas, floatArrayOf(1f / 3f, 2f / 3f), floatArrayOf(1f / 3f, 2f / 3f))
            "FOUR" -> drawGrid(canvas, floatArrayOf(.25f, .5f, .75f), floatArrayOf(.25f, .5f, .75f))
            "PHI" -> drawGrid(canvas, floatArrayOf(.382f, .618f), floatArrayOf(.382f, .618f))
            "DIAGONAL" -> {
                canvas.drawLine(0f, 0f, w, h, linePaint)
                canvas.drawLine(w, 0f, 0f, h, linePaint)
                canvas.drawLine(w * .5f, 0f, 0f, h, linePaint)
                canvas.drawLine(w * .5f, 0f, w, h, linePaint)
            }
        }
        if (showHorizon) {
            val save = canvas.save()
            canvas.rotate(-rollDegrees, w / 2f, h / 2f)
            canvas.drawLine(w * .28f, h * .5f, w * .72f, h * .5f, horizonPaint)
            canvas.drawCircle(w / 2f, h / 2f, dp(5f), horizonPaint)
            canvas.restoreToCount(save)
        }
        if (focusVisible) {
            val size = dp(72f)
            val rect = RectF(focusX - size / 2, focusY - size / 2, focusX + size / 2, focusY + size / 2)
            canvas.drawRoundRect(rect, dp(7f), dp(7f), focusPaint)
            canvas.drawLine(focusX - dp(10f), focusY, focusX + dp(10f), focusY, focusPaint)
            canvas.drawLine(focusX, focusY - dp(10f), focusX, focusY + dp(10f), focusPaint)
        }
    }

    private fun drawGrid(canvas: Canvas, xs: FloatArray, ys: FloatArray) {
        for (x in xs) canvas.drawLine(width * x, 0f, width * x, height.toFloat(), linePaint)
        for (y in ys) canvas.drawLine(0f, height * y, width.toFloat(), height * y, linePaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastDownX = event.x
                lastDownY = event.y
                moved = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(event.x - lastDownX) > dp(12f) || abs(event.y - lastDownY) > dp(12f)) moved = true
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!moved && !scaling && event.pointerCount == 1) {
                    showFocus(event.x, event.y)
                    listener?.onTapFocus(event.x, event.y, width, height)
                }
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> return true
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
