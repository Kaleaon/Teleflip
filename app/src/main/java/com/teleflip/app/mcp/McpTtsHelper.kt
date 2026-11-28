package com.teleflip.app.mcp

/**
 * Text selection and length guard for TTS read-aloud (Phase 5a).
 *
 * Pure Kotlin: no Android imports, so this file is covered by plain-JUnit
 * tests. The [com.teleflip.app.MainActivity] call site owns the View and
 * the playback; the helper only decides what is readable.
 */
object McpTtsHelper {
    /** Longest message the server will read in one call (~15 s of speech). */
    const val MAX_TTS_CHARS = 1000

    /**
     * Message text wins; a media caption is the fallback; blank both → null.
     * Returned text is trimmed — leading/trailing whitespace is never read aloud.
     */
    fun selectSpeakableText(
        text: String,
        caption: String,
    ): String? {
        if (text.isNotBlank()) return text.trim()
        if (caption.isNotBlank()) return caption.trim()
        return null
    }

    /** True when [text] is past the one-call read cap. */
    fun isTooLong(text: String): Boolean = text.length > MAX_TTS_CHARS
}
