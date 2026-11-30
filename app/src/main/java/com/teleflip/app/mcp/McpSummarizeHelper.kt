package com.teleflip.app.mcp

/**
 * Text selection and length guard for summarisation (Phase 5e).
 *
 * Pure Kotlin: no Android imports, plain-JUnit tested. Selection reuses
 * [McpTtsHelper.selectSpeakableText] — text wins, caption is the
 * fallback — because the summarisible text of a message is the same text
 * that is readable aloud.
 */
object McpSummarizeHelper {
    /** Longest message the server will summarise in one call. */
    const val MAX_SUMMARIZE_CHARS = 4000

    fun selectSummarizableText(
        text: String,
        caption: String,
    ): String? = McpTtsHelper.selectSpeakableText(text, caption)

    /** True when [text] is past the one-call summarise cap. */
    fun isTooLong(text: String): Boolean = text.length > MAX_SUMMARIZE_CHARS
}
