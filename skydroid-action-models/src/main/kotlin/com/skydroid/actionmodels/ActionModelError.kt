package com.skydroid.actionmodels

sealed class ActionModelError(message: String) : Exception(message) {
    class RateLimited(val retryAfterSeconds: Double?, message: String) : ActionModelError(message)
    class Http(val status: Int, message: String) : ActionModelError("HTTP $status: $message")
    class TimedOut(val seconds: Double) : ActionModelError("Model timed out after ${seconds}s")
    class Network(message: String) : ActionModelError(message)
    class BadReply(message: String) : ActionModelError(message)
}

/**
 * Decodes `text/event-stream` lines into `data:` payloads.
 */
class ServerSentEventDecoder {
    private val line = StringBuilder()
    private val dataLines = mutableListOf<String>()

    fun pushLine(rawLine: String): String? {
        val trimmed = rawLine.trimEnd('\r')
        if (trimmed.isEmpty()) {
            if (dataLines.isEmpty()) return null
            val payload = dataLines.joinToString("\n")
            dataLines.clear()
            return payload
        }
        if (trimmed.startsWith("data:")) {
            dataLines.add(trimmed.substring(5).removePrefix(" "))
        }
        return null
    }

    fun flush(): String? {
        if (line.isNotEmpty()) {
            val res = pushLine(line.toString())
            line.setLength(0)
            if (res != null) return res
        }
        return pushLine("")
    }
}
