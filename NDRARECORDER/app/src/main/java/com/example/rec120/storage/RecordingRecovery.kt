package com.example.rec120.storage

import android.content.Context
import android.media.MediaExtractor
import com.example.rec120.data.RecoveryCandidate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class RecordingRecovery(private val context: Context) {

    private val storageManager = StorageManager(context)

    suspend fun scanUnfinalizedSessions(): List<RecoveryCandidate> = withContext(Dispatchers.IO) {
        val dir = storageManager.pendingDirectory
        val files = dir.listFiles { f -> f.isFile && f.extension.equals("mp4", ignoreCase = true) }
            ?: return@withContext emptyList()

        files.map { file ->
            val playable = isContainerReadable(file)
            val statusText = when {
                file.length() == 0L -> "File kosong (0 bytes) — tidak dapat dipulihkan."
                playable -> "Kontainer MP4 terbaca dan siap diekspor ke Gallery."
                else -> "Sesi terhenti sebelum finalisasi moov atom — kontainer MP4 belum utuh."
            }
            RecoveryCandidate(
                filePath = file.absolutePath,
                fileName = file.name,
                sizeBytes = file.length(),
                lastModifiedMillis = file.lastModified(),
                isPlayableContainer = playable,
                statusDescription = statusText
            )
        }.sortedByDescending { it.lastModifiedMillis }
    }

    suspend fun exportPlayableCandidate(candidate: RecoveryCandidate): String? {
        if (!candidate.isPlayableContainer) return null
        val file = File(candidate.filePath)
        return storageManager.publishTempMp4ToMediaStore(file)
    }

    suspend fun discardCandidate(candidate: RecoveryCandidate): Boolean = withContext(Dispatchers.IO) {
        runCatching { File(candidate.filePath).delete() }.getOrDefault(false)
    }

    private fun isContainerReadable(file: File): Boolean {
        if (file.length() < 4096L) return false
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            extractor.trackCount > 0
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { extractor.release() }
        }
    }
}
