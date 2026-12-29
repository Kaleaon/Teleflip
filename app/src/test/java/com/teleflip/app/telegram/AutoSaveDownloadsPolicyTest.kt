// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.PaidMediaItem
import com.teleflip.app.storage.AUTO_SAVE_CAP_15_MB
import com.teleflip.app.storage.AUTO_SAVE_CAP_5_MB
import com.teleflip.app.storage.AUTO_SAVE_MAX_VIDEO_BYTES
import com.teleflip.app.storage.AutoSaveGalleryConfig
import com.teleflip.app.storage.AutoSaveGalleryPolicy
import com.teleflip.app.storage.AutoSaveMediaKind
import com.teleflip.app.storage.AutoSaveScopeRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoSaveDownloadsPolicyTest {
    @Test
    fun onlyMessageMediaAutoSaves() {
        assertTrue(AutoSaveDownloadsPolicy.shouldAutoSave(enabled = true, isMessageMedia = true, isAvatar = false))
        // The 19,000-item flood: avatars and non-message files.
        assertFalse(AutoSaveDownloadsPolicy.shouldAutoSave(enabled = true, isMessageMedia = true, isAvatar = true))
        assertFalse(AutoSaveDownloadsPolicy.shouldAutoSave(enabled = true, isMessageMedia = false, isAvatar = false))
        assertFalse(AutoSaveDownloadsPolicy.shouldAutoSave(enabled = false, isMessageMedia = true, isAvatar = false))
    }

    @Test
    fun privatePhotosOnlySkipsPrivateVideosGroupAndChannelMedia() {
        val config =
            AutoSaveGalleryConfig(
                privateChats = AutoSaveScopeRule(autosavePhotos = true, autosaveVideos = false, maxVideoFileSize = AUTO_SAVE_CAP_15_MB),
                groups = AutoSaveScopeRule(autosavePhotos = false, autosaveVideos = false),
                channels = AutoSaveScopeRule(autosavePhotos = false, autosaveVideos = false),
            )

        assertTrue(
            AutoSaveDownloadsPolicy.shouldAutoSave(
                config = config,
                chatId = 101L,
                chatType = ChatType.DIRECT,
                mediaKind = AutoSaveMediaKind.PHOTO,
                fileBytes = 250_000L,
                isMessageMedia = true,
                isAvatar = false,
            ),
        )
        assertTrue(
            AutoSaveDownloadsPolicy.shouldAutoSave(
                config = config,
                chatId = 102L,
                chatType = ChatType.BOT,
                mediaKind = AutoSaveMediaKind.PHOTO,
                fileBytes = 250_000L,
                isMessageMedia = true,
                isAvatar = false,
            ),
        )
        assertFalse(
            AutoSaveDownloadsPolicy.shouldAutoSave(
                config = config,
                chatId = 101L,
                chatType = ChatType.DIRECT,
                mediaKind = AutoSaveMediaKind.VIDEO,
                fileBytes = 1_000_000L,
                isMessageMedia = true,
                isAvatar = false,
            ),
        )
        assertFalse(
            AutoSaveDownloadsPolicy.shouldAutoSave(
                config = config,
                chatId = 201L,
                chatType = ChatType.GROUP,
                mediaKind = AutoSaveMediaKind.PHOTO,
                fileBytes = 250_000L,
                isMessageMedia = true,
                isAvatar = false,
            ),
        )
        assertFalse(
            AutoSaveDownloadsPolicy.shouldAutoSave(
                config = config,
                chatId = 301L,
                chatType = ChatType.CHANNEL,
                mediaKind = AutoSaveMediaKind.PHOTO,
                fileBytes = 250_000L,
                isMessageMedia = true,
                isAvatar = false,
            ),
        )
    }

    @Test
    fun videoSizeCapBlocksVideosExceedingLimit() {
        val config =
            AutoSaveGalleryConfig(
                privateChats = AutoSaveScopeRule(autosavePhotos = true, autosaveVideos = true, maxVideoFileSize = AUTO_SAVE_CAP_5_MB),
            )

        assertTrue(
            AutoSaveDownloadsPolicy.shouldAutoSave(
                config = config,
                chatId = 10L,
                chatType = ChatType.DIRECT,
                mediaKind = AutoSaveMediaKind.VIDEO,
                fileBytes = AUTO_SAVE_CAP_5_MB,
                isMessageMedia = true,
                isAvatar = false,
            ),
        )
        assertFalse(
            AutoSaveDownloadsPolicy.shouldAutoSave(
                config = config,
                chatId = 10L,
                chatType = ChatType.DIRECT,
                mediaKind = AutoSaveMediaKind.VIDEO,
                fileBytes = AUTO_SAVE_CAP_5_MB + 1L,
                isMessageMedia = true,
                isAvatar = false,
            ),
        )
    }

    @Test
    fun perChatExceptionOverridesParentScopeInBothDirections() {
        val familyGroupId = -100123L
        val noisyPrivateChatId = 42L
        val config =
            AutoSaveGalleryConfig(
                privateChats = AutoSaveScopeRule(autosavePhotos = true, autosaveVideos = true, maxVideoFileSize = AUTO_SAVE_CAP_15_MB),
                groups = AutoSaveScopeRule(autosavePhotos = false, autosaveVideos = false),
                channels = AutoSaveScopeRule(autosavePhotos = false, autosaveVideos = false),
                exceptions =
                    mapOf(
                        familyGroupId to AutoSaveScopeRule(autosavePhotos = true, autosaveVideos = true, maxVideoFileSize = AUTO_SAVE_CAP_15_MB),
                        noisyPrivateChatId to AutoSaveScopeRule(autosavePhotos = false, autosaveVideos = false),
                    ),
            )

        // Family group allowed despite Groups scope being Off.
        assertTrue(
            AutoSaveDownloadsPolicy.shouldAutoSave(
                config = config,
                chatId = familyGroupId,
                chatType = ChatType.GROUP,
                mediaKind = AutoSaveMediaKind.PHOTO,
                fileBytes = 100_000L,
                isMessageMedia = true,
                isAvatar = false,
            ),
        )
        assertTrue(
            AutoSaveDownloadsPolicy.shouldAutoSave(
                config = config,
                chatId = familyGroupId,
                chatType = ChatType.GROUP,
                mediaKind = AutoSaveMediaKind.VIDEO,
                fileBytes = AUTO_SAVE_CAP_15_MB,
                isMessageMedia = true,
                isAvatar = false,
            ),
        )
        assertFalse(
            AutoSaveDownloadsPolicy.shouldAutoSave(
                config = config,
                chatId = familyGroupId,
                chatType = ChatType.GROUP,
                mediaKind = AutoSaveMediaKind.VIDEO,
                fileBytes = AUTO_SAVE_CAP_15_MB + 1L,
                isMessageMedia = true,
                isAvatar = false,
            ),
        )
        // Other group still blocked.
        assertFalse(
            AutoSaveDownloadsPolicy.shouldAutoSave(
                config = config,
                chatId = -100999L,
                chatType = ChatType.GROUP,
                mediaKind = AutoSaveMediaKind.PHOTO,
                fileBytes = 100_000L,
                isMessageMedia = true,
                isAvatar = false,
            ),
        )
        // Noisy private chat blocked despite Private Chats scope being On.
        assertFalse(
            AutoSaveDownloadsPolicy.shouldAutoSave(
                config = config,
                chatId = noisyPrivateChatId,
                chatType = ChatType.DIRECT,
                mediaKind = AutoSaveMediaKind.PHOTO,
                fileBytes = 100_000L,
                isMessageMedia = true,
                isAvatar = false,
            ),
        )
    }

    @Test
    fun avatarsAndNonGalleryMediaNeverAutoSaveEvenWhenAllScopesEnabled() {
        val allOn = AutoSaveGalleryPolicy.migrateLegacyEnabled(true)

        assertFalse(
            AutoSaveDownloadsPolicy.shouldAutoSave(
                config = allOn,
                chatId = 1L,
                chatType = ChatType.DIRECT,
                mediaKind = AutoSaveMediaKind.PHOTO,
                fileBytes = 10_000L,
                isMessageMedia = true,
                isAvatar = true,
            ),
        )
        assertFalse(
            AutoSaveDownloadsPolicy.shouldAutoSave(
                config = allOn,
                chatId = 1L,
                chatType = ChatType.DIRECT,
                mediaKind = AutoSaveMediaKind.OTHER,
                fileBytes = 10_000L,
                isMessageMedia = true,
                isAvatar = false,
            ),
        )
        assertTrue(
            AutoSaveDownloadsPolicy.shouldAutoSave(
                config = allOn,
                chatId = 1L,
                chatType = ChatType.CHANNEL,
                mediaKind = AutoSaveMediaKind.VIDEO,
                fileBytes = AUTO_SAVE_MAX_VIDEO_BYTES,
                isMessageMedia = true,
                isAvatar = false,
            ),
        )
    }

    @Test
    fun mediaKindForClassifiesGalleryAndNonGalleryMessages() {
        val base = MessageModel(id = 1L, chatId = 10L, senderName = "A", text = "", time = "10:00", isOutbound = false)
        assertEquals(
            AutoSaveMediaKind.PHOTO,
            AutoSaveDownloadsPolicy.mediaKindFor(base.copy(mediaType = MediaType.PHOTO, mediaFileId = 7), 7),
        )
        assertEquals(
            AutoSaveMediaKind.VIDEO,
            AutoSaveDownloadsPolicy.mediaKindFor(base.copy(mediaType = MediaType.VIDEO, mediaFileId = 8), 8),
        )
        assertEquals(
            AutoSaveMediaKind.OTHER,
            AutoSaveDownloadsPolicy.mediaKindFor(base.copy(mediaType = MediaType.DOCUMENT, mediaFileId = 9), 9),
        )
        assertEquals(
            AutoSaveMediaKind.OTHER,
            AutoSaveDownloadsPolicy.mediaKindFor(base.copy(mediaType = MediaType.VOICE, mediaFileId = 10), 10),
        )
        assertEquals(
            AutoSaveMediaKind.OTHER,
            AutoSaveDownloadsPolicy.mediaKindFor(base.copy(mediaType = MediaType.STICKER, mediaFileId = 11), 11),
        )
        val paidMsg =
            base.copy(
                mediaType = MediaType.PAID_MEDIA,
                paidMediaItems =
                    listOf(
                        PaidMediaItem(fileId = 20, isVideo = false),
                        PaidMediaItem(fileId = 21, isVideo = true),
                    ),
            )
        assertEquals(AutoSaveMediaKind.PHOTO, AutoSaveDownloadsPolicy.mediaKindFor(paidMsg, 20))
        assertEquals(AutoSaveMediaKind.VIDEO, AutoSaveDownloadsPolicy.mediaKindFor(paidMsg, 21))
    }

    @Test
    fun fullFolderHasNoRoom() {
        assertTrue(AutoSaveDownloadsPolicy.hasRoomFor(usableBytes = 100L, sourceBytes = 100L))
        assertFalse(AutoSaveDownloadsPolicy.hasRoomFor(usableBytes = 99L, sourceBytes = 100L))
        assertFalse(AutoSaveDownloadsPolicy.hasRoomFor(usableBytes = 0L, sourceBytes = 1L))
        assertTrue(AutoSaveDownloadsPolicy.hasRoomFor(usableBytes = 0L, sourceBytes = 0L))
    }

    @Test
    fun collisionNamesStepBeforeExtension() {
        assertEquals("photo.jpg", AutoSaveDownloadsPolicy.candidateName("photo.jpg", 0))
        assertEquals("photo (1).jpg", AutoSaveDownloadsPolicy.candidateName("photo.jpg", 1))
        assertEquals("archive.tar (2).gz", AutoSaveDownloadsPolicy.candidateName("archive.tar.gz", 2))
        assertEquals("README (1)", AutoSaveDownloadsPolicy.candidateName("README", 1))
        assertEquals(".nomedia (1)", AutoSaveDownloadsPolicy.candidateName(".nomedia", 1))
    }

    @Test
    fun failureNoticesCoalesceAndResetOnSuccess() {
        val gate = AutoSaveDownloadsPolicy.FailureNoticeGate(intervalMs = 1_000L)
        assertTrue(gate.tryAcquire(nowMs = 0L))
        assertFalse(gate.tryAcquire(nowMs = 500L))
        assertTrue(gate.tryAcquire(nowMs = 1_000L))
        gate.reset()
        assertTrue(gate.tryAcquire(nowMs = 1_100L))
    }

    @Test
    fun failureMessagesNameTheProblem() {
        assertTrue(AutoSaveDownloadsPolicy.failureMessage(storageFull = true).contains("full"))
        assertTrue(AutoSaveDownloadsPolicy.failureMessage(storageFull = false).contains("Downloads"))
    }
}
