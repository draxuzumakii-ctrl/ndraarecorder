package com.example.rec120.data

import android.net.Uri

data class BookmarkMetadata(
    val id: String,
    val relativeMs: Long,
    val wallClockMillis: Long,
    val label: String
)

data class RecordingFile(
    val mediaStoreId: Long,
    val contentUri: Uri,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedSeconds: Long,
    val width: Int,
    val height: Int,
    val mimeType: String,
    val bookmarkCount: Int
)

data class VideoInfoDetails(
    val file: RecordingFile,
    val codecLabel: String,
    val fpsEstimate: Int?,
    val bitrateBps: Long?,
    val audioInfo: String,
    val bookmarks: List<BookmarkMetadata>
)

data class RecoveryCandidate(
    val filePath: String,
    val fileName: String,
    val sizeBytes: Long,
    val lastModifiedMillis: Long,
    val isPlayableContainer: Boolean,
    val statusDescription: String
)

data class AppError(
    val code: String,
    val title: String,
    val message: String,
    val technicalDetail: String,
    val recoverySuggestion: String
)
