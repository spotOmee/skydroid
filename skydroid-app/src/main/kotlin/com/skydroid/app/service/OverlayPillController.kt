package com.skydroid.app.service

import android.annotation.SuppressLint
import android.content.Context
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
import com.skydroid.app.session.AppPreferences
import com.skydroid.app.session.SessionController
import com.skydroid.app.session.SessionUiState
import com.skydroid.protocol.AgentPhase

/**
 * Draggable & resizable **Floating Bubble** overlay with live label, heard text, Stop/Cancel
 * button, one-tap Needle 3 <-> API switch chip, and a subtle drag handle underneath to scale
 * the bubble size smoothly up or down.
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
            setColor(Color.parseColor("#E80D1320"))
            setStroke(dp(1), Color.parseColor("#38BDF8"))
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
        val title = TextView(context).apply {
            setTextColor(Color.WHITE)
        }
        val mode = TextView(context).apply {
            setTextColor(Color.parseColor("#38BDF8"))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#2638BDF8"))
            }
            setOnClickListener { session.cycleQuickMode() }
        }
        val btn = TextView(context).apply {
            setTextColor(Color.WHITE)
        }
        val detail = TextView(context).apply {
            setTextColor(Color.parseColor("#CBD5E1"))
            maxLines = 2
            visibility = View.GONE
        }
        topRow.addView(title)
        topRow.addView(mode)
        topRow.addView(btn)
        card.addView(topRow)
        card.addView(detail)

        // Subtle interactive resize drag handle directly underneath the Floating Bubble.
        val handleContainer = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            setPadding(dp(18), dp(6), dp(18), dp(6))
        }
        val handleBar = View(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(4).toFloat()
                setColor(Color.parseColor("#99CBD5E1"))
            }
        }
        handleContainer.addView(handleBar, LinearLayout.LayoutParams(dp(36), dp(4)))

        wrapper.addView(card)
        wrapper.addView(handleContainer)

        bubbleCard = card
        titleView = title
        modeChip = mode
        actionBtn = btn
        detailView = detail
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
        val strokeColor = when (state.phase) {
            AgentPhase.LISTENING -> "#38BDF8"
            AgentPhase.THINKING -> "#818CF8"
            AgentPhase.ACTING -> "#60A5FA"
            AgentPhase.CONFIRMING -> "#FB923C"
            AgentPhase.DONE -> "#4ADE80"
            AgentPhase.ERROR -> "#F87171"
        }
        (bubbleCard?.background as? GradientDrawable)?.setStroke(dp(1.2f * currentScale), Color.parseColor(strokeColor))
        titleView?.text = if (state.countdown != null) "${state.label} ${state.countdown}s" else state.label
        modeChip?.text = state.engineMode.shortTitle
        actionBtn?.apply {
            if (state.countdown != null) {
                text = "Cancel"
                background = GradientDrawable().apply {
                    cornerRadius = dpF(12f * currentScale)
                    setColor(Color.parseColor("#C2410C"))
                }
                setOnClickListener { session.cancelConfirmation() }
            } else {
                text = "Stop"
                background = GradientDrawable().apply {
                    cornerRadius = dpF(12f * currentScale)
                    setColor(Color.parseColor("#B91C1C"))
                }
                setOnClickListener { session.stop() }
            }
        }
        detailView?.apply {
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
