package com.skydroid.offline

/**
 * Direct JNI bridge to Cactus 4.2.2 (`libcactus.a` statically linked into `libskydroid_needle.so`).
 */
internal object NeedleNative {
    @Volatile
    var loaded: Boolean = false
        private set

    init {
        try {
            System.loadLibrary("skydroid_needle")
            loaded = true
        } catch (_: UnsatisfiedLinkError) {
            loaded = false
        }
    }

    const val MODEL_TEXT = 1
    const val MODEL_SPEECH = 2
    const val MODEL_VISION = 4

    @JvmStatic external fun nativeLoadFile(path: String): Int
    @JvmStatic external fun nativeLoadExtraFile(path: String): Int
    @JvmStatic external fun nativeModels(): Int
    @JvmStatic external fun nativeLastError(): String
    @JvmStatic external fun nativeSetThreads(threads: Int)
    @JvmStatic external fun nativeReset()
    @JvmStatic external fun nativeInit(systemPrompt: String, toolsJson: String, toolIndexPath: String?): Int
    @JvmStatic external fun nativeComplete(input: String, maxNewTokens: Int): String?
    @JvmStatic external fun nativeEmbed(input: String): FloatArray?
    @JvmStatic external fun nativeTranscribe(pcm: FloatArray, language: String?, keywords: String?): String?
    @JvmStatic external fun nativeStreamTranscribeProcess(pcm: FloatArray, language: String?, keywords: String?): String?
    @JvmStatic external fun nativeStreamTranscribeStop(): String?
    @JvmStatic external fun nativeDescribe(rgb: ByteArray, width: Int, height: Int, options: String?): String?
}
