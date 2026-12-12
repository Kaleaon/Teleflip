// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure search filter policy for unified global search, chat-scoped search,
 * and profile shared-media shortcuts. No Android framework dependencies so
 * every rule is plain-JUnit testable.
 */
object SearchFilterPolicy {
    enum class AttachmentFilter(
        val chipLabel: String,
        val menuLabel: String,
        val spokenLabel: String,
        val emptyNoun: String,
    ) {
        ALL("All", "All messages", "All messages", "messages"),
        MEDIA("Media", "🖼️ Photos & Videos", "Photos and videos", "photos or videos"),
        FILES("Files", "📄 Files", "Files", "files"),
        LINKS("Links", "🔗 Links", "Links", "links"),
        MUSIC("Music", "🎵 Music", "Music", "music"),
        VOICE("Voice", "🎤 Voice Notes", "Voice notes", "voice notes"),
    }

    enum class DatePreset(
        val label: String,
        val chipLabel: String,
        val daysBack: Int,
    ) {
        ANY("Any date", "Any", 0),
        TODAY("Today", "Today", 0),
        LAST_7_DAYS("Last 7 days", "7d", 7),
        LAST_30_DAYS("Last 30 days", "30d", 30),
        LAST_90_DAYS("Last 90 days", "90d", 90),
        LAST_YEAR("Last year", "1y", 365),
    }

    data class DateBounds(
        val minDateSec: Int = 0,
        val maxDateSec: Int = 0,
        val chipLabel: String = "Any",
        val spokenLabel: String = "Any date",
    ) {
        val isActive: Boolean
            get() = minDateSec > 0 || maxDateSec > 0
    }

    private const val SECONDS_PER_DAY = 86_400

    /**
     * Returns true when a search can be executed—either because the user typed
     * a non-blank keyword, or because at least one attachment, sender, or date
     * filter is active.
     */
    fun canExecuteSearch(
        query: String,
        attachmentFilter: AttachmentFilter = AttachmentFilter.ALL,
        senderUserId: Long? = null,
        minDateSec: Int = 0,
        maxDateSec: Int = 0,
    ): Boolean {
        return query.trim().isNotEmpty() ||
            attachmentFilter != AttachmentFilter.ALL ||
            senderUserId != null ||
            minDateSec > 0 ||
            maxDateSec > 0
    }

    fun dateBoundsForPreset(
        preset: DatePreset,
        nowMillis: Long,
        timeZone: TimeZone,
    ): DateBounds {
        if (preset == DatePreset.ANY) return DateBounds()
        val cal = Calendar.getInstance(timeZone)
        cal.timeInMillis = nowMillis
        if (preset.daysBack > 0) {
            cal.add(Calendar.DAY_OF_YEAR, -preset.daysBack)
        }
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val minSec = (cal.timeInMillis / 1000L).toInt()
        return DateBounds(
            minDateSec = minSec,
            maxDateSec = 0,
            chipLabel = preset.chipLabel,
            spokenLabel = preset.label,
        )
    }

    /**
     * Parses a YYYYMMDD calendar date into a single-day [minDateSec, maxDateSec]
     * window in [timeZone], or null if invalid/future.
     */
    fun singleDayBounds(
        input: String,
        nowMillis: Long,
        timeZone: TimeZone,
    ): DateBounds? {
        val startSec = JumpToDatePolicy.parseDateInput(input, nowMillis, timeZone) ?: return null
        val endSec = startSec + SECONDS_PER_DAY - 1
        val formatted = formatCalendarDate(startSec.toLong() * 1000L, timeZone)
        return DateBounds(
            minDateSec = startSec,
            maxDateSec = endSec,
            chipLabel = formatted,
            spokenLabel = "Date $formatted",
        )
    }

    fun formatCalendarDate(
        dateMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        if (dateMillis <= 0L) return ""
        val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        formatter.timeZone = timeZone
        return formatter.format(Date(dateMillis))
    }

    fun containsLink(text: String): Boolean {
        val lower = text.lowercase(Locale.US)
        return lower.contains("http://") ||
            lower.contains("https://") ||
            lower.contains("www.") ||
            lower.contains("t.me/")
    }

