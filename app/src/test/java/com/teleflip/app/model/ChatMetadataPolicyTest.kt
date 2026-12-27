package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMetadataPolicyTest {
    private fun baseChat(time: String = "12:34"): ChatModel =
        ChatModel(
            id = 1L,
            title = "Alice Lin",
            lastMessage = "See you at 5!",
            time = time,
            unreadCount = 0,
            chatType = ChatType.DIRECT,
            avatarLetters = "AL",
        )

    private fun allSecondaryFlagsChat(): ChatModel =
        baseChat().withSecondaryMetadata {
            it.copy(
                publicUsername = "alicelin",
                userLanguageCode = "en",
                activeStoryState = 1,
                hasHiddenMembers = true,
                hasAggressiveAntiSpamEnabled = true,
                usesUnofficialApp = true,
                groupInCommonCount = 4,
                hasPinnedStories = true,
                giftCount = 7,
                myBoostCount = 2,
                hasPostedToProfileStories = true,
                unrestrictBoostCount = 3,
                restrictedCount = 1,
                bannedCount = 2,
                administratorCount = 5,
                canSendGift = true,
                canHaveSponsoredMessages = true,
                hasPaidMediaAllowed = true,
                hasGuardBot = true,
                hasPrimaryInviteLink = true,
                hasPaidInviteLink = true,
                inviteLinkExpirationDate = 2000000000,
                inviteLinkExpiredMemberCount = 3,
                myMemberUntilDate = 2000000000,
                isInCommunity = true,
                isHiddenInCommunity = true,
                communityHistoryHidden = true,
                communityAddChatRequestCount = 2,
                revenueState = 15,
                botCanSetVerificationDescription = true,
                wasUpgradedFromBasicGroup = true,
                canHideMembers = true,
                canSetLocation = true,
                canSetStickerSet = true,
                hasCustomEmojiStickerSet = true,
                canToggleAggressiveAntiSpam = true,
                canGetStatistics = true,
                canGetRevenueStatistics = true,
                canGetStarRevenueStatistics = true,
                canEnablePaidReaction = true,
                setChatBackground = true,
                hasPersonalChat = true,
                hasSharedTheme = true,
                botVerified = true,
                sponsoredMessagesEnabled = true,
                voiceNotesRestricted = true,
                privateForwards = true,
                privateCalls = true,
                phonePrivacyException = true,
                cannotBeCalled = true,
                hasProfileAudio = true,
                hasTonWalletCard = true,
                businessInfoState = 7,
                businessOpeningHoursState = 129601358,
                businessOpeningHoursTimeZoneId = "America/Chicago",
                businessLocationState = 4,
                businessGreetingState = 234239,
                businessAwayState = 3730733,
                hasPublicPhoto = true,
                hasPersonalPhoto = true,
                showsGiftButton = true,
                acceptedGiftTypeMask = 21,
                emojiStatusExpirationDate = 2000000000,
                userRatingLevel = 3,
                memberListUnavailable = true,
                cannotBeReported = true,
                mainProfileTabState = 1,
                isMutualContact = true,
                isContact = true,
                isVerified = true,
                isBot = false,
                memberCount = 120,
                boostLevel = 4,
                isSlowModeEnabled = true,
                hasScheduledMessages = true,
                hasProtectedContent = true,
                viewAsTopics = true,
                isTranslatable = true,
                hasWelcomeMessages = true,
                defaultDisableNotification = true,
            )
        }

    @Test
    fun secondaryFlagsAloneEmitNoCriticalWarningAndCleanTimeDescription() {
        val chat = allSecondaryFlagsChat()

        assertNull(ChatMetadataPolicy.criticalWarning(chat))
        assertEquals("12:34", ChatMetadataPolicy.timeContentDescription(chat).resolveForTest())
    }

    @Test
    fun warningPriorityOrderPrefersScamOverAllLowerTiers() {
        val chat =
            allSecondaryFlagsChat().copy(
                time = "10:15",
                verificationWarningState = 1,
                restrictionState = 2,
                paidMessageStarCount = 5L,
                isDeletedAccount = true,
                isInaccessibleUser = true,
                blockListState = BlockedChatLabel.MAIN,
                unreadMentionCount = 3,
            )

        val warning = ChatMetadataPolicy.criticalWarning(chat)
        assertEquals(" · Scam", warning?.suffix?.resolveForTest())
        assertTrue(warning?.isAlert == true)
        assertEquals(
            "10:15, warning, Telegram marked this chat as a scam",
            ChatMetadataPolicy.timeContentDescription(chat).resolveForTest(),
        )
    }

    @Test
    fun warningPriorityCascadesThroughEveryCriticalTier() {
        val fake =
            baseChat("10:15").copy(
                verificationWarningState = 2,
                restrictionState = 1,
                paidMessageStarCount = 5L,
            )
        assertEquals(" · Fake", ChatMetadataPolicy.criticalWarning(fake)?.suffix?.resolveForTest())

        val restricted =
            baseChat("10:15").copy(
                restrictionState = 1,
                paidMessageStarCount = 5L,
                isDeletedAccount = true,
            )
        assertEquals(" · Restricted", ChatMetadataPolicy.criticalWarning(restricted)?.suffix?.resolveForTest())

        val sensitive =
            baseChat("10:15").copy(
                restrictionState = 2,
                paidMessageStarCount = 5L,
            )
        assertEquals(" · Sensitive", ChatMetadataPolicy.criticalWarning(sensitive)?.suffix?.resolveForTest())

        val paid =
            baseChat("09:40").copy(
                paidMessageStarCount = 5L,
                isDeletedAccount = true,
                blockListState = BlockedChatLabel.MAIN,
            )
        val paidWarning = ChatMetadataPolicy.criticalWarning(paid)
        assertEquals(" · 5★/msg", paidWarning?.suffix?.resolveForTest())
        assertFalse(paidWarning?.isAlert == true)
        assertEquals(
            "09:40, sending a message here costs 5 Telegram Stars",
            ChatMetadataPolicy.timeContentDescription(paid).resolveForTest(),
        )
    }

    @Test
    fun lowerCriticalTiersCoverDeletedInaccessibleBlockedAndUnreadMentions() {
        val deleted =
            baseChat().copy(
                isDeletedAccount = true,
                isInaccessibleUser = true,
                blockListState = BlockedChatLabel.MAIN,
                unreadMentionCount = 2,
            )
        assertEquals(" · Deleted", ChatMetadataPolicy.criticalWarning(deleted)?.suffix?.resolveForTest())

        val inaccessible =
            baseChat().copy(
                isInaccessibleUser = true,
                blockListState = BlockedChatLabel.MAIN,
                unreadMentionCount = 2,
            )
        assertEquals(" · No access", ChatMetadataPolicy.criticalWarning(inaccessible)?.suffix?.resolveForTest())

        val blocked =
            baseChat().copy(
                blockListState = BlockedChatLabel.MAIN,
                unreadMentionCount = 2,
            )
        assertEquals(" · Blocked", ChatMetadataPolicy.criticalWarning(blocked)?.suffix?.resolveForTest())
        assertTrue(ChatMetadataPolicy.criticalWarning(blocked)?.isAlert == true)

        val storiesBlocked =
            baseChat().copy(
                blockListState = BlockedChatLabel.STORIES,
                unreadMentionCount = 2,
            )
        assertEquals(" · Stories blocked", ChatMetadataPolicy.criticalWarning(storiesBlocked)?.suffix?.resolveForTest())

        val mentions = baseChat().copy(unreadMentionCount = 3)
        assertEquals(" · @3", ChatMetadataPolicy.criticalWarning(mentions)?.suffix?.resolveForTest())
        assertEquals("12:34, 3 unread mentions", ChatMetadataPolicy.timeContentDescription(mentions).resolveForTest())
    }

    @Test
    fun blankTimeOmitsLeadingCommaInContentDescription() {
        val clean = baseChat(time = "")
        assertNull(ChatMetadataPolicy.timeContentDescription(clean).resolveForTest())

        val flagged = baseChat(time = "").copy(verificationWarningState = 1)
        assertEquals(
            "warning, Telegram marked this chat as a scam",
            ChatMetadataPolicy.timeContentDescription(flagged).resolveForTest(),
        )
    }

    @Test
    fun activeMetadataLabelsSurfacesAllSecondaryProfileAndSupergroupFlags() {
        val labels = ChatMetadataPolicy.activeMetadataLabels(allSecondaryFlagsChat()).map { it.resolveForTest() }

        assertTrue("Expected many active secondary labels, got ${labels.size}", labels.size >= 40)
        assertTrue(labels.any { it.contains("@alicelin") })
        assertTrue(labels.any { it == "en" })
        assertTrue(labels.any { it.contains("mutual contact") })
        assertTrue(labels.any { it.contains("public photo") })
        assertTrue(labels.any { it.contains("personal photo") })
        assertTrue(labels.any { it.contains("verified") })
        assertTrue(labels.any { it.contains("members") })
        assertTrue(labels.any { it.contains("boost level") })
        assertTrue(labels.any { it.contains("slow mode") })
        assertTrue(labels.any { it.contains("custom emoji set") })
        assertTrue(labels.any { it == "invite link" })
        assertTrue(labels.any { it == "paid invite link" })
        assertTrue(labels.any { it.startsWith("invite link expires in ") })
        assertTrue(labels.any { it == "3 expired invite members" })
        assertTrue(labels.any { it == "hidden in community" } && labels.any { it == "community history hidden" })
        assertTrue(labels.any { it == "2 community add-chat requests" })
        assertTrue(labels.any { it == "revenue withdrawal enabled" } && labels.any { it == "revenue balance" })
        assertTrue(labels.any { it == "revenue earned" })
        assertTrue(labels.any { it.contains("emoji status ends") })
        assertTrue(labels.none { it.startsWith(" · ") })
    }

    @Test
    fun profileHighlightsCapsAtThreeAndExcludesRawProtocolBotAndBusinessFlags() {
        val noisyChat =
            allSecondaryFlagsChat()
                .copy(
                    verificationWarningState = 1,
                    restrictionState = 2,
                    paidMessageStarCount = 5L,
                    isDeletedAccount = true,
                ).withSecondaryMetadata {
                    it.copy(
                        secretChatLayer = 158,
                        botHasDescriptionAnimation = true,
                        botHasManager = true,
                        botHasWebAppColors = true,
                        botPrivacyPolicyUrl = "https://example.com/privacy",
                        businessGreetingState = BusinessGreetingLabel.stateOf(hasBusinessGreetingMessage = true, inactivityDays = 7),
                        businessAwayState = BusinessAwayMessageLabel.stateOf(hasAwayMessage = true, offlineOnly = true),
                    )
                }

        val highlights = ChatMetadataPolicy.profileHighlights(noisyChat)
        assertEquals(3, highlights.size)
        assertEquals(listOf("Scam warning", "Sensitive content", "Paid messages (5★/msg)"), highlights)

        val botWithNoise =
            baseChat()
                .copy(chatType = ChatType.BOT)
                .withSecondaryMetadata {
                    it.copy(
                        isBot = true,
                        isVerified = true,
                        botActiveUserCount = 12_000,
                        secretChatLayer = 158,
                        botHasDescriptionAnimation = true,
                        botHasManager = true,
                        botHasWebAppColors = true,
                        botPrivacyPolicyUrl = "https://example.com/privacy",
                        businessGreetingState = BusinessGreetingLabel.stateOf(hasBusinessGreetingMessage = true, inactivityDays = 7),
                        businessAwayState = BusinessAwayMessageLabel.stateOf(hasAwayMessage = true, offlineOnly = true),
                    )
                }

        val botHighlights = ChatMetadataPolicy.profileHighlights(botWithNoise)
        assertEquals(listOf("Verified", "12K monthly users"), botHighlights)
        val joined = botHighlights.joinToString(" ").lowercase()
        assertFalse(joined.contains("secret chat layer"))
        assertFalse(joined.contains("description animation"))
        assertFalse(joined.contains("manager bot"))
        assertFalse(joined.contains("web app colors"))
        assertFalse(joined.contains("business greeting"))
        assertFalse(joined.contains("away message"))
        assertFalse(joined.contains("privacy policy:"))
    }

    @Test
    fun groupedDetailsOrganizesPlainLanguageSectionsAndExcludesRawFlags() {
        val chat =
            allSecondaryFlagsChat()
                .copy(
                    chatType = ChatType.BOT,
                    verificationWarningState = 1,
                ).withSecondaryMetadata {
                    it.copy(
                        isBot = true,
                        secretChatLayer = 158,
                        botActiveUserCount = 12_500,
                        botCommandCount = 4,
                        botHasDescriptionAnimation = true,
                        botHasManager = true,
                        botHasWebAppColors = true,
                        botPrivacyPolicyUrl = "https://example.com/privacy",
                        businessGreetingState = BusinessGreetingLabel.stateOf(hasBusinessGreetingMessage = true, inactivityDays = 7),
                        businessAwayState = BusinessAwayMessageLabel.stateOf(hasAwayMessage = true, offlineOnly = true),
                    )
                }

        val sections = ChatMetadataPolicy.groupedDetails(chat)
        assertEquals(
            listOf("Safety & Status", "Capabilities", "Business & Bot", "Privacy"),
            sections.map { it.title },
        )

        val copyText = ChatMetadataPolicy.formatDetailsForCopy(chat)
        assertTrue(copyText.contains("Safety & Status"))
        assertTrue(copyText.contains("Capabilities"))
        assertTrue(copyText.contains("Business & Bot"))
        assertTrue(copyText.contains("Privacy"))
        assertTrue(copyText.contains("Scam warning"))
        assertTrue(copyText.contains("12K monthly active users"))
        assertTrue(copyText.contains("4 bot commands"))

        val lower = copyText.lowercase()
        assertFalse(lower.contains("secret chat layer"))
        assertFalse(lower.contains("description animation"))
        assertFalse(lower.contains("manager bot"))
        assertFalse(lower.contains("web app colors"))
        assertFalse(lower.contains("business greeting"))
        assertFalse(lower.contains("away message"))
        assertFalse(lower.contains("privacy policy:"))
    }
}
