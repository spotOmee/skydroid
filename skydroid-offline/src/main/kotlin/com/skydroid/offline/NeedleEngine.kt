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
    @Volatile private var weightsReady = false
    @Volatile private var speechLoaded = false
    @Volatile private var visionLoaded = false
    private var activeToolsKey: String? = null

    val isNativeAvailable: Boolean get() = NeedleNative.loaded
    val isLoaded: Boolean get() = weightsReady
    val hasSpeechPack: Boolean get() = speechLoaded
    val hasVisionPack: Boolean get() = visionLoaded

    suspend fun ensureLoaded(): Result<Unit> = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (weightsReady) return@withLock Result.success(Unit)
            if (!NeedleNative.loaded) {
                return@withLock Result.failure(IllegalStateException("Native Needle 3 library unavailable on this ABI."))
            }
            if (OfflineModelManager.isNeedleRemoved(context) &&
                !OfflineModelManager.localFile(context, OfflinePack.NEEDLE3).isFile
            ) {
                return@withLock Result.failure(IllegalStateException("Needle 3 not downloaded. Open Settings → Offline Models."))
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
                activeToolsKey = null
                loadExtraPacksLocked()
                Result.success(Unit)
            } catch (e: Throwable) {
                Result.failure(e)
            }
        }
    }

    suspend fun reloadExtraPacks() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!weightsReady) return@withLock
            loadExtraPacksLocked()
        }
    }

    private fun loadExtraPacksLocked() {
        val whistle = OfflineModelManager.localFile(context, OfflinePack.WHISTLE)
        if (whistle.isFile && !speechLoaded && NeedleNative.nativeLoadExtraFile(whistle.absolutePath) >= 0) {
            speechLoaded = (NeedleNative.nativeModels() and NeedleNative.MODEL_SPEECH) != 0
        }
        val mirage = OfflineModelManager.localFile(context, OfflinePack.MIRAGE)
        if (mirage.isFile && !visionLoaded && NeedleNative.nativeLoadExtraFile(mirage.absolutePath) >= 0) {
            visionLoaded = (NeedleNative.nativeModels() and NeedleNative.MODEL_VISION) != 0
        }
    }

    fun markPackDeleted(pack: OfflinePack) {
        when (pack) {
            OfflinePack.NEEDLE3 -> {
                weightsReady = false
                activeToolsKey = null
            }
            OfflinePack.WHISTLE -> speechLoaded = false
            OfflinePack.MIRAGE -> visionLoaded = false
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
            mutex.withLock { NeedleNative.nativeEmbed(text) }
        }
    }

    suspend fun transcribe(pcmFloat: FloatArray, language: String = "en"): String? {
        if (!ensureLoaded().isSuccess || !speechLoaded) return null
        return withContext(Dispatchers.IO) {
            mutex.withLock { NeedleNative.nativeTranscribe(pcmFloat, language, null) }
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
            throw IllegalStateException("Bundled needle3.cact checksum mismatch")
        }
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        OfflineModelManager.setNeedleRemoved(context, false)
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
