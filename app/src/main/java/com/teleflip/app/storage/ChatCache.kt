// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import com.teleflip.app.json.JsonParser
import com.teleflip.app.json.JsonValue
import com.teleflip.app.model.ChatFolderPolicy
import com.teleflip.app.model.ChatFolderPosition
import com.teleflip.app.model.ChatMessageSenderInfo
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatSecondaryMetadata
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageReactionSummary
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.PollOption
import java.io.BufferedWriter
import java.io.File
import java.io.IOException

/*
 * Persistent chat cache (Joe-reported 1.0.7 bug (b), Dec 3 2026: "the
 * app has no working persistent chat cache").
 *
 * Diagnosis (traced in main `a84fcc8d`): the chat list and every
 * conversation live only in memory — `TelegramManager._chats` /
 * `_messages` (plus the `chatMap` behind them) are populated
 * exclusively by TDLib `GetChats` / `GetChatHistory` calls, and
 * nothing in the app ever writes a chat or a message to disk. The
 * only on-disk state is TDLib's own database
 * (`filesDir/tdlib_<apiId>`), which the app treats as a black box:
 * on a cold start (or with no network) the UI is empty until TDLib
 * syncs, and every message page is re-fetched. The existing
 * "cache" is media-only (`StorageManager.getCacheDirectory`,
 * `TelegramManager.clearMediaCache`, the Settings "Clear cache"
 * button) — it holds downloaded files, never chat data, and it has
 * no size limit at all.
 *
 * This file is the cache's dependency-free core: snapshot models
 * (`CachedChat` / `CachedMessage`), a hand-rolled JSON-lines codec
 * (no org.json — its android.jar stubs throw under plain JUnit, the
 * same reason `UpdateCheck` parses by hand), and a file-backed
 * `ChatCacheStore` with atomic writes, size accounting and LRU
 * eviction. It knows nothing about Android: the directory it writes
 * under is injected, so `TelegramManager` will hand it
 * `StorageManager.getCacheDirectory()` (SD when selected, internal
 * otherwise) and a later step adds the Settings size-limit control.
 * Media bytes are NOT duplicated here — messages snapshot the
 * `mediaFileId` (and the media cache keeps the file); the live path
 * re-links them. Absolute `mediaFilePath`s are deliberately dropped
 * (they do not survive a reinstall or a storage-location switch).
 *
 * Layout under the root dir:
 *   chats.jsonl            one CachedChat JSON object per line
 *   messages/<chatId>.jsonl  one CachedMessage JSON object per line
 *   meta.json              {"version":1,"maxBytes":<limit>}
 * A corrupt line is skipped, never fatal; a missing file reads as
 * empty. Eviction deletes the oldest-accessed unpinned chat's
 * messages first and never touches `chats.jsonl` — the list is
 * small and is what makes the cold start instant.
 */

/** Size-limit rules for the chat cache (bytes). */
object ChatCacheLimits {
    /** Default cap: 2 GiB. Large enough for years of text, small enough to never surprise. */
    const val DEFAULT_MAX_BYTES: Long = 2L * 1024L * 1024L * 1024L

    /** Smallest limit the Settings control offers: 100 MiB. */
    const val MIN_MAX_BYTES: Long = 100L * 1024L * 1024L

    /** Largest limit the Settings control offers: 100 GiB (Joe's SD-card ceiling). */
    const val MAX_MAX_BYTES: Long = 100L * 1024L * 1024L * 1024L

    /** Clamp a requested limit into the [MIN_MAX_BYTES, MAX_MAX_BYTES] band. */
    fun clamp(bytes: Long): Long = bytes.coerceIn(MIN_MAX_BYTES, MAX_MAX_BYTES)
}

/**
 * Snapshot of one chat row — the fields the chat list renders, plus
 * the identity fields a restore needs. Detail-screen fields
 * (`isPremium`, `isSecretChat`, `isForum`, …) are left out on
 * purpose: they are re-fetched live when the chat is opened.
 */
