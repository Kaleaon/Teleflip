package com.teleflip.app.model

/**
 * Pure decisions for the on-device voice-model download (B10 slice 2).
 * The downloader itself does network + zip IO; everything that can be
 * decided without IO lives here so it is unit-testable off-device:
 * the Settings label, download progress, and which zip entries are
 * safe to extract. With the slice-3 recognizer landed, a downloaded
 * model enables on-device dictation (see [DictationEnginePolicy]).
 */
object VoskModelPolicy {
    enum class State {
        NOT_DOWNLOADED,
        DOWNLOADING,
        DELETING,
        READY,
    }

    /** Settings button label for each state; percent only while downloading. */
    fun settingsLabel(
        state: State,
        percent: Int? = null,
    ): String =
        when (state) {
            State.NOT_DOWNLOADED ->
                "🎙️ Voice Model: Not downloaded (${DictationEnginePolicy.MODEL_SIZE_LABEL})"
            State.DOWNLOADING ->
                if (percent != null) {
                    "🎙️ Voice Model: Downloading $percent% (select to cancel)"
                } else {
                    "🎙️ Voice Model: Downloading… (select to cancel)"
                }
            State.DELETING -> "🎙️ Voice Model: Deleting…"
            State.READY -> "🎙️ Voice Model: Downloaded ✓"
        }

    /** Whole percent downloaded, or null when the total is unknown. */
    fun progressPercent(
        downloadedBytes: Long,
        totalBytes: Long,
    ): Int? {
        if (totalBytes <= 0L) return null
        val percent = downloadedBytes * 100L / totalBytes
        return percent.coerceIn(0L, 100L).toInt()
    }

    /**
     * The relative path a zip entry may extract to, or null to refuse
     * it. Only entries inside the model folder are accepted, and any
     * absolute path, drive prefix, backslash, or `..` segment is
     * refused outright — a hostile or corrupted archive must never
     * write outside the model folder (zip-slip).
     */
    fun safeEntryPath(entryName: String): String? {
        if (entryName.isBlank() || entryName.contains('\\')) return null
        if (entryName.startsWith("/") || entryName.contains(':')) return null
        val segments = entryName.split('/').filter { it.isNotEmpty() && it != "." }
        if (segments.isEmpty() || segments.any { it == ".." }) return null
        if (segments.first() != DictationEnginePolicy.MODEL_NAME) return null
        return segments.joinToString("/")
    }
}
