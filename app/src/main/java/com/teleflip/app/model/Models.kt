package com.teleflip.app.model

enum class ChatType {
    DIRECT,
    GROUP,
    CHANNEL,
    BOT,
}

data class PollOption(
    val text: String,
    val voterCount: Int = 0,
    val votePercentage: Int = 0,
    val isChosen: Boolean = false,
    // Slice 565: TdApi.PollOption.id and the user who
    // added the option (author, when a user). Empty/0
    // mean unknown (original options, legacy cache);
    // they exist so an option you added can be deleted
    // again via DeletePollOption.
    val id: String = "",
    val authorUserId: Long = 0L,
    // Slice 570: TdApi.PollOption
    // .additionDate (Unix seconds) for
    // options added after the poll was
    // created. Positive-only: 0 is an
    // original option / unknown and
    // renders nothing. Display only.
    val additionDate: Int = 0,
    // Slice 571: count of TdApi.PollOption
    // .recentVoterIds. Positive-only: 0 is
    // none/unknown/legacy and renders
    // nothing. Raw voter ids are never
    // stored or shown. Display only.
    val recentVoterCount: Int = 0,
    // Slice 572: TdApi.PollOption
    // .isBeingChosen -- true only while
    // an answerPoll request for this
    // option is in flight. Transient:
    // ChatCache deliberately never
    // persists it, so a restart can
    // never show a stale sending state.
    // Display only.
    val isBeingChosen: Boolean = false,
    // Slice 573: kind of TdApi.PollOption
    // .media (photo/video/animation/audio/
    // document/link/location/venue/sticker,
    // or "media" for a future kind). Empty
    // is no attachment / unknown / legacy
    // and renders nothing. Kind only: no
    // URL or file is stored. Display only.
    val mediaKind: String = "",
    // Slice 578: 0-based identifier of this
    // option in TdApi.Poll.options, kept when
    // Poll.optionOrder shuffles the display
    // order so voting/voters/correct-answer
    // still address this option, not its row.
    // -1 is unknown (legacy cache, unshuffled
    // poll): the display position is the id.
    val originalIndex: Int = -1,
)

data class GroupMember(
    val userId: Long,
    val name: String,
    val username: String = "",
    val role: String = "Member",
    val status: String = "offline",
    val isAdmin: Boolean = false,
    val isCreator: Boolean = false,
    // C2: set only for rows from the banned-members list.
    val isBanned: Boolean = false,
    val bannedUntilDate: Int = 0,
    // Set for rows from the restricted-members list.
    val isRestricted: Boolean = false,
    val restrictedUntilDate: Int = 0,
    // Slice 532: TdApi.ChatMember
    // .joinedChatDate (Unix seconds) for
    // this member. Positive-only: 0 is
    // unknown and renders nothing, so a
    // long-standing member no longer looks
    // like one who joined yesterday.
    // Display only.
    val joinedChatDate: Int = 0,
)

data class GroupMembersPage(
    val members: List<GroupMember>,
    val totalCount: Int,
    val hasMore: Boolean,
    val nextOffset: Int,
)

data class ForumTopicModel(
    val topicId: Long,
    val name: String,
    val unreadCount: Int = 0,
    val iconEmoji: String = "💬",
    val isClosed: Boolean = false,
    val isPinned: Boolean = false,
    val isGeneral: Boolean = false,
    val isHidden: Boolean = false,
    val isOutgoing: Boolean = false,
    // Slice 517: true when Telegram generated
    // this topic's name itself, from TdApi
    // .ForumTopicInfo.isNameImplicit. False
    // is an explicitly chosen name (or
    // unknown) and renders nothing, so an
    // auto-named topic no longer looks
    // deliberately titled. Display only.
    val isNameImplicit: Boolean = false,
    // Slice 518: TdApi.ForumTopic
    // .unreadMentionCount for this topic.
    // Positive-only: 0 is no unread
    // mentions (or unknown) and renders
    // nothing, so a topic where Joe was
    // @-mentioned no longer looks like
    // ordinary unread traffic. Display
    // only; rendering never marks read.
    val unreadMentionCount: Int = 0,
    // Slice 519: TdApi.ForumTopic
    // .unreadReactionCount and
    // .unreadPollVoteCount for this topic,
    // the siblings of slice 518's mention
    // count. Positive-only: 0 renders
    // nothing, so new reactions or poll
    // votes in a topic no longer look like
    // ordinary unread traffic. Display
    // only; rendering never marks read.
    val unreadReactionCount: Int = 0,
    val unreadPollVoteCount: Int = 0,
    // Slice 520: true when TdApi.ForumTopic
    // .draftMessage is present for this topic.
    // Presence only: the draft text itself is
    // never stored or shown here. False is no
    // unsent draft (or unknown) and renders
    // nothing, so a topic holding an unsent
    // reply no longer looks ordinary in the
    // topic list. Display only.
    val hasDraft: Boolean = false,
    // Slice 522: true when this topic's own
    // TdApi.ChatNotificationSettings mute it
    // (!useDefaultMuteFor && muteFor > 0, the
    // same positive-only semantics as chat
    // mute). False is not muted, using the
    // scope default, or unknown, and renders
    // nothing, so a muted topic no longer
    // looks ordinary in the topic list.
    // Display only; never changes settings.
    val isMuted: Boolean = false,
    // Slice 523: TdApi.ForumTopicInfo
    // .creationDate (epoch seconds) for
    // this topic. Positive-only: 0 is
    // unknown and renders nothing. Shown
    // in the Topic Actions title, not the
    // D-pad row, so every row does not
    // carry a date. Display only.
    val creationDateSeconds: Int = 0,
    // Slice 527: TdApi.ForumTopic.order, the
    // server ordering key (larger sorts
    // higher). 0 is unknown (live-created or
    // info-only rows) and keeps its place
    // within its pin group. Sorting only;
    // never shown, never marks read.
    val order: Long = 0L,
    // Slice 528: TdApi.ForumTopic
    // .lastMessage.date (epoch seconds).
    // Positive-only: 0 is no last message
    // or unknown and renders nothing.
    // Date only: message text/sender are
    // never stored or shown here. Shown
    // in the Topic Actions title, not the
    // D-pad row. Display only.
    val lastMessageDateSeconds: Int = 0,
    // Slice 530: true only when this
    // topic's last message is Joe's own
    // and lastReadOutboxMessageId has
    // reached it. Positive-only: false
    // is someone else's last message,
    // unread, or unknown, and renders
    // nothing. Raw message ids are
    // never stored. Shown in the Topic
    // Actions title, not the D-pad row.
    // Display only; never marks read.
    val isOwnLastMessageRead: Boolean = false,
)

data class ChatFolderPosition(
    val order: Long = 0L,
    val isPinned: Boolean = false,
)

sealed class ChatListTarget {
    object Main : ChatListTarget()

    object Archive : ChatListTarget()

    data class Folder(val folderId: Int) : ChatListTarget()
}

data class ChatFolderRules(
    val includeContacts: Boolean = false,
    val includeNonContacts: Boolean = false,
    val includeGroups: Boolean = false,
    val includeChannels: Boolean = false,
    val includeBots: Boolean = false,
    val excludeMuted: Boolean = false,
    val excludeRead: Boolean = false,
    val excludeArchived: Boolean = false,
) {
    fun hasAnyCategoryInclusion(): Boolean = includeContacts || includeNonContacts || includeGroups || includeChannels || includeBots

    fun matches(chat: ChatModel): Boolean {
        val excluded =
            (excludeArchived && chat.isArchived) ||
                (excludeMuted && chat.isMuted) ||
                (excludeRead && chat.unreadCount <= 0 && !chat.isMarkedUnread)
        if (excluded) return false
        return when (chat.chatType) {
            ChatType.DIRECT -> includeContacts || includeNonContacts
            ChatType.GROUP -> includeGroups
            ChatType.CHANNEL -> includeChannels
            ChatType.BOT -> includeBots
        }
    }
}

