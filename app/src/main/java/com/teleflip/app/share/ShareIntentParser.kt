// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.share

/**
 * Pure parsing of an inbound Android share intent — TeleFlip appearing
 * in the share menu (1.1.0 scope, Joe-reported 1.0.7 bug (g)).
 *
 * Pure Kotlin: no Android imports, plain-JUnit tested. The caller
 * (MainActivity) reads the real Intent's extras and hands the plain
 * values here; the parser never touches an Intent, so the tests need
 * no Robolectric.
 */
object ShareIntentParser {
    /** Longest text Telegram accepts in one message. */
    const val MAX_SHARE_TEXT_CHARS = 4096

    const val ACTION_SEND = "android.intent.action.SEND"
    const val ACTION_SEND_MULTIPLE = "android.intent.action.SEND_MULTIPLE"

    const val NOTHING_TO_SHARE = "Nothing to share"
    const val NOT_A_SHARE = "Not a share"
    const val MIXED_TYPES_MESSAGE =
        "These items can't be sent together — share them one at a time."

    enum class ShareFileKind { Image, Video, Audio, Document }

    sealed interface ParsedShare {
        data class TextShare(
            val text: String,
            val wasTrimmed: Boolean,
        ) : ParsedShare

        data class SingleFileShare(
            val uri: String,
            val mimeType: String,
            val kind: ShareFileKind,
            val caption: String,
        ) : ParsedShare

        data class MultiFileShare(
            val uris: List<String>,
            val mimeType: String,
            val kind: ShareFileKind,
            val caption: String,
        ) : ParsedShare

        data class NothingToShare(
            val reason: String,
        ) : ParsedShare
    }

    /**
     * Plain values read from an Intent: [action] is the intent action,
     * [type] its mime type, [text]/[subject] EXTRA_TEXT/EXTRA_SUBJECT,
     * [streamUri] EXTRA_STREAM for a single share, [streamUris] the
     * EXTRA_STREAM list for a multiple share, and [streamMimeTypes]
     * the per-item mime type of each [streamUris] entry (from the
     * ContentResolver, null when the sender gave none).
     */
    data class ShareIntentInput(
        val action: String? = null,
        val type: String? = null,
        val text: String? = null,
        val subject: String? = null,
        val streamUri: String? = null,
        val streamUris: List<String>? = null,
        val streamMimeTypes: List<String?>? = null,
    )

    fun isShareAction(action: String?): Boolean = action == ACTION_SEND || action == ACTION_SEND_MULTIPLE

    fun kindFor(mimeType: String?): ShareFileKind =
        when (mimeType?.substringBefore('/')?.lowercase()) {
            "image" -> ShareFileKind.Image
            "video" -> ShareFileKind.Video
            "audio" -> ShareFileKind.Audio
            else -> ShareFileKind.Document
        }

    fun parse(input: ShareIntentInput): ParsedShare {
        if (!isShareAction(input.action)) return ParsedShare.NothingToShare(NOT_A_SHARE)
        return if (input.action == ACTION_SEND_MULTIPLE) parseMultiple(input) else parseSingle(input)
    }

    private fun parseSingle(input: ShareIntentInput): ParsedShare {
        val uri = input.streamUri
        if (uri != null) {
            val mime = input.type?.ifBlank { null } ?: "application/octet-stream"
            return ParsedShare.SingleFileShare(uri, mime, kindFor(mime), input.text ?: "")
        }
        val text = input.text?.ifBlank { null } ?: input.subject?.ifBlank { null }
        if (text == null) return ParsedShare.NothingToShare(NOTHING_TO_SHARE)
        val trimmed = text.length > MAX_SHARE_TEXT_CHARS
        return ParsedShare.TextShare(
            if (trimmed) text.take(MAX_SHARE_TEXT_CHARS) else text,
            trimmed,
        )
    }

    private fun parseMultiple(input: ShareIntentInput): ParsedShare {
        val uris = input.streamUris?.filter { it.isNotBlank() }.orEmpty()
        if (uris.isEmpty()) return ParsedShare.NothingToShare(NOTHING_TO_SHARE)
        val families =
            uris.indices.map { i ->
                (input.streamMimeTypes?.getOrNull(i) ?: input.type)
                    ?.substringBefore('/')
                    ?.lowercase()
            }
        val family = families.firstOrNull()
        val v1Family = family == "image" || family == "video"
        if (!v1Family || families.any { it != family }) {
            return ParsedShare.NothingToShare(MIXED_TYPES_MESSAGE)
        }
        val mime = input.type?.ifBlank { null } ?: "application/octet-stream"
        return ParsedShare.MultiFileShare(uris, mime, kindFor(mime), input.text ?: "")
    }
}
