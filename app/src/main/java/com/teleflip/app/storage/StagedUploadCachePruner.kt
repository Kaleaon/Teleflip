// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.Context
import java.io.File
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap

/**
 * Background pruner for `cache/staged_uploads` and legacy root-level staged files.
 *
 * Staged outbound uploads cannot be deleted immediately after handing them to
 * TDLib because TDLib reads `InputFileLocal` asynchronously during upload.
 * Instead, inactive files older than [MAX_AGE_MS] (24 hours) are deleted and
 * remaining inactive files are trimmed oldest-first to stay within
 * [MAX_TOTAL_BYTES] (24 MB) across all known cache directories, always sparing
 * active files, directories, symlinks, and entries owned by [ChatCacheStore].
 */
object StagedUploadCachePruner {
    const val SUBDIR_NAME: String = "staged_uploads"
    const val MAX_AGE_MS: Long = 24L * 60L * 60L * 1000L
    const val MAX_TOTAL_BYTES: Long = 24L * 1024L * 1024L

    val LEGACY_ROOT_PREFIXES: List<String> =
        listOf(
            "upload_",
            "share_",
            "paste-",
            "group_photo_",
            "profile_photo_",
        )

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

    fun isActive(file: File): Boolean = normalizePath(file) in activePaths

    internal fun clearActiveForTesting() {
        activePaths.clear()
    }

    fun pruneCache(
        context: Context,
        nowMs: Long = timeProvider(),
        maxAgeMs: Long = MAX_AGE_MS,
        maxTotalBytes: Long = MAX_TOTAL_BYTES,
    ): PruneResult {
        val cacheRoots = LinkedHashMap<String, File>()
        for (cacheRoot in StorageManager.getKnownCacheDirectories(context)) {
            cacheRoots.putIfAbsent(normalizePath(cacheRoot), cacheRoot)
        }
        return pruneCacheRoots(
            cacheRoots = cacheRoots.values.toList(),
            nowMs = nowMs,
            maxAgeMs = maxAgeMs,
            maxTotalBytes = maxTotalBytes,
        )
    }

    fun pruneCacheRoots(
        cacheRoots: List<File>,
        nowMs: Long = timeProvider(),
        maxAgeMs: Long = MAX_AGE_MS,
        maxTotalBytes: Long = MAX_TOTAL_BYTES,
        activeFilePaths: Set<String> = emptySet(),
    ): PruneResult {
        val candidateFiles = LinkedHashMap<String, File>()
        for (cacheRoot in cacheRoots) {
            if (!cacheRoot.isDirectory) continue
            collectStagedFiles(File(cacheRoot, SUBDIR_NAME), candidateFiles)
            collectLegacyRootFiles(cacheRoot, candidateFiles)
        }
        return pruneFiles(
            files = candidateFiles.values,
            nowMs = nowMs,
            maxAgeMs = maxAgeMs,
            maxTotalBytes = maxTotalBytes,
            activeFilePaths = activeFilePaths,
        )
    }

    fun pruneDirectory(
        dir: File,
        nowMs: Long = timeProvider(),
        maxAgeMs: Long = MAX_AGE_MS,
        maxTotalBytes: Long = MAX_TOTAL_BYTES,
        activeFilePaths: Set<String> = emptySet(),
    ): PruneResult {
        if (!dir.isDirectory) return PruneResult(0, 0L)
        val candidateFiles = LinkedHashMap<String, File>()
        collectStagedFiles(dir, candidateFiles)
        return pruneFiles(
            files = candidateFiles.values,
            nowMs = nowMs,
            maxAgeMs = maxAgeMs,
            maxTotalBytes = maxTotalBytes,
            activeFilePaths = activeFilePaths,
        )
    }

    private fun pruneFiles(
        files: Collection<File>,
        nowMs: Long,
        maxAgeMs: Long,
        maxTotalBytes: Long,
        activeFilePaths: Set<String>,
    ): PruneResult {
        if (files.isEmpty()) return PruneResult(0, 0L)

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

    private data class FileEntry(
        val file: File,
        val lastModified: Long,
        val size: Long,
        val isActive: Boolean,
    )
}

private fun collectStagedFiles(
    dir: File,
    destination: MutableMap<String, File>,
) {
    if (!dir.isDirectory || isSymbolicLink(dir)) return
    val children = dir.listFiles() ?: return
    for (file in children) {
        if (isEligibleFile(file)) {
            destination.putIfAbsent(normalizePath(file), file)
        }
    }
}

private fun collectLegacyRootFiles(
    cacheRoot: File,
    destination: MutableMap<String, File>,
) {
    if (!cacheRoot.isDirectory || isSymbolicLink(cacheRoot)) return
    val children = cacheRoot.listFiles() ?: return
    for (file in children) {
        if (isEligibleFile(file) && isLegacyRootStagedName(file.name)) {
            destination.putIfAbsent(normalizePath(file), file)
        }
    }
}

private fun isEligibleFile(file: File): Boolean =
    file.isFile &&
        !isSymbolicLink(file) &&
        !ChatCacheStore.ownsEntry(file.name)

private fun isLegacyRootStagedName(name: String): Boolean = StagedUploadCachePruner.LEGACY_ROOT_PREFIXES.any { prefix -> name.startsWith(prefix) }

private fun isSymbolicLink(file: File): Boolean =
    try {
        Files.isSymbolicLink(file.toPath())
    } catch (_: Exception) {
        false
    }

private fun normalizePath(file: File): String =
    try {
        file.canonicalPath
    } catch (_: Exception) {
        file.absolutePath
    }