data class FolderUnreadCount(
    val totalCount: Int = 0,
    val unreadCount: Int = 0,
    val unreadUnmutedCount: Int = 0,
    val markedAsUnreadCount: Int = 0,
    val markedAsUnreadUnmutedCount: Int = 0,
)

data class ChatFolderModel(
    val id: Int,
    val title: String,
    val includedChatIds: Set<Long> = emptySet(),
    val excludedChatIds: Set<Long> = emptySet(),
    val pinnedChatIds: List<Long> = emptyList(),
    val rules: ChatFolderRules = ChatFolderRules(),
    val colorId: Int = -1,
    val iconName: String = "",
    val isShareable: Boolean = false,
    // Slice 531: TdApi.ChatFolderInfo
    // .hasMyInviteLinks -- true when Joe
    // has already created invite links
    // for this folder, distinct from
    // isShareable (the folder merely can
    // be shared). Positive-only: false
    // is no links of his, or unknown,
    // and renders nothing. Display only;
    // link text is never stored here.
    val hasMyInviteLinks: Boolean = false,
)

data class ChatActionBarInfo(
    val state: Int = 0,
    val canUnarchive: Boolean = false,
    val joinRequestTitle: String = "",
    val joinRequestIsChannel: Boolean = false,
    val joinRequestDate: Int = 0,
    val botInviterUserId: Long = 0L,
    val botOwnerUserId: Long = 0L,
)

data class ChatMessageSenderInfo(
    val userId: Long = 0L,
    val chatId: Long = 0L,
    val displayName: String = "",
)

/**
 * Sparse secondary TDLib profile, bot, business, community, revenue, notification,
 * and supergroup metadata for a [ChatModel].
 *
 * Stored behind a nullable reference on [ChatModel] so ordinary chats without
 * secondary flags pay zero heap overhead for these fields on 32-bit ART.
 * Always normalize back to `null` via [orNullIfEmpty] when all fields hold defaults.
 */
