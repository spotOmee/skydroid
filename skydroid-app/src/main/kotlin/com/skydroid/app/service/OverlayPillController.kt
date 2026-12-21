package com.skydroid.app.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.skydroid.app.session.AppearanceMode
import com.skydroid.app.session.AppPreferences
import com.skydroid.app.session.SessionController
import com.skydroid.app.session.SessionUiState
import com.skydroid.protocol.AgentPhase

/**
 * Draggable & resizable monochromatic **Floating Bubble** overlay:
 * - Light mode: off-white glass + black ink + Apple Orange (#FF9500) accent
 * - Dark mode: true dark cool-grey glass + white ink + Apple Green (#30D158) accent
 */
class OverlayPillController(
    private val context: Context,
    private val session: SessionController,
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var root: LinearLayout? = null
    private var bubbleCard: LinearLayout? = null
    private var titleView: TextView? = null
    private var modeChip: TextView? = null
    private var actionBtn: TextView? = null
    private var detailView: TextView? = null
    private var handleBar: View? = null
    private var resizeHandle: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var expanded = false
    private var currentScale = 1.0f

    fun show(state: SessionUiState) {
        handler.post {
            if (!Settings.canDrawOverlays(context)) return@post
            currentScale = state.bubbleScale
            if (root != null) {
                applyScale(currentScale)
                render(state)
                return@post
            }
            val layout = buildView()
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(40)
            }
            bubbleCard?.let { attachDrag(it, lp) }
            resizeHandle?.let { attachResize(it) }
            root = layout
            params = lp
            try {
                wm.addView(layout, lp)
                applyScale(currentScale)
                render(state)
            } catch (_: Throwable) {
                root = null
            }
        }
    }

    fun update(state: SessionUiState) {
        handler.post {
            if (root != null) {
                if (state.bubbleScale != currentScale) {
                    currentScale = state.bubbleScale
                    applyScale(currentScale)
                }
                render(state)
            }
        }
    }

    fun updateScale(scale: Float) {
        handler.post {
            currentScale = scale.coerceIn(AppPreferences.MIN_BUBBLE_SCALE, AppPreferences.MAX_BUBBLE_SCALE)
            if (root != null) {
                applyScale(currentScale)
            }
        }
    }

    fun hide() {
        handler.post {
            root?.let {
                try {
                    wm.removeView(it)
                } catch (_: Throwable) {
                    // Already detached.
                }
            }
            root = null
            bubbleCard = null
            resizeHandle = null
            handleBar = null
        }
    }

    private fun isDark(mode: AppearanceMode): Boolean = when (mode) {
        AppearanceMode.LIGHT -> false
        AppearanceMode.DARK -> true
        AppearanceMode.SYSTEM -> {
            val mask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            mask == Configuration.UI_MODE_NIGHT_YES
        }
    }

    @SuppressLint("SetTextI18n")
    private fun buildView(): LinearLayout {
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(24).toFloat()
        }
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            elevation = dp(10).toFloat()
        }
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context)
        val mode = TextView(context).apply {
            background = GradientDrawable()
            contentDescription = "Switch mode"
            setOnClickListener { session.cycleQuickMode() }
        }
        val btn = TextView(context)
        val detail = TextView(context).apply {
            maxLines = 2
            visibility = View.GONE
        }
        topRow.addView(title)
        topRow.addView(mode)
        topRow.addView(btn)
        card.addView(topRow)
        card.addView(detail)

        val handleContainer = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            contentDescription = "Drag vertically to resize bubble"
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        val bar = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(4).toFloat()
            }
        }
        handleContainer.addView(bar, LinearLayout.LayoutParams(dp(38), dp(4)))

        wrapper.addView(card)
        wrapper.addView(handleContainer)

        bubbleCard = card
        titleView = title
        modeChip = mode
        actionBtn = btn
        detailView = detail
        handleBar = bar
        resizeHandle = handleContainer
        return wrapper
    }

    private fun applyScale(s: Float) {
        val card = bubbleCard ?: return
        (card.background as? GradientDrawable)?.cornerRadius = dpF(24f * s)
        card.setPadding(dp(14f * s), dp(8f * s), dp(14f * s), dp(8f * s))
        titleView?.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f * s)
            setPadding(0, 0, dp(10f * s), 0)
        }
        modeChip?.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f * s)
            setPadding(dp(8f * s), dp(3f * s), dp(8f * s), dp(3f * s))
            (background as? GradientDrawable)?.cornerRadius = dpF(12f * s)
        }
        actionBtn?.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f * s)
            setPadding(dp(10f * s), dp(3f * s), dp(10f * s), dp(3f * s))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(8f * s) }
            (background as? GradientDrawable)?.cornerRadius = dpF(12f * s)
        }
        detailView?.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f * s)
            setPadding(0, dp(4f * s), 0, 0)
        }
        val rootView = root ?: return
        val lp = params ?: return
        try {
            wm.updateViewLayout(rootView, lp)
        } catch (_: Throwable) {
            // Ignore detached view race.
        }
    }

    @SuppressLint("SetTextI18n")
    private fun render(state: SessionUiState) {
        val dark = isDark(state.appearanceMode)
        val fill = Color.parseColor(if (dark) "#EB1C1C1E" else "#F2FFFFFF")
        val ink = Color.parseColor(if (dark) "#FFFFFF" else "#000000")
        val inkMuted = Color.parseColor(if (dark) "#AEAEB2" else "#52525B")
        val accent = Color.parseColor(if (dark) "#30D158" else "#FF9500")
        val accentText = Color.parseColor(if (dark) "#30D158" else "#A85000")
        val accentSoft = Color.parseColor(if (dark) "#2630D158" else "#1FFF9500")
        val danger = Color.parseColor(if (dark) "#FF453A" else "#D70015")
        val handle = Color.parseColor(if (dark) "#8E8E93" else "#AEAEB2")

        val strokeColor = if (state.phase == AgentPhase.ERROR) danger else accent
        (bubbleCard?.background as? GradientDrawable)?.apply {
            setColor(fill)
            setStroke(dp(1.2f * currentScale), strokeColor)
        }
        titleView?.apply {
            setTextColor(ink)
            text = if (state.countdown != null) "${state.label} ${state.countdown}s" else state.label
        }
        modeChip?.apply {
            setTextColor(accentText)
            (background as? GradientDrawable)?.setColor(accentSoft)
            text = state.engineMode.shortTitle
        }
        (handleBar?.background as? GradientDrawable)?.setColor(handle)

        actionBtn?.apply {
            if (state.countdown != null) {
                setTextColor(Color.BLACK)
                text = "Cancel"
                background = GradientDrawable().apply {
                    cornerRadius = dpF(12f * currentScale)
                    setColor(accent)
                }
                setOnClickListener { session.cancelConfirmation() }
            } else {
                setTextColor(Color.WHITE)
                text = "Stop"
                background = GradientDrawable().apply {
                    cornerRadius = dpF(12f * currentScale)
                    setColor(danger)
                }
                setOnClickListener { session.stop() }
            }
        }
        detailView?.apply {
            setTextColor(inkMuted)
            val showDetail = expanded || state.countdown != null || state.phase == AgentPhase.ERROR
            visibility = if (showDetail && state.heard.isNotBlank()) View.VISIBLE else View.GONE
            text = state.heard
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDrag(view: View, lp: WindowManager.LayoutParams) {
        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = lp.x
                    initY = lp.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (kotlin.math.abs(dx) > 6 || kotlin.math.abs(dy) > 6) moved = true
                    lp.x = initX + dx
                    lp.y = initY + dy
                    try {
                        root?.let { wm.updateViewLayout(it, lp) }
                    } catch (_: Throwable) {
                        // Ignore.
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        expanded = !expanded
                        render(session.state.value)
                    }
                    true
                }
                else -> false
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachResize(handle: View) {
        var startY = 0f
        var startScale = 1.0f
        handle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startY = event.rawY
                    startScale = currentScale
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val deltaDp = (event.rawY - startY) / context.resources.displayMetrics.density
                    val next = (startScale + deltaDp / 160f)
                        .coerceIn(AppPreferences.MIN_BUBBLE_SCALE, AppPreferences.MAX_BUBBLE_SCALE)
                    currentScale = next
                    applyScale(next)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    session.updateBubbleScale(currentScale)
                    true
                }
                else -> false
            }
        }
    }

    private fun dp(v: Int): Int = dpF(v.toFloat()).toInt()
    private fun dp(v: Float): Int = dpF(v).toInt()
    private fun dpF(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics)
}
