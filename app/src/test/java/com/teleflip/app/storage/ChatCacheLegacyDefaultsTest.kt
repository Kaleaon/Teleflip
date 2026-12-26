// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Legacy cache-line defaults, split out of [ChatCacheTest] when
 * that class crossed detekt's LargeClass ceiling (CI #2076).
 * Cache lines written before a field was persisted have no key
 * for it; explicit nulls (hand-edited or future writers) behave
 * the same. Both decode as the field default, never as a failed
 * line. New persisted fields add their legacy-default assertion
 * here, in whichever half fits.
 */
class ChatCacheLegacyDefaultsTest {
    private fun legacyChat(): CachedChat? {
        return ChatCacheCodec.decodeChat("{\"id\": 5, \"unreadCount\": 3, \"chatType\": \"DIRECT\"}")
    }

    @Test
    fun decodeLegacyChatDefaultsCountsAndFlags() {
        val legacy = legacyChat()
        assertEquals(3, legacy?.unreadCount)
        assertEquals(0, legacy?.unreadMentionCount)
        assertEquals(0, legacy?.unreadReactionCount)
        assertEquals(0, legacy?.unreadPollVoteCount)
        assertEquals(false, legacy?.hasScheduledMessages)
        assertEquals(false, legacy?.hasProtectedContent)
        assertEquals(false, legacy?.viewAsTopics)
        assertEquals(false, legacy?.isTranslatable)
        assertEquals(false, legacy?.hasWelcomeMessages)
        assertEquals(0, legacy?.welcomeMessageCount)
        assertEquals(false, legacy?.defaultDisableNotification)
        assertEquals(0, legacy?.blockListState)
        assertEquals(0, legacy?.videoChatState)
        assertEquals(false, legacy?.videoChatHasDefaultParticipant)
        assertTrue(legacy?.botHasMediaPreviews == false && legacy?.botCanVerifyAccounts == false && legacy?.botGroupAdminRights == false)
        assertEquals(false, legacy?.botCanSetVerificationDescription)
        assertTrue(legacy?.botCanManageEmojiStatus == false && legacy?.botHasMenuButton == false && legacy?.botHasAffiliateProgram == false)
        assertTrue(legacy?.botChannelAdminRights == false && legacy?.botCanEdit == false)
        assertEquals(0, legacy?.pendingJoinRequestCount)
        assertEquals(false, legacy?.hasEmojiStatus)
        assertEquals(0, legacy?.emojiStatusExpirationDate)
        assertEquals(false, legacy?.hasReplyKeyboard)
        assertEquals(false, legacy?.hasGiftColors)
        assertTrue(legacy?.hasEmojiBackground == false && legacy?.hasProfileAccentColor == false)
        assertEquals(false, legacy?.hasBusinessBotManageBar)
        assertEquals(0, legacy?.actionBarState)
        assertEquals(false, legacy?.hasTextComposition)
        assertEquals(0, legacy?.availableReactionsState)
        assertEquals(false, legacy?.hasMessageSenderChoice)
        assertEquals(0L, legacy?.messageSenderUserId)
        assertEquals(0L, legacy?.messageSenderChatId)
        assertEquals("", legacy?.messageSenderName)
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
        assertEquals(listOf(false, false, false), listOf(legacy?.isTagEditableGroup, legacy?.botHasTopicSidebar, legacy?.hasBusinessGreetingMessage))
        assertEquals(false, legacy?.hasBusinessAwayMessage)
        assertEquals(0, legacy?.acceptedGiftTypeMask)
        assertEquals(
            listOf(0, 0, 0, false, false),
            listOf(legacy?.secretChatState, legacy?.secretChatOrigin, legacy?.secretChatLayer, legacy?.botAllowsTopicCreation, legacy?.botIsGuard),
        )
        assertEquals(listOf(false, false, false), listOf(legacy?.hasHiddenMembers, legacy?.hasAggressiveAntiSpamEnabled, legacy?.botHasTopics))
        assertEquals(listOf(false, false, false), listOf(legacy?.usesUnofficialApp, legacy?.botSupportsGuestQueries, legacy?.botCanJoinAttachmentMenu))
        assertEquals(0, legacy?.groupInCommonCount)
        assertEquals(false, legacy?.hasPinnedStories)
        assertEquals(
            listOf(0, false, 0, 0, 0),
            listOf(legacy?.giftCount, legacy?.ratingAtMaximumLevel, legacy?.pendingRatingLevel, legacy?.pendingRatingDate, legacy?.ratingProgressPercent),
        )
        assertTrue(legacy?.botInlinePlaceholder == "" && legacy?.myBoostCount == 0 && legacy?.botPrivacyPolicyUrl == "")
        assertEquals(listOf("", 0, ""), listOf(legacy?.botShortDescription, legacy?.botCommandCount, legacy?.botDescription))
        assertEquals(listOf(false, false), listOf(legacy?.botHasDescriptionPhoto, legacy?.hasUserNote))
        assertEquals(false, legacy?.botHasDescriptionAnimation)
        assertEquals(false, legacy?.botRevenueStatistics)
        assertEquals(false, legacy?.botHasWebAppColors)
        assertEquals(listOf(false, false), listOf(legacy?.hasAnimatedChatPhoto, legacy?.photoByYou))
        assertEquals(false, legacy?.businessBotPaused)
        assertEquals(false, legacy?.businessBotCannotReply)
        assertTrue(legacy?.textCompositionFixText == false && legacy?.textCompositionAddEmojis == false)
        assertEquals("", legacy?.aiTranslateLanguage)
        assertEquals("", legacy?.aiStyleName)
        assertEquals(false, legacy?.hasPostedToProfileStories)
        assertEquals(0, legacy?.unrestrictBoostCount)
        assertEquals(0, legacy?.restrictedCount)
        assertEquals(0, legacy?.bannedCount)
        assertEquals(0, legacy?.administratorCount)
    }

