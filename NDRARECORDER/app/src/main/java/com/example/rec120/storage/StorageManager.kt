package com.example.rec120.storage

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class StorageManager(private val context: Context) {

    val pendingDirectory: File
        get() = File(context.cacheDir, "pending").apply { if (!exists()) mkdirs() }

    fun createTempRecordingFile(prefix: String): File {
        val cleanPrefix = prefix.replace(Regex("[^a-zA-Z0-9_-]"), "").ifBlank { "NDRARECORDER" }
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        return File(pendingDirectory, "${cleanPrefix}_$stamp.mp4")
    }

    fun availableStorageBytes(): Long {
        val statFs = StatFs(Environment.getDataDirectory().path)
        return statFs.availableBytes
    }

    fun hasEnoughSpace(thresholdMb: Int): Boolean {
        val required = thresholdMb.toLong() * 1024L * 1024L
        return availableStorageBytes() >= required
    }

    suspend fun publishTempMp4ToMediaStore(tempFile: File): String? = withContext(Dispatchers.IO) {
        if (!tempFile.exists() || tempFile.length() == 0L) return@withContext null

        val displayName = tempFile.name
        val resolver = context.contentResolver

        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Video.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_MOVIES}/NDRARECORDER"
                )
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }

        val itemUri = resolver.insert(collection, values) ?: return@withContext null

        return@withContext try {
            resolver.openOutputStream(itemUri)?.use { out ->
                FileInputStream(tempFile).use { input ->
                    input.copyTo(out, bufferSize = 64 * 1024)
                }
            } ?: throw IllegalStateException("OutputStream unavailable for MediaStore URI")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val finalizeValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(itemUri, finalizeValues, null, null)
            }

            tempFile.delete()
            displayName
        } catch (_: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }
            null
        }
    }
}
