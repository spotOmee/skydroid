package com.skydroid.actionmodels

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class OpenRouterRouting(val wireName: String, val title: String) {
    RECOMMENDED("recommended", "Recommended"),
    ULTRAFAST("ultrafast", "Ultra Fast"),
    LATENCY("latency", "Fastest response"),
    THROUGHPUT("throughput", "Fastest generation"),
    PRICE("price", "Cheapest");

    companion object {
        fun fromWire(raw: String?): OpenRouterRouting =
            entries.firstOrNull { it.wireName == raw } ?: RECOMMENDED
    }
}

enum class ActionPreset(val id: String, val title: String) {
    DEEP_SEEK("deepseek/deepseek-v4.1-flash-1214", "DeepSeek V4.1 Flash"),
    TERRA("openai/gpt-6.1-terra", "GPT-6.1 Terra"),
    GEMINI("google/gemini-3.5-flash", "Gemini 3.5 Flash"),
    OPUS("anthropic/claude-opus-5.5", "Claude Opus 5.5");

    companion object {
        fun fromId(id: String): ActionPreset? = entries.firstOrNull { it.id == id }
    }
}

object ModelPresets {
    const val OPEN_ROUTER_URL = "https://openrouter.ai/api/v1/chat/completions"
    const val CEREBRAS_URL = "https://api.cerebras.ai/v1/chat/completions"
    const val GMI_URL = "https://api.gmi-serving.com/v1/chat/completions"

    fun openRouterModel(
        id: String,
        apiKey: String,
        routing: OpenRouterRouting? = null,
        effort: String? = null,
        providerTag: String? = null,
    ): ChatCompletionsActionModel {
        val extra = linkedMapOf<String, JsonElement>(
            "max_tokens" to JsonPrimitive(2000),
            "usage" to buildJsonObject { put("include", true) },
        )
        var name = id
        var timeoutSeconds = 30L
        var coords = ModelCoordinates.POINTS

        when (ActionPreset.fromId(id)) {
            ActionPreset.DEEP_SEEK -> {
                name = "deepseek-v4.1-flash"
                timeoutSeconds = 8L
                extra["provider"] = buildJsonObject {
                    put("order", buildJsonArray {
                        add(JsonPrimitive("modal/fast"))
                        add(JsonPrimitive("fireworks/ultrafast"))
                        add(JsonPrimitive("particle-ai/us/fast"))
                    })
                    put("allow_fallbacks", false)
                }
            }
            ActionPreset.TERRA -> {
                name = "gpt-6.1-terra"
                timeoutSeconds = 15L
                extra["provider"] = buildJsonObject {
                    put("order", buildJsonArray {
                        add(JsonPrimitive("openai/fast"))
                        add(JsonPrimitive("openai"))
                    })
                    put("allow_fallbacks", false)
                }
            }
            ActionPreset.GEMINI -> {
                name = "gemini-3.5-flash"
                timeoutSeconds = 15L
                coords = ModelCoordinates.NORMALIZED_1000
            }
            ActionPreset.OPUS -> {
                name = "claude-opus-5.5"
            }
            null -> {
                if (id.startsWith("google/gemini-")) coords = ModelCoordinates.NORMALIZED_1000
            }
        }

        if (providerTag != null) {
            extra["provider"] = buildJsonObject {
                put("order", buildJsonArray { add(JsonPrimitive(providerTag)) })
                put("allow_fallbacks", false)
            }
        } else if (routing != null && (routing != OpenRouterRouting.RECOMMENDED || "provider" !in extra)) {
            val sort = when (routing) {
                OpenRouterRouting.ULTRAFAST -> {
                    extra["service_tier"] = JsonPrimitive("ultrafast")
                    "latency"
                }
                OpenRouterRouting.RECOMMENDED, OpenRouterRouting.LATENCY -> "latency"
                OpenRouterRouting.THROUGHPUT -> "throughput"
                OpenRouterRouting.PRICE -> "price"
            }
            extra["provider"] = buildJsonObject {
                put("sort", sort)
                put("allow_fallbacks", true)
            }
        }

        if (effort != null) {
            extra["reasoning"] = buildJsonObject { put("effort", effort) }
        }

        return ChatCompletionsActionModel(
            ChatCompletionsActionModel.Configuration(
                endpoint = OPEN_ROUTER_URL,
                apiKey = apiKey,
                model = id,
                name = name,
                extraBody = extra,
                extraHeaders = mapOf("X-Title" to "Skydroid"),
                timeoutSeconds = timeoutSeconds,
                coordinates = coords,
            ),
        )
    }

    fun inkling(apiKey: String, reasoningEffort: String? = null): ChatCompletionsActionModel {
        val extra = linkedMapOf<String, JsonElement>(
            "max_tokens" to JsonPrimitive(2000),
            "stream_options" to buildJsonObject { put("include_usage", true) },
        )
        if (!reasoningEffort.isNullOrBlank() && reasoningEffort != "standard") {
            extra["reasoning_effort"] = JsonPrimitive(reasoningEffort)
        }
        return ChatCompletionsActionModel(
            ChatCompletionsActionModel.Configuration(
                endpoint = CEREBRAS_URL,
                apiKey = apiKey,
                model = "inkling-2-small",
                name = "inkling-2-small",
                extraBody = extra,
                timeoutSeconds = 10L,
            ),
        )
    }

    fun gmiTerra(apiKey: String): ChatCompletionsActionModel = ChatCompletionsActionModel(
        ChatCompletionsActionModel.Configuration(
            endpoint = GMI_URL,
            apiKey = apiKey,
            model = "openai/gpt-6.1-terra",
            name = "gpt-6.1-terra",
            extraBody = mapOf("stream_options" to buildJsonObject { put("include_usage", true) }),
        ),
    )

    fun gmiFlashLite(apiKey: String): ChatCompletionsActionModel = ChatCompletionsActionModel(
        ChatCompletionsActionModel.Configuration(
            endpoint = GMI_URL,
            apiKey = apiKey,
            model = "google/gemini-3.5-flash-lite",
            name = "gemini-3.5-flash-lite",
            extraBody = mapOf("stream_options" to buildJsonObject { put("include_usage", true) }),
            coordinates = ModelCoordinates.NORMALIZED_1000,
        ),
    )

    fun customOpenAi(
        baseUrl: String,
        model: String,
        apiKey: String,
        label: String = model,
        sendsScreenshot: Boolean = true,
        coordinates: ModelCoordinates = ModelCoordinates.POINTS,
        timeoutSeconds: Long = 30L,
    ): ChatCompletionsActionModel {
        val normalized = baseUrl.trim().trimEnd('/')
        val endpoint = if (normalized.endsWith("/chat/completions")) normalized else "$normalized/chat/completions"
        return ChatCompletionsActionModel(
            ChatCompletionsActionModel.Configuration(
                endpoint = endpoint,
                apiKey = apiKey,
                model = model.trim(),
                name = label.ifBlank { model.trim() },
                extraBody = mapOf("max_tokens" to JsonPrimitive(2000)),
                timeoutSeconds = timeoutSeconds,
                sendsScreenshot = sendsScreenshot,
                coordinates = coordinates,
            ),
        )
    }
}