    @Test
    fun decodeLegacyChatDefaultsMetadataAndExplicitNulls() {
        val legacy = legacyChat()
        assertEquals(false, legacy?.canSendGift)
        assertEquals(false, legacy?.canHaveSponsoredMessages)
        assertEquals(false, legacy?.hasPaidMediaAllowed)
        assertEquals(false, legacy?.hasGuardBot)
        assertEquals(false, legacy?.hasPrimaryInviteLink)
        assertEquals(false, legacy?.hasPaidInviteLink)
        assertEquals(0, legacy?.inviteLinkExpirationDate)
        assertEquals(0, legacy?.inviteLinkExpiredMemberCount)
        assertEquals(false, legacy?.isInCommunity)
        assertTrue(legacy?.isHiddenInCommunity == false && legacy?.communityHistoryHidden == false)
        assertTrue(legacy?.communityAddChatRequestCount == 0)
        assertEquals(Triple(false, false, false), Triple(legacy?.revenueWithdrawalEnabled, legacy?.hasAvailableRevenue, legacy?.hasRevenueBalance))
        assertEquals(false, legacy?.hasRevenueTotal)
        assertEquals(false, legacy?.wasUpgradedFromBasicGroup)
        assertEquals(false, legacy?.canHideMembers)
        assertEquals(false, legacy?.basicGroupCreatedByYou)
        assertEquals("", legacy?.botVerificationDescription)
        assertEquals("", legacy?.businessStartPageTitle)
        assertEquals("", legacy?.businessStartPageMessage)
        assertEquals("", legacy?.businessOpeningHoursTimeZoneId)
        assertEquals(
            listOf(false, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
            listOf(
                legacy?.businessAwayOfflineOnly,
                legacy?.businessAwayScheduleCode,
                legacy?.businessLocationDetailCode,
                legacy?.businessOpeningHoursIntervalCount,
                legacy?.businessAwayRecipientsCode,
                legacy?.businessGreetingRecipientsCode,
                legacy?.businessOpeningHoursDaysCovered,
                legacy?.businessGreetingNamedChats,
                legacy?.businessAwayNamedChats,
                legacy?.businessAwayCustomWindowDays,
                legacy?.businessOpeningHoursWeeklyQuarterHours,
            ),
        )
        assertEquals(false, legacy?.canSetLocation)
        assertEquals(false, legacy?.canSetStickerSet)
        assertEquals(false, legacy?.canToggleAggressiveAntiSpam)
        assertEquals(false, legacy?.canGetStatistics)
        assertEquals(false, legacy?.canGetRevenueStatistics)
        assertEquals(false, legacy?.canGetStarRevenueStatistics)
        assertEquals(false, legacy?.canEnablePaidReaction)
        assertEquals(false, legacy?.canEnablePaidMessages)
        assertEquals(false, legacy?.historyVisibleToNewMembers)
        assertEquals(false, legacy?.hasGroupStickerSet)
        assertTrue(legacy?.setChatBackground == false && legacy?.hasPersonalChat == false && legacy?.hasSharedTheme == false && legacy?.botVerified == false)
        assertTrue(legacy?.sponsoredMessagesEnabled == false && legacy?.mainProfileTabState == 0 && legacy?.voiceNotesRestricted == false)
        assertEquals(0, legacy?.verificationWarningState)
        assertTrue(legacy?.isVerified == false && legacy?.isBot == false && legacy?.privateForwards == false && legacy?.privateCalls == false)
        assertEquals(0, legacy?.restrictionState)
        assertEquals(
            listOf(0L, 0L, 0L, 0L),
            listOf(legacy?.paidMessageStarCount, legacy?.incomingPaidMessageStarCount, legacy?.muteUntilEpochSeconds, legacy?.birthdateCode?.toLong()),
        )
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
        assertEquals(
            listOf(0, 0, false, false, false, 0),
            listOf(legacy?.myRoleState, legacy?.myMemberUntilDate, legacy?.hasBusinessStartPage, legacy?.hasBusinessOpeningHours) +
                listOf(legacy?.hasBusinessStartPageSticker, legacy?.basicGroupState),
        )
        assertEquals("", legacy?.publicUsername)
        assertEquals(listOf(false, false, false), listOf(legacy?.hasCollectibleUsername, legacy?.hasDisabledUsername, legacy?.hasBusinessLocation))
        assertEquals(false, legacy?.hasSecondaryUsername)
        assertEquals(false, legacy?.hasBotVerificationIcon)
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
}
