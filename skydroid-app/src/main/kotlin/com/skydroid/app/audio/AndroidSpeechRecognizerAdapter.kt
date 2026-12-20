package com.skydroid.app.audio

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.skydroid.protocol.SpeechEvent
import com.skydroid.protocol.SpeechRecognizing
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import java.util.Locale

/**
 * Built-in Android [SpeechRecognizer] adapter (prefers on-device recognition on API 31+),
 * with 0.7 s silence endpointing and continuous restart loop matching Stardive's `SpeechPipeline`.
 */
class AndroidSpeechRecognizerAdapter(
    private val context: Context,
    private val preferOffline: Boolean = true,
    private val endpointSilenceMs: Long = 700L,
) : SpeechRecognizing {

    private val eventChannel = Channel<SpeechEvent>(Channel.UNLIMITED)
    override val events: Flow<SpeechEvent> = eventChannel.receiveAsFlow()

    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var running = false
    private var currentText = ""
    private val endpointRunnable = Runnable { finishUtterance() }

    val isUsingOnDevice: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    override suspend fun start(sampleRate: Double) {
        mainHandler.post {
            if (running) return@post
            if (!SpeechRecognizer.isRecognitionAvailable(context) && !isUsingOnDevice) {
                eventChannel.trySend(SpeechEvent.Failed("Speech recognition is unavailable on this device. Download Whistle or configure Soniox/OpenRouter."))
                return@post
            }
            running = true
            beginListening()
        }
    }

    override fun append(pcm16: ByteArray) {
        // Android SpeechRecognizer manages its own microphone capture.
    }

    override suspend fun stop() {
        mainHandler.post {
            running = false
            mainHandler.removeCallbacks(endpointRunnable)
            currentText = ""
            try {
                recognizer?.cancel()
                recognizer?.destroy()
            } catch (_: Throwable) {
                // Ignore cleanup failure.
            }
            recognizer = null
            eventChannel.close()
        }
    }

    private fun beginListening() {
        if (!running) return
        try {
            recognizer?.destroy()
            val sr = if (preferOffline && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
            ) {
                SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            } else {
                SpeechRecognizer.createSpeechRecognizer(context)
            }
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onPartialResults(partialResults: Bundle?) {
                    val text = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (text.isNotEmpty() && text != currentText) {
                        currentText = text
                        eventChannel.trySend(SpeechEvent.Partial(text))
                        mainHandler.removeCallbacks(endpointRunnable)
                        mainHandler.postDelayed(endpointRunnable, endpointSilenceMs)
                    }
                }

                override fun onResults(results: Bundle?) {
                    val text = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (text.isNotEmpty()) currentText = text
                    finishUtterance()
                }

                override fun onError(error: Int) {
                    if (!running) return
                    if (currentText.isNotEmpty()) {
                        finishUtterance(restartDelayMs = 250L)
                    } else {
                        mainHandler.postDelayed({ beginListening() }, 350L)
                    }
                }
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                if (preferOffline) {
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                }
            }
            recognizer = sr
            sr.startListening(intent)
        } catch (e: Throwable) {
            if (running) {
                mainHandler.postDelayed({ beginListening() }, 500L)
            }
        }
    }

    private fun finishUtterance(restartDelayMs: Long = 100L) {
        mainHandler.removeCallbacks(endpointRunnable)
        val text = currentText.trim()
        currentText = ""
        if (text.isNotEmpty()) {
            eventChannel.trySend(SpeechEvent.Utterance(text))
        }
        try {
            recognizer?.cancel()
        } catch (_: Throwable) {
            // Ignore.
        }
        if (running) {
            mainHandler.postDelayed({ beginListening() }, restartDelayMs)
        }
    }
}
