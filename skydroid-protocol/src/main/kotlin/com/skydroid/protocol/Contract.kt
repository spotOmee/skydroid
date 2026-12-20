package com.skydroid.protocol

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/**
 * A control the user can see, taken from Android's accessibility node tree.
 */
@Serializable
data class ScreenElement(
    /** 1-based index shown to the model. [Action.Tap] refers to this number. */
    val index: Int,
    /** Normalized element kind such as "Button", "Key", "TextField", "Switch", "StaticText". */
    val kind: String,
    val label: String,
    /** Resource ID or view identifier; empty when unavailable. */
    val identifier: String = "",
    /** Frame in screen pixels (or points in fixtures), origin top-left. */
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
) {
    val centerX: Double get() = x + width / 2.0
    val centerY: Double get() = y + height / 2.0
}

/**
 * One snapshot of the current screen.
 */
data class Observation(
    val jpeg: ByteArray?,
    val width: Double,
    val height: Double,
    val elements: List<ScreenElement>,
    /** Foreground Android package name (or bundle ID in fixtures); empty when unknown. */
    val appBundleID: String = "",
    val keyboardVisible: Boolean = false,
    val capturedAtMs: Long = System.currentTimeMillis(),
) {
    fun element(index: Int): ScreenElement? = elements.firstOrNull { it.index == index }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Observation) return false
        return jpeg.contentEquals(other.jpeg) &&
            width == other.width &&
            height == other.height &&
            elements == other.elements &&
            appBundleID == other.appBundleID &&
            keyboardVisible == other.keyboardVisible &&
            capturedAtMs == other.capturedAtMs
    }

    override fun hashCode(): Int {
        var result = jpeg?.contentHashCode() ?: 0
        result = 31 * result + width.hashCode()
        result = 31 * result + height.hashCode()
        result = 31 * result + elements.hashCode()
        result = 31 * result + appBundleID.hashCode()
        result = 31 * result + keyboardVisible.hashCode()
        result = 31 * result + capturedAtMs.hashCode()
        return result
    }
}

@Serializable
enum class SwipeDirection(val wireName: String) {
    UP("up"),
    DOWN("down"),
    LEFT("left"),
    RIGHT("right");

    companion object {
        fun fromWire(value: String): SwipeDirection? =
            entries.firstOrNull { it.wireName.equals(value, ignoreCase = true) }
    }
}

/**
 * One step decided by a model or fast-path.
 */
sealed class Action {
    data class Tap(val element: Int) : Action()
    data class TapPoint(val x: Double, val y: Double) : Action()
    data class Type(val text: String) : Action()
    data object Enter : Action()
    data class Swipe(val direction: SwipeDirection) : Action()
    data object Home : Action()
    /** Android-native universal back navigation. */
    data object Back : Action()
    data class Open(val app: String) : Action()
    data class SystemIntent(
        val kind: String,
        val value: String,
        val extra: String = "",
    ) : Action()
    data class Wait(val seconds: Double) : Action()
    data class Confirm(val what: String) : Action()
    data class Say(val text: String) : Action()
    data class Done(val summary: String) : Action()

    /** Whether a [PhoneControl] executes this action. */
    val touchesPhone: Boolean
        get() = when (this) {
            is Confirm, is Say, is Done -> false
            else -> true
        }

    val isTap: Boolean
        get() = this is Tap || this is TapPoint
}

/**
 * The phone's eyes and hands (implemented by SkydroidAccessibilityService on Android).
 */
interface PhoneControl {
    suspend fun observe(includeImage: Boolean): Observation

    suspend fun perform(action: Action, decidedFrom: Observation)

    suspend fun performTaps(taps: List<Action>, decidedFrom: Observation) {
        for (tap in taps) {
            perform(tap, decidedFrom)
        }
    }
}

data class CompletedStep(
    val action: Action,
    val target: String = "",
    val outcome: String = "ok",
)

data class ModelRequest(
    val instruction: String,
    val observation: Observation,
    val history: List<CompletedStep> = emptyList(),
    val sentenceUnfinished: Boolean = false,
)

data class ModelTiming(
    val firstTokenMs: Double,
    val firstActionMs: Double,
    val totalMs: Double,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    /** Calibrated confidence score when provided by Needle 3; null for cloud chat models. */
    val confidence: Double? = null,
)

sealed class ModelEvent {
    data class ActionEmitted(val action: Action) : ModelEvent()
    data class Finished(val timing: ModelTiming) : ModelEvent()
}

/**
 * A model (offline Needle 3, cloud API, or hot-swappable router) that maps a screen observation
 * and instruction into a stream of actions.
 */
interface ActionModel {
    val name: String
    fun actions(request: ModelRequest): Flow<ModelEvent>
}

/**
 * Events emitted by any speech recognizer (Android on-device, Whistle, Soniox, OpenRouter).
 */
sealed class SpeechEvent {
    data class Partial(val text: String) : SpeechEvent()
    data class Utterance(val text: String) : SpeechEvent()
    data class Failed(val reason: String) : SpeechEvent()
}

/**
 * Streaming speech recognizer fed with mono 16-bit little-endian PCM at [sampleRate] Hz.
 */
interface SpeechRecognizing {
    val events: Flow<SpeechEvent>
    suspend fun start(sampleRate: Double)
    fun append(pcm16: ByteArray)
    suspend fun stop()
}

@Serializable
enum class AgentPhase(val wireName: String) {
    LISTENING("listening"),
    THINKING("thinking"),
    ACTING("acting"),
    CONFIRMING("confirming"),
    DONE("done"),
    ERROR("error"),
}

data class AgentStatus(
    val phase: AgentPhase,
    val label: String,
    val detail: String = "",
    val countdown: Double? = null,
) {
    companion object {
        val Listening = AgentStatus(AgentPhase.LISTENING, "Listening")
    }
}
