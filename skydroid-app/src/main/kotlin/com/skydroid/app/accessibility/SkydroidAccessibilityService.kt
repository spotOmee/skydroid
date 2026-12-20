package com.skydroid.app.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.DisplayMetrics
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.skydroid.protocol.Action
import com.skydroid.protocol.Observation
import com.skydroid.protocol.PhoneControl
import com.skydroid.protocol.SwipeDirection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Native Android [PhoneControl] replacing Stardive's iOS XCTest runner (`vendor/iCTRL`).
 * Provides screen reading, optional JPEG screenshot capture (API 30+), batched gesture taps,
 * text entry, IME Enter, swipes, Home, Back, and app launching with zero companion apps.
 */
class SkydroidAccessibilityService : AccessibilityService(), PhoneControl {

    private val screenshotExecutor = Executors.newSingleThreadExecutor()
    private var lastScreenshotAtMs = 0L
    private var cachedScreenshot: ByteArray? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        _instance.value = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Screen observation is pull-based on demand by AgentLoop.
    }

    override fun onInterrupt() {
        // No continuous speech feedback owned here.
    }

    override fun onDestroy() {
        if (_instance.value === this) _instance.value = null
        screenshotExecutor.shutdownNow()
        super.onDestroy()
    }

    override suspend fun observe(includeImage: Boolean): Observation {
        val sentAt = System.currentTimeMillis()
        val (width, height) = screenSizePx()
        val keyboardVisible = isKeyboardVisible()
        val (pkgName, nodes) = collectNodes()
        val elements = ElementListBuilder.build(nodes, width, height)
        val jpeg = if (includeImage) captureScreenshotJpeg() else null
        return Observation(
            jpeg = jpeg,
            width = width,
            height = height,
            elements = elements,
            appBundleID = pkgName,
            keyboardVisible = keyboardVisible,
            capturedAtMs = sentAt,
        )
    }

    override suspend fun perform(action: Action, decidedFrom: Observation) {
        val (w, h) = screenSizePx()
        when (action) {
            is Action.Tap -> {
                val el = decidedFrom.element(action.element)
                    ?: throw IllegalStateException("Element ${action.element} is not on screen.")
                dispatchTaps(listOf(el.centerX.toFloat() to el.centerY.toFloat()))
            }
            is Action.TapPoint -> dispatchTaps(listOf(action.x.toFloat() to action.y.toFloat()))
            is Action.Type -> typeIntoFocused(action.text)
            Action.Enter -> pressImeEnter()
            is Action.Swipe -> performSwipe(action.direction, w, h)
            Action.Home -> {
                if (!performGlobalAction(GLOBAL_ACTION_HOME)) {
                    throw IllegalStateException("Home action failed.")
                }
            }
            Action.Back -> {
                if (!performGlobalAction(GLOBAL_ACTION_BACK)) {
                    throw IllegalStateException("Back action failed.")
                }
            }
            is Action.Open -> {
                ensureUnlocked()
                if (!IntentDispatcher.launchApp(this, action.app)) {
                    throw IllegalStateException("Couldn't find or open \"${action.app}\".")
                }
                delay(650L)
            }
            is Action.SystemIntent -> {
                ensureUnlocked()
                if (!IntentDispatcher.dispatchSystemIntent(this, action.kind, action.value, action.extra)) {
                    throw IllegalStateException("Couldn't run system action \"${action.kind}\".")
                }
                delay(450L)
            }
            is Action.Wait -> {
                val ms = (action.seconds.coerceIn(0.0, 86_400.0) * 1000.0).toLong()
                if (ms > 0L) delay(ms)
            }
            is Action.Confirm, is Action.Say, is Action.Done -> {
                throw IllegalArgumentException("Not a phone action: $action")
            }
        }
    }

    override suspend fun performTaps(taps: List<Action>, decidedFrom: Observation) {
        val points = taps.map { tap ->
            when (tap) {
                is Action.Tap -> {
                    val el = decidedFrom.element(tap.element)
                        ?: throw IllegalStateException("Element ${tap.element} is not on screen.")
                    el.centerX.toFloat() to el.centerY.toFloat()
                }
                is Action.TapPoint -> tap.x.toFloat() to tap.y.toFloat()
                else -> throw IllegalArgumentException("Non-tap action inside performTaps: $tap")
            }
        }
        dispatchTaps(points)
    }

    private fun ensureUnlocked() {
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (km?.isKeyguardLocked == true) {
            throw IllegalStateException("Unlock your phone first.")
        }
    }

    private fun isKeyboardVisible(): Boolean =
        windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD && it.isActive } ||
            windows.any { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }

    private fun collectNodes(): Pair<String, List<RawNode>> {
        val out = mutableListOf<RawNode>()
        var pkg = ""
        val activeRoot = rootInActiveWindow
        val orderedWindows = windows
            .filter {
                it.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                    it.root?.packageName?.toString() != packageName
            }
            .sortedByDescending { if (it.isActive) 1 else 0 }

        val roots = if (orderedWindows.isNotEmpty()) {
            orderedWindows.mapNotNull { it.root }
        } else {
            listOfNotNull(activeRoot?.takeIf { it.packageName?.toString() != packageName })
        }

        for (root in roots) {
            if (pkg.isEmpty()) pkg = root.packageName?.toString().orEmpty()
            walkNode(root, depth = 0, out = out)
            if (out.size >= 400) break
        }
        return pkg to out
    }

    private fun walkNode(node: AccessibilityNodeInfo?, depth: Int, out: MutableList<RawNode>) {
        if (node == null || depth > 24 || out.size >= 400) return
        val rect = Rect()
        node.getBoundsInScreen(rect)
        if (!rect.isEmpty) {
            out.add(
                RawNode(
                    depth = depth,
                    className = node.className?.toString().orEmpty(),
                    text = node.text?.toString().orEmpty(),
                    contentDescription = node.contentDescription?.toString().orEmpty(),
                    viewId = node.viewIdResourceName.orEmpty(),
                    left = rect.left.toDouble(),
                    top = rect.top.toDouble(),
                    right = rect.right.toDouble(),
                    bottom = rect.bottom.toDouble(),
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    scrollable = node.isScrollable,
                    checkable = node.isCheckable,
                    checked = node.isChecked,
                    password = node.isPassword,
                    visibleToUser = node.isVisibleToUser,
                ),
            )
        }
        for (i in 0 until node.childCount) {
            walkNode(node.getChild(i), depth + 1, out)
            if (out.size >= 400) return
        }
    }

    private suspend fun captureScreenshotJpeg(): ByteArray? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val now = System.currentTimeMillis()
        // Respect Android's takeScreenshot cooldown (~1 s on many devices).
        if (now - lastScreenshotAtMs < 950L && cachedScreenshot != null) {
            return cachedScreenshot
        }
        return withContext(Dispatchers.Default) {
            val bytes = suspendCancellableCoroutine<ByteArray?> { cont ->
                try {
                    takeScreenshot(
                        Display.DEFAULT_DISPLAY,
                        screenshotExecutor,
                        object : TakeScreenshotCallback {
                            override fun onSuccess(result: ScreenshotResult) {
                                try {
                                    val hw = Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace)
                                    result.hardwareBuffer.close()
                                    if (hw == null) {
                                        cont.resume(null)
                                        return
                                    }
                                    val soft = hw.copy(Bitmap.Config.ARGB_8888, false)
                                    hw.recycle()
                                    val scaled = scaleDown(soft, maxSide = 1080)
                                    if (scaled !== soft) soft.recycle()
                                    val baos = ByteArrayOutputStream()
                                    scaled.compress(Bitmap.CompressFormat.JPEG, 55, baos)
                                    scaled.recycle()
                                    cont.resume(baos.toByteArray())
                                } catch (_: Throwable) {
                                    cont.resume(null)
                                }
                            }

                            override fun onFailure(errorCode: Int) {
                                // Gracefully degrade to element-list-only on FLAG_SECURE or throttling.
                                cont.resume(null)
                            }
                        },
                    )
                } catch (_: Throwable) {
                    cont.resume(null)
                }
            }
            if (bytes != null) {
                lastScreenshotAtMs = System.currentTimeMillis()
                cachedScreenshot = bytes
            }
            bytes
        }
    }

    private fun scaleDown(bitmap: Bitmap, maxSide: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val largest = maxOf(w, h)
        if (largest <= maxSide) return bitmap
        val ratio = maxSide.toFloat() / largest.toFloat()
        return Bitmap.createScaledBitmap(bitmap, (w * ratio).toInt().coerceAtLeast(1), (h * ratio).toInt().coerceAtLeast(1), true)
    }

    private suspend fun dispatchTaps(points: List<Pair<Float, Float>>) {
        if (points.isEmpty()) return
        val builder = GestureDescription.Builder()
        var startMs = 0L
        for ((x, y) in points) {
            val path = Path().apply { moveTo(x, y) }
            builder.addStroke(GestureDescription.StrokeDescription(path, startMs, 45L))
            startMs += 95L
        }
        runGesture(builder.build())
    }

    private suspend fun performSwipe(dir: SwipeDirection, w: Double, h: Double) {
        val (sx, sy, ex, ey) = when (dir) {
            SwipeDirection.UP -> listOf(w * 0.5, h * 0.72, w * 0.5, h * 0.25)
            SwipeDirection.DOWN -> listOf(w * 0.5, h * 0.28, w * 0.5, h * 0.75)
            SwipeDirection.LEFT -> listOf(w * 0.82, h * 0.5, w * 0.18, h * 0.5)
            SwipeDirection.RIGHT -> listOf(w * 0.18, h * 0.5, w * 0.82, h * 0.5)
        }
        val path = Path().apply {
            moveTo(sx.toFloat(), sy.toFloat())
            lineTo(ex.toFloat(), ey.toFloat())
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 260L))
            .build()
        runGesture(gesture)
    }

    private suspend fun runGesture(gesture: GestureDescription) {
        suspendCancellableCoroutine { cont ->
            val ok = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(Unit)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resumeWithException(IllegalStateException("Gesture was cancelled."))
                    }
                },
                null,
            )
            if (!ok && cont.isActive) {
                cont.resumeWithException(IllegalStateException("Accessibility gesture dispatch failed."))
            }
        }
    }

    private fun typeIntoFocused(text: String) {
        val focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findFirstEditable(rootInActiveWindow)
            ?: throw IllegalStateException("No focused text field to type into.")

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        if (focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return

        // Clipboard fallback for custom editors/WebViews.
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Skydroid", text))
        if (!focused.performAction(AccessibilityNodeInfo.ACTION_PASTE)) {
            throw IllegalStateException("Couldn't enter text into the focused field.")
        }
    }

    private fun pressImeEnter() {
        val focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            ?: findFirstEditable(rootInActiveWindow)
            ?: throw IllegalStateException("No focused field for Enter.")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)) return
        }
        throw IllegalStateException("Keyboard Enter action is unavailable on this field.")
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?, depth: Int = 0): AccessibilityNodeInfo? {
        if (node == null || depth > 20) return null
        if (node.isEditable && node.isVisibleToUser) return node
        for (i in 0 until node.childCount) {
            findFirstEditable(node.getChild(i), depth + 1)?.let { return it }
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun screenSizePx(): Pair<Double, Double> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val b = wm.currentWindowMetrics.bounds
            b.width().toDouble() to b.height().toDouble()
        } else {
            val dm = DisplayMetrics()
            wm.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels.toDouble() to dm.heightPixels.toDouble()
        }
    }

    companion object {
        private val _instance = MutableStateFlow<SkydroidAccessibilityService?>(null)
        val instance: StateFlow<SkydroidAccessibilityService?> = _instance
    }
}
