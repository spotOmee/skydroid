package com.skydroid.app.session

import android.content.Context
import com.skydroid.actionmodels.ActionPreset
import com.skydroid.actionmodels.ModelCoordinates
import com.skydroid.speech.OpenRouterSpeechRecognizer

/**
 * Top-level execution mode ordered left-to-right for the Apple-style 3-tab switcher:
 * Your API (left) | Hybrid (center) | Needle 3 (right, default offline).
 */
enum class EngineMode(val wire: String, val title: String, val shortTitle: String) {
    BYO_API("api", "Your API", "Your API"),
    HYBRID("hybrid", "Hybrid", "Hybrid"),
    NEEDLE3_OFFLINE("needle3", "Needle 3", "Needle 3");

    companion object {
        fun fromWire(raw: String?): EngineMode = entries.firstOrNull { it.wire == raw } ?: NEEDLE3_OFFLINE
    }
}

enum class ApiBackend(val wire: String, val title: String) {
    OPEN_ROUTER_AUTO("openrouter_auto", "OpenRouter · Auto"),
    OPEN_ROUTER_MODEL("openrouter_model", "OpenRouter · Model"),
    CEREBRAS("cerebras", "Cerebras"),
    GMI("gmi", "GMI Cloud"),
    CUSTOM("custom", "Custom Endpoint");

    companion object {
        fun fromWire(raw: String?): ApiBackend = entries.firstOrNull { it.wire == raw } ?: OPEN_ROUTER_AUTO
    }
}

enum class VoiceChoice(val wire: String, val title: String) {
    AUTOMATIC("automatic", "Automatic"),
    ANDROID_ON_DEVICE("android_local", "Android Speech"),
    WHISTLE("whistle", "Whistle"),
    SONIOX("soniox", "Soniox Realtime"),
    OR_SCRIBE_LIVE("elevenlabs/scribe-v3-live", "Scribe v3 Live"),
    OR_SCRIBE_RT("elevenlabs/scribe-v2-realtime", "Scribe v2 Realtime"),
    OR_WHISPER("openai/whisper-large-v3-turbo", "Whisper v3 Turbo"),
    OR_MINI("openai/gpt-4o-mini-transcribe", "GPT-4o Mini Transcribe"),
    OR_NOVA("deepgram/nova-3", "Nova-3"),
    OR_SCRIBE("elevenlabs/scribe-v2", "Scribe v2");

    val openRouterModel: OpenRouterSpeechRecognizer.Model?
        get() = OpenRouterSpeechRecognizer.Model.fromWireId(wire)

    companion object {
        fun fromWire(raw: String?): VoiceChoice = entries.firstOrNull { it.wire == raw } ?: AUTOMATIC
    }
}

data class CustomEndpointConfig(
    val label: String = "Custom Endpoint",
    val baseUrl: String = "",
    val model: String = "",
    val sendsScreenshot: Boolean = true,
    val coordinates: ModelCoordinates = ModelCoordinates.POINTS,
)

enum class AppearanceMode(val wire: String, val title: String) {
    LIGHT("light", "Light"),
    DARK("dark", "Dark"),
    SYSTEM("system", "System");

    companion object {
        fun fromWire(raw: String?): AppearanceMode = entries.firstOrNull { it.wire == raw } ?: LIGHT
    }
}

class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("skydroid_prefs", Context.MODE_PRIVATE)

    var appearanceMode: AppearanceMode
        get() = AppearanceMode.fromWire(prefs.getString("appearance_mode", AppearanceMode.LIGHT.wire))
        set(v) = prefs.edit().putString("appearance_mode", v.wire).apply()

    var onboardingCompleted: Boolean
        get() = prefs.getBoolean("onboarding_completed", false)
        set(v) = prefs.edit().putBoolean("onboarding_completed", v).apply()

    var engineMode: EngineMode
        get() = EngineMode.fromWire(prefs.getString("engine_mode", EngineMode.NEEDLE3_OFFLINE.wire))
        set(v) = prefs.edit().putString("engine_mode", v.wire).apply()

    var apiBackend: ApiBackend
        get() = ApiBackend.fromWire(prefs.getString("api_backend", ApiBackend.OPEN_ROUTER_AUTO.wire))
        set(v) = prefs.edit().putString("api_backend", v.wire).apply()

    var openRouterModelId: String
        get() = prefs.getString("openrouter_model_id", ActionPreset.DEEP_SEEK.id) ?: ActionPreset.DEEP_SEEK.id
        set(v) = prefs.edit().putString("openrouter_model_id", v).apply()

    var voiceChoice: VoiceChoice
        get() = VoiceChoice.fromWire(prefs.getString("voice_choice", VoiceChoice.AUTOMATIC.wire))
        set(v) = prefs.edit().putString("voice_choice", v.wire).apply()

    var mirageEnabled: Boolean
        get() = prefs.getBoolean("mirage_enabled", false)
        set(v) = prefs.edit().putBoolean("mirage_enabled", v).apply()

    var skipActionCountdowns: Boolean
        get() = prefs.getBoolean("skip_countdowns", false)
        set(v) = prefs.edit().putBoolean("skip_countdowns", v).apply()

    var overlayEnabled: Boolean
        get() = prefs.getBoolean("overlay_enabled", true)
        set(v) = prefs.edit().putBoolean("overlay_enabled", v).apply()

    var bubbleScale: Float
        get() = prefs.getFloat("bubble_scale", 1.0f).coerceIn(MIN_BUBBLE_SCALE, MAX_BUBBLE_SCALE)
        set(v) = prefs.edit().putFloat("bubble_scale", v.coerceIn(MIN_BUBBLE_SCALE, MAX_BUBBLE_SCALE)).apply()

    var hybridConfidenceThreshold: Float
        get() = prefs.getFloat("hybrid_threshold", 0.55f).coerceIn(0.25f, 0.90f)
        set(v) = prefs.edit().putFloat("hybrid_threshold", v.coerceIn(0.25f, 0.90f)).apply()

    var customEndpoint: CustomEndpointConfig
        get() = CustomEndpointConfig(
            label = prefs.getString("custom_label", "Custom Endpoint").orEmpty(),
            baseUrl = prefs.getString("custom_base_url", "").orEmpty(),
            model = prefs.getString("custom_model", "").orEmpty(),
            sendsScreenshot = prefs.getBoolean("custom_screenshot", true),
            coordinates = if (prefs.getString("custom_coords", "points") == "norm1000") {
                ModelCoordinates.NORMALIZED_1000
            } else {
                ModelCoordinates.POINTS
            },
        )
        set(v) = prefs.edit()
            .putString("custom_label", v.label)
            .putString("custom_base_url", v.baseUrl)
            .putString("custom_model", v.model)
            .putBoolean("custom_screenshot", v.sendsScreenshot)
            .putString("custom_coords", if (v.coordinates == ModelCoordinates.NORMALIZED_1000) "norm1000" else "points")
            .apply()

    companion object {
        const val MIN_BUBBLE_SCALE = 0.75f
        const val MAX_BUBBLE_SCALE = 1.75f
    }
}
