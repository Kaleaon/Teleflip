// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import java.util.Locale

data class BatchShareFilterResult(
    val eligible: List<MessageModel>,
    val protectedCount: Int,
    val unshareableCount: Int,
)

/**
 * Pure share eligibility, MIME-type resolution, text/caption formatting, and
 * batch-filtering rules for the unified Android share sheet.
 * Plain-JUnit testable with no Android framework dependencies.
 */
object MessageSharePolicy {
    private val FILE_MEDIA_TYPES =
        setOf(
            MediaType.PHOTO,
            MediaType.VIDEO,
            MediaType.VOICE,
            MediaType.AUDIO,
            MediaType.DOCUMENT,
            MediaType.ANIMATION,
            MediaType.STICKER,
            MediaType.PAID_MEDIA,
        )

    private val EXTENSION_MIME_TYPES =
        mapOf(
            "jpg" to "image/jpeg",
            "jpeg" to "image/jpeg",
            "png" to "image/png",
            "webp" to "image/webp",
            "gif" to "image/gif",
            "bmp" to "image/bmp",
            "heic" to "image/heic",
            "heif" to "image/heif",
            "mp4" to "video/mp4",
            "m4v" to "video/mp4",
            "webm" to "video/webm",
            "mkv" to "video/x-matroska",
            "mov" to "video/quicktime",
            "3gp" to "video/3gpp",
            "ogg" to "audio/ogg",
            "oga" to "audio/ogg",
            "opus" to "audio/ogg",
            "mp3" to "audio/mpeg",
            "m4a" to "audio/mp4",
            "aac" to "audio/aac",
            "wav" to "audio/wav",
            "flac" to "audio/flac",
            "pdf" to "application/pdf",
            "txt" to "text/plain",
            "csv" to "text/csv",
            "json" to "application/json",
            "xml" to "application/xml",
            "html" to "text/html",
            "zip" to "application/zip",
            "apk" to "application/vnd.android.package-archive",
            "doc" to "application/msword",
            "docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "xls" to "application/vnd.ms-excel",
            "xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "ppt" to "application/vnd.ms-powerpoint",
            "pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        )

    fun isProtected(msg: MessageModel): Boolean = msg.isViewOnce || msg.isExpiredMedia || msg.isPaidMediaLocked

    fun hasShareableMediaFile(msg: MessageModel): Boolean {
        if (isProtected(msg)) return false
        if (msg.mediaType !in FILE_MEDIA_TYPES) return false
        return !msg.mediaFilePath.isNullOrBlank() || msg.mediaFileId > 0
    }

    fun canShare(msg: MessageModel): Boolean {
        if (isProtected(msg)) return false
        return when (msg.mediaType) {
            MediaType.NONE -> msg.text.isNotBlank()
            MediaType.LOCATION -> true
            in FILE_MEDIA_TYPES -> hasShareableMediaFile(msg) || msg.mediaCaption.isNotBlank() || msg.text.isNotBlank()
            else -> false
        }
    }

    fun resolveMimeType(
        mediaType: MediaType,
        declaredMimeType: String = "",
        filePath: String? = null,
    ): String {
        val declared = declaredMimeType.trim().lowercase(Locale.ROOT)
        if (declared.isNotEmpty() && declared != "application/octet-stream" && declared.contains('/')) {
            return declared
        }
        val ext =
            filePath
                ?.substringAfterLast('/')
                ?.substringAfterLast('.', missingDelimiterValue = "")
                ?.trim()
                ?.lowercase(Locale.ROOT)
                .orEmpty()
        EXTENSION_MIME_TYPES[ext]?.let { return it }
        if (declared.isNotEmpty() && declared.contains('/')) {
            return declared
        }
        return when (mediaType) {
            MediaType.PHOTO -> "image/*"
            MediaType.VIDEO, MediaType.ANIMATION -> "video/*"
            MediaType.VOICE -> "audio/ogg"
            MediaType.AUDIO -> "audio/*"
            MediaType.STICKER -> "image/webp"
            MediaType.NONE, MediaType.LOCATION -> "text/plain"
            else -> "*/*"
        }
    }

    fun resolveBatchMimeType(mimeTypes: List<String>): String {
        val normalized =
            mimeTypes
                .map { it.trim().lowercase(Locale.ROOT) }
                .filter { it.isNotEmpty() && it.contains('/') }
                .distinct()
        if (normalized.isEmpty()) return "*/*"
        if (normalized.size == 1) return normalized.first()
        val topLevelTypes = normalized.map { it.substringBefore('/') }.distinct()
        return if (topLevelTypes.size == 1 && topLevelTypes.first() != "*") {
            "${topLevelTypes.first()}/*"
        } else {
            "*/*"
        }
    }

    fun formatShareText(msg: MessageModel): String {
        if (isProtected(msg)) return ""
        return when (msg.mediaType) {
            MediaType.LOCATION -> formatLocationText(msg)
            MediaType.NONE -> msg.text.trim()
            else -> msg.mediaCaption.ifBlank { msg.text }.trim()
        }
    }

    fun formatBatchText(messages: List<MessageModel>): String {
        val chronological = messages.filterNot(::isProtected).sortedBy { it.id }
        val entries =
            chronological.mapNotNull { message ->
                val content = formatShareText(message)
                if (content.isEmpty()) null else senderLabel(message) to content
            }
        if (entries.isEmpty()) return ""
        val includeSender = entries.map { it.first }.distinct().size > 1
        return entries.joinToString("\n") { (sender, content) ->
            if (includeSender && sender.isNotEmpty()) "$sender: $content" else content
        }
    }

    fun filterBatchForShare(messages: List<MessageModel>): BatchShareFilterResult {
        val eligible = mutableListOf<MessageModel>()
        var protectedCount = 0
        var unshareableCount = 0
        for (msg in messages) {
            when {
                isProtected(msg) -> protectedCount++
                canShare(msg) -> eligible.add(msg)
                else -> unshareableCount++
            }
        }
        return BatchShareFilterResult(
            eligible = eligible,
            protectedCount = protectedCount,
            unshareableCount = unshareableCount,
        )
    }

    private fun formatLocationText(msg: MessageModel): String {
        val lat = String.format(Locale.US, "%.6f", msg.latitude)
        val lng = String.format(Locale.US, "%.6f", msg.longitude)
        val url = "https://maps.google.com/?q=$lat,$lng"
        val labelParts =
            listOf(msg.venueTitle, msg.venueAddress)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
        return if (labelParts.isEmpty()) {
            url
        } else {
            "${labelParts.joinToString(" — ")}\n$url"
        }
    }

    private fun senderLabel(message: MessageModel): String = message.senderName.trim().ifBlank { if (message.isOutbound) "You" else "" }
}
