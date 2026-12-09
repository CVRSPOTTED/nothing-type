package dev.nothingtype.settings

import dev.nothingtype.R

internal enum class GlyphMode(val label: Int) {
    SYMBOLS(R.string.glyph_mode_symbols),
    ANIMATION(R.string.glyph_mode_animation);

    fun effect(selected: GlyphEffect) = if (this == SYMBOLS) GlyphEffect.SPARKS else selected
}

internal enum class GlyphEffect(val label: Int, val durationMs: Long, val description: Int = 0) {
    PULSE(R.string.glyph_mode_pulse, 540, R.string.glyph_pulse_help),
    SCANNER(R.string.glyph_mode_scanner, 530, R.string.glyph_scanner_help),
    ELLIPSIS(R.string.glyph_mode_ellipsis, 610, R.string.glyph_ellipsis_help),
    CARET(R.string.glyph_mode_caret, 650, R.string.glyph_caret_help),
    RHYTHM(R.string.glyph_mode_rhythm, 650, R.string.glyph_rhythm_help),
    MOSAIC(R.string.glyph_mode_mosaic, 800, R.string.glyph_mosaic_help),
    SPARKS(R.string.glyph_mode_sparks, 343);

    companion object {
        val animations = entries.filter { it.description != 0 }
    }
}

internal class GlyphBrightness(percent: Int, mode: GlyphMode) {
    val peak = (percent.coerceIn(range) * 255 + 50) / 100
    private val dim = peak * (if (mode == GlyphMode.SYMBOLS) 26 else 55) / 100
    private val bright = peak * (if (mode == GlyphMode.SYMBOLS) 47 else 100) / 100

    fun effect(level: Byte): Int = when (level.toInt()) {
        1 -> dim.coerceAtLeast(1)
        2 -> bright.coerceAtLeast(1)
        else -> 0
    }

    companion object {
        val range = 1..100
        const val DEFAULT_PERCENT = 63
    }
}
