package dev.nothingtype.ime

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import dev.nothingtype.settings.GlyphBrightness

internal const val GLYPH_SYMBOL_LIFETIME_MS = 650L
internal const val GLYPH_INK_THRESHOLD = 95

internal class GlyphSymbolRenderer(private val size: Int) {
    private val bounds = Rect()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = Typeface.DEFAULT_BOLD
    }

    fun render(text: String): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        paint.textSize = size * 0.68f
        paint.getTextBounds(text, 0, text.length, bounds)
        val available = size * 0.84f
        val largestSide = maxOf(bounds.width(), bounds.height())
        if (largestSide > available) {
            paint.textSize *= available / largestSide
            paint.getTextBounds(text, 0, text.length, bounds)
        }
        Canvas(bitmap).drawText(text, size / 2f - bounds.exactCenterX(),
            size / 2f - bounds.exactCenterY(), paint)
        return bitmap
    }
}

internal fun glyphPreviewAlpha(symbolAlpha: Int, effectLevel: Byte, brightness: GlyphBrightness): Int {
    val symbol = symbolAlpha * brightness.peak / 255
    return if (symbolAlpha >= GLYPH_INK_THRESHOLD) symbol else maxOf(symbol, brightness.effect(effectLevel))
}