data class ChatSecondaryMetadata(
    val hasScheduledMessages: Boolean = false,
    val hasProtectedContent: Boolean = false,
    val viewAsTopics: Boolean = false,
    val isTranslatable: Boolean = false,
    val hasWelcomeMessages: Boolean = false,
    val welcomeMessageCount: Int = 0,
    val defaultDisableNotification: Boolean = false,
    val videoChatState: Int = 0,
    val videoChatGroupCallId: Int = 0,
    val videoChatHasDefaultParticipant: Boolean = false,
    val pendingJoinRequestCount: Int = 0,
    val hasEmojiStatus: Boolean = false,
    val emojiStatusExpirationDate: Int = 0,
    val hasReplyKeyboard: Boolean = false,
    val hasGiftColors: Boolean = false,
    val hasEmojiBackground: Boolean = false,
    val hasProfileAccentColor: Boolean = false,
    val hasBusinessBotManageBar: Boolean = false,
    val actionBarState: Int = 0,
    val hasTextComposition: Boolean = false,
    val availableReactionsState: Int = 0,
    val hasMessageSenderChoice: Boolean = false,
    val messageSenderInfo: ChatMessageSenderInfo? = null,
    val onlineMemberCount: Int = 0,
    val isReadOnlyGroup: Boolean = false,
    val isTextOnlyGroup: Boolean = false,
    val isReactionsOffGroup: Boolean = false,
    val isLinkPreviewsOffGroup: Boolean = false,
    val isPinningOffGroup: Boolean = false,
    val isInvitesOffGroup: Boolean = false,
    val isOtherMessagesOffGroup: Boolean = false,
    val isPollsOffGroup: Boolean = false,
    val isInfoLockedGroup: Boolean = false,
    val isTopicsLockedGroup: Boolean = false,
    val isTagEditableGroup: Boolean = false,
    val secretChatState: Int = 0,
    val secretChatOrigin: Int = 0,
    val secretChatLayer: Int = 0,
    val hasHiddenMembers: Boolean = false,
    val hasAggressiveAntiSpamEnabled: Boolean = false,
    val usesUnofficialApp: Boolean = false,
    val groupInCommonCount: Int = 0,
    val hasPinnedStories: Boolean = false,
    val giftCount: Int = 0,
    val myBoostCount: Int = 0,
    val hasPostedToProfileStories: Boolean = false,
    val unrestrictBoostCount: Int = 0,
    val restrictedCount: Int = 0,
    val bannedCount: Int = 0,
    val administratorCount: Int = 0,
    val canSendGift: Boolean = false,
    val canHaveSponsoredMessages: Boolean = false,
    val hasPaidMediaAllowed: Boolean = false,
    val hasGuardBot: Boolean = false,
    val hasPrimaryInviteLink: Boolean = false,
    val hasPaidInviteLink: Boolean = false,
    val inviteLinkExpirationDate: Int = 0,
    val inviteLinkExpiredMemberCount: Int = 0,
    val isInCommunity: Boolean = false,
    val isHiddenInCommunity: Boolean = false,
    val communityHistoryHidden: Boolean = false,
    val communityAddChatRequestCount: Int = 0,
    val revenueState: Int = 0,
    val wasUpgradedFromBasicGroup: Boolean = false,
    val canHideMembers: Boolean = false,
    val basicGroupCreatedByYou: Boolean = false,
    val canSetLocation: Boolean = false,
    val canSetStickerSet: Boolean = false,
    val canToggleAggressiveAntiSpam: Boolean = false,
    val canGetStatistics: Boolean = false,
    val canGetRevenueStatistics: Boolean = false,
    val canGetStarRevenueStatistics: Boolean = false,
    val canEnablePaidReaction: Boolean = false,
    val canEnablePaidMessages: Boolean = false,
    val historyVisibleToNewMembers: Boolean = false,
    val hasGroupStickerSet: Boolean = false,
    val setChatBackground: Boolean = false,
    val hasPersonalChat: Boolean = false,
    val hasSharedTheme: Boolean = false,
    val botVerified: Boolean = false,
    val botVerificationDescription: String = "",
    val sponsoredMessagesEnabled: Boolean = false,
    val voiceNotesRestricted: Boolean = false,
    val privateForwards: Boolean = false,
    val privateCalls: Boolean = false,
    val phonePrivacyException: Boolean = false,
    val cannotBeCalled: Boolean = false,
    val memberListUnavailable: Boolean = false,
    val cannotBeReported: Boolean = false,
    val noVideoCalls: Boolean = false,
    val hasProfileAudio: Boolean = false,
    val hasTonWalletCard: Boolean = false,
    val businessInfoState: Int = 0,
    val businessStartPageTitle: String = "",
    val businessStartPageMessage: String = "",
    val businessOpeningHoursState: Int = 0,
    val businessOpeningHoursTimeZoneId: String = "",
    val businessLocationState: Int = 0,
    val businessGreetingState: Int = 0,
    val businessAwayState: Int = 0,
    val hasPublicPhoto: Boolean = false,
    val hasPersonalPhoto: Boolean = false,
    val showsGiftButton: Boolean = false,
    val acceptedGiftTypeMask: Int = 0,
    val userRatingLevel: Int = 0,
    val hasCustomEmojiStickerSet: Boolean = false,
    val mentionAlertsOff: Boolean = false,
    val pinnedAlertsOff: Boolean = false,
    val storiesMuted: Boolean = false,
    val previewHidden: Boolean = false,
    val storyPosterHidden: Boolean = false,
    val hasCustomStorySound: Boolean = false,
    val hasCustomSound: Boolean = false,
    val muteUntilEpochSeconds: Long = 0L,
    val birthdateCode: Int = 0,
    val mainProfileTabState: Int = 0,
    val incomingPaidMessageStarCount: Long = 0L,
    val hasAutomaticTranslation: Boolean = false,
    val hasLinkedChat: Boolean = false,
    val joinByRequest: Boolean = false,
    val joinToSendMessages: Boolean = false,
    val hasLocation: Boolean = false,
    val isDirectMessagesGroup: Boolean = false,
    val isBroadcastGroup: Boolean = false,
    val hasDirectMessagesGroup: Boolean = false,
    val hasForumTabs: Boolean = false,
    val isAdministeredDirectMessagesGroup: Boolean = false,
    val signMessages: Boolean = false,
    val showMessageSender: Boolean = false,
    val hasForumSidebar: Boolean = false,
    val isSlowModeEnabled: Boolean = false,
    val boostLevel: Int = 0,
    val memberCount: Int = 0,
    val supergroupCreatedDate: Int = 0,
    val myRoleState: Int = 0,
    val myMemberUntilDate: Int = 0,
    val basicGroupState: Int = 0,
    val publicUsername: String = "",
    val hasCollectibleUsername: Boolean = false,
    val hasDisabledUsername: Boolean = false,
    val hasSecondaryUsername: Boolean = false,
    val hasBotVerificationIcon: Boolean = false,
    val userLanguageCode: String = "",
    val activeStoryState: Int = 0,
    val isCloseFriend: Boolean = false,
    val restrictsNewChats: Boolean = false,
    val isSupport: Boolean = false,
    val isMutualContact: Boolean = false,
    val isContact: Boolean = false,
    val addedToAttachmentMenu: Boolean = false,
    val isVerified: Boolean = false,
    val isBot: Boolean = false,
    val botReadsAllGroupMessages: Boolean = false,
    val botCanJoinGroups: Boolean = false,
    val botNeedsLocation: Boolean = false,
    val botConnectsToBusiness: Boolean = false,
    val botCanManageBots: Boolean = false,
    val botHasTopics: Boolean = false,
    val botAllowsTopicCreation: Boolean = false,
    val botIsGuard: Boolean = false,
    val botSupportsGuestQueries: Boolean = false,
    val botCanJoinAttachmentMenu: Boolean = false,
    val botHasTopicSidebar: Boolean = false,
    val botActiveUserCount: Int = 0,
    val botInlinePlaceholder: String = "",
    val botPrivacyPolicyUrl: String = "",
    val botHasManager: Boolean = false,
    val ratingAtMaximumLevel: Boolean = false,
    val pendingRatingLevel: Int = 0,
    val pendingRatingDate: Int = 0,
    val ratingProgressPercent: Int = 0,
    val hasUserNote: Boolean = false,
    val botInfoState: Int = 0,
    val botCanSetVerificationDescription: Boolean = false,
    val botGroupAdminRights: Boolean = false,
    val botChannelAdminRights: Boolean = false,
    val botCanEdit: Boolean = false,
    val botShortDescription: String = "",
    val botCommandCount: Int = 0,
    val botDescription: String = "",
    val botHasDescriptionPhoto: Boolean = false,
    val botHasDescriptionAnimation: Boolean = false,
    val botRevenueStatistics: Boolean = false,
    val botHasWebAppColors: Boolean = false,
    val hasAnimatedChatPhoto: Boolean = false,
    val photoByYou: Boolean = false,
    val businessBotPaused: Boolean = false,
    val textCompositionFixText: Boolean = false,
    val textCompositionAddEmojis: Boolean = false,
    val aiTranslateLanguage: String = "",
    val aiStyleName: String = "",
    val businessBotCannotReply: Boolean = false,
) {
    val messageSenderUserId: Long get() = messageSenderInfo?.userId ?: 0L

    val messageSenderChatId: Long get() = messageSenderInfo?.chatId ?: 0L

    val messageSenderName: String get() = messageSenderInfo?.displayName.orEmpty()

    /** Slice 396 presence, derived from the packed [businessInfoState]. */
    val hasBusinessInfo: Boolean get() = BusinessInfoLabel.hasInfoOf(businessInfoState)

    /** Slice 473 presence, derived from the packed [businessInfoState]. */
    val hasBusinessStartPage: Boolean get() = BusinessInfoLabel.hasStartPageOf(businessInfoState)

    /** Slice 509 sticker presence, derived from the packed [businessInfoState]. */
    val hasBusinessStartPageSticker: Boolean get() = BusinessInfoLabel.hasStartPageStickerOf(businessInfoState)

    /** Slice 476 presence, derived from the packed [businessGreetingState]. */
    val hasBusinessGreetingMessage: Boolean get() = businessGreetingState != 0

    /** Slice 498 inactivity window in days, 0 when unknown/none. */
    val businessGreetingInactivityDays: Int get() = BusinessGreetingLabel.inactivityDaysOf(businessGreetingState)

    /** Slice 503 recipients code, 0 when unknown/none. */
    val businessGreetingRecipientsCode: Int get() = BusinessGreetingLabel.recipientsCodeOfState(businessGreetingState)

    /** Slice 505 specific chats named, 0 when unknown/none. */
    val businessGreetingNamedChats: Int get() = if (businessGreetingState <= 0) 0 else (businessGreetingState - 1) % 1001

    /** Slice 477 presence, derived from the packed [businessAwayState]. */
    val hasBusinessAwayMessage: Boolean get() = businessAwayState != 0

    /** Slice 497 offline-only flag, derived from the packed [businessAwayState]. */
    val businessAwayOfflineOnly: Boolean
        get() = businessAwayState > 0 && (((businessAwayState - 1) / 1001) % 8 + 1).let { it == 2 || it in 6..8 }

    /** Slice 499 schedule code (0 unknown, 1 always, 2 outside hours, 3 custom). */
    val businessAwayScheduleCode: Int get() = BusinessAwayMessageLabel.scheduleCodeOf(businessAwayState)

    /** Slice 502 recipients code, 0 when unknown/none. */
    val businessAwayRecipientsCode: Int get() = BusinessAwayMessageLabel.recipientsCodeOfState(businessAwayState)

    /** Slice 506 specific chats named, 0 when unknown/none. */
    val businessAwayNamedChats: Int get() = if (businessAwayState <= 0) 0 else (businessAwayState - 1) % 1001

    /** Slice 507 custom-schedule window days, 0 when unknown/not custom. */
    val businessAwayCustomWindowDays: Int
        get() = if (businessAwayState <= 0) 0 else ((businessAwayState - 1) / 1001 / 264).coerceAtMost(1000)

    /** Slice 475 presence, derived from the packed [businessLocationState]. */
    val hasBusinessLocation: Boolean get() = businessLocationState != 0

    /** Slice 500 detail code (0 unknown, 1 address, 2 pin, 3 both). */
    val businessLocationDetailCode: Int get() = BusinessLocationLabel.detailCodeOf(businessLocationState)

    /** Slice 474 presence, derived from the packed [businessOpeningHoursState]. */
    val hasBusinessOpeningHours: Boolean get() = businessOpeningHoursState != 0

    /** Slice 501 weekly interval count, 0 when unknown/none. */
    val businessOpeningHoursIntervalCount: Int get() = BusinessOpeningHoursLabel.intervalCountOf(businessOpeningHoursState)

    /** Slice 504 days of the week covered, 0 when unknown/none. */
    val businessOpeningHoursDaysCovered: Int get() = if (businessOpeningHoursState <= 0) 0 else (businessOpeningHoursState - 1) % 800_008 % 8

    /** Slice 508 weekly open quarter-hours, 0 when unknown/none. */
    val businessOpeningHoursWeeklyQuarterHours: Int
        get() = BusinessOpeningHoursLabel.weeklyQuarterHoursOf(businessOpeningHoursState)

    /** Slice 487 withdrawal flag, derived from the packed [revenueState]. */
    val revenueWithdrawalEnabled: Boolean get() = RevenueStateLabel.withdrawalEnabledOf(revenueState)

    /** Slice 488 available flag, derived from the packed [revenueState]. */
    val hasAvailableRevenue: Boolean get() = RevenueStateLabel.hasAvailableOf(revenueState)

    /** Slice 489 balance flag, derived from the packed [revenueState]. */
    val hasRevenueBalance: Boolean get() = RevenueStateLabel.hasBalanceOf(revenueState)

    /** Slice 490 earned-total flag, derived from the packed [revenueState]. */
    val hasRevenueTotal: Boolean get() = RevenueStateLabel.hasTotalOf(revenueState)

    /** Slice 433 media-previews flag, derived from the packed [botInfoState]. */
    val botHasMediaPreviews: Boolean get() = BotInfoStateLabel.hasMediaPreviewsOf(botInfoState)

    /** Slice 434 emoji-status flag, derived from the packed [botInfoState]. */
    val botCanManageEmojiStatus: Boolean get() = BotInfoStateLabel.canManageEmojiStatusOf(botInfoState)

    /** Slice 435 menu-button flag, derived from the packed [botInfoState]. */
    val botHasMenuButton: Boolean get() = BotInfoStateLabel.hasMenuButtonOf(botInfoState)

    /** Slice 436 affiliate-program flag, derived from the packed [botInfoState]. */
    val botHasAffiliateProgram: Boolean get() = BotInfoStateLabel.hasAffiliateProgramOf(botInfoState)

    /** Slice 437 can-verify flag, derived from the packed [botInfoState]. */
    val botCanVerifyAccounts: Boolean get() = BotInfoStateLabel.canVerifyAccountsOf(botInfoState)

    fun isEmpty(): Boolean = this == EMPTY

    fun orNullIfEmpty(): ChatSecondaryMetadata? = if (this == EMPTY) null else this

    /**
     * Returns a copy with live-only presence/story fields cleared to defaults and
     * normalized to `null` when nothing persisted remains.
     */
    fun withoutLiveOnlyFields(): ChatSecondaryMetadata? {
        val stripped =
            if (onlineMemberCount == 0 && activeStoryState == 0) {
                this
            } else {
                copy(onlineMemberCount = 0, activeStoryState = 0)
            }
        return stripped.orNullIfEmpty()
    }

    companion object {
        val EMPTY = ChatSecondaryMetadata()
    }
}