data class CachedChat(
    val id: Long,
    val title: String,
    val lastMessage: String,
    val time: String,
    val unreadCount: Int,
    val chatType: ChatType,
    val avatarLetters: String,
    val isPinned: Boolean,
    val isMuted: Boolean,
    val draftText: String = "",
    val pinnedMessageIds: List<Long> = emptyList(),
    val isArchived: Boolean = false,
    val folderName: String = "",
    val order: Long = 0L,
    val lastMessageDate: Long = 0L,
    val lastMessageId: Long = 0L,
    val isMarkedUnread: Boolean = false,
    val avatarPath: String? = null,
    val avatarFileId: Int = 0,
    val folderPositions: Map<Int, ChatFolderPosition> = emptyMap(),
    val unreadMentionCount: Int = 0,
    val unreadReactionCount: Int = 0,
    val unreadPollVoteCount: Int = 0,
    val blockListState: Int = 0,
    val verificationWarningState: Int = 0,
    val restrictionState: Int = 0,
    val paidMessageStarCount: Long = 0L,
    val isInaccessibleUser: Boolean = false,
    val isDeletedAccount: Boolean = false,
    val secondaryMetadata: ChatSecondaryMetadata? = null,
) {
    val hasScheduledMessages: Boolean get() = secondaryMetadata?.hasScheduledMessages ?: false
    val hasProtectedContent: Boolean get() = secondaryMetadata?.hasProtectedContent ?: false
    val viewAsTopics: Boolean get() = secondaryMetadata?.viewAsTopics ?: false
    val isTranslatable: Boolean get() = secondaryMetadata?.isTranslatable ?: false
    val hasWelcomeMessages: Boolean get() = secondaryMetadata?.hasWelcomeMessages ?: false
    val welcomeMessageCount: Int get() = secondaryMetadata?.welcomeMessageCount ?: 0
    val defaultDisableNotification: Boolean get() = secondaryMetadata?.defaultDisableNotification ?: false
    val videoChatState: Int get() = secondaryMetadata?.videoChatState ?: 0
    val videoChatHasDefaultParticipant: Boolean get() = secondaryMetadata?.videoChatHasDefaultParticipant ?: false
    val pendingJoinRequestCount: Int get() = secondaryMetadata?.pendingJoinRequestCount ?: 0
    val hasEmojiStatus: Boolean get() = secondaryMetadata?.hasEmojiStatus ?: false
    val emojiStatusExpirationDate: Int get() = secondaryMetadata?.emojiStatusExpirationDate ?: 0
    val hasReplyKeyboard: Boolean get() = secondaryMetadata?.hasReplyKeyboard ?: false
    val hasGiftColors: Boolean get() = secondaryMetadata?.hasGiftColors ?: false
    val hasEmojiBackground: Boolean get() = secondaryMetadata?.hasEmojiBackground ?: false
    val hasProfileAccentColor: Boolean get() = secondaryMetadata?.hasProfileAccentColor ?: false
    val hasBusinessBotManageBar: Boolean get() = secondaryMetadata?.hasBusinessBotManageBar ?: false
    val actionBarState: Int get() = secondaryMetadata?.actionBarState ?: 0
    val hasTextComposition: Boolean get() = secondaryMetadata?.hasTextComposition ?: false
    val availableReactionsState: Int get() = secondaryMetadata?.availableReactionsState ?: 0
    val hasMessageSenderChoice: Boolean get() = secondaryMetadata?.hasMessageSenderChoice ?: false
    val messageSenderInfo: ChatMessageSenderInfo? get() = secondaryMetadata?.messageSenderInfo
    val messageSenderUserId: Long get() = secondaryMetadata?.messageSenderUserId ?: 0L
    val messageSenderChatId: Long get() = secondaryMetadata?.messageSenderChatId ?: 0L
    val messageSenderName: String get() = secondaryMetadata?.messageSenderName.orEmpty()
    val isReadOnlyGroup: Boolean get() = secondaryMetadata?.isReadOnlyGroup ?: false
    val isTextOnlyGroup: Boolean get() = secondaryMetadata?.isTextOnlyGroup ?: false
    val isReactionsOffGroup: Boolean get() = secondaryMetadata?.isReactionsOffGroup ?: false
    val isLinkPreviewsOffGroup: Boolean get() = secondaryMetadata?.isLinkPreviewsOffGroup ?: false
    val isPinningOffGroup: Boolean get() = secondaryMetadata?.isPinningOffGroup ?: false
    val isInvitesOffGroup: Boolean get() = secondaryMetadata?.isInvitesOffGroup ?: false
    val isOtherMessagesOffGroup: Boolean get() = secondaryMetadata?.isOtherMessagesOffGroup ?: false
    val isPollsOffGroup: Boolean get() = secondaryMetadata?.isPollsOffGroup ?: false
    val isInfoLockedGroup: Boolean get() = secondaryMetadata?.isInfoLockedGroup ?: false
    val isTopicsLockedGroup: Boolean get() = secondaryMetadata?.isTopicsLockedGroup ?: false
    val isTagEditableGroup: Boolean get() = secondaryMetadata?.isTagEditableGroup ?: false
    val secretChatState: Int get() = secondaryMetadata?.secretChatState ?: 0
    val secretChatOrigin: Int get() = secondaryMetadata?.secretChatOrigin ?: 0
    val secretChatLayer: Int get() = secondaryMetadata?.secretChatLayer ?: 0
    val hasHiddenMembers: Boolean get() = secondaryMetadata?.hasHiddenMembers ?: false
    val hasAggressiveAntiSpamEnabled: Boolean get() = secondaryMetadata?.hasAggressiveAntiSpamEnabled ?: false
    val usesUnofficialApp: Boolean get() = secondaryMetadata?.usesUnofficialApp ?: false
    val groupInCommonCount: Int get() = secondaryMetadata?.groupInCommonCount ?: 0
    val hasPinnedStories: Boolean get() = secondaryMetadata?.hasPinnedStories ?: false
    val giftCount: Int get() = secondaryMetadata?.giftCount ?: 0
    val myBoostCount: Int get() = secondaryMetadata?.myBoostCount ?: 0
    val hasPostedToProfileStories: Boolean get() = secondaryMetadata?.hasPostedToProfileStories ?: false
    val unrestrictBoostCount: Int get() = secondaryMetadata?.unrestrictBoostCount ?: 0
    val restrictedCount: Int get() = secondaryMetadata?.restrictedCount ?: 0
    val bannedCount: Int get() = secondaryMetadata?.bannedCount ?: 0
    val administratorCount: Int get() = secondaryMetadata?.administratorCount ?: 0
    val canSendGift: Boolean get() = secondaryMetadata?.canSendGift ?: false
    val canHaveSponsoredMessages: Boolean get() = secondaryMetadata?.canHaveSponsoredMessages ?: false
    val hasPaidMediaAllowed: Boolean get() = secondaryMetadata?.hasPaidMediaAllowed ?: false
    val hasGuardBot: Boolean get() = secondaryMetadata?.hasGuardBot ?: false
    val hasPrimaryInviteLink: Boolean get() = secondaryMetadata?.hasPrimaryInviteLink ?: false
    val hasPaidInviteLink: Boolean get() = secondaryMetadata?.hasPaidInviteLink ?: false
    val inviteLinkExpirationDate: Int get() = secondaryMetadata?.inviteLinkExpirationDate ?: 0
    val inviteLinkExpiredMemberCount: Int get() = secondaryMetadata?.inviteLinkExpiredMemberCount ?: 0
    val isInCommunity: Boolean get() = secondaryMetadata?.isInCommunity ?: false
    val isHiddenInCommunity: Boolean get() = secondaryMetadata?.isHiddenInCommunity ?: false
    val communityHistoryHidden: Boolean get() = secondaryMetadata?.communityHistoryHidden ?: false
    val communityAddChatRequestCount: Int get() = secondaryMetadata?.communityAddChatRequestCount ?: 0
    val revenueWithdrawalEnabled: Boolean get() = secondaryMetadata?.revenueWithdrawalEnabled ?: false
    val hasAvailableRevenue: Boolean get() = secondaryMetadata?.hasAvailableRevenue ?: false
    val hasRevenueBalance: Boolean get() = secondaryMetadata?.hasRevenueBalance ?: false
    val hasRevenueTotal: Boolean get() = secondaryMetadata?.hasRevenueTotal ?: false
    val wasUpgradedFromBasicGroup: Boolean get() = secondaryMetadata?.wasUpgradedFromBasicGroup ?: false
    val canHideMembers: Boolean get() = secondaryMetadata?.canHideMembers ?: false
    val basicGroupCreatedByYou: Boolean get() = secondaryMetadata?.basicGroupCreatedByYou ?: false
    val canSetLocation: Boolean get() = secondaryMetadata?.canSetLocation ?: false
    val canSetStickerSet: Boolean get() = secondaryMetadata?.canSetStickerSet ?: false
    val canToggleAggressiveAntiSpam: Boolean get() = secondaryMetadata?.canToggleAggressiveAntiSpam ?: false
    val canGetStatistics: Boolean get() = secondaryMetadata?.canGetStatistics ?: false
    val canGetRevenueStatistics: Boolean get() = secondaryMetadata?.canGetRevenueStatistics ?: false
    val canGetStarRevenueStatistics: Boolean get() = secondaryMetadata?.canGetStarRevenueStatistics ?: false
    val canEnablePaidReaction: Boolean get() = secondaryMetadata?.canEnablePaidReaction ?: false
    val canEnablePaidMessages: Boolean get() = secondaryMetadata?.canEnablePaidMessages ?: false
    val historyVisibleToNewMembers: Boolean get() = secondaryMetadata?.historyVisibleToNewMembers ?: false
    val hasGroupStickerSet: Boolean get() = secondaryMetadata?.hasGroupStickerSet ?: false
    val setChatBackground: Boolean get() = secondaryMetadata?.setChatBackground ?: false
    val hasPersonalChat: Boolean get() = secondaryMetadata?.hasPersonalChat ?: false
    val hasSharedTheme: Boolean get() = secondaryMetadata?.hasSharedTheme ?: false
    val botVerified: Boolean get() = secondaryMetadata?.botVerified ?: false
    val botVerificationDescription: String get() = secondaryMetadata?.botVerificationDescription ?: ""
    val sponsoredMessagesEnabled: Boolean get() = secondaryMetadata?.sponsoredMessagesEnabled ?: false
    val voiceNotesRestricted: Boolean get() = secondaryMetadata?.voiceNotesRestricted ?: false
    val privateForwards: Boolean get() = secondaryMetadata?.privateForwards ?: false
    val privateCalls: Boolean get() = secondaryMetadata?.privateCalls ?: false
    val phonePrivacyException: Boolean get() = secondaryMetadata?.phonePrivacyException ?: false
    val cannotBeCalled: Boolean get() = secondaryMetadata?.cannotBeCalled ?: false
    val memberListUnavailable: Boolean get() = secondaryMetadata?.memberListUnavailable ?: false
    val cannotBeReported: Boolean get() = secondaryMetadata?.cannotBeReported ?: false
    val noVideoCalls: Boolean get() = secondaryMetadata?.noVideoCalls ?: false
    val hasProfileAudio: Boolean get() = secondaryMetadata?.hasProfileAudio ?: false
    val hasTonWalletCard: Boolean get() = secondaryMetadata?.hasTonWalletCard ?: false
    val hasBusinessInfo: Boolean get() = secondaryMetadata?.hasBusinessInfo ?: false
    val hasBusinessStartPage: Boolean get() = secondaryMetadata?.hasBusinessStartPage ?: false
    val hasBusinessStartPageSticker: Boolean get() = secondaryMetadata?.hasBusinessStartPageSticker ?: false
    val businessStartPageTitle: String get() = secondaryMetadata?.businessStartPageTitle ?: ""
    val businessStartPageMessage: String get() = secondaryMetadata?.businessStartPageMessage ?: ""
    val hasBusinessOpeningHours: Boolean get() = secondaryMetadata?.hasBusinessOpeningHours ?: false
    val businessOpeningHoursIntervalCount: Int get() = secondaryMetadata?.businessOpeningHoursIntervalCount ?: 0
    val businessOpeningHoursDaysCovered: Int get() = secondaryMetadata?.businessOpeningHoursDaysCovered ?: 0
    val businessOpeningHoursWeeklyQuarterHours: Int get() = secondaryMetadata?.businessOpeningHoursWeeklyQuarterHours ?: 0
    val businessOpeningHoursTimeZoneId: String get() = secondaryMetadata?.businessOpeningHoursTimeZoneId ?: ""
    val hasBusinessLocation: Boolean get() = secondaryMetadata?.hasBusinessLocation ?: false
    val businessLocationDetailCode: Int get() = secondaryMetadata?.businessLocationDetailCode ?: 0
    val hasBusinessGreetingMessage: Boolean get() = secondaryMetadata?.hasBusinessGreetingMessage ?: false
    val businessGreetingInactivityDays: Int get() = secondaryMetadata?.businessGreetingInactivityDays ?: 0
    val businessGreetingRecipientsCode: Int get() = secondaryMetadata?.businessGreetingRecipientsCode ?: 0
    val businessGreetingNamedChats: Int get() = secondaryMetadata?.businessGreetingNamedChats ?: 0
    val hasBusinessAwayMessage: Boolean get() = secondaryMetadata?.hasBusinessAwayMessage ?: false
    val businessAwayOfflineOnly: Boolean get() = secondaryMetadata?.businessAwayOfflineOnly ?: false
    val businessAwayScheduleCode: Int get() = secondaryMetadata?.businessAwayScheduleCode ?: 0
    val businessAwayRecipientsCode: Int get() = secondaryMetadata?.businessAwayRecipientsCode ?: 0
    val businessAwayNamedChats: Int get() = secondaryMetadata?.businessAwayNamedChats ?: 0
    val businessAwayCustomWindowDays: Int get() = secondaryMetadata?.businessAwayCustomWindowDays ?: 0
    val hasPublicPhoto: Boolean get() = secondaryMetadata?.hasPublicPhoto ?: false
    val hasPersonalPhoto: Boolean get() = secondaryMetadata?.hasPersonalPhoto ?: false
    val showsGiftButton: Boolean get() = secondaryMetadata?.showsGiftButton ?: false
    val acceptedGiftTypeMask: Int get() = secondaryMetadata?.acceptedGiftTypeMask ?: 0
    val userRatingLevel: Int get() = secondaryMetadata?.userRatingLevel ?: 0
    val hasCustomEmojiStickerSet: Boolean get() = secondaryMetadata?.hasCustomEmojiStickerSet ?: false
    val mentionAlertsOff: Boolean get() = secondaryMetadata?.mentionAlertsOff ?: false
    val pinnedAlertsOff: Boolean get() = secondaryMetadata?.pinnedAlertsOff ?: false
    val storiesMuted: Boolean get() = secondaryMetadata?.storiesMuted ?: false
    val previewHidden: Boolean get() = secondaryMetadata?.previewHidden ?: false
    val storyPosterHidden: Boolean get() = secondaryMetadata?.storyPosterHidden ?: false
    val hasCustomStorySound: Boolean get() = secondaryMetadata?.hasCustomStorySound ?: false
    val hasCustomSound: Boolean get() = secondaryMetadata?.hasCustomSound ?: false
    val muteUntilEpochSeconds: Long get() = secondaryMetadata?.muteUntilEpochSeconds ?: 0L
    val birthdateCode: Int get() = secondaryMetadata?.birthdateCode ?: 0
    val mainProfileTabState: Int get() = secondaryMetadata?.mainProfileTabState ?: 0
    val incomingPaidMessageStarCount: Long get() = secondaryMetadata?.incomingPaidMessageStarCount ?: 0L
    val hasAutomaticTranslation: Boolean get() = secondaryMetadata?.hasAutomaticTranslation ?: false
    val hasLinkedChat: Boolean get() = secondaryMetadata?.hasLinkedChat ?: false
    val joinByRequest: Boolean get() = secondaryMetadata?.joinByRequest ?: false
    val joinToSendMessages: Boolean get() = secondaryMetadata?.joinToSendMessages ?: false
    val hasLocation: Boolean get() = secondaryMetadata?.hasLocation ?: false
    val isDirectMessagesGroup: Boolean get() = secondaryMetadata?.isDirectMessagesGroup ?: false
    val isBroadcastGroup: Boolean get() = secondaryMetadata?.isBroadcastGroup ?: false
    val hasDirectMessagesGroup: Boolean get() = secondaryMetadata?.hasDirectMessagesGroup ?: false
    val hasForumTabs: Boolean get() = secondaryMetadata?.hasForumTabs ?: false
    val isAdministeredDirectMessagesGroup: Boolean get() = secondaryMetadata?.isAdministeredDirectMessagesGroup ?: false
    val signMessages: Boolean get() = secondaryMetadata?.signMessages ?: false
    val showMessageSender: Boolean get() = secondaryMetadata?.showMessageSender ?: false
    val hasForumSidebar: Boolean get() = secondaryMetadata?.hasForumSidebar ?: false
    val isSlowModeEnabled: Boolean get() = secondaryMetadata?.isSlowModeEnabled ?: false
    val boostLevel: Int get() = secondaryMetadata?.boostLevel ?: 0
    val memberCount: Int get() = secondaryMetadata?.memberCount ?: 0
    val supergroupCreatedDate: Int get() = secondaryMetadata?.supergroupCreatedDate ?: 0
    val myRoleState: Int get() = secondaryMetadata?.myRoleState ?: 0
    val myMemberUntilDate: Int get() = secondaryMetadata?.myMemberUntilDate ?: 0
    val basicGroupState: Int get() = secondaryMetadata?.basicGroupState ?: 0
    val publicUsername: String get() = secondaryMetadata?.publicUsername ?: ""
    val hasCollectibleUsername: Boolean get() = secondaryMetadata?.hasCollectibleUsername ?: false
    val hasDisabledUsername: Boolean get() = secondaryMetadata?.hasDisabledUsername ?: false
    val hasSecondaryUsername: Boolean get() = secondaryMetadata?.hasSecondaryUsername ?: false
    val hasBotVerificationIcon: Boolean get() = secondaryMetadata?.hasBotVerificationIcon ?: false
    val userLanguageCode: String get() = secondaryMetadata?.userLanguageCode ?: ""
    val isCloseFriend: Boolean get() = secondaryMetadata?.isCloseFriend ?: false
    val restrictsNewChats: Boolean get() = secondaryMetadata?.restrictsNewChats ?: false
    val isSupport: Boolean get() = secondaryMetadata?.isSupport ?: false
    val isMutualContact: Boolean get() = secondaryMetadata?.isMutualContact ?: false
    val isContact: Boolean get() = secondaryMetadata?.isContact ?: false
    val addedToAttachmentMenu: Boolean get() = secondaryMetadata?.addedToAttachmentMenu ?: false
    val isVerified: Boolean get() = secondaryMetadata?.isVerified ?: false
    val isBot: Boolean get() = secondaryMetadata?.isBot ?: false
    val botReadsAllGroupMessages: Boolean get() = secondaryMetadata?.botReadsAllGroupMessages ?: false
    val botCanJoinGroups: Boolean get() = secondaryMetadata?.botCanJoinGroups ?: false
    val botNeedsLocation: Boolean get() = secondaryMetadata?.botNeedsLocation ?: false
    val botConnectsToBusiness: Boolean get() = secondaryMetadata?.botConnectsToBusiness ?: false
    val botCanManageBots: Boolean get() = secondaryMetadata?.botCanManageBots ?: false
    val botHasTopics: Boolean get() = secondaryMetadata?.botHasTopics ?: false
    val botAllowsTopicCreation: Boolean get() = secondaryMetadata?.botAllowsTopicCreation ?: false
    val botIsGuard: Boolean get() = secondaryMetadata?.botIsGuard ?: false
    val botSupportsGuestQueries: Boolean get() = secondaryMetadata?.botSupportsGuestQueries ?: false
    val botCanJoinAttachmentMenu: Boolean get() = secondaryMetadata?.botCanJoinAttachmentMenu ?: false
    val botHasTopicSidebar: Boolean get() = secondaryMetadata?.botHasTopicSidebar ?: false
    val botActiveUserCount: Int get() = secondaryMetadata?.botActiveUserCount ?: 0
    val botInlinePlaceholder: String get() = secondaryMetadata?.botInlinePlaceholder ?: ""
    val botPrivacyPolicyUrl: String get() = secondaryMetadata?.botPrivacyPolicyUrl ?: ""
    val botHasManager: Boolean get() = secondaryMetadata?.botHasManager ?: false
    val ratingAtMaximumLevel: Boolean get() = secondaryMetadata?.ratingAtMaximumLevel ?: false
    val pendingRatingLevel: Int get() = secondaryMetadata?.pendingRatingLevel ?: 0
    val pendingRatingDate: Int get() = secondaryMetadata?.pendingRatingDate ?: 0
    val ratingProgressPercent: Int get() = secondaryMetadata?.ratingProgressPercent ?: 0
    val hasUserNote: Boolean get() = secondaryMetadata?.hasUserNote ?: false
    val botHasMediaPreviews: Boolean get() = secondaryMetadata?.botHasMediaPreviews ?: false
    val botCanManageEmojiStatus: Boolean get() = secondaryMetadata?.botCanManageEmojiStatus ?: false
    val botHasMenuButton: Boolean get() = secondaryMetadata?.botHasMenuButton ?: false
    val botHasAffiliateProgram: Boolean get() = secondaryMetadata?.botHasAffiliateProgram ?: false
    val botCanVerifyAccounts: Boolean get() = secondaryMetadata?.botCanVerifyAccounts ?: false
    val botCanSetVerificationDescription: Boolean get() = secondaryMetadata?.botCanSetVerificationDescription ?: false
    val botGroupAdminRights: Boolean get() = secondaryMetadata?.botGroupAdminRights ?: false
    val botChannelAdminRights: Boolean get() = secondaryMetadata?.botChannelAdminRights ?: false
    val botCanEdit: Boolean get() = secondaryMetadata?.botCanEdit ?: false
    val botShortDescription: String get() = secondaryMetadata?.botShortDescription ?: ""
    val botCommandCount: Int get() = secondaryMetadata?.botCommandCount ?: 0
    val botDescription: String get() = secondaryMetadata?.botDescription ?: ""
    val botHasDescriptionPhoto: Boolean get() = secondaryMetadata?.botHasDescriptionPhoto ?: false
    val botHasDescriptionAnimation: Boolean get() = secondaryMetadata?.botHasDescriptionAnimation ?: false
    val botRevenueStatistics: Boolean get() = secondaryMetadata?.botRevenueStatistics ?: false
    val botHasWebAppColors: Boolean get() = secondaryMetadata?.botHasWebAppColors ?: false
    val hasAnimatedChatPhoto: Boolean get() = secondaryMetadata?.hasAnimatedChatPhoto ?: false
    val photoByYou: Boolean get() = secondaryMetadata?.photoByYou ?: false
    val businessBotPaused: Boolean get() = secondaryMetadata?.businessBotPaused ?: false
    val businessBotCannotReply: Boolean get() = secondaryMetadata?.businessBotCannotReply ?: false
    val textCompositionFixText: Boolean get() = secondaryMetadata?.textCompositionFixText ?: false
    val textCompositionAddEmojis: Boolean get() = secondaryMetadata?.textCompositionAddEmojis ?: false
    val aiTranslateLanguage: String get() = secondaryMetadata?.aiTranslateLanguage ?: ""
    val aiStyleName: String get() = secondaryMetadata?.aiStyleName ?: ""

    fun toModel(): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = lastMessage,
            time = time,
            unreadCount = unreadCount,
            chatType = chatType,
            avatarLetters = avatarLetters,
            isPinned = isPinned,
            isMuted = isMuted,
            draftText = draftText,
            pinnedMessageIds = pinnedMessageIds,
            isArchived = isArchived,
            folderName = folderName,
            order = order,
            lastMessageDate = lastMessageDate,
            lastMessageId = lastMessageId,
            isMarkedUnread = isMarkedUnread,
            avatarPath = avatarPath,
            avatarFileId = avatarFileId,
            folderPositions = folderPositions,
            unreadMentionCount = unreadMentionCount,
            unreadReactionCount = unreadReactionCount,
            unreadPollVoteCount = unreadPollVoteCount,
            blockListState = blockListState,
            verificationWarningState = verificationWarningState,
            restrictionState = restrictionState,
            paidMessageStarCount = paidMessageStarCount,
            isInaccessibleUser = isInaccessibleUser,
            isDeletedAccount = isDeletedAccount,
            secondaryMetadata = secondaryMetadata?.orNullIfEmpty(),
        )

    companion object {
        fun fromModel(model: ChatModel): CachedChat =
            CachedChat(
                id = model.id,
                title = model.title,
                lastMessage = model.lastMessage,
                time = model.time,
                unreadCount = model.unreadCount,
                chatType = model.chatType,
                avatarLetters = model.avatarLetters,
                isPinned = model.isPinned,
                isMuted = model.isMuted,
                draftText = model.draftText,
                pinnedMessageIds = model.pinnedMessageIds,
                isArchived = model.isArchived,
                folderName = model.folderName,
                order = model.order,
                lastMessageDate = model.lastMessageDate,
                lastMessageId = model.lastMessageId,
                isMarkedUnread = model.isMarkedUnread,
                avatarPath = model.avatarPath,
                avatarFileId = model.avatarFileId,
                folderPositions = model.folderPositions,
                unreadMentionCount = model.unreadMentionCount,
                unreadReactionCount = model.unreadReactionCount,
                unreadPollVoteCount = model.unreadPollVoteCount,
                blockListState = model.blockListState,
                verificationWarningState = model.verificationWarningState,
                restrictionState = model.restrictionState,
                paidMessageStarCount = model.paidMessageStarCount,
                isInaccessibleUser = model.isInaccessibleUser,
                isDeletedAccount = model.isDeletedAccount,
                secondaryMetadata = model.secondaryMetadata?.withoutLiveOnlyFields(),
            )
    }
}

