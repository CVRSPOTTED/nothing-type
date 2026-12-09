package dev.nothingtype.ime

import android.content.ComponentName
import android.content.pm.PackageManager
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ApplicationIdentityTest {
    @Test fun systemIdentityAndLauncherUseNothingType() {
        val app = RuntimeEnvironment.getApplication()
        val label = when (app.packageName) {
            "dev.nothingtype.keyboard" -> "Nothing Type"
            "dev.nothingtype.keyboard.glyph" -> "Nothing Type Glyph"
            else -> error("Unexpected package ID: ${app.packageName}")
        }
        val service = app.packageManager.getServiceInfo(ComponentName(app, NothingTypeIme::class.java), 0)
        assertEquals(label, app.applicationInfo.loadLabel(app.packageManager).toString())
        assertEquals(label, service.loadLabel(app.packageManager).toString())
        val launch = app.packageManager.getLaunchIntentForPackage(app.packageName)
        assertEquals("dev.nothingtype.app.MainActivity", launch?.component?.className)
    }
    @Test fun newImeComponentIsProtectedAndHasItsSettingsEntryPoint() {
        val app = RuntimeEnvironment.getApplication()
        val service = app.packageManager.getServiceInfo(ComponentName(app, NothingTypeIme::class.java), PackageManager.GET_META_DATA)
        assertEquals("android.permission.BIND_INPUT_METHOD", service.permission)
        assertTrue(service.exported)
        val parser = app.resources.getXml(service.metaData.getInt("android.view.im"))
        parser.use {
            while (it.eventType != org.xmlpull.v1.XmlPullParser.START_TAG) it.next()
            assertEquals("dev.nothingtype.app.MainActivity", it.getAttributeValue("http://schemas.android.com/apk/res/android", "settingsActivity"))
        }
    }
}
