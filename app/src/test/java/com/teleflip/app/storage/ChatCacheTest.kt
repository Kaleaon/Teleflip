// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageReactionSummary
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.PollOption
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
            senderName = "Pyn \"the fox\"",
            text = "line one\nline two ☃",
            time = "06:21",
            isOutbound = true,
            status = MessageStatus.READ,
            mediaType = MediaType.POLL,
            mediaCaption = "caption",
            mediaFileId = 77,
            durationSeconds = 47,
            latitude = 40.6936,
            longitude = -89.589,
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
            pollQuestion = "Best snack?",
            pollOptions = listOf(PollOption("Pizza", 3, 60, true), PollOption("Tacos", 2, 40, false)),
            pollIsAnonymous = false,
            pollIsClosed = true,
            pollTotalVoters = 5,
            pollIsQuiz = true,
            pollCorrectOptionIndex = 0,
            pollExplanation = "Because pizza.",
            pollAllowsMultipleAnswers = true,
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
    fun decodeChatWithoutUnreadBreakdownDefaultsCountsToZero() {
        // Cache lines written before slice 275 persisted the
        // mention/reaction/poll-vote counts have no such keys;
        // explicit nulls (hand-edited or future writers) behave
        // the same. Both decode as 0, never as a failed line.
        val legacy = ChatCacheCodec.decodeChat("{\"id\": 5, \"unreadCount\": 3, \"chatType\": \"DIRECT\"}")
        assertEquals(3, legacy?.unreadCount)
        assertEquals(0, legacy?.unreadMentionCount)
        assertEquals(0, legacy?.unreadReactionCount)
        assertEquals(0, legacy?.unreadPollVoteCount)
        assertEquals(false, legacy?.hasScheduledMessages)
        assertEquals(false, legacy?.hasProtectedContent)
        assertEquals(false, legacy?.viewAsTopics)
        assertEquals(false, legacy?.isTranslatable)
        assertEquals(false, legacy?.hasWelcomeMessages)
        assertEquals(false, legacy?.defaultDisableNotification)
        assertEquals(0, legacy?.blockListState)
        assertEquals(0, legacy?.videoChatState)
        assertEquals(0, legacy?.pendingJoinRequestCount)
        assertEquals(false, legacy?.hasEmojiStatus)
        assertEquals(false, legacy?.hasReplyKeyboard)
        assertEquals(false, legacy?.hasGiftColors)
        assertTrue(legacy?.hasEmojiBackground == false && legacy?.hasProfileAccentColor == false)
        assertEquals(false, legacy?.hasBusinessBotManageBar)
        assertEquals(0, legacy?.actionBarState)
        assertEquals(false, legacy?.hasTextComposition)
        assertEquals(0, legacy?.availableReactionsState)
        assertEquals(false, legacy?.hasMessageSenderChoice)
        assertEquals(false, legacy?.isReadOnlyGroup)
        assertEquals(false, legacy?.isTextOnlyGroup)
        assertEquals(false, legacy?.isReactionsOffGroup)
        assertEquals(false, legacy?.isLinkPreviewsOffGroup)
        assertEquals(false, legacy?.isPinningOffGroup)
        assertEquals(false, legacy?.isInvitesOffGroup)
        assertEquals(false, legacy?.isOtherMessagesOffGroup)
        assertEquals(false, legacy?.isPollsOffGroup)
        assertEquals(false, legacy?.isInfoLockedGroup)
        assertEquals(false, legacy?.isTopicsLockedGroup)
        assertEquals(listOf(false, false), listOf(legacy?.isTagEditableGroup, legacy?.botHasTopicSidebar))
        assertEquals(
            listOf(0, 0, 0, false, false),
            listOf(legacy?.secretChatState, legacy?.secretChatOrigin, legacy?.secretChatLayer, legacy?.botAllowsTopicCreation, legacy?.botIsGuard),
        )
        assertEquals(listOf(false, false, false), listOf(legacy?.hasHiddenMembers, legacy?.hasAggressiveAntiSpamEnabled, legacy?.botHasTopics))
        assertEquals(listOf(false, false, false), listOf(legacy?.usesUnofficialApp, legacy?.botSupportsGuestQueries, legacy?.botCanJoinAttachmentMenu))
        assertEquals(0, legacy?.groupInCommonCount)
        assertEquals(false, legacy?.hasPinnedStories)
        assertEquals(listOf(0, false, 0), listOf(legacy?.giftCount, legacy?.ratingAtMaximumLevel, legacy?.pendingRatingLevel))
        assertEquals(listOf("", 0, ""), listOf(legacy?.botInlinePlaceholder, legacy?.myBoostCount, legacy?.botPrivacyPolicyUrl))
        assertEquals(false, legacy?.hasPostedToProfileStories)
        assertEquals(0, legacy?.unrestrictBoostCount)
        assertEquals(0, legacy?.restrictedCount)
        assertEquals(0, legacy?.bannedCount)
        assertEquals(0, legacy?.administratorCount)
        assertEquals(false, legacy?.canSendGift)
        assertEquals(false, legacy?.canHaveSponsoredMessages)
        assertEquals(false, legacy?.hasPaidMediaAllowed)
        assertEquals(false, legacy?.hasGuardBot)
        assertEquals(false, legacy?.isInCommunity)
        assertEquals(false, legacy?.wasUpgradedFromBasicGroup)
        assertEquals(false, legacy?.canHideMembers)
        assertEquals(false, legacy?.canSetLocation)
        assertEquals(false, legacy?.canSetStickerSet)
        assertEquals(false, legacy?.canToggleAggressiveAntiSpam)
        assertEquals(false, legacy?.canGetStatistics)
        assertEquals(false, legacy?.canGetRevenueStatistics)
        assertEquals(false, legacy?.canGetStarRevenueStatistics)
        assertEquals(false, legacy?.canEnablePaidReaction)
        assertTrue(legacy?.setChatBackground == false && legacy?.hasPersonalChat == false && legacy?.hasSharedTheme == false && legacy?.botVerified == false)
        assertTrue(legacy?.sponsoredMessagesEnabled == false && legacy?.mainProfileTabState == 0 && legacy?.voiceNotesRestricted == false)
        assertEquals(0, legacy?.verificationWarningState)
        assertTrue(legacy?.isVerified == false && legacy?.isBot == false && legacy?.privateForwards == false && legacy?.privateCalls == false)
        assertEquals(0, legacy?.restrictionState)
        assertEquals(listOf(0L, 0L, 0L), listOf(legacy?.paidMessageStarCount, legacy?.muteUntilEpochSeconds, legacy?.birthdateCode?.toLong()))
        assertEquals(listOf(false, false, false), listOf(legacy?.hasAutomaticTranslation, legacy?.hasLinkedChat, legacy?.botNeedsLocation))
        assertTrue(legacy?.joinByRequest == false && legacy?.joinToSendMessages == false && legacy?.cannotBeCalled == false)
        assertTrue(legacy?.phonePrivacyException == false && legacy?.memberListUnavailable == false && legacy?.cannotBeReported == false)
        assertEquals(listOf(false, false, false, false), listOf(legacy?.hasLocation, legacy?.noVideoCalls, legacy?.hasProfileAudio, legacy?.hasTonWalletCard))
        assertEquals(listOf(false, false, false), listOf(legacy?.isDirectMessagesGroup, legacy?.hasBusinessInfo, legacy?.hasPublicPhoto))
        assertEquals(listOf(false, false, false), listOf(legacy?.isBroadcastGroup, legacy?.hasPersonalPhoto, legacy?.showsGiftButton))
        assertEquals(listOf(false, false, false), listOf(legacy?.hasDirectMessagesGroup, legacy?.mentionAlertsOff, legacy?.pinnedAlertsOff))
        assertEquals(listOf(false, false, false), listOf(legacy?.hasForumTabs, legacy?.hasCustomEmojiStickerSet, legacy?.storiesMuted))
        assertEquals(
            listOf(false, false, false, false),
            listOf(legacy?.isAdministeredDirectMessagesGroup, legacy?.previewHidden, legacy?.storyPosterHidden, legacy?.hasCustomStorySound),
        )
        assertEquals(listOf(false, false, false), listOf(legacy?.signMessages, legacy?.showMessageSender, legacy?.hasCustomSound))
        assertEquals(listOf(false, false, false), listOf(legacy?.hasForumSidebar, legacy?.isSlowModeEnabled, legacy?.botReadsAllGroupMessages))
        assertEquals(listOf(0, 0, false, false), listOf(legacy?.boostLevel, legacy?.userRatingLevel, legacy?.botCanJoinGroups, legacy?.botCanManageBots))
        assertEquals(listOf(0, 0, false), listOf(legacy?.memberCount, legacy?.supergroupCreatedDate, legacy?.botConnectsToBusiness))
        assertEquals(0, legacy?.myRoleState)
        assertEquals(0, legacy?.basicGroupState)
        assertEquals("", legacy?.publicUsername)
        assertEquals("", legacy?.userLanguageCode)
        assertEquals(0, legacy?.toModel()?.unreadMentionCount)
        val explicitNulls =
            ChatCacheCodec.decodeChat(
                "{\"id\": 6, \"chatType\": \"DIRECT\", \"unreadMentionCount\": null," +
                    " \"unreadReactionCount\": null, \"unreadPollVoteCount\": null}",
            )
        assertEquals(0, explicitNulls?.unreadMentionCount)
        assertEquals(0, explicitNulls?.unreadReactionCount)
        assertEquals(0, explicitNulls?.unreadPollVoteCount)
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
                hasScheduledMessages = true,
                hasProtectedContent = true,
                viewAsTopics = true,
                isTranslatable = true,
                hasWelcomeMessages = true,
                defaultDisableNotification = true,
                blockListState = 2,
                videoChatState = 1,
                pendingJoinRequestCount = 1,
                hasEmojiStatus = true, botInlinePlaceholder = "Search GIFs", botPrivacyPolicyUrl = "https://example.com/privacy", botHasManager = true,
                hasReplyKeyboard = true, ratingAtMaximumLevel = true, pendingRatingLevel = 4,
                hasGiftColors = true, hasProfileAccentColor = true,
                hasEmojiBackground = true,
                hasBusinessBotManageBar = true,
                actionBarState = 4,
                hasTextComposition = true,
                availableReactionsState = 1,
                hasMessageSenderChoice = true,
                isReadOnlyGroup = true,
                isTextOnlyGroup = true,
                isReactionsOffGroup = true,
                isLinkPreviewsOffGroup = true,
                isPinningOffGroup = true,
                isInvitesOffGroup = true,
                isOtherMessagesOffGroup = true,
                isPollsOffGroup = true,
                isInfoLockedGroup = true,
                isTopicsLockedGroup = true, botSupportsGuestQueries = true, botCanJoinAttachmentMenu = true, botHasTopicSidebar = true,
                isTagEditableGroup = true, secretChatOrigin = 1, secretChatLayer = 144, botCanManageBots = true, botHasTopics = true,
                botAllowsTopicCreation = true, botIsGuard = true,
                secretChatState = 2, hasBusinessInfo = true, hasPublicPhoto = true, hasPersonalPhoto = true, showsGiftButton = true, userRatingLevel = 3,
                hasHiddenMembers = true, hasAggressiveAntiSpamEnabled = true, hasCustomEmojiStickerSet = true, storiesMuted = true, mainProfileTabState = 1,
                previewHidden = true, storyPosterHidden = true, hasCustomStorySound = true, hasCustomSound = true, muteUntilEpochSeconds = 1800000000L,
                usesUnofficialApp = true, groupInCommonCount = 3, hasPinnedStories = true, mentionAlertsOff = true, pinnedAlertsOff = true,
                giftCount = 4, myBoostCount = 2, hasPostedToProfileStories = true, unrestrictBoostCount = 3, birthdateCode = 19920601,
                restrictedCount = 2, bannedCount = 5, administratorCount = 3, canSendGift = true, botReadsAllGroupMessages = true, botCanJoinGroups = true,
                verificationWarningState = 1, restrictionState = 2, botNeedsLocation = true, canHaveSponsoredMessages = true, hasPaidMediaAllowed = true,
                paidMessageStarCount = 25L, hasGuardBot = true, isInCommunity = true, wasUpgradedFromBasicGroup = true, canHideMembers = true,
                hasAutomaticTranslation = true, hasLinkedChat = true, canSetLocation = true, memberListUnavailable = true, cannotBeReported = true,
                joinByRequest = true, joinToSendMessages = true, hasLocation = true, canSetStickerSet = true, hasProfileAudio = true, hasTonWalletCard = true,
                isDirectMessagesGroup = true, isBroadcastGroup = true, canToggleAggressiveAntiSpam = true, canGetStatistics = true, botActiveUserCount = 1234,
                hasDirectMessagesGroup = true, hasForumTabs = true, isAdministeredDirectMessagesGroup = true, cannotBeCalled = true, noVideoCalls = true,
                signMessages = true, showMessageSender = true, hasForumSidebar = true, isSlowModeEnabled = true, canGetRevenueStatistics = true,
                canGetStarRevenueStatistics = true, boostLevel = 3, memberCount = 42, supergroupCreatedDate = 1577836800, canEnablePaidReaction = true,
                myRoleState = 2, basicGroupState = 2, setChatBackground = true, hasPersonalChat = true, hasSharedTheme = true, botVerified = true,
                publicUsername = "linkpoint_flip", userLanguageCode = "en", sponsoredMessagesEnabled = true, botConnectsToBusiness = true,
                isVerified = true, isBot = true, voiceNotesRestricted = true, privateForwards = true, privateCalls = true, phonePrivacyException = true,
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
        assertNull(message?.mediaFilePath)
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
            "videoChatState",
            "isReadOnlyGroup",
            "paidMessageStarCount",
            "joinByRequest",
            "joinToSendMessages",
            "hasLocation",
            "isDirectMessagesGroup",
            "isBroadcastGroup",
            "hasDirectMessagesGroup",
            "hasForumTabs",
            "isAdministeredDirectMessagesGroup",
            "signMessages",
            "boostLevel", "userRatingLevel", "botReadsAllGroupMessages", "botCanJoinGroups", "botNeedsLocation", "botConnectsToBusiness", "botCanManageBots",
            "memberCount", "botHasTopics", "botAllowsTopicCreation", "botIsGuard", "botSupportsGuestQueries", "botCanJoinAttachmentMenu", "botHasTopicSidebar",
            "supergroupCreatedDate", "botActiveUserCount", "botInlinePlaceholder", "botPrivacyPolicyUrl", "botHasManager", "ratingAtMaximumLevel",
            "myRoleState", "pendingRatingLevel",
            "basicGroupState",
            "isTagEditableGroup",
            "secretChatState", "secretChatOrigin", "secretChatLayer", "hasCustomEmojiStickerSet", "mentionAlertsOff", "pinnedAlertsOff",
            "storiesMuted", "previewHidden",
            "storyPosterHidden", "hasCustomStorySound", "hasCustomSound", "muteUntilEpochSeconds", "birthdateCode",
            "hasHiddenMembers", "canToggleAggressiveAntiSpam", "canGetStatistics", "canGetRevenueStatistics", "canGetStarRevenueStatistics",
            "hasAggressiveAntiSpamEnabled", "canEnablePaidReaction", "hasTonWalletCard", "hasBusinessInfo", "hasPublicPhoto", "hasPersonalPhoto",
            "usesUnofficialApp", "setChatBackground", "hasPersonalChat", "hasSharedTheme", "botVerified", "sponsoredMessagesEnabled",
            "groupInCommonCount", "mainProfileTabState", "hasProfileAccentColor", "voiceNotesRestricted", "privateForwards", "privateCalls",
            "hasPinnedStories", "phonePrivacyException", "cannotBeCalled", "memberListUnavailable", "cannotBeReported", "noVideoCalls",
            "giftCount", "myBoostCount", "wasUpgradedFromBasicGroup", "canHideMembers", "canSetLocation", "canSetStickerSet", "hasProfileAudio",
            "hasPostedToProfileStories", "unrestrictBoostCount", "restrictedCount", "bannedCount", "administratorCount", "canSendGift",
            "publicUsername", "userLanguageCode", "canHaveSponsoredMessages", "hasPaidMediaAllowed", "hasGuardBot", "isInCommunity", "showsGiftButton",
        ).forEach { key -> assertFalse("Expected default $key omitted", encodedDefault.contains(key)) }
        assertTrue(encodedDefault.length * 3 < encodedPopulated.length)
        val streamed = StringBuilder()
        ChatCacheCodec.encodeChatTo(sampleChat(77L), streamed)
        assertEquals(encodedPopulated, streamed.toString())
    }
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

