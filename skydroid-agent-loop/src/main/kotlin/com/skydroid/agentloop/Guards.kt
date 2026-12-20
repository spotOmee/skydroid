package com.skydroid.agentloop

import com.skydroid.protocol.Action
import com.skydroid.protocol.Observation
import com.skydroid.protocol.ScreenElement

/**
 * Deterministic safety gate outside the model for sends, posts, payments, purchases, and deletes.
 */
object RiskGate {
    const val LONGEST_CONTROL_NAME = 6

    private val committing = listOf(
        listOf("send"), listOf("resend"), listOf("post"), listOf("repost"), listOf("reply"),
        listOf("tweet"), listOf("retweet"), listOf("publish"), listOf("submit"),
        listOf("pay"), listOf("buy"), listOf("purchase"), listOf("subscribe"), listOf("donate"),
        listOf("checkout"), listOf("transfer"), listOf("confirm"),
        listOf("place", "order"), listOf("order", "now"), listOf("complete", "order"),
    )
    private val deleting = listOf(listOf("delete"), listOf("remove"), listOf("erase"), listOf("trash"))
    private val messaging = listOf(
        listOf("message"), listOf("imessage"), listOf("sms"), listOf("reply"),
        listOf("comment"), listOf("chat"), listOf("send"), listOf("post"), listOf("tweet"),
    )

    fun riskOf(action: Action, observation: Observation): String? {
        return when (action) {
            is Action.Tap, is Action.TapPoint -> {
                val target = observation.targetOf(action) ?: return null
                if (isNeverRisky(target)) return null
                val (px, py) = observation.pointOf(action) ?: return null
                val risky = observation.elementsAt(px, py).firstOrNull { el ->
                    !isNeverRisky(el) && namesOf(el).any { mentions(it, committing) || mentions(it, deleting) }
                } ?: return null
                "Tap ${risky.label.ifEmpty { risky.identifier }}"
            }
            Action.Enter -> if (commitsOnReturn(observation)) "Send with the Return key" else null
            is Action.SystemIntent -> when (action.kind) {
                "call" -> "Call ${action.value}"
                else -> null
            }
            else -> null
        }
    }

    private fun isNeverRisky(el: ScreenElement): Boolean = el.isKey || el.isTextInput || el.isToggle

    private fun commitsOnReturn(obs: Observation): Boolean = obs.elements.any { el ->
        val vocab = if (el.isTextInput) messaging else committing
        !el.isToggle && namesOf(el).any { mentions(it, vocab) }
    }

    private fun namesOf(el: ScreenElement): List<List<String>> {
        val labelWords = words(el.label)
        val labelIsName = labelWords.size <= LONGEST_CONTROL_NAME || el.isTextInput
        val idShort = el.identifier.substringAfterLast('/')
        return listOf(if (labelIsName) labelWords else emptyList(), words(idShort))
    }

    private fun mentions(words: List<String>, phrases: List<List<String>>): Boolean = phrases.any { phrase ->
        if (words.size < phrase.size) return@any false
        (0..(words.size - phrase.size)).any { i ->
            words.subList(i, i + phrase.size) == phrase
        }
    }

    fun words(text: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var prevLower = false
        for (c in text) {
            val isWord = c.isLetterOrDigit()
            if (current.isNotEmpty() && (!isWord || (c.isUpperCase() && prevLower))) {
                result.add(current.toString())
                current.setLength(0)
            }
            if (isWord) current.append(c.lowercaseChar())
            prevLower = c.isLowerCase()
        }
        if (current.isNotEmpty()) result.add(current.toString())
        return result
    }
}

object Transcript {
    fun words(text: String): List<String> = text.lowercase()
        .replace("'", "")
        .replace("\u2019", "")
        .split(Regex("""[^\p{L}\p{N}]+"""))
        .filter { it.isNotEmpty() }

    fun sameWords(one: String, other: String): Boolean = words(one) == words(other)

    fun extends(later: String, earlier: String): Boolean {
        val e = words(earlier)
        val l = words(later)
        val cutOff = e.lastOrNull() ?: return true
        if (l.size < e.size || !l[e.size - 1].startsWith(cutOff)) return false
        return l.subList(0, e.size - 1) == e.subList(0, e.size - 1)
    }

    fun endsInside(transcript: String, name: String): Boolean {
        val last = words(transcript).lastOrNull() ?: return false
        return words(name).any { it.startsWith(last) || last.startsWith(it) }
    }
}

sealed class LocalCommand {
    data object Stop : LocalCommand()
    data object Home : LocalCommand()
    data object Back : LocalCommand()
    data object ScrollDown : LocalCommand()
    data object ScrollUp : LocalCommand()

    companion object {
        private val filler = setOf("please", "ok", "okay", "now", "just", "um", "uh")

        fun parse(utterance: String): LocalCommand? = when (normalised(utterance)) {
            "stop", "stop it", "cancel", "cancel it", "cancel that", "never mind", "nevermind" -> Stop
            "home", "go home" -> Home
            "back", "go back" -> Back
            "scroll down" -> ScrollDown
            "scroll up" -> ScrollUp
            else -> null
        }

        fun normalised(utterance: String): String {
            val out = mutableListOf<String>()
            val tokens = utterance.lowercase()
                .replace("'", "")
                .replace("\u2019", "")
                .split(Regex("""[^\p{L}\p{N}]+"""))
                .filter { it.isNotEmpty() }
            for (word in tokens) {
                if (word !in filler && word != out.lastOrNull()) out.add(word)
            }
            return out.joinToString(" ")
        }
    }
}

object PostComposer {
    private val requestRegex = Regex(
        """(?:(?:can|could|would) you )?(?:(?:open |launch |go to |in |on )?(?:x|twitter) (?:and |then |and then )?)?(?:(?:tap|click|press)(?: on)? )?(?:the )?(?:(?:create|compose|make|start|write) (?:a |the )?(?:new )?(?:post|tweet)|(?:open (?:a |the )?)?new (?:post|tweet)|open (?:the )?(?:post )?composer)(?: button)?(?: (?:on|in) (?:x|twitter))?""",
    )

    fun isX(screen: Observation): Boolean {
        val pkg = screen.appBundleID.lowercase()
        return pkg == "com.twitter.android" || pkg == "com.atebits.tweetie2"
    }

    fun requested(speech: String, screen: Observation): Boolean {
        val words = LocalCommand.normalised(speech)
        val tokens = words.split(' ')
        if (!isX(screen) && tokens.none { it == "x" || it == "twitter" }) return false
        return requestRegex.matches(words)
    }

    fun editorVisible(screen: Observation): Boolean =
        isX(screen) &&
            screen.elements.any { it.isTextInput } &&
            screen.elements.any { it.kind == "Button" && it.label.equals("post", ignoreCase = true) } &&
            (screen.keyboardVisible || screen.elements.any { it.kind == "Button" && it.label.equals("cancel", ignoreCase = true) })

    fun button(screen: Observation): ScreenElement? {
        if (!isX(screen) || screen.keyboardVisible || editorVisible(screen)) return null
        val matches = screen.elements.filter { it.editorKind == "post" }
        val btn = matches.singleOrNull() ?: return null
        val hits = screen.elementsAt(btn.centerX, btn.centerY)
        return if (hits.all { it.index == btn.index || it.kind in setOf("Cell", "Image", "StaticText") }) btn else null
    }
}
