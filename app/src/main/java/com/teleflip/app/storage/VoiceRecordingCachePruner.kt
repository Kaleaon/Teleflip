// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.Context
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Background pruner for `cache/voice_recordings`.
 *
 * Sent voice notes cannot be deleted immediately because TDLib reads
 * `InputFileLocal` asynchronously during upload. Instead, stale files
 * older than [MAX_AGE_MS] (24 hours) are deleted and remaining files
 * are trimmed oldest-first to stay within [MAX_TOTAL_BYTES] (24 MB),
 * always sparing any file currently being recorded or held for preview.
 */
object VoiceRecordingCachePruner {
    const val SUBDIR_NAME: String = "voice_recordings"
    const val MAX_AGE_MS: Long = 24L * 60L * 60L * 1000L
    const val MAX_TOTAL_BYTES: Long = 24L * 1024L * 1024L

    private val activePaths: MutableSet<String> = ConcurrentHashMap.newKeySet()

    internal var timeProvider: () -> Long = System::currentTimeMillis

    data class PruneResult(
        val deletedCount: Int,
        val freedBytes: Long,
    )

    fun markActive(file: File) {
        activePaths.add(normalizePath(file))
    }

    fun unmarkActive(file: File) {
        activePaths.remove(normalizePath(file))
    }

    internal fun clearActiveForTesting() {
        activePaths.clear()
    }

    fun pruneCache(
        context: Context,
        nowMs: Long = timeProvider(),
        maxAgeMs: Long = MAX_AGE_MS,
        maxTotalBytes: Long = MAX_TOTAL_BYTES,
    ): PruneResult {
        val candidateDirs = LinkedHashMap<String, File>()
        for (cacheRoot in StorageManager.getKnownCacheDirectories(context)) {
            val voiceDir = File(cacheRoot, SUBDIR_NAME)
            candidateDirs.putIfAbsent(normalizePath(voiceDir), voiceDir)
        }
        var totalDeleted = 0
        var totalFreed = 0L
        for (dir in candidateDirs.values) {
            if (dir.isDirectory) {
                val res = pruneDirectory(dir, nowMs, maxAgeMs, maxTotalBytes)
                totalDeleted += res.deletedCount
                totalFreed += res.freedBytes
            }
        }
        return PruneResult(totalDeleted, totalFreed)
    }

    fun pruneDirectory(
        dir: File,
        nowMs: Long = timeProvider(),
        maxAgeMs: Long = MAX_AGE_MS,
        maxTotalBytes: Long = MAX_TOTAL_BYTES,
        activeFilePaths: Set<String> = emptySet(),
    ): PruneResult {
        val files = if (dir.isDirectory) dir.listFiles()?.filter { it.isFile } else null
        if (files.isNullOrEmpty()) return PruneResult(0, 0L)

        val protectedPaths = buildProtectedPathSet(activeFilePaths)
        var deletedCount = 0
        var freedBytes = 0L
        val remaining = mutableListOf<FileEntry>()

        for (file in files) {
            val path = normalizePath(file)
            val isActive = path in protectedPaths
            val size = file.length().coerceAtLeast(0L)
            val modified = file.lastModified()
            if (!isActive && nowMs - modified > maxAgeMs) {
                if (file.delete()) {
                    deletedCount++
                    freedBytes += size
                }
            } else {
                remaining.add(FileEntry(file, modified, size, isActive))
            }
        }

        var totalBytes = remaining.sumOf { it.size }
        if (totalBytes > maxTotalBytes) {
            val evictable =
                remaining
                    .filter { !it.isActive }
                    .sortedWith(compareBy<FileEntry>({ it.lastModified }, { it.file.name }))
            for (entry in evictable) {
                if (totalBytes <= maxTotalBytes) break
                if (entry.file.delete()) {
                    deletedCount++
                    freedBytes += entry.size
                    totalBytes -= entry.size
                }
            }
        }

        return PruneResult(deletedCount, freedBytes)
    }

    private fun buildProtectedPathSet(extraActivePaths: Set<String>): Set<String> {
        val result = HashSet<String>(activePaths.size + extraActivePaths.size)
        result.addAll(activePaths)
        for (raw in extraActivePaths) {
            result.add(normalizePath(File(raw)))
        }
        return result
    }

    private fun normalizePath(file: File): String =
        try {
            file.canonicalPath
        } catch (ignored: Exception) {
            file.absolutePath
        }

    private data class FileEntry(
        val file: File,
        val lastModified: Long,
        val size: Long,
        val isActive: Boolean,
    )
}
