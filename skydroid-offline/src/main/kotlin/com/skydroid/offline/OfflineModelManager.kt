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
    val subtitle: String,
    val fileName: String,
    val approxSizeLabel: String,
    val downloadUrl: String,
    val sha256: String,
    val bundled: Boolean,
) {
    NEEDLE3(
        title = "Needle 3",
        subtitle = "Built-in offline tool-calling & action model (default)",
        fileName = "needle3.cact",
        approxSizeLabel = "35 MB",
        downloadUrl = "https://huggingface.co/Cactus-Compute/needle3/resolve/d6c7d6a2e9655505e0f8e23339356dd1705900eb/needle3.cact",
        sha256 = "c9d915eca282ed42d1a09b143b592adb4cc6744ffe2d294adf5cfc5548170c38",
        bundled = true,
    ),
    WHISTLE(
        title = "Whistle",
        subtitle = "Optional offline speech recognition pack",
        fileName = "whistle.cact",
        approxSizeLabel = "17 MB",
        downloadUrl = "https://huggingface.co/Cactus-Compute/whistle/resolve/88cb00eeb8928ddbcd410b491584f938ba030b07/whistle.cact",
        sha256 = "b6e02f048568ac5d01a2042556c658061e699acbc0aa2a1439f52f3d461dffeb",
        bundled = false,
    ),
    MIRAGE(
        title = "Mirage",
        subtitle = "Optional offline vision pack for unlabelled icons",
        fileName = "mirage.cact",
        approxSizeLabel = "22 MB",
        downloadUrl = "https://huggingface.co/Cactus-Compute/mirage/resolve/76c1e9e53381aca8fc3843c636216c96ff220122/mirage.cact",
        sha256 = "4249a0f7515272ff76b9414bec17d7e7daf84b15b66c7fb4f17fce1e66f9f237",
        bundled = false,
    ),
}

object OfflineModelManager {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    fun localFile(context: Context, pack: OfflinePack): File =
        File(File(context.filesDir, "models").apply { mkdirs() }, pack.fileName)

    fun isInstalled(context: Context, pack: OfflinePack): Boolean =
        if (pack.bundled) true else localFile(context, pack).let { it.isFile && it.length() > 100_000L }

    suspend fun download(
        context: Context,
        pack: OfflinePack,
        onProgress: (Float) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        val target = localFile(context, pack)
        val tmp = File(target.parentFile, "${pack.fileName}.download")
        try {
            val req = Request.Builder().url(pack.downloadUrl).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(IllegalStateException("Download failed (HTTP ${resp.code})"))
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
                            if (total > 0) onProgress((readTotal.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            val digest = NeedleEngine.sha256(tmp)
            if (digest != pack.sha256) {
                tmp.delete()
                return@withContext Result.failure(IllegalStateException("Checksum mismatch for ${pack.title}"))
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            onProgress(1f)
            Result.success(target)
        } catch (e: Throwable) {
            tmp.delete()
            Result.failure(e)
        }
    }

    fun delete(context: Context, pack: OfflinePack): Boolean {
        if (pack.bundled) return false
        return localFile(context, pack).delete()
    }
}
