package com.velora.camera.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import kotlin.math.max

class LiquidGlassDrawable(
    private val radius: Float,
    private val tintAlpha: Int = 32,
    private val edgeAlpha: Int = 126
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val clipPath = Path()

    override fun draw(canvas: Canvas) {
        rect.set(bounds)
        if (rect.width() <= 0f || rect.height() <= 0f) return
        val r = radius.coerceAtMost(rect.height() / 2f)

        paint.style = Paint.Style.FILL
        paint.shader = LinearGradient(
            rect.left, rect.top, rect.left, rect.bottom,
            intArrayOf(
                Color.argb(tintAlpha + 18, 244, 249, 255),
                Color.argb(tintAlpha, 160, 190, 224),
                Color.argb(max(12, tintAlpha - 8), 28, 43, 66)
            ), null, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, r, r, paint)

        clipPath.reset()
        clipPath.addRoundRect(rect, r, r, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(clipPath)

        val sheen = RectF(rect.left, rect.top, rect.right, rect.top + rect.height() * 0.42f)
        paint.shader = LinearGradient(
            0f, sheen.top, 0f, sheen.bottom,
            intArrayOf(Color.argb(44, 255, 255, 255), Color.argb(0, 255, 255, 255)),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRect(sheen, paint)

        val reflection = RectF(rect.left + rect.width() * 0.06f, rect.top + 1f,
            rect.left + rect.width() * 0.18f, rect.bottom - 1f)
        paint.shader = LinearGradient(
            reflection.left, 0f, reflection.right, 0f,
            intArrayOf(Color.argb(0, 255, 255, 255), Color.argb(18, 255, 255, 255), Color.argb(0, 255, 255, 255)),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(reflection, r, r, paint)
        canvas.restoreToCount(save)

        paint.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(Color.argb(edgeAlpha, 255, 255, 255), Color.argb(42, 218, 233, 255), Color.argb(22, 255, 255, 255)),
            floatArrayOf(0f, 0.48f, 1f), Shader.TileMode.CLAMP
        )
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        canvas.drawRoundRect(RectF(rect.left + 0.5f, rect.top + 0.5f, rect.right - 0.5f, rect.bottom - 0.5f), r, r, paint)

        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = Color.argb(22, 255, 255, 255)
        canvas.drawRoundRect(RectF(rect.left + 2f, rect.top + 2f, rect.right - 2f, rect.bottom - 2f), max(0f, r - 2f), max(0f, r - 2f), paint)
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
    @Suppress("DEPRECATION")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}
