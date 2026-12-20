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
import com.skydroid.app.session.SessionController
import com.skydroid.app.session.SessionUiState
import com.skydroid.protocol.AgentPhase

/**
 * Draggable floating status pill (Android counterpart to Stardive's Dynamic Island)
 * with live label, heard text, Stop/Cancel button, and one-tap Needle 3 <-> API switch chip.
 */
class OverlayPillController(
    private val context: Context,
    private val session: SessionController,
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val handler = Handler(Looper.getMainLooper())
    private var root: LinearLayout? = null
    private var titleView: TextView? = null
    private var modeChip: TextView? = null
    private var actionBtn: TextView? = null
    private var detailView: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private var expanded = false

    fun show(state: SessionUiState) {
        handler.post {
            if (!Settings.canDrawOverlays(context)) return@post
            if (root != null) {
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
            attachDrag(layout, lp)
            root = layout
            params = lp
            try {
                wm.addView(layout, lp)
                render(state)
            } catch (_: Throwable) {
                root = null
            }
        }
    }

    fun update(state: SessionUiState) {
        handler.post {
            if (root != null) render(state)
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
        }
    }

    @SuppressLint("SetTextI18n")
    private fun buildView(): LinearLayout {
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(24).toFloat()
            setColor(Color.parseColor("#E60D1320"))
            setStroke(dp(1), Color.parseColor("#38BDF8"))
        }
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            setPadding(dp(14), dp(8), dp(14), dp(8))
            elevation = dp(10).toFloat()
        }
        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, 0, dp(10), 0)
        }
        val mode = TextView(context).apply {
            setTextColor(Color.parseColor("#38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(8), dp(3), dp(8), dp(3))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#2638BDF8"))
            }
            setOnClickListener { session.cycleQuickMode() }
        }
        val btn = TextView(context).apply {
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setPadding(dp(10), dp(3), dp(10), dp(3))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(8) }
        }
        val detail = TextView(context).apply {
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 2
            visibility = View.GONE
            setPadding(0, dp(4), 0, 0)
        }
        topRow.addView(title)
        topRow.addView(mode)
        topRow.addView(btn)
        container.addView(topRow)
        container.addView(detail)

        titleView = title
        modeChip = mode
        actionBtn = btn
        detailView = detail
        return container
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
        (root?.background as? GradientDrawable)?.setStroke(dp(1), Color.parseColor(strokeColor))
        titleView?.text = if (state.countdown != null) "${state.label} ${state.countdown}s" else state.label
        modeChip?.text = state.engineMode.shortTitle
        actionBtn?.apply {
            if (state.countdown != null) {
                text = "Cancel"
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(Color.parseColor("#C2410C"))
                }
                setOnClickListener { session.cancelConfirmation() }
            } else {
                text = "Stop"
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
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
                        wm.updateViewLayout(view, lp)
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

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
}