data class ChatModel(
    val id: Long,
    val title: String,
    val lastMessage: String,
    val time: String,
    val unreadCount: Int,
    val chatType: ChatType,
    val avatarLetters: String,
    val isPinned: Boolean = false,
    val avatarPath: String? = null,
    val avatarFileId: Int = 0,
    val isPremium: Boolean = false,
    val isMuted: Boolean = false,
    val draftText: String = "",
    val pinnedMessageId: Long = 0L,
    val pinnedMessageIds: List<Long> = emptyList(),
    val isArchived: Boolean = false,
    val folderName: String = "",
    val folderPositions: Map<Int, ChatFolderPosition> = emptyMap(),
    val isSecretChat: Boolean = false,
    val secretChatId: Int = 0,
    val selfDestructTimerSec: Int = 0,
    val isForum: Boolean = false,
    val activeTopicId: Long = 0L,
    val activeTopicName: String = "",
    val isMarkedUnread: Boolean = false,
    val order: Long = 0L,
    val lastMessageDate: Long = 0L,
    val lastMessageId: Long = 0L,
    val lastReadInboxMessageId: Long = 0L,
    val canBeDeletedOnlyForSelf: Boolean = true,
    val canBeDeletedForAllUsers: Boolean = false,
    val activeChatAction: String = "",
    val unreadMentionCount: Int = 0,
    val unreadReactionCount: Int = 0,
    val unreadPollVoteCount: Int = 0,
    val blockListState: Int = 0,
    val actionBarInfo: ChatActionBarInfo? = null,
    val verificationWarningState: Int = 0,
    val restrictionState: Int = 0,
    val paidMessageStarCount: Long = 0L,
    val isInaccessibleUser: Boolean = false,
    val isDeletedAccount: Boolean = false,
    val isSavedMessages: Boolean = false,
    // Live group/channel membership from TdApi.Supergroup.status or
    // TdApi.BasicGroup.status (false when Left or Restricted with
    // isMember == false). Defaults to true for joined chats.
    val isMember: Boolean = true,
    val secondaryMetadata: ChatSecondaryMetadata? = null,
) {
    fun withSecondaryMetadata(updated: ChatSecondaryMetadata?): ChatModel {
        val normalized = updated?.orNullIfEmpty()
        return if (normalized == secondaryMetadata) this else copy(secondaryMetadata = normalized)
    }

    inline fun withSecondaryMetadata(transform: (ChatSecondaryMetadata) -> ChatSecondaryMetadata): ChatModel {
        val base = secondaryMetadata ?: ChatSecondaryMetadata.EMPTY
        return withSecondaryMetadata(transform(base))
    }

    val hasScheduledMessages: Boolean get() = secondaryMetadata?.hasScheduledMessages ?: false
    val hasProtectedContent: Boolean get() = secondaryMetadata?.hasProtectedContent ?: false
    val viewAsTopics: Boolean get() = secondaryMetadata?.viewAsTopics ?: false
    val isTranslatable: Boolean get() = secondaryMetadata?.isTranslatable ?: false
    val hasWelcomeMessages: Boolean get() = secondaryMetadata?.hasWelcomeMessages ?: false
    val welcomeMessageCount: Int get() = secondaryMetadata?.welcomeMessageCount ?: 0
    val defaultDisableNotification: Boolean get() = secondaryMetadata?.defaultDisableNotification ?: false
    val videoChatState: Int get() = secondaryMetadata?.videoChatState ?: 0
    val videoChatGroupCallId: Int get() = secondaryMetadata?.videoChatGroupCallId ?: 0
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
    val onlineMemberCount: Int get() = secondaryMetadata?.onlineMemberCount ?: 0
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
    val revenueState: Int get() = secondaryMetadata?.revenueState ?: 0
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
    val businessInfoState: Int get() = secondaryMetadata?.businessInfoState ?: 0
    val businessStartPageTitle: String get() = secondaryMetadata?.businessStartPageTitle ?: ""
    val businessStartPageMessage: String get() = secondaryMetadata?.businessStartPageMessage ?: ""
    val businessOpeningHoursState: Int get() = secondaryMetadata?.businessOpeningHoursState ?: 0
    val businessOpeningHoursTimeZoneId: String get() = secondaryMetadata?.businessOpeningHoursTimeZoneId ?: ""
    val businessLocationState: Int get() = secondaryMetadata?.businessLocationState ?: 0
    val businessGreetingState: Int get() = secondaryMetadata?.businessGreetingState ?: 0
    val businessAwayState: Int get() = secondaryMetadata?.businessAwayState ?: 0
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
    val activeStoryState: Int get() = secondaryMetadata?.activeStoryState ?: 0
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
    val botInfoState: Int get() = secondaryMetadata?.botInfoState ?: 0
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
    val textCompositionFixText: Boolean get() = secondaryMetadata?.textCompositionFixText ?: false
    val textCompositionAddEmojis: Boolean get() = secondaryMetadata?.textCompositionAddEmojis ?: false
    val aiTranslateLanguage: String get() = secondaryMetadata?.aiTranslateLanguage ?: ""
    val aiStyleName: String get() = secondaryMetadata?.aiStyleName ?: ""
    val businessBotCannotReply: Boolean get() = secondaryMetadata?.businessBotCannotReply ?: false
    val hasBusinessInfo: Boolean get() = secondaryMetadata?.hasBusinessInfo ?: false
    val hasBusinessStartPage: Boolean get() = secondaryMetadata?.hasBusinessStartPage ?: false
    val hasBusinessStartPageSticker: Boolean get() = secondaryMetadata?.hasBusinessStartPageSticker ?: false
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
    val hasBusinessLocation: Boolean get() = secondaryMetadata?.hasBusinessLocation ?: false
    val businessLocationDetailCode: Int get() = secondaryMetadata?.businessLocationDetailCode ?: 0
    val hasBusinessOpeningHours: Boolean get() = secondaryMetadata?.hasBusinessOpeningHours ?: false
    val businessOpeningHoursIntervalCount: Int get() = secondaryMetadata?.businessOpeningHoursIntervalCount ?: 0
    val businessOpeningHoursDaysCovered: Int get() = secondaryMetadata?.businessOpeningHoursDaysCovered ?: 0
    val businessOpeningHoursWeeklyQuarterHours: Int get() = secondaryMetadata?.businessOpeningHoursWeeklyQuarterHours ?: 0
    val revenueWithdrawalEnabled: Boolean get() = secondaryMetadata?.revenueWithdrawalEnabled ?: false
    val hasAvailableRevenue: Boolean get() = secondaryMetadata?.hasAvailableRevenue ?: false
    val hasRevenueBalance: Boolean get() = secondaryMetadata?.hasRevenueBalance ?: false
    val hasRevenueTotal: Boolean get() = secondaryMetadata?.hasRevenueTotal ?: false
    val botHasMediaPreviews: Boolean get() = secondaryMetadata?.botHasMediaPreviews ?: false
    val botCanManageEmojiStatus: Boolean get() = secondaryMetadata?.botCanManageEmojiStatus ?: false
    val botHasMenuButton: Boolean get() = secondaryMetadata?.botHasMenuButton ?: false
    val botHasAffiliateProgram: Boolean get() = secondaryMetadata?.botHasAffiliateProgram ?: false
    val botCanVerifyAccounts: Boolean get() = secondaryMetadata?.botCanVerifyAccounts ?: false

    fun getEffectivePinnedMessageIds(): List<Long> {
        return if (pinnedMessageIds.isNotEmpty()) {
            pinnedMessageIds
        } else if (pinnedMessageId != 0L) {
            listOf(pinnedMessageId)
        } else {
            emptyList()
        }
    }
}

