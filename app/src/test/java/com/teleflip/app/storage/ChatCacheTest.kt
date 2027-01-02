// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import com.teleflip.app.model.BotInfoStateLabel
import com.teleflip.app.model.BusinessAwayMessageLabel
import com.teleflip.app.model.BusinessGreetingLabel
import com.teleflip.app.model.BusinessInfoLabel
import com.teleflip.app.model.BusinessLocationLabel
import com.teleflip.app.model.BusinessOpeningHoursLabel
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatSecondaryMetadata
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageReactionSummary
import com.teleflip.app.model.MessageSecondaryMetadata
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.PollOption
import com.teleflip.app.model.RevenueStateLabel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class ChatCacheTest {
    private lateinit var root: File
    private lateinit var store: ChatCacheStore

    @Before
    fun setUp() {
        root = Files.createTempDirectory("chat-cache-test").toFile()
        store = ChatCacheStore(root)
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun sampleMessage(
        id: Long,
        chatId: Long,
    ): CachedMessage =
        CachedMessage(
            id = id,
            chatId = chatId,
            senderName = "Fox \"the fox\"",
            text = "line one\nline two ☃",
            time = "06:21",
            isOutbound = true,
            status = MessageStatus.READ,
            mediaType = MediaType.POLL,
            mediaCaption = "caption",
            mediaFileId = 77,
            durationSeconds = 47,
            stickerEmoji = "🦊",
            isPremiumSticker = false,
            replyToMessageId = 5L,
            replyToPreview = "quoted",
            isEdited = true,
            isPinned = true,
            reactions =
                listOf(
                    MessageReactionSummary("❤️", totalCount = 3, isChosen = true, recentSenderIds = listOf(10L, 20L)),
                    MessageReactionSummary("👍", totalCount = 1200, isChosen = false, recentSenderIds = listOf(30L)),
                ),
            canGetAddedReactions = true,
            forwardedFrom = "Some Channel",
            messageThreadId = 11L,
            selfDestructSeconds = 60,
            transcript = "voice transcript",
            starCount = 2L,
            isPaidMediaLocked = true,
            mediaMimeType = "image/jpeg",
            stickerFormat = "webp",
            hasBotButtons = true,
            mediaFilePath = "/tmp/photo-10.jpg",
            senderUserId = 4242L,
            secondaryMetadata =
                MessageSecondaryMetadata(
                    latitude = 40.6936,
                    longitude = -89.589,
                    pollQuestion = "Best snack?",
                    pollOptions =
                        listOf(
                            PollOption("Tacos", 2, 40, false, originalIndex = 1),
                            PollOption("Pizza", 3, 60, true, originalIndex = 0),
                        ),
                    pollIsAnonymous = false,
                    pollIsClosed = true,
                    pollTotalVoters = 5,
                    pollIsQuiz = true,
                    pollCorrectOptionIndex = 0,
                    pollExplanation = "Because pizza.",
                    pollAllowsMultipleAnswers = true,
                    pollCanAddOption = true,
                    pollDescription = "Pick one for Friday.",
                    pollMediaKind = "photo",
                    videoHasStickers = true,
                    liveHeadingDegrees = 45,
                    liveProximityRadiusMeters = 500,
                    invoiceNeedShippingAddress = true,
                    locationAccuracyMeters = 12.5,
                    videoStartTimestampSeconds = 83,
                    voiceNoteListened = true,
                    videoNoteViewed = true,
                    videoSupportsStreaming = true,
                    pollMembersOnly = true,
                    pollVoteRestriction = "country:US",
                    pollCountryCodes = "US,CA",
                ),
        )

    @Test
    fun chatRoundTripPreservesAllFields() {
        val chat = sampleChat(1L)
        assertEquals(chat, ChatCacheCodec.decodeChat(ChatCacheCodec.encodeChat(chat)))
    }

    @Test
    fun messageRoundTripPreservesAllFields() {
        val message = sampleMessage(10L, 1L)
        assertEquals(message, ChatCacheCodec.decodeMessage(ChatCacheCodec.encodeMessage(message)))
    }

    @Test
    fun decodeMessageSupportsLegacyStringListReactions() {
        val legacyLine =
            """{"id":42,"chatId":7,"senderName":"Alice","text":"Hi","time":"12:00",""" +
                """"isOutbound":false,"status":"READ","mediaType":"NONE",""" +
                """"reactions":["👍","❤️","custom_emoji_555"]}"""
        val decoded = ChatCacheCodec.decodeMessage(legacyLine)
        assertEquals(
            listOf(
                MessageReactionSummary("👍", totalCount = 1, isChosen = false, recentSenderIds = emptyList()),
                MessageReactionSummary("❤️", totalCount = 1, isChosen = false, recentSenderIds = emptyList()),
                MessageReactionSummary("custom_emoji_555", totalCount = 1, isChosen = false, recentSenderIds = emptyList()),
            ),
            decoded?.reactions,
        )
        assertEquals(false, decoded?.canGetAddedReactions)
    }

    @Test
    fun decodeChatReturnsNullOnMalformedInput() {
        assertNull(ChatCacheCodec.decodeChat("not json at all"))
        assertNull(ChatCacheCodec.decodeChat("{\"id\": 1, \"chatType\": \"NOPE\"}"))
        assertNull(ChatCacheCodec.decodeChat("{\"id\": 1,"))
        assertNull(ChatCacheCodec.decodeChat(""))
    }

    @Test
    fun decodeMessageReturnsNullOnMalformedInput() {
        assertNull(ChatCacheCodec.decodeMessage("not json at all"))
        assertNull(ChatCacheCodec.decodeMessage("{\"id\": 1, \"status\": \"NOPE\"}"))
        assertNull(ChatCacheCodec.decodeMessage("{\"id\": 1, \"mediaType\": \"NOPE\"}"))
        assertNull(ChatCacheCodec.decodeMessage(""))
    }

    @Test
    fun decodeIgnoresUnknownFieldsAndExplicitNulls() {
        val chat = ChatCacheCodec.decodeChat("{\"id\": 5, \"title\": null, \"futureField\": 123, \"chatType\": \"DIRECT\"}")
        assertEquals(5L, chat?.id)
        assertEquals("", chat?.title)
        assertEquals(ChatType.DIRECT, chat?.chatType)
    }

    @Test
    fun loadReturnsEmptyWhenNothingSaved() {
        assertEquals(emptyList<CachedChat>(), store.loadChats())
        assertEquals(emptyList<CachedMessage>(), store.loadMessages(1L))
    }

    @Test
    fun chatsAndMessagesPersistAcrossStoreInstances() {
        store.saveChats(listOf(sampleChat(1L), sampleChat(2L).copy(isPinned = false)))
        store.saveMessages(1L, listOf(sampleMessage(10L, 1L), sampleMessage(11L, 1L)))
        val reopened = ChatCacheStore(root)
        assertEquals(listOf(sampleChat(1L), sampleChat(2L).copy(isPinned = false)), reopened.loadChats())
        assertEquals(listOf(sampleMessage(10L, 1L), sampleMessage(11L, 1L)), reopened.loadMessages(1L))
    }

    @Test
    fun messagesAreIsolatedPerChat() {
        store.saveMessages(1L, listOf(sampleMessage(10L, 1L)))
        store.saveMessages(2L, listOf(sampleMessage(20L, 2L)))
        assertEquals(listOf(sampleMessage(10L, 1L)), store.loadMessages(1L))
        assertEquals(listOf(sampleMessage(20L, 2L)), store.loadMessages(2L))
    }

    @Test
    fun corruptLineIsSkippedAndGoodLinesStillLoad() {
        store.saveChats(listOf(sampleChat(1L)))
        val chatsFile = File(root, "chats.jsonl")
        val good = ChatCacheCodec.encodeChat(sampleChat(2L))
        chatsFile.writeText("{\"id\": broken\n$good\nnot json\n", Charsets.UTF_8)
        assertEquals(listOf(sampleChat(2L)), store.loadChats())
    }

    @Test
    fun modelRoundTripPreservesRenderFields() {
        val model =
            ChatModel(
                id = 1L,
                title = "Chat",
                lastMessage = "hi",
                time = "06:20",
                unreadCount = 2,
                chatType = ChatType.CHANNEL,
                avatarLetters = "CH",
                isPinned = true,
                avatarFileId = 9,
                isMuted = true,
                draftText = "d",
                pinnedMessageIds = listOf(4L),
                isArchived = true,
                folderName = "F",
                order = 55L,
                lastMessageDate = 100L,
                lastMessageId = 8L,
                isMarkedUnread = true,
                avatarPath = "/tmp/avatar-1.jpg",
                unreadMentionCount = 2,
                unreadReactionCount = 1,
                unreadPollVoteCount = 4,
                blockListState = 2,
                verificationWarningState = 1, restrictionState = 2,
                paidMessageStarCount = 25L,
                secondaryMetadata = sampleRoundTripSecondaryMetadata(),
            )
        assertEquals(model, CachedChat.fromModel(model).toModel())
    }

    @Test
    fun messageRoundTripPreservesRenderFields() {
        val message =
            MessageModel(
                id = 3L,
                chatId = 1L,
                senderName = "Sen",
                text = "hey cub",
                time = "06:21",
                isOutbound = false,
                status = MessageStatus.SENT,
                mediaType = MediaType.VOICE,
                mediaCaption = "",
                mediaFilePath = "/tmp/should-now-survive.ogg",
                mediaFileId = 12,
                durationSeconds = 30,
            )
        assertEquals(message, CachedMessage.fromModel(message).toModel())
    }

    @Test
    fun decodeWithoutPicturePathsDefaultsToNull() {
        // Cache lines written before the picture paths were persisted
        // (1.1.0 and earlier) decode with null paths, not "".
        val chat = ChatCacheCodec.decodeChat("{\"id\": 5, \"chatType\": \"DIRECT\"}")
        assertNull(chat?.avatarPath)
        val message = ChatCacheCodec.decodeMessage("{\"id\": 6, \"chatId\": 5, \"status\": \"SENT\", \"mediaType\": \"PHOTO\"}")
        assertTrue(message?.mediaFilePath == null && message?.liveHeadingDegrees == 0 && message?.liveProximityRadiusMeters == 0)
        assertTrue(message?.invoiceNeedShippingAddress == false)
    }

    @Test
    fun deleteChatRemovesOnlyThatChatsMessages() {
        store.saveMessages(1L, listOf(sampleMessage(10L, 1L)))
        store.saveMessages(2L, listOf(sampleMessage(20L, 2L)))
        assertTrue(store.deleteChat(1L))
        assertEquals(emptyList<CachedMessage>(), store.loadMessages(1L))
        assertEquals(listOf(sampleMessage(20L, 2L)), store.loadMessages(2L))
        assertFalse(store.deleteChat(1L))
    }

    @Test
    fun totalBytesCountsCacheAndEnforceLimitEvictsOldestUnpinnedFirst() {
        val chats = listOf(sampleChat(1L).copy(isPinned = false), sampleChat(2L).copy(isPinned = false), sampleChat(3L).copy(isPinned = true))
        store.saveChats(chats)
        store.saveMessages(1L, listOf(sampleMessage(10L, 1L)))
        store.saveMessages(2L, listOf(sampleMessage(20L, 2L)))
        store.saveMessages(3L, listOf(sampleMessage(30L, 3L)))
        // Oldest access first: chat 1, then chat 2; pinned chat 3 is newest anyway.
        File(root, "messages/1.jsonl").setLastModified(1_000L)
        File(root, "messages/2.jsonl").setLastModified(2_000L)
        File(root, "messages/3.jsonl").setLastModified(3_000L)
        // Write meta once first, then measure: the cap rewrite below
        // can only shrink meta (fewer digits than the default cap),
        // so the measured total stays valid for the eviction math.
        store.setMaxBytes(ChatCacheLimits.DEFAULT_MAX_BYTES)
        val total = store.totalBytes()
        assertTrue(total > 0L)
        val chat1Size = File(root, "messages/1.jsonl").length()
        store.setMaxBytes(total - chat1Size)
        val freed = store.enforceLimit()
        assertEquals(chat1Size, freed)
        assertEquals(emptyList<CachedMessage>(), store.loadMessages(1L))
        assertEquals(listOf(sampleMessage(20L, 2L)), store.loadMessages(2L))
        assertEquals(listOf(sampleMessage(30L, 3L)), store.loadMessages(3L))
        assertEquals(chats, store.loadChats())
        assertTrue(store.totalBytes() <= store.getMaxBytes())
    }

    @Test
    fun enforceLimitNeverEvictsPinnedChatsMessages() {
        store.saveChats(listOf(sampleChat(1L).copy(isPinned = true)))
        store.saveMessages(1L, listOf(sampleMessage(10L, 1L)))
        val smallTotal = store.totalBytes()
        // Stuff the only chat far over a cap set to the small size:
        // every message file belongs to a pinned chat, so nothing is
        // evictable and the store keeps everything.
        store.saveMessages(1L, (1..200).map { sampleMessage(it.toLong(), 1L) })
        assertTrue(store.totalBytes() > smallTotal)
        store.setMaxBytes(smallTotal)
        val freed = store.enforceLimit()
        assertEquals(0L, freed)
        assertEquals(200, store.loadMessages(1L).size)
    }

    @Test
    fun maxBytesPersistsAcrossInstances() {
        assertEquals(ChatCacheLimits.DEFAULT_MAX_BYTES, store.getMaxBytes())
        assertEquals(512L * 1024L * 1024L, store.setMaxBytes(512L * 1024L * 1024L))
        assertEquals(512L * 1024L * 1024L, ChatCacheStore(root).getMaxBytes())
        assertEquals(0L, store.setMaxBytes(-5L))
        assertEquals(0L, ChatCacheStore(root).getMaxBytes())
    }

    @Test
    fun limitsClampIntoSettingsBand() {
        assertEquals(ChatCacheLimits.MIN_MAX_BYTES, ChatCacheLimits.clamp(1L))
        assertEquals(ChatCacheLimits.MAX_MAX_BYTES, ChatCacheLimits.clamp(Long.MAX_VALUE))
        assertEquals(512L * 1024L * 1024L, ChatCacheLimits.clamp(512L * 1024L * 1024L))
    }

    @Test
    fun clearRemovesCacheButKeepsForeignEntries() {
        // B12 slice 3: the primary slot's root is the whole app
        // cache dir, so clear() must remove only the cache's own
        // entries — media files and other accounts' cache
        // subdirectories in the same root survive.
        store.saveChats(listOf(sampleChat(1L)))
        store.saveMessages(1L, listOf(sampleMessage(10L, 1L)))
        store.setMaxBytes(512L * 1024L * 1024L)
        val media = File(root, "voice_recordings/note.ogg")
        media.parentFile?.mkdirs()
        media.writeBytes(ByteArray(64))
        val otherAccount = File(root, "chatcache-acct2/chats.jsonl")
        otherAccount.parentFile?.mkdirs()
        otherAccount.writeText("{}\n")
        // Foreign bytes are not charged against this slot's cap:
        // the total is exactly the cache's own three entries.
        val ownBytes = File(root, "chats.jsonl").length() + File(root, "meta.json").length() + File(root, "messages/1.jsonl").length()
        assertTrue(ownBytes > 0L)
        assertEquals(ownBytes, store.totalBytes())
        store.clear()
        assertTrue(root.exists())
        assertTrue(media.isFile)
        assertTrue(otherAccount.isFile)
        assertEquals(0L, store.totalBytes())
        assertEquals(emptyList<CachedChat>(), store.loadChats())
        assertEquals(emptyList<CachedMessage>(), store.loadMessages(1L))
    }

    @Test
    fun loadMessagesTailReturnsLastLimitWhenFileLargerThanLimit() {
        val messages = (1..25).map { sampleMessage(it.toLong(), 1L) }
        store.saveMessages(1L, messages)

        assertEquals((16L..25L).toList(), store.loadMessagesTail(1L, 10).map { it.id })
        assertEquals(messages.takeLast(10), store.loadMessagesTail(1L, 10))
    }

    @Test
    fun loadMessagesTailHandlesEqualAndSmallerFiles() {
        val messages = (1..5).map { sampleMessage(it.toLong(), 1L) }
        store.saveMessages(1L, messages)

        assertEquals(messages, store.loadMessagesTail(1L, 5))
        assertEquals(messages, store.loadMessagesTail(1L, 10))
    }

    @Test
    fun loadMessagesTailReturnsEmptyForNonPositiveLimitOrMissingFile() {
        store.saveMessages(1L, (1..5).map { sampleMessage(it.toLong(), 1L) })

        assertEquals(emptyList<CachedMessage>(), store.loadMessagesTail(1L, 0))
        assertEquals(emptyList<CachedMessage>(), store.loadMessagesTail(1L, -3))
        assertEquals(emptyList<CachedMessage>(), store.loadMessagesTail(999L, 5))
    }

    @Test
    fun loadMessagesTailSkipsBlankAndCorruptLines() {
        val file = File(root, "messages/7.jsonl")
        file.parentFile?.mkdirs()
        val m3 = sampleMessage(3L, 7L)
        val m4 = sampleMessage(4L, 7L)
        val content =
            listOf(
                ChatCacheCodec.encodeMessage(sampleMessage(1L, 7L)),
                "",
                "   ",
                ChatCacheCodec.encodeMessage(sampleMessage(2L, 7L)),
                "{corrupt json",
                "",
                ChatCacheCodec.encodeMessage(m3),
                "not json at all",
                ChatCacheCodec.encodeMessage(m4),
                "",
            ).joinToString("\n", postfix = "\n")
        file.writeText(content, Charsets.UTF_8)

        // Blank lines are ignored before buffering, while corrupt lines in the tail are skipped without throwing.
        assertEquals(listOf(m3, m4), store.loadMessagesTail(7L, 3))
    }

    @Test
    fun sequenceSaveOverloadsRoundTripChatsAndMessages() {
        val chats = listOf(sampleChat(1L), sampleChat(2L).copy(isPinned = false))
        val messages = (1..10).map { sampleMessage(it.toLong(), 1L) }

        store.saveChats(chats.asSequence())
        store.saveMessages(1L, messages.asSequence())

        assertEquals(chats, store.loadChats())
        assertEquals(messages, store.loadMessages(1L))
    }

    @Test
    fun writeAtomicallyCleansUpTempFileOnWriteError() {
        val originalChats = listOf(sampleChat(1L))
        store.saveChats(originalChats)

        val failingIoSequence =
            sequence {
                yield(sampleChat(2L))
                throw IOException("disk full")
            }
        try {
            store.saveChats(failingIoSequence)
            fail("Expected IOException")
        } catch (_: IOException) {
            // expected
        }
        assertFalse(File(root, "chats.jsonl.tmp").exists())
        assertEquals(originalChats, store.loadChats())

        val originalMessages = listOf(sampleMessage(10L, 1L))
        store.saveMessages(1L, originalMessages)
        val failingOomSequence =
            sequence {
                yield(sampleMessage(20L, 1L))
                throw OutOfMemoryError("simulated OOM")
            }
        try {
            store.saveMessages(1L, failingOomSequence)
            fail("Expected OutOfMemoryError")
        } catch (_: OutOfMemoryError) {
            // expected
        }
        assertFalse(File(root, "messages/1.jsonl.tmp").exists())
        assertEquals(originalMessages, store.loadMessages(1L))
    }

    @Test
    fun replaceSnapshotFileSwapsWhenRenameOverExistingFails() {
        // SD-card filesystems can refuse renameTo over an existing
        // file (issues #485/#486/#671): model that and expect the
        // backup swap to land the new snapshot anyway.
        val target = File(root, "chats.jsonl")
        target.writeText("old", Charsets.UTF_8)
        val tmp = File(root, "chats.jsonl.tmp")
        tmp.writeText("new", Charsets.UTF_8)
        val sdRename: (File, File) -> Boolean = { from, to ->
            if (to.exists()) false else from.renameTo(to)
        }

        assertTrue(ChatCacheStore.replaceSnapshotFile(tmp, target, sdRename))
        assertEquals("new", target.readText(Charsets.UTF_8))
        assertFalse(tmp.exists())
        assertFalse(File(root, "chats.jsonl.bak").exists())
    }

    @Test
    fun replaceSnapshotFileRestoresOldSnapshotWhenSwapFails() {
        val target = File(root, "chats.jsonl")
        target.writeText("old", Charsets.UTF_8)
        val tmp = File(root, "chats.jsonl.tmp")
        tmp.writeText("new", Charsets.UTF_8)
        // Only the backup move and its restore succeed; the new
        // snapshot never moves in.
        val stuckRename: (File, File) -> Boolean = { from, to ->
            if (from == tmp) false else from.renameTo(to)
        }

        assertFalse(ChatCacheStore.replaceSnapshotFile(tmp, target, stuckRename))
        assertEquals("old", target.readText(Charsets.UTF_8))
        assertFalse(File(root, "chats.jsonl.bak").exists())
    }

    @Test
    fun replaceSnapshotFileRecoversStaleBackupBeforeSwapping() {
        // Crash mid-swap left only the .bak: the next write must not
        // lose that last good snapshot if its own swap then fails.
        val backup = File(root, "chats.jsonl.bak")
        backup.writeText("old", Charsets.UTF_8)
        val target = File(root, "chats.jsonl")
        val tmp = File(root, "chats.jsonl.tmp")
        tmp.writeText("new", Charsets.UTF_8)
        val sdRename: (File, File) -> Boolean = { from, to ->
            if (to.exists()) false else from.renameTo(to)
        }

        assertTrue(ChatCacheStore.replaceSnapshotFile(tmp, target, sdRename))
        assertEquals("new", target.readText(Charsets.UTF_8))
        assertFalse(backup.exists())
    }

    @Test
    fun enforceLimitProtectsPinnedChatsDespiteCorruptChatsLines() {
        val unpinned = sampleChat(1L).copy(isPinned = false)
        val pinned = sampleChat(2L).copy(isPinned = true)
        File(root, "chats.jsonl").writeText(
            listOf(
                "{corrupt line",
                "",
                ChatCacheCodec.encodeChat(unpinned),
                "not-json",
                ChatCacheCodec.encodeChat(pinned),
            ).joinToString("\n", postfix = "\n"),
            Charsets.UTF_8,
        )
        store.saveMessages(1L, listOf(sampleMessage(10L, 1L)))
        store.saveMessages(2L, listOf(sampleMessage(20L, 2L)))
        File(root, "messages/1.jsonl").setLastModified(2_000L)
        File(root, "messages/2.jsonl").setLastModified(1_000L)

        store.setMaxBytes(0L)
        val freed = store.enforceLimit()

        assertTrue(freed > 0L)
        assertEquals(emptyList<CachedMessage>(), store.loadMessages(1L))
        assertEquals(listOf(sampleMessage(20L, 2L)), store.loadMessages(2L))
    }

    @Test
    fun hasSpoilerRoundTripsThroughCodecAndModelAndDefaultsFalseForLegacyJson() {
        val spoilerModel =
            MessageModel(
                id = 501L,
                chatId = 1L,
                senderName = "Alice",
                text = "",
                time = "12:00",
                isOutbound = false,
                mediaType = MediaType.PHOTO,
                mediaFilePath = "/tmp/spoiler.jpg",
                hasSpoiler = true,
            )
        val encoded = ChatCacheCodec.encodeMessage(CachedMessage.fromModel(spoilerModel))
        val decoded = ChatCacheCodec.decodeMessage(encoded)
        assertTrue(decoded?.hasSpoiler == true)
        assertTrue(decoded?.toModel()?.hasSpoiler == true)

        val legacyJson = """{"id":502,"chatId":1,"senderName":"Bob","text":"","time":"12:01","isOutbound":false,"status":"READ","mediaType":"PHOTO"}"""
        val decodedLegacy = ChatCacheCodec.decodeMessage(legacyJson)
        assertFalse(decodedLegacy?.hasSpoiler ?: true)
        assertFalse(decodedLegacy?.toModel()?.hasSpoiler ?: true)
    }

    @Test
    fun encodeChatOmitsDefaultMetadataMarkersAndRoundTrips() {
        val defaultChat = defaultCachedChat(77L)
        val encodedDefault = ChatCacheCodec.encodeChat(defaultChat)
        val encodedPopulated = ChatCacheCodec.encodeChat(sampleChat(77L))
        assertEquals(defaultChat, ChatCacheCodec.decodeChat(encodedDefault))
        assertEquals(sampleChat(77L), ChatCacheCodec.decodeChat(encodedPopulated))
        listOf(
            "unreadMentionCount",
            "hasScheduledMessages",
            "hasProtectedContent",
            "viewAsTopics",
            "isTranslatable",
            "blockListState",
            "videoChatState", "videoChatHasDefaultParticipant",
            "isReadOnlyGroup", "basicGroupCreatedByYou", "botVerificationDescription", "businessStartPageTitle", "businessStartPageMessage",
            "businessAwayOfflineOnly", "businessAwayScheduleCode", "businessGreetingInactivityDays", "businessLocationDetailCode",
            "businessOpeningHoursIntervalCount", "businessOpeningHoursDaysCovered", "businessAwayRecipientsCode", "businessGreetingRecipientsCode",
            "businessGreetingNamedChats", "businessAwayNamedChats", "businessAwayCustomWindowDays", "businessOpeningHoursWeeklyQuarterHours",
            "businessOpeningHoursTimeZoneId",
            "paidMessageStarCount",
            "incomingPaidMessageStarCount",
            "joinByRequest",
            "joinToSendMessages",
            "hasLocation", "showsGiftButton",
            "isDirectMessagesGroup",
            "isBroadcastGroup",
            "hasDirectMessagesGroup",
            "hasForumTabs",
            "isAdministeredDirectMessagesGroup",
            "signMessages",
            "boostLevel", "userRatingLevel", "botReadsAllGroupMessages", "botCanJoinGroups", "botNeedsLocation", "botConnectsToBusiness", "botCanManageBots",
            "memberCount", "botHasTopics", "botAllowsTopicCreation", "botIsGuard", "botSupportsGuestQueries", "botCanJoinAttachmentMenu", "botHasTopicSidebar",
            "supergroupCreatedDate", "botActiveUserCount", "botInlinePlaceholder", "botPrivacyPolicyUrl", "botHasManager", "ratingAtMaximumLevel",
            "myRoleState", "myMemberUntilDate", "pendingRatingLevel", "pendingRatingDate", "ratingProgressPercent", "hasUserNote", "botHasMediaPreviews",
            "botCanManageEmojiStatus", "basicGroupState", "botHasAffiliateProgram", "botCanVerifyAccounts", "botCanSetVerificationDescription",
            "botGroupAdminRights", "botChannelAdminRights", "botCanEdit",
            "botShortDescription", "botCommandCount", "botDescription", "botHasDescriptionPhoto", "botHasDescriptionAnimation", "isTagEditableGroup",
            "secretChatState", "secretChatOrigin", "secretChatLayer", "hasCustomEmojiStickerSet", "mentionAlertsOff", "pinnedAlertsOff",
            "storiesMuted", "previewHidden", "botRevenueStatistics", "botHasWebAppColors", "hasAnimatedChatPhoto", "photoByYou", "businessBotPaused",
            "textCompositionFixText", "businessBotCannotReply", "textCompositionAddEmojis", "aiTranslateLanguage", "aiStyleName",
            "storyPosterHidden", "hasCustomStorySound", "hasCustomSound", "muteUntilEpochSeconds", "birthdateCode", "hasRevenueBalance", "hasRevenueTotal",
            "hasHiddenMembers", "canToggleAggressiveAntiSpam", "canGetStatistics", "canGetRevenueStatistics", "canGetStarRevenueStatistics",
            "hasAggressiveAntiSpamEnabled", "canEnablePaidReaction", "canEnablePaidMessages", "historyVisibleToNewMembers", "hasGroupStickerSet",
            "hasTonWalletCard", "hasBusinessInfo", "hasBusinessStartPage", "hasBusinessStartPageSticker", "hasBusinessOpeningHours",
            "hasPublicPhoto", "hasPersonalPhoto",
            "usesUnofficialApp", "setChatBackground", "hasPersonalChat", "hasSharedTheme", "botVerified", "sponsoredMessagesEnabled", "hasBusinessLocation",
            "groupInCommonCount", "mainProfileTabState", "hasProfileAccentColor", "voiceNotesRestricted", "privateForwards", "privateCalls",
            "hasPinnedStories", "phonePrivacyException", "cannotBeCalled", "memberListUnavailable", "cannotBeReported",
            "hasPrimaryInviteLink", "hasPaidInviteLink", "inviteLinkExpirationDate", "inviteLinkExpiredMemberCount", "noVideoCalls",
            "giftCount", "myBoostCount", "wasUpgradedFromBasicGroup", "canHideMembers", "canSetLocation", "canSetStickerSet", "hasProfileAudio",
            "hasAvailableRevenue", "hasPostedToProfileStories", "unrestrictBoostCount", "restrictedCount", "bannedCount", "administratorCount", "canSendGift",
            "publicUsername", "hasCollectibleUsername", "hasDisabledUsername", "hasSecondaryUsername", "hasBotVerificationIcon", "userLanguageCode",
            "hasPaidMediaAllowed", "hasGuardBot", "isInCommunity", "hasBusinessGreetingMessage", "hasBusinessAwayMessage", "acceptedGiftTypeMask",
            "emojiStatusExpirationDate", "isHiddenInCommunity", "communityHistoryHidden", "communityAddChatRequestCount", "revenueWithdrawalEnabled",
        ).forEach { key -> assertFalse("Expected default $key omitted", encodedDefault.contains(key)) }
        assertTrue(encodedDefault.length * 3 < encodedPopulated.length)
        val streamed = StringBuilder()
        ChatCacheCodec.encodeChatTo(sampleChat(77L), streamed)
        assertEquals(encodedPopulated, streamed.toString())
    }

    @Test
    fun unavailableSelectedCacheDoesNotReplaceExistingSnapshot() {
        store.saveMessages(10L, listOf(sampleMessage(1L, 10L)))
        val blocked = ChatCacheStore(root) { false }
        val error = runCatching { blocked.saveMessages(10L, listOf(sampleMessage(2L, 10L))) }.exceptionOrNull()
        assertTrue(error is IOException)
        assertEquals(listOf(1L), store.loadMessages(10L).map { it.id })
    }
}

class ChatCachePinnedIdsTest {
    private lateinit var root: File
    private lateinit var store: ChatCacheStore

    @Before
    fun setUp() {
        root = Files.createTempDirectory("chat-cache-pinned-test").toFile()
        store = ChatCacheStore(root)
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun decodePinnedChatIdHandlesNegativeIdsStringsEscapesAndInvalidChatType() {
        val supergroupId = -1001234567890L
        val pinnedChat = sampleChat(supergroupId).copy(isPinned = true)
        val unpinnedSpoof =
            sampleChat(supergroupId).copy(
                isPinned = false,
                title = "Fake \"isPinned\":true title",
                lastMessage = "{\"isPinned\":true,\"id\":$supergroupId}",
            )
        assertEquals(supergroupId, ChatCacheCodec.decodePinnedChatId(ChatCacheCodec.encodeChat(pinnedChat)))
        assertNull(ChatCacheCodec.decodePinnedChatId(ChatCacheCodec.encodeChat(unpinnedSpoof)))
        assertEquals(Long.MIN_VALUE, ChatCacheCodec.decodePinnedChatId("""{"id":${Long.MIN_VALUE},"isPinned":true}"""))
        assertEquals(0L, ChatCacheCodec.decodePinnedChatId("""{"isPinned":true}"""))
        assertEquals(42L, ChatCacheCodec.decodePinnedChatId("""{"\u0069d":42,"isPinned":true,"chatType":null}"""))
        assertEquals(-99L, ChatCacheCodec.decodePinnedChatId("""{"id":7,"isPinned":false,"isPinned":true,"id":-99}"""))
        assertNull(ChatCacheCodec.decodePinnedChatId("""{"id":7,"isPinned":true,"isPinned":false}"""))
        assertNull(ChatCacheCodec.decodePinnedChatId("""{"id":7,"extra":{"isPinned":true},"items":[{"isPinned":true}]}"""))
        assertNull(ChatCacheCodec.decodePinnedChatId("""{"id":1,"isPinned":true,"chatType":"NOPE"}"""))
        assertNull(ChatCacheCodec.decodePinnedChatId("""{"id":1,"isPinned":true"""))
        assertNull(ChatCacheCodec.decodePinnedChatId("""{"id":1,"isPinned":true,"title":"\u12"}"""))
        assertNull(ChatCacheCodec.decodePinnedChatId("not json"))
        assertNull(ChatCacheCodec.decodePinnedChatId("{}"))
        assertNull(ChatCacheCodec.decodePinnedChatId(""))
    }

    @Test
    fun failedAtomicSavePreservesCachedPinnedIds() {
        store.saveChats(listOf(sampleChat(1L).copy(isPinned = false), sampleChat(2L).copy(isPinned = true)))
        store.saveMessages(1L, listOf(minimalMessage(10L, 1L)))
        store.saveMessages(2L, listOf(minimalMessage(20L, 2L)))

        val failingIo =
            sequence {
                yield(sampleChat(1L).copy(isPinned = true))
                yield(sampleChat(2L).copy(isPinned = false))
                throw IOException("disk full")
            }
        assertTrue(runCatching { store.saveChats(failingIo) }.exceptionOrNull() is IOException)

        val failingOom =
            sequence {
                yield(sampleChat(1L).copy(isPinned = true))
                throw OutOfMemoryError("simulated OOM")
            }
        assertTrue(runCatching { store.saveChats(failingOom) }.exceptionOrNull() is OutOfMemoryError)

        store.setMaxBytes(0L)
        assertTrue(store.enforceLimit() > 0L)
        assertEquals(emptyList<CachedMessage>(), store.loadMessages(1L))
        assertEquals(listOf(minimalMessage(20L, 2L)), store.loadMessages(2L))
    }

    @Test
    fun enforceLimitRefreshesPinnedIdsOnExternalOverwriteAndDeletion() {
        store.saveChats(listOf(sampleChat(1L).copy(isPinned = true), sampleChat(2L).copy(isPinned = false)))
        store.saveMessages(1L, listOf(minimalMessage(10L, 1L)))
        store.saveMessages(2L, listOf(minimalMessage(20L, 2L)))

        val chatsFile = File(root, "chats.jsonl")
        val updated =
            listOf(
                ChatCacheCodec.encodeChat(sampleChat(1L).copy(isPinned = false, title = "Unpinned externally")),
                ChatCacheCodec.encodeChat(sampleChat(2L).copy(isPinned = true, title = "Pinned externally")),
            ).joinToString("\n", postfix = "\n")
        chatsFile.writeText(updated, Charsets.UTF_8)
        chatsFile.setLastModified(System.currentTimeMillis() + 5_000L)

        store.setMaxBytes(0L)
        assertTrue(store.enforceLimit() > 0L)
        assertEquals(emptyList<CachedMessage>(), store.loadMessages(1L))
        assertEquals(listOf(minimalMessage(20L, 2L)), store.loadMessages(2L))

        assertTrue(chatsFile.delete())
        assertTrue(store.enforceLimit() > 0L)
        assertEquals(emptyList<CachedMessage>(), store.loadMessages(2L))
    }

    @Test
    fun enforceLimitColdStartScansNegativePinnedIdsAndSkipsInvalidLines() {
        val pinnedId = -1009876543210L
        val spoofId = -1001111111111L
        val invalidTypeId = 3L
        File(root, "chats.jsonl").writeText(
            listOf(
                "{corrupt",
                ChatCacheCodec.encodeChat(sampleChat(pinnedId).copy(isPinned = true)),
                ChatCacheCodec.encodeChat(sampleChat(spoofId).copy(isPinned = false, title = "\"isPinned\":true")),
                """{"id":$invalidTypeId,"isPinned":true,"chatType":"INVALID"}""",
            ).joinToString("\n", postfix = "\n"),
            Charsets.UTF_8,
        )
        val coldStore = ChatCacheStore(root)
        coldStore.saveMessages(pinnedId, listOf(minimalMessage(1L, pinnedId)))
        coldStore.saveMessages(spoofId, listOf(minimalMessage(2L, spoofId)))
        coldStore.saveMessages(invalidTypeId, listOf(minimalMessage(3L, invalidTypeId)))
        coldStore.setMaxBytes(0L)

        assertTrue(coldStore.enforceLimit() > 0L)
        assertEquals(listOf(minimalMessage(1L, pinnedId)), coldStore.loadMessages(pinnedId))
        assertEquals(emptyList<CachedMessage>(), coldStore.loadMessages(spoofId))
        assertEquals(emptyList<CachedMessage>(), coldStore.loadMessages(invalidTypeId))
    }

    @Test
    fun benchmarkPinnedScanReducesLatencyAndAllocationsOn500Chats() {
        val chats =
            (1..500).map { i ->
                val id = if (i % 2 == 0) -1000000000L - i else i.toLong()
                sampleChat(id).copy(isPinned = i % 10 == 0)
            }
        store.saveChats(chats)
        store.saveMessages(1L, listOf(minimalMessage(10L, 1L)))
        store.setMaxBytes(0L)
        val chatsFile = File(root, "chats.jsonl")
        val lines = chatsFile.readLines(Charsets.UTF_8)
        val expectedPinned = chats.filter { it.isPinned }.map { it.id }.toSet()

        val fullResult = measureScan(lines) { line -> ChatCacheCodec.decodeChat(line)?.takeIf { it.isPinned }?.id }
        val fastResult = measureScan(lines) { line -> ChatCacheCodec.decodePinnedChatId(line) }
        val warmStartNs = System.nanoTime()
        store.enforceLimit()
        val warmElapsedUs = (System.nanoTime() - warmStartNs) / 1_000L

        assertEquals(expectedPinned, fullResult.pinnedIds)
        assertEquals(expectedPinned, fastResult.pinnedIds)
        if (fullResult.allocatedBytes > 0L) {
            assertTrue(
                "Expected fast scan (${fastResult.allocatedBytes}B) to allocate far less than full decode (${fullResult.allocatedBytes}B)",
                fastResult.allocatedBytes * 5 < fullResult.allocatedBytes,
            )
        }
        println(
            "ChatCache benchmark (500 chats): fullDecode=${fullResult.elapsedUs}us/${fullResult.allocatedBytes}B, " +
                "fastScan=${fastResult.elapsedUs}us/${fastResult.allocatedBytes}B, warmEnforceLimit=${warmElapsedUs}us",
        )
    }
}

private fun minimalMessage(
    id: Long,
    chatId: Long,
): CachedMessage =
    CachedMessage.fromModel(
        MessageModel(
            id = id,
            chatId = chatId,
            senderName = "Alice",
            text = "hi",
            time = "12:00",
            isOutbound = false,
        ),
    )

private data class ScanMeasurement(
    val pinnedIds: Set<Long>,
    val elapsedUs: Long,
    val allocatedBytes: Long,
)

private fun measureScan(
    lines: List<String>,
    extractor: (String) -> Long?,
): ScanMeasurement {
    // Warm up JIT before measuring.
    repeat(3) { lines.mapNotNull(extractor).toSet() }
    val allocatedBytesFn = threadAllocatedBytesReader()
    val beforeBytes = allocatedBytesFn()
    val startNs = System.nanoTime()
    var result: Set<Long> = emptySet()
    repeat(5) {
        result = lines.mapNotNull(extractor).toSet()
    }
    val elapsedUs = (System.nanoTime() - startNs) / 5_000L
    val allocatedBytes = (allocatedBytesFn() - beforeBytes) / 5L
    return ScanMeasurement(result, elapsedUs, allocatedBytes)
}

private fun threadAllocatedBytesReader(): () -> Long =
    runCatching {
        val factoryClass = Class.forName("java.lang.management.ManagementFactory")
        val mxBeanInterface = Class.forName("com.sun.management.ThreadMXBean")
        val bean = factoryClass.getMethod("getThreadMXBean").invoke(null)
        val method = mxBeanInterface.getMethod("getThreadAllocatedBytes", Long::class.javaPrimitiveType)

        @Suppress("DEPRECATION")
        val tid = Thread.currentThread().id
        val reader: () -> Long = { (method.invoke(bean, tid) as? Long) ?: 0L }
        reader
    }.getOrElse {
        { 0L }
    }

private fun defaultCachedChat(id: Long): CachedChat =
    CachedChat(
        id = id,
        title = "Alice",
        lastMessage = "Hey",
        time = "12:00",
        unreadCount = 0,
        chatType = ChatType.DIRECT,
        avatarLetters = "A",
        isPinned = false,
        avatarFileId = 0,
        isMuted = false,
        draftText = "",
        pinnedMessageIds = emptyList(),
        isArchived = false,
        folderName = "",
        order = 0L,
        lastMessageDate = 0L,
        lastMessageId = 0L,
        isMarkedUnread = false,
    )

private fun sampleChat(id: Long): CachedChat = sampleChatBase(id).withSampleChatPermissions().withSampleChatProfile()

private fun sampleChatBase(id: Long): CachedChat =
    CachedChat(
        id = id,
        title = "Family \"Group\" \n Chat ☃",
        lastMessage = "hello \"world\" \\ backslash\ttab",
        time = "06:20",
        unreadCount = 3,
        chatType = ChatType.GROUP,
        avatarLetters = "FG",
        isPinned = true,
        avatarFileId = 42,
        isMuted = true,
        draftText = "draft…",
        pinnedMessageIds = listOf(7L, 9L),
        isArchived = false,
        folderName = "Work",
        order = 123456789L,
        lastMessageDate = 1_700_000_000L,
        lastMessageId = 99L,
        isMarkedUnread = true,
        avatarPath = "/tmp/avatar-1.jpg",
        unreadMentionCount = 2,
        unreadReactionCount = 1,
        unreadPollVoteCount = 4,
        blockListState = 1,
        secondaryMetadata =
            ChatSecondaryMetadata(
                businessInfoState =
                    BusinessInfoLabel.stateOf(
                        hasBusinessInfo = true,
                        hasBusinessStartPage = true,
                        hasStartPageSticker = true,
                    ),
                businessOpeningHoursState =
                    BusinessOpeningHoursLabel.stateOf(
                        hasBusinessOpeningHours = true,
                        intervalCount = 7,
                        daysCovered = 5,
                        weeklyQuarterHours = 162,
                    ),
                businessLocationState = BusinessLocationLabel.stateOfDetail(hasBusinessLocation = true, detailCode = 3),
                businessGreetingState =
                    BusinessGreetingLabel.stateOf(
                        hasBusinessGreetingMessage = true,
                        inactivityDays = 7,
                        recipientsCode = 3,
                        namedChats = 4,
                    ),
                businessAwayState =
                    BusinessAwayMessageLabel.stateOf(
                        hasAwayMessage = true,
                        offlineOnly = true,
                        scheduleCode = 3,
                        recipientsCode = 3,
                        namedChats = 5,
                        customWindowDays = 14,
                    ),
                hasScheduledMessages = true,
                hasProtectedContent = true,
                viewAsTopics = true,
                isTranslatable = true,
                hasWelcomeMessages = true,
                welcomeMessageCount = 3,
                defaultDisableNotification = true,
                videoChatState = 2,
                videoChatHasDefaultParticipant = true,
                pendingJoinRequestCount = 3,
                hasEmojiStatus = true,
                emojiStatusExpirationDate = 2000000000,
                hasReplyKeyboard = true,
                hasGiftColors = true,
                hasProfileAccentColor = true,
                hasEmojiBackground = true,
                hasBusinessBotManageBar = true,
                actionBarState = 4,
                hasTextComposition = true,
                availableReactionsState = 2,
                hasMessageSenderChoice = true,
                isReadOnlyGroup = true,
                isTextOnlyGroup = true,
                businessOpeningHoursTimeZoneId = "America/Chicago",
                isReactionsOffGroup = true,
                isLinkPreviewsOffGroup = true,
                isPinningOffGroup = true,
                isInvitesOffGroup = true,
                isOtherMessagesOffGroup = true,
                isPollsOffGroup = true,
                isInfoLockedGroup = true,
                isTopicsLockedGroup = true,
                isTagEditableGroup = true,
                secretChatOrigin = 1,
                secretChatLayer = 144,
                secretChatState = 2,
                hasPublicPhoto = true,
                hasPersonalPhoto = true,
                showsGiftButton = true,
                userRatingLevel = 3,
            ),
    )

private fun CachedChat.withSampleChatPermissions(): CachedChat =
    copy(
        verificationWarningState = 1,
        restrictionState = 2,
        paidMessageStarCount = 25L,
        secondaryMetadata =
            (secondaryMetadata ?: ChatSecondaryMetadata.EMPTY).copy(
                hasHiddenMembers = true,
                hasAggressiveAntiSpamEnabled = true,
                hasCustomEmojiStickerSet = true,
                storiesMuted = true,
                previewHidden = true,
                storyPosterHidden = true,
                hasCustomStorySound = true,
                hasCustomSound = true,
                muteUntilEpochSeconds = 1800000000L,
                usesUnofficialApp = true,
                groupInCommonCount = 3,
                mentionAlertsOff = true,
                pinnedAlertsOff = true,
                hasPinnedStories = true,
                canSetStickerSet = true,
                giftCount = 4,
                acceptedGiftTypeMask = 21,
                myBoostCount = 2,
                hasPostedToProfileStories = true,
                unrestrictBoostCount = 3,
                birthdateCode = 19920601,
                restrictedCount = 2,
                bannedCount = 5,
                administratorCount = 3,
                canSendGift = true,
                basicGroupCreatedByYou = true,
                botVerificationDescription = "Verified as the official channel",
                businessStartPageTitle = "Welcome to the bakery",
                businessStartPageMessage = "Fresh bread daily",
                canHaveSponsoredMessages = true,
                hasPaidMediaAllowed = true,
                hasGuardBot = true,
                isInCommunity = true,
                wasUpgradedFromBasicGroup = true,
                canHideMembers = true,
                canSetLocation = true,
                phonePrivacyException = true,
                cannotBeCalled = true,
                cannotBeReported = true,
                noVideoCalls = true,
                hasAutomaticTranslation = true,
                hasLinkedChat = true,
                joinByRequest = true,
                joinToSendMessages = true,
                hasProfileAudio = true,
                hasTonWalletCard = true,
                hasLocation = true,
                canToggleAggressiveAntiSpam = true,
                canGetStatistics = true,
                canGetRevenueStatistics = true,
                canGetStarRevenueStatistics = true,
                canEnablePaidReaction = true,
                canEnablePaidMessages = true,
                historyVisibleToNewMembers = true,
                hasGroupStickerSet = true,
                hasPrimaryInviteLink = true,
                hasPaidInviteLink = true,
                inviteLinkExpirationDate = 2000000000,
                inviteLinkExpiredMemberCount = 3,
                isHiddenInCommunity = true,
                communityHistoryHidden = true,
                communityAddChatRequestCount = 3,
                setChatBackground = true,
                hasPersonalChat = true,
                hasSharedTheme = true,
                revenueState =
                    RevenueStateLabel.stateOf(
                        withdrawalEnabled = true,
                        hasAvailable = true,
                        hasBalance = true,
                        hasTotal = true,
                    ),
            ),
    )

private fun CachedChat.withSampleChatProfile(): CachedChat =
    copy(
        secondaryMetadata =
            (secondaryMetadata ?: ChatSecondaryMetadata.EMPTY).copy(
                isDirectMessagesGroup = true,
                isBroadcastGroup = true,
                botVerified = true,
                voiceNotesRestricted = true,
                privateForwards = true,
                privateCalls = true,
                hasDirectMessagesGroup = true,
                hasForumTabs = true,
                sponsoredMessagesEnabled = true,
                mainProfileTabState = 1,
                isAdministeredDirectMessagesGroup = true,
                incomingPaidMessageStarCount = 7L,
                signMessages = true,
                ratingAtMaximumLevel = true,
                pendingRatingLevel = 4,
                pendingRatingDate = 1799107200,
                hasUserNote = true,
                ratingProgressPercent = 42,
                botInfoState =
                    BotInfoStateLabel.stateOf(
                        hasMediaPreviews = true,
                        canManageEmojiStatus = true,
                        hasMenuButton = true,
                        hasAffiliateProgram = true,
                        canVerifyAccounts = true,
                    ),
                showMessageSender = true,
                photoByYou = true,
                hasForumSidebar = true,
                botGroupAdminRights = true,
                botChannelAdminRights = true,
                botCanSetVerificationDescription = true,
                isSlowModeEnabled = true,
                botCanEdit = true,
                botShortDescription = "Search GIFs inline",
                botCommandCount = 12,
                boostLevel = 3,
                botDescription = "Search and send GIFs without leaving the chat",
                botHasDescriptionPhoto = true,
                botHasDescriptionAnimation = true,
                botRevenueStatistics = true,
                botHasWebAppColors = true,
                hasAnimatedChatPhoto = true,
                businessBotPaused = true,
                textCompositionFixText = true,
                memberCount = 42,
                businessBotCannotReply = true,
                textCompositionAddEmojis = true,
                aiTranslateLanguage = "es",
                aiStyleName = "formal",
                supergroupCreatedDate = 1577836800,
                myRoleState = 2,
                myMemberUntilDate = 2000000000,
                basicGroupState = 2,
                botHasManager = true,
                botInlinePlaceholder = "Search GIFs",
                publicUsername = "linkpoint_flip",
                hasCollectibleUsername = true,
                hasDisabledUsername = true,
                hasSecondaryUsername = true,
                hasBotVerificationIcon = true,
                botPrivacyPolicyUrl = "https://example.com/privacy",
                userLanguageCode = "en",
                botCanJoinAttachmentMenu = true,
                botHasTopicSidebar = true,
                botActiveUserCount = 1234,
                isVerified = true,
                botHasTopics = true,
                botAllowsTopicCreation = true,
                botIsGuard = true,
                botSupportsGuestQueries = true,
                isBot = true,
                botReadsAllGroupMessages = true,
                botCanJoinGroups = true,
                botNeedsLocation = true,
                botConnectsToBusiness = true,
                botCanManageBots = true,
            ),
    )

private fun sampleRoundTripSecondaryMetadata(): ChatSecondaryMetadata =
    sampleRoundTripSecondaryPart1()
        .sampleRoundTripSecondaryPart2()
        .sampleRoundTripSecondaryPart3()

private fun sampleRoundTripSecondaryPart1(): ChatSecondaryMetadata =
    ChatSecondaryMetadata(
        hasScheduledMessages = true,
        hasProtectedContent = true,
        viewAsTopics = true,
        isTranslatable = true,
        hasWelcomeMessages = true,
        welcomeMessageCount = 3,
        defaultDisableNotification = true,
        videoChatState = 1,
        videoChatHasDefaultParticipant = true,
        pendingJoinRequestCount = 1,
        emojiStatusExpirationDate = 2000000000,
        hasEmojiStatus = true,
        botInlinePlaceholder = "Search GIFs",
        botPrivacyPolicyUrl = "https://example.com/privacy",
        botHasManager = true,
        hasReplyKeyboard = true,
        ratingAtMaximumLevel = true,
        pendingRatingLevel = 4,
        pendingRatingDate = 1799107200,
        hasUserNote = true,
        ratingProgressPercent = 42,
        basicGroupCreatedByYou = true,
        botVerificationDescription = "Verified as the official channel",
        businessStartPageTitle = "Welcome to the bakery",
        businessStartPageMessage = "Fresh bread daily",
        botInfoState = 31,
        revenueState = 15,
        acceptedGiftTypeMask = 21,
        hasGiftColors = true,
        hasProfileAccentColor = true,
        hasEmojiBackground = true,
        botGroupAdminRights = true,
        botChannelAdminRights = true,
        botCanSetVerificationDescription = true,
        hasBusinessBotManageBar = true,
        botCanEdit = true,
        botShortDescription = "Search GIFs inline",
        botCommandCount = 12,
        actionBarState = 4,
        botDescription = "Search and send GIFs without leaving the chat",
        botHasDescriptionPhoto = true,
        hasTextComposition = true,
        botHasDescriptionAnimation = true,
        botRevenueStatistics = true,
        botHasWebAppColors = true,
        availableReactionsState = 1,
        hasAnimatedChatPhoto = true,
        photoByYou = true,
        businessBotPaused = true,
        textCompositionFixText = true,
        hasMessageSenderChoice = true,
        textCompositionAddEmojis = true,
        aiTranslateLanguage = "es",
        aiStyleName = "formal",
        isReadOnlyGroup = true,
        businessBotCannotReply = true,
        isTextOnlyGroup = true,
        botConnectsToBusiness = true,
        businessInfoState = 7,
        businessOpeningHoursState = 129601358,
        businessLocationState = 4,
        businessOpeningHoursTimeZoneId = "America/Chicago",
        isReactionsOffGroup = true,
        businessGreetingState = 234239,
        businessAwayState = 3730733,
    )

private fun ChatSecondaryMetadata.sampleRoundTripSecondaryPart2(): ChatSecondaryMetadata =
    copy(
        isLinkPreviewsOffGroup = true,
        isPinningOffGroup = true,
        isInvitesOffGroup = true,
        isOtherMessagesOffGroup = true,
        isPollsOffGroup = true,
        isInfoLockedGroup = true,
        isTopicsLockedGroup = true,
        botSupportsGuestQueries = true,
        botCanJoinAttachmentMenu = true,
        botHasTopicSidebar = true,
        isTagEditableGroup = true,
        secretChatOrigin = 1,
        secretChatLayer = 144,
        botCanManageBots = true,
        botHasTopics = true,
        botAllowsTopicCreation = true,
        botIsGuard = true,
        secretChatState = 2,
        hasPublicPhoto = true,
        hasPersonalPhoto = true,
        showsGiftButton = true,
        userRatingLevel = 3,
        hasHiddenMembers = true,
        hasAggressiveAntiSpamEnabled = true,
        hasCustomEmojiStickerSet = true,
        storiesMuted = true,
        mainProfileTabState = 1,
        previewHidden = true,
        storyPosterHidden = true,
        hasCustomStorySound = true,
        hasCustomSound = true,
        muteUntilEpochSeconds = 1800000000L,
        usesUnofficialApp = true,
        groupInCommonCount = 3,
        hasPinnedStories = true,
        mentionAlertsOff = true,
        pinnedAlertsOff = true,
        giftCount = 4,
        myBoostCount = 2,
        hasPostedToProfileStories = true,
        unrestrictBoostCount = 3,
        birthdateCode = 19920601,
        restrictedCount = 2,
        bannedCount = 5,
        administratorCount = 3,
        canSendGift = true,
        botReadsAllGroupMessages = true,
        botCanJoinGroups = true,
        botNeedsLocation = true,
        canHaveSponsoredMessages = true,
        hasPaidMediaAllowed = true,
        hasGuardBot = true,
        isInCommunity = true,
        wasUpgradedFromBasicGroup = true,
        canHideMembers = true,
        hasAutomaticTranslation = true,
        hasLinkedChat = true,
        canSetLocation = true,
        memberListUnavailable = true,
        cannotBeReported = true,
        hasPrimaryInviteLink = true,
        hasPaidInviteLink = true,
        inviteLinkExpirationDate = 2000000000,
        isHiddenInCommunity = true,
        inviteLinkExpiredMemberCount = 3,
    )

private fun ChatSecondaryMetadata.sampleRoundTripSecondaryPart3(): ChatSecondaryMetadata =
    copy(
        communityHistoryHidden = true,
        communityAddChatRequestCount = 3,
        joinByRequest = true,
        joinToSendMessages = true,
        hasLocation = true,
        canSetStickerSet = true,
        hasProfileAudio = true,
        hasTonWalletCard = true,
        isDirectMessagesGroup = true,
        isBroadcastGroup = true,
        canToggleAggressiveAntiSpam = true,
        canGetStatistics = true,
        botActiveUserCount = 1234,
        hasDirectMessagesGroup = true,
        hasForumTabs = true,
        isAdministeredDirectMessagesGroup = true,
        cannotBeCalled = true,
        noVideoCalls = true,
        signMessages = true,
        showMessageSender = true,
        hasForumSidebar = true,
        isSlowModeEnabled = true,
        canGetRevenueStatistics = true,
        canGetStarRevenueStatistics = true,
        boostLevel = 3,
        memberCount = 42,
        supergroupCreatedDate = 1577836800,
        canEnablePaidReaction = true,
        canEnablePaidMessages = true,
        historyVisibleToNewMembers = true,
        hasGroupStickerSet = true,
        myRoleState = 2,
        myMemberUntilDate = 2000000000,
        basicGroupState = 2,
        setChatBackground = true,
        hasPersonalChat = true,
        hasSharedTheme = true,
        botVerified = true,
        publicUsername = "linkpoint_flip",
        hasCollectibleUsername = true,
        hasDisabledUsername = true,
        hasSecondaryUsername = true,
        hasBotVerificationIcon = true,
        userLanguageCode = "en",
        sponsoredMessagesEnabled = true,
        isVerified = true,
        isBot = true,
        voiceNotesRestricted = true,
        privateForwards = true,
        privateCalls = true,
        phonePrivacyException = true,
        incomingPaidMessageStarCount = 7L,
    )
