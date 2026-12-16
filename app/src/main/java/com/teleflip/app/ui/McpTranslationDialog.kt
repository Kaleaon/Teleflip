package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.ScrollView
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
    private val onReadAloud: (text: String, onDone: () -> Unit, onError: (String) -> Unit) -> Unit,
    private val onStopReading: () -> Unit,
) : BaseDialog(context) {
    private var readingAloud = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_mcp_translation)
        setupDismissKeys()

        val tvSource = findViewById<TextView>(R.id.tv_mcp_translation_source)
        val sourceLanguage = result.sourceLanguage
        if (sourceLanguage != null) {
            tvSource?.text = context.getString(R.string.mcp_translated_from, translateLanguageName(sourceLanguage))
            tvSource?.visibility = View.VISIBLE
        } else {
            tvSource?.visibility = View.GONE
        }
        val tvTranslation = findViewById<TextView>(R.id.tv_mcp_translation)
        tvTranslation?.text = result.translation
        tvTranslation?.announceForAccessibility(result.translation)
        findViewById<ScrollView>(R.id.scroll_mcp_translation)?.let {
            registerDpadScroll(it, requestInitialFocus = true)
        }
        updateSoftkeys()
    }

    private fun startReading() {
        readingAloud = true
        updateSoftkeys()
        onReadAloud(result.translation, ::onReadingFinished, { onReadingFinished() })
    }

    private fun onReadingFinished() {
        readingAloud = false
        updateSoftkeys()
    }

    private fun stopReading() {
        onStopReading()
        onReadingFinished()
    }

    private fun updateSoftkeys() {
        setupSoftkeys(
            left = if (readingAloud) "Stop" else "Read aloud",
            center = "",
            right = "Back",
            onLeft = { if (readingAloud) stopReading() else startReading() },
            onCenter = null,
            onRight = { dismiss() },
        )
    }

    override fun dismiss() {
        onStopReading()
        super.dismiss()
    }

    override fun onBackPressed() {
        dismiss()
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (softkeyManager?.handleKeyEvent(keyCode, event) == true) {
            return true
        }
        if (isBackOrRightSoftKey(keyCode)) {
            dismiss()
            return true
        }
        return super.onKeyDown(keyCode, event)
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
