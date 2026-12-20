package com.skydroid.offline

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Thread-safe manager around the Cactus 4.2.2 native engine hosting Needle 3 (and optional
 * Whistle speech / Mirage vision companion archives).
 */
class NeedleEngine(private val context: Context) {
    private val mutex = Mutex()
    private var weightsReady = false
    private var speechLoaded = false
    private var visionLoaded = false
    private var activeToolsKey: String? = null

    val isNativeAvailable: Boolean get() = NeedleNative.loaded
    val isLoaded: Boolean get() = weightsReady
    val hasSpeechPack: Boolean get() = speechLoaded
    val hasVisionPack: Boolean get() = visionLoaded

    suspend fun ensureLoaded(): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (weightsReady) return@withLock Result.success(Unit)
            if (!NeedleNative.loaded) {
                return@withLock Result.failure(IllegalStateException("Native Needle 3 library (libskydroid_needle.so) is unavailable on this ABI."))
            }
            try {
                val modelFile = ensureNeedleAssetExtracted()
                NeedleNative.nativeSetThreads(defaultThreadCount())
                val rc = NeedleNative.nativeLoadFile(modelFile.absolutePath)
                if (rc < 0) {
                    val err = NeedleNative.nativeLastError().ifBlank { "error code $rc" }
                    return@withLock Result.failure(IllegalStateException("Needle 3 failed to load: $err"))
                }
                weightsReady = true
                // Load optional downloaded companions if present.
                val whistle = OfflineModelManager.localFile(context, OfflinePack.WHISTLE)
                if (whistle.isFile && NeedleNative.nativeLoadExtraFile(whistle.absolutePath) >= 0) {
                    speechLoaded = (NeedleNative.nativeModels() and NeedleNative.MODEL_SPEECH) != 0
                }
                val mirage = OfflineModelManager.localFile(context, OfflinePack.MIRAGE)
                if (mirage.isFile && NeedleNative.nativeLoadExtraFile(mirage.absolutePath) >= 0) {
                    visionLoaded = (NeedleNative.nativeModels() and NeedleNative.MODEL_VISION) != 0
                }
                Result.success(Unit)
            } catch (e: Throwable) {
                Result.failure(e)
            }
        }
    }

    suspend fun reloadExtraPacks() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!weightsReady) return@withLock
            val whistle = OfflineModelManager.localFile(context, OfflinePack.WHISTLE)
            if (whistle.isFile && !speechLoaded && NeedleNative.nativeLoadExtraFile(whistle.absolutePath) >= 0) {
                speechLoaded = (NeedleNative.nativeModels() and NeedleNative.MODEL_SPEECH) != 0
            }
            val mirage = OfflineModelManager.localFile(context, OfflinePack.MIRAGE)
            if (mirage.isFile && !visionLoaded && NeedleNative.nativeLoadExtraFile(mirage.absolutePath) >= 0) {
                visionLoaded = (NeedleNative.nativeModels() and NeedleNative.MODEL_VISION) != 0
            }
        }
    }

    suspend fun complete(
        systemPrompt: String,
        toolsJson: String,
        userInput: String,
        maxNewTokens: Int = 256,
    ): String {
        val loaded = ensureLoaded()
        if (loaded.isFailure) throw loaded.exceptionOrNull()!!
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                val toolsKey = "$systemPrompt\u0000$toolsJson"
                if (activeToolsKey != toolsKey) {
                    val rc = NeedleNative.nativeInit(systemPrompt, toolsJson, null)
                    if (rc < 0) {
                        val err = NeedleNative.nativeLastError().ifBlank { "init failed ($rc)" }
                        throw IllegalStateException("Needle 3 init error: $err")
                    }
                    activeToolsKey = toolsKey
                } else {
                    // Always reset between turns to prevent history leakage across screenshots.
                    NeedleNative.nativeReset()
                }
                val raw = NeedleNative.nativeComplete(userInput, maxNewTokens)
                if (raw == null) {
                    val err = NeedleNative.nativeLastError().ifBlank { "completion failed" }
                    throw IllegalStateException("Needle 3 error: $err")
                }
                raw
            }
        }
    }

    suspend fun embed(text: String): FloatArray? {
        if (!ensureLoaded().isSuccess) return null
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                NeedleNative.nativeEmbed(text)
            }
        }
    }

    suspend fun transcribe(pcmFloat: FloatArray, language: String = "en"): String? {
        if (!ensureLoaded().isSuccess || !speechLoaded) return null
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                NeedleNative.nativeTranscribe(pcmFloat, language, null)
            }
        }
    }

    suspend fun describe(rgbBytes: ByteArray, width: Int, height: Int): String? {
        if (!ensureLoaded().isSuccess || !visionLoaded) return null
        return withContext(Dispatchers.IO) {
            mutex.withLock {
                NeedleNative.nativeDescribe(rgbBytes, width, height, """{"sections":["objects","text"]}""")
            }
        }
    }

    private fun ensureNeedleAssetExtracted(): File {
        val dir = File(context.filesDir, "models").apply { mkdirs() }
        val target = File(dir, OfflinePack.NEEDLE3.fileName)
        if (target.isFile && target.length() > 1_000_000L && sha256(target) == OfflinePack.NEEDLE3.sha256) {
            return target
        }
        val tmp = File(dir, "${OfflinePack.NEEDLE3.fileName}.tmp")
        context.assets.open("models/${OfflinePack.NEEDLE3.fileName}").use { input ->
            FileOutputStream(tmp).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        val digest = sha256(tmp)
        if (digest != OfflinePack.NEEDLE3.sha256) {
            tmp.delete()
            throw IllegalStateException("Bundled needle3.cact checksum mismatch (got $digest)")
        }
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        return target
    }

    private fun defaultThreadCount(): Int {
        val cores = Runtime.getRuntime().availableProcessors()
        return cores.coerceIn(2, 4)
    }

    companion object {
        fun sha256(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            FileInputStream(file).use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