enum class MessageStatus {
    SENDING,
    SENT,
    READ,
    FAILED,
}

enum class MediaType {
    NONE,
    PHOTO,
    VOICE,
    AUDIO,
    LOCATION,
    DOCUMENT,
    STICKER,
    VIDEO,
    ANIMATION,
    POLL,
    PAID_MEDIA,
    CONTACT,
    INVOICE,
    PAYMENT_RECEIPT,
    PREMIUM_GIFT_CODE,
    STAR_GIFT,
    CHECKLIST,
}

data class ChecklistTask(
    val id: Int,
    val text: String,
    val isDone: Boolean = false,
    // Unix time the task was completed (TDLib
    // ChecklistTask.completionDate, slice 582);
    // 0 means not done / unknown / legacy, so
    // no completion date is ever invented.
    // Display only.
    val completionDateSeconds: Int = 0,
)

data class MessageFormatting(
    val offset: Int,
    val length: Int,
    val kind: String,
    val url: String = "",
    val userId: Long = 0L,
)

data class ChatDraft(
    val text: String = "",
    val replyToMessageId: Long = 0L,
    val quoteText: String? = null,
    val quotePosition: Int = 0,
    // TdApi.DraftMessage.effectId synced from
    // another client; preserved on local re-save
    // so editing the draft text does not wipe
    // its message effect. 0 = no effect.
    val effectId: Long = 0L,
    // TdApi.DraftMessage.suggestedPostInfo synced
    // from another client; preserved on local
    // re-save so editing the draft text does not
    // wipe its suggested-post price / send date.
    // All zero = no suggested post.
    val suggestedPostStarCount: Long = 0L,
    val suggestedPostGramCentCount: Long = 0L,
    val suggestedPostSendDate: Int = 0,
) {
    val isEmpty: Boolean
        get() = text.isEmpty() && replyToMessageId == 0L
}

data class MessageReactionSummary(
    val key: String,
    val totalCount: Int = 1,
    val isChosen: Boolean = false,
    val recentSenderIds: List<Long> = emptyList(),
)

data class PaidReactorSummary(
    val senderId: Long = 0L,
    val isChatSender: Boolean = false,
    val senderName: String = "",
    val starCount: Long = 0L,
    val isTop: Boolean = false,
    val isMe: Boolean = false,
    val isAnonymous: Boolean = false,
)

data class PaidMediaItem(
    val fileId: Int,
    val filePath: String? = null,
    val mimeType: String = "",
    val isVideo: Boolean = false,
    val durationSeconds: Int = 0,
)

/**
 * Optional, lazily allocated secondary metadata for [MessageModel] and
 * [CachedMessage]. Holds rare message-type and attribution fields (polls,
 * checklists, invoices, payment receipts, locations, venues, stories,
 * suggested posts, fact checks, import origin, and rare flags) so plain text
 * messages keep a single `null` reference instead of 82 inline default slots.
 */
