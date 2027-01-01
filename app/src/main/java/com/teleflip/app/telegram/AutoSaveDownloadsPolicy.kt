// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.storage.AutoSaveGalleryConfig
import com.teleflip.app.storage.AutoSaveMediaKind
import com.teleflip.app.storage.AutoSaveScope

/**
 * Joe, Dec 24 2026: with "Save to Downloads" on, the Download
 * folder held 19,000+ items and saves failed silently. The
 * auto-save copied EVERY completed TDLib file flat into
 * Downloads — chat avatars, thumbnails, custom emoji, wallpapers
 * — and swallowed copy failures (storage full) into a log line.
 *
 * Pure decisions for the fixed behaviour, unit-testable without
 * Android: only media attached to a loaded message auto-saves,
 * a full folder is detected before copying, a name collision
 * never silently skips or clobbers, and failure notices are
 * coalesced so a full card cannot toast on every file.
 */
object AutoSaveDownloadsPolicy {
    /** At most one auto-save failure notice per this window. */
    const val FAILURE_NOTICE_INTERVAL_MS = 6L * 60L * 60L * 1000L

    /** Collision probes stop here; past it the save fails loudly. */
    const val MAX_NAME_ATTEMPTS = 100

    /**
     * Only message media auto-saves. Avatars and other
     * non-message files (thumbnails, custom emoji, wallpapers,
     * story art) never land in Downloads on their own; explicit
     * Save to Device remains available for anything Joe picks.
     */
    fun shouldAutoSave(
        enabled: Boolean,
        isMessageMedia: Boolean,
        isAvatar: Boolean,
    ): Boolean = enabled && isMessageMedia && !isAvatar

    /**
     * Evaluates per-scope and per-chat gallery auto-save rules:
     * avatars, non-message files, and non-gallery media (documents,
     * voice notes, stickers, animations, link-preview thumbnails)
     * never auto-save; per-chat exceptions override the parent scope;
     * and videos larger than the effective max video size cap are skipped.
     */
    fun shouldAutoSave(
        config: AutoSaveGalleryConfig,
        chatId: Long,
        chatType: ChatType,
        mediaKind: AutoSaveMediaKind,
        fileBytes: Long,
        isMessageMedia: Boolean,
        isAvatar: Boolean,
    ): Boolean {
        if (!isMessageMedia || isAvatar) return false
        if (mediaKind == AutoSaveMediaKind.OTHER) return false
        val scope = AutoSaveScope.fromChatType(chatType)
        val rule = config.effectiveRuleFor(chatId, scope)
        return rule.allows(mediaKind, fileBytes)
    }

    /**
     * Classifies a message's referenced file into gallery photo, gallery video,
     * or non-gallery media (excluded from automatic gallery saving).
     */
    fun mediaKindFor(
        message: MessageModel,
        fileId: Int,
    ): AutoSaveMediaKind {
        if (message.mediaFileId == fileId) {
            return when (message.mediaType) {
                MediaType.PHOTO -> AutoSaveMediaKind.PHOTO
                MediaType.VIDEO -> AutoSaveMediaKind.VIDEO
                else -> AutoSaveMediaKind.OTHER
            }
        }
        val paidItem = message.paidMediaItems.firstOrNull { it.fileId == fileId }
        if (paidItem != null) {
            return if (paidItem.isVideo) AutoSaveMediaKind.VIDEO else AutoSaveMediaKind.PHOTO
        }
        return AutoSaveMediaKind.OTHER
    }

    /**
     * Whether [usableBytes] can hold a [sourceBytes] copy.
     * `File.usableSpace` reports 0 for a missing/unreadable
     * folder as well as a full one; both mean the copy cannot
     * land, so 0 is no room whenever the source has bytes.
     */
    fun hasRoomFor(
        usableBytes: Long,
        sourceBytes: Long,
    ): Boolean = sourceBytes <= 0L || usableBytes >= sourceBytes

    /**
     * Candidate destination name for collision [attempt]:
     * attempt 0 is the plain name, later attempts insert
     * " (n)" before the extension ("photo (1).jpg"). A leading
     * dot is not an extension separator (".nomedia" stays whole).
     */
    fun candidateName(
        fileName: String,
        attempt: Int,
    ): String {
        if (attempt <= 0) return fileName
        val dot = fileName.lastIndexOf('.')
        return if (dot > 0) {
            "${fileName.substring(0, dot)} ($attempt)${fileName.substring(dot)}"
        } else {
            "$fileName ($attempt)"
        }
    }

    /** Plain-language failure notice; never silent, never raw. */
    fun failureMessage(storageFull: Boolean): String =
        if (storageFull) {
            "Downloads storage is full — auto-save paused. Free space or turn off Save to Downloads."
        } else {
            "Could not save to Downloads. Check storage, then save again from the message."
        }

    /**
     * Coalesces failure notices: the first failure in a window
     * may notify, the rest stay quiet until the window passes.
     * A successful save resets the gate so the next failure
     * after recovery notifies again.
     */
    class FailureNoticeGate(
        private val intervalMs: Long = FAILURE_NOTICE_INTERVAL_MS,
    ) {
        private var lastNoticeMs: Long? = null

        @Synchronized
        fun tryAcquire(nowMs: Long): Boolean {
            val last = lastNoticeMs
            if (last != null && nowMs - last < intervalMs) return false
            lastNoticeMs = nowMs
            return true
        }

        @Synchronized
        fun reset() {
            lastNoticeMs = null
        }
    }
}
