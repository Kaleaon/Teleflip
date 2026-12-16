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
        val isFailed: Boolean = false,
        val errorMessage: String? = null,
    ) {
        /** "name — 1.2 MB of 4.8 MB · 25%", paused and failed rows say so. */
        fun label(): String {
            if (isFailed) {
                val reason = conciseError(errorMessage)
                return "⚠ Failed · $name\n   $reason"
            }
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
     * Rows for active and failed downloads in [progress], named from
     * [names] (file id → display name, blank/missing falls back
     * to "File #id"). Running downloads come first, least
     * complete first so the longest wait is on top; paused rows
     * sink below them; failed rows sit below paused rows. Ties
     * break on the larger file, then id, so the order never
     * shuffles between refreshes.
     */
    fun rows(
        progress: Collection<DownloadProgress>,
        names: Map<Int, String>,
    ): List<Row> =
        progress
            .filter { it.isActive || it.isFailed }
            .map { entry ->
                Row(
                    fileId = entry.fileId,
                    name = displayName(entry.fileId, names[entry.fileId]),
                    downloadedBytes = entry.downloadedBytes.coerceAtLeast(0L),
                    totalBytes = entry.totalBytes.coerceAtLeast(0L),
                    isPaused = entry.isPaused,
                    isFailed = entry.isFailed,
                    errorMessage = entry.errorMessage,
                )
            }.sortedWith(
                compareBy<Row> { it.isFailed }
                    .thenBy { it.isPaused }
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

    /** Trimmed, length-capped failure reason, or "Download failed" when blank. */
    fun conciseError(raw: String?): String {
        val text = raw?.trim()?.replace('\n', ' ').orEmpty()
        if (text.isEmpty()) return "Download failed"
        if (text.length <= MAX_NAME_CHARS) return text
        return text.take(MAX_NAME_CHARS - 1).trimEnd() + "…"
    }

    /**
     * One-line summary for the manager title: count plus the
     * combined progress of active downloads and/or failed count.
     */
    fun summary(rows: List<Row>): String {
        if (rows.isEmpty()) return "No active downloads"
        val active = rows.filter { !it.isFailed }
        val failedCount = rows.size - active.size
        if (active.isEmpty()) return "$failedCount failed"
        if (failedCount > 0) return "${active.size} active · $failedCount failed"
        val noun = if (active.size == 1) "download" else "downloads"
        val downloaded = active.sumOf { it.downloadedBytes }
        val total = active.filter { it.totalBytes > 0L }.sumOf { it.totalBytes }
        val progress =
            DownloadProgressFormatter.formatDownloadLabel(downloaded, total)
        return "${active.size} $noun · $progress"
    }

    /** Settings button label, with the live active and failed counts. */
    fun settingsLabel(
        activeCount: Int,
        failedCount: Int = 0,
    ): String =
        when {
            activeCount > 0 && failedCount > 0 ->
                "⬇ Downloads ($activeCount active, $failedCount failed)"
            activeCount > 0 ->
                "⬇ Downloads ($activeCount active)"
            failedCount > 0 ->
                "⬇ Downloads ($failedCount failed)"
            else ->
                "⬇ Downloads"
        }
}