data class MessageSecondaryMetadata(
    // Video / voice display flags (persisted)
    val videoStartTimestampSeconds: Int = 0,
    val voiceNoteListened: Boolean = false,
    val videoNoteViewed: Boolean = false,
    val videoSupportsStreaming: Boolean = false,
    val videoHasStickers: Boolean = false,
    // Location / live location (latitude, longitude, locationAccuracyMeters,
    // liveHeadingDegrees, liveProximityRadiusMeters persisted; rest live-only)
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val locationAccuracyMeters: Double = 0.0,
    val livePeriodSeconds: Int = 0,
    val liveExpiresInSeconds: Int = 0,
    val liveHeadingDegrees: Int = 0,
    val liveProximityRadiusMeters: Int = 0,
    val liveLocationViewed: Boolean = false,
    // Venue (persisted)
    val venueTitle: String = "",
    val venueAddress: String = "",
    val venueType: String = "",
    // Forward navigation (persisted)
    val forwardSourceChatId: Long = 0L,
    val forwardSourceMessageId: Long = 0L,
    val forwardOriginUserId: Long = 0L,
    // Poll (persisted)
    val pollQuestion: String = "",
    val pollOptions: List<PollOption> = emptyList(),
    val pollIsAnonymous: Boolean = true,
    val pollIsClosed: Boolean = false,
    val pollTotalVoters: Int = 0,
    val pollIsQuiz: Boolean = false,
    val pollCorrectOptionIndex: Int = -1,
    val pollExplanation: String = "",
    val pollAllowsMultipleAnswers: Boolean = false,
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
    // Checklist (live-only)
    val checklistTitle: String = "",
    val checklistTasks: List<ChecklistTask> = emptyList(),
    val checklistOthersCanAddTasks: Boolean = false,
    val checklistCanAddTasks: Boolean = false,
    val checklistOthersCanMarkTasksAsDone: Boolean = false,
    val checklistCanMarkTasksAsDone: Boolean = false,
    // Invoices & payment receipts (invoiceNeedShippingAddress persisted; rest live-only)
    val invoiceTitle: String = "",
    val invoiceDescription: String = "",
    val invoiceCurrency: String = "",
    val invoiceTotalAmount: Long = 0L,
    val invoiceIsTest: Boolean = false,
    val invoiceNeedShippingAddress: Boolean = false,
    val invoiceReceiptMessageId: Long = 0L,
    val paymentReceiptInvoiceChatId: Long = 0L,
    val paymentReceiptInvoiceMessageId: Long = 0L,
    val paymentReceiptIsRecurring: Boolean = false,
    val paymentReceiptIsFirstRecurring: Boolean = false,
    // Shared story (live-only)
    val storySenderChatId: Long = 0L,
    val storyId: Int = 0,
    // Suggested posts (live-only)
    val isPaidStarSuggestedPost: Boolean = false,
    val isPaidGramSuggestedPost: Boolean = false,
    val suggestedPostState: String = "",
    val suggestedPostStarCount: Long = 0L,
    val suggestedPostGramCentCount: Long = 0L,
    // Fact check (live-only)
    val factCheckText: String = "",
    val factCheckCountryCode: String = "",
    // Import origin (live-only)
    val importedSenderName: String = "",
    val importedDateSeconds: Int = 0,
    // Rare live-only attribution / protection / timer / bot flags
    val paidReactors: List<PaidReactorSummary> = emptyList(),
    val paidMessageStarCount: Long = 0L,
    val senderBoostCount: Int = 0,
    val viaBotUsername: String = "",
    val containsUnreadMention: Boolean = false,
    val containsUnreadPollVotes: Boolean = false,
    val restrictionReason: String = "",
    val hasSensitiveContent: Boolean = false,
    val hasTimestampedMedia: Boolean = false,
    val unreadReactionCount: Int = 0,
    val autoDeleteInSeconds: Double = 0.0,
    val senderBusinessBotUserId: Long = 0L,
    val isFromOffline: Boolean = false,
    val canBeSaved: Boolean = true,
    val mediaAlbumId: Long = 0L,
    val hasGuestBotCaller: Boolean = false,
    val summaryLanguageCode: String = "",
    val selfDestructInSeconds: Double = 0.0,
    val isEphemeral: Boolean = false,
) {
    fun isEmpty(): Boolean = this == EMPTY

    fun orNullIfEmpty(): MessageSecondaryMetadata? = if (this == EMPTY) null else this

    /**
     * Returns a copy retaining only persisted cache fields, normalized to `null`
     * when all persisted secondary fields are at their defaults.
     */
    fun withoutLiveOnlyFields(): MessageSecondaryMetadata? =
        MessageSecondaryMetadata(
            videoStartTimestampSeconds = videoStartTimestampSeconds,
            voiceNoteListened = voiceNoteListened,
            videoNoteViewed = videoNoteViewed,
            videoSupportsStreaming = videoSupportsStreaming,
            videoHasStickers = videoHasStickers,
            latitude = latitude,
            longitude = longitude,
            locationAccuracyMeters = locationAccuracyMeters,
            liveHeadingDegrees = liveHeadingDegrees,
            liveProximityRadiusMeters = liveProximityRadiusMeters,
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
            invoiceNeedShippingAddress = invoiceNeedShippingAddress,
        ).orNullIfEmpty()

    companion object {
        val EMPTY = MessageSecondaryMetadata()
    }
}

