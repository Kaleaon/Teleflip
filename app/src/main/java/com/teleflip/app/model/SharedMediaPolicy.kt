// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/*
 * Shared-media browser (parity queue B9, Dec 10 2026). Other
 * clients show a chat's photos, videos, files, links and voice
 * notes in one place ("Shared Media"); TeleFlip could only scroll
 * the conversation or text-search it. This policy holds the
 * category list (one per TDLib SearchMessagesFilter the manager
 * maps to), row wording, and paging/empty-state rules for the
 * D-pad list. Pure: no Android classes, plain-JUnit testable.
 */
object SharedMediaPolicy {
    /** One browsable category; [label] is the menu row wording. */
    enum class Category(
        val label: String,
        val emptyLabel: String,
    ) {
        PHOTOS("🖼️ Photos", "No photos in this chat yet"),
        VIDEOS("📹 Videos", "No videos in this chat yet"),
        GIFS("🎞️ GIFs", "No GIFs in this chat yet"),
        FILES("📄 Files", "No files in this chat yet"),
        LINKS("🔗 Links", "No links in this chat yet"),
        VOICE("🎤 Voice Notes", "No voice notes in this chat yet"),
        AUDIO("🎵 Audio", "No audio in this chat yet"),
    }

    /** One shared-media row, newest first within a page. */
    data class Item(
        val messageId: Long,
        val detail: String,
        val senderName: String,
        val dateLabel: String,
        val viewerMessage: MessageModel? = null,
    )

    /** One fetched page; [nextFromMessageId] 0 means no older page. */
    data class Page(
        val totalCount: Int,
        val items: List<Item>,
        val nextFromMessageId: Long,
    )

    /** Categories that launch MediaViewerDialog directly on selection. */
    fun opensInViewer(category: Category): Boolean = category == Category.PHOTOS || category == Category.VIDEOS || category == Category.GIFS

    /**
     * Builds the viewer playlist from loaded Shared Media items while
     * preserving their display order and excluding ineligible items
     * (view-once, expired, locked paid, unrevealed spoilers).
     * Returns null when [selectedMessageId] has no eligible viewer model.
     */
    fun buildViewerPlaylist(
        items: List<Item>,
        selectedMessageId: Long,
    ): ChatMediaPlaylistPolicy.Playlist? {
        val eligible =
            items.mapNotNull { item ->
                item.viewerMessage?.takeIf { ChatMediaPlaylistPolicy.isEligible(it) }
            }
        val selectedIndex = eligible.indexOfFirst { it.id == selectedMessageId }
        if (selectedIndex < 0) return null
        return ChatMediaPlaylistPolicy.Playlist(eligible, selectedIndex)
    }

    /** Rows fetched per SearchChatMessages call. */
    const val PAGE_SIZE: Int = 30

    private const val DETAIL_CAP: Int = 48

    /** Dialog title, with the server total when TDLib reports one. */
    fun title(
        category: Category,
        totalCount: Int,
    ): String =
        if (totalCount > 0) {
            "${category.label} ($totalCount)"
        } else {
            category.label
        }

    /** Two-line D-pad row: what it is, then who/when underneath. */
    fun rowLabel(item: Item): String {
        val detail = cap(item.detail.trim()).ifBlank { "Message" }
        val meta =
            listOf(item.senderName.trim(), item.dateLabel.trim())
                .filter { it.isNotEmpty() }
                .joinToString(" · ")
        return if (meta.isEmpty()) detail else "$detail\n   $meta"
    }

    /**
     * Whether an older page exists. TDLib's nextFromMessageId is
     * the authority (0 = exhausted); the total only guards against
     * offering "load more" when everything is already loaded.
     */
    fun hasMore(
        totalCount: Int,
        loadedCount: Int,
        nextFromMessageId: Long,
    ): Boolean {
        if (nextFromMessageId == 0L || loadedCount == 0) return false
        return totalCount <= 0 || loadedCount < totalCount
    }

    /** "Load more" row wording with loaded/total when known. */
    fun loadMoreLabel(
        loadedCount: Int,
        totalCount: Int,
    ): String =
        if (totalCount > loadedCount) {
            "⬇ Load more ($loadedCount of $totalCount shown)"
        } else {
            "⬇ Load more ($loadedCount shown)"
        }

    /** Append a fetched page, dropping ids already shown. */
    fun mergePage(
        existing: List<Item>,
        page: Page,
    ): List<Item> {
        val seen = existing.mapTo(mutableSetOf()) { it.messageId }
        return existing + page.items.filter { seen.add(it.messageId) }
    }

    /** "1:05" style duration for voice/video/audio rows. */
    fun durationLabel(seconds: Int): String {
        if (seconds <= 0) return ""
        return "%d:%02d".format(seconds / 60, seconds % 60)
    }

    /** Compact file size for document rows; empty when unknown. */
    fun sizeLabel(bytes: Long): String =
        when {
            bytes <= 0L -> ""
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
            else -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
        }

    private fun cap(text: String): String = if (text.length > DETAIL_CAP) text.take(DETAIL_CAP - 1).trimEnd() + "…" else text
}
