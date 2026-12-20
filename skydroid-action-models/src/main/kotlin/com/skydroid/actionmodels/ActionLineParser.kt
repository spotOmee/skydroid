package com.skydroid.actionmodels

import com.skydroid.protocol.Action

/**
 * Turns streamed model text deltas into actions as soon as each line completes.
 * Handles run-together actions ("tap 38tap_xy 376 905") and comma/semicolon-separated actions.
 */
class ActionLineParser {
    private val pending = StringBuilder()

    fun feed(delta: String): List<Action> {
        pending.append(delta)
        val actions = mutableListOf<Action>()
        while (true) {
            val nl = pending.indexOfFirst { it == '\n' || it == '\r' }
            if (nl == -1) break
            actions += actionsOnLine(pending.substring(0, nl))
            var dropEnd = nl + 1
            if (pending[nl] == '\r' && dropEnd < pending.length && pending[dropEnd] == '\n') {
                dropEnd += 1
            }
            pending.delete(0, dropEnd)
        }
        return actions
    }

    fun finish(): List<Action> {
        val line = pending.toString()
        pending.setLength(0)
        return actionsOnLine(line)
    }

    private fun actionsOnLine(line: String): List<Action> {
        val whole = ActionLine.parse(line)
        if (whole != null && carriesText(whole)) return listOf(whole)
        val pieces = split(line)
        if (pieces.size > 1) {
            val parsed = pieces.mapNotNull { ActionLine.parse(it) }
            if (parsed.size == pieces.size) return parsed
        }
        return if (whole != null) listOf(whole) else emptyList()
    }

    private fun split(line: String): List<String> {
        val pieces = mutableListOf<String>()
        var start = 0
        var i = 0
        while (i < line.length) {
            var next = i + 1
            val ch = line[i]
            if (ch == ',' || ch == ';') {
                while (next < line.length && line[next].isWhitespace()) next++
            } else if (!ch.isDigit()) {
                i = next
                continue
            }
            if (next < line.length && startsWithKeyword(line.substring(next))) {
                pieces.add(line.substring(start, next))
                start = next
            }
            i = next
        }
        pieces.add(line.substring(start))
        return pieces
    }

    private fun carriesText(action: Action): Boolean = when (action) {
        is Action.Type, is Action.Say, is Action.Open, is Action.Confirm, is Action.Done -> true
        else -> false
    }

    private fun startsWithKeyword(text: String): Boolean {
        val word = text.takeWhile { it.isLetter() }.lowercase()
        return word in keywords
    }

    companion object {
        private val keywords = setOf(
            "tap", "type", "enter", "swipe", "home", "back", "open", "wait", "confirm", "say", "done",
        )
    }
}
