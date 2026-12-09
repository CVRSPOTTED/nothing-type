package dev.nothingtype.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.PopupWindow
import dev.nothingtype.R
import dev.nothingtype.settings.KeyboardFonts
import dev.nothingtype.settings.KeyboardPlacement
import dev.nothingtype.settings.LanguageSwitch
import dev.nothingtype.settings.Palette
import dev.nothingtype.settings.Preferences
import dev.nothingtype.settings.label
import dev.nothingtype.ui.action
import dev.nothingtype.ui.dp
import dev.nothingtype.ui.InstantKey
import dev.nothingtype.ui.KeyboardTouchRouter
import dev.nothingtype.ui.rounded
import dev.nothingtype.ui.roundedOutline

enum class Command { DELETE, ENTER, PASTE, LEFT, RIGHT, SETTINGS, VOICE, LANGUAGE }

/** Shared renderer for the real IME and the interactive settings preview. */
@android.annotation.SuppressLint("ViewConstructor") // Programmatic-only view: requires explicit input callbacks.
class KeyboardPanel(
    context: Context,
    private val prefs: Preferences,
    private val state: KeyboardState,
    private val commit: (String) -> Unit,
    private val command: (Command) -> Unit,
    private val sensitive: Boolean = false,
    private val enterLabel: String = "↵",
    private val chooseSuggestion: (String) -> Unit = {},
    private val glideEnabled: Boolean = false,
    private val commitGlide: (List<GlidePoint>, Map<Char, GlidePoint>) -> Unit = { _, _ -> },
    private val choosePlacement: ((KeyboardPlacement) -> Unit)? = null
) : LinearLayout(context) {
    private var keyTypeface = android.graphics.Typeface.DEFAULT
    private val numeric get() = state.layer == Layer.NUMBER || state.layer == Layer.PHONE
    private val letterButtons = mutableListOf<Button>()
    private val candidateButtons = mutableListOf<Button>()
    private var shiftButton: InstantKey? = null
    private var voiceButton: Button? = null
    private var voiceRow: LinearLayout? = null
    private var voiceSummary: android.widget.TextView? = null
    private var voicePreview = ""
    private var toolsRow: LinearLayout? = null
    private var candidatesRow: LinearLayout? = null
    private var placementRow: LinearLayout? = null
    private var choosingPlacement = false
    private var cachedCandidates = emptyList<String>()
    private var renderedShift = false
    private var voiceStatus = context.getString(R.string.voice_idle)
    private var ambientDrawable: AmbientDrawable? = null
    private var lastTypingKey: InstantKey? = null
    private var alternativesPopup: PopupWindow? = null
    private val typingRows = mutableListOf<LinearLayout>()
    private val touchRouter = KeyboardTouchRouter(this, ::keyAt) { lastTypingKey?.confirmPendingTap() }

    private val canGlide get() = glideEnabled && state.layer == Layer.LETTERS && state.language.supportsGlide
    private var glideOrigin: InstantKey? = null
    private var gliding = false
    private var rejectGlide = false
    private val glidePoints = ArrayList<GlidePoint>(64)
    private val glidePath = Path()
    private val glidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = prefs.keyboardAccent.color ?: prefs.palette.ink
        alpha = 175
        style = Paint.Style.STROKE
        strokeWidth = context.dp(4).toFloat()
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    init {
        orientation = VERTICAL
        // RU/EN key positions stay physical even when the surrounding system UI is RTL.
        layoutDirection = LAYOUT_DIRECTION_LTR
        isMotionEventSplittingEnabled = true
        roundedOutline(24)
        render()
    }

    private fun row(typing: Boolean = false, header: android.widget.FrameLayout? = null): LinearLayout = LinearLayout(context).also {
        it.orientation = HORIZONTAL
        it.isMotionEventSplittingEnabled = true
        it.isBaselineAligned = false
        it.gravity = android.view.Gravity.CENTER_VERTICAL
        if (header == null) addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        else header.addView(it, android.widget.FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        if (typing) typingRows.add(it)
    }

    private fun keyAt(x: Float, y: Float): InstantKey? {
        if (x < 0 || x >= width || y < 0 || y >= height || typingRows.isEmpty()) return null
        val first = typingRows.first()
        if (indexOfChild(first) > 0 && y < first.top) return null
        val row = typingRows.minByOrNull { maxOf(it.top - y, 0f, y - it.bottom) } ?: return null
        var nearest: InstantKey? = null
        var distance = Float.MAX_VALUE
        for (index in 0 until row.childCount) {
            val key = row.getChildAt(index) as? InstantKey ?: continue
            if (!key.isEnabled || key.visibility != VISIBLE) continue
            val delta = maxOf(row.left + key.left - x, 0f, x - row.left - key.right)
            if (delta < distance) { nearest = key; distance = delta }
        }
        return nearest
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (routeGlide(event)) return true
        return touchRouter.dispatch(event) ?: super.dispatchTouchEvent(event)
    }

    private fun routeGlide(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                clearGlide()
                glideOrigin = keyAt(event.x, event.y)?.takeIf {
                    canGlide && it.glideLetter != null && !it.instant && alternativesPopup == null
                }
                if (glideOrigin != null) addGlidePoint(event.x, event.y)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (gliding) rejectGlide = true else clearGlide()
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> if (gliding || glideOrigin != null) {
                if (!rejectGlide) {
                    for (i in 0 until event.historySize) addGlidePoint(event.getHistoricalX(i), event.getHistoricalY(i))
                    addGlidePoint(event.x, event.y)
                    val origin = glideOrigin
                    if (!gliding && origin?.canStartGlide == true && alternativesPopup == null &&
                        keyAt(event.x, event.y)?.let { it !== origin && it.glideLetter != null } == true &&
                        glidePoints.first().distanceSquared(glidePoints.last()) >= (origin.width * 0.65f).let { it * it }) {
                        gliding = true
                        touchRouter.cancel()
                    }
                }
                if (gliding) {
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        if (!rejectGlide) submitGlide()
                        clearGlide()
                    } else invalidate()
                    return true
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) clearGlide()
            }
            MotionEvent.ACTION_CANCEL -> {
                val handled = gliding
                clearGlide()
                return handled
            }
        }
        return gliding
    }

    private fun addGlidePoint(x: Float, y: Float) {
        val point = GlidePoint(x, y)
        val previous = glidePoints.lastOrNull()
        if (previous != null && previous.distanceSquared(point) < 4f) return
        if (glidePoints.size == 256) { rejectGlide = true; return }
        if (previous == null) glidePath.moveTo(x, y) else glidePath.lineTo(x, y)
        glidePoints.add(point)
    }

    private fun submitGlide() {
        val scale = 10f / width.coerceAtLeast(1)
        val layout = buildMap {
            letterButtons.forEach { view ->
                val key = view as InstantKey
                val letter = key.glideLetter ?: return@forEach
                val row = key.parent as LinearLayout
                put(letter, GlidePoint((row.x + key.x + key.width / 2f) * scale,
                    (row.y + key.y + key.height / 2f) * scale))
            }
        }
        commitGlide(glidePoints.map { GlidePoint(it.x * scale, it.y * scale) }, layout)
    }

    private fun clearGlide() {
        if (gliding) invalidate()
        glideOrigin = null
        gliding = false
        rejectGlide = false
        glidePoints.clear()
        glidePath.rewind()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (gliding) canvas.drawPath(glidePath, glidePaint)
    }

    private fun key(row: LinearLayout, text: String, weight: Float = 1f, accent: Boolean = false,
                    description: String = text, immediate: Boolean = false, typing: Boolean = immediate,
                    icon: Int? = null, deleteKey: Boolean = false, onPress: () -> Unit): InstantKey {
        val theme = prefs.palette
        val accentColor = if (accent) prefs.keyboardAccent.color else null
        val fill = when {
            accentColor != null -> accentColor
            deleteKey -> theme.deleteAccent
            accent -> theme.accent
            prefs.ambient -> (theme.key and 0x00FFFFFF) or 0xD9000000.toInt()
            else -> theme.key
        }
        val ink = when {
            accentColor != null -> prefs.keyboardAccent.ink
            deleteKey -> theme.deleteAccentInk
            accent -> theme.accentInk
            else -> theme.ink
        }
        val button = context.action(text, fill, ink, prefs.radius)
        button.background = keyBackground(fill)
        if (icon != null) {
            button.toolbarIcon = context.getDrawable(icon)?.mutate()?.apply { setTint(ink) }
        } else {
            button.typeface = keyTypeface
            val fontSize = if (text.length > 4) 12 else prefs.fontSize
            button.textSize = fontSize.toFloat()
            button.setAutoSizeTextTypeUniformWithConfiguration(10, maxOf(12, fontSize), 1,
                android.util.TypedValue.COMPLEX_UNIT_SP)
        }
        button.contentDescription = description
        button.instant = immediate && prefs.instantInput
        button.immediateRelease = !button.instant && (typing || prefs.instantInput)
        if (typing) button.onTypingTouch = {
            // Resolve the earlier tap before a second finger can type ahead of it.
            lastTypingKey?.confirmPendingTap()
            lastTypingKey = it
        }
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val height = if (landscape && resources.configuration.smallestScreenWidthDp < 600) prefs.landscapeHeight else prefs.keyHeight
        row.addView(button, LayoutParams(0, context.dp(height), weight).apply { setMargins(context.dp(prefs.keyGap), context.dp(3), context.dp(prefs.keyGap), context.dp(3)) })
        val haptics = prefs.haptics
        button.setOnClickListener {
            onPress()
            if (haptics) button.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
        return button
    }

    private fun highlight(button: Button) {
        button.background = keyBackground(prefs.palette.functionKey)
    }

    private fun keyBackground(fill: Int): StateListDrawable {
        val radius = context.dp(prefs.radius).toFloat()
        fun pressedChannel(channel: Int) = (channel * 4 + 127) / 5
        val pressed = Color.argb(Color.alpha(fill), pressedChannel(Color.red(fill)),
            pressedChannel(Color.green(fill)), pressedChannel(Color.blue(fill)))
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), rounded(pressed, radius))
            addState(intArrayOf(), rounded(fill, radius))
        }
    }

    private fun tool(line: LinearLayout, icon: Int, label: String, onPress: () -> Unit): InstantKey {
        return key(line, "", description = label, icon = icon, onPress = onPress).apply {
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x337F7F7F), null,
                rounded(android.graphics.Color.WHITE, context.dp(24).toFloat()))
            layoutParams.height = context.dp(48)
        }
    }

    private fun placementTool(line: LinearLayout) {
        if (choosePlacement == null) return
        tool(line, R.drawable.tool_placement, context.getString(R.string.keyboard_mode)) {
            choosingPlacement = !choosingPlacement
            updateHeader()
        }
    }

    private fun placementChoices(header: android.widget.FrameLayout) {
        val select = choosePlacement ?: return
        val line = row(header = header).also { placementRow = it }
        KeyboardPlacement.entries.forEach { mode ->
            val button = key(line, context.getString(mode.label), accent = prefs.placement == mode) {
                choosingPlacement = false
                updateHeader()
                select(mode)
            }
            button.isSelected = mode == prefs.placement
            button.layoutParams.height = context.dp(48)
        }
    }

    private fun showLanguages(anchor: android.view.View) {
        android.widget.PopupMenu(context, anchor).apply {
            prefs.enabledLanguages.forEachIndexed { index, language ->
                menu.add(0, index + 1, index, prefs.layoutTitle(language)).apply {
                    isCheckable = true
                    isChecked = state.language == language
                    setOnMenuItemClickListener { changeLanguage(language); true }
                }
            }
            menu.setGroupCheckable(0, true, true)
            show()
        }
    }

    private fun changeLanguage(language: Language) {
        if (state.language == language) return
        state.language = language
        state.importedLayout = if (language == Language.CUSTOM) prefs.loadImportedLayout() else null
        state.updateAutomaticShift(state.shift)
        prefs.language = language
        command(Command.LANGUAGE)
        render()
    }

    private fun alternateSymbols(char: String): List<String> {
        if (state.layer != Layer.LETTERS) return emptyList()
        return when (char.lowercase(state.language.locale)) {
            "e" -> listOf("é", "è", "ê", "ë")
            "a" -> listOf("á", "à", "â", "ä", "æ")
            "i" -> listOf("í", "ì", "î", "ï")
            "o" -> listOf("ó", "ò", "ô", "ö", "ø", "œ")
            "u" -> listOf("ú", "ù", "û", "ü")
            "n" -> listOf("ñ")
            "c" -> listOf("ç")
            "е" -> listOf("ё")
            "ь" -> listOf("ъ")
            "क", "ख" -> listOf("क्ष", "क़")
            "त", "थ" -> listOf("त्र")
            "ज", "झ" -> listOf("ज्ञ", "ज़")
            "श", "स" -> listOf("श्र")
            "र", "ऋ" -> listOf("ृ", "ॄ", "ऱ")
            "ड", "ढ" -> listOf("ड़", "ढ़")
            "प", "फ" -> listOf("फ़")
            else -> emptyList()
        }
    }

    private fun addAlternatives(button: InstantKey, values: List<String>) {
        if (values.isEmpty()) return
        button.setOnLongClickListener {
            showAlternatives(button, values)
            true
        }
    }

    private fun showAlternatives(anchor: InstantKey, values: List<String>) {
        if (!anchor.isAttachedToWindow) return
        alternativesPopup?.dismiss()
        val theme = prefs.palette
        val padding = context.dp(6)
        val cellSize = context.dp(48)
        val columns = ((width - 2 * padding) / cellSize).coerceIn(1, values.size)
        val choices = values.chunked(columns)
        val popupWidth = columns * cellSize + 2 * padding
        val popupHeight = choices.size * cellSize + 2 * padding
        val radius = maxOf(16, prefs.radius)
        val surface = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(padding, padding, padding, padding)
        }
        val popup = PopupWindow(surface, popupWidth, popupHeight, true).apply {
            setBackgroundDrawable(rounded(theme.canvas, context.dp(radius).toFloat()).apply {
                setStroke(context.dp(1), theme.functionKey)
            })
            elevation = context.dp(6).toFloat()
            inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
            isOutsideTouchable = true
            setOnDismissListener { alternativesPopup = null }
        }
        choices.forEach { options ->
            val line = LinearLayout(context).apply { gravity = Gravity.CENTER }
            options.forEach { alternative ->
                val value = if (state.language != Language.CUSTOM && state.shift) state.upper(alternative) else alternative
                val option = context.action(value, theme.key, theme.ink, radius / 2).apply {
                    textSize = 19f
                    setAutoSizeTextTypeUniformWithConfiguration(12, 19, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
                    background = InsetDrawable(background, context.dp(2))
                    setOnClickListener {
                        popup.dismiss()
                        state.afterCommit()
                        commit(value)
                        updateCase()
                    }
                }
                line.addView(option, LayoutParams(cellSize, cellSize))
            }
            surface.addView(line, LayoutParams(LayoutParams.MATCH_PARENT, cellSize))
        }
        val anchorBounds = Rect(0, 0, anchor.width, anchor.height)
        offsetDescendantRectToMyCoords(anchor, anchorBounds)
        val left = (anchorBounds.centerX() - popupWidth / 2).coerceIn(0, maxOf(0, width - popupWidth))
        alternativesPopup = popup
        popup.showAsDropDown(anchor, left - anchorBounds.left, -anchor.height - popupHeight - context.dp(6), Gravity.START)
    }

    private fun addEnterKey(line: LinearLayout, weight: Float) {
        val icon = when (enterLabel) {
            "↵" -> R.drawable.key_enter
            "→" -> R.drawable.key_go
            else -> null
        }
        key(line, enterLabel, weight, accent = true, description = context.getString(R.string.enter_label, enterLabel),
            typing = true, icon = icon) { command(Command.ENTER) }.iconSizeDp = 26
    }

    private fun addDeleteKey(line: LinearLayout) {
        key(line, "⌫", 1.2f, accent = true, description = context.getString(R.string.delete_character),
            immediate = true, icon = R.drawable.key_backspace, deleteKey = true) { command(Command.DELETE) }.apply {
            repeatDelete = true
            iconSizeDp = 28
        }
    }

    fun updateSuggestions(values: List<String>) {
        if (cachedCandidates == values) return
        cachedCandidates = values
        updateHeader()
    }

    private fun updateHeader() {
        val values = cachedCandidates
        val speaking = voiceStatus != context.getString(R.string.voice_idle) && voiceRow != null
        val show = values.isNotEmpty() && candidatesRow != null
        val choosing = choosingPlacement && placementRow != null && !speaking
        candidatesRow?.visibility = if (show && !speaking && !choosing) VISIBLE else INVISIBLE
        toolsRow?.visibility = if (speaking || show || choosing) INVISIBLE else VISIBLE
        placementRow?.visibility = if (choosing) VISIBLE else INVISIBLE
        voiceRow?.visibility = if (speaking) VISIBLE else INVISIBLE
        candidateButtons.forEachIndexed { index, button ->
            val text = values.getOrNull(index).orEmpty()
            val enabled = index < values.size
            if (button.text == text && button.isEnabled == enabled && button.contentDescription != null) return@forEachIndexed
            if (button.text != text) button.text = text
            if (button.isEnabled != enabled) button.isEnabled = enabled
            val description = if (enabled) context.getString(R.string.suggestion_label, text)
                else context.getString(R.string.no_suggestion)
            if (button.contentDescription != description) button.contentDescription = description
        }
    }
    fun updateVoice(status: String) {
        voiceStatus = status
        voiceSummary?.text = voicePreview.ifBlank { status }
        if (status == context.getString(R.string.voice_idle) || status == context.getString(R.string.voice_wait)) {
            ambientDrawable?.clearVoiceLevel()
        }
        voiceButton?.apply {
            contentDescription = context.getString(R.string.voice_status, status)
            isActivated = status != context.getString(R.string.voice_idle)
            (this as InstantKey).toolbarIcon?.setTint(
                if (status == context.getString(R.string.voice_idle)) prefs.palette.ink
                else prefs.keyboardAccent.color ?: prefs.palette.voiceAccent)
            invalidate()
        }
        updateHeader()
    }
    fun updateVoicePreview(text: String) {
        voicePreview = text
        voiceSummary?.text = text.ifBlank { voiceStatus }
    }
    fun updateVoiceLevel(rmsDb: Float) { ambientDrawable?.updateVoiceLevel(rmsDb) }
    fun updateCase() {
        if (state.layer != Layer.LETTERS) return
        if (renderedShift != state.shift) {
            renderedShift = state.shift
            state.rows().flatten().forEachIndexed { i, text ->
                letterButtons.getOrNull(i)?.let {
                    it.text = text
                    it.contentDescription = text
                    if (canGlide && !state.language.usesCase) {
                        val key = it as InstantKey
                        key.glideLetter = text.singleOrNull()?.takeIf(Char::isLetter)
                    }
                }
            }
        }
        updateShiftIcon()
    }

    private fun updateShiftIcon() {
        val button = shiftButton ?: return
        val icon = when {
            state.capsLock -> R.drawable.shift_caps
            state.shift -> R.drawable.shift_on
            else -> R.drawable.shift_outline
        }
        if (button.tag == icon) return
        button.tag = icon
        button.text = when { state.capsLock -> "⇪"; state.shift -> "⬆"; else -> "↑" }
        button.contentDescription = context.getString(when {
            state.capsLock -> R.string.caps_active
            state.shift -> R.string.shift_active
            else -> R.string.shift_help
        })
        val customAccent = prefs.keyboardAccent
        val accentColor = if (state.shift || state.capsLock) {
            customAccent.color ?: prefs.palette.shiftAccent
        } else null
        if (accentColor != null) button.background = keyBackground(accentColor) else highlight(button)
        button.toolbarIcon = context.getDrawable(icon)?.mutate()?.apply {
            val ink = when {
                accentColor == null -> prefs.palette.ink
                customAccent.color != null -> customAccent.ink
                else -> Color.WHITE
            }
            setTint(ink)
        }
        button.invalidate()
    }
    private fun effectVisibility() {
        ambientDrawable?.running = isAttachedToWindow && windowVisibility == VISIBLE && isShown && android.animation.ValueAnimator.areAnimatorsEnabled()
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); effectVisibility() }
    override fun onDetachedFromWindow() {
        alternativesPopup?.dismiss()
        touchRouter.cancel()
        ambientDrawable?.running = false
        super.onDetachedFromWindow()
    }
    override fun onWindowVisibilityChanged(visibility: Int) { super.onWindowVisibilityChanged(visibility); effectVisibility() }
    override fun onVisibilityChanged(changedView: android.view.View, visibility: Int) { super.onVisibilityChanged(changedView, visibility); effectVisibility() }

    fun render() {
        alternativesPopup?.dismiss()
        touchRouter.cancel()
        typingRows.clear()
        clearGlide()
        lastTypingKey = null
        renderedShift = state.shift
        state.compactRussian = prefs.compactRussian
        keyTypeface = KeyboardFonts.resolve(context, prefs.keyboardFont)
        removeAllViews()
        letterButtons.clear(); candidateButtons.clear(); shiftButton = null; voiceButton = null; toolsRow = null; candidatesRow = null
        voiceRow = null; voiceSummary = null; placementRow = null
        choosingPlacement = false
        ambientDrawable?.running = false
        setPadding(context.dp(4), context.dp(6), context.dp(4), context.dp(8))
        ambientDrawable = if (prefs.ambient) AmbientDrawable(prefs.palette.canvas) else null
        background = ambientDrawable ?: rounded(prefs.palette.canvas, context.dp(20).toFloat())
        effectVisibility()
        val showCandidates = (prefs.suggestions || canGlide) && !sensitive && !numeric && state.layer != Layer.EMOJI
        val header = if (prefs.toolbar || showCandidates) android.widget.FrameLayout(context).also {
            // All rows share a slot, so toggling visibility never removes a row from layout.
            addView(it, LayoutParams(LayoutParams.MATCH_PARENT, context.dp(48) + 2 * context.dp(3)))
        } else null
        if (prefs.toolbar) {
            val tools = row(header = header).also { toolsRow = it }
            if (!sensitive && !numeric) {
                tool(tools, R.drawable.tool_emoji, context.getString(R.string.emoji)) {
                    state.layer = if (state.layer == Layer.EMOJI) Layer.LETTERS else Layer.EMOJI
                    render()
                }
                tool(tools, R.drawable.tool_paste, context.getString(R.string.paste)) { command(Command.PASTE) }
            }
            placementTool(tools)
            tool(tools, R.drawable.tool_settings, context.getString(R.string.settings)) { command(Command.SETTINGS) }
            if (!sensitive && !numeric) {
                voiceButton = tool(tools, R.drawable.tool_mic, context.getString(R.string.voice_input)) { command(Command.VOICE) }
                updateVoice(voiceStatus)
            }
        }
        if (prefs.toolbar && !sensitive && !numeric) {
            val listening = row(header = header).also { voiceRow = it; it.visibility = INVISIBLE }
            voiceSummary = android.widget.TextView(context).apply {
                text = voicePreview.ifBlank { voiceStatus }
                textSize = 14f
                setTextColor(prefs.palette.ink)
                gravity = android.view.Gravity.CENTER_VERTICAL
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
                setPadding(context.dp(8), 0, context.dp(8), 0)
            }.also { listening.addView(it, LayoutParams(0, context.dp(48) + 2 * context.dp(3), 4f)) }
            tool(listening, R.drawable.tool_mic, context.getString(R.string.voice_stop)) { command(Command.VOICE) }
                .toolbarIcon?.setTint(prefs.keyboardAccent.color ?: prefs.palette.voiceAccent)
        }
        if (showCandidates) {
            val candidates = row(header = header).also { candidatesRow = it }
            if (prefs.toolbar) placementTool(candidates)
            tool(candidates, R.drawable.tool_settings, context.getString(R.string.settings)) { command(Command.SETTINGS) }
            repeat(3) { index ->
                val button = key(candidates, "") { cachedCandidates.getOrNull(index)?.let(chooseSuggestion) }
                button.textSize = 14f
                button.layoutParams.height = context.dp(48)
                button.background = rounded(android.graphics.Color.TRANSPARENT, 0f)
                candidateButtons.add(button)
            }
        }
        if (prefs.toolbar && header != null) placementChoices(header)
        updateHeader()
        val rows = state.rows()
        val hasImportedNumberRow = state.language == Language.CUSTOM && state.importedLayout?.rows?.size == 4
        if (prefs.numbers && state.layer == Layer.LETTERS && !hasImportedNumberRow) {
            val numbers = row(typing = true)
            "1234567890".forEach { char -> key(numbers, char.toString(), immediate = true) { commit(char.toString()) } }
        }
        val bodyStart = childCount
        if (state.layer == Layer.EMOJI) {
            val height = if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE && resources.configuration.smallestScreenWidthDp < 600) prefs.landscapeHeight else prefs.keyHeight
            val rowHeight = context.dp(height) + 2 * context.dp(3)
            addView(emojiPicker(context, prefs.palette, rowHeight * (if (prefs.numbers) 4 else 3), commit))
        }
        rows.forEachIndexed { index, chars ->
            val line = row(typing = true)
            if (index == rows.lastIndex && state.layer == Layer.LETTERS) {
                shiftButton = key(line, "↑", 1.3f, typing = true) {
                    state.toggleShift(); updateCase()
                }.apply {
                    iconSizeDp = 28
                    setOnLongClickListener { state.lockCaps(); updateCase(); true }
                }
                updateShiftIcon()
            }
            if (index == 2 && state.layer in listOf(Layer.SYMBOLS, Layer.SYMBOLS_MORE)) {
                val more = state.layer == Layer.SYMBOLS
                key(line, if (more) "=\\<" else "?123", 1.3f,
                    description = context.getString(if (more) R.string.more_symbols else R.string.common_symbols)) {
                    state.layer = if (more) Layer.SYMBOLS_MORE else Layer.SYMBOLS
                    render()
                }.apply { highlight(this) }
            }
            chars.forEachIndexed { column, char ->
                lateinit var button: InstantKey
                val extras = if (state.layer == Layer.LETTERS && state.language == Language.CUSTOM)
                    state.importedAlternatives(index, column) else alternateSymbols(char)
                val glideKey = canGlide && char.any(Char::isLetter)
                button = key(line, char, immediate = !glideKey && extras.isEmpty(), typing = true) {
                    val value = button.text.toString()
                    state.afterCommit()
                    commit(value)
                    updateCase()
                }
                if (glideKey) button.glideLetter = char.lowercase(state.language.locale).singleOrNull()
                addAlternatives(button, extras)
                letterButtons.add(button)
            }
        }
        if (state.layer != Layer.EMOJI) {
            addDeleteKey(getChildAt(childCount - 1) as LinearLayout)
        }
        val bottom = row(typing = true)
        if (numeric) {
            addEnterKey(bottom, 1f)
            return
        }
        key(bottom, if (state.layer == Layer.LETTERS) "?123" else "ABC", 1.2f) {
            state.layer = if (state.layer == Layer.LETTERS) Layer.SYMBOLS else Layer.LETTERS; render()
        }.apply {
            prefs.palette.shiftAccent?.let { blue ->
                background = keyBackground(blue)
                setTextColor(Color.WHITE)
            }
        }
        addAlternatives(key(bottom, ",", typing = true) { commit(",") }, listOf(";", ":", "«", "»"))
        val enabled = prefs.enabledLanguages
        val canSwitch = enabled.size > 1
        val languageButton = canSwitch && prefs.languageSwitch == LanguageSwitch.BUTTON
        if (languageButton) {
            val next = enabled[(enabled.indexOf(state.language) + 1) % enabled.size]
            key(bottom, "", 0.9f,
                description = context.getString(R.string.switch_to_language, prefs.layoutTitle(next)),
                immediate = true, icon = R.drawable.key_globe) { changeLanguage(next) }
        }
        val swipeLanguage = canSwitch && prefs.languageSwitch == LanguageSwitch.SPACE_SWIPE
        val spaceDescription = when {
            swipeLanguage -> context.getString(R.string.space_swipe_help, state.layoutTitle)
            else -> context.getString(R.string.space_button_help)
        }
        val space = key(bottom, state.language.space,
            if (languageButton) 2.7f else 3.6f,
            description = spaceDescription, typing = true) { commit(" ") }
        space.spaceLegend = true
        space.moveCursor = { command(if (it < 0) Command.LEFT else Command.RIGHT) }
        if (swipeLanguage) space.onHeldSwipe = { direction ->
            val currentIndex = enabled.indexOf(state.language)
            val nextIndex = (currentIndex + direction + enabled.size) % enabled.size
            changeLanguage(enabled[nextIndex])
        }
        space.accessibilityDelegate = object : android.view.View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(
                host: android.view.View,
                info: android.view.accessibility.AccessibilityNodeInfo
            ) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                if (swipeLanguage) info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                    R.id.action_choose_language, context.getString(R.string.keyboard_languages)))
                info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                    R.id.action_cursor_left, context.getString(R.string.cursor_left)))
                info.addAction(android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction(
                    R.id.action_cursor_right, context.getString(R.string.cursor_right)))
            }

            override fun performAccessibilityAction(host: android.view.View, action: Int, args: android.os.Bundle?): Boolean {
                when (action) {
                    R.id.action_choose_language -> if (swipeLanguage) showLanguages(space) else return false
                    R.id.action_cursor_left -> command(Command.LEFT)
                    R.id.action_cursor_right -> command(Command.RIGHT)
                    else -> return super.performAccessibilityAction(host, action, args)
                }
                return true
            }
        }
        addAlternatives(key(bottom, ".", typing = true) { commit(".") }, listOf("…", "!", "?", "—", "/"))
        if (state.layer == Layer.EMOJI) addDeleteKey(bottom)
        addEnterKey(bottom, 1.3f)
        if (state.layer in listOf(Layer.SYMBOLS, Layer.SYMBOLS_MORE) && (prefs.numbers || hasImportedNumberRow)) {
            // Distribute the missing letter-mode number row, including its margins, in pixels.
            // Keep the toolbar and navigation area at their original sizes.
            val layout = bottom.getChildAt(0).layoutParams as LayoutParams
            val extra = layout.height + layout.topMargin + layout.bottomMargin
            val rowCount = childCount - bodyStart
            for (index in 0 until rowCount) {
                val line = getChildAt(bodyStart + index) as LinearLayout
                val increase = extra * (index + 1) / rowCount - extra * index / rowCount
                for (column in 0 until line.childCount) line.getChildAt(column).layoutParams.height += increase
            }
        }
    }
}
