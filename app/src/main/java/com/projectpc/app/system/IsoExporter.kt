package com.projectpc.app.system

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * Copies the downloaded official Windows 11 ISO into shared storage
 * (`Download/ProjectPC/`) so that Termux — a different Android app — can read it.
 *
 * Android 11+ blocks every app from reading another app's `Android/data` directory,
 * so the ISO must be mirrored into public shared storage before Termux can use it.
 */
object IsoExporter {

    const val SHARED_DIR = "ProjectPC"
    const val SHARED_FILE_NAME = "ProjectPC-windows11.iso"
    const val LEGACY_PATH = "/storage/emulated/0/Download/ProjectPC/ProjectPC-windows11.iso"

    /**
     * @return absolute path Termux can read, or `null` when the export failed.
     */
    fun export(context: Context, isoFile: File, onProgress: (Float) -> Unit = {}): String? {
        if (!isoFile.exists() || isoFile.length() == 0L) return null

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            exportViaMediaStore(context, isoFile, onProgress)
        } else {
            exportLegacy(isoFile, onProgress)
        }
    }

    private fun exportViaMediaStore(context: Context, isoFile: File, onProgress: (Float) -> Unit): String? {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val total = isoFile.length()

        // Re-use an existing export so we do not copy 5 GB twice.
        val existing = resolver.query(
            collection,
            arrayOf(MediaStore.MediaColumns._ID),
            "${MediaStore.MediaColumns.RELATIVE_PATH}=? AND ${MediaStore.MediaColumns.DISPLAY_NAME}=?",
            arrayOf("$SHARED_DIR/", SHARED_FILE_NAME),
            null
        )?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else null }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, SHARED_FILE_NAME)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$SHARED_DIR")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val uri: Uri = existing?.let { Uri.withAppendedPath(collection, it.toString()) }
            ?: resolver.insert(collection, values) ?: return null

        try {
            resolver.openOutputStream(uri, "rw")?.use { output ->
                isoFile.inputStream().use { input ->
                    copyStream(input, output, total, onProgress)
                }
            } ?: return null

            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return LEGACY_PATH
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            return null
        }
    }

    private fun exportLegacy(isoFile: File, onProgress: (Float) -> Unit): String? {
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            SHARED_DIR
        )
        if (!dir.exists() && !dir.mkdirs()) return null
        val dest = File(dir, SHARED_FILE_NAME)
        return try {
            isoFile.inputStream().use { input ->
                FileOutputStream(dest).use { output ->
                    copyStream(input, output, isoFile.length(), onProgress)
                }
            }
            dest.absolutePath
        } catch (e: Exception) {
            null
        }
    }

    private fun copyStream(
        input: java.io.InputStream,
        output: OutputStream,
        total: Long,
        onProgress: (Float) -> Unit
    ) {
        val buffer = ByteArray(1024 * 1024)
        var copied = 0L
        var last = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            output.write(buffer, 0, read)
            copied += read
            if (total > 0L) {
                val now = copied
                if (now - last > 8 * 1024 * 1024L) {
                    last = now
                    onProgress(now.toFloat() / total.toFloat())
                }
            }
        }
        output.flush()
        if (total > 0L) onProgress(1f)
    }
}
