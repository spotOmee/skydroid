package com.skydroid.agentloop

import com.skydroid.protocol.Action
import com.skydroid.protocol.Observation
import com.skydroid.protocol.ScreenElement

internal val ScreenElement.isKey: Boolean get() = kind == "Key"

internal val ScreenElement.isTextInput: Boolean
    get() = editable || kind in setOf("TextField", "SecureTextField", "SearchField", "TextView", "EditText")

internal val ScreenElement.isToggle: Boolean
    get() = kind in setOf("Switch", "Toggle", "CheckBox")

internal fun ScreenElement.containsPoint(px: Double, py: Double): Boolean =
    px >= x && px <= x + width && py >= y && py <= y + height

internal fun ScreenElement.sameControl(other: ScreenElement): Boolean =
    kind == other.kind && label == other.label && identifier == other.identifier &&
        x == other.x && y == other.y && width == other.width && height == other.height

internal val ScreenElement.editorKind: String?
    get() {
        if (kind != "Button") return null
        val words = RiskGate.words(label.ifEmpty { identifier })
        if (words.size != 2) return null
        return if (words[0] in setOf("compose", "create", "new") &&
            words[1] in setOf("post", "message", "email", "note", "draft")
        ) words[1] else null
    }

internal fun Observation.elementsAt(x: Double, y: Double): List<ScreenElement> =
    elements.filter { it.containsPoint(x, y) }.sortedBy { it.width * it.height }

internal fun Observation.elementAt(x: Double, y: Double): ScreenElement? =
    elementsAt(x, y).firstOrNull()

internal fun Observation.targetOf(action: Action): ScreenElement? = when (action) {
    is Action.Tap -> element(action.element)
    is Action.TapPoint -> elementAt(action.x, action.y)
    else -> null
}

internal fun Observation.pointOf(action: Action): Pair<Double, Double>? = when (action) {
    is Action.Tap -> element(action.element)?.let { it.centerX to it.centerY }
    is Action.TapPoint -> action.x to action.y
    else -> null
}

internal fun Observation.isOnKeypad(x: Double, y: Double): Boolean {
    val keys = elements.filter { it.isKey }
    if (keys.isEmpty()) return false
    var left = keys[0].x
    var top = keys[0].y
    var right = keys[0].x + keys[0].width
    var bottom = keys[0].y + keys[0].height
    for (k in keys.drop(1)) {
        left = minOf(left, k.x)
        top = minOf(top, k.y)
        right = maxOf(right, k.x + k.width)
        bottom = maxOf(bottom, k.y + k.height)
    }
    if (x < left || x > right || y < top || y > bottom) return false
    val hit = elementAt(x, y) ?: return true
    if (hit.isKey) return true
    val inside = hit.x >= left && hit.y >= top && hit.x + hit.width <= right && hit.y + hit.height <= bottom
    return !inside
}

internal fun Observation.problemWith(action: Action): String? = when (action) {
    is Action.Tap -> if (element(action.element) == null) "there is no element ${action.element} on the screen" else null
    is Action.TapPoint -> if (action.x < 0 || action.y < 0 || action.x > width || action.y > height) "the point is off the screen" else null
    else -> null
}

internal fun Observation.sameControlsAs(other: Observation): Boolean =
    appBundleID == other.appBundleID && width == other.width && height == other.height &&
        keyboardVisible == other.keyboardVisible && elements == other.elements

internal fun Observation.conflictingTap(action: Action, instruction: String): String? {
    val button = targetOf(action) ?: return null
    if (button.kind != "Button") return null
    if (button.label.lowercase() !in setOf("add", "+", "plus", "post", "send")) return null
    val words = RiskGate.words(instruction).filter { it !in setOf("a", "an", "the") }.toMutableList()
    if (words.size >= 4 && words[words.size - 2] in setOf("on", "in")) {
        words.removeAt(words.lastIndex)
        words.removeAt(words.lastIndex)
    }
    if (words.size < 2) return null
    val noun = words.removeAt(words.lastIndex)
    val verb = words.last()
    if (verb !in setOf("new", "compose", "create")) return null
    val matches = elements.filter { it.editorKind == noun }
    if (matches.size != 1) return null
    val match = matches[0]
    val name = match.label.ifEmpty { match.identifier }
    return "not tapped: for a new $noun choose the specific $name button, not ${button.label}"
}

internal fun Observation.repeatsEditorTap(action: Action, missed: ScreenElement?): Boolean {
    if (missed == null) return false
    val (px, py) = pointOf(action) ?: return false
    return missed.containsPoint(px, py) && elements.any { it.sameControl(missed) }
}

internal fun Observation.stillShows(action: Action, fromOld: Observation): Boolean {
    if (width != fromOld.width || height != fromOld.height ||
        appBundleID != fromOld.appBundleID || keyboardVisible != fromOld.keyboardVisible
    ) return false
    val (px, py) = fromOld.pointOf(action) ?: return false
    val previous = fromOld.elementsAt(px, py)
    val current = elementsAt(px, py)
    if (previous.isEmpty()) return elements.isNotEmpty() && fromOld.elements == elements
    if (previous.size != current.size) return false
    return previous.indices.all { previous[it].sameControl(current[it]) }
}

internal fun Observation.openedEditorSince(old: Observation): Boolean {
    if (appBundleID != old.appBundleID) return false
    return elements.any { field ->
        field.isTextInput && (
            (keyboardVisible && !old.keyboardVisible) ||
                old.elements.none { it.kind == field.kind && it.identifier == field.identifier && it.label == field.label }
            )
    }
}

internal class MissedPoint(val x: Double, val y: Double, previous: MissedPoint?) {
    private val repeated: Boolean = previous?.near(x, y) == true
    private fun near(px: Double, py: Double): Boolean = kotlin.math.abs(px - x) <= 60.0 && kotlin.math.abs(py - y) <= 60.0
    fun repeats(action: Action): Boolean = repeated && action is Action.TapPoint && near(action.x, action.y)
}

internal enum class ScreenTrust {
    AS_OBSERVED,
    FOCUS_ONLY,
    UNKNOWN;

    fun permits(action: Action): Boolean = when {
        this == AS_OBSERVED -> true
        this == FOCUS_ONLY && (action is Action.Type || action is Action.Enter) -> true
        else -> false
    }

    fun after(action: Action, observation: Observation): ScreenTrust {
        return when (action) {
            is Action.Wait, is Action.Confirm, is Action.Say, is Action.Done -> this
            is Action.Type -> FOCUS_ONLY
            is Action.Enter, is Action.Swipe, Action.Home, Action.Back, is Action.Open, is Action.SystemIntent -> UNKNOWN
            is Action.Tap -> {
                val el = observation.element(action.element) ?: return UNKNOWN
                when {
                    el.isKey -> this
                    el.isTextInput -> FOCUS_ONLY
                    else -> UNKNOWN
                }
            }
            is Action.TapPoint -> {
                if (observation.isOnKeypad(action.x, action.y)) return this
                if (observation.elementAt(action.x, action.y)?.isTextInput == true) FOCUS_ONLY else UNKNOWN
            }
        }
    }
}
