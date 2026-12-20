package com.skydroid.app.security

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

enum class KeyProvider(
    val title: String,
    val subtitle: String,
    val secretName: KeystoreSecretStore.Name,
    val dashboardUrl: String,
    private val checkEndpoint: String?,
) {
    OPEN_ROUTER(
        title = "OpenRouter",
        subtitle = "Cloud actions & live/after-pause voice",
        secretName = KeystoreSecretStore.Name.OPENROUTER,
        dashboardUrl = "https://openrouter.ai/settings/keys",
        checkEndpoint = "https://openrouter.ai/api/v1/key",
    ),
    SONIOX(
        title = "Soniox",
        subtitle = "Optional low-latency live transcription",
        secretName = KeystoreSecretStore.Name.SONIOX,
        dashboardUrl = "https://console.soniox.com/",
        checkEndpoint = "https://api.soniox.com/v1/models",
    ),
    CEREBRAS(
        title = "Cerebras",
        subtitle = "Optional fast inkling-2-small key",
        secretName = KeystoreSecretStore.Name.CEREBRAS,
        dashboardUrl = "https://cloud.cerebras.ai/",
        checkEndpoint = "https://api.cerebras.ai/v1/models",
    ),
    GMI(
        title = "GMI Cloud",
        subtitle = "Optional GPT Terra / Flash Lite key",
        secretName = KeystoreSecretStore.Name.GMI,
        dashboardUrl = "https://www.gmicloud.ai/",
        checkEndpoint = null,
    );

    enum class Check(val message: String) {
        ACCEPTED("Connection successful. Key accepted."),
        REJECTED("Access denied. Check the key and its permissions."),
        LIMITED("Too many requests. Try again later."),
        UNAVAILABLE("Couldn't verify this key. Try again later."),
        OFFLINE("Couldn't connect. Check your internet connection."),
    }

    suspend fun check(key: String): Check = withContext(Dispatchers.IO) {
        val url = checkEndpoint ?: return@withContext Check.UNAVAILABLE
        try {
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $key")
                .header("Cache-Control", "no-store")
                .build()
            noRedirectClient.newCall(req).execute().use { resp ->
                when (resp.code) {
                    401, 403 -> Check.REJECTED
                    429 -> Check.LIMITED
                    200 -> {
                        val body = resp.body?.string().orEmpty()
                        val obj = json.parseToJsonElement(body).jsonObject
                        val valid = when (this@KeyProvider) {
                            OPEN_ROUTER -> obj["data"] is JsonObject
                            SONIOX -> obj["models"] is JsonArray
                            CEREBRAS -> obj["data"] is JsonArray
                            GMI -> true
                        }
                        if (valid) Check.ACCEPTED else Check.UNAVAILABLE
                    }
                    else -> Check.UNAVAILABLE
                }
            }
        } catch (_: Throwable) {
            Check.OFFLINE
        }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private val noRedirectClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()

        fun cleaned(input: String): String? {
            val v = input.trim()
            if (v.isEmpty()) return null
            return if (v.toByteArray(Charsets.UTF_8).all { it in 33..126 }) v else null
        }
    }
}
