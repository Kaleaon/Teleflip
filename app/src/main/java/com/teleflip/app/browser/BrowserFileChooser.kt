// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Web-page file uploads, kept pure so the accept-type
 * and result rules are unit-testable without a WebView.
 *
 * No file-chooser handler was installed, so every
 * page's upload button did nothing: the WebView asked
 * for a picker and nobody answered. The page states
 * what it accepts as a mix of MIME types (an image
 * wildcard, "application/pdf") and bare extensions
 * (".jpg"),
 * sometimes comma-joined in one entry; the system
 * document picker only understands MIME types, so
 * extensions are translated and anything unusable is
 * dropped rather than handed to the picker to choke
 * on. No usable restriction means any file may be
 * chosen, which is also what an empty accept list
 * asks for.
 */
object BrowserFileChooser {
    /** What to hand the system document picker. */
    data class PickerSpec(
        val intentType: String,
        val mimeTypes: List<String>,
        val allowMultiple: Boolean,
    )

    private val extensionMimeTypes =
        mapOf(
            "jpg" to "image/jpeg",
            "jpeg" to "image/jpeg",
            "png" to "image/png",
            "gif" to "image/gif",
            "webp" to "image/webp",
            "bmp" to "image/bmp",
            "svg" to "image/svg+xml",
            "pdf" to "application/pdf",
            "txt" to "text/plain",
            "html" to "text/html",
            "htm" to "text/html",
            "csv" to "text/csv",
            "json" to "application/json",
            "zip" to "application/zip",
            "mp3" to "audio/mpeg",
            "wav" to "audio/x-wav",
            "ogg" to "audio/ogg",
            "m4a" to "audio/mp4",
            "mp4" to "video/mp4",
            "webm" to "video/webm",
            "mov" to "video/quicktime",
            "doc" to "application/msword",
            "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "xls" to "application/vnd.ms-excel",
            "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "ppt" to "application/vnd.ms-powerpoint",
            "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            "apk" to "application/vnd.android.package-archive",
        )

    fun pickerSpec(
        acceptTypes: List<String>,
        allowMultiple: Boolean,
    ): PickerSpec {
        val mimeTypes =
            acceptTypes
                .flatMap { it.split(',') }
                .mapNotNull { normalize(it) }
                .distinct()
        val intentType =
            when {
                mimeTypes.isEmpty() -> "*/*"
                mimeTypes.size == 1 -> mimeTypes.single()
                mimeTypes.map { it.substringBefore('/') }.distinct().size == 1 ->
                    mimeTypes.first().substringBefore('/') + "/*"
                else -> "*/*"
            }
        return PickerSpec(intentType, mimeTypes, allowMultiple)
    }

    /**
     * The files to deliver back to the page: every
     * picked file when the page allows several, else
     * just the first, duplicates removed. Empty means
     * the upload is cancelled, never an empty success.
     */
    fun resultFiles(
        picked: List<String>,
        allowMultiple: Boolean,
    ): List<String> {
        val distinct = picked.filter { it.isNotBlank() }.distinct()
        return if (allowMultiple) distinct else distinct.take(1)
    }

    private fun normalize(raw: String): String? {
        val value = raw.trim().lowercase().substringBefore(';').trim()
        if (value.isEmpty() || value == "*/*" || value == "*") return null
        if (value.startsWith(".")) return extensionMimeTypes[value.drop(1)]
        return value.takeIf { isMimeType(it) }
    }

    private fun isMimeType(value: String): Boolean {
        val parts = value.split('/')
        if (parts.size != 2) return false
        return isMimeToken(parts[0]) && (parts[1] == "*" || isMimeToken(parts[1]))
    }

    private fun isMimeToken(token: String): Boolean = token.isNotEmpty() && token.all { it.isLetterOrDigit() || it in "!#&^_.+-" }
}