private fun sampleChat(id: Long): CachedChat =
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
        hasScheduledMessages = true,
        hasProtectedContent = true,
        viewAsTopics = true,
        isTranslatable = true,
        hasWelcomeMessages = true,
        defaultDisableNotification = true,
        blockListState = 1,
        videoChatState = 2,
        pendingJoinRequestCount = 3,
        hasEmojiStatus = true,
        hasReplyKeyboard = true,
        hasGiftColors = true, hasProfileAccentColor = true,
        hasEmojiBackground = true,
        hasBusinessBotManageBar = true,
        actionBarState = 4,
        hasTextComposition = true,
        availableReactionsState = 2,
        hasMessageSenderChoice = true,
        isReadOnlyGroup = true,
        isTextOnlyGroup = true,
        isReactionsOffGroup = true,
        isLinkPreviewsOffGroup = true,
        isPinningOffGroup = true,
        isInvitesOffGroup = true,
        isOtherMessagesOffGroup = true,
        isPollsOffGroup = true,
        isInfoLockedGroup = true,
        isTopicsLockedGroup = true,
        isTagEditableGroup = true, secretChatOrigin = 1, secretChatLayer = 144,
        secretChatState = 2, hasBusinessInfo = true, hasPublicPhoto = true, hasPersonalPhoto = true, showsGiftButton = true, userRatingLevel = 3,
        hasHiddenMembers = true, hasAggressiveAntiSpamEnabled = true, hasCustomEmojiStickerSet = true, storiesMuted = true,
        previewHidden = true, storyPosterHidden = true, hasCustomStorySound = true, hasCustomSound = true, muteUntilEpochSeconds = 1800000000L,
        usesUnofficialApp = true, groupInCommonCount = 3, mentionAlertsOff = true, pinnedAlertsOff = true,
        hasPinnedStories = true, canSetStickerSet = true,
        giftCount = 4, myBoostCount = 2, hasPostedToProfileStories = true, unrestrictBoostCount = 3, birthdateCode = 19920601,
        restrictedCount = 2, bannedCount = 5, administratorCount = 3, canSendGift = true,
        verificationWarningState = 1, canHaveSponsoredMessages = true, hasPaidMediaAllowed = true,
        restrictionState = 2, hasGuardBot = true, isInCommunity = true, wasUpgradedFromBasicGroup = true, canHideMembers = true, canSetLocation = true,
        paidMessageStarCount = 25L, phonePrivacyException = true, cannotBeCalled = true, cannotBeReported = true, noVideoCalls = true,
        hasAutomaticTranslation = true, hasLinkedChat = true, joinByRequest = true, joinToSendMessages = true, hasProfileAudio = true, hasTonWalletCard = true,
        hasLocation = true, canToggleAggressiveAntiSpam = true, canGetStatistics = true, canGetRevenueStatistics = true,
        canGetStarRevenueStatistics = true, canEnablePaidReaction = true, setChatBackground = true, hasPersonalChat = true, hasSharedTheme = true,
        isDirectMessagesGroup = true, isBroadcastGroup = true, botVerified = true, voiceNotesRestricted = true, privateForwards = true, privateCalls = true,
        hasDirectMessagesGroup = true, hasForumTabs = true, sponsoredMessagesEnabled = true, mainProfileTabState = 1,
        isAdministeredDirectMessagesGroup = true,
        signMessages = true, ratingAtMaximumLevel = true, pendingRatingLevel = 4,
        showMessageSender = true,
        hasForumSidebar = true,
        isSlowModeEnabled = true,
        boostLevel = 3,
        memberCount = 42,
        supergroupCreatedDate = 1577836800,
        myRoleState = 2,
        basicGroupState = 2,
        publicUsername = "linkpoint_flip", botInlinePlaceholder = "Search GIFs", botPrivacyPolicyUrl = "https://example.com/privacy", botHasManager = true,
        userLanguageCode = "en", botCanJoinAttachmentMenu = true, botHasTopicSidebar = true, botActiveUserCount = 1234,
        isVerified = true, botHasTopics = true, botAllowsTopicCreation = true, botIsGuard = true, botSupportsGuestQueries = true,
        isBot = true, botReadsAllGroupMessages = true, botCanJoinGroups = true, botNeedsLocation = true, botConnectsToBusiness = true, botCanManageBots = true,
    )
