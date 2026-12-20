package com.skydroid.app.accessibility

import com.skydroid.protocol.ScreenElement
import kotlin.math.round

/**
 * Raw node snapshot captured from [android.view.accessibility.AccessibilityNodeInfo].
 */
data class RawNode(
    val depth: Int,
    val className: String,
    val text: String,
    val contentDescription: String,
    val viewId: String,
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double,
    val clickable: Boolean,
    val editable: Boolean,
    val scrollable: Boolean,
    val checkable: Boolean,
    val checked: Boolean,
    val password: Boolean,
    val visibleToUser: Boolean,
)

/**
 * Android counterpart to Stardive's `ElementList.swift`:
 * filters visible, interactive or informative nodes, clips frames to screen bounds,
 * folds state/values into labels, deduplicates overlapping identical labels, and infers
 * unlabelled keypad keys (such as Calculator's "=").
 */
object ElementListBuilder {
    const val UNLISTED_KEY_LABEL = "unlabelled key"
    private const val MIN_VISIBLE_SIDE = 8.0

    fun build(nodes: List<RawNode>, screenWidth: Double, screenHeight: Double): List<ScreenElement> {
        val listed = mutableListOf<ScreenElement>()
        for (node in nodes) {
            if (!node.visibleToUser) continue
            val x = node.left.coerceIn(0.0, screenWidth)
            val y = node.top.coerceIn(0.0, screenHeight)
            val r = node.right.coerceIn(0.0, screenWidth)
            val b = node.bottom.coerceIn(0.0, screenHeight)
            val w = r - x
            val h = b - y
            if (w < MIN_VISIBLE_SIDE || h < MIN_VISIBLE_SIDE) continue

            val kind = mapKind(node)
            val label = displayLabel(node, kind)
            val id = node.viewId.trim()
            if (label.isEmpty() && id.isEmpty() && !node.clickable && !node.editable) continue
            if (!node.clickable && !node.editable && !node.checkable && kind == "Other") continue
            if (listed.any { it.label == label && it.x == x && it.y == y && it.width == w && it.height == h }) continue

            listed.add(
                ScreenElement(
                    index = listed.size + 1,
                    kind = kind,
                    label = label.ifEmpty { id.substringAfterLast('/') },
                    identifier = id,
                    x = x,
                    y = y,
                    width = w,
                    height = h,
                    clickable = node.clickable,
                    editable = node.editable,
                    scrollable = node.scrollable,
                ),
            )
        }
        return addUnlistedKeys(listed)
    }

    private fun mapKind(node: RawNode): String {
        val cls = node.className.substringAfterLast('.')
        val lowerId = node.viewId.lowercase()
        return when {
            node.password -> "SecureTextField"
            node.editable || cls.contains("EditText") || cls.contains("AutoCompleteTextView") -> "TextField"
            node.checkable && (cls.contains("Switch") || cls.contains("Toggle")) -> "Switch"
            node.checkable && cls.contains("CheckBox") -> "CheckBox"
            node.checkable && cls.contains("RadioButton") -> "RadioButton"
            lowerId.contains("digit_") || lowerId.contains("op_") || lowerId.contains("eq") ||
                lowerId.contains("clr") || lowerId.contains("del") -> "Key"
            cls.contains("Button") || cls.contains("FloatingActionButton") -> "Button"
            cls.contains("Tab") -> "Tab"
            cls.contains("SeekBar") -> "Slider"
            cls.contains("ProgressBar") -> "ProgressIndicator"
            cls.contains("TextView") -> if (node.clickable) "Button" else "StaticText"
            cls.contains("ImageView") || cls.contains("ImageButton") -> if (node.clickable) "Button" else "Image"
            node.clickable -> "Button"
            else -> "Other"
        }
    }

    private fun displayLabel(node: RawNode, kind: String): String {
        val base = oneLine(node.contentDescription.ifBlank { node.text })
        return if (kind in setOf("Switch", "CheckBox", "RadioButton") && base.isNotEmpty()) {
            "$base (${if (node.checked) "on" else "off"})"
        } else {
            base
        }
    }

    private fun oneLine(text: String): String =
        text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")

    private fun addUnlistedKeys(listed: List<ScreenElement>): List<ScreenElement> {
        val keys = listed.filter { it.kind == "Key" }
        val grids = keys.groupBy { round(it.width) to round(it.height) }
        val result = listed.toMutableList()
        for ((size, group) in grids.entries.sortedBy { it.key.first * 10_000 + it.key.second }) {
            if (group.size < 5) continue
            val cols = group.map { round(it.x) }.toSortedSet()
            val rows = group.map { round(it.y) }.toSortedSet()
            if (cols.size < 2 || rows.size < 2) continue
            val empty = mutableListOf<Pair<Double, Double>>()
            for (y in rows) {
                for (x in cols) {
                    val cx = x + size.first / 2.0
                    val cy = y + size.second / 2.0
                    val covered = result.any { el ->
                        cx >= el.x && cx <= el.x + el.width && cy >= el.y && cy <= el.y + el.height
                    }
                    if (!covered) empty.add(x to y)
                }
            }
            if (empty.size > 2) continue
            for ((x, y) in empty) {
                result.add(
                    ScreenElement(
                        index = result.size + 1,
                        kind = "Key",
                        label = UNLISTED_KEY_LABEL,
                        x = x,
                        y = y,
                        width = size.first,
                        height = size.second,
                        clickable = true,
                    ),
                )
            }
        }
        return result
    }
}