/**
 * Snapshot of one message — the fields a conversation renders.
 * `mediaFilePath` round-trips so a picture downloaded in an earlier
 * session still shows after a restart instead of re-downloading:
 * TDLib's files dir is stable across restarts, and every place that
 * consumes the path re-validates it through
 * FallbackMediaResolver (a moved or deleted file degrades to the
 * old re-download behaviour). `formatting` is rebuilt live;
 * everything else round-trips.
 */
data class CachedMessage(
    val id: Long,
    val chatId: Long,
    val senderName: String,
    val text: String,
    val time: String,
    val isOutbound: Boolean,
    val status: MessageStatus,
    val mediaType: MediaType,
    val mediaCaption: String,
    val mediaFileId: Int,
    val durationSeconds: Int,
    val latitude: Double,
    val longitude: Double,
    val stickerEmoji: String,
    val isPremiumSticker: Boolean,
    val replyToMessageId: Long,
    val replyToPreview: String,
    val isEdited: Boolean,
    val isPinned: Boolean,
    val reactions: List<MessageReactionSummary>,
    val forwardedFrom: String,
    val pollQuestion: String,
    val pollOptions: List<PollOption>,
    val pollIsAnonymous: Boolean,
    val pollIsClosed: Boolean,
    val pollTotalVoters: Int,
    val pollIsQuiz: Boolean,
    val pollCorrectOptionIndex: Int,
    val pollExplanation: String,
    val pollAllowsMultipleAnswers: Boolean,
    val messageThreadId: Long,
    val selfDestructSeconds: Int,
    val transcript: String,
    val starCount: Long,
    val isPaidMediaLocked: Boolean,
    val mediaMimeType: String,
    val stickerFormat: String,
    val hasBotButtons: Boolean,
    val mediaFilePath: String? = null,
    val effectId: Long = 0L,
    val effectEmoji: String = "",
    val effectIsPremium: Boolean = false,
    val venueTitle: String = "",
    val venueAddress: String = "",
    val venueType: String = "",
    val canGetAddedReactions: Boolean = false,
    val hasSpoiler: Boolean = false,
    val senderUserId: Long = 0L,
    val isViewOnce: Boolean = false,
    val isExpiredMedia: Boolean = false,
    val dateSeconds: Int = 0,
    val pollMembersOnly: Boolean = false,
    val pollVoteRestriction: String = "",
    val pollCountryCodes: String = "",
    val pollAllowsRevoting: Boolean = false,
    val pollCanGetVoters: Boolean = false,
    val pollResultsHidden: Boolean = false,
    val pollCloseDate: Int = 0,
    val pollCanAddOption: Boolean = false,
    val pollDescription: String = "",
    val pollMediaKind: String = "",
    val locationAccuracyMeters: Double = 0.0,
    val videoStartTimestampSeconds: Int = 0,
    val voiceNoteListened: Boolean = false,
    val videoNoteViewed: Boolean = false,
    val videoSupportsStreaming: Boolean = false,
    val videoHasStickers: Boolean = false,
    val liveHeadingDegrees: Int = 0,
    val liveProximityRadiusMeters: Int = 0,
    val invoiceNeedShippingAddress: Boolean = false,
    val forwardSourceChatId: Long = 0L,
    val forwardSourceMessageId: Long = 0L,
    val forwardOriginUserId: Long = 0L,
) {
    fun toModel(): MessageModel =
        MessageModel(
            id = id,
            chatId = chatId,
            senderName = senderName,
            text = text,
            time = time,
            isOutbound = isOutbound,
            status = status,
            mediaType = mediaType,
            mediaCaption = mediaCaption,
            mediaFileId = mediaFileId,
            durationSeconds = durationSeconds,
            latitude = latitude,
            longitude = longitude,
            stickerEmoji = stickerEmoji,
            isPremiumSticker = isPremiumSticker,
            replyToMessageId = replyToMessageId,
            replyToPreview = replyToPreview,
            isEdited = isEdited,
            isPinned = isPinned,
            reactions = reactions,
            canGetAddedReactions = canGetAddedReactions,
            forwardedFrom = forwardedFrom,
            forwardSourceChatId = forwardSourceChatId,
            forwardSourceMessageId = forwardSourceMessageId,
            forwardOriginUserId = forwardOriginUserId,
            pollQuestion = pollQuestion,
            pollOptions = pollOptions,
            pollIsAnonymous = pollIsAnonymous,
            pollIsClosed = pollIsClosed,
            pollTotalVoters = pollTotalVoters,
            pollIsQuiz = pollIsQuiz,
            pollCorrectOptionIndex = pollCorrectOptionIndex,
            pollExplanation = pollExplanation,
            pollAllowsMultipleAnswers = pollAllowsMultipleAnswers,
            messageThreadId = messageThreadId,
            selfDestructSeconds = selfDestructSeconds,
            transcript = transcript, videoNoteViewed = videoNoteViewed, videoSupportsStreaming = videoSupportsStreaming, videoHasStickers = videoHasStickers,
            starCount = starCount,
            isPaidMediaLocked = isPaidMediaLocked,
            mediaMimeType = mediaMimeType,
            stickerFormat = stickerFormat,
            hasBotButtons = hasBotButtons,
            mediaFilePath = mediaFilePath,
            effectId = effectId,
            effectEmoji = effectEmoji,
            effectIsPremium = effectIsPremium,
            venueTitle = venueTitle,
            venueAddress = venueAddress,
            venueType = venueType,
            hasSpoiler = hasSpoiler, liveHeadingDegrees = liveHeadingDegrees, liveProximityRadiusMeters = liveProximityRadiusMeters,
            invoiceNeedShippingAddress = invoiceNeedShippingAddress,
            senderUserId = senderUserId,
            isViewOnce = isViewOnce,
            isExpiredMedia = isExpiredMedia,
            dateSeconds = dateSeconds,
            pollMembersOnly = pollMembersOnly,
            pollVoteRestriction = pollVoteRestriction,
            pollCountryCodes = pollCountryCodes,
            pollAllowsRevoting = pollAllowsRevoting,
            pollCanGetVoters = pollCanGetVoters,
            pollResultsHidden = pollResultsHidden,
            pollCloseDate = pollCloseDate,
            pollCanAddOption = pollCanAddOption,
            pollDescription = pollDescription,
            pollMediaKind = pollMediaKind,
            locationAccuracyMeters = locationAccuracyMeters, videoStartTimestampSeconds = videoStartTimestampSeconds, voiceNoteListened = voiceNoteListened,
        )

    companion object {
        fun fromModel(model: MessageModel): CachedMessage =
            CachedMessage(
                id = model.id,
                chatId = model.chatId,
                senderName = model.senderName,
                text = model.text,
                time = model.time,
                isOutbound = model.isOutbound,
                status = model.status,
                mediaType = model.mediaType,
                mediaCaption = model.mediaCaption,
                mediaFileId = model.mediaFileId,
                durationSeconds = model.durationSeconds,
                latitude = model.latitude,
                longitude = model.longitude,
                stickerEmoji = model.stickerEmoji,
                isPremiumSticker = model.isPremiumSticker,
                replyToMessageId = model.replyToMessageId,
                replyToPreview = model.replyToPreview,
                isEdited = model.isEdited,
                isPinned = model.isPinned,
                reactions = model.reactions,
                forwardedFrom = model.forwardedFrom,
                forwardSourceChatId = model.forwardSourceChatId,
                forwardSourceMessageId = model.forwardSourceMessageId,
                forwardOriginUserId = model.forwardOriginUserId,
                pollQuestion = model.pollQuestion,
                pollOptions = model.pollOptions,
                pollIsAnonymous = model.pollIsAnonymous,
                pollIsClosed = model.pollIsClosed,
                pollTotalVoters = model.pollTotalVoters,
                pollIsQuiz = model.pollIsQuiz,
                pollCorrectOptionIndex = model.pollCorrectOptionIndex,
                pollExplanation = model.pollExplanation,
                pollAllowsMultipleAnswers = model.pollAllowsMultipleAnswers,
                messageThreadId = model.messageThreadId,
                selfDestructSeconds = model.selfDestructSeconds,
                transcript = model.transcript, voiceNoteListened = model.voiceNoteListened, videoNoteViewed = model.videoNoteViewed,
                videoSupportsStreaming = model.videoSupportsStreaming, videoHasStickers = model.videoHasStickers, liveHeadingDegrees = model.liveHeadingDegrees,
                starCount = model.starCount, liveProximityRadiusMeters = model.liveProximityRadiusMeters,
                invoiceNeedShippingAddress = model.invoiceNeedShippingAddress,
                isPaidMediaLocked = model.isPaidMediaLocked,
                mediaMimeType = model.mediaMimeType,
                stickerFormat = model.stickerFormat,
                hasBotButtons = model.hasBotButtons,
                mediaFilePath = model.mediaFilePath,
                effectId = model.effectId,
                effectEmoji = model.effectEmoji,
                effectIsPremium = model.effectIsPremium,
                venueTitle = model.venueTitle,
                venueAddress = model.venueAddress,
                venueType = model.venueType,
                canGetAddedReactions = model.canGetAddedReactions,
                hasSpoiler = model.hasSpoiler,
                senderUserId = model.senderUserId,
                isViewOnce = model.isViewOnce,
                isExpiredMedia = model.isExpiredMedia,
                dateSeconds = model.dateSeconds,
                pollMembersOnly = model.pollMembersOnly,
                pollVoteRestriction = model.pollVoteRestriction,
                pollCountryCodes = model.pollCountryCodes,
                pollAllowsRevoting = model.pollAllowsRevoting,
                pollCanGetVoters = model.pollCanGetVoters,
                pollResultsHidden = model.pollResultsHidden,
                pollCloseDate = model.pollCloseDate,
                pollCanAddOption = model.pollCanAddOption,
                pollDescription = model.pollDescription,
                pollMediaKind = model.pollMediaKind,
                locationAccuracyMeters = model.locationAccuracyMeters, videoStartTimestampSeconds = model.videoStartTimestampSeconds,
            )
    }
}

/** Minimal JSON string escaping (encode) shared by the codec below. */
internal fun jsonQuote(value: String): String {
    val out = StringBuilder(value.length + 2)
    appendJsonQuoted(out, value)
    return out.toString()
}

private fun appendJsonQuoted(
    out: Appendable,
    value: String,
) {
    out.append('"')
    for (i in 0 until value.length) {
        when (val ch = value[i]) {
            '"' -> out.append("\\\"")
            '\\' -> out.append("\\\\")
            '\n' -> out.append("\\n")
            '\r' -> out.append("\\r")
            '\t' -> out.append("\\t")
            '\b' -> out.append("\\b")
            '\u000C' -> out.append("\\f")
            else -> {
                if (ch.code < 0x20) {
                    out.append("\\u%04x".format(ch.code))
                } else {
                    out.append(ch)
                }
            }
        }
    }
    out.append('"')
}

