package com.example.rec120.data

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class RecordingRepository(private val context: Context) {

    private val bookmarkDir: File
        get() = File(context.filesDir, "bookmarks").apply { if (!exists()) mkdirs() }

    suspend fun loadRecordings(): List<RecordingFile> = withContext(Dispatchers.IO) {
        val result = mutableListOf<RecordingFile>()
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }

        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_ADDED,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.MIME_TYPE
        )

        val selection = "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?"
        val selectionArgs = arrayOf("NDRARECORDER%")
        val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"

        runCatching {
            context.contentResolver.query(
                collection,
                projection,
                selection,
                selectionArgs,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val wCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val hCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: "NDRARECORDER.mp4"
                    val contentUri = ContentUris.withAppendedId(collection, id)
                    val bmCount = readBookmarksForName(name).size

                    result.add(
                        RecordingFile(
                            mediaStoreId = id,
                            contentUri = contentUri,
                            displayName = name,
                            durationMs = cursor.getLong(durCol).coerceAtLeast(0L),
                            sizeBytes = cursor.getLong(sizeCol).coerceAtLeast(0L),
                            dateAddedSeconds = cursor.getLong(dateCol),
                            width = cursor.getInt(wCol),
                            height = cursor.getInt(hCol),
                            mimeType = cursor.getString(mimeCol) ?: "video/mp4",
                            bookmarkCount = bmCount
                        )
                    )
                }
            }
        }
        result
    }

    suspend fun loadVideoThumbnail(file: RecordingFile): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                context.contentResolver.loadThumbnail(file.contentUri, Size(480, 270), null)
            } else {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, file.contentUri)
                    retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                } finally {
                    retriever.release()
                }
            }
        }.getOrNull()
    }

    suspend fun extractVideoInfo(file: RecordingFile): VideoInfoDetails = withContext(Dispatchers.IO) {
        var codecLabel = file.mimeType
        var fpsEstimate: Int? = null
        var bitrateBps: Long? = null
        var audioInfo = "No audio track"

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, file.contentUri)
            bitrateBps = retriever
                .extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toLongOrNull()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val frameCount = retriever
                    .extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)
                    ?.toLongOrNull()
                if (frameCount != null && file.durationMs > 0) {
                    fpsEstimate = ((frameCount * 1000.0) / file.durationMs).toInt().coerceAtLeast(1)
                }
            }
        } catch (_: Throwable) {
            // Best-effort metadata retrieval
        } finally {
            runCatching { retriever.release() }
        }

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, file.contentUri, null)
            var hasAudio = false
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/")) {
                    codecLabel = when (mime) {
                        MediaFormat.MIMETYPE_VIDEO_HEVC -> "HEVC / H.265"
                        MediaFormat.MIMETYPE_VIDEO_AVC -> "AVC / H.264"
                        else -> mime
                    }
                    if (fpsEstimate == null && format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        fpsEstimate = format.getInteger(MediaFormat.KEY_FRAME_RATE)
                    }
                } else if (mime.startsWith("audio/")) {
                    hasAudio = true
                    val sr = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    } else 48000
                    val ch = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    } else 2
                    audioInfo = "AAC · ${sr / 1000.0} kHz · ${if (ch == 1) "Mono" else "Stereo"}"
                }
            }
            if (!hasAudio) audioInfo = "Video Only (No Audio Track)"
        } catch (_: Throwable) {
            // Ignore extractor error on restricted URIs
        } finally {
            runCatching { extractor.release() }
        }

        VideoInfoDetails(
            file = file,
            codecLabel = codecLabel,
            fpsEstimate = fpsEstimate,
            bitrateBps = bitrateBps,
            audioInfo = audioInfo,
            bookmarks = readBookmarksForName(file.displayName)
        )
    }

    suspend fun deleteRecording(file: RecordingFile): Boolean = withContext(Dispatchers.IO) {
        val deleted = runCatching {
            context.contentResolver.delete(file.contentUri, null, null) > 0
        }.getOrDefault(false)
        if (deleted) {
            bookmarkFileForName(file.displayName).delete()
        }
        deleted
    }

    suspend fun saveBookmarksForName(displayName: String, bookmarks: List<BookmarkMetadata>) =
        withContext(Dispatchers.IO) {
            val arr = JSONArray()
            bookmarks.forEach { bm ->
                arr.put(
                    JSONObject().apply {
                        put("id", bm.id)
                        put("relativeMs", bm.relativeMs)
                        put("wallClockMillis", bm.wallClockMillis)
                        put("label", bm.label)
                    }
                )
            }
            bookmarkFileForName(displayName).writeText(arr.toString())
        }

    fun readBookmarksForName(displayName: String): List<BookmarkMetadata> {
        val f = bookmarkFileForName(displayName)
        if (!f.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(f.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        BookmarkMetadata(
                            id = obj.getString("id"),
                            relativeMs = obj.getLong("relativeMs"),
                            wallClockMillis = obj.getLong("wallClockMillis"),
                            label = obj.getString("label")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun bookmarkFileForName(displayName: String): File {
        val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        return File(bookmarkDir, "$safeName.bookmarks.json")
    }
}
