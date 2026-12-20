package com.skydroid.app.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import kotlin.math.sqrt

/**
 * Captures 16 kHz mono 16-bit PCM directly for speech recognizers, with audio-level metering
 * and route-change / stall detection mirroring Stardive's `MicCapture` + `AudioInputMonitor`.
 */
class MicCapture(
    private val context: Context,
    private val onPcm16: (ByteArray) -> Unit,
    private val onRouteChanged: () -> Unit,
    private val onStalled: (String) -> Unit,
) {
    private var recorder: AudioRecord? = null
    @Volatile private var running = false
    private var thread: Thread? = null
    @Volatile var level: Float = 0f
        private set
    @Volatile var buffersRead: Long = 0L
        private set
    @Volatile private var lastBufferMs: Long = 0L

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var callbackRegistered = false
    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            if (running) onRouteChanged()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            if (running) onRouteChanged()
        }
    }

    @SuppressLint("MissingPermission")
    fun start(meterOnly: Boolean = false) {
        if (running) return
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val bufBytes = maxOf(minBuf, CHUNK_BYTES * 4)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufBytes,
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release()
            throw IllegalStateException("Microphone couldn't be initialized.")
        }
        recorder = rec
        running = true
        lastBufferMs = System.currentTimeMillis()
        rec.startRecording()
        if (!callbackRegistered) {
            audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
            callbackRegistered = true
        }
        thread = Thread({
            val buf = ByteArray(CHUNK_BYTES)
            var retried = false
            while (running) {
                val n = rec.read(buf, 0, buf.size)
                if (n > 0) {
                    buffersRead += 1
                    lastBufferMs = System.currentTimeMillis()
                    retried = false
                    level = rmsLevel(buf, n)
                    if (!meterOnly) {
                        onPcm16(buf.copyOf(n))
                    }
                } else if (System.currentTimeMillis() - lastBufferMs > 2_000L) {
                    if (retried) {
                        onStalled("No microphone audio. Check your input device and tap Talk again.")
                        break
                    } else {
                        retried = true
                        onRouteChanged()
                        lastBufferMs = System.currentTimeMillis()
                    }
                }
            }
        }, "skydroid-mic").apply { start() }
    }

    fun stop() {
        if (!running) return
        running = false
        if (callbackRegistered) {
            audioManager.unregisterAudioDeviceCallback(deviceCallback)
            callbackRegistered = false
        }
        try {
            thread?.join(300L)
        } catch (_: InterruptedException) {
            // Ignored during teardown.
        }
        thread = null
        try {
            recorder?.stop()
        } catch (_: Throwable) {
            // Already stopped.
        }
        recorder?.release()
        recorder = null
        level = 0f
    }

    private fun rmsLevel(bytes: ByteArray, length: Int): Float {
        var sumSq = 0.0
        var count = 0
        var i = 0
        while (i + 1 < length) {
            val lo = bytes[i].toInt() and 0xFF
            val hi = bytes[i + 1].toInt()
            val sample = ((hi shl 8) or lo).toShort().toFloat() / 32768f
            sumSq += sample * sample
            count += 1
            i += 2
        }
        if (count == 0) return 0f
        return (sqrt(sumSq / count).toFloat() * 8f).coerceIn(0f, 1f)
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val CHUNK_BYTES = 1280 // 40 ms @ 16 kHz mono PCM16
    }
}
