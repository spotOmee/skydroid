package com.skydroid.actionmodels

import com.skydroid.protocol.Action
import com.skydroid.protocol.SwipeDirection
import kotlin.math.abs
import kotlin.math.round

/**
 * Parses and formats single-line model actions with Stardive's tolerant rules.
 * Also supports Android-native `back`.
 */
object ActionLine {
    private val elementPattern = Regex("""^[#\[<]?\s*(\d+)\s*[\]>]?(.*)$""")
    private val pointPattern = Regex(
        """^\[?\s*(?:x\s*[:=]\s*)?(-?\d+(?:\.\d+)?)\s*(?:,\s*|\s+)(?:y\s*[:=]\s*)?(-?\d+(?:\.\d+)?)\s*[\])]?(.*)$""",
        RegexOption.IGNORE_CASE,
    )
    private val secondsPattern = Regex(
        """^(\d+(?:\.\d+)?)\s*(?:seconds|second|secs|sec|s)?(.*)$""",
        RegexOption.IGNORE_CASE,
    )
    private val bulletPattern = Regex(
        """^(?:[-*•‣◦·–—>]+|(?:step\s*)?\(?\d{1,3}\s*[.):]\)?)\s*""",
        RegexOption.IGNORE_CASE,
    )

    private val doubleQuotes = setOf('"', '\u201C', '\u201D', '\u201E')
    private val singleQuotes = setOf('\'', '\u2018', '\u2019')

    fun parse(line: String): Action? {
        var text = stripDecorations(line)
        val kwEnd = text.indexOfFirst { !(it.code < 128 && (it.isLetter() || it == '_' || it == '-')) }
        val keyword = if (kwEnd == -1) text else text.substring(0, kwEnd)
        if (keyword.isEmpty()) return null
        text = text.substring(keyword.length)
        if (!startsWithSeparator(text)) return null
        var argument = text.trimStart()
        if (argument.startsWith(':')) {
            argument = argument.substring(1).trimStart()
        }
        argument = unwrapParentheses(argument)

        return when (keyword.lowercase()) {
            "tap" -> parseTap(argument)
            "tap_xy", "tap-xy", "tapxy" -> parsePoint(argument)?.let { (x, y) -> Action.TapPoint(x, y) }
            "type" -> parseQuoted(argument)?.let { Action.Type(it) }
            "enter" -> if (isNote(argument)) Action.Enter else null
            "home" -> if (isNote(argument)) Action.Home else null
            "back" -> if (isNote(argument)) Action.Back else null
            "swipe" -> parseSwipe(argument)
            "open" -> parseTextArgument(argument)?.takeIf { it.isNotEmpty() }?.let { Action.Open(it) }
            "wait" -> parseWait(argument)
            "confirm" -> parseTextArgument(argument)?.let { Action.Confirm(it) }
            "say" -> parseTextArgument(argument)?.takeIf { it.isNotEmpty() }?.let { Action.Say(it) }
            "done" -> parseTextArgument(argument)?.let { Action.Done(it) }
            else -> null
        }
    }

    fun format(action: Action): String = when (action) {
        is Action.Tap -> "tap ${action.element}"
        is Action.TapPoint -> "tap_xy ${formatNumber(action.x)} ${formatNumber(action.y)}"
        is Action.Type -> "type ${quote(action.text)}"
        Action.Enter -> "enter"
        is Action.Swipe -> "swipe ${action.direction.wireName}"
        Action.Home -> "home"
        Action.Back -> "back"
        is Action.Open -> "open ${quote(action.app)}"
        is Action.SystemIntent -> "intent ${action.kind} ${quote(action.value)}"
        is Action.Wait -> "wait ${formatNumber(action.seconds)}"
        is Action.Confirm -> "confirm ${quote(action.what)}"
        is Action.Say -> "say ${quote(action.text)}"
        is Action.Done -> if (action.summary.isEmpty()) "done" else "done ${quote(action.summary)}"
    }

    private fun parseTap(argument: String): Action? {
        parsePoint(argument)?.let { (x, y) -> return Action.TapPoint(x, y) }
        val match = elementPattern.matchEntire(argument) ?: return null
        if (!isNote(match.groupValues[2])) return null
        val element = match.groupValues[1].toIntOrNull() ?: return null
        return if (element >= 1) Action.Tap(element) else null
    }

