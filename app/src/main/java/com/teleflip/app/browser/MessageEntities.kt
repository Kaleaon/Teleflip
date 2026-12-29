package com.teleflip.app.browser

import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageFormatting
import com.teleflip.app.model.MessageModel
import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

enum class MessageEntityKind(
    val actionSubtitle: String,
) {
    URL("Open link"),
    MENTION("Open profile"),
    HASHTAG("Search in chat"),
    BOT_COMMAND("Run bot command"),
    PHONE("Call phone number"),
    EMAIL("Send email"),
    CODE("Copy code"),
}

data class MessageEntity(
    val kind: MessageEntityKind,
    val displayText: String,
    val value: String,
    val userId: Long = 0L,
)

/**
 * Extracts all actionable entities from [MessageModel.formatting] in message order,
 * followed by any [MessageModel.linkPreview] URL, slicing display text from
 * [MessageModel.text] or [MessageModel.mediaCaption] and deduplicating repeated items.
 */
object MessageEntities {
    fun extract(message: MessageModel): List<MessageEntity> {
        val sourceText =
            if (message.mediaType != MediaType.NONE && message.mediaCaption.isNotEmpty()) {
                message.mediaCaption
            } else {
                message.text.ifEmpty { message.mediaCaption }
            }
        val seen = LinkedHashSet<Pair<MessageEntityKind, String>>()
        val result = mutableListOf<MessageEntity>()
        for (entity in message.formatting) {
            val extracted = toEntity(entity, sourceText) ?: continue
            val dedupeKey = dedupeKeyFor(extracted)
            if (seen.add(extracted.kind to dedupeKey)) {
                result.add(extracted)
            }
        }
        val previewUrl = message.linkPreview?.url?.trim().orEmpty()
        if (previewUrl.isNotEmpty()) {
            val previewEntity =
                MessageEntity(
                    kind = MessageEntityKind.URL,
                    displayText = previewUrl,
                    value = previewUrl,
                )
            if (seen.add(previewEntity.kind to dedupeKeyFor(previewEntity))) {
                result.add(previewEntity)
            }
        }
        return result
    }

    fun hasUrl(message: MessageModel): Boolean =
        message.formatting.any { it.kind == "url" && it.url.isNotBlank() } ||
            message.linkPreview?.url?.isNotBlank() == true

    private const val MAX_CODE_DISPLAY_CHARS = 72
    private val HTTP_SCHEMES = setOf("http", "https")
    private val SCHEME_PREFIX = Regex("^[A-Za-z][A-Za-z0-9+.-]*://")
    private val KIND_BY_NAME =
        mapOf(
            "url" to MessageEntityKind.URL,
            "mention" to MessageEntityKind.MENTION,
            "hashtag" to MessageEntityKind.HASHTAG,
            "botcommand" to MessageEntityKind.BOT_COMMAND,
            "phone" to MessageEntityKind.PHONE,
            "email" to MessageEntityKind.EMAIL,
            "code" to MessageEntityKind.CODE,
        )

    private fun toEntity(
        entity: MessageFormatting,
        sourceText: String,
    ): MessageEntity? {
        val kind = KIND_BY_NAME[entity.kind] ?: return null
        if (kind == MessageEntityKind.URL) {
            val url = entity.url.trim()
            if (url.isEmpty()) return null
            return MessageEntity(kind = kind, displayText = url, value = url)
        }
        val rawSliced = sliceEntityText(sourceText, entity.offset, entity.length)
        if (kind == MessageEntityKind.CODE) {
            if (rawSliced.isBlank()) return null
            return MessageEntity(
                kind = kind,
                displayText = formatCodeDisplayText(rawSliced),
                value = rawSliced,
            )
        }
        val sliced = rawSliced.trim()
        if (kind == MessageEntityKind.MENTION && entity.userId != 0L) {
            val label = sliced.ifEmpty { "User ${entity.userId}" }
            return MessageEntity(
                kind = kind,
                displayText = label,
                value = label,
                userId = entity.userId,
            )
        }
        if (sliced.isEmpty()) return null
        return MessageEntity(kind = kind, displayText = sliced, value = sliced)
    }

    private fun formatCodeDisplayText(rawCode: String): String {
        val collapsed = rawCode.replace(Regex("""\s+"""), " ").trim()
        return if (collapsed.length > MAX_CODE_DISPLAY_CHARS) {
            collapsed.substring(0, MAX_CODE_DISPLAY_CHARS - 1).trimEnd() + "…"
        } else {
            collapsed
        }
    }

    private fun sliceEntityText(
        sourceText: String,
        offset: Int,
        length: Int,
    ): String {
        if (offset < 0 || length <= 0) return ""
        val end = offset.toLong() + length.toLong()
        if (end > sourceText.length) return ""
        return sourceText.substring(offset, end.toInt())
    }

    private fun dedupeKeyFor(entity: MessageEntity): String =
        when {
            entity.kind == MessageEntityKind.URL -> normalizeUrlForDedupe(entity.value)
            entity.kind == MessageEntityKind.CODE -> entity.value
            entity.kind == MessageEntityKind.MENTION && entity.userId != 0L -> "uid:${entity.userId}"
            else -> entity.value.lowercase(Locale.US)
        }

    private fun normalizeUrlForDedupe(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        val candidate =
            if (SCHEME_PREFIX.containsMatchIn(trimmed)) {
                trimmed
            } else {
                "https://$trimmed"
            }
        val uri =
            try {
                URI(candidate)
            } catch (_: URISyntaxException) {
                null
            }
        val host = uri?.host
        return if (uri == null || host == null) {
            trimmed
        } else {
            val scheme = uri.scheme?.lowercase(Locale.US)
            val schemePrefix =
                if (scheme == null || scheme in HTTP_SCHEMES) {
                    ""
                } else {
                    "$scheme://"
                }
            val userInfo = uri.rawUserInfo?.let { "$it@" }.orEmpty()
            val port =
                if (uri.port != -1) {
                    ":${uri.port}"
                } else {
                    ""
                }
            val rawPath = uri.rawPath.orEmpty()
            val path =
                if (rawPath == "/") {
                    ""
                } else {
                    rawPath
                }
            val query = uri.rawQuery?.let { "?$it" }.orEmpty()
            val fragment = uri.rawFragment?.let { "#$it" }.orEmpty()
            "$schemePrefix$userInfo${host.lowercase(Locale.US)}$port$path$query$fragment"
        }
    }
}
