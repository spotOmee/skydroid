package com.skydroid.speech

import java.io.ByteArrayOutputStream
import kotlin.math.sqrt

/**
 * Local energy VAD that segments 16 kHz mono PCM16 into single-command WAV clips.
 * Each 20 ms frame is 320 samples (640 bytes). Keeps 200 ms preroll, cuts after 500 ms silence,
 * rejects > 30 s continuous speech.
 */
class CommandAudio {
    private val pending = ByteArrayOutputStream()
    private val samples = ByteArrayOutputStream()
    private var voicedFrames = 0
    private var quietFrames = 0
    private var noiseFloor = 60.0

    fun append(chunk: ByteArray): List<ByteArray> {
        val clips = mutableListOf<ByteArray>()
        pending.write(chunk)
        val all = pending.toByteArray()
        var offset = 0
        while (all.size - offset >= FRAME_SIZE) {
            var sumSq = 0.0
            var i = 0
            while (i < FRAME_SIZE) {
                val lo = all[offset + i].toInt() and 0xFF
                val hi = all[offset + i + 1].toInt()
                val sample = ((hi shl 8) or lo).toShort().toDouble()
                sumSq += sample * sample
                i += 2
            }
            val energy = sqrt(sumSq / 320.0)
            samples.write(all, offset, FRAME_SIZE)
            offset += FRAME_SIZE

            if (energy > maxOf(160.0, noiseFloor * 3.0)) {
                voicedFrames += 1
                quietFrames = 0
            } else if (voicedFrames == 0) {
                noiseFloor += (energy - noiseFloor) * 0.05
                val cur = samples.toByteArray()
                val keep = FRAME_SIZE * 10
                if (cur.size > keep) {
                    samples.reset()
                    samples.write(cur, cur.size - keep, keep)
                }
            } else {
                quietFrames += 1
                if (quietFrames == 25) {
                    if (voicedFrames >= 5) {
                        clips.add(wrapWav(samples.toByteArray()))
                    }
                    samples.reset()
                    voicedFrames = 0
                    quietFrames = 0
                }
            }
            if (samples.size() > 30 * 32_000) {
                throw SpeechTooLongException()
            }
        }
        pending.reset()
        if (offset < all.size) {
            pending.write(all, offset, all.size - offset)
        }
        return clips
    }

    private fun wrapWav(pcm: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(44 + pcm.size)
        fun writeAscii(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        fun writeIntLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
            out.write((v ushr 16) and 0xFF)
            out.write((v ushr 24) and 0xFF)
        }
        fun writeShortLE(v: Int) {
            out.write(v and 0xFF)
            out.write((v ushr 8) and 0xFF)
        }
        writeAscii("RIFF")
        writeIntLE(36 + pcm.size)
        writeAscii("WAVEfmt ")
        writeIntLE(16)
        writeShortLE(1) // PCM
        writeShortLE(1) // mono
        writeIntLE(16_000)
        writeIntLE(32_000)
        writeShortLE(2)
        writeShortLE(16)
        writeAscii("data")
        writeIntLE(pcm.size)
        out.write(pcm)
        return out.toByteArray()
    }

    class SpeechTooLongException : Exception("No pause detected for 30 seconds. Try a shorter command in a quieter place.")

    companion object {
        const val FRAME_SIZE = 640
    }
}