    private fun parsePoint(argument: String): Pair<Double, Double>? {
        val match = pointPattern.matchEntire(argument) ?: return null
        if (!isNote(match.groupValues[3])) return null
        val x = match.groupValues[1].toDoubleOrNull() ?: return null
        val y = match.groupValues[2].toDoubleOrNull() ?: return null
        return x to y
    }

    private fun parseSwipe(argument: String): Action? {
        val trimmed = argument.dropWhile(::isQuote)
        val word = trimmed.takeWhile { it.isLetter() }
        val dir = SwipeDirection.fromWire(word) ?: return null
        val rest = trimmed.drop(word.length).dropWhile(::isQuote)
        return if (isNote(rest)) Action.Swipe(dir) else null
    }

    private fun parseWait(argument: String): Action? {
        if (isNote(argument)) return Action.Wait(1.0)
        val match = secondsPattern.matchEntire(argument) ?: return null
        if (!isNote(match.groupValues[2])) return null
        val seconds = match.groupValues[1].toDoubleOrNull() ?: return null
        return Action.Wait(seconds)
    }

    private fun parseTextArgument(argument: String): String? {
        val first = argument.firstOrNull() ?: return ""
        if (isQuote(first)) return parseQuoted(argument)
        return argument.trimEnd { it.isWhitespace() || it in ".,;:!" }
    }

    private fun parseQuoted(argument: String): String? {
        val opening = argument.firstOrNull() ?: return null
        if (!isQuote(opening)) return null
        val closers = if (opening in doubleQuotes) doubleQuotes else singleQuotes
        val body = argument.substring(1)
        var end = body.length
        var escaped = false
        for (i in body.indices) {
            if (escaped) {
                escaped = false
                continue
            }
            val c = body[i]
            if (c == '\\') {
                escaped = true
            } else if (c in closers) {
                end = i
            }
        }
        val slice = if (end == body.length) body.trimEnd() else body.substring(0, end)
        return unescape(slice)
    }

    private fun unescape(text: String): String {
        val sb = StringBuilder(text.length)
        var escaped = false
        for (c in text) {
            if (!escaped) {
                if (c == '\\') escaped = true else sb.append(c)
                continue
            }
            escaped = false
            when {
                c == 'n' -> sb.append('\n')
                c == '\\' -> sb.append('\\')
                isQuote(c) -> sb.append(c)
                else -> sb.append('\\').append(c)
            }
        }
        if (escaped) sb.append('\\')
        return sb.toString()
    }

    private fun isQuote(c: Char): Boolean = c in doubleQuotes || c in singleQuotes

    private fun stripDecorations(line: String): String {
        var text = line.trim()
        while (true) {
            val before = text.length
            val bullet = bulletPattern.find(text)
            if (bullet != null && bullet.range.first == 0) {
                text = text.substring(bullet.range.last + 1)
            }
            text = text.dropWhile { it == '`' || it == '*' || it.isWhitespace() }
                .trimEnd { it == '`' || it == '*' || it.isWhitespace() }
            if (text.length == before) return text
        }
    }

    private fun startsWithSeparator(text: String): Boolean {
        val first = text.firstOrNull() ?: return true
        return !(first.isLetterOrDigit() || first == '_')
    }

    private fun unwrapParentheses(argument: String): String {
        if (!argument.startsWith('(')) return argument
        val close = argument.lastIndexOf(')')
        if (close <= 0) return argument
        return argument.substring(1, close).trim()
    }

    private fun isNote(rest: String): Boolean {
        val first = rest.firstOrNull { !it.isWhitespace() } ?: return true
        return !first.isLetterOrDigit()
    }

    private fun formatNumber(value: Double): String =
        if (value == round(value) && abs(value) < 1e15) value.toLong().toString() else value.toString()

    private fun quote(text: String): String {
        val sb = StringBuilder(text.length + 2)
        sb.append('"')
        for (c in text) {
            when (c) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                else -> sb.append(c)
            }
        }
        sb.append('"')
        return sb.toString()
    }
}
