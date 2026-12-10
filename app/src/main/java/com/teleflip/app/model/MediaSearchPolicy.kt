package com.teleflip.app.model

/**
 * Keyword search in the GIF/sticker picker (parity queue B4).
 *
 * The reachable picker only browsed saved/installed packs; the
 * search-capable bottom sheet had no caller. GIFs search through the
 * @gif inline bot and stickers through TDLib's public sticker search,
 * both landing as one results pack in the same picker. Result counts
 * stay small: every thumbnail is a download on an Android Go handset.
 */
object MediaSearchPolicy {
    /** Most results shown (and thumbnailed) for one search. */
    const val MAX_RESULTS: Int = 30

    /** Longest query sent; longer T9 typing is a paste accident. */
    const val MAX_QUERY_CHARS: Int = 64

    /** Trimmed, single-spaced, capped query; blank means "no search". */
    fun normalizeQuery(raw: String): String = raw.trim().replace(Regex("\\s+"), " ").take(MAX_QUERY_CHARS).trim()

    fun isSearchable(raw: String): Boolean = normalizeQuery(raw).isNotEmpty()

    /** Results-pack title, e.g. "🔎 GIFs: cat". */
    fun packTitle(
        isGif: Boolean,
        query: String,
    ): String = "🔎 ${if (isGif) "GIFs" else "Stickers"}: ${normalizeQuery(query)}"

    /** Empty-state line for a finished search with no hits. */
    fun emptyText(
        isGif: Boolean,
        query: String,
    ): String = "No ${if (isGif) "GIFs" else "stickers"} found for \"${normalizeQuery(query)}\""

    /** How a picked GIF actually leaves the phone. */
    enum class GifSendRoute { INLINE_RESULT, SAVED_ANIMATION, DOCUMENT, TEXT }

    /**
     * Inline-bot results must go back through the inline result id —
     * their file id alone is not a saved animation, and sending it as
     * one drops the GIF. That check therefore comes first.
     */
    fun gifSendRoute(
        queryId: Long,
        resultId: String,
        fileId: Int,
        filePath: String?,
    ): GifSendRoute =
        when {
            queryId != 0L && resultId.isNotBlank() -> GifSendRoute.INLINE_RESULT
            fileId > 0 -> GifSendRoute.SAVED_ANIMATION
            !filePath.isNullOrBlank() -> GifSendRoute.DOCUMENT
            else -> GifSendRoute.TEXT
        }
}