data class MessageModel(
    val id: Long,
    val chatId: Long,
    val senderName: String,
    val text: String,
    val time: String,
    val isOutbound: Boolean,
    val status: MessageStatus = MessageStatus.SENT,
    val mediaType: MediaType = MediaType.NONE,
    val mediaCaption: String = "",
    val mediaFilePath: String? = null,
    val mediaFileId: Int = 0,
    val durationSeconds: Int = 0,
    val stickerEmoji: String = "",
    val isPremiumSticker: Boolean = false,
    val stickerSetId: Long = 0L,
    val replyToMessageId: Long = 0L,
    val replyToPreview: String = "",
    val isEdited: Boolean = false,
    val isPinned: Boolean = false,
    val reactions: List<MessageReactionSummary> = emptyList(),
    val canGetAddedReactions: Boolean = false,
    val forwardedFrom: String = "",
    val messageThreadId: Long = 0L,
    val selfDestructSeconds: Int = 0,
    val transcript: String = "",
    val starCount: Long = 0L,
    val isPaidMediaLocked: Boolean = false,
    val paidMediaCount: Int = 0,
    val paidMediaItems: List<PaidMediaItem> = emptyList(),
    val mediaMimeType: String = "",
    val stickerFormat: String = "",
    val hasBotButtons: Boolean = false,
    val formatting: List<MessageFormatting> = emptyList(),
    val linkPreview: LinkPreviewSummary? = null,
    // Message effect (B13): TDLib effectId plus the emoji/Premium
    // flag resolved via GetMessageEffect (blank until resolved).
    val effectId: Long = 0L,
    val effectEmoji: String = "",
    val effectIsPremium: Boolean = false,
    // Channel-post counts (C7): TDLib interactionInfo (reply count
    // from its replyInfo); 0 elsewhere.
    val viewCount: Int = 0,
    val forwardCount: Int = 0,
    val replyCount: Int = 0,
    // Channel-post author signature (TDLib authorSignature):
    // the signing admin's name, blank for unsigned posts.
    val authorSignature: String = "",
    // Sender's tag/title in this chat (TDLib senderTag): the
    // member tag a supergroup assigns, blank when untagged.
    val senderTag: String = "",
    // Sender's user id when the sender is a user (0 for chat
    // senders / unknown): powers "Message <sender>" from a
    // group message's Options menu.
    val senderUserId: Long = 0L,
    val hasSpoiler: Boolean = false,
    val isViewOnce: Boolean = false,
    val isExpiredMedia: Boolean = false,
    // Send date, epoch seconds (TDLib Message.date); 0 when
    // unknown (local echo, legacy cache). Drives the date
    // dividers between days; display only.
    val dateSeconds: Int = 0,
    // True when this message is a channel post (TDLib
    // Message.isChannelPost), e.g. auto-forwarded into
    // a discussion group; display only, never marks
    // anything read.
    val isChannelPost: Boolean = false,
    val secondaryMetadata: MessageSecondaryMetadata? = null,
) {
    fun withSecondaryMetadata(updated: MessageSecondaryMetadata?): MessageModel {
        val normalized = updated?.orNullIfEmpty()
        return if (normalized == secondaryMetadata) this else copy(secondaryMetadata = normalized)
    }

    inline fun withSecondaryMetadata(transform: (MessageSecondaryMetadata) -> MessageSecondaryMetadata): MessageModel {
        val base = secondaryMetadata ?: MessageSecondaryMetadata.EMPTY
        return withSecondaryMetadata(transform(base))
    }

    val videoStartTimestampSeconds: Int get() = secondaryMetadata?.videoStartTimestampSeconds ?: 0
    val voiceNoteListened: Boolean get() = secondaryMetadata?.voiceNoteListened ?: false
    val videoNoteViewed: Boolean get() = secondaryMetadata?.videoNoteViewed ?: false
    val videoSupportsStreaming: Boolean get() = secondaryMetadata?.videoSupportsStreaming ?: false
    val videoHasStickers: Boolean get() = secondaryMetadata?.videoHasStickers ?: false
    val latitude: Double get() = secondaryMetadata?.latitude ?: 0.0
    val longitude: Double get() = secondaryMetadata?.longitude ?: 0.0
    val locationAccuracyMeters: Double get() = secondaryMetadata?.locationAccuracyMeters ?: 0.0
    val livePeriodSeconds: Int get() = secondaryMetadata?.livePeriodSeconds ?: 0
    val liveExpiresInSeconds: Int get() = secondaryMetadata?.liveExpiresInSeconds ?: 0
    val liveHeadingDegrees: Int get() = secondaryMetadata?.liveHeadingDegrees ?: 0
    val liveProximityRadiusMeters: Int get() = secondaryMetadata?.liveProximityRadiusMeters ?: 0
    val liveLocationViewed: Boolean get() = secondaryMetadata?.liveLocationViewed ?: false
    val venueTitle: String get() = secondaryMetadata?.venueTitle ?: ""
    val venueAddress: String get() = secondaryMetadata?.venueAddress ?: ""
    val venueType: String get() = secondaryMetadata?.venueType ?: ""
    val forwardSourceChatId: Long get() = secondaryMetadata?.forwardSourceChatId ?: 0L
    val forwardSourceMessageId: Long get() = secondaryMetadata?.forwardSourceMessageId ?: 0L
    val forwardOriginUserId: Long get() = secondaryMetadata?.forwardOriginUserId ?: 0L
    val pollQuestion: String get() = secondaryMetadata?.pollQuestion ?: ""
    val pollOptions: List<PollOption> get() = secondaryMetadata?.pollOptions ?: emptyList()
    val pollIsAnonymous: Boolean get() = secondaryMetadata?.pollIsAnonymous ?: true
    val pollIsClosed: Boolean get() = secondaryMetadata?.pollIsClosed ?: false
    val pollTotalVoters: Int get() = secondaryMetadata?.pollTotalVoters ?: 0
    val pollIsQuiz: Boolean get() = secondaryMetadata?.pollIsQuiz ?: false
    val pollCorrectOptionIndex: Int get() = secondaryMetadata?.pollCorrectOptionIndex ?: -1
    val pollExplanation: String get() = secondaryMetadata?.pollExplanation ?: ""
    val pollAllowsMultipleAnswers: Boolean get() = secondaryMetadata?.pollAllowsMultipleAnswers ?: false
    val pollMembersOnly: Boolean get() = secondaryMetadata?.pollMembersOnly ?: false
    val pollVoteRestriction: String get() = secondaryMetadata?.pollVoteRestriction ?: ""
    val pollCountryCodes: String get() = secondaryMetadata?.pollCountryCodes ?: ""
    val pollAllowsRevoting: Boolean get() = secondaryMetadata?.pollAllowsRevoting ?: false
    val pollCanGetVoters: Boolean get() = secondaryMetadata?.pollCanGetVoters ?: false
    val pollResultsHidden: Boolean get() = secondaryMetadata?.pollResultsHidden ?: false
    val pollCloseDate: Int get() = secondaryMetadata?.pollCloseDate ?: 0
    val pollCanAddOption: Boolean get() = secondaryMetadata?.pollCanAddOption ?: false
    val pollDescription: String get() = secondaryMetadata?.pollDescription ?: ""
    val pollMediaKind: String get() = secondaryMetadata?.pollMediaKind ?: ""
    val checklistTitle: String get() = secondaryMetadata?.checklistTitle ?: ""
    val checklistTasks: List<ChecklistTask> get() = secondaryMetadata?.checklistTasks ?: emptyList()
    val checklistOthersCanAddTasks: Boolean get() = secondaryMetadata?.checklistOthersCanAddTasks ?: false
    val checklistCanAddTasks: Boolean get() = secondaryMetadata?.checklistCanAddTasks ?: false
    val checklistOthersCanMarkTasksAsDone: Boolean get() = secondaryMetadata?.checklistOthersCanMarkTasksAsDone ?: false
    val checklistCanMarkTasksAsDone: Boolean get() = secondaryMetadata?.checklistCanMarkTasksAsDone ?: false
    val invoiceTitle: String get() = secondaryMetadata?.invoiceTitle ?: ""
    val invoiceDescription: String get() = secondaryMetadata?.invoiceDescription ?: ""
    val invoiceCurrency: String get() = secondaryMetadata?.invoiceCurrency ?: ""
    val invoiceTotalAmount: Long get() = secondaryMetadata?.invoiceTotalAmount ?: 0L
    val invoiceIsTest: Boolean get() = secondaryMetadata?.invoiceIsTest ?: false
    val invoiceNeedShippingAddress: Boolean get() = secondaryMetadata?.invoiceNeedShippingAddress ?: false
    val invoiceReceiptMessageId: Long get() = secondaryMetadata?.invoiceReceiptMessageId ?: 0L
    val paymentReceiptInvoiceChatId: Long get() = secondaryMetadata?.paymentReceiptInvoiceChatId ?: 0L
    val paymentReceiptInvoiceMessageId: Long get() = secondaryMetadata?.paymentReceiptInvoiceMessageId ?: 0L
    val paymentReceiptIsRecurring: Boolean get() = secondaryMetadata?.paymentReceiptIsRecurring ?: false
    val paymentReceiptIsFirstRecurring: Boolean get() = secondaryMetadata?.paymentReceiptIsFirstRecurring ?: false
    val storySenderChatId: Long get() = secondaryMetadata?.storySenderChatId ?: 0L
    val storyId: Int get() = secondaryMetadata?.storyId ?: 0
    val isPaidStarSuggestedPost: Boolean get() = secondaryMetadata?.isPaidStarSuggestedPost ?: false
    val isPaidGramSuggestedPost: Boolean get() = secondaryMetadata?.isPaidGramSuggestedPost ?: false
    val suggestedPostState: String get() = secondaryMetadata?.suggestedPostState ?: ""
    val suggestedPostStarCount: Long get() = secondaryMetadata?.suggestedPostStarCount ?: 0L
    val suggestedPostGramCentCount: Long get() = secondaryMetadata?.suggestedPostGramCentCount ?: 0L
    val factCheckText: String get() = secondaryMetadata?.factCheckText ?: ""
    val factCheckCountryCode: String get() = secondaryMetadata?.factCheckCountryCode ?: ""
    val importedSenderName: String get() = secondaryMetadata?.importedSenderName ?: ""
    val importedDateSeconds: Int get() = secondaryMetadata?.importedDateSeconds ?: 0
    val paidReactors: List<PaidReactorSummary> get() = secondaryMetadata?.paidReactors ?: emptyList()
    val paidMessageStarCount: Long get() = secondaryMetadata?.paidMessageStarCount ?: 0L
    val senderBoostCount: Int get() = secondaryMetadata?.senderBoostCount ?: 0
    val viaBotUsername: String get() = secondaryMetadata?.viaBotUsername ?: ""
    val containsUnreadMention: Boolean get() = secondaryMetadata?.containsUnreadMention ?: false
    val containsUnreadPollVotes: Boolean get() = secondaryMetadata?.containsUnreadPollVotes ?: false
    val restrictionReason: String get() = secondaryMetadata?.restrictionReason ?: ""
    val hasSensitiveContent: Boolean get() = secondaryMetadata?.hasSensitiveContent ?: false
    val hasTimestampedMedia: Boolean get() = secondaryMetadata?.hasTimestampedMedia ?: false
    val unreadReactionCount: Int get() = secondaryMetadata?.unreadReactionCount ?: 0
    val autoDeleteInSeconds: Double get() = secondaryMetadata?.autoDeleteInSeconds ?: 0.0
    val senderBusinessBotUserId: Long get() = secondaryMetadata?.senderBusinessBotUserId ?: 0L
    val isFromOffline: Boolean get() = secondaryMetadata?.isFromOffline ?: false
    val canBeSaved: Boolean get() = secondaryMetadata?.canBeSaved ?: true
    val mediaAlbumId: Long get() = secondaryMetadata?.mediaAlbumId ?: 0L
    val hasGuestBotCaller: Boolean get() = secondaryMetadata?.hasGuestBotCaller ?: false
    val summaryLanguageCode: String get() = secondaryMetadata?.summaryLanguageCode ?: ""
    val selfDestructInSeconds: Double get() = secondaryMetadata?.selfDestructInSeconds ?: 0.0
    val isEphemeral: Boolean get() = secondaryMetadata?.isEphemeral ?: false

    @Transient
    @Volatile
    var formattedText: CharSequence? = null

    @Transient
    @Volatile
    var formattedCaption: CharSequence? = null

    fun invalidateFormattedText() {
        formattedText = null
        formattedCaption = null
    }
}

