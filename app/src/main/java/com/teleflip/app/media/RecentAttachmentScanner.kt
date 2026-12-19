// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.util.Locale
import java.util.PriorityQueue

/**
 * Pure-Kotlin bounded scanner for recent attachment pickers (documents, videos, GIFs, stickers).
 *
 * Modeled on [ImageBrowserHelper.scanImageFiles]: walks roots up to [DEFAULT_MAX_DEPTH]
 * levels deep, skips hidden directories and the `Android` app-data tree, deduplicates
 * by absolute path, caps total visited entries at [MAX_SCAN_ENTRIES], and tracks only
 * the [DEFAULT_LIMIT] newest matching files in a bounded priority queue while reading
 * `lastModified()` once per matched file.
 */
object RecentAttachmentScanner {
    /** Default number of recent files surfaced in attachment pickers. */
    const val DEFAULT_LIMIT = 7

    /** Default traversal depth (1 = direct children of root, 2 = children of direct subdirs). */
    const val DEFAULT_MAX_DEPTH = 2

    /** Cap on filesystem entries visited per scan so Go-class devices never walk unbounded. */
    const val MAX_SCAN_ENTRIES = 2000

    /**
     * Scans [roots] up to [maxDepth] levels deep and returns at most [limit] newest matching
     * files, ordered newest-first. When [allowedExtensions] is null, all regular files match;
     * otherwise only files whose lowercase extension is in [allowedExtensions] match.
     *
     * Checks coroutine cancellation between directory entries so dismissed pickers stop disk
     * reads early.
     */
    suspend fun scanRecentFiles(
        roots: List<File?>,
        allowedExtensions: Set<String>? = null,
        limit: Int = DEFAULT_LIMIT,
        maxDepth: Int = DEFAULT_MAX_DEPTH,
        maxVisited: Int = MAX_SCAN_ENTRIES,
    ): List<File> {
        if (limit <= 0 || maxDepth <= 0 || maxVisited <= 0) return emptyList()
        val normalizedExts = allowedExtensions?.mapTo(HashSet()) { it.lowercase(Locale.ROOT) }
        val state = ScanState(normalizedExts, limit, maxDepth, maxVisited)
        for (root in roots) {
            currentCoroutineContext().ensureActive()
            if (root != null && root.exists() && root.isDirectory) {
                state.walk(root, depth = 0)
            }
            if (state.isLimitReached) break
        }
        return state.sortedFiles()
    }

    private data class ScannedFile(
        val file: File,
        val path: String,
        val lastModified: Long,
    )

    private class ScanState(
        private val allowedExtensions: Set<String>?,
        private val limit: Int,
        private val maxDepth: Int,
        private val maxVisited: Int,
    ) {
        private val seenPaths = HashSet<String>()
        private val newestComparator =
            compareBy<ScannedFile> { it.lastModified }.thenByDescending { it.path }
        private val topFiles = PriorityQueue(limit + 1, newestComparator)
        private var visited = 0

        val isLimitReached: Boolean
            get() = visited >= maxVisited

        suspend fun walk(
            dir: File,
            depth: Int,
        ) {
            if (isLimitReached || depth >= maxDepth) return
            currentCoroutineContext().ensureActive()
            val children = runCatching { dir.listFiles()?.sortedBy { it.name } }.getOrNull().orEmpty()
            for (child in children) {
                currentCoroutineContext().ensureActive()
                if (isLimitReached) break
                visited++
                handleEntry(child, depth)
            }
        }

        private suspend fun handleEntry(
            child: File,
            depth: Int,
        ) {
            if (child.isDirectory) {
                if (depth + 1 < maxDepth && shouldDescend(child)) {
                    walk(child, depth + 1)
                }
            } else if (child.isFile && matchesExtension(child)) {
                recordFile(child)
            }
        }

        private fun matchesExtension(file: File): Boolean {
            val allowed = allowedExtensions ?: return true
            return file.extension.lowercase(Locale.ROOT) in allowed
        }

        private fun recordFile(file: File) {
            val path = file.absolutePath
            if (!seenPaths.add(path)) return
            val entry = ScannedFile(file = file, path = path, lastModified = file.lastModified())
            if (topFiles.size < limit) {
                topFiles.add(entry)
                return
            }
            val oldest = topFiles.peek()
            if (oldest != null && newestComparator.compare(entry, oldest) > 0) {
                topFiles.poll()
                topFiles.add(entry)
            }
        }

        fun sortedFiles(): List<File> =
            topFiles
                .sortedWith(compareByDescending<ScannedFile> { it.lastModified }.thenBy { it.path })
                .map { it.file }

        private fun shouldDescend(dir: File): Boolean = !dir.name.startsWith(".") && dir.name != "Android"
    }
}
