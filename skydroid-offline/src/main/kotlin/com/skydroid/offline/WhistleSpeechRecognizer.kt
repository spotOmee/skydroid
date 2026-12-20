package com.skydroid.offline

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
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Offline speech recognition powered by optional downloaded `whistle.cact` via Cactus 4.2.2.
 */
class WhistleSpeechRecognizer(
    private val engine: NeedleEngine,
    private val language: String = "en",
) : SpeechRecognizing {
    private val eventChannel = Channel<SpeechEvent>(Channel.UNLIMITED)
    override val events: Flow<SpeechEvent> = eventChannel.receiveAsFlow()

    private val audioChannel = Channel<ByteArray>(capacity = 128)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stopped = AtomicBoolean(false)
    private var worker: Job? = null

    override suspend fun start(sampleRate: Double) {
        require(sampleRate == 16_000.0) { "Whistle requires 16 kHz mono PCM16 audio." }
        val loaded = engine.ensureLoaded()
        if (loaded.isFailure) throw loaded.exceptionOrNull()!!
        engine.reloadExtraPacks()
        if (!engine.hasSpeechPack) {
            throw IllegalStateException("Download the Whistle pack in Settings -> Offline Models first.")
        }
        worker = scope.launch {
            val buffer = ByteArrayOutputStream()
            var voicedFrames = 0
            var quietFrames = 0
            var noiseFloor = 60.0
            val pending = ByteArrayOutputStream()
            try {
                for (chunk in audioChannel) {
                    if (stopped.get()) break
                    pending.write(chunk)
                    val all = pending.toByteArray()
                    var off = 0
                    while (all.size - off >= 640) {
                        var sumSq = 0.0
                        var i = 0
                        while (i < 640) {
                            val lo = all[off + i].toInt() and 0xFF
                            val hi = all[off + i + 1].toInt()
                            val s = ((hi shl 8) or lo).toShort().toDouble()
                            sumSq += s * s
                            i += 2
                        }
                        val energy = sqrt(sumSq / 320.0)
                        buffer.write(all, off, 640)
                        off += 640

                        if (energy > maxOf(160.0, noiseFloor * 3.0)) {
                            voicedFrames += 1
                            quietFrames = 0
                        } else if (voicedFrames == 0) {
                            noiseFloor += (energy - noiseFloor) * 0.05
                            val cur = buffer.toByteArray()
                            val keep = 640 * 10
                            if (cur.size > keep) {
                                buffer.reset()
                                buffer.write(cur, cur.size - keep, keep)
                            }
                        } else {
                            quietFrames += 1
                            if (quietFrames >= 25) {
                                if (voicedFrames >= 5) {
                                    val floats = pcm16ToFloat(buffer.toByteArray())
                                    val raw = engine.transcribe(floats, language)
                                    val text = extractText(raw)
                                    if (!stopped.get() && text.isNotEmpty()) {
                                        eventChannel.trySend(SpeechEvent.Utterance(text))
                                    }
                                }
                                buffer.reset()
                                voicedFrames = 0
                                quietFrames = 0
                            }
                        }
                    }
                    pending.reset()
                    if (off < all.size) pending.write(all, off, all.size - off)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (!stopped.get()) {
                    eventChannel.trySend(SpeechEvent.Failed(e.message ?: "Whistle transcription failed."))
                }
            }
        }
    }

    private fun pcm16ToFloat(pcm: ByteArray): FloatArray {
        val count = pcm.size / 2
        val out = FloatArray(count)
        var i = 0
        while (i < count) {
            val lo = pcm[i * 2].toInt() and 0xFF
            val hi = pcm[i * 2 + 1].toInt()
            out[i] = ((hi shl 8) or lo).toShort().toFloat() / 32768f
            i += 1
        }
        return out
    }

    private fun extractText(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return try {
            val obj = json.parseToJsonElement(raw).jsonObject
            (obj["text"] ?: obj["transcript"] ?: obj["response"])?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        } catch (_: Exception) {
            raw.trim()
        }
    }

    override fun append(pcm16: ByteArray) {
        if (pcm16.isNotEmpty() && !stopped.get()) {
            audioChannel.trySend(pcm16)
        }
    }

    override suspend fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        audioChannel.close()
        worker?.cancel()
        eventChannel.close()
        scope.cancel()
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
    }
}