/** Builds one flat JSON object into [out]; keys are written in call order. */
private class JsonObjectWriter(
    private val out: Appendable = StringBuilder(),
) {
    private var first = true

    init {
        out.append('{')
    }

    private fun separator() {
        if (first) {
            first = false
        } else {
            out.append(',')
        }
    }

    private fun writeKey(name: String) {
        separator()
        appendJsonQuoted(out, name)
        out.append(':')
    }

    fun stringField(
        name: String,
        value: String,
    ) {
        writeKey(name)
        appendJsonQuoted(out, value)
    }

    fun nonEmptyStringField(
        name: String,
        value: String,
    ) {
        if (value.isNotEmpty()) {
            stringField(name, value)
        }
    }

    fun nonBlankStringField(
        name: String,
        value: String?,
    ) {
        if (!value.isNullOrBlank()) {
            stringField(name, value)
        }
    }

    fun longField(
        name: String,
        value: Long,
    ) {
        writeKey(name)
        out.append(value.toString())
    }

    fun nonZeroLongField(
        name: String,
        value: Long,
    ) {
        if (value != 0L) {
            longField(name, value)
        }
    }

    fun intField(
        name: String,
        value: Int,
    ) {
        writeKey(name)
        out.append(value.toString())
    }

    fun nonZeroIntField(
        name: String,
        value: Int,
    ) {
        if (value != 0) {
            intField(name, value)
        }
    }

    fun doubleField(
        name: String,
        value: Double,
    ) {
        writeKey(name)
        out.append(value.toString())
    }

    fun booleanField(
        name: String,
        value: Boolean,
    ) {
        writeKey(name)
        out.append(if (value) "true" else "false")
    }

    fun trueBooleanField(
        name: String,
        value: Boolean,
    ) {
        if (value) {
            booleanField(name, true)
        }
    }

    fun stringListField(
        name: String,
        values: List<String>,
    ) {
        writeKey(name)
        out.append('[')
        for (i in values.indices) {
            if (i > 0) out.append(',')
            appendJsonQuoted(out, values[i])
        }
        out.append(']')
    }

    fun longListField(
        name: String,
        values: List<Long>,
    ) {
        writeKey(name)
        out.append('[')
        for (i in values.indices) {
            if (i > 0) out.append(',')
            out.append(values[i].toString())
        }
        out.append(']')
    }

    fun nonEmptyLongListField(
        name: String,
        values: List<Long>,
    ) {
        if (values.isNotEmpty()) {
            longListField(name, values)
        }
    }

    fun pollOptionsField(
        name: String,
        options: List<PollOption>,
    ) {
        writeKey(name)
        out.append('[')
        for (i in options.indices) {
            if (i > 0) out.append(',')
            val option = options[i]
            out.append("{\"text\":")
            appendJsonQuoted(out, option.text)
            out.append(",\"voterCount\":")
            out.append(option.voterCount.toString())
            out.append(",\"votePercentage\":")
            out.append(option.votePercentage.toString())
            out.append(",\"isChosen\":")
            out.append(if (option.isChosen) "true" else "false")
            if (option.id.isNotEmpty()) {
                out.append(",\"id\":")
                appendJsonQuoted(out, option.id)
            }
            if (option.authorUserId != 0L) {
                out.append(",\"authorUserId\":")
                out.append(option.authorUserId.toString())
            }
            if (option.additionDate > 0) {
                out.append(",\"additionDate\":")
                out.append(option.additionDate.toString())
            }
            if (option.recentVoterCount > 0) {
                out.append(",\"recentVoterCount\":")
                out.append(option.recentVoterCount.toString())
            }
            if (option.mediaKind.isNotEmpty()) {
                out.append(",\"mediaKind\":")
                appendJsonQuoted(out, option.mediaKind)
            }
            if (option.originalIndex >= 0 && option.originalIndex != i) {
                out.append(",\"originalIndex\":")
                out.append(option.originalIndex.toString())
            }
            out.append('}')
        }
        out.append(']')
    }

    fun reactionsField(
        name: String,
        reactions: List<MessageReactionSummary>,
    ) {
        writeKey(name)
        out.append('[')
        for (i in reactions.indices) {
            if (i > 0) out.append(',')
            val reaction = reactions[i]
            out.append("{\"key\":")
            appendJsonQuoted(out, reaction.key)
            out.append(",\"totalCount\":")
            out.append(reaction.totalCount.toString())
            out.append(",\"isChosen\":")
            out.append(if (reaction.isChosen) "true" else "false")
            out.append(",\"recentSenderIds\":[")
            for (sIdx in reaction.recentSenderIds.indices) {
                if (sIdx > 0) out.append(',')
                out.append(reaction.recentSenderIds[sIdx].toString())
            }
            out.append("]}")
        }
        out.append(']')
    }

    fun finish() {
        out.append('}')
    }

    fun build(): String {
        finish()
        return out.toString()
    }
}

private val CHAT_TYPE_NAMES: Array<String> = ChatType.values().map { it.name }.toTypedArray()

private const val KEY_INVALID = -1
private const val KEY_OTHER = 0
private const val KEY_ID = 1
private const val KEY_IS_PINNED = 2
private const val KEY_CHAT_TYPE = 3
private const val MAX_FAST_LONG_DIGITS = 18

private fun parseJsonObject(text: String): Map<String, Any?>? = (JsonParser.parseOrNull(text) as? JsonValue.JsonObject)?.toPlainValue()

/**
 * Zero-allocation scanner extracting only `id`, `isPinned`, and `chatType`
 * from a chat JSONL line for fast pinned-chat ID discovery.
 */
private class PinnedChatIdScanner(
    private val text: String,
) {
    private var pos = 0
    private var scannedId = 0L
    private var scannedPinned = false
    private var scannedChatTypeValid = true

    fun scanPinnedChatId(): Long? {
        skipWhitespace()
        if (!consume('{')) return null
        skipWhitespace()
        if (consume('}')) return null
        scannedId = 0L
        scannedPinned = false
        scannedChatTypeValid = true
        while (true) {
            skipWhitespace()
            val keyKind = scanKeyKind()
            if (keyKind == KEY_INVALID) return null
            skipWhitespace()
            if (!consume(':')) return null
            skipWhitespace()
            if (!scanFieldValue(keyKind)) return null
            skipWhitespace()
            if (consume('}')) return if (scannedPinned && scannedChatTypeValid) scannedId else null
            if (!consume(',')) return null
        }
    }

    private fun scanFieldValue(keyKind: Int): Boolean =
        when (keyKind) {
            KEY_ID -> scanIdField()
            KEY_IS_PINNED -> scanIsPinnedField()
            KEY_CHAT_TYPE -> scanChatTypeField()
            else -> skipValue()
        }

    private fun scanKeyKind(): Int {
        val openPos = pos
        if (!consume('"')) return KEY_INVALID
        val contentStart = pos
        while (pos < text.length) {
            val ch = text[pos++]
            when {
                ch == '"' -> return classifyKeySlice(contentStart, pos - 1)
                ch == '\\' -> {
                    pos = openPos
                    val decoded = parseString() ?: return KEY_INVALID
                    return classifyKey(decoded)
                }
                ch.code < 0x20 -> return KEY_INVALID
            }
        }
        return KEY_INVALID
    }

    private fun classifyKeySlice(
        start: Int,
        end: Int,
    ): Int {
        val len = end - start
        return when {
            len == 2 && text.regionMatches(start, "id", 0, 2) -> KEY_ID
            len == 8 && text.regionMatches(start, "isPinned", 0, 8) -> KEY_IS_PINNED
            len == 8 && text.regionMatches(start, "chatType", 0, 8) -> KEY_CHAT_TYPE
            else -> KEY_OTHER
        }
    }

    private fun classifyKey(key: String): Int =
        when (key) {
            "id" -> KEY_ID
            "isPinned" -> KEY_IS_PINNED
            "chatType" -> KEY_CHAT_TYPE
            else -> KEY_OTHER
        }

    private fun scanIdField(): Boolean {
        if (pos < text.length && (text[pos] == '-' || text[pos] in '0'..'9')) {
            val parsed = parseLongValue() ?: return false
            scannedId = parsed
            return true
        }
        if (!skipValue()) return false
        scannedId = 0L
        return true
    }

    private fun parseLongValue(): Long? {
        val start = pos
        val negative = consume('-')
        val digitsStart = pos
        var acc = 0L
        while (pos < text.length && text[pos] in '0'..'9') {
            acc = acc * 10L + (text[pos] - '0')
            pos++
        }
        val digitCount = pos - digitsStart
        if (digitCount == 0) return null
        if (digitCount <= MAX_FAST_LONG_DIGITS && (pos >= text.length || !isNumberChar(text[pos]))) {
            return if (negative) -acc else acc
        }
        pos = start
        return parseNumber()?.toLong()
    }

    private fun scanIsPinnedField(): Boolean {
        if (pos < text.length && text[pos] == 't') {
            if (!consumeLiteral("true")) return false
            scannedPinned = true
            return true
        }
        if (pos < text.length && text[pos] == 'f') {
            if (!consumeLiteral("false")) return false
            scannedPinned = false
            return true
        }
        if (!skipValue()) return false
        scannedPinned = false
        return true
    }

    private fun scanChatTypeField(): Boolean {
        if (pos < text.length && text[pos] == '"') {
            return scanChatTypeString()
        }
        if (!skipValue()) return false
        scannedChatTypeValid = true
        return true
    }

    private fun scanChatTypeString(): Boolean {
        val openPos = pos
        if (!consume('"')) return false
        val contentStart = pos
        while (pos < text.length) {
            val ch = text[pos++]
            when {
                ch == '"' -> {
                    scannedChatTypeValid = isValidChatTypeSlice(contentStart, pos - 1)
                    return true
                }
                ch == '\\' -> {
                    pos = openPos
                    val decoded = parseString() ?: return false
                    scannedChatTypeValid = CHAT_TYPE_NAMES.any { it == decoded }
                    return true
                }
                ch.code < 0x20 -> return false
            }
        }
        return false
    }

    private fun isValidChatTypeSlice(
        start: Int,
        end: Int,
    ): Boolean {
        val len = end - start
        for (name in CHAT_TYPE_NAMES) {
            if (name.length == len && text.regionMatches(start, name, 0, len)) {
                return true
            }
        }
        return false
    }

    private fun skipValue(): Boolean {
        skipWhitespace()
        if (pos >= text.length) return false
        return when (text[pos]) {
            '"' -> skipString()
            '{' -> skipObject()
            '[' -> skipArray()
            't' -> consumeLiteral("true")
            'f' -> consumeLiteral("false")
            'n' -> consumeLiteral("null")
            '-', in '0'..'9' -> skipNumber()
            else -> false
        }
    }

    private fun skipObject(): Boolean {
        if (!consume('{')) return false
        skipWhitespace()
        if (consume('}')) return true
        while (true) {
            skipWhitespace()
            if (!skipString()) return false
            skipWhitespace()
            if (!consume(':')) return false
            if (!skipValue()) return false
            skipWhitespace()
            if (consume('}')) return true
            if (!consume(',')) return false
        }
    }

    private fun skipArray(): Boolean {
        if (!consume('[')) return false
        skipWhitespace()
        if (consume(']')) return true
        while (true) {
            if (!skipValue()) return false
            skipWhitespace()
            if (consume(']')) return true
            if (!consume(',')) return false
        }
    }

    private fun skipString(): Boolean {
        if (!consume('"')) return false
        while (pos < text.length) {
            val ch = text[pos++]
            when {
                ch == '"' -> return true
                ch == '\\' -> if (!skipEscape()) return false
                ch.code < 0x20 -> return false
            }
        }
        return false
    }

    private fun skipEscape(): Boolean {
        if (pos >= text.length) return false
        return when (text[pos++]) {
            '"', '\\', '/', 'b', 'f', 'n', 'r', 't' -> true
            'u' -> skipUnicodeEscape()
            else -> false
        }
    }

    private fun skipUnicodeEscape(): Boolean {
        if (pos + 4 > text.length) return false
        for (i in 0 until 4) {
            if (!isHexDigit(text[pos + i])) return false
        }
        pos += 4
        return true
    }

    private fun isHexDigit(ch: Char): Boolean = ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F'

    private fun skipNumber(): Boolean {
        val start = pos
        consume('-')
        val digitsStart = pos
        while (pos < text.length && text[pos] in '0'..'9') {
            pos++
        }
        if (pos > digitsStart && (pos >= text.length || !isNumberChar(text[pos]))) {
            return true
        }
        pos = start
        return parseNumber() != null
    }

    private fun consumeLiteral(word: String): Boolean {
        if (text.startsWith(word, pos)) {
            pos += word.length
            return true
        }
        return false
    }

    private fun parseNumber(): Number? {
        val start = pos
        if (pos < text.length && text[pos] == '-') pos++
        while (pos < text.length && isNumberChar(text[pos])) {
            pos++
        }
        val raw = text.substring(start, pos)
        if (raw.isEmpty() || raw == "-") return null
        return if (raw.contains('.') || raw.contains('e') || raw.contains('E')) {
            raw.toDoubleOrNull() ?: return null
        } else {
            raw.toLongOrNull() ?: raw.toDoubleOrNull() ?: return null
        }
    }

    private fun isNumberChar(ch: Char): Boolean = ch in '0'..'9' || ch == '.' || ch == 'e' || ch == 'E' || ch == '+' || ch == '-'

    private fun parseString(): String? {
        if (!consume('"')) return null
        val out = StringBuilder()
        while (pos < text.length) {
            val ch = text[pos++]
            when (ch) {
                '"' -> return out.toString()
                '\\' -> {
                    if (!appendEscape(out)) return null
                }
                else -> {
                    if (ch.code < 0x20) return null
                    out.append(ch)
                }
            }
        }
        return null
    }

    /** Consume one `\x` escape after the backslash and append its char. False when malformed. */
    private fun appendEscape(out: StringBuilder): Boolean {
        if (pos >= text.length) return false
        when (val esc = text[pos++]) {
            '"' -> out.append('"')
            '\\' -> out.append('\\')
            '/' -> out.append('/')
            'b' -> out.append('\b')
            'f' -> out.append('\u000C')
            'n' -> out.append('\n')
            'r' -> out.append('\r')
            't' -> out.append('\t')
            'u' -> {
                if (pos + 4 > text.length) return false
                val hex = text.substring(pos, pos + 4)
                val code = hex.toIntOrNull(16) ?: return false
                pos += 4
                out.append(code.toChar())
            }
            else -> return false
        }
        return true
    }

    private fun skipWhitespace() {
        while (pos < text.length && text[pos] in " \t\n\r") pos++
    }

    private fun consume(expected: Char): Boolean {
        if (pos < text.length && text[pos] == expected) {
            pos++
            return true
        }
        return false
    }
}

