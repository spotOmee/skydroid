package com.skydroid.agentloop

import com.skydroid.protocol.ModelTiming
import com.skydroid.protocol.PhoneControl
import com.skydroid.protocol.ScreenElement
import com.skydroid.protocol.Observation
import kotlinx.coroutines.delay

interface AgentClock {
    fun nowMs(): Long
    suspend fun sleepMs(ms: Long)
}

class SystemClock : AgentClock {
    override fun nowMs(): Long = System.currentTimeMillis()
    override suspend fun sleepMs(ms: Long) {
        if (ms > 0L) delay(ms)
    }
}

data class AgentLoopConfig(
    val maxActions: Int = 25,
    val maxModelCalls: Int = 12,
    val confirmationSeconds: Int = 3,
    val outcomePauseMs: Long = 1200L,
    val correctionWindowMs: Long = 5000L,
    val glanceFreshnessMs: Long = 700L,
    val settling: ScreenSettling = ElementListSettling(),
    val startsWhileSpeaking: Boolean = true,
    val maxEarlyModelCalls: Int = 8,
    val earlyLookLifetimeMs: Long = 2000L,
    val maxTapsTogether: Int = 8,
    val tapGatherPauseMs: Long = 40L,
)

sealed class TaskOutcome {
    data object Done : TaskOutcome() { override fun toString() = "done" }
    data object Interrupted : TaskOutcome() { override fun toString() = "interrupted" }
    data class Failed(val reason: String) : TaskOutcome() { override fun toString() = "failed: $reason" }
}

data class TaskMetrics(
    var instruction: String,
    var utteranceReceivedAtMs: Long,
    var startedEarlyByMs: Long = 0L,
    var firstActionEmittedAfterMs: Long? = null,
    var firstActionPerformedAfterMs: Long? = null,
    var totalTimeMs: Long = 0L,
    var actions: Int = 0,
    var modelCalls: Int = 0,
    var earlyModelCalls: Int = 0,
    val modelTimings: MutableList<ModelTiming> = mutableListOf(),
    var outcome: TaskOutcome = TaskOutcome.Interrupted,
)

interface ScreenSettling {
    suspend fun waitUntilSettled(phone: PhoneControl, clock: AgentClock)
    suspend fun settledLook(phone: PhoneControl, clock: AgentClock): Observation {
        waitUntilSettled(phone, clock)
        return phone.observe(includeImage = true)
    }
}

class ElementListSettling(
    private val timeoutMs: Long = 1500L,
    private val pollIntervalMs: Long = 150L,
) : ScreenSettling {
    override suspend fun waitUntilSettled(phone: PhoneControl, clock: AgentClock) {
        val deadline = clock.nowMs() + timeoutMs
        var previous: List<ScreenElement>? = null
        while (clock.nowMs() + pollIntervalMs <= deadline) {
            clock.sleepMs(pollIntervalMs)
            val elements = phone.observe(includeImage = false).elements
            if (elements == previous) return
            previous = elements
        }
    }

    override suspend fun settledLook(phone: PhoneControl, clock: AgentClock): Observation {
        val deadline = clock.nowMs() + timeoutMs
        clock.sleepMs(pollIntervalMs)
        var look = phone.observe(includeImage = true)
        var latest = phone.observe(includeImage = false).elements
        if (latest == look.elements) return look
        var looked = false
        while (clock.nowMs() + pollIntervalMs <= deadline) {
            clock.sleepMs(pollIntervalMs)
            look = phone.observe(includeImage = true)
            looked = true
            if (look.elements == latest) return look
            latest = look.elements
        }
        return if (looked) look else phone.observe(includeImage = true)
    }
}
