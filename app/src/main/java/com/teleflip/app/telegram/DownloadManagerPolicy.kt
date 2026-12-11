// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

/*
 * Download manager (parity queue B8, Dec 10 2026). Progress only
 * showed on the message row that started a download, so a big file
 * downloading in another chat was invisible and could not be
 * paused or cancelled. This policy turns the manager's progress
 * map into the D-pad list rows the Settings download manager
 * shows. Pure: no Android classes, plain-JUnit testable.
 */
object DownloadManagerPolicy {
    /** Longest name shown on one menu row before it is cut. */
    const val MAX_NAME_CHARS: Int = 40

    /** One download-manager row. */
    data class Row(
        val fileId: Int,
        val name: String,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val isPaused: Boolean,
    ) {
        /** "name — 1.2 MB of 4.8 MB · 25%", paused rows say so. */
        fun label(): String {
            val progress =
                DownloadProgressFormatter.formatDownloadLabel(
                    downloadedBytes,
                    totalBytes,
                )
            val state = if (isPaused) "⏸ Paused · " else "⬇ "
            return "$state$name\n   $progress"
        }
    }

    /**
     * Rows for the active downloads in [progress], named from
     * [names] (file id → display name, blank/missing falls back
     * to "File #id"). Running downloads come first, least
     * complete first so the longest wait is on top; paused rows
     * sink below them. Ties break on the larger file, then id,
     * so the order never shuffles between refreshes.
     */
    fun rows(
        progress: Collection<DownloadProgress>,
        names: Map<Int, String>,
    ): List<Row> =
        progress
            .filter { it.isActive }
            .map { entry ->
                Row(
                    fileId = entry.fileId,
                    name = displayName(entry.fileId, names[entry.fileId]),
                    downloadedBytes = entry.downloadedBytes.coerceAtLeast(0L),
                    totalBytes = entry.totalBytes.coerceAtLeast(0L),
                    isPaused = entry.isPaused,
                )
            }.sortedWith(
                compareBy<Row> { it.isPaused }
                    .thenBy {
                        DownloadProgressFormatter.percentOf(
                            it.downloadedBytes,
                            it.totalBytes,
                        )
                    }.thenByDescending { it.totalBytes }
                    .thenBy { it.fileId },
            )

    /** Trimmed, length-capped [raw], or "File #id" when blank. */
    fun displayName(
        fileId: Int,
        raw: String?,
    ): String {
        val name = raw?.trim().orEmpty()
        if (name.isEmpty()) return "File #$fileId"
        if (name.length <= MAX_NAME_CHARS) return name
        return name.take(MAX_NAME_CHARS - 1).trimEnd() + "…"
    }

    /**
     * One-line summary for the manager title: count plus the
     * combined progress of the downloads whose size is known.
     */
    fun summary(rows: List<Row>): String {
        if (rows.isEmpty()) return "No active downloads"
        val noun = if (rows.size == 1) "download" else "downloads"
        val downloaded = rows.sumOf { it.downloadedBytes }
        val total = rows.filter { it.totalBytes > 0L }.sumOf { it.totalBytes }
        val progress =
            DownloadProgressFormatter.formatDownloadLabel(downloaded, total)
        return "${rows.size} $noun · $progress"
    }

    /** Settings button label, with the live count when busy. */
    fun settingsLabel(activeCount: Int): String =
        if (activeCount <= 0) {
            "⬇ Downloads"
        } else {
            "⬇ Downloads ($activeCount active)"
        }
}
