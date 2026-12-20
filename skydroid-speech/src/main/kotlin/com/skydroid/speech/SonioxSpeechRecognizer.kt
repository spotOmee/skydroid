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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Streaming speech recognition against Soniox Realtime v6 WebSocket API.
 * Features keepalive pings (5 s), automatic reconnection with audio replay ledger,
 * and semantic endpointing with a local fallback timer.
 */
class SonioxSpeechRecognizer(
    private val apiKey: String,
    private val model: String = DEFAULT_MODEL,
    private val languageHints: List<String> = listOf("en"),
    private val endpoint: SonioxEndpointSettings = SonioxEndpointSettings(),
    private val wsUrl: String = DEFAULT_WS_URL,
    private val client: OkHttpClient = defaultClient,
) : SpeechRecognizing {

    private val eventChannel = Channel<SpeechEvent>(Channel.UNLIMITED)
    override val events: Flow<SpeechEvent> = eventChannel.receiveAsFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val audioLedger = AudioLedger()
    private val stopped = AtomicBoolean(false)
    private val finalText = StringBuilder()
    private var lastPartialText = ""
    private var lastTranscriptChangeMs = 0L
    private var socket: WebSocket? = null
    private var sampleRate = 16_000
    private var keepAliveJob: Job? = null
    private var reconnectJob: Job? = null
    private var fallbackJob: Job? = null
    private var connected = false

    override suspend fun start(sampleRate: Double) {
        require(sampleRate > 0 && sampleRate == sampleRate.toInt().toDouble()) {
            "Invalid sample rate: $sampleRate"
        }
        this.sampleRate = sampleRate.toInt()
        connectSocket(isReconnect = false)
        keepAliveJob = scope.launch {
            while (isActive && !stopped.get()) {
                delay(5_000L)
                if (connected) {
                    socket?.send("""{"type":"ping"}""")
                }
            }
        }
        endpoint.fallbackDelayMs?.let { delayMs ->
            fallbackJob = scope.launch {
                while (isActive && !stopped.get()) {
                    delay(250L)
                    synchronized(this@SonioxSpeechRecognizer) {
                        if (lastPartialText.isNotEmpty() &&
                            System.currentTimeMillis() - lastTranscriptChangeMs >= delayMs
                        ) {
                            flushCurrentAsUtterance()
                            socket?.send("""{"type":"finalize"}""")
                        }
                    }
                }
            }
        }
    }

    private fun connectSocket(isReconnect: Boolean) {
        if (stopped.get()) return
        val req = Request.Builder()
            .url(wsUrl)
            .header("Authorization", "Bearer $apiKey")
            .build()
        socket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (stopped.get()) {
                    webSocket.close(1000, null)
                    return
                }
                connected = true
                val config = buildJsonObject {
                    put("api_key", apiKey)
                    put("model", model)
                    put("audio_format", "pcm_s16le")
                    put("sample_rate", sampleRate)
                    put("num_channels", 1)
                    put("enable_endpoint_detection", true)
                    put("endpoint_latency_adjustment_level", endpoint.latencyAdjustmentLevel)
                    put("endpoint_sensitivity", endpoint.sensitivity)
                    put("max_endpoint_delay_ms", endpoint.maxDelayMs)
                    if (languageHints.isNotEmpty()) {
                        put("language_hints", buildJsonArray { languageHints.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
                    }
                }
                webSocket.send(config.toString())
                if (isReconnect) {
                    for (chunk in audioLedger.pendingChunks()) {
                        webSocket.send(chunk.toByteString())
                    }
                }
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleMessage(text)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                connected = false
                if (stopped.get()) return
                val code = response?.code
                if (code == 401 || code == 403 || code == 400) {
                    fail("Soniox rejected the session (HTTP $code). Check your API key and balance.")
                } else {
                    scheduleReconnect()
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                connected = false
                if (!stopped.get() && code != 1000) {
                    scheduleReconnect()
                }
            }
        })
    }

    private fun scheduleReconnect() {
        if (stopped.get() || reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            delay(1_000L)
            if (!stopped.get()) connectSocket(isReconnect = true)
        }
    }

    private fun handleMessage(raw: String) {
        val obj = try {
            json.parseToJsonElement(raw).jsonObject
        } catch (_: Exception) {
            return
        }
        val errCode = obj["error_code"]?.jsonPrimitive?.intOrNull
        val errMsg = obj["error_message"]?.jsonPrimitive?.contentOrNull
        if (errCode != null || errMsg != null) {
            if (errCode == 401 || errCode == 402 || errCode == 403) {
                fail(errMsg ?: "Soniox session refused ($errCode).")
                return
            }
            scheduleReconnect()
            return
        }
        obj["final_audio_proc_ms"]?.jsonPrimitive?.longOrNull?.let { audioLedger.acknowledgeFinalMs(it) }

        val tokens = obj["tokens"]?.jsonArray ?: return
        val provisional = StringBuilder()
        var sawEnd = false
        synchronized(this) {
            for (tokenEl in tokens) {
                val tok = tokenEl.jsonObject
                val text = tok["text"]?.jsonPrimitive?.contentOrNull ?: continue
                if (text == "<end>" || text == "<fin>") {
                    sawEnd = true
                    continue
                }
                val isFinal = tok["is_final"]?.jsonPrimitive?.booleanOrNull == true
                if (isFinal) finalText.append(text) else provisional.append(text)
            }
            val combined = (finalText.toString() + provisional.toString()).trim()
            if (combined.isNotEmpty() && combined != lastPartialText) {
                lastPartialText = combined
                lastTranscriptChangeMs = System.currentTimeMillis()
                eventChannel.trySend(SpeechEvent.Partial(combined))
            }
            if (sawEnd) {
                flushCurrentAsUtterance()
            }
        }
    }

    private fun flushCurrentAsUtterance() {
        val text = finalText.toString().trim().ifEmpty { lastPartialText.trim() }
        finalText.setLength(0)
        lastPartialText = ""
        if (text.isNotEmpty()) {
            eventChannel.trySend(SpeechEvent.Utterance(text))
        }
    }

    override fun append(pcm16: ByteArray) {
        if (pcm16.isEmpty() || stopped.get()) return
        if (!audioLedger.append(pcm16)) {
            fail("Soniox audio buffer exceeded 5 minutes without a connection.")
            return
        }
        if (connected) {
            socket?.send(pcm16.toByteString())
        }
    }

    override suspend fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        keepAliveJob?.cancel()
        fallbackJob?.cancel()
        reconnectJob?.cancel()
        try {
            if (connected) {
                socket?.send(ByteArray(0).toByteString())
                delay(300L)
            }
        } catch (_: CancellationException) {
            // Ignore during teardown.
        } finally {
            synchronized(this) { flushCurrentAsUtterance() }
            connected = false
            socket?.close(1000, "done")
            socket = null
            audioLedger.clear()
            eventChannel.close()
            scope.cancel()
        }
    }

    private fun fail(reason: String) {
        if (stopped.compareAndSet(false, true)) {
            keepAliveJob?.cancel()
            fallbackJob?.cancel()
            reconnectJob?.cancel()
            connected = false
            socket?.close(1000, "error")
            socket = null
            eventChannel.trySend(SpeechEvent.Failed(reason))
            eventChannel.close()
            scope.cancel()
        }
    }

    companion object {
        const val DEFAULT_MODEL = "stt-rt-v6"
        const val DEFAULT_WS_URL = "wss://stt-rt.soniox.com/transcribe-websocket"
        private val json = Json { ignoreUnknownKeys = true }
        val defaultClient: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
    }
}
