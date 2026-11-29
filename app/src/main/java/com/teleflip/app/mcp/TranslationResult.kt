package com.teleflip.app.mcp

/** Translation returned by the `translate_text` tool (Phase 5d). */
data class TranslationResult(
    val translation: String,
    /** ISO 639-1 source code when the server reports it, null otherwise. */
    val sourceLanguage: String?,
    val isError: Boolean,
    val errorText: String?,
)
