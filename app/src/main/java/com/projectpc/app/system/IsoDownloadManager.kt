package com.projectpc.app.system

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class DownloadUpdate(
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val etaSeconds: Long?
)

class IsoDownloadManager {

    companion object {
        const val MICROSOFT_WIN11_PAGE = "https://www.microsoft.com/software-download/windows11"
        const val MICROSOFT_WIN11_ARM64_PAGE = "https://www.microsoft.com/software-download/windows11arm64"

        private val ALLOWED_HOST_SUFFIXES = listOf(
            ".microsoft.com",
            "microsoft.com"
        )
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .build()

    fun isOfficialMicrosoftUrl(url: String): Boolean {
        return try {
            val uri = URI(url.trim())
            val scheme = uri.scheme?.lowercase() ?: return false
            val host = uri.host?.lowercase() ?: return false
            scheme == "https" && ALLOWED_HOST_SUFFIXES.any { host == it || host.endsWith(it) }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun downloadIso(
        url: String,
        destination: File,
        onProgress: (DownloadUpdate) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        if (!isOfficialMicrosoftUrl(url)) {
            return@withContext Result.failure(
                SecurityException("Refusing to download from non-Microsoft host. Use an official https://*.microsoft.com URL.")
            )
        }

        try {
            destination.parentFile?.mkdirs()
            val existingLength = if (destination.exists()) destination.length() else 0L

            val requestBuilder = Request.Builder().url(url)
            if (existingLength > 0L) {
                requestBuilder.addHeader("Range", "bytes=$existingLength-")
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                if (!response.isSuccessful && response.code != 206) {
                    return@withContext Result.failure(
                        IllegalStateException("HTTP ${response.code}: ${response.message}. Microsoft download links expire after 24 hours.")
                    )
                }

                val body = response.body
                    ?: return@withContext Result.failure(IllegalStateException("Empty response body from Microsoft server."))

                val resumed = response.code == 206
                val startOffset = if (resumed) existingLength else 0L
                val totalBytes = if (resumed) {
                    body.contentLength() + startOffset
                } else {
                    body.contentLength()
                }

                RandomAccessFile(destination, "rw").use { raf ->
                    if (resumed) raf.seek(startOffset) else raf.setLength(0L)

                    val buffer = ByteArray(64 * 1024)
                    var downloaded = startOffset
                    var lastSampleBytes = downloaded
                    var lastSampleTime = System.currentTimeMillis()
                    var smoothedSpeed = 0L

                    body.byteStream().use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            raf.write(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            val elapsedMs = now - lastSampleTime
                            if (elapsedMs >= 500L) {
                                val instantSpeed = ((downloaded - lastSampleBytes) * 1000L) / elapsedMs
                                smoothedSpeed = if (smoothedSpeed == 0L) instantSpeed
                                else (smoothedSpeed * 3 + instantSpeed) / 4

                                val eta = if (totalBytes > 0L && smoothedSpeed > 0L) {
                                    (totalBytes - downloaded) / smoothedSpeed
                                } else null

                                onProgress(
                                    DownloadUpdate(
                                        bytesDownloaded = downloaded,
                                        totalBytes = totalBytes,
                                        speedBytesPerSec = smoothedSpeed,
                                        etaSeconds = eta
                                    )
                                )
                                lastSampleBytes = downloaded
                                lastSampleTime = now
                            }
                        }
                    }

                    onProgress(
                        DownloadUpdate(
                            bytesDownloaded = downloaded,
                            totalBytes = if (totalBytes > 0L) totalBytes else downloaded,
                            speedBytesPerSec = smoothedSpeed,
                            etaSeconds = 0L
                        )
                    )
                }
            }

            Result.success(destination)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun computeSha256(file: File): String = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(128 * 1024)
        FileInputStream(file).use { fis ->
            while (true) {
                val read = fis.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }
}
