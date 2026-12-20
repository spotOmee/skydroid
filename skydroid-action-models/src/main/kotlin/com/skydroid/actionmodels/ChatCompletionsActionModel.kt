package com.skydroid.actionmodels

import com.skydroid.protocol.Action
import com.skydroid.protocol.ActionModel
import com.skydroid.protocol.ModelEvent
import com.skydroid.protocol.ModelRequest
import com.skydroid.protocol.ModelTiming
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.Base64
import java.util.concurrent.TimeUnit

/**
 * OpenAI-compatible streaming chat-completions [ActionModel].
 * Supports OpenRouter, Cerebras, GMI Cloud, OpenAI, Groq, local Ollama/LM Studio, etc.
 */
class ChatCompletionsActionModel(
    val configuration: Configuration,
    private val baseClient: OkHttpClient = sharedClient,
) : ActionModel {

    data class Configuration(
        val endpoint: String,
        val apiKey: String,
        val model: String,
        val name: String = model,
        val extraBody: Map<String, JsonElement> = emptyMap(),
        val extraHeaders: Map<String, String> = emptyMap(),
        val timeoutSeconds: Long = 30,
        val sendsScreenshot: Boolean = true,
        val coordinates: ModelCoordinates = ModelCoordinates.POINTS,
    ) {
        override fun toString(): String =
            "$name ($model at $endpoint, timeout ${timeoutSeconds}s, screenshot=${if (sendsScreenshot) "on" else "off"}, $coordinates)"
    }

    override val name: String get() = configuration.name

    private val client: OkHttpClient = baseClient.newBuilder()
        .callTimeout(configuration.timeoutSeconds, TimeUnit.SECONDS)
        .readTimeout(configuration.timeoutSeconds, TimeUnit.SECONDS)
        .build()

    override fun actions(request: ModelRequest): Flow<ModelEvent> = flow {
        val httpRequest = buildRequest(request)
        val startNs = System.nanoTime()
        val call = client.newCall(httpRequest)
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    val bodyText = try {
                        response.body?.string()?.take(8192).orEmpty()
                    } catch (_: IOException) {
                        ""
                    }
                    val message = parseServerMessage(bodyText) ?: response.message.ifEmpty { "Request failed" }
                    val err = if (response.code == 429) {
                        val retryAfter = response.header("Retry-After")?.trim()?.toDoubleOrNull()
                        ActionModelError.RateLimited(retryAfter, message)
                    } else {
                        ActionModelError.Http(response.code, message)
                    }
                    throw redactKey(configuration.apiKey, err)
                }

                val source = response.body?.source()
                    ?: throw ActionModelError.BadReply("Empty response body")

                val decoder = ServerSentEventDecoder()
                val parser = ActionLineParser()
                var firstTokenMs: Double? = null
                var firstActionMs: Double? = null
                var promptTokens = 0
                var completionTokens = 0
                var emittedAny = false
                var sawDone = false

                fun elapsedMs(): Double = (System.nanoTime() - startNs) / 1_000_000.0

                suspend fun processPayload(payload: String) {
                    if (payload == "[DONE]") {
                        sawDone = true
                        return
                    }
                    val obj = try {
                        json.parseToJsonElement(payload).jsonObject
                    } catch (_: Exception) {
                        return
                    }
                    obj["error"]?.let { errEl ->
                        val msg = (errEl as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
                            ?: errEl.toString()
                        throw ActionModelError.BadReply(msg)
                    }
                    obj["usage"]?.let { usageEl ->
                        if (usageEl is JsonObject) {
                            usageEl["prompt_tokens"]?.jsonPrimitive?.intOrNull?.let { promptTokens = it }
                            usageEl["completion_tokens"]?.jsonPrimitive?.intOrNull?.let { completionTokens = it }
                        }
                    }
                    val choices = (obj["choices"] as? JsonArray) ?: return
                    val choice = choices.firstOrNull()?.jsonObject ?: return
                    val deltaObj = choice["delta"]?.jsonObject ?: return
                    val content = deltaObj["content"]?.jsonPrimitive?.contentOrNull
                    val reasoning = deltaObj["reasoning"]?.jsonPrimitive?.contentOrNull
                        ?: deltaObj["reasoning_content"]?.jsonPrimitive?.contentOrNull
                    if (firstTokenMs == null && (!content.isNullOrEmpty() || !reasoning.isNullOrEmpty())) {
                        firstTokenMs = elapsedMs()
                    }
                    if (!content.isNullOrEmpty()) {
                        for (action in parser.feed(content)) {
                            if (firstActionMs == null) firstActionMs = elapsedMs()
                            emittedAny = true
                            emit(ModelEvent.ActionEmitted(toScreen(action, request)))
                        }
                    }
                }

                while (!source.exhausted() && !sawDone) {
                    currentCoroutineContext().ensureActive()
                    val rawLine = source.readUtf8Line() ?: break
                    val payload = decoder.pushLine(rawLine) ?: continue
                    processPayload(payload)
                }
                decoder.flush()?.let { if (!sawDone) processPayload(it) }
                currentCoroutineContext().ensureActive()

                for (action in parser.finish()) {
                    if (firstActionMs == null) firstActionMs = elapsedMs()
                    emittedAny = true
                    emit(ModelEvent.ActionEmitted(toScreen(action, request)))
                }
                if (!emittedAny) {
                    throw ActionModelError.BadReply("The model returned no actions")
                }
                val totalMs = elapsedMs()
                emit(
                    ModelEvent.Finished(
                        ModelTiming(
                            firstTokenMs = firstTokenMs ?: totalMs,
                            firstActionMs = firstActionMs ?: totalMs,
                            totalMs = totalMs,
                            promptTokens = promptTokens,
                            completionTokens = completionTokens,
                        ),
                    ),
                )
            }
        } catch (e: CancellationException) {
            call.cancel()
            throw e
        } catch (e: SocketTimeoutException) {
            throw ActionModelError.TimedOut(configuration.timeoutSeconds.toDouble())
        } catch (e: ActionModelError) {
            throw redactKey(configuration.apiKey, e)
        } catch (e: IOException) {
            if (currentCoroutineContext()[kotlinx.coroutines.Job]?.isCancelled == true) {
                throw CancellationException("Model request cancelled", e)
            }
            throw redactKey(configuration.apiKey, ActionModelError.Network(e.message ?: "Network error"))
        }
    }.flowOn(Dispatchers.IO)

    private fun toScreen(action: Action, request: ModelRequest): Action =
        configuration.coordinates.toScreen(action, request.observation.width, request.observation.height)

    internal fun buildRequest(request: ModelRequest): Request {
        val text = ActionPrompt.userText(request, configuration.coordinates)
        val jpeg = request.observation.jpeg
        val userContent: JsonElement = if (configuration.sendsScreenshot && jpeg != null && jpeg.isNotEmpty()) {
            val b64 = Base64.getEncoder().encodeToString(jpeg)
            buildJsonArray {
                add(buildJsonObject {
                    put("type", "text")
                    put("text", text)
                })
                add(buildJsonObject {
                    put("type", "image_url")
                    put("image_url", buildJsonObject {
                        put("url", "data:image/jpeg;base64,$b64")
                    })
                })
            }
        } else {
            JsonPrimitive(text)
        }

        val bodyMap = linkedMapOf<String, JsonElement>(
            "model" to JsonPrimitive(configuration.model),
            "stream" to JsonPrimitive(true),
            "messages" to buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put("content", ActionPrompt.system(configuration.coordinates))
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", userContent)
                })
            },
        )
        for ((k, v) in configuration.extraBody) {
            bodyMap[k] = v
        }
        val payload = JsonObject(bodyMap).toString()

        val builder = Request.Builder()
            .url(configuration.endpoint)
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .header("Content-Type", "application/json")
            .header("Accept", "text/event-stream")
        if (configuration.apiKey.isNotEmpty()) {
            builder.header("Authorization", "Bearer ${configuration.apiKey}")
        }
        for ((k, v) in configuration.extraHeaders) {
            builder.header(k, v)
        }
        return builder.build()
    }

    private fun parseServerMessage(body: String): String? {
        if (body.isBlank()) return null
        try {
            val obj = json.parseToJsonElement(body).jsonObject
            (obj["error"] as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull?.let { return it }
            (obj["message"] ?: obj["error"] ?: obj["detail"])?.jsonPrimitive?.contentOrNull?.let { return it }
        } catch (_: Exception) {
            // Fall through to raw snippet.
        }
        return body.trim().take(500).ifEmpty { null }
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        internal val json = Json { ignoreUnknownKeys = true }
        val sharedClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .build()

        fun redactKey(key: String, error: ActionModelError): ActionModelError {
            fun redact(text: String): String {
                if (key.isEmpty()) return text
                val targets = if (key.length < 12) listOf(key) else listOf(key, key.take(8), key.takeLast(4))
                return targets.fold(text) { acc, secret -> acc.replace(secret, "[key]") }
            }
            return when (error) {
                is ActionModelError.RateLimited -> ActionModelError.RateLimited(error.retryAfterSeconds, redact(error.message ?: ""))
                is ActionModelError.Http -> ActionModelError.Http(error.status, redact(error.message ?: ""))
                is ActionModelError.Network -> ActionModelError.Network(redact(error.message ?: ""))
                is ActionModelError.BadReply -> ActionModelError.BadReply(redact(error.message ?: ""))
                is ActionModelError.TimedOut -> error
            }
        }
    }
}
