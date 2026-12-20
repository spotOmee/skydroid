package com.skydroid.speech

import com.skydroid.protocol.SpeechEvent
import com.skydroid.protocol.SpeechRecognizing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URLEncoder
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * OpenRouter speech recognizer supporting both Live Realtime WebSocket models and
 * after-pause REST WAV transcription models.
 */
class OpenRouterSpeechRecognizer(
    private val apiKey: String,
    private val model: Model,
    private val client: OkHttpClient = defaultClient,
    private val liveWsBaseUrl: String = "wss://openrouter.ai/api/alpha/realtime",
    private val transcriptionsUrl: String = "https://openrouter.ai/api/v1/audio/transcriptions",
) : SpeechRecognizing {

    enum class Model(val wireId: String, val title: String, val isLive: Boolean) {
        SCRIBE_LIVE("elevenlabs/scribe-v3-live", "Scribe v3 Live", true),
        SCRIBE_REALTIME("elevenlabs/scribe-v2-realtime", "Scribe v2 Realtime", true),
        WHISPER_TURBO("openai/whisper-large-v3-turbo", "Whisper v3 Turbo", false),
        TRANSCRIBE_MINI("openai/gpt-4o-mini-transcribe", "GPT-4o Mini Transcribe", false),
        NOVA("deepgram/nova-3", "Nova-3", false),
        SCRIBE("elevenlabs/scribe-v2", "Scribe v2", false);

        companion object {
            fun fromWireId(id: String?): Model? = entries.firstOrNull { it.wireId == id }
        }
    }

    private val eventChannel = Channel<SpeechEvent>(Channel.UNLIMITED)
    override val events: Flow<SpeechEvent> = eventChannel.receiveAsFlow()

    private val audioChannel = Channel<ByteArray>(capacity = 128)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stopped = AtomicBoolean(false)
    private var socket: WebSocket? = null
    private var worker: Job? = null

    override suspend fun start(sampleRate: Double) {
        require(sampleRate == 16_000.0) { "Start a new speech session with 16 kHz audio." }
        if (model.isLive) {
            val encodedModel = URLEncoder.encode(model.wireId, "UTF-8")
            val url = "$liveWsBaseUrl?model=$encodedModel&audio_format=pcm_16000&commit_strategy=vad&vad_silence_threshold_secs=0.5"
            val req = Request.Builder()
                .url(url)
                .header("Authorization", "Bearer $apiKey")
                .build()
            socket = client.newWebSocket(req, object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleLiveMessage(text)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    val code = response?.code
                    val msg = if (code == 403) {
                        "OpenRouter denied access. Live speech requires Realtime access. Try a non-live model."
                    } else if (code != null) {
                        "OpenRouter transcription failed (HTTP $code). Check your key, credits and model access."
                    } else {
                        "OpenRouter speech disconnected. Check your connection and model access."
                    }
                    fail(msg)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (!stopped.get() && code != 1000) {
                        fail("OpenRouter speech disconnected.")
                    }
                }
            })
            worker = scope.launch {
                for (chunk in audioChannel) {
                    if (stopped.get()) break
                    val b64 = Base64.getEncoder().encodeToString(chunk)
                    val msg = """{"message_type":"input_audio_chunk","audio_base_64":"$b64","sample_rate":16000,"commit":false}"""
                    socket?.send(msg)
                }
            }
        } else {
            worker = scope.launch {
                val vad = CommandAudio()
                try {
                    for (chunk in audioChannel) {
                        if (stopped.get()) break
                        for (clip in vad.append(chunk)) {
                            transcribeWav(clip)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    fail(e.message ?: "OpenRouter transcription failed.")
                }
            }
        }
    }

    private fun handleLiveMessage(raw: String) {
        if (stopped.get()) return
        val obj = try {
            json.parseToJsonElement(raw).jsonObject
        } catch (_: Exception) {
            return
        }
        val type = obj["message_type"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val error = obj["error"]?.jsonPrimitive?.contentOrNull
        if (error != null || type.endsWith("error")) {
            fail(error ?: "OpenRouter live transcription error.")
            return
        }
        val text = obj["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (text.isEmpty()) return
        when (type) {
            "partial_transcript" -> eventChannel.trySend(SpeechEvent.Partial(text))
            "committed_transcript" -> eventChannel.trySend(SpeechEvent.Utterance(text))
        }
    }

    private fun transcribeWav(wav: ByteArray) {
        val bodyJson = buildJsonObject {
            put("model", model.wireId)
            put("input_audio", buildJsonObject {
                put("format", "wav")
                put("data", Base64.getEncoder().encodeToString(wav))
            })
        }.toString()
        val req = Request.Builder()
            .url(transcriptionsUrl)
            .header("Authorization", "Bearer $apiKey")
            .header("Content-Type", "application/json")
            .post(bodyJson.toRequestBody(JSON_MEDIA))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw Exception("OpenRouter transcription failed (HTTP ${resp.code}). Check your key, credits and model access.")
            }
            val body = resp.body?.string().orEmpty()
            val text = json.parseToJsonElement(body).jsonObject["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (!stopped.get() && text.isNotEmpty()) {
                eventChannel.trySend(SpeechEvent.Utterance(text))
            }
        }
    }

    override fun append(pcm16: ByteArray) {
        if (pcm16.isEmpty() || stopped.get()) return
        if (audioChannel.trySend(pcm16).isFailure) {
            fail("Transcription fell behind. Start a new session.")
        }
    }

    override suspend fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        audioChannel.close()
        worker?.cancel()
        socket?.close(1000, "done")
        socket = null
        eventChannel.close()
        scope.cancel()
    }

    private fun fail(reason: String) {
        if (stopped.compareAndSet(false, true)) {
            audioChannel.close()
            worker?.cancel()
            socket?.close(1000, "error")
            socket = null
            eventChannel.trySend(SpeechEvent.Failed(reason))
            eventChannel.close()
            scope.cancel()
        }
    }

    companion object {
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val json = Json { ignoreUnknownKeys = true }
        val defaultClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}