private fun fieldString(
    fields: Map<String, Any?>,
    name: String,
    default: String,
): String = fields[name] as? String ?: default

private fun fieldLong(
    fields: Map<String, Any?>,
    name: String,
    default: Long,
): Long = (fields[name] as? Number)?.toLong() ?: default

private fun fieldInt(
    fields: Map<String, Any?>,
    name: String,
    default: Int,
): Int = (fields[name] as? Number)?.toInt() ?: default

private fun fieldDouble(
    fields: Map<String, Any?>,
    name: String,
    default: Double,
): Double = (fields[name] as? Number)?.toDouble() ?: default

private fun fieldBoolean(
    fields: Map<String, Any?>,
    name: String,
    default: Boolean,
): Boolean = fields[name] as? Boolean ?: default

private fun fieldStringList(
    fields: Map<String, Any?>,
    name: String,
): List<String> = (fields[name] as? List<*>)?.filterIsInstance<String>() ?: emptyList()

private fun fieldLongList(
    fields: Map<String, Any?>,
    name: String,
): List<Long> = (fields[name] as? List<*>)?.mapNotNull { (it as? Number)?.toLong() } ?: emptyList()

private fun fieldReactions(
    fields: Map<String, Any?>,
    name: String,
): List<MessageReactionSummary> {
    val raw = fields[name] as? List<*> ?: return emptyList()
    return raw.mapNotNull { item ->
        when (item) {
            is Map<*, *> -> {
                val key = (item["key"] as? String).orEmpty()
                if (key.isBlank()) {
                    null
                } else {
                    val count = ((item["totalCount"] as? Number)?.toInt() ?: 1).coerceAtLeast(1)
                    val chosen = item["isChosen"] as? Boolean ?: false
                    val senders =
                        (item["recentSenderIds"] as? List<*>)
                            ?.mapNotNull { (it as? Number)?.toLong() }
                            ?: emptyList()
                    MessageReactionSummary(
                        key = key,
                        totalCount = count,
                        isChosen = chosen,
                        recentSenderIds = senders,
                    )
                }
            }
            is String -> {
                if (item.isBlank()) {
                    null
                } else {
                    MessageReactionSummary(
                        key = item,
                        totalCount = 1,
                        isChosen = false,
                        recentSenderIds = emptyList(),
                    )
                }
            }
            else -> null
        }
    }
}

private fun fieldPollOptions(
    fields: Map<String, Any?>,
    name: String,
): List<PollOption> {
    val raw = fields[name] as? List<*> ?: return emptyList()
    return raw.mapNotNull { item ->
        val obj = item as? Map<*, *> ?: return@mapNotNull null

        @Suppress("UNCHECKED_CAST")
        val typed = obj as Map<String, Any?>
        PollOption(
            text = fieldString(typed, "text", ""),
            voterCount = fieldInt(typed, "voterCount", 0),
            votePercentage = fieldInt(typed, "votePercentage", 0),
            isChosen = fieldBoolean(typed, "isChosen", false),
            id = fieldString(typed, "id", ""),
            authorUserId = fieldLong(typed, "authorUserId", 0L),
            additionDate = fieldInt(typed, "additionDate", 0),
            recentVoterCount = fieldInt(typed, "recentVoterCount", 0),
            mediaKind = fieldString(typed, "mediaKind", ""),
            originalIndex = fieldInt(typed, "originalIndex", -1),
        )
    }
}

/** Encode/decode for one-line JSON snapshots. Decode returns null on malformed input. */
object ChatCacheCodec {
    fun encodeChat(chat: CachedChat): String {
        val sb = StringBuilder(256)
        encodeChatTo(chat, sb)
        return sb.toString()
    }

    fun encodeChatTo(
        chat: CachedChat,
        out: Appendable,
    ) {
        val w = JsonObjectWriter(out)
        writeCoreChatFields(
            w = w,
            id = chat.id,
            title = chat.title,
            lastMessage = chat.lastMessage,
            time = chat.time,
            unreadCount = chat.unreadCount,
            chatType = chat.chatType,
            avatarLetters = chat.avatarLetters,
            isPinned = chat.isPinned,
            avatarFileId = chat.avatarFileId,
            isMuted = chat.isMuted,
            draftText = chat.draftText,
            pinnedMessageIds = chat.pinnedMessageIds,
            isArchived = chat.isArchived,
            folderName = chat.folderName,
            order = chat.order,
            lastMessageDate = chat.lastMessageDate,
            lastMessageId = chat.lastMessageId,
            isMarkedUnread = chat.isMarkedUnread,
            avatarPath = chat.avatarPath,
            folderPositions = chat.folderPositions,
            unreadMentionCount = chat.unreadMentionCount,
            unreadReactionCount = chat.unreadReactionCount,
            unreadPollVoteCount = chat.unreadPollVoteCount,
            blockListState = chat.blockListState,
            verificationWarningState = chat.verificationWarningState,
            restrictionState = chat.restrictionState,
            paidMessageStarCount = chat.paidMessageStarCount,
            isInaccessibleUser = chat.isInaccessibleUser,
            isDeletedAccount = chat.isDeletedAccount,
        )
        chat.secondaryMetadata?.let { writeSecondaryMetadataFields(w, it) }
        w.finish()
    }

    fun encodeChatModel(chat: ChatModel): String {
        val sb = StringBuilder(256)
        encodeChatModelTo(chat, sb)
        return sb.toString()
    }

    fun encodeChatModelTo(
        chat: ChatModel,
        out: Appendable,
    ) {
        val w = JsonObjectWriter(out)
        writeCoreChatFields(
            w = w,
            id = chat.id,
            title = chat.title,
            lastMessage = chat.lastMessage,
            time = chat.time,
            unreadCount = chat.unreadCount,
            chatType = chat.chatType,
            avatarLetters = chat.avatarLetters,
            isPinned = chat.isPinned,
            avatarFileId = chat.avatarFileId,
            isMuted = chat.isMuted,
            draftText = chat.draftText,
            pinnedMessageIds = chat.pinnedMessageIds,
            isArchived = chat.isArchived,
            folderName = chat.folderName,
            order = chat.order,
            lastMessageDate = chat.lastMessageDate,
            lastMessageId = chat.lastMessageId,
            isMarkedUnread = chat.isMarkedUnread,
            avatarPath = chat.avatarPath,
            folderPositions = chat.folderPositions,
            unreadMentionCount = chat.unreadMentionCount,
            unreadReactionCount = chat.unreadReactionCount,
            unreadPollVoteCount = chat.unreadPollVoteCount,
            blockListState = chat.blockListState,
            verificationWarningState = chat.verificationWarningState,
            restrictionState = chat.restrictionState,
            paidMessageStarCount = chat.paidMessageStarCount,
            isInaccessibleUser = chat.isInaccessibleUser,
            isDeletedAccount = chat.isDeletedAccount,
        )
        chat.secondaryMetadata?.let { writeSecondaryMetadataFields(w, it) }
        w.finish()
    }

    fun decodeChat(line: String): CachedChat? = ChatCacheStreamDecoder.decodeChat(line)

    fun decodePinnedChatId(line: String): Long? = PinnedChatIdScanner(line).scanPinnedChatId()

    fun encodeMessage(message: CachedMessage): String {
        val sb = StringBuilder(256)
        encodeMessageTo(message, sb)
        return sb.toString()
    }

    fun encodeMessageTo(
        message: CachedMessage,
        out: Appendable,
    ) {
        val w = JsonObjectWriter(out)
        w.longField("id", message.id)
        w.longField("chatId", message.chatId)
        w.stringField("senderName", message.senderName)
        w.longField("senderUserId", message.senderUserId)
        w.stringField("text", message.text)
        w.stringField("time", message.time)
        w.booleanField("isOutbound", message.isOutbound)
        w.stringField("status", message.status.name)
        w.stringField("mediaType", message.mediaType.name)
        w.stringField("mediaCaption", message.mediaCaption)
        w.intField("mediaFileId", message.mediaFileId)
        w.intField("durationSeconds", message.durationSeconds)
        w.doubleField("latitude", message.latitude)
        w.doubleField("longitude", message.longitude)
        w.stringField("stickerEmoji", message.stickerEmoji)
        w.booleanField("isPremiumSticker", message.isPremiumSticker)
        w.longField("replyToMessageId", message.replyToMessageId)
        w.stringField("replyToPreview", message.replyToPreview)
        w.booleanField("isEdited", message.isEdited)
        w.booleanField("isPinned", message.isPinned)
        w.reactionsField("reactions", message.reactions)
        w.booleanField("canGetAddedReactions", message.canGetAddedReactions)
        w.stringField("forwardedFrom", message.forwardedFrom)
        w.longField("forwardSourceChatId", message.forwardSourceChatId)
        w.longField("forwardSourceMessageId", message.forwardSourceMessageId)
        w.longField("forwardOriginUserId", message.forwardOriginUserId)
        w.stringField("pollQuestion", message.pollQuestion)
        w.pollOptionsField("pollOptions", message.pollOptions)
        w.booleanField("pollIsAnonymous", message.pollIsAnonymous)
        w.booleanField("pollIsClosed", message.pollIsClosed)
        w.intField("pollTotalVoters", message.pollTotalVoters)
        w.booleanField("pollIsQuiz", message.pollIsQuiz)
        w.intField("pollCorrectOptionIndex", message.pollCorrectOptionIndex)
        w.stringField("pollExplanation", message.pollExplanation)
        w.booleanField("pollAllowsMultipleAnswers", message.pollAllowsMultipleAnswers)
        w.booleanField("pollMembersOnly", message.pollMembersOnly)
        w.stringField("pollVoteRestriction", message.pollVoteRestriction)
        w.stringField("pollCountryCodes", message.pollCountryCodes)
        w.booleanField("pollAllowsRevoting", message.pollAllowsRevoting)
        w.booleanField("pollCanGetVoters", message.pollCanGetVoters)
        w.booleanField("pollResultsHidden", message.pollResultsHidden)
        w.intField("pollCloseDate", message.pollCloseDate)
        w.booleanField("pollCanAddOption", message.pollCanAddOption)
        w.stringField("pollDescription", message.pollDescription)
        w.stringField("pollMediaKind", message.pollMediaKind)
        w.doubleField("locationAccuracyMeters", message.locationAccuracyMeters)
        w.intField("videoStartTimestampSeconds", message.videoStartTimestampSeconds)
        w.booleanField("voiceNoteListened", message.voiceNoteListened)
        w.booleanField("videoNoteViewed", message.videoNoteViewed)
        w.booleanField("videoSupportsStreaming", message.videoSupportsStreaming)
        w.booleanField("videoHasStickers", message.videoHasStickers)
        w.intField("liveHeadingDegrees", message.liveHeadingDegrees)
        w.intField("liveProximityRadiusMeters", message.liveProximityRadiusMeters)
        w.booleanField("invoiceNeedShippingAddress", message.invoiceNeedShippingAddress)
        w.longField("messageThreadId", message.messageThreadId)
        w.intField("selfDestructSeconds", message.selfDestructSeconds)
        w.stringField("transcript", message.transcript)
        w.longField("starCount", message.starCount)
        w.booleanField("isPaidMediaLocked", message.isPaidMediaLocked)
        w.stringField("mediaMimeType", message.mediaMimeType)
        w.stringField("stickerFormat", message.stickerFormat)
        w.booleanField("hasBotButtons", message.hasBotButtons)
        w.stringField("mediaFilePath", message.mediaFilePath ?: "")
        w.longField("effectId", message.effectId)
        w.stringField("effectEmoji", message.effectEmoji)
        w.booleanField("effectIsPremium", message.effectIsPremium)
        w.stringField("venueTitle", message.venueTitle)
        w.stringField("venueAddress", message.venueAddress)
        w.stringField("venueType", message.venueType)
        w.booleanField("hasSpoiler", message.hasSpoiler)
        w.booleanField("isViewOnce", message.isViewOnce)
        w.booleanField("isExpiredMedia", message.isExpiredMedia)
        w.intField("dateSeconds", message.dateSeconds)
        w.finish()
    }

