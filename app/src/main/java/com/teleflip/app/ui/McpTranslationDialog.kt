package com.teleflip.app.ui

import android.content.Context
import android.view.View
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.mcp.TranslationResult

/**
 * Message translation (Phase 5d): shows the English translation the
 * `translate_text` tool returned for a selected message, as large
 * scrollable text.
 *
 * LSK reads it aloud through the same read-aloud source as message
 * read-aloud (server or on-device); the label toggles to Stop while it
 * speaks. RSK / back dismisses and stops any reading in progress. The
 * dialog owns no player: [onReadAloud] starts the read and reports back
 * through its callbacks, [onStopReading] stops it. When the server
 * reported a source language it is shown as a subtitle; the dialog never
 * guesses a language itself.
 */
class McpTranslationDialog(
    context: Context,
    private val result: TranslationResult,
    onReadAloud: (text: String, onDone: () -> Unit, onError: (String) -> Unit) -> Unit,
    onStopReading: () -> Unit,
) : McpReadAloudResultDialog(
        context = context,
        layoutResId = R.layout.dialog_mcp_translation,
        bodyTextViewId = R.id.tv_mcp_translation,
        scrollViewId = R.id.scroll_mcp_translation,
        bodyText = result.translation,
        onReadAloud = onReadAloud,
        onStopReading = onStopReading,
    ) {
    override fun onBindExtraViews() {
        val tvSource = findViewById<TextView>(R.id.tv_mcp_translation_source)
        val sourceLanguage = result.sourceLanguage
        if (sourceLanguage != null) {
            tvSource?.text = context.getString(R.string.mcp_translated_from, translateLanguageName(sourceLanguage))
            tvSource?.visibility = View.VISIBLE
        } else {
            tvSource?.visibility = View.GONE
        }
    }
}

/** Display name for an ISO 639-1 code the server may report; unknown codes show uppercased. */
fun translateLanguageName(code: String): String = LANGUAGE_NAMES[code.lowercase()] ?: code.uppercase()

/** The languages the dev server's translation model can report in v1; grows only when a model reports a new one. */
private val LANGUAGE_NAMES =
    mapOf(
        "es" to "Spanish",
        "fr" to "French",
        "de" to "German",
        "ru" to "Russian",
        "pt" to "Portuguese",
        "it" to "Italian",
        "uk" to "Ukrainian",
        "zh" to "Chinese",
        "ja" to "Japanese",
        "ar" to "Arabic",
    )
