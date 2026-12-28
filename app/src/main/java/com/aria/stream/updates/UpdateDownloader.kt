package com.aria.stream.updates

import android.content.Context
import com.aria.stream.data.remote.HttpClients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

object UpdateDownloader {

    private const val BUFFER_SIZE = 8 * 1024

    suspend fun download(
        context: Context,
        update: AvailableUpdate,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val baseDir = context.getExternalFilesDir(null)
            ?: throw IOException("External storage is unavailable")
        val directory = File(baseDir, "updates")
        if (!directory.exists() && !directory.mkdirs()) {
            throw IOException("Could not create the updates directory")
        }
        directory.listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".apk")) file.delete()
        }

        val target = File(directory, "aria-${update.tagName}.apk")
        val part = File(directory, "${target.name}.part")
        if (part.exists()) part.delete()

        val request = Request.Builder()
            .url(update.apkUrl)
            .header("User-Agent", "ARIA-Anime")
            .get()
            .build()

        var completed = false
        try {
            HttpClients.withReadTimeout(60).newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("APK download failed: ${response.code}")
                }
                val body = response.body ?: throw IOException("Empty download response")
                val total = body.contentLength().takeIf { it > 0L } ?: update.sizeBytes
                onProgress(0L, total)
                FileOutputStream(part).use { output ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        var downloaded = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read == 0) continue
                            output.write(buffer, 0, read)
                            downloaded += read
                            onProgress(downloaded, total)
                        }
                        output.flush()
                    }
                }
            }
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) {
                throw IOException("Could not finalize the downloaded APK")
            }
            completed = true
            target
        } finally {
            if (!completed && part.exists()) part.delete()
        }
    }
}