data class MessageSearchResult(
    val messageId: Long,
    val chatId: Long,
    val chatTitle: String,
    val senderName: String,
    val text: String,
    val time: String,
    val dateMillis: Long = 0L,
    val dateLabel: String = "",
    val attachmentSummary: String = "",
)

enum class CallState {
    PENDING,
    EXCHANGING_KEYS,
    CONNECTING,
    READY,
    HANGING_UP,
    DISCARDED,
    ERROR,
}

enum class CallAudioRouteType {
    EARPIECE,
    SPEAKER,
    WIRED_HEADSET,
    BLUETOOTH,
}

data class CallAudioRoute(
    val id: String,
    val type: CallAudioRouteType,
    val label: String,
    val deviceId: Int? = null,
) {
    fun indicatorLabel(): String =
        when (type) {
            CallAudioRouteType.SPEAKER -> "🔊 $label"
            CallAudioRouteType.EARPIECE -> "🔈 $label"
            CallAudioRouteType.WIRED_HEADSET -> "🎧 $label"
            CallAudioRouteType.BLUETOOTH -> "🎧 $label"
        }

    fun optionLabel(isActive: Boolean): String = if (isActive) "✓ ${indicatorLabel()}" else indicatorLabel()

    companion object {
        val EARPIECE = CallAudioRoute(id = "earpiece", type = CallAudioRouteType.EARPIECE, label = "Earpiece")
        val SPEAKER = CallAudioRoute(id = "speaker", type = CallAudioRouteType.SPEAKER, label = "Speaker")
    }
}

data class ActiveCall(
    val callId: Int,
    val userId: Long,
    val userName: String,
    val isOutgoing: Boolean,
    val state: CallState,
    val durationSec: Int = 0,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isVideo: Boolean = false,
    val verificationEmojis: List<String> = emptyList(),
    val audioRoute: CallAudioRoute = if (isSpeakerOn) CallAudioRoute.SPEAKER else CallAudioRoute.EARPIECE,
    val availableAudioRoutes: List<CallAudioRoute> = listOf(CallAudioRoute.EARPIECE, CallAudioRoute.SPEAKER),
)

data class SlowModeState(
    val chatId: Long,
    val delaySeconds: Int = 0,
    val expiresAtEpochMs: Long = 0L,
) {
    companion object {
        private const val MILLIS_PER_SECOND = 1000L
        private const val CEILING_ROUNDING_OFFSET_MS = 999L
    }

    fun remainingSeconds(currentTimeMs: Long = System.currentTimeMillis()): Int {
        if (expiresAtEpochMs <= currentTimeMs) return 0
        val diffMs = expiresAtEpochMs - currentTimeMs
        return ((diffMs + CEILING_ROUNDING_OFFSET_MS) / MILLIS_PER_SECOND).toInt()
    }

    val isActive: Boolean
        get() = remainingSeconds() > 0
}

data class ProfilePhotoItem(
    val photoId: Long = 0L,
    val fileId: Int,
    val localPath: String? = null,
    val width: Int = 0,
    val height: Int = 0,
    val addedDate: Int = 0,
)

data class ChatProfile(
    val chatId: Long,
    val title: String,
    val chatType: ChatType,
    val avatarPath: String? = null,
    val avatarLetters: String = "TG",
    val statusText: String = "",
    val username: String = "",
    val phoneNumber: String = "",
    val bio: String = "",
    val memberCount: Int = 0,
    val isMuted: Boolean = false,
    val isPremium: Boolean = false,
    val isForum: Boolean = false,
    val isSecretChat: Boolean = false,
    val selfDestructTimerSec: Int = 0,
    val members: List<GroupMember> = emptyList(),
    val slowModeDelay: Int = 0,
    val slowModeDelayExpiresIn: Double = 0.0,
    val userId: Long = 0L,
    val firstName: String = "",
    val lastName: String = "",
    val isContact: Boolean = false,
    val profilePhotos: List<ProfilePhotoItem> = emptyList(),
    val groupInCommonCount: Int = 0,
    val blockListState: Int = BlockedChatLabel.NONE,
)

data class StickerItem(
    val fileId: Int,
    val emoji: String = "",
    val filePath: String? = null,
    val setName: String = "",
    val customEmojiId: Long = 0L,
)

data class StickerSetModel(
    val id: Long,
    val title: String,
    val stickers: List<StickerItem> = emptyList(),
    val name: String = "",
    val isInstalled: Boolean = false,
    val isCustomEmoji: Boolean = false,
    val isMask: Boolean = false,
)

data class SavedGifItem(
    val fileId: Int,
    val filePath: String? = null,
    val durationSeconds: Int = 0,
    val caption: String = "",
    val queryId: Long = 0L,
    val resultId: String = "",
)

data class ContactModel(
    val userId: Long,
    val firstName: String,
    val lastName: String,
    val phoneNumber: String,
    val username: String = "",
    val isOnline: Boolean = false,
    /** Epoch millis of the last-seen moment for offline contacts, null when unknown or online. */
    val lastSeenMillis: Long? = null,
)

data class ProfileBirthdate(
    val day: Int,
    val month: Int,
    val year: Int = 0,
)

data class PersonalChatOption(
    val chatId: Long,
    val title: String,
)

data class UserProfileModel(
    val userId: Long,
    val firstName: String,
    val lastName: String,
    val phoneNumber: String,
    val username: String = "",
    val bio: String = "",
    /** TDLib id of the current profile photo, 0 when none (C12). */
    val profilePhotoId: Long = 0L,
    val birthdateDay: Int? = null,
    val birthdateMonth: Int? = null,
    val birthdateYear: Int? = null,
    val personalChatId: Long = 0L,
    val personalChatTitle: String = "",
)

data class SessionModel(
    val id: Long,
    val isCurrent: Boolean,
    val deviceModel: String,
    val platform: String,
    val systemVersion: String,
    val appName: String,
    val appVersion: String,
    val ip: String,
    val country: String,
    val activeDate: String,
)

data class ConnectedWebsiteModel(
    val id: Long,
    val domainName: String,
    val botUserId: Long,
    val browser: String,
    val platform: String,
    val ipAddress: String,
    val location: String,
    val loginDate: String,
    val lastActiveDate: String,
)

enum class ProxyType {
    SOCKS5,
    MTPROTO,
}

data class ProxyItem(
    val id: Int = 0,
    val server: String = "",
    val port: Int = 1080,
    val type: ProxyType = ProxyType.SOCKS5,
    val username: String = "",
    val password: String = "",
    val secret: String = "",
    val isEnabled: Boolean = false,
)
