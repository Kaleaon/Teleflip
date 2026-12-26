package com.teleflip.app.model

import com.teleflip.app.telegram.formatTimeOfDay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class PinnedMessagePreview(
    val messageId: Long,
    val senderName: String,
    val snippet: String,
    val timestampSeconds: Int = 0,
)

data class ChatAdminPinRights(
    val isCreator: Boolean = false,
    val canPinMessages: Boolean = false,
    val canEditMessages: Boolean = false,
)

object PinnedBannerPolicy {
    const val DEFAULT_PINNED_SNIPPET = "Pinned message"

    fun formatBannerText(
        snippet: String,
        index: Int,
        total: Int,
    ): String {
        val clean = sanitizeSnippet(snippet).ifBlank { DEFAULT_PINNED_SNIPPET }
        return if (total > 1) {
            "📌 Pinned (${index + 1}/$total): $clean"
        } else {
            "📌 Pinned: $clean"
        }
    }

    fun resolveSnippet(
        loadedMessage: MessageModel?,
        cachedPreview: PinnedMessagePreview?,
    ): String {
        val fromLoaded =
            if (loadedMessage != null) {
                sanitizeSnippet(loadedMessage.text)
                    .ifBlank { sanitizeSnippet(loadedMessage.mediaCaption) }
                    .ifBlank { mediaFallbackLabel(loadedMessage.mediaType) }
            } else {
                ""
            }
        val fromCache = cachedPreview?.let { sanitizeSnippet(it.snippet) }.orEmpty()
        return fromLoaded.ifBlank { fromCache }.ifBlank { DEFAULT_PINNED_SNIPPET }
    }

    fun previewFromMessage(message: MessageModel): PinnedMessagePreview =
        PinnedMessagePreview(
            messageId = message.id,
            senderName = message.senderName.trim(),
            snippet = resolveSnippet(message, cachedPreview = null),
            timestampSeconds = message.dateSeconds,
        )

    fun sanitizeSnippet(raw: String?): String =
        raw.orEmpty()
            .replace('\n', ' ')
            .replace('\r', ' ')
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()

    fun formatPinSubtitle(
        senderName: String,
        timestampSeconds: Int,
        timeFallback: String = "",
        is24Hour: Boolean = true,
        nowMillis: Long = System.currentTimeMillis(),
    ): String {
        val sender = senderName.trim()
        val dateLabel =
            if (timestampSeconds > 0) {
                formatRelativeDate(timestampSeconds * 1000L, is24Hour, nowMillis)
            } else {
                timeFallback.trim()
            }
        return when {
            sender.isNotBlank() && dateLabel.isNotBlank() -> "$sender · $dateLabel"
            sender.isNotBlank() -> sender
            dateLabel.isNotBlank() -> dateLabel
            else -> ""
        }
    }

    fun canUnpinAll(
        chat: ChatModel,
        isSavedMessages: Boolean,
        adminRights: ChatAdminPinRights?,
    ): Boolean {
        val isCreator = chat.myRoleState == 2 || adminRights?.isCreator == true
        return when {
            isSavedMessages || chat.isSavedMessages -> true
            chat.chatType == ChatType.DIRECT || chat.chatType == ChatType.BOT -> true
            chat.chatType == ChatType.GROUP -> !chat.isPinningOffGroup || isCreator || adminRights?.canPinMessages == true
            chat.chatType == ChatType.CHANNEL -> isCreator || adminRights?.canEditMessages == true
            else -> false
        }
    }

    private fun mediaFallbackLabel(mediaType: MediaType): String = MEDIA_FALLBACK_LABELS[mediaType] ?: DEFAULT_PINNED_SNIPPET

    private fun formatRelativeDate(
        millis: Long,
        is24Hour: Boolean,
        nowMillis: Long,
    ): String {
        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val msgCal = Calendar.getInstance().apply { timeInMillis = millis }
        val sameYear = nowCal.get(Calendar.YEAR) == msgCal.get(Calendar.YEAR)
        val dayDiff = nowCal.get(Calendar.DAY_OF_YEAR) - msgCal.get(Calendar.DAY_OF_YEAR)
        return when {
            sameYear && dayDiff == 0 -> "Today ${formatTimeOfDay(millis, is24Hour)}"
            sameYear && dayDiff == 1 -> "Yesterday"
            sameYear -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(millis))
            else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(millis))
        }
    }

    private val MEDIA_FALLBACK_LABELS =
        mapOf(
            MediaType.PHOTO to "Photo",
            MediaType.VIDEO to "Video",
            MediaType.VOICE to "Voice note",
            MediaType.AUDIO to "Audio",
            MediaType.DOCUMENT to "Document",
            MediaType.STICKER to "Sticker",
            MediaType.ANIMATION to "GIF",
            MediaType.POLL to "Poll",
            MediaType.LOCATION to "Location",
            MediaType.CONTACT to "Contact",
            MediaType.PAID_MEDIA to "Paid media",
            MediaType.INVOICE to "Invoice",
            MediaType.PAYMENT_RECEIPT to "Receipt",
            MediaType.PREMIUM_GIFT_CODE to "Gift code",
            MediaType.STAR_GIFT to "Star gift",
            MediaType.CHECKLIST to "Checklist",
            MediaType.NONE to DEFAULT_PINNED_SNIPPET,
        )

    private val MULTI_SPACE_REGEX = Regex("\\s+")
}
