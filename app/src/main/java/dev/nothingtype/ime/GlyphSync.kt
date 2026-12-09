package dev.nothingtype.ime

import android.graphics.Bitmap
import android.os.Build
import dev.nothingtype.BuildConfig
import dev.nothingtype.settings.GlyphDevice

internal interface GlyphSync {
    fun start()
    fun show(text: String, preview: Boolean)
    fun clear()
    fun dispose()

    companion object {
        const val PREVIEW_EDITOR = "dev.nothingtype.glyph_preview"
        val isAvailable: Boolean
            get() = BuildConfig.GLYPH_SYNC && Build.VERSION.SDK_INT >= 33 && GlyphDevice.current != null
    }
}

// Accessed on the main thread. Only the test editors in Nothing Type opt in.
internal object GlyphPreviewFrames {
    private val listeners = mutableSetOf<(Bitmap?) -> Unit>()

    fun observe(listener: (Bitmap?) -> Unit) {
        listeners.add(listener)
    }

    fun remove(listener: (Bitmap?) -> Unit) {
        listeners.remove(listener)
    }

    fun display(frame: Bitmap?) {
        listeners.forEach { it(frame) }
    }
}
