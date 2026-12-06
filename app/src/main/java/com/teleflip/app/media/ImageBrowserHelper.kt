// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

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
}
