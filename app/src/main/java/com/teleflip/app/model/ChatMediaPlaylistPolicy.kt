// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/**
 * Builds an ordered media viewer playlist from loaded chat messages
 * so users can step across albums and consecutive chat media without
 * leaving MediaViewerDialog. Pure: no Android classes, plain-JUnit testable.
 */
object ChatMediaPlaylistPolicy {
    data class Playlist(
        val items: List<MessageModel>,
        val initialIndex: Int,
    )

    /**
     * True when [msg] is eligible to appear in a continuous chat or
     * shared-media viewer playlist. Excludes view-once, expired, locked
     * paid media, and unrevealed spoilers so stepping never leaks them.
     */
    fun isEligible(
        msg: MessageModel,
        isSpoilerRevealed: (Long) -> Boolean = { false },
    ): Boolean {
        if (msg.isViewOnce || msg.isExpiredMedia) return false
        if (msg.mediaType == MediaType.PAID_MEDIA) return false
        if (isUnrevealedSpoiler(msg, isSpoilerRevealed)) return false
        return when (msg.mediaType) {
            MediaType.PHOTO, MediaType.VIDEO, MediaType.ANIMATION -> true
            MediaType.DOCUMENT -> {
                val kind = DocumentMediaPolicy.classify(msg.mediaMimeType, msg.mediaFilePath ?: msg.text)
                DocumentMediaPolicy.opensInApp(kind)
            }
            else -> false
        }
    }

    /**
     * Collects eligible loaded chat media in chronological order (by
     * TDLib message id, keeping contiguous [MessageModel.mediaAlbumId]
     * items together) and locates [target]. Returns an empty playlist
     * when [target] is not eligible or fewer than two items qualify.
     */
    fun build(
        messages: List<MessageModel>,
        target: MessageModel,
        isSpoilerRevealed: (Long) -> Boolean = { false },
    ): Playlist {
        if (!isEligible(target, isSpoilerRevealed)) {
            return Playlist(emptyList(), 0)
        }
        val byId = LinkedHashMap<Long, MessageModel>(messages.size + 1)
        for (msg in messages) {
            if (isEligible(msg, isSpoilerRevealed)) {
                byId[msg.id] = msg
            }
        }
        // Prefer the caller's target snapshot so freshly resolved paths stay intact.
        byId[target.id] = target
        val ordered = byId.values.sortedBy { it.id }
        if (ordered.size <= 1) {
            return Playlist(emptyList(), 0)
        }
        val index = ordered.indexOfFirst { it.id == target.id }.coerceAtLeast(0)
        return Playlist(ordered, index)
    }

    private fun isUnrevealedSpoiler(
        msg: MessageModel,
        isSpoilerRevealed: (Long) -> Boolean,
    ): Boolean {
        if (!msg.hasSpoiler) return false
        val spoilerCapable =
            msg.mediaType == MediaType.PHOTO ||
                msg.mediaType == MediaType.VIDEO ||
                msg.mediaType == MediaType.ANIMATION
        return spoilerCapable && !isSpoilerRevealed(msg.id)
    }
}
