package com.skydroid.speech

/**
 * Low-latency semantic endpointing defaults matching Stardive's Soniox settings.
 */
data class SonioxEndpointSettings(
    val latencyAdjustmentLevel: Int = 2,
    val sensitivity: Double = 0.3,
    val maxDelayMs: Int = 1500,
    val fallbackDelayMs: Long? = 2000L,
)

/**
 * Tracks unfinalized PCM chunks so a reconnecting Soniox socket can replay them without drops
 * or duplicates.
 */
class AudioLedger(
    private val bytesPerSecond: Long = 32_000L,
    private val maxBufferedSeconds: Long = 300L,
) {
    private data class Chunk(val startByte: Long, val data: ByteArray)

    private val chunks = ArrayDeque<Chunk>()
    private var totalWritten = 0L
    private var finalizedUpTo = 0L

    @Synchronized
    fun append(pcm16: ByteArray): Boolean {
        val maxBytes = bytesPerSecond * maxBufferedSeconds
        if ((totalWritten - finalizedUpTo) + pcm16.size > maxBytes) return false
        chunks.addLast(Chunk(totalWritten, pcm16))
        totalWritten += pcm16.size
        return true
    }

    @Synchronized
    fun acknowledgeFinalMs(ms: Long) {
        val bytePos = (ms * bytesPerSecond) / 1000L
        if (bytePos > finalizedUpTo) {
            finalizedUpTo = bytePos
        }
        while (chunks.isNotEmpty() && chunks.first().startByte + chunks.first().data.size <= finalizedUpTo) {
            chunks.removeFirst()
        }
    }

    @Synchronized
    fun pendingChunks(): List<ByteArray> = chunks.map { it.data }

    @Synchronized
    fun clear() {
        chunks.clear()
        totalWritten = 0L
        finalizedUpTo = 0L
    }
}
