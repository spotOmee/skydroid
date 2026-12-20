package com.skydroid.app.session

import com.skydroid.actionmodels.ActionLine
import com.skydroid.protocol.Action
import com.skydroid.protocol.ActionModel
import com.skydroid.protocol.ModelEvent
import com.skydroid.protocol.ModelRequest
import com.skydroid.protocol.Observation
import com.skydroid.protocol.PhoneControl
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onEach
import java.util.Locale

class SessionLog {
    private val lock = Any()
    private val lines = ArrayDeque<String>()
    private val taps = ArrayDeque<String>()
    private val startedMs = System.currentTimeMillis()

    fun add(line: String) {
        val sec = (System.currentTimeMillis() - startedMs) / 1000.0
        val formatted = String.format(Locale.US, "%7.2f  %s", sec, line)
        synchronized(lock) {
            lines.addLast(formatted)
            while (lines.size > 400) lines.removeFirst()
        }
    }

    fun recent(): List<String> = synchronized(lock) { lines.toList() }

    fun recentTaps(): List<String> = synchronized(lock) { taps.toList().asReversed() }

    fun clearTaps() = synchronized(lock) { taps.clear() }

    fun recordTap(action: Action, screen: Observation) {
        val (x, y, target) = when (action) {
            is Action.Tap -> {
                val el = screen.element(action.element) ?: return
                if (el.kind == "Key") return
                val special = setOf("compose post", "new post", "add", "post", "send", "cancel", "done", "back", "search")
                val label = if (el.label.lowercase() in special) el.label else el.kind
                Triple(el.centerX, el.centerY, "$label #${action.element}")
            }
            is Action.TapPoint -> {
                if (screen.keyboardVisible || screen.elements.any { it.kind == "Key" }) return
                Triple(action.x, action.y, "Point")
            }
            else -> return
        }
        val ageSec = ((System.currentTimeMillis() - screen.capturedAtMs).coerceAtLeast(0L)) / 1000.0
        val entry = String.format(Locale.US, "%s  ·  %.0f, %.0f  ·  %.1f s old", target, x, y, ageSec)
        synchronized(lock) {
            taps.addLast(entry)
            while (taps.size > 20) taps.removeFirst()
        }
    }
}

class LoggedActionModel(
    private val delegate: ActionModel,
    private val log: SessionLog,
) : ActionModel {
    override val name: String get() = delegate.name

    override fun actions(request: ModelRequest): Flow<ModelEvent> {
        val size = "${request.observation.elements.size} elements, ${(request.observation.jpeg?.size ?: 0) / 1024} KB img"
        val emitted = mutableListOf<String>()
        return delegate.actions(request).onEach { event ->
            when (event) {
                is ModelEvent.ActionEmitted -> emitted.add(ActionLine.format(event.action))
                is ModelEvent.Finished -> {
                    val conf = event.timing.confidence?.let { " conf=${(it * 100).toInt()}%" }.orEmpty()
                    log.add("$name: ${emitted.size} actions, total ${event.timing.totalMs.toInt()} ms$conf ($size): ${emitted.joinToString(" | ")}")
                }
            }
        }
    }
}

class LoggedPhoneControl(
    private val delegate: PhoneControl,
    private val log: SessionLog,
) : PhoneControl {
    override suspend fun observe(includeImage: Boolean): Observation {
        val start = System.currentTimeMillis()
        val obs = delegate.observe(includeImage)
        log.add("  phone: look${if (includeImage) "" else " (elements)"} ${obs.elements.size} el took ${System.currentTimeMillis() - start} ms")
        return obs
    }

    override suspend fun perform(action: Action, decidedFrom: Observation) {
        log.recordTap(action, decidedFrom)
        val start = System.currentTimeMillis()
        delegate.perform(action, decidedFrom)
        log.add("  phone: ${ActionLine.format(action)} took ${System.currentTimeMillis() - start} ms")
    }

    override suspend fun performTaps(taps: List<Action>, decidedFrom: Observation) {
        taps.forEach { log.recordTap(it, decidedFrom) }
        val start = System.currentTimeMillis()
        delegate.performTaps(taps, decidedFrom)
        log.add("  phone: ${taps.size} taps together took ${System.currentTimeMillis() - start} ms")
    }
}
