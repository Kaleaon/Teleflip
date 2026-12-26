// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import com.teleflip.app.model.MediaType
import com.teleflip.app.telegram.DownloadProgressFormatter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure-Kotlin helpers for the image browser (phase108).
 *
 * Holds no Android reference, so it is unit-testable on the JVM.
 * The dialog owns the Android side (MediaStore / SD scan / Coil);
 * this object owns the decisions that must not depend on it: which
 * file names count as images, newest/oldest ordering, 50-row paging,
 * and the stay-put `7`/`9` step through the current list.
 */
object ImageBrowserHelper {
    /** Image extensions Coil 2.7.0 decodes on this device (spec §2a). */
    val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp")

    /** Rows per gallery page (spec §2a) — never render an unbounded list. */
    const val PAGE_SIZE = 50

    /** Cap on files visited per scan — Go-class hardware never walks unbounded. */
    const val MAX_SCAN_FILES = 2000

    /** Cap on entries returned — the dialog pages at PAGE_SIZE anyway. */
    const val MAX_ENTRIES = 500

    /**
     * One row of the gallery list. Pure data: the dialog fills it from
     * MediaStore or the SD scan, and the viewer builds a synthetic
     * MessageModel from it (spec §2b).
     */
    data class ImageEntry(
        val name: String,
        val path: String,
        val dateAdded: Long,
        val sizeBytes: Long,
        val contentUri: String? = null,
    )

    /** Whether [fileName] names an image the gallery lists. */
    fun isImageFile(fileName: String): Boolean = IMAGE_EXTENSIONS.contains(fileName.substringAfterLast('.', "").lowercase())

    /**
     * Sorts newest-first when [newestFirst], oldest-first otherwise.
     * Stable: equal dates keep their input order.
     */
    fun sortImages(
        entries: List<ImageEntry>,
        newestFirst: Boolean,
    ): List<ImageEntry> =
        if (newestFirst) {
            entries.sortedByDescending { it.dateAdded }
        } else {
            entries.sortedBy { it.dateAdded }
        }

    /**
     * One page of [entries]: [offset] items skipped, at most [limit]
     * returned. Empty when [offset] is past the end, negative, or
     * [limit] is not positive — the caller never has to pre-clamp.
     */
    fun page(
        entries: List<ImageEntry>,
        offset: Int,
        limit: Int,
    ): List<ImageEntry> {
        if (offset < 0 || limit <= 0 || offset >= entries.size) return emptyList()
        return entries.subList(offset, minOf(offset + limit, entries.size))
    }

    /**
     * Stay-put step through a list of [count] items: [current] plus
     * [delta], clamped to the ends — never wraps. `7` steps -1 and `9`
     * steps +1 in the viewer (spec §2b); the ends announce "First
     * picture" / "Last picture" instead of moving. Returns -1 when the
     * list is empty. An out-of-range [current] is clamped into range,
     * so a stale position can never escape the list.
     */
    fun stepIndex(
        current: Int,
        count: Int,
        delta: Int,
    ): Int {
        if (count <= 0) return -1
        return (current + delta).coerceIn(0, count - 1)
    }

    /**
     * Walks [roots] recursively and returns one [ImageEntry] per image
     * file found (name, absolute path, last-modified, size), in walk
     * order. Hidden directories and the `Android` app-data tree are
     * skipped — they hold no pictures, only thumbnails and caches.
     * Overlapping roots never duplicate an entry (deduped by absolute
     * path), and the walk stops at [maxFiles] visited files or
     * [maxEntries] entries, so a big card cannot stall the dialog on
     * Go-class hardware. Directory listings are sorted by name so the
     * result is deterministic.
     */
    fun scanImageFiles(
        roots: List<File>,
        maxFiles: Int = MAX_SCAN_FILES,
        maxEntries: Int = MAX_ENTRIES,
    ): List<ImageEntry> {
        val state = ScanState(maxFiles, maxEntries)
        for (root in roots) {
            if (root.isDirectory) state.walk(root)
            if (state.isFull) break
        }
        return state.entries
    }

