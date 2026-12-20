package com.skydroid.offline

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Pinned Cactus Compute model archive definitions (revisions & SHA-256 verified from Cactus 4.2.2).
 */
enum class OfflinePack(
    val title: String,
    val roleLabel: String,
    val fileName: String,
    val approxSizeLabel: String,
    val downloadUrl: String,
    val sha256: String,
    val bundledInAssets: Boolean,
) {
    NEEDLE3(
        title = "Needle 3",
        roleLabel = "Actions",
        fileName = "needle3.cact",
        approxSizeLabel = "35 MB",
        downloadUrl = "https://huggingface.co/Cactus-Compute/needle3/resolve/d6c7d6a2e9655505e0f8e23339356dd1705900eb/needle3.cact",
        sha256 = "c9d915eca282ed42d1a09b143b592adb4cc6744ffe2d294adf5cfc5548170c38",
        bundledInAssets = true,
    ),
    WHISTLE(
        title = "Whistle",
        roleLabel = "Speech",
        fileName = "whistle.cact",
        approxSizeLabel = "17 MB",
        downloadUrl = "https://huggingface.co/Cactus-Compute/whistle/resolve/88cb00eeb8928ddbcd410b491584f938ba030b07/whistle.cact",
        sha256 = "b6e02f048568ac5d01a2042556c658061e699acbc0aa2a1439f52f3d461dffeb",
        bundledInAssets = false,
    ),
    MIRAGE(
        title = "Mirage",
        roleLabel = "Vision",
        fileName = "mirage.cact",
        approxSizeLabel = "22 MB",
        downloadUrl = "https://huggingface.co/Cactus-Compute/mirage/resolve/76c1e9e53381aca8fc3843c636216c96ff220122/mirage.cact",
        sha256 = "4249a0f7515272ff76b9414bec17d7e7daf84b15b66c7fb4f17fce1e66f9f237",
        bundledInAssets = false,
    ),
}

object OfflineModelManager {
    private const val PREFS_NAME = "skydroid_offline_models"
    private const val KEY_NEEDLE_REMOVED = "needle3_removed"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun localFile(context: Context, pack: OfflinePack): File =
        File(File(context.filesDir, "models").apply { mkdirs() }, pack.fileName)

    fun isNeedleRemoved(context: Context): Boolean = prefs(context).getBoolean(KEY_NEEDLE_REMOVED, false)

    fun setNeedleRemoved(context: Context, removed: Boolean) {
        prefs(context).edit().putBoolean(KEY_NEEDLE_REMOVED, removed).apply()
    }

    fun isInstalled(context: Context, pack: OfflinePack): Boolean {
        val file = localFile(context, pack)
        if (file.isFile && file.length() > 100_000L) return true
        return pack.bundledInAssets && !isNeedleRemoved(context) && hasBundledAsset(context, pack)
    }

    private fun hasBundledAsset(context: Context, pack: OfflinePack): Boolean = try {
        context.assets.open("models/${pack.fileName}").use { true }
    } catch (_: Throwable) {
        false
    }

    suspend fun download(
        context: Context,
        pack: OfflinePack,
        onProgress: (Float) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        val target = localFile(context, pack)
        val tmp = File(target.parentFile, "${pack.fileName}.download")
        try {
            if (pack.bundledInAssets && hasBundledAsset(context, pack)) {
                context.assets.open("models/${pack.fileName}").use { input ->
                    val total = input.available().toLong().coerceAtLeast(35_000_000L)
                    var copied = 0L
                    FileOutputStream(tmp).use { output ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            copied += n
                            onProgress((copied.toFloat() / total.toFloat()).coerceIn(0f, 0.99f))
                        }
                    }
                }
            } else {
                val req = Request.Builder().url(pack.downloadUrl).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(IllegalStateException("HTTP ${resp.code}"))
                    }
                    val body = resp.body ?: return@withContext Result.failure(IllegalStateException("Empty download"))
                    val total = body.contentLength()
                    var readTotal = 0L
                    body.byteStream().use { input ->
                        FileOutputStream(tmp).use { output ->
                            val buf = ByteArray(32 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                output.write(buf, 0, n)
                                readTotal += n
                                if (total > 0) onProgress((readTotal.toFloat() / total.toFloat()).coerceIn(0f, 0.99f))
                            }
                        }
                    }
                }
            }

            val digest = NeedleEngine.sha256(tmp)
            if (digest != pack.sha256) {
                tmp.delete()
                return@withContext Result.failure(IllegalStateException("Checksum mismatch"))
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            if (pack == OfflinePack.NEEDLE3) {
                setNeedleRemoved(context, false)
            }
            onProgress(1f)
            Result.success(target)
        } catch (e: Throwable) {
            tmp.delete()
            Result.failure(e)
        }
    }

    fun delete(context: Context, pack: OfflinePack): Boolean {
        val file = localFile(context, pack)
        val deleted = if (file.exists()) file.delete() else true
        if (pack == OfflinePack.NEEDLE3) {
            setNeedleRemoved(context, true)
        }
        return deleted
    }
}
