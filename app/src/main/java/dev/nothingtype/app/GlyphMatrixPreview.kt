package dev.nothingtype.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.View
import dev.nothingtype.ime.GlyphEffects
import dev.nothingtype.ime.GlyphPreviewFrames
import dev.nothingtype.settings.GlyphDevice
import dev.nothingtype.settings.GlyphBrightness
import dev.nothingtype.settings.GlyphEffect
import dev.nothingtype.settings.GlyphMode

internal class GlyphMatrixPreview(context: Context, device: GlyphDevice = GlyphDevice.PHONE_3) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var device = device
    private val matrixSize get() = device.matrixSize
    private var pixels = IntArray(matrixSize * matrixSize)
    private var demo: Demo? = null
    private var demoEffects = GlyphEffects(device)
    private val demoFrame = Runnable { drawDemo() }
    private val observer: (Bitmap?) -> Unit = { bitmap ->
        if (bitmap != null) {
            stopDemo()
            if (bitmap.width == matrixSize && bitmap.height == matrixSize) {
                bitmap.getPixels(pixels, 0, matrixSize, 0, 0, matrixSize, matrixSize)
            } else {
                val scaled = Bitmap.createScaledBitmap(bitmap, matrixSize, matrixSize, false)
                scaled.getPixels(pixels, 0, matrixSize, 0, 0, matrixSize, matrixSize)
            }
        } else if (demo == null) pixels.fill(Color.TRANSPARENT)
        invalidate()
    }

    private data class Demo(
        val effect: GlyphEffect, val brightness: GlyphBrightness, val count: Int, val startedAt: Long,
        var tapsPlayed: Int = 0
    )

    fun setDevice(value: GlyphDevice) {
        if (device == value) return
        stopDemo()
        device = value
        pixels = IntArray(matrixSize * matrixSize)
        demoEffects = GlyphEffects(value)
        invalidate()
    }

    fun playDemo(effect: GlyphEffect, percent: Int, count: Int) {
        stopDemo()
        demo = Demo(effect, GlyphBrightness(percent, GlyphMode.ANIMATION), count, SystemClock.uptimeMillis())
        drawDemo()
    }

    fun stopDemo() {
        if (demo == null) return
        demo = null
        removeCallbacks(demoFrame)
        demoEffects.clear()
        pixels.fill(Color.TRANSPARENT)
        invalidate()
    }

    private fun drawDemo() {
        val current = demo ?: return
        val now = SystemClock.uptimeMillis()
        while (current.tapsPlayed < current.count && now >= current.startedAt + current.tapsPlayed * 125L) {
            demoEffects.tap(current.startedAt + current.tapsPlayed * 125L,
                newLine = current.effect == GlyphEffect.CARET && current.tapsPlayed == 3)
            current.tapsPlayed++
        }
        val levels = demoEffects.levels(current.effect, now)
        if (levels == null && current.tapsPlayed == current.count) {
            stopDemo()
            return
        }
        for (index in pixels.indices) {
            val alpha = levels?.let { current.brightness.effect(it[index]) } ?: 0
            pixels[index] = Color.argb(alpha, 255, 255, 255)
        }
        invalidate()
        postDelayed(demoFrame, 50L)
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        GlyphPreviewFrames.observe(observer)
    }

    override fun onDetachedFromWindow() {
        GlyphPreviewFrames.remove(observer)
        stopDemo()
        pixels.fill(Color.TRANSPARENT)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width, height).toFloat()
        val centerX = width / 2f
        val centerY = height / 2f
        val step = size / (matrixSize + 3)
        val center = (matrixSize - 1) / 2f
        val halfDot = step * 0.36f
        paint.color = 0xFF0C0C0C.toInt()
        canvas.drawCircle(centerX, centerY, size / 2f, paint)

        for (y in 0 until matrixSize) {
            val dy = y - center
            for (x in 0 until matrixSize) {
                val dx = x - center
                if (!device.hasPixel(x, y)) continue
                val glow = Color.alpha(pixels[y * matrixSize + x])
                val shade = 40 + glow * 204 / 255
                paint.color = Color.rgb(shade, shade, shade)
                val left = centerX + dx * step - halfDot
                val top = centerY + dy * step - halfDot
                val radius = step * 0.13f
                canvas.drawRoundRect(left, top, left + 2 * halfDot, top + 2 * halfDot, radius, radius, paint)
            }
        }
    }
}
