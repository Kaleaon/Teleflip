// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/*
 * Title for the per-message options menu (Joe, Dec 18 2026:
 * OK on a focused message pulls up that message with its
 * menu options). The menu names the message it acts on —
 * sender plus a one-line snippet — instead of a bare
 * "Message Actions", so Joe can see which message he opened
 * before picking an action. Falls back to "Message Actions"
 * when neither sender nor text is known.
 * Pure: no Android classes, plain-JUnit testable.
 */
object MessageOptionsTitlePolicy {
    private const val MAX_TITLE_LENGTH = 48

    fun title(
        senderName: String,
        text: String,
        mediaCaption: String,
    ): String {
        val sender = senderName.trim()
        val snippet = singleLine(text.ifBlank { mediaCaption })
        val full =
            when {
                sender.isNotEmpty() && snippet.isNotEmpty() -> "$sender: $snippet"
                sender.isNotEmpty() -> sender
                snippet.isNotEmpty() -> snippet
                else -> return "Message Actions"
            }
        return if (full.length <= MAX_TITLE_LENGTH) {
            full
        } else {
            full.take(MAX_TITLE_LENGTH - 1).trimEnd() + "…"
        }
    }

    private fun singleLine(value: String): String = value.replace(Regex("\\s+"), " ").trim()
}
