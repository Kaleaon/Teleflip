package com.teleflip.app.mcp

/**
 * Text selection and length guard for translation (Phase 5d).
 *
 * Pure Kotlin: no Android imports, plain-JUnit tested. Selection reuses
 * [McpTtsHelper.selectSpeakableText] — text wins, caption is the
 * fallback — because the translatable text of a message is the same text
 * that is readable aloud.
 */
object McpTranslateHelper {
    /** Longest message the server will translate in one call. */
    const val MAX_TRANSLATE_CHARS = 1000

    fun selectTranslatableText(
        text: String,
        caption: String,
    ): String? = McpTtsHelper.selectSpeakableText(text, caption)

    /** True when [text] is past the one-call translate cap. */
    fun isTooLong(text: String): Boolean = text.length > MAX_TRANSLATE_CHARS
}
