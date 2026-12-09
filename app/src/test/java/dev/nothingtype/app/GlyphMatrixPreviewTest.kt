package dev.nothingtype.app

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.widget.FrameLayout
import dev.nothingtype.ime.GlyphPreviewFrames
import dev.nothingtype.settings.GlyphDevice
import dev.nothingtype.settings.GlyphEffect
import dev.nothingtype.settings.GlyphMode
import dev.nothingtype.settings.Preferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [32])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GlyphMatrixPreviewTest {
    @Test fun manualPreviewCanReturnToTheDetectedModel() {
        org.robolectric.shadows.ShadowBuild.setManufacturer("Nothing")
        org.robolectric.shadows.ShadowBuild.setModel("A069P")
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val prefs = Preferences(context)
        assertEquals(null, prefs.glyphPreviewOverride)
        assertEquals(GlyphDevice.PHONE_4A_PRO, prefs.glyphPreviewDevice)

        prefs.glyphPreviewOverride = GlyphDevice.PHONE_3
        assertEquals(GlyphDevice.PHONE_3, Preferences(context).glyphPreviewDevice)
        assertEquals(GlyphDevice.PHONE_4A_PRO, GlyphDevice.current)
        prefs.glyphPreviewOverride = null
        assertEquals(GlyphDevice.PHONE_4A_PRO, Preferences(context).glyphPreviewDevice)
    }


    @Test fun offlineTypingShowsLettersAndDigitsAndClearsThePreview() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val preview = GlyphMatrixPreview(activity, GlyphDevice.PHONE_4A_PRO)
        activity.setContentView(preview)
        preview.layout(0, 0, 112, 112)
        fun snapshot(): Bitmap = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888).also { preview.draw(Canvas(it)) }
        try {
            val idle = snapshot()
            preview.playTyping("A", GlyphMode.SYMBOLS, GlyphEffect.PULSE, 100)
            val letter = snapshot()
            assertTrue(!idle.sameAs(letter))
            preview.playTyping("7", GlyphMode.SYMBOLS, GlyphEffect.PULSE, 100)
            val digit = snapshot()
            assertTrue(!idle.sameAs(digit) && !letter.sameAs(digit))
            preview.stopDemo()
            assertTrue(idle.sameAs(snapshot()))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test fun previewLightsTheFramePixelsAndClearsThemWhenTheFrameCloses() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        val activity = controller.get()
        val device = GlyphDevice.PHONE_4A_PRO
        val preview = GlyphMatrixPreview(activity, device)
        val size = device.matrixSize
        val container = FrameLayout(activity).apply { addView(preview) }
        activity.setContentView(container)
        preview.layout(0, 0, 112, 112)
        val frame = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply {
            setPixel(size / 2, size / 2, Color.WHITE)
        }
        fun centerBrightness(): Int {
            val screenshot = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888)
            preview.draw(Canvas(screenshot))
            return Color.red(screenshot.getPixel(56, 56))
        }
        try {
            val idle = centerBrightness()
            GlyphPreviewFrames.display(frame)
            assertTrue(centerBrightness() > idle)
            GlyphPreviewFrames.display(null)
            assertEquals(idle, centerBrightness())

            container.removeView(preview)
            GlyphPreviewFrames.display(frame)
            assertEquals(idle, centerBrightness())
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