    fun decodeMessage(line: String): CachedMessage? {
        val fields = parseJsonObject(line) ?: return null
        val status =
            try {
                MessageStatus.valueOf(fieldString(fields, "status", MessageStatus.SENT.name))
            } catch (_: IllegalArgumentException) {
                return null
            }
        val mediaType =
            try {
                MediaType.valueOf(fieldString(fields, "mediaType", MediaType.NONE.name))
            } catch (_: IllegalArgumentException) {
                return null
            }
        return CachedMessage(
            id = fieldLong(fields, "id", 0L),
            chatId = fieldLong(fields, "chatId", 0L),
            senderName = fieldString(fields, "senderName", ""),
            senderUserId = fieldLong(fields, "senderUserId", 0L),
            text = fieldString(fields, "text", ""),
            time = fieldString(fields, "time", ""),
            isOutbound = fieldBoolean(fields, "isOutbound", false),
            status = status,
            mediaType = mediaType,
            mediaCaption = fieldString(fields, "mediaCaption", ""),
            mediaFileId = fieldInt(fields, "mediaFileId", 0),
            durationSeconds = fieldInt(fields, "durationSeconds", 0),
            latitude = fieldDouble(fields, "latitude", 0.0),
            longitude = fieldDouble(fields, "longitude", 0.0),
            stickerEmoji = fieldString(fields, "stickerEmoji", ""),
            isPremiumSticker = fieldBoolean(fields, "isPremiumSticker", false),
            replyToMessageId = fieldLong(fields, "replyToMessageId", 0L),
            replyToPreview = fieldString(fields, "replyToPreview", ""),
            isEdited = fieldBoolean(fields, "isEdited", false),
            isPinned = fieldBoolean(fields, "isPinned", false),
            reactions = fieldReactions(fields, "reactions"),
            canGetAddedReactions = fieldBoolean(fields, "canGetAddedReactions", false),
            forwardedFrom = fieldString(fields, "forwardedFrom", ""),
            forwardSourceChatId = fieldLong(fields, "forwardSourceChatId", 0L),
            forwardSourceMessageId = fieldLong(fields, "forwardSourceMessageId", 0L),
            forwardOriginUserId = fieldLong(fields, "forwardOriginUserId", 0L),
            pollQuestion = fieldString(fields, "pollQuestion", ""),
            pollOptions = fieldPollOptions(fields, "pollOptions"),
            pollIsAnonymous = fieldBoolean(fields, "pollIsAnonymous", true),
            pollIsClosed = fieldBoolean(fields, "pollIsClosed", false),
            pollTotalVoters = fieldInt(fields, "pollTotalVoters", 0),
            pollIsQuiz = fieldBoolean(fields, "pollIsQuiz", false),
            pollCorrectOptionIndex = fieldInt(fields, "pollCorrectOptionIndex", -1),
            pollExplanation = fieldString(fields, "pollExplanation", ""),
            pollAllowsMultipleAnswers = fieldBoolean(fields, "pollAllowsMultipleAnswers", false),
            pollMembersOnly = fieldBoolean(fields, "pollMembersOnly", false),
            pollVoteRestriction = fieldString(fields, "pollVoteRestriction", ""),
            pollCountryCodes = fieldString(fields, "pollCountryCodes", ""),
            pollAllowsRevoting = fieldBoolean(fields, "pollAllowsRevoting", false),
            pollCanGetVoters = fieldBoolean(fields, "pollCanGetVoters", false),
            pollResultsHidden = fieldBoolean(fields, "pollResultsHidden", false),
            pollCloseDate = fieldInt(fields, "pollCloseDate", 0),
            pollCanAddOption = fieldBoolean(fields, "pollCanAddOption", false),
            pollDescription = fieldString(fields, "pollDescription", ""),
            pollMediaKind = fieldString(fields, "pollMediaKind", ""), videoStartTimestampSeconds = fieldInt(fields, "videoStartTimestampSeconds", 0),
            locationAccuracyMeters = fieldDouble(fields, "locationAccuracyMeters", 0.0),
            messageThreadId = fieldLong(fields, "messageThreadId", 0L),
            selfDestructSeconds = fieldInt(fields, "selfDestructSeconds", 0),
            transcript = fieldString(fields, "transcript", ""), voiceNoteListened = fieldBoolean(fields, "voiceNoteListened", false),
            starCount = fieldLong(fields, "starCount", 0L), liveProximityRadiusMeters = fieldInt(fields, "liveProximityRadiusMeters", 0),
            invoiceNeedShippingAddress = fieldBoolean(fields, "invoiceNeedShippingAddress", false),
            isPaidMediaLocked = fieldBoolean(fields, "isPaidMediaLocked", false),
            mediaMimeType = fieldString(fields, "mediaMimeType", ""),
            stickerFormat = fieldString(fields, "stickerFormat", ""),
            hasBotButtons = fieldBoolean(fields, "hasBotButtons", false),
            mediaFilePath = fieldString(fields, "mediaFilePath", "").ifBlank { null },
            effectId = fieldLong(fields, "effectId", 0L),
            effectEmoji = fieldString(fields, "effectEmoji", ""),
            effectIsPremium = fieldBoolean(fields, "effectIsPremium", false),
            venueTitle = fieldString(fields, "venueTitle", ""),
            venueAddress = fieldString(fields, "venueAddress", ""),
            venueType = fieldString(fields, "venueType", ""),
            hasSpoiler = fieldBoolean(fields, "hasSpoiler", false), liveHeadingDegrees = fieldInt(fields, "liveHeadingDegrees", 0),
            isViewOnce = fieldBoolean(fields, "isViewOnce", false),
            isExpiredMedia = fieldBoolean(fields, "isExpiredMedia", false),
            dateSeconds = fieldInt(fields, "dateSeconds", 0), videoNoteViewed = fieldBoolean(fields, "videoNoteViewed", false),
            videoSupportsStreaming = fieldBoolean(fields, "videoSupportsStreaming", false), videoHasStickers = fieldBoolean(fields, "videoHasStickers", false),
        )
    }
}

/**
 * File-backed persistent chat cache.
 *
 * The root dir is injected so the store stays free of Android: on
 * the phone `TelegramManager` will pass
 * `StorageManager.getCacheDirectory(context)` (the SD cache dir when
 * SD storage is selected, internal otherwise — the same dir the
 * media cache already migrates to). Tests pass a temp dir.
 *
 * Threading: the store does plain blocking file I/O; callers run it
 * off the main thread (the `TelegramManager` wiring will use
 * `Dispatchers.IO`, like `clearMediaCache` does). All reads are
 * failure-tolerant: a missing or unreadable file reads as empty, a
 * corrupt line is skipped, and no read ever throws.
 */
