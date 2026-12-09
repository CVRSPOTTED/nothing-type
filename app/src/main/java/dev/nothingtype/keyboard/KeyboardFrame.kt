package dev.nothingtype.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import dev.nothingtype.R
import dev.nothingtype.settings.KeyboardPlacement
import dev.nothingtype.settings.Preferences
import dev.nothingtype.ui.action
import dev.nothingtype.ui.dp
import dev.nothingtype.ui.rounded
import dev.nothingtype.ui.roundedOutline

// Left/right refer to the user's physical hand, independent of reading direction.
@SuppressLint("ViewConstructor", "RtlHardcoded")
class KeyboardFrame(
    context: Context,
    private val prefs: Preferences,
    panel: View,
    onDock: () -> Unit = {}
) : FrameLayout(context) {
    private val placement = prefs.placement
    internal val floating get() = placement == KeyboardPlacement.FLOATING
    private var positionX = prefs.floatingX
    private var positionY = prefs.floatingY
    private val surface = if (floating) floatingSurface(panel, onDock) else panel

    init {
        isMotionEventSplittingEnabled = true
        layoutDirection = LAYOUT_DIRECTION_LTR
        if (!floating) {
            background = rounded(prefs.palette.canvas, context.dp(24).toFloat())
            roundedOutline(24)
        }
        val gravity = when (placement) {
            KeyboardPlacement.LEFT -> Gravity.LEFT
            KeyboardPlacement.RIGHT -> Gravity.RIGHT
            KeyboardPlacement.FLOATING -> Gravity.LEFT
            KeyboardPlacement.DOCKED -> when (prefs.alignment) {
                -1 -> Gravity.LEFT
                1 -> Gravity.RIGHT
                else -> Gravity.CENTER_HORIZONTAL
            }
        }
        addView(surface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or gravity))
        applySpacing(0, 0, 0, 0)
        setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                applySpacing(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                applySpacing(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
    }

    private fun applySpacing(left: Int, top: Int, right: Int, bottom: Int) {
        val margin = context.dp(if (floating) 8 else prefs.sideMargin)
        setPadding(left + margin, if (floating) top + margin else 0, right + margin,
            if (floating) bottom + margin else PlacementPolicy.bottomPadding(bottom, context.dp(prefs.navigationReserve)))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestApplyInsets()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = (MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight).coerceAtLeast(1)
        surface.layoutParams.width = when (placement) {
            KeyboardPlacement.DOCKED -> PlacementPolicy.keyboardWidth(available, 0, prefs.widthPercent)
            KeyboardPlacement.LEFT, KeyboardPlacement.RIGHT -> minOf(available, maxOf(available * 78 / 100, context.dp(268)))
            KeyboardPlacement.FLOATING -> minOf(available, context.dp(408), maxOf(available * 82 / 100, context.dp(272)))
        }
        val height = if (floating && MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(heightMeasureSpec), MeasureSpec.EXACTLY)
        } else heightMeasureSpec
        super.onMeasure(widthMeasureSpec, height)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (floating) applyPosition()
    }

    private val travelX get() = (width - paddingLeft - paddingRight - surface.width).coerceAtLeast(0)
    private val travelY get() = (height - paddingTop - paddingBottom - surface.height).coerceAtLeast(0)

    private fun applyPosition() {
        surface.translationX = travelX * positionX
        surface.translationY = travelY * positionY
    }

    internal fun floatingBounds(out: Rect) {
        val coordinates = IntArray(2)
        surface.getLocationInWindow(coordinates)
        out.set(coordinates[0], coordinates[1], coordinates[0] + surface.width, coordinates[1] + surface.height)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun floatingSurface(panel: View, onDock: () -> Unit): View {
        val colors = prefs.palette
        val bar = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(8), context.dp(3), context.dp(8), 0)
        }
        val grip = context.action("•••", colors.key, colors.ink, 18).apply {
            contentDescription = context.getString(R.string.keyboard_drag)
            setOnClickListener {
                positionX = 0.5f
                positionY = 0.75f
                applyPosition()
                prefs.saveFloatingPosition(positionX, positionY)
            }
        }
        bar.addView(grip, LinearLayout.LayoutParams(0, context.dp(36), 1f))
        var startX = 0f
        var startY = 0f
        var initialX = 0f
        var initialY = 0f
        var moved = false
        grip.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.rawX
                    startY = event.rawY
                    initialX = positionX
                    initialY = positionY
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - startX
                    val dy = event.rawY - startY
                    moved = moved || dx * dx + dy * dy > context.dp(4).let { it * it }
                    if (moved) {
                        if (travelX > 0) positionX = (initialX + dx / travelX).coerceIn(0f, 1f)
                        if (travelY > 0) positionY = (initialY + dy / travelY).coerceIn(0f, 1f)
                        applyPosition()
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) view.performClick()
                    else prefs.saveFloatingPosition(positionX, positionY)
                }
                MotionEvent.ACTION_CANCEL -> {
                    positionX = initialX
                    positionY = initialY
                    applyPosition()
                }
            }
            true
        }
        bar.addView(context.action("↓", colors.key, colors.ink, 18).apply {
            contentDescription = context.getString(R.string.keyboard_docked)
            setOnClickListener { onDock() }
        }, LinearLayout.LayoutParams(context.dp(48), context.dp(36)).apply { leftMargin = context.dp(4) })
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(colors.canvas, context.dp(22).toFloat()).apply {
                setStroke(context.dp(1), colors.functionKey)
            }
            roundedOutline(22)
            elevation = context.dp(6).toFloat()
            addView(bar, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(panel, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }
}
