package dev.nothingtype.settings

import android.os.Build

internal enum class GlyphDevice(val model: String, val title: String, val matrixSize: Int) {
    PHONE_3("A024", "Phone (3)", 25),
    PHONE_4A_PRO("A069P", "Phone (4a) Pro", 13);

    // The previews use the visible LED area inside the SDK's square frame.
    fun hasPixel(x: Int, y: Int): Boolean {
        val center = matrixSize / 2
        val dx = x - center
        val dy = y - center
        val radius = if (this == PHONE_3) 12.4 else 6.5
        return dx * dx + dy * dy <= radius * radius
    }

    companion object {
        val current: GlyphDevice? by lazy { fromModel(Build.MANUFACTURER, Build.MODEL) }

        fun fromModel(manufacturer: String, model: String): GlyphDevice? =
            if (manufacturer.equals("Nothing", ignoreCase = true)) entries.firstOrNull { it.model == model }
            else null
    }
}
