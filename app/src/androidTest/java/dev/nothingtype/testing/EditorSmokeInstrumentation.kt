package dev.nothingtype.testing

import android.app.Activity
import android.app.Instrumentation
import android.content.ComponentName
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.text.InputType
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.accessibilityservice.AccessibilityServiceInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import dev.nothingtype.R
import dev.nothingtype.ime.GlyphSync
import dev.nothingtype.keyboard.Language
import dev.nothingtype.settings.GlyphEffect
import dev.nothingtype.settings.GlyphMode
import dev.nothingtype.settings.KeyboardPlacement
import dev.nothingtype.settings.LanguageSwitch
import dev.nothingtype.settings.Preferences

/** Runs the actual installed IME against native text, password and decimal editors. */
class EditorSmokeInstrumentation : Instrumentation() {
    private var glyphProbe = false
    private var placementProbe = false
    private var screenshots = false

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        glyphProbe = arguments?.getString("glyph_sync_probe") == "true"
        placementProbe = arguments?.getString("placement_probe") == "true"
        screenshots = arguments?.getString("screenshots") == "true"
        start()
    }

    override fun onStart() {
        val result = Bundle()
        var code = Activity.RESULT_CANCELED
        val packageName = targetContext.packageName
        val component = ComponentName(packageName, "dev.nothingtype.ime.NothingTypeIme")
        val ime = component.flattenToString()
        fun selectedIme() = shell("settings get secure default_input_method").trim()
        fun listedImes(command: String) = shell(command).lineSequence()
            .mapNotNull { ComponentName.unflattenFromString(it.trim()) }
        var oldIme: String? = null
        var oldHardwareIme: String? = null
        var wasEnabled = true
        var activity: EditorFixtureActivity? = null
        var externalStarted = false
        try {
            uiAutomation.serviceInfo = uiAutomation.serviceInfo.apply {
                flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            }
            oldIme = selectedIme()
            await("Android registers $ime") { component in listedImes("ime list -a -s") }
            wasEnabled = component in listedImes("ime list -s")
            oldHardwareIme = shell("settings get secure show_ime_with_hard_keyboard").trim()
            shell("settings put secure show_ime_with_hard_keyboard 1")
            val enableResult = shell("ime enable $ime 2>&1").trim()
            await("Android enables $ime ($enableResult)") { component in listedImes("ime list -s") }
            val selectResult = shell("ime set $ime 2>&1").trim()
            await("Android selects $ime ($selectResult)") {
                ComponentName.unflattenFromString(selectedIme()) == component
            }
            val editorActivity = startActivitySync(Intent(targetContext, EditorFixtureActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as EditorFixtureActivity
            activity = editorActivity
            val manager = editorActivity.getSystemService(InputMethodManager::class.java)
            fun focus(editor: EditText) {
                await("editor window receives focus") {
                    var focused = false
                    runOnMainSync { focused = editor.hasWindowFocus() && editor.requestFocus() }
                    focused
                }
                await("Android connects the input method to the focused editor") {
                    var active = false
                    runOnMainSync { active = manager.isActive(editor) }
                    active
                }
                await("Android shows the keyboard for the editor") {
                    runOnMainSync { manager.showSoftInput(editor, 0) }
                    imeRoot() != null
                }
            }
            if (glyphProbe) {
                check(GlyphSync.isAvailable) { "Glyph Sync requires a Phone (3) or Phone (4a) Pro and the local SDK build" }
                runGlyphProbe(editorActivity, ::focus) { externalStarted = true }
                result.putString("glyph_sync", "PASS: symbols with sparks, standalone effects, brightness settings, expiry, privacy, external and reopened editors")
                code = Activity.RESULT_OK
                return
            }
            focus(editorActivity.editor)
            if (placementProbe) {
                runGlideAndPlacementSmoke(editorActivity.editor)
                result.putString("glide_and_placement", "PASS")
                code = Activity.RESULT_OK
                return
            }
            await("capital letter in sentence field") { key("Q", "Й")?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true }
            await("editor receives text") { read(editorActivity.editor).let { it == "Q" || it == "Й" } }
            val initial = read(editorActivity.editor)
            val english = initial == "Q"
            val letter = if (english) "e" else "е"
            val space = when (Preferences(targetContext).languageSwitch) {
                LanguageSwitch.BUTTON -> targetContext.getString(R.string.space_button_help)
                LanguageSwitch.SPACE_SWIPE -> targetContext.getString(
                    R.string.space_swipe_help, if (english) Language.EN.title else Language.RU.title
                )
            }
            val next = initial.lowercase()
            await("keys for rapid typing") { key(letter) != null && key(next) != null && key(space) != null }
            tapSequence(letter, letter, space, next, ".", space, next)
            val expected = "$initial$letter$letter $next. $initial"
            await("rapid typing preserves order, repeated letters and sentence capitalization") {
                read(editorActivity.editor) == expected
            }
            tapWithOverlap(letter, next)
            tapWithOverlap(next, next, secondLiftsFirst = true)
            tapWithOverlap(space, next)
            val overlapping = expected + letter + next.repeat(3) + " " + next
            await("overlapping taps preserve every character in touch order") {
                read(editorActivity.editor) == overlapping
            }
            runOnMainSync {
                editorActivity.editor.setText("")
                editorActivity.editor.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
                manager.restartInput(editorActivity.editor)
            }
            val typo = if (english) "helllo" else "превет"
            val corrected = if (english) "hello " else "привет "
            await("lowercase keys for T9") { key(typo.first().toString()) != null }
            tapSequence(*(typo.map(Char::toString) + space).toTypedArray())
            await("T9 corrects the word on space") { read(editorActivity.editor) == corrected }
            tapSequence(targetContext.getString(R.string.delete_character))
            await("Backspace undoes the T9 correction") { read(editorActivity.editor) == typo }
            tapSequence(space)
            await("space keeps the explicitly restored word") { read(editorActivity.editor) == "$typo " }
            val accurate = if (english) "hello" else "привет"
            // Deliberately land in the visual spacing, then slide slightly before lifting.
            tapSequenceAtEdges(*(accurate.map(Char::toString) + space).toTypedArray())
            await("key spacing accepts taps without missing or reordering characters") {
                read(editorActivity.editor) == "$typo $accurate "
            }
            focus(editorActivity.privateEditor)
            await("password layout") {
                key("q", "й") != null && key("Voice input", "Голосовой ввод", prefix = true) == null
            }
            focus(editorActivity.numberEditor)
            await("decimal layout without a minus key") { key(".") != null && key("-") == null && key("q", "й") == null }
            await("decimal key inserts text") { key("1")?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true }
            await("number editor receives text") { read(editorActivity.numberEditor) == "1" }
            runOnMainSync { manager.hideSoftInputFromWindow(editorActivity.numberEditor.windowToken, 0) }
            await("IME is hidden") { imeRoot() == null }
            focus(editorActivity.editor)
            await("IME restarts in a text editor") { key("q", "Q", "й", "Й") != null }
            runGlideAndPlacementSmoke(editorActivity.editor)
            result.putString("glide_and_placement", "PASS: gesture word, Backspace undo, left and right layouts, floating drag and dock")
            runMultilingualDictionarySmoke(editorActivity.editor)
            result.putString("multilingual_dictionaries", "French, Hindi, Arabic and Italian")
            runTypingBenchmark(editorActivity.editor, result)
            focusExternalEditor { externalStarted = true }
            await("web editor is focused and the keyboard is ready") {
                webEditor()?.isFocused == true && key(next) != null
            }
            check(checkNotNull(key(next)).performAction(AccessibilityNodeInfo.ACTION_CLICK))
            await("web editor receives text") {
                val expectedWebText = "Typed [$next]"
                uiAutomation.windows.asSequence().mapNotNull { it.root }.any { root ->
                    root.packageName?.toString() == context.packageName &&
                        find(root) { it.text?.toString() == expectedWebText } != null
                }
            }
            await("settings button opens the app") {
                key("Settings", "Настройки")?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            }
            await("Nothing Type settings activity is visible") {
                val label = targetContext.getString(R.string.keyboard_languages)
                uiAutomation.windows.asSequence().mapNotNull { it.root }.any { root ->
                    root.packageName?.toString() == packageName && find(root) { it.text?.toString() == label } != null
                }
            }
            result.putString("stream", "PASS: key gaps and finger drift, T9 and undo, overlapping and rapid taps, capitalization, native and web editors, hide and restart, settings opens app")
            code = Activity.RESULT_OK
        } catch (failure: Exception) {
            val windows = uiAutomation.windows.joinToString { "${it.type}:${it.root?.packageName}" }
            val labels = mutableListOf<String>()
            imeRoot()?.let { root ->
                find(root) { node ->
                    if (node.isClickable) labels.add((node.contentDescription ?: node.text).toString())
                    false
                }
            }
            result.putString("stream", "${failure.stackTraceToString()}\nWindows: $windows\nIME keys: $labels")
        } finally {
            if (externalStarted && webEditor() != null) {
                shell("input keyevent BACK")
                if (webEditor() != null) shell("input keyevent BACK")
            }
            activity?.let { runOnMainSync { it.finish() } }
            if (!oldIme.isNullOrBlank() && oldIme != "null" && oldIme != ime) shell("ime set $oldIme")
            if (!wasEnabled) shell("ime disable $ime")
            oldHardwareIme?.let {
                if (it == "null") shell("settings delete secure show_ime_with_hard_keyboard")
                else shell("settings put secure show_ime_with_hard_keyboard $it")
            }
            finish(code, result)
        }
    }

    private fun focusExternalEditor(onStart: () -> Unit) {
        val external = "${context.packageName}/${ExternalEditorActivity::class.java.name}"
        check("Error" !in shell("am start -W -f 0x10008000 -n $external"))
        onStart()
        await("web editor in the test app") {
            val node = webEditor() ?: return@await false
            val bounds = Rect()
            node.getBoundsInScreen(bounds)
            if (bounds.isEmpty) return@await false
            shell("input tap ${bounds.centerX()} ${bounds.centerY()}")
            true
        }
    }

    private fun runGlyphProbe(activity: EditorFixtureActivity, focus: (EditText) -> Unit, onExternalStart: () -> Unit) {
        val prefs = Preferences(targetContext)
        val previous = prefs.glyphSync
        val previousMode = prefs.glyphMode
        val previousAnimation = prefs.glyphAnimation
        val previousBrightness = prefs.glyphBrightness
        val marker = "probe-${SystemClock.uptimeMillis()}"
        fun events(marker: String): String {
            val log = shell("logcat -d -s NothingTypeGlyph NothingTypeGlyphProbe")
            check(marker in log) { "Glyph Sync probe marker missing from system log" }
            return log.substringAfter(marker)
        }
        fun typeTestLetter() {
            await("a letter key can be typed") {
                key("q", "Q", "й", "Й")?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            }
        }
        try {
            prefs.glyphSync = true
            prefs.glyphMode = GlyphMode.SYMBOLS
            prefs.glyphBrightness = 63
            focus(activity.editor)
            shell("log -t NothingTypeGlyphProbe $marker-enabled")
            typeTestLetter()
            await("Glyph Matrix receives one frame from the IME") {
                "Glyph Matrix frame submitted" in events("$marker-enabled")
            }
            await("Glyph Matrix closes the frame after the timeout") {
                "Glyph Matrix frame closed" in events("$marker-enabled")
            }

            focus(activity.privateEditor)
            shell("log -t NothingTypeGlyphProbe $marker-private")
            typeTestLetter()
            await("password editor still receives its letter") { read(activity.privateEditor).length == 1 }
            SystemClock.sleep(750L)
            check("Glyph Matrix frame submitted" !in events("$marker-private")) { "Frame submitted in password field" }

            prefs.glyphSync = false
            focus(activity.editor)
            shell("log -t NothingTypeGlyphProbe $marker-disabled")
            typeTestLetter()
            await("normal typing works with Glyph Sync off") { read(activity.editor).length == 2 }
            SystemClock.sleep(750L)
            check("Glyph Matrix frame submitted" !in events("$marker-disabled")) { "Frame submitted with Glyph Sync off" }

            prefs.glyphSync = true
            shell("log -t NothingTypeGlyphProbe $marker-resumed")
            typeTestLetter()
            await("Glyph Sync resumes in the same open editor after being enabled") {
                "Glyph Matrix frame submitted" in events("$marker-resumed")
            }

            val manager = activity.getSystemService(InputMethodManager::class.java)
            repeat(3) { round ->
                runOnMainSync { manager.hideSoftInputFromWindow(activity.editor.windowToken, 0) }
                await("keyboard hides before round $round") { imeRoot() == null }
                focus(activity.editor)
                shell("log -t NothingTypeGlyphProbe $marker-reopened-$round")
                typeTestLetter()
                await("Glyph Sync resumes after reopening the keyboard in round $round") {
                    "Glyph Matrix frame submitted" in events("$marker-reopened-$round")
                }
            }

            if (key("1") == null) {
                await("symbol layer can be opened") {
                    key("?123")?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                }
            }
            shell("log -t NothingTypeGlyphProbe $marker-digit")
            await("a digit key can be typed") {
                key("1")?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            }
            await("the editor receives the digit") { read(activity.editor).endsWith("1") }
            await("Glyph Matrix receives a digit frame") {
                "Glyph Matrix frame submitted" in events("$marker-digit")
            }

            await("the digit frame expires") { "Glyph Matrix frame closed" in events("$marker-digit") }
            prefs.glyphMode = GlyphMode.ANIMATION
            for (effect in GlyphEffect.animations) {
                prefs.glyphAnimation = effect
                val effectMarker = "$marker-effect-${effect.name}"
                shell("log -t NothingTypeGlyphProbe $effectMarker")
                typeTestLetter()
                await("Glyph Matrix receives multiple frames for ${effect.name}") {
                    events(effectMarker).lineSequence().count { "Glyph Matrix frame submitted" in it } >= 3
                }
                await("the ${effect.name} animation expires") {
                    "Glyph Matrix frame closed" in events(effectMarker)
                }
            }

            prefs.glyphMode = GlyphMode.SYMBOLS
            for (brightness in listOf(25, 75)) {
                prefs.glyphBrightness = brightness
                val brightnessMarker = "$marker-brightness-$brightness"
                shell("log -t NothingTypeGlyphProbe $brightnessMarker")
                typeTestLetter()
                await("a frame is submitted at $brightness percent") {
                    "Glyph Matrix frame submitted" in events(brightnessMarker)
                }
                await("the frame at $brightness percent expires") {
                    "Glyph Matrix frame closed" in events(brightnessMarker)
                }
            }

            focusExternalEditor(onExternalStart)
            await("the external web editor is focused and ready") {
                webEditor()?.isFocused == true && key("q", "Q", "й", "Й") != null
            }
            shell("log -t NothingTypeGlyphProbe $marker-external")
            typeTestLetter()
            await("Glyph Matrix receives a frame while another app is in the foreground") {
                "Glyph Matrix frame submitted" in events("$marker-external")
            }
        } finally {
            prefs.glyphMode = previousMode
            prefs.glyphAnimation = previousAnimation
            prefs.glyphBrightness = previousBrightness
            prefs.glyphSync = previous
        }
    }

    private fun read(editor: EditText): String {
        var value = ""
        runOnMainSync { value = editor.text.toString() }
        return value
    }

    private fun runMultilingualDictionarySmoke(editor: EditText) {
        val prefs = Preferences(targetContext)
        val enabled = prefs.enabledLanguages
        val selected = prefs.language
        val mode = prefs.languageSwitch
        val suggestions = prefs.suggestions
        val manager = editor.context.getSystemService(InputMethodManager::class.java)
        fun clearEditor() = runOnMainSync {
            editor.setText("")
            editor.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            manager.restartInput(editor)
        }

        fun press(label: String) = await("press " + label) {
            key(label)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        }

        try {
            prefs.enabledLanguages = listOf(Language.EN, Language.FR, Language.HI, Language.AR, Language.IT)
            prefs.language = Language.EN
            prefs.languageSwitch = LanguageSwitch.BUTTON
            prefs.suggestions = true
            clearEditor()
            val words = listOf(
                Triple(Language.FR, "bonjou", "bonjour"),
                Triple(Language.HI, "नमस्त", "नमस्ते"),
                Triple(Language.AR, "مرحب", "مرحبا"),
                Triple(Language.IT, "grazi", "grazie")
            )
            for ((language, prefix, word) in words) {
                val switch = targetContext.getString(R.string.switch_to_language, language.title)
                press(switch)
                val activeLayout = targetContext.getString(
                    R.string.switch_to_language,
                    prefs.enabledLanguages[(prefs.enabledLanguages.indexOf(language) + 1) % prefs.enabledLanguages.size].title
                )
                await("new layout for " + language.name) { key(activeLayout) != null }
                prefix.forEach { press(it.toString()) }
                val completion = targetContext.getString(R.string.suggestion_label, word)
                try {
                    await("editor receives prefix for " + language.name) { read(editor) == prefix }
                    await("dictionary completion for " + language.name) {
                        key(completion)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
                    }
                } catch (failure: IllegalStateException) {
                    val labels = mutableListOf<String>()
                    imeRoot()?.let { root ->
                        find(root) { node ->
                            node.contentDescription?.toString()?.takeIf { it.startsWith("Complete") }?.let(labels::add)
                            false
                        }
                    }
                    throw IllegalStateException("Dictionary check failed: " + language.name +
                        ", editor=" + read(editor) + ", suggestions=" + labels, failure)
                }
                await("editor receives the suggestion for " + language.name) { read(editor) == "$word " }
                clearEditor()
                if (language == Language.FR) {
                    val space = targetContext.getString(R.string.space_button_help)
                    await("French layout restarts") { key("b") != null && key(space) != null }
                    "bonjjour".forEach { press(it.toString()) }
                    press(space)
                    await("French autocorrect") { read(editor) == "bonjour " }
                    tapSequence(targetContext.getString(R.string.delete_character))
                    await("French correction undo") { read(editor) == "bonjjour" }
                    clearEditor()
                }
            }
        } finally {
            prefs.enabledLanguages = enabled
            prefs.language = selected
            prefs.languageSwitch = mode
            prefs.suggestions = suggestions
            clearEditor()
        }
    }

    private fun capture(name: String) {
        if (!screenshots) return
        val bitmap = checkNotNull(uiAutomation.takeScreenshot())
        val parent = checkNotNull(targetContext.getExternalFilesDir(null))
        java.io.File(parent, "$name.png").outputStream().use {
            check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it))
        }
        bitmap.recycle()
    }

    private fun runGlideAndPlacementSmoke(editor: EditText) {
        val prefs = Preferences(targetContext)
        val enabled = prefs.enabledLanguages
        val language = prefs.language
        val glide = prefs.glideTyping
        val placement = prefs.placement
        val x = prefs.floatingX
        val y = prefs.floatingY
        val toolbar = prefs.toolbar
        val manager = editor.context.getSystemService(InputMethodManager::class.java)
        fun restart() = runOnMainSync {
            editor.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
            editor.setText("")
            manager.restartInput(editor)
        }
        fun bounds(vararg labels: String) = Rect().also { rect ->
            await(labels.joinToString("/")) {
                val node = key(*labels) ?: return@await false
                node.getBoundsInScreen(rect)
                !rect.isEmpty
            }
        }
        fun choose(mode: Int) {
            val title = targetContext.getString(R.string.keyboard_mode)
            await("open keyboard mode picker") { key(title)?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true }
            val label = targetContext.getString(mode)
            await("select " + label) {
                uiAutomation.windows.asSequence().mapNotNull { it.root }.mapNotNull { root ->
                    find(root) { it.isClickable && it.text?.toString() == label }
                }.firstOrNull()?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
            }
        }
        try {
            prefs.enabledLanguages = listOf(Language.EN)
            prefs.language = Language.EN
            prefs.glideTyping = true
            prefs.placement = KeyboardPlacement.DOCKED
            prefs.toolbar = true
            restart()
            await("glide layout renders") { key("q") != null }
            SystemClock.sleep(750)
            val path = listOf("h", "e", "l", "o").map { bounds(it, it.uppercase()) }
            stroke(path) { capture("glide") }
            try {
                await("gesture commits hello") { read(editor).equals("hello ", ignoreCase = true) }
            } catch (error: IllegalStateException) {
                throw IllegalStateException("Gesture entered [${read(editor)}], glide enabled=${prefs.glideTyping}, path=$path", error)
            }
            await("gesture shows candidate") {
                val word = read(editor).trim()
                key(targetContext.getString(R.string.suggestion_label, word)) != null
            }
            tapSequence(targetContext.getString(R.string.delete_character))
            await("Backspace removes the gesture word") { read(editor).isEmpty() }
            tapSequence("h")
            await("tapping still types a single letter") { read(editor) == "h" }
            restart()
            SystemClock.sleep(500)
            val docked = bounds("q").left
            choose(R.string.keyboard_one_hand_right)
            await("right-hand layout shifts right") { bounds("q").left > docked + 20 }
            capture("one-hand")
            val right = bounds("q").left
            choose(R.string.keyboard_one_hand_left)
            await("left-hand layout shifts left") { bounds("q").left < right - 20 }
            choose(R.string.keyboard_floating)
            val grip = targetContext.getString(R.string.keyboard_drag)
            await("floating handle is shown") { key(grip) != null }
            SystemClock.sleep(500)
            val before = bounds(grip)
            val higher = Rect(before).apply { offset(0, -before.height() * 2) }
            stroke(listOf(before, higher))
            await("floating keyboard moves vertically") { bounds(grip).top < before.top - 20 }
            capture("floating")
            tapSequence(targetContext.getString(R.string.keyboard_docked))
            await("docking restores full-width layout") { key(grip) == null && bounds("q").left == docked }
        } finally {
            prefs.enabledLanguages = enabled
            prefs.language = language
            prefs.glideTyping = glide
            prefs.placement = placement
            prefs.saveFloatingPosition(x, y)
            prefs.toolbar = toolbar
            restart()
        }
    }

    private fun stroke(points: List<Rect>, beforeUp: () -> Unit = {}) {
        val start = SystemClock.uptimeMillis()
        swipeEvent(start, points.first(), MotionEvent.ACTION_DOWN)
        points.zipWithNext().forEach { (from, to) ->
            for (step in 1..8) {
                val point = Rect(from).apply {
                    offset((to.centerX() - from.centerX()) * step / 8,
                        (to.centerY() - from.centerY()) * step / 8)
                }
                swipeEvent(start, point, MotionEvent.ACTION_MOVE)
            }
        }
        beforeUp()
        swipeEvent(start, points.last(), MotionEvent.ACTION_UP)
    }

    private fun swipeEvent(start: Long, point: Rect, action: Int) {
        val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action,
            point.exactCenterX(), point.exactCenterY(), 0)
        try {
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            check(uiAutomation.injectInputEvent(event, true))
        } finally {
            event.recycle()
        }
    }

    private fun runTypingBenchmark(editor: EditText, result: Bundle) {
        runOnMainSync {
            editor.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            editor.setText("")
            editor.requestFocus()
            editor.context.getSystemService(InputMethodManager::class.java).restartInput(editor)
        }
        await("plain editor for typing benchmark") { key("q", "й") != null && key("w", "ц") != null }
        waitForIdleSync()
        val labels = listOf(if (key("q") != null) "q" else "й", if (key("w") != null) "w" else "ц")
        val positions = labels.map { label -> Rect().also { checkNotNull(key(label)).getBoundsInScreen(it) } }
        fun inject(index: Int, sync: Boolean) {
            val rect = positions[index]
            val down = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, rect.exactCenterX(), rect.exactCenterY(), 0)
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                try { check(uiAutomation.injectInputEvent(event, sync)) } finally { event.recycle() }
            }
        }
        val expected = StringBuilder()
        val burstStart = SystemClock.elapsedRealtimeNanos()
        repeat(1000) { index -> expected.append(labels[index % 2]); inject(index % 2, false) }
        try {
            await("1000 taps arrive in the original order", timeoutMs = 30_000) { read(editor) == expected.toString() }
        } catch (failure: IllegalStateException) {
            val actual = read(editor)
            val firstMismatch = (0 until minOf(actual.length, expected.length)).firstOrNull { actual[it] != expected[it] }
            error("Burst mismatch: expected=${expected.length}, actual=${actual.length}, firstMismatch=$firstMismatch")
        }
        result.putLong("burst_1000_ms", (SystemClock.elapsedRealtimeNanos() - burstStart) / 1_000_000)
        val timings = mutableListOf<Long>()
        repeat(50) { index ->
            val start = SystemClock.elapsedRealtimeNanos()
            expected.append(labels[index % 2])
            inject(index % 2, true)
            await("sample $index reaches the editor") { read(editor) == expected.toString() }
            timings.add((SystemClock.elapsedRealtimeNanos() - start) / 1_000_000)
        }
        timings.sort()
        result.putInt("verified_taps", expected.length)
        result.putLong("dispatch_to_editor_p50_ms", timings[timings.size / 2])
        result.putLong("dispatch_to_editor_p95_ms", timings[(timings.size * 95 / 100).coerceAtMost(timings.lastIndex)])
    }

    private fun tapSequence(vararg labels: String) {
        val positions = labels.map { label ->
            Rect().also { checkNotNull(key(label)).getBoundsInScreen(it) }
        }
        positions.forEach { bounds ->
            val downTime = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action,
                    bounds.exactCenterX(), bounds.exactCenterY(), 0)
                try {
                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                    check(uiAutomation.injectInputEvent(event, false))
                } finally {
                    event.recycle()
                }
            }
        }
    }

    private fun tapWithOverlap(first: String, second: String, secondLiftsFirst: Boolean = false) {
        val bounds = listOf(first, second).map { label ->
            Rect().also { checkNotNull(key(label)).getBoundsInScreen(it) }
        }
        val downTime = SystemClock.uptimeMillis()
        fun send(action: Int, vararg ids: Int) {
            val properties = ids.map { id ->
                MotionEvent.PointerProperties().apply { this.id = id; toolType = MotionEvent.TOOL_TYPE_FINGER }
            }.toTypedArray()
            val coords = ids.map { id ->
                MotionEvent.PointerCoords().apply {
                    x = bounds[id].exactCenterX(); y = bounds[id].exactCenterY()
                    pressure = 1f; size = 1f
                }
            }.toTypedArray()
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, ids.size,
                properties, coords, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            try { check(uiAutomation.injectInputEvent(event, false)) } finally { event.recycle() }
        }
        send(MotionEvent.ACTION_DOWN, 0)
        send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 0, 1)
        val firstUp = if (secondLiftsFirst) 1 else 0
        send(MotionEvent.ACTION_POINTER_UP or (firstUp shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 0, 1)
        send(MotionEvent.ACTION_UP, 1 - firstUp)
    }

    private fun tapSequenceAtEdges(vararg labels: String) {
        val positions = labels.map { label ->
            Rect().also { checkNotNull(key(label)).getBoundsInScreen(it) }
        }
        positions.forEach { bounds ->
            val downTime = SystemClock.uptimeMillis()
            val x = bounds.exactCenterX()
            val y = bounds.top - 1f
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action,
                    x + if (action == MotionEvent.ACTION_DOWN) 0f else 3f, y, 0)
                try {
                    event.source = InputDevice.SOURCE_TOUCHSCREEN
                    check(uiAutomation.injectInputEvent(event, false))
                } finally {
                    event.recycle()
                }
            }
        }
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(uiAutomation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }

    private fun imeRoot(): AccessibilityNodeInfo? = uiAutomation.windows
        .firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }?.root

    private fun webEditor(): AccessibilityNodeInfo? {
        val root = uiAutomation.windows.asSequence().mapNotNull { it.root }
            .firstOrNull { it.packageName?.toString() == context.packageName } ?: return null
        return find(root) { it.isEditable }
    }

    private fun key(vararg names: String, prefix: Boolean = false): AccessibilityNodeInfo? =
        imeRoot()?.let { root ->
            find(root) { node ->
                val label = (node.contentDescription ?: node.text)?.toString().orEmpty()
                node.isClickable && names.any { if (prefix) label.startsWith(it) else label == it }
            }
        }

    private fun find(node: AccessibilityNodeInfo, matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (matches(node)) return node
        for (index in 0 until node.childCount) {
            val child = node.getChild(index) ?: continue
            find(child, matches)?.let { return it }
        }
        return null
    }

    private fun await(description: String, timeoutMs: Long = 8_000, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(100)
        }
        error("Timed out waiting for $description")
    }
}