open class ChatCacheStore(
    private val rootDir: File,
    private val canWriteSnapshot: () -> Boolean = { true },
) {
    private val chatsFile: File get() = File(rootDir, CHATS_FILE)
    private val messagesDir: File get() = File(rootDir, MESSAGES_DIR)
    private val metaFile: File get() = File(rootDir, META_FILE)

    /** Snapshot the whole chat list (replaces the previous snapshot atomically). */
    fun saveChats(chats: List<CachedChat>) {
        saveChats(chats.asSequence())
    }

    /** Stream-snapshot the whole chat list without allocating an intermediate line list. */
    open fun saveChats(chats: Sequence<CachedChat>) {
        if (!canWriteSnapshot()) throw IOException("Selected SD cache unavailable; snapshot left unchanged")
        val pinnedIds = HashSet<Long>()
        writeAtomically(chatsFile) { writer ->
            for (chat in chats) {
                if (chat.isPinned) pinnedIds.add(chat.id)
                ChatCacheCodec.encodeChatTo(chat, writer)
                writer.newLine()
            }
        }
        storePinnedIdsSnapshot(pinnedIds)
    }

    /** Stream-snapshot [ChatModel]s directly to `chats.jsonl` without intermediate [CachedChat] wrappers. */
    open fun saveChatModels(chats: Iterable<ChatModel>) {
        if (!canWriteSnapshot()) throw IOException("Selected SD cache unavailable; snapshot left unchanged")
        writeAtomically(chatsFile) { writer ->
            for (chat in chats) {
                ChatCacheCodec.encodeChatModelTo(chat, writer)
                writer.newLine()
            }
        }
    }

    /** The cached chat list, in saved order; empty when nothing was ever saved. */
    fun loadChats(): List<CachedChat> {
        return try {
            val file = chatsFile
            if (!file.isFile) {
                cachedPinnedIds = null
                return emptyList()
            }
            val lastModified = file.lastModified()
            val length = file.length()
            val pinnedIds = HashSet<Long>()
            val chats =
                file.useLines(Charsets.UTF_8) { lines ->
                    lines.mapNotNull { line ->
                        if (line.isBlank()) {
                            null
                        } else {
                            ChatCacheCodec.decodeChat(line)?.also { chat ->
                                if (chat.isPinned) pinnedIds.add(chat.id)
                            }
                        }
                    }.toList()
                }
            if (file.lastModified() == lastModified && file.length() == length) {
                cachedPinnedIds = PinnedIdsSnapshot(lastModified, length, pinnedIds)
            }
            chats
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Snapshot one chat's messages (replaces the previous snapshot atomically). */
    fun saveMessages(
        chatId: Long,
        messages: List<CachedMessage>,
    ) {
        saveMessages(chatId, messages.asSequence())
    }

    /** Stream-snapshot one chat's messages without allocating an intermediate line list. */
    fun saveMessages(
        chatId: Long,
        messages: Sequence<CachedMessage>,
    ) {
        if (!canWriteSnapshot()) throw IOException("Selected SD cache unavailable; snapshot left unchanged")
        writeAtomically(messagesFile(chatId)) { writer ->
            for (message in messages) {
                ChatCacheCodec.encodeMessageTo(message, writer)
                writer.newLine()
            }
        }
    }

    /** The cached messages for one chat, in saved order; empty when nothing was saved. */
    fun loadMessages(chatId: Long): List<CachedMessage> {
        val file = messagesFile(chatId)
        return try {
            if (!file.isFile) return emptyList()
            file.useLines(Charsets.UTF_8) { lines ->
                lines.mapNotNull { line ->
                    if (line.isBlank()) null else ChatCacheCodec.decodeMessage(line)
                }.toList()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * The last [limit] cached messages for one chat, in saved order.
     * Streams the JSONL file with a bounded ring buffer and decodes
     * only the retained tail lines so cold-start restore stays O(limit)
     * in memory regardless of total file length.
     */
    fun loadMessagesTail(
        chatId: Long,
        limit: Int,
    ): List<CachedMessage> {
        val file = messagesFile(chatId)
        return try {
            if (limit <= 0 || !file.isFile) {
                emptyList()
            } else {
                readTailLines(file, limit).mapNotNull { ChatCacheCodec.decodeMessage(it) }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Forget one chat's cached messages. Returns true when a file was removed. */
    fun deleteChat(chatId: Long): Boolean =
        try {
            messagesFile(chatId).delete()
        } catch (_: Exception) {
            false
        }

    /** Mark a chat's messages as recently used (drives LRU eviction). */
    fun touchChat(chatId: Long) {
        try {
            messagesFile(chatId).setLastModified(System.currentTimeMillis())
        } catch (ignored: Exception) {
        }
    }

    /**
     * Total bytes this cache occupies on disk. Only the entries
     * the cache owns are counted: the primary slot's root is the
     * whole app cache dir (B12 slice 3), which also holds media
     * files and the later slots' cache subdirectories — counting
     * those would charge another account's chats (and media)
     * against this slot's cap and evict its messages for them.
     */
    fun totalBytes(): Long =
        try {
            var total = 0L
            listOf(chatsFile, metaFile).forEach { file ->
                if (file.isFile) total += file.length()
            }
            if (messagesDir.isDirectory) {
                messagesDir.walkTopDown().forEach { file ->
                    if (file.isFile) total += file.length()
                }
            }
            total
        } catch (_: Exception) {
            0L
        }

    private data class PinnedIdsSnapshot(
        val lastModified: Long,
        val length: Long,
        val pinnedIds: Set<Long>,
    )

    @Volatile
    private var cachedMaxBytes: Long = -1L

    @Volatile
    private var cachedPinnedIds: PinnedIdsSnapshot? = null

    /** The configured size cap, read from `meta.json` once and cached in memory (default when absent or corrupt). */
    fun getMaxBytes(): Long {
        val cached = cachedMaxBytes
        if (cached >= 0L) return cached
        val resolved =
            try {
                if (!metaFile.isFile) {
                    ChatCacheLimits.DEFAULT_MAX_BYTES
                } else {
                    val fields = parseJsonObject(metaFile.readText(Charsets.UTF_8))
                    if (fields == null) {
                        ChatCacheLimits.DEFAULT_MAX_BYTES
                    } else {
                        fieldLong(fields, "maxBytes", ChatCacheLimits.DEFAULT_MAX_BYTES).coerceAtLeast(0L)
                    }
                }
            } catch (_: Exception) {
                ChatCacheLimits.DEFAULT_MAX_BYTES
            }
        cachedMaxBytes = resolved
        return resolved
    }

    /**
     * Set the size cap and persist it. The store keeps the value as
     * given (floored at 0) — the [ChatCacheLimits] min/max band is a
     * Settings-UI policy, not a store rule, so tests and tooling can
     * use small caps. Returns the stored value. Does not itself
     * evict — call [enforceLimit] after changing the cap to shrink
     * to it.
     */
    fun setMaxBytes(bytes: Long): Long {
        val stored = bytes.coerceAtLeast(0L)
        cachedMaxBytes = stored
        val text = "{\"version\":1,\"maxBytes\":$stored}"
        try {
            writeAtomically(metaFile) { writer ->
                writer.write(text)
                writer.newLine()
            }
        } catch (ignored: Exception) {
        }
        return stored
    }

    /**
     * Shrink the cache to the configured cap. Deletes the
     * oldest-accessed unpinned chat's messages first; pinned chats'
     * messages and the chat list are never evicted. Returns the bytes
     * freed (0 when already under the cap).
     */
    open fun enforceLimit(): Long {
        val maxBytes = getMaxBytes()
        var total = totalBytes()
        if (total <= maxBytes) return 0L
        val pinnedIds = loadPinnedChatIds()
        val candidates =
            try {
                val dir = messagesDir
                if (!dir.isDirectory) return 0L
                (dir.listFiles() ?: emptyArray())
                    .filter { it.isFile && it.name.endsWith(MESSAGES_SUFFIX) }
                    .mapNotNull { file ->
                        val chatId = file.name.removeSuffix(MESSAGES_SUFFIX).toLongOrNull() ?: return@mapNotNull null
                        if (chatId in pinnedIds) null else file
                    }.sortedBy { it.lastModified() }
            } catch (_: Exception) {
                return 0L
            }
        var freed = 0L
        for (file in candidates) {
            if (total <= maxBytes) break
            val size =
                try {
                    file.length()
                } catch (_: Exception) {
                    0L
                }
            if (file.delete()) {
                freed += size
                total -= size
            }
        }
        return freed
    }

    /**
     * Remove every cached file (chat list, messages, meta). Only
     * the owned entries go: the primary slot's root is the whole
     * app cache dir, so deleting the root recursively would wipe
     * media and the other accounts' caches with it (B12 slice 3).
     */
    fun clear() {
        cachedMaxBytes = -1L
        cachedPinnedIds = null
        try {
            chatsFile.delete()
            metaFile.delete()
            messagesDir.deleteRecursively()
        } catch (ignored: Exception) {
        }
    }

    private fun messagesFile(chatId: Long): File = File(messagesDir, "$chatId$MESSAGES_SUFFIX")

    private fun readTailLines(
        file: File,
        limit: Int,
    ): ArrayDeque<String> {
        val tail = ArrayDeque<String>(limit.coerceAtMost(MAX_TAIL_INITIAL_CAPACITY))
        file.useLines(Charsets.UTF_8) { lines ->
            for (line in lines) {
                if (line.isBlank()) continue
                if (tail.size == limit) {
                    tail.removeFirst()
                }
                tail.addLast(line)
            }
        }
        return tail
    }

    private fun storePinnedIdsSnapshot(pinnedIds: Set<Long>) {
        val file = chatsFile
        if (file.isFile) {
            cachedPinnedIds = PinnedIdsSnapshot(file.lastModified(), file.length(), pinnedIds)
        }
    }

    private fun loadPinnedChatIds(): Set<Long> =
        try {
            val file = chatsFile
            if (!file.isFile) {
                cachedPinnedIds = null
                emptySet()
            } else {
                val lastModified = file.lastModified()
                val length = file.length()
                val cached = cachedPinnedIds
                if (cached != null && cached.lastModified == lastModified && cached.length == length) {
                    cached.pinnedIds
                } else {
                    val pinnedIds =
                        file.useLines(Charsets.UTF_8) { lines ->
                            lines.mapNotNull { line ->
                                if (line.isBlank()) null else ChatCacheCodec.decodePinnedChatId(line)
                            }.toSet()
                        }
                    if (file.lastModified() == lastModified && file.length() == length) {
                        cachedPinnedIds = PinnedIdsSnapshot(lastModified, length, pinnedIds)
                    }
                    pinnedIds
                }
            }
        } catch (_: Exception) {
            emptySet()
        }

    private fun writeAtomically(
        target: File,
        block: (BufferedWriter) -> Unit,
    ) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, "${target.name}.tmp")
        try {
            tmp.bufferedWriter(Charsets.UTF_8).use(block)
            if (!tmp.renameTo(target)) {
                // Never delete the last good snapshot to force a replacement.
                // A failed rename must be visible to the caller so it can retry.
                throw IOException("Unable to replace cache snapshot: ${target.name}")
            }
        } catch (t: Throwable) {
            tmp.delete()
            throw t
        }
    }

    companion object {
        internal const val CHATS_FILE = "chats.jsonl"
        internal const val MESSAGES_DIR = "messages"
        private const val MESSAGES_SUFFIX = ".jsonl"
        internal const val META_FILE = "meta.json"
        private const val MAX_TAIL_INITIAL_CAPACITY = 1024

        /**
         * True when [name] is a file or directory the chat cache owns
         * under its root. The media-cache cleaner skips these: the
         * chat cache is persistent by design (bug (b)) and must
         * survive Settings "Clear cache" / Keep-Media — TDLib re-syncs
         * it, but only the size cap (or a future explicit clear)
         * should drop it.
         */
        internal fun ownsEntry(name: String): Boolean =
            name == CHATS_FILE ||
                name == MESSAGES_DIR ||
                name == META_FILE ||
                // B12 slice 3: later accounts' cache subdirectories
                // (AccountSlotPolicy.chatCacheDirName) survive the
                // media-cache clear like the primary cache does.
                name == "chatcache-acct2" ||
                name == "chatcache-acct3"
    }
}

@Suppress("LongParameterList")
private fun writeCoreChatFields(
    w: JsonObjectWriter,
    id: Long,
    title: String,
    lastMessage: String,
    time: String,
    unreadCount: Int,
    chatType: ChatType,
    avatarLetters: String,
    isPinned: Boolean,
    avatarFileId: Int,
    isMuted: Boolean,
    draftText: String,
    pinnedMessageIds: List<Long>,
    isArchived: Boolean,
    folderName: String,
    order: Long,
    lastMessageDate: Long,
    lastMessageId: Long,
    isMarkedUnread: Boolean,
    avatarPath: String?,
    folderPositions: Map<Int, ChatFolderPosition>,
    unreadMentionCount: Int,
    unreadReactionCount: Int,
    unreadPollVoteCount: Int,
    blockListState: Int,
    verificationWarningState: Int,
    restrictionState: Int,
    paidMessageStarCount: Long,
    isInaccessibleUser: Boolean,
    isDeletedAccount: Boolean,
) {
    w.longField("id", id)
    w.stringField("title", title)
    w.stringField("lastMessage", lastMessage)
    w.stringField("time", time)
    w.nonZeroIntField("unreadCount", unreadCount)
    w.nonZeroIntField("unreadMentionCount", unreadMentionCount)
    w.nonZeroIntField("unreadReactionCount", unreadReactionCount)
    w.nonZeroIntField("unreadPollVoteCount", unreadPollVoteCount)
    w.nonZeroIntField("blockListState", blockListState)
    w.nonZeroIntField("verificationWarningState", verificationWarningState)
    w.nonZeroIntField("restrictionState", restrictionState)
    w.nonZeroLongField("paidMessageStarCount", paidMessageStarCount)
    w.trueBooleanField("isInaccessibleUser", isInaccessibleUser)
    w.trueBooleanField("isDeletedAccount", isDeletedAccount)
    w.stringField("chatType", chatType.name)
    w.stringField("avatarLetters", avatarLetters)
    w.trueBooleanField("isPinned", isPinned)
    w.nonZeroIntField("avatarFileId", avatarFileId)
    w.trueBooleanField("isMuted", isMuted)
    w.nonEmptyStringField("draftText", draftText)
    w.nonEmptyLongListField("pinnedMessageIds", pinnedMessageIds)
    w.trueBooleanField("isArchived", isArchived)
    w.nonEmptyStringField("folderName", folderName)
    w.nonZeroLongField("order", order)
    w.nonZeroLongField("lastMessageDate", lastMessageDate)
    w.nonZeroLongField("lastMessageId", lastMessageId)
    w.trueBooleanField("isMarkedUnread", isMarkedUnread)
    w.nonBlankStringField("avatarPath", avatarPath)
    if (folderPositions.isNotEmpty()) {
        w.stringListField("folderPositions", ChatFolderPolicy.encodeFolderPositions(folderPositions))
    }
}

private fun writeSecondaryMetadataFields(
    w: JsonObjectWriter,
    meta: ChatSecondaryMetadata,
) {
    writeSecondaryMetadataGroup1(w, meta)
    writeSecondaryMetadataGroup2(w, meta)
    writeSecondaryMetadataGroup3(w, meta)
    writeSecondaryMetadataGroup4(w, meta)
}

private fun writeSecondaryMetadataGroup1(
    w: JsonObjectWriter,
    meta: ChatSecondaryMetadata,
) {
    w.trueBooleanField("hasCollectibleUsername", meta.hasCollectibleUsername)
    w.trueBooleanField("hasDisabledUsername", meta.hasDisabledUsername)
    w.trueBooleanField("hasSecondaryUsername", meta.hasSecondaryUsername)
    w.trueBooleanField("hasBotVerificationIcon", meta.hasBotVerificationIcon)
    w.nonZeroLongField("incomingPaidMessageStarCount", meta.incomingPaidMessageStarCount)
    w.trueBooleanField("memberListUnavailable", meta.memberListUnavailable)
    w.trueBooleanField("cannotBeReported", meta.cannotBeReported)
    w.trueBooleanField("noVideoCalls", meta.noVideoCalls)
    w.trueBooleanField("hasProfileAudio", meta.hasProfileAudio)
    w.trueBooleanField("hasTonWalletCard", meta.hasTonWalletCard)
    w.trueBooleanField("hasBusinessInfo", meta.hasBusinessInfo)
    w.trueBooleanField("hasBusinessStartPage", meta.hasBusinessStartPage)
    w.trueBooleanField("hasBusinessOpeningHours", meta.hasBusinessOpeningHours)
    w.trueBooleanField("hasBusinessLocation", meta.hasBusinessLocation)
    w.trueBooleanField("hasBusinessGreetingMessage", meta.hasBusinessGreetingMessage)
    w.trueBooleanField("hasPublicPhoto", meta.hasPublicPhoto)
    w.trueBooleanField("hasPersonalPhoto", meta.hasPersonalPhoto)
    w.trueBooleanField("showsGiftButton", meta.showsGiftButton)
    w.trueBooleanField("botReadsAllGroupMessages", meta.botReadsAllGroupMessages)
    w.trueBooleanField("botCanJoinGroups", meta.botCanJoinGroups)
    w.trueBooleanField("botNeedsLocation", meta.botNeedsLocation)
    w.trueBooleanField("botConnectsToBusiness", meta.botConnectsToBusiness)
    w.trueBooleanField("botCanManageBots", meta.botCanManageBots)
    w.trueBooleanField("botHasTopics", meta.botHasTopics)
    w.trueBooleanField("botAllowsTopicCreation", meta.botAllowsTopicCreation)
    w.trueBooleanField("botIsGuard", meta.botIsGuard)
    w.trueBooleanField("botSupportsGuestQueries", meta.botSupportsGuestQueries)
    w.trueBooleanField("botCanJoinAttachmentMenu", meta.botCanJoinAttachmentMenu)
    w.trueBooleanField("botHasTopicSidebar", meta.botHasTopicSidebar)
    w.nonZeroIntField("botActiveUserCount", meta.botActiveUserCount.coerceAtLeast(0))
    w.nonEmptyStringField("botInlinePlaceholder", meta.botInlinePlaceholder.trim())
    w.nonEmptyStringField("botPrivacyPolicyUrl", meta.botPrivacyPolicyUrl.trim())
    w.trueBooleanField("botHasManager", meta.botHasManager)
    w.trueBooleanField("botHasMediaPreviews", meta.botHasMediaPreviews)
    w.trueBooleanField("botCanManageEmojiStatus", meta.botCanManageEmojiStatus)
    w.trueBooleanField("botHasMenuButton", meta.botHasMenuButton)
    w.trueBooleanField("botHasAffiliateProgram", meta.botHasAffiliateProgram)
    w.trueBooleanField("botCanVerifyAccounts", meta.botCanVerifyAccounts)
    w.trueBooleanField("botGroupAdminRights", meta.botGroupAdminRights)
    w.trueBooleanField("botChannelAdminRights", meta.botChannelAdminRights)
    w.trueBooleanField("botCanEdit", meta.botCanEdit)
    w.nonEmptyStringField("botShortDescription", meta.botShortDescription.trim())
    w.nonZeroIntField("botCommandCount", meta.botCommandCount.coerceAtLeast(0))
    w.nonEmptyStringField("botDescription", meta.botDescription.trim())
    w.trueBooleanField("botHasDescriptionPhoto", meta.botHasDescriptionPhoto)
    w.trueBooleanField("botHasDescriptionAnimation", meta.botHasDescriptionAnimation)
    w.trueBooleanField("botRevenueStatistics", meta.botRevenueStatistics)
    w.trueBooleanField("botHasWebAppColors", meta.botHasWebAppColors)
    w.trueBooleanField("hasAnimatedChatPhoto", meta.hasAnimatedChatPhoto)
    w.trueBooleanField("photoByYou", meta.photoByYou)
    w.trueBooleanField("businessBotPaused", meta.businessBotPaused)
    w.trueBooleanField("businessBotCannotReply", meta.businessBotCannotReply)
    w.trueBooleanField("textCompositionFixText", meta.textCompositionFixText)
    w.trueBooleanField("textCompositionAddEmojis", meta.textCompositionAddEmojis)
    w.nonEmptyStringField("aiTranslateLanguage", meta.aiTranslateLanguage.trim())
}

private fun writeSecondaryMetadataGroup2(
    w: JsonObjectWriter,
    meta: ChatSecondaryMetadata,
) {
    w.nonEmptyStringField("aiStyleName", meta.aiStyleName.trim())
    w.nonZeroIntField("userRatingLevel", meta.userRatingLevel)
    w.trueBooleanField("ratingAtMaximumLevel", meta.ratingAtMaximumLevel)
    w.nonZeroIntField("pendingRatingLevel", meta.pendingRatingLevel.coerceAtLeast(0))
    w.nonZeroIntField("pendingRatingDate", meta.pendingRatingDate.coerceAtLeast(0))
    w.trueBooleanField("hasUserNote", meta.hasUserNote)
    w.trueBooleanField("hasCustomEmojiStickerSet", meta.hasCustomEmojiStickerSet)
    w.trueBooleanField("mentionAlertsOff", meta.mentionAlertsOff)
    w.trueBooleanField("pinnedAlertsOff", meta.pinnedAlertsOff)
    w.trueBooleanField("storiesMuted", meta.storiesMuted)
    w.trueBooleanField("previewHidden", meta.previewHidden)
    w.trueBooleanField("storyPosterHidden", meta.storyPosterHidden)
    w.trueBooleanField("hasCustomStorySound", meta.hasCustomStorySound)
    w.trueBooleanField("hasCustomSound", meta.hasCustomSound)
    w.nonZeroLongField("muteUntilEpochSeconds", meta.muteUntilEpochSeconds)
    w.nonZeroIntField("birthdateCode", meta.birthdateCode)
    w.trueBooleanField("hasScheduledMessages", meta.hasScheduledMessages)
    w.trueBooleanField("hasProtectedContent", meta.hasProtectedContent)
    w.trueBooleanField("viewAsTopics", meta.viewAsTopics)
    w.trueBooleanField("isTranslatable", meta.isTranslatable)
    w.trueBooleanField("hasWelcomeMessages", meta.hasWelcomeMessages)
    w.trueBooleanField("defaultDisableNotification", meta.defaultDisableNotification)
    w.nonZeroIntField("videoChatState", meta.videoChatState)
    w.trueBooleanField("videoChatHasDefaultParticipant", meta.videoChatHasDefaultParticipant)
    w.nonZeroIntField("pendingJoinRequestCount", meta.pendingJoinRequestCount)
    w.trueBooleanField("hasEmojiStatus", meta.hasEmojiStatus)
    w.trueBooleanField("hasReplyKeyboard", meta.hasReplyKeyboard)
    w.trueBooleanField("hasGiftColors", meta.hasGiftColors)
    w.trueBooleanField("hasEmojiBackground", meta.hasEmojiBackground)
    w.trueBooleanField("hasProfileAccentColor", meta.hasProfileAccentColor)
    w.trueBooleanField("hasBusinessBotManageBar", meta.hasBusinessBotManageBar)
    w.nonZeroIntField("actionBarState", meta.actionBarState)
    w.trueBooleanField("hasTextComposition", meta.hasTextComposition)
    w.nonZeroIntField("availableReactionsState", meta.availableReactionsState)
    w.trueBooleanField("hasMessageSenderChoice", meta.hasMessageSenderChoice)
    w.nonZeroIntField("secretChatState", meta.secretChatState)
    w.nonZeroIntField("secretChatOrigin", meta.secretChatOrigin)
    w.nonZeroIntField("secretChatLayer", meta.secretChatLayer.coerceAtLeast(0))
    w.trueBooleanField("hasHiddenMembers", meta.hasHiddenMembers)
    w.trueBooleanField("hasAggressiveAntiSpamEnabled", meta.hasAggressiveAntiSpamEnabled)
    w.trueBooleanField("usesUnofficialApp", meta.usesUnofficialApp)
    w.nonZeroIntField("groupInCommonCount", meta.groupInCommonCount)
    w.trueBooleanField("hasPinnedStories", meta.hasPinnedStories)
    w.nonZeroIntField("giftCount", meta.giftCount)
    w.nonZeroIntField("myBoostCount", meta.myBoostCount)
    w.trueBooleanField("hasPostedToProfileStories", meta.hasPostedToProfileStories)
    w.nonZeroIntField("unrestrictBoostCount", meta.unrestrictBoostCount)
    w.nonZeroIntField("restrictedCount", meta.restrictedCount)
    w.nonZeroIntField("bannedCount", meta.bannedCount)
    w.nonZeroIntField("administratorCount", meta.administratorCount)
    w.trueBooleanField("canSendGift", meta.canSendGift)
    w.trueBooleanField("canHaveSponsoredMessages", meta.canHaveSponsoredMessages)
    w.trueBooleanField("hasPaidMediaAllowed", meta.hasPaidMediaAllowed)
    w.trueBooleanField("hasGuardBot", meta.hasGuardBot)
    w.trueBooleanField("isInCommunity", meta.isInCommunity)
}

private fun writeSecondaryMetadataGroup3(
    w: JsonObjectWriter,
    meta: ChatSecondaryMetadata,
) {
    w.trueBooleanField("wasUpgradedFromBasicGroup", meta.wasUpgradedFromBasicGroup)
    w.trueBooleanField("canHideMembers", meta.canHideMembers)
    w.trueBooleanField("canSetLocation", meta.canSetLocation)
    w.trueBooleanField("canSetStickerSet", meta.canSetStickerSet)
    w.trueBooleanField("canToggleAggressiveAntiSpam", meta.canToggleAggressiveAntiSpam)
    w.trueBooleanField("canGetStatistics", meta.canGetStatistics)
    w.trueBooleanField("canGetRevenueStatistics", meta.canGetRevenueStatistics)
    w.trueBooleanField("canGetStarRevenueStatistics", meta.canGetStarRevenueStatistics)
    w.trueBooleanField("canEnablePaidReaction", meta.canEnablePaidReaction)
    w.trueBooleanField("setChatBackground", meta.setChatBackground)
    w.trueBooleanField("hasPersonalChat", meta.hasPersonalChat)
    w.trueBooleanField("hasSharedTheme", meta.hasSharedTheme)
    w.trueBooleanField("botVerified", meta.botVerified)
    w.trueBooleanField("sponsoredMessagesEnabled", meta.sponsoredMessagesEnabled)
    w.trueBooleanField("voiceNotesRestricted", meta.voiceNotesRestricted)
    w.trueBooleanField("privateForwards", meta.privateForwards)
    w.trueBooleanField("privateCalls", meta.privateCalls)
    w.trueBooleanField("phonePrivacyException", meta.phonePrivacyException)
    w.trueBooleanField("cannotBeCalled", meta.cannotBeCalled)
    w.nonZeroIntField("mainProfileTabState", meta.mainProfileTabState)
    w.trueBooleanField("hasAutomaticTranslation", meta.hasAutomaticTranslation)
    w.trueBooleanField("hasLinkedChat", meta.hasLinkedChat)
    w.trueBooleanField("joinByRequest", meta.joinByRequest)
    w.trueBooleanField("joinToSendMessages", meta.joinToSendMessages)
    w.trueBooleanField("hasLocation", meta.hasLocation)
    w.trueBooleanField("isDirectMessagesGroup", meta.isDirectMessagesGroup)
    w.trueBooleanField("isBroadcastGroup", meta.isBroadcastGroup)
    w.trueBooleanField("hasDirectMessagesGroup", meta.hasDirectMessagesGroup)
    w.trueBooleanField("hasForumTabs", meta.hasForumTabs)
    w.trueBooleanField("isAdministeredDirectMessagesGroup", meta.isAdministeredDirectMessagesGroup)
    w.trueBooleanField("signMessages", meta.signMessages)
    w.trueBooleanField("showMessageSender", meta.showMessageSender)
    w.trueBooleanField("hasForumSidebar", meta.hasForumSidebar)
    w.trueBooleanField("isSlowModeEnabled", meta.isSlowModeEnabled)
    w.nonZeroIntField("boostLevel", meta.boostLevel)
    w.nonZeroIntField("memberCount", meta.memberCount)
    w.nonZeroIntField("supergroupCreatedDate", meta.supergroupCreatedDate)
    w.nonZeroIntField("myRoleState", meta.myRoleState)
    w.nonZeroIntField("basicGroupState", meta.basicGroupState)
    w.nonEmptyStringField("publicUsername", meta.publicUsername)
    w.nonEmptyStringField("userLanguageCode", meta.userLanguageCode)
    w.trueBooleanField("isCloseFriend", meta.isCloseFriend)
    w.trueBooleanField("restrictsNewChats", meta.restrictsNewChats)
    w.trueBooleanField("isSupport", meta.isSupport)
    w.trueBooleanField("isMutualContact", meta.isMutualContact)
    w.trueBooleanField("isContact", meta.isContact)
    w.trueBooleanField("addedToAttachmentMenu", meta.addedToAttachmentMenu)
    w.trueBooleanField("isVerified", meta.isVerified)
    w.trueBooleanField("isBot", meta.isBot)
    w.nonZeroIntField("myMemberUntilDate", meta.myMemberUntilDate)
    w.trueBooleanField("hasBusinessStartPageSticker", meta.hasBusinessStartPageSticker)
    w.nonEmptyStringField("businessOpeningHoursTimeZoneId", meta.businessOpeningHoursTimeZoneId.trim())
    w.trueBooleanField("botCanSetVerificationDescription", meta.botCanSetVerificationDescription)
    w.nonZeroIntField("businessGreetingInactivityDays", meta.businessGreetingInactivityDays.coerceAtLeast(0))
    w.trueBooleanField("isReadOnlyGroup", meta.isReadOnlyGroup)
}

private fun writeSecondaryMetadataGroup4(
    w: JsonObjectWriter,
    meta: ChatSecondaryMetadata,
) {
    w.trueBooleanField("isTextOnlyGroup", meta.isTextOnlyGroup)
    w.trueBooleanField("isReactionsOffGroup", meta.isReactionsOffGroup)
    w.trueBooleanField("isLinkPreviewsOffGroup", meta.isLinkPreviewsOffGroup)
    w.trueBooleanField("isPinningOffGroup", meta.isPinningOffGroup)
    w.trueBooleanField("isInvitesOffGroup", meta.isInvitesOffGroup)
    w.trueBooleanField("isOtherMessagesOffGroup", meta.isOtherMessagesOffGroup)
    w.trueBooleanField("isPollsOffGroup", meta.isPollsOffGroup)
    w.trueBooleanField("isInfoLockedGroup", meta.isInfoLockedGroup)
    w.trueBooleanField("isTopicsLockedGroup", meta.isTopicsLockedGroup)
    w.trueBooleanField("isTagEditableGroup", meta.isTagEditableGroup)
    w.trueBooleanField("canEnablePaidMessages", meta.canEnablePaidMessages)
    w.trueBooleanField("historyVisibleToNewMembers", meta.historyVisibleToNewMembers)
    w.trueBooleanField("hasGroupStickerSet", meta.hasGroupStickerSet)
    w.trueBooleanField("hasBusinessAwayMessage", meta.hasBusinessAwayMessage)
    w.nonZeroIntField("acceptedGiftTypeMask", meta.acceptedGiftTypeMask)
    w.nonZeroIntField("emojiStatusExpirationDate", meta.emojiStatusExpirationDate)
    w.trueBooleanField("hasPrimaryInviteLink", meta.hasPrimaryInviteLink)
    w.trueBooleanField("hasPaidInviteLink", meta.hasPaidInviteLink)
    w.nonZeroIntField("inviteLinkExpirationDate", meta.inviteLinkExpirationDate)
    w.nonZeroIntField("inviteLinkExpiredMemberCount", meta.inviteLinkExpiredMemberCount)
    w.trueBooleanField("isHiddenInCommunity", meta.isHiddenInCommunity)
    w.trueBooleanField("communityHistoryHidden", meta.communityHistoryHidden)
    w.nonZeroIntField("communityAddChatRequestCount", meta.communityAddChatRequestCount)
    w.trueBooleanField("revenueWithdrawalEnabled", meta.revenueWithdrawalEnabled)
    w.trueBooleanField("hasAvailableRevenue", meta.hasAvailableRevenue)
    w.trueBooleanField("hasRevenueBalance", meta.hasRevenueBalance)
    w.trueBooleanField("hasRevenueTotal", meta.hasRevenueTotal)
    w.nonZeroIntField("welcomeMessageCount", meta.welcomeMessageCount.coerceAtLeast(0))
    w.nonZeroIntField("ratingProgressPercent", meta.ratingProgressPercent.coerceIn(0, 99))
    w.trueBooleanField("basicGroupCreatedByYou", meta.basicGroupCreatedByYou)
    w.nonEmptyStringField("botVerificationDescription", meta.botVerificationDescription.trim())
    w.nonEmptyStringField("businessStartPageTitle", meta.businessStartPageTitle.trim())
    w.nonEmptyStringField("businessStartPageMessage", meta.businessStartPageMessage.trim())
    w.trueBooleanField("businessAwayOfflineOnly", meta.businessAwayOfflineOnly)
    w.nonZeroIntField("businessAwayScheduleCode", meta.businessAwayScheduleCode.coerceIn(0, 3))
    w.nonZeroIntField("businessLocationDetailCode", meta.businessLocationDetailCode.coerceIn(0, 3))
    w.nonZeroIntField("businessOpeningHoursIntervalCount", meta.businessOpeningHoursIntervalCount.coerceAtLeast(0))
    w.nonZeroIntField("businessAwayRecipientsCode", meta.businessAwayRecipientsCode.coerceIn(0, 32))
    w.nonZeroIntField("businessGreetingRecipientsCode", meta.businessGreetingRecipientsCode.coerceIn(0, 32))
    w.nonZeroIntField("businessOpeningHoursDaysCovered", meta.businessOpeningHoursDaysCovered.coerceIn(0, 7))
    w.nonZeroIntField("businessGreetingNamedChats", meta.businessGreetingNamedChats.coerceIn(0, 1000))
    w.nonZeroIntField("businessAwayNamedChats", meta.businessAwayNamedChats.coerceIn(0, 1000))
    w.nonZeroIntField("businessAwayCustomWindowDays", meta.businessAwayCustomWindowDays.coerceIn(0, 1000))
    w.nonZeroIntField("businessOpeningHoursWeeklyQuarterHours", meta.businessOpeningHoursWeeklyQuarterHours.coerceIn(0, 672))
    w.nonZeroLongField("messageSenderUserId", meta.messageSenderUserId)
    w.nonZeroLongField("messageSenderChatId", meta.messageSenderChatId)
    w.nonEmptyStringField("messageSenderName", meta.messageSenderName.trim())
}