    /** Mutable walk state for [scanImageFiles], kept out of the function so the detekt complexity stays low. */
    private class ScanState(
        private val maxFiles: Int,
        private val maxEntries: Int,
    ) {
        val entries = mutableListOf<ImageEntry>()
        private val seen = LinkedHashSet<String>()
        private var visited = 0
        val isFull: Boolean get() = visited >= maxFiles || entries.size >= maxEntries

        fun walk(dir: File) {
            if (isFull) return
            val children = dir.listFiles()?.sortedBy { it.name } ?: return
            for (child in children) {
                if (isFull) return
                visited++
                if (child.isDirectory) {
                    if (shouldDescend(child)) walk(child)
                } else if (child.isFile && ImageBrowserHelper.isImageFile(child.name)) {
                    addIfNew(child)
                }
            }
        }

        private fun addIfNew(file: File) {
            if (seen.add(file.absolutePath)) {
                entries += ImageEntry(file.name, file.absolutePath, file.lastModified(), file.length())
            }
        }

        private fun shouldDescend(dir: File): Boolean = !dir.name.startsWith(".") && dir.name != "Android"
    }

    /**
     * Combines [primary] (e.g. MediaStore) and [secondary] (e.g. SD card) image lists,
     * removing duplicate URIs, paths, and cross-source matches with the same file name,
     * non-zero size, and timestamp within 2 seconds, capped at [maxEntries].
     */
    fun mergeAndDeduplicate(
        primary: List<ImageEntry>,
        secondary: List<ImageEntry>,
        maxEntries: Int = MAX_ENTRIES,
    ): List<ImageEntry> {
        if (maxEntries <= 0) return emptyList()
        val result = ArrayList<ImageEntry>(minOf(maxEntries, primary.size + secondary.size))
        val seenUris = HashSet<String>()
        val seenPaths = HashSet<String>()
        val seenByNameAndSize = HashMap<Pair<String, Long>, MutableList<Long>>()
        for (entry in primary + secondary) {
            if (result.size >= maxEntries) break
            if (!isUniqueEntry(entry, seenUris, seenPaths, seenByNameAndSize)) continue
            result += entry
        }
        return result
    }

    /** Viewer media type for a gallery file: `.gif` animates, the rest are photos (spec §2b). */
    fun mediaTypeForFile(fileName: String): MediaType = if (fileName.substringAfterLast('.', "").lowercase() == "gif") MediaType.ANIMATION else MediaType.PHOTO

    /** Row meta line: "12 Nov · 1.2 MB" (spec §2a). */
    fun formatMeta(
        dateAddedMillis: Long,
        sizeBytes: Long,
    ): String {
        val date = SimpleDateFormat("d MMM", Locale.US).format(Date(dateAddedMillis))
        return "$date · ${DownloadProgressFormatter.formatBytes(sizeBytes)}"
    }
}

private const val CROSS_SOURCE_DATE_TOLERANCE_MS = 2000L

private fun isUniqueEntry(
    entry: ImageBrowserHelper.ImageEntry,
    seenUris: HashSet<String>,
    seenPaths: HashSet<String>,
    seenByNameAndSize: HashMap<Pair<String, Long>, MutableList<Long>>,
): Boolean {
    val uri = entry.contentUri
    if (uri != null && !seenUris.add(uri)) return false
    if (entry.path.isNotEmpty() && !seenPaths.add(entry.path)) return false
    if (entry.sizeBytes > 0L) {
        val key = entry.name.lowercase(Locale.ROOT) to entry.sizeBytes
        val timestamps = seenByNameAndSize.getOrPut(key) { mutableListOf() }
        val isDuplicate =
            timestamps.any { existing ->
                existing == 0L ||
                    entry.dateAdded == 0L ||
                    kotlin.math.abs(existing - entry.dateAdded) <= CROSS_SOURCE_DATE_TOLERANCE_MS
            }
        if (isDuplicate) return false
        timestamps += entry.dateAdded
    }
    return true
}