    fun matchesAttachmentFilter(
        msg: MessageModel,
        filter: AttachmentFilter,
    ): Boolean {
        return when (filter) {
            AttachmentFilter.ALL -> true
            AttachmentFilter.MEDIA -> msg.mediaType == MediaType.PHOTO || msg.mediaType == MediaType.VIDEO
            AttachmentFilter.FILES -> msg.mediaType == MediaType.DOCUMENT
            AttachmentFilter.LINKS ->
                msg.linkPreview != null ||
                    containsLink(msg.text) ||
                    containsLink(msg.mediaCaption)
            AttachmentFilter.MUSIC -> msg.mediaType == MediaType.AUDIO
            AttachmentFilter.VOICE -> msg.mediaType == MediaType.VOICE
        }
    }

    fun matchesOfflineMessage(
        msg: MessageModel,
        query: String,
        attachmentFilter: AttachmentFilter = AttachmentFilter.ALL,
        senderNameFilter: String? = null,
    ): Boolean {
        if (!matchesAttachmentFilter(msg, attachmentFilter)) return false
        val trimmedSender = senderNameFilter?.trim().orEmpty()
        if (trimmedSender.isNotEmpty() && !msg.senderName.equals(trimmedSender, ignoreCase = true)) {
            return false
        }
        val trimmedQuery = query.trim()
        if (trimmedQuery.isEmpty()) return true
        val lower = trimmedQuery.lowercase(Locale.US)
        return msg.text.lowercase(Locale.US).contains(lower) ||
            msg.mediaCaption.lowercase(Locale.US).contains(lower)
    }

    fun offlineAttachmentSummary(msg: MessageModel): String {
        return when (msg.mediaType) {
            MediaType.PHOTO -> "📷 Photo"
            MediaType.VIDEO -> withDuration("📹 Video", msg.durationSeconds)
            MediaType.DOCUMENT -> prefixedLabel("📄", msg.text.trim().ifBlank { "File" })
            MediaType.AUDIO -> withDuration(prefixedLabel("🎵", msg.text.trim().ifBlank { "Audio" }), msg.durationSeconds)
            MediaType.VOICE -> withDuration("🎤 Voice note", msg.durationSeconds)
            MediaType.ANIMATION -> "🎞️ GIF"
            else -> offlineLinkSummary(msg)
        }
    }

    fun buildFilterAnnouncement(
        attachmentFilter: AttachmentFilter,
        dateBounds: DateBounds,
        senderName: String?,
    ): String {
        val parts = mutableListOf<String>()
        parts.add("Filter: ${attachmentFilter.spokenLabel}")
        if (dateBounds.isActive) {
            parts.add(dateBounds.spokenLabel)
        }
        if (!senderName.isNullOrBlank()) {
            parts.add("Sender: $senderName")
        }
        return parts.joinToString(", ")
    }

    fun buildEmptyResultsMessage(
        query: String,
        attachmentFilter: AttachmentFilter,
        dateBounds: DateBounds,
        senderName: String?,
    ): String {
        val trimmed = query.trim()
        val noun = attachmentFilter.emptyNoun
        val extras = mutableListOf<String>()
        if (dateBounds.isActive) extras.add(dateBounds.spokenLabel)
        if (!senderName.isNullOrBlank()) extras.add("from $senderName")
        val suffix = if (extras.isEmpty()) "" else " (${extras.joinToString(", ")})"
        return if (trimmed.isNotEmpty()) {
            "No $noun found for \"$trimmed\"$suffix"
        } else {
            "No $noun found$suffix"
        }
    }
}

private fun withDuration(
    prefix: String,
    durationSeconds: Int,
): String {
    val dur = SharedMediaPolicy.durationLabel(durationSeconds)
    return if (dur.isEmpty()) prefix else "$prefix · $dur"
}

private fun prefixedLabel(
    icon: String,
    label: String,
): String = if (label.startsWith(icon)) label else "$icon $label"

private fun offlineLinkSummary(msg: MessageModel): String {
    val url = msg.linkPreview?.url?.takeIf { it.isNotBlank() }
    return when {
        url != null -> "🔗 $url"
        SearchFilterPolicy.containsLink(msg.text) || SearchFilterPolicy.containsLink(msg.mediaCaption) -> "🔗 Link"
        else -> ""
    }
}
