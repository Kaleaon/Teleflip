package com.teleflip.app.browser

import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageFormatting
import com.teleflip.app.model.MessageModel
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
}

data class MessageEntity(
    val kind: MessageEntityKind,
    val displayText: String,
    val value: String,
    val userId: Long = 0L,
)

/**
 * Extracts all actionable entities from [MessageModel.formatting] in message order,
 * slicing display text from [MessageModel.text] or [MessageModel.mediaCaption] and
 * deduplicating repeated items.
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
        return result
    }

    private fun toEntity(
        entity: MessageFormatting,
        sourceText: String,
    ): MessageEntity? {
        val kind =
            when (entity.kind) {
                "url" -> MessageEntityKind.URL
                "mention" -> MessageEntityKind.MENTION
                "hashtag" -> MessageEntityKind.HASHTAG
                "botcommand" -> MessageEntityKind.BOT_COMMAND
                "phone" -> MessageEntityKind.PHONE
                "email" -> MessageEntityKind.EMAIL
                else -> return null
            }
        if (kind == MessageEntityKind.URL) {
            val url = entity.url.trim()
            if (url.isEmpty()) return null
            return MessageEntity(kind = kind, displayText = url, value = url)
        }
        val sliced = sliceEntityText(sourceText, entity.offset, entity.length).trim()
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
            entity.kind == MessageEntityKind.URL -> entity.value
            entity.kind == MessageEntityKind.MENTION && entity.userId != 0L -> "uid:${entity.userId}"
            else -> entity.value.lowercase(Locale.US)
        }
}
