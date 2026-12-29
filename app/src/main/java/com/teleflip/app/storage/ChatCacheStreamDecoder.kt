package com.teleflip.app.storage

import com.teleflip.app.model.BotInfoStateLabel
import com.teleflip.app.model.BusinessAwayMessageLabel
import com.teleflip.app.model.BusinessGreetingLabel
import com.teleflip.app.model.BusinessInfoLabel
import com.teleflip.app.model.BusinessLocationLabel
import com.teleflip.app.model.BusinessOpeningHoursLabel
import com.teleflip.app.model.ChatFolderPolicy.decodeFolderPositions
import com.teleflip.app.model.ChatFolderPosition
import com.teleflip.app.model.ChatMessageSenderInfo
import com.teleflip.app.model.ChatSecondaryMetadata
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.RevenueStateLabel

/**
 * Single-pass streaming JSONL decoder for [CachedChat].
 *
 * Scans each line directly into a mutable [CachedChatBuilder] without
 * allocating an intermediate `LinkedHashMap<String, Any?>`, boxing
 * primitives, or performing secondary `copy()` passes. Secondary metadata
 * storage is allocated lazily on the first non-default secondary key and
 * normalized back to `null` when all secondary fields are default.
 */
internal object ChatCacheStreamDecoder {
    private val fieldDispatch: Map<String, (CachedChatBuilder, JsonStreamReader) -> Boolean> =
        HashMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>(384).also { map ->
            registerFieldsGroup1(map)
            registerFieldsGroup2(map)
            registerFieldsGroup3(map)
            registerFieldsGroup4(map)
            registerFieldsGroup5(map)
            registerFieldsGroup6(map)
            registerFieldsGroup7(map)
            registerFieldsGroup8(map)
            registerFieldsGroup9(map)
            registerFieldsGroup10(map)
            registerFieldsGroup11(map)
            registerFieldsGroup12(map)
            registerFieldsGroup13(map)
            registerFieldsGroup14(map)
            registerFieldsGroup15(map)
            registerFieldsGroup16(map)
            registerFieldsGroup17(map)
            registerFieldsGroup18(map)
            registerFieldsGroup19(map)
            registerFieldsGroup20(map)
            registerFieldsGroup21(map)
            registerFieldsGroup22(map)
            registerFieldsGroup23(map)
        }

    fun decodeChat(line: String): CachedChat? {
        val reader = JsonStreamReader(line)
        val builder = CachedChatBuilder()
        if (!reader.readObject(builder, fieldDispatch)) return null
        if (!builder.hasId || builder.invalidChatType) return null
        return builder.build()
    }
}

private class CachedChatBuilder {
    var hasId: Boolean = false
    var id: Long = 0L
    var title: String = ""
    var lastMessage: String = ""
    var time: String = ""
    var unreadCount: Int = 0
    var chatType: ChatType = ChatType.DIRECT
    var invalidChatType: Boolean = false
    var avatarLetters: String = ""
    var isPinned: Boolean = false
    var isMuted: Boolean = false
    var draftText: String = ""
    var pinnedMessageIds: List<Long> = emptyList()
    var isArchived: Boolean = false
    var folderName: String = ""
    var order: Long = 0L
    var lastMessageDate: Long = 0L
    var lastMessageId: Long = 0L
    var isMarkedUnread: Boolean = false
    var avatarPath: String? = null
    var avatarFileId: Int = 0
    var folderPositions: Map<Int, ChatFolderPosition> = emptyMap()
    var unreadMentionCount: Int = 0
    var unreadReactionCount: Int = 0
    var unreadPollVoteCount: Int = 0
    var blockListState: Int = 0
    var verificationWarningState: Int = 0
    var restrictionState: Int = 0
    var paidMessageStarCount: Long = 0L
    var isInaccessibleUser: Boolean = false
    var isDeletedAccount: Boolean = false

    private var secondary: SecondaryMetadataBuilder? = null

    fun sec(): SecondaryMetadataBuilder = secondary ?: SecondaryMetadataBuilder().also { secondary = it }

    fun build(): CachedChat =
        CachedChat(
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
            secondaryMetadata = secondary?.build(),
        )
}

private class SecondaryMetadataBuilder {
    var hasScheduledMessages: Boolean = false
    var hasProtectedContent: Boolean = false
    var viewAsTopics: Boolean = false
    var isTranslatable: Boolean = false
    var hasWelcomeMessages: Boolean = false
    var welcomeMessageCount: Int = 0
    var defaultDisableNotification: Boolean = false
    var videoChatState: Int = 0
    var videoChatHasDefaultParticipant: Boolean = false
    var pendingJoinRequestCount: Int = 0
    var hasEmojiStatus: Boolean = false
    var emojiStatusExpirationDate: Int = 0
    var hasReplyKeyboard: Boolean = false
    var hasGiftColors: Boolean = false
    var hasEmojiBackground: Boolean = false
    var hasProfileAccentColor: Boolean = false
    var hasBusinessBotManageBar: Boolean = false
    var actionBarState: Int = 0
    var hasTextComposition: Boolean = false
    var availableReactionsState: Int = 0
    var hasMessageSenderChoice: Boolean = false
    var messageSenderUserId: Long = 0L
    var messageSenderChatId: Long = 0L
    var messageSenderName: String = ""
    var isReadOnlyGroup: Boolean = false
    var isTextOnlyGroup: Boolean = false
    var isReactionsOffGroup: Boolean = false
    var isLinkPreviewsOffGroup: Boolean = false
    var isPinningOffGroup: Boolean = false
    var isInvitesOffGroup: Boolean = false
    var isOtherMessagesOffGroup: Boolean = false
    var isPollsOffGroup: Boolean = false
    var isInfoLockedGroup: Boolean = false
    var isTopicsLockedGroup: Boolean = false
    var isTagEditableGroup: Boolean = false
    var secretChatState: Int = 0
    var secretChatOrigin: Int = 0
    var secretChatLayer: Int = 0
    var hasHiddenMembers: Boolean = false
    var hasAggressiveAntiSpamEnabled: Boolean = false
    var usesUnofficialApp: Boolean = false
    var groupInCommonCount: Int = 0
    var hasPinnedStories: Boolean = false
    var giftCount: Int = 0
    var myBoostCount: Int = 0
    var hasPostedToProfileStories: Boolean = false
    var unrestrictBoostCount: Int = 0
    var restrictedCount: Int = 0
    var bannedCount: Int = 0
    var administratorCount: Int = 0
    var canSendGift: Boolean = false
    var canHaveSponsoredMessages: Boolean = false
    var hasPaidMediaAllowed: Boolean = false
    var hasGuardBot: Boolean = false
    var hasPrimaryInviteLink: Boolean = false
    var hasPaidInviteLink: Boolean = false
    var inviteLinkExpirationDate: Int = 0
    var inviteLinkExpiredMemberCount: Int = 0
    var isInCommunity: Boolean = false
    var isHiddenInCommunity: Boolean = false
    var communityHistoryHidden: Boolean = false
    var communityAddChatRequestCount: Int = 0
    var revenueWithdrawalEnabled: Boolean = false
    var hasAvailableRevenue: Boolean = false
    var hasRevenueBalance: Boolean = false
    var hasRevenueTotal: Boolean = false
    var wasUpgradedFromBasicGroup: Boolean = false
    var canHideMembers: Boolean = false
    var basicGroupCreatedByYou: Boolean = false
    var canSetLocation: Boolean = false
    var canSetStickerSet: Boolean = false
    var canToggleAggressiveAntiSpam: Boolean = false
    var canGetStatistics: Boolean = false
    var canGetRevenueStatistics: Boolean = false
    var canGetStarRevenueStatistics: Boolean = false
    var canEnablePaidReaction: Boolean = false
    var canEnablePaidMessages: Boolean = false
    var historyVisibleToNewMembers: Boolean = false
    var hasGroupStickerSet: Boolean = false
    var setChatBackground: Boolean = false
    var hasPersonalChat: Boolean = false
    var hasSharedTheme: Boolean = false
    var botVerified: Boolean = false
    var botVerificationDescription: String = ""
    var sponsoredMessagesEnabled: Boolean = false
    var voiceNotesRestricted: Boolean = false
    var privateForwards: Boolean = false
    var privateCalls: Boolean = false
    var phonePrivacyException: Boolean = false
    var cannotBeCalled: Boolean = false
    var memberListUnavailable: Boolean = false
    var cannotBeReported: Boolean = false
    var noVideoCalls: Boolean = false
    var hasProfileAudio: Boolean = false
    var hasTonWalletCard: Boolean = false
    var hasBusinessInfo: Boolean = false
    var hasBusinessStartPage: Boolean = false
    var hasBusinessStartPageSticker: Boolean = false
    var businessStartPageTitle: String = ""
    var businessStartPageMessage: String = ""
    var hasBusinessOpeningHours: Boolean = false
    var businessOpeningHoursIntervalCount: Int = 0
    var businessOpeningHoursDaysCovered: Int = 0
    var businessOpeningHoursWeeklyQuarterHours: Int = 0
    var businessOpeningHoursTimeZoneId: String = ""
    var hasBusinessLocation: Boolean = false
    var businessLocationDetailCode: Int = 0
    var hasBusinessGreetingMessage: Boolean = false
    var businessGreetingInactivityDays: Int = 0
    var businessGreetingRecipientsCode: Int = 0
    var businessGreetingNamedChats: Int = 0
    var hasBusinessAwayMessage: Boolean = false
    var businessAwayOfflineOnly: Boolean = false
    var businessAwayScheduleCode: Int = 0
    var businessAwayRecipientsCode: Int = 0
    var businessAwayNamedChats: Int = 0
    var businessAwayCustomWindowDays: Int = 0
    var hasPublicPhoto: Boolean = false
    var hasPersonalPhoto: Boolean = false
    var showsGiftButton: Boolean = false
    var acceptedGiftTypeMask: Int = 0
    var userRatingLevel: Int = 0
    var hasCustomEmojiStickerSet: Boolean = false
    var mentionAlertsOff: Boolean = false
    var pinnedAlertsOff: Boolean = false
    var storiesMuted: Boolean = false
    var previewHidden: Boolean = false
    var storyPosterHidden: Boolean = false
    var hasCustomStorySound: Boolean = false
    var hasCustomSound: Boolean = false
    var muteUntilEpochSeconds: Long = 0L
    var birthdateCode: Int = 0
    var mainProfileTabState: Int = 0
    var incomingPaidMessageStarCount: Long = 0L
    var hasAutomaticTranslation: Boolean = false
    var hasLinkedChat: Boolean = false
    var joinByRequest: Boolean = false
    var joinToSendMessages: Boolean = false
    var hasLocation: Boolean = false
    var isDirectMessagesGroup: Boolean = false
    var isBroadcastGroup: Boolean = false
    var hasDirectMessagesGroup: Boolean = false
    var hasForumTabs: Boolean = false
    var isAdministeredDirectMessagesGroup: Boolean = false
    var signMessages: Boolean = false
    var showMessageSender: Boolean = false
    var hasForumSidebar: Boolean = false
    var isSlowModeEnabled: Boolean = false
    var boostLevel: Int = 0
    var memberCount: Int = 0
    var supergroupCreatedDate: Int = 0
    var myRoleState: Int = 0
    var myMemberUntilDate: Int = 0
    var basicGroupState: Int = 0
    var publicUsername: String = ""
    var hasCollectibleUsername: Boolean = false
    var hasDisabledUsername: Boolean = false
    var hasSecondaryUsername: Boolean = false
    var hasBotVerificationIcon: Boolean = false
    var userLanguageCode: String = ""
    var isCloseFriend: Boolean = false
    var restrictsNewChats: Boolean = false
    var isSupport: Boolean = false
    var isMutualContact: Boolean = false
    var isContact: Boolean = false
    var addedToAttachmentMenu: Boolean = false
    var isVerified: Boolean = false
    var isBot: Boolean = false
    var botReadsAllGroupMessages: Boolean = false
    var botCanJoinGroups: Boolean = false
    var botNeedsLocation: Boolean = false
    var botConnectsToBusiness: Boolean = false
    var botCanManageBots: Boolean = false
    var botHasTopics: Boolean = false
    var botAllowsTopicCreation: Boolean = false
    var botIsGuard: Boolean = false
    var botSupportsGuestQueries: Boolean = false
    var botCanJoinAttachmentMenu: Boolean = false
    var botHasTopicSidebar: Boolean = false
    var botActiveUserCount: Int = 0
    var botInlinePlaceholder: String = ""
    var botPrivacyPolicyUrl: String = ""
    var botHasManager: Boolean = false
    var ratingAtMaximumLevel: Boolean = false
    var pendingRatingLevel: Int = 0
    var pendingRatingDate: Int = 0
    var ratingProgressPercent: Int = 0
    var hasUserNote: Boolean = false
    var botHasMediaPreviews: Boolean = false
    var botCanManageEmojiStatus: Boolean = false
    var botHasMenuButton: Boolean = false
    var botHasAffiliateProgram: Boolean = false
    var botCanVerifyAccounts: Boolean = false
    var botCanSetVerificationDescription: Boolean = false
    var botGroupAdminRights: Boolean = false
    var botChannelAdminRights: Boolean = false
    var botCanEdit: Boolean = false
    var botShortDescription: String = ""
    var botCommandCount: Int = 0
    var botDescription: String = ""
    var botHasDescriptionPhoto: Boolean = false
    var botHasDescriptionAnimation: Boolean = false
    var botRevenueStatistics: Boolean = false
    var botHasWebAppColors: Boolean = false
    var hasAnimatedChatPhoto: Boolean = false
    var photoByYou: Boolean = false
    var businessBotPaused: Boolean = false
    var businessBotCannotReply: Boolean = false
    var textCompositionFixText: Boolean = false
    var textCompositionAddEmojis: Boolean = false
    var aiTranslateLanguage: String = ""
    var aiStyleName: String = ""

    fun build(): ChatSecondaryMetadata? = applyPackedAndTail(applyBotAndProfile(buildCoreSecondary())).orNullIfEmpty()

    private fun buildCoreSecondary(): ChatSecondaryMetadata =
        ChatSecondaryMetadata(
            hasScheduledMessages = hasScheduledMessages,
            hasProtectedContent = hasProtectedContent,
            viewAsTopics = viewAsTopics,
            isTranslatable = isTranslatable,
            hasWelcomeMessages = hasWelcomeMessages,
            welcomeMessageCount = welcomeMessageCount,
            defaultDisableNotification = defaultDisableNotification,
            videoChatState = videoChatState,
            videoChatHasDefaultParticipant = videoChatHasDefaultParticipant,
            pendingJoinRequestCount = pendingJoinRequestCount,
            hasEmojiStatus = hasEmojiStatus,
            emojiStatusExpirationDate = emojiStatusExpirationDate,
            hasReplyKeyboard = hasReplyKeyboard,
            hasGiftColors = hasGiftColors,
            hasEmojiBackground = hasEmojiBackground,
            hasProfileAccentColor = hasProfileAccentColor,
            hasBusinessBotManageBar = hasBusinessBotManageBar,
            actionBarState = actionBarState,
            hasTextComposition = hasTextComposition,
            availableReactionsState = availableReactionsState,
            hasMessageSenderChoice = hasMessageSenderChoice,
            messageSenderInfo =
                if (messageSenderUserId != 0L || messageSenderChatId != 0L || messageSenderName.isNotEmpty()) {
                    ChatMessageSenderInfo(
                        userId = messageSenderUserId,
                        chatId = messageSenderChatId,
                        displayName = messageSenderName,
                    )
                } else {
                    null
                },
            isReadOnlyGroup = isReadOnlyGroup,
            isTextOnlyGroup = isTextOnlyGroup,
            isReactionsOffGroup = isReactionsOffGroup,
            isLinkPreviewsOffGroup = isLinkPreviewsOffGroup,
            isPinningOffGroup = isPinningOffGroup,
            isInvitesOffGroup = isInvitesOffGroup,
            isOtherMessagesOffGroup = isOtherMessagesOffGroup,
            isPollsOffGroup = isPollsOffGroup,
            isInfoLockedGroup = isInfoLockedGroup,
            isTopicsLockedGroup = isTopicsLockedGroup,
            isTagEditableGroup = isTagEditableGroup,
            secretChatState = secretChatState,
            secretChatOrigin = secretChatOrigin,
            secretChatLayer = secretChatLayer,
            hasHiddenMembers = hasHiddenMembers,
            hasAggressiveAntiSpamEnabled = hasAggressiveAntiSpamEnabled,
            usesUnofficialApp = usesUnofficialApp,
            groupInCommonCount = groupInCommonCount,
            hasPinnedStories = hasPinnedStories,
            giftCount = giftCount,
            myBoostCount = myBoostCount,
            hasPostedToProfileStories = hasPostedToProfileStories,
            unrestrictBoostCount = unrestrictBoostCount,
            restrictedCount = restrictedCount,
            bannedCount = bannedCount,
            administratorCount = administratorCount,
            canSendGift = canSendGift,
            canHaveSponsoredMessages = canHaveSponsoredMessages,
            hasPaidMediaAllowed = hasPaidMediaAllowed,
            hasGuardBot = hasGuardBot,
            hasPrimaryInviteLink = hasPrimaryInviteLink,
            hasPaidInviteLink = hasPaidInviteLink,
            inviteLinkExpirationDate = inviteLinkExpirationDate,
            inviteLinkExpiredMemberCount = inviteLinkExpiredMemberCount,
            isInCommunity = isInCommunity,
            isHiddenInCommunity = isHiddenInCommunity,
            communityHistoryHidden = communityHistoryHidden,
            communityAddChatRequestCount = communityAddChatRequestCount,
            wasUpgradedFromBasicGroup = wasUpgradedFromBasicGroup,
            canHideMembers = canHideMembers,
            basicGroupCreatedByYou = basicGroupCreatedByYou,
            canSetLocation = canSetLocation,
            canSetStickerSet = canSetStickerSet,
            canToggleAggressiveAntiSpam = canToggleAggressiveAntiSpam,
            canGetStatistics = canGetStatistics,
            canGetRevenueStatistics = canGetRevenueStatistics,
            canGetStarRevenueStatistics = canGetStarRevenueStatistics,
            canEnablePaidReaction = canEnablePaidReaction,
            canEnablePaidMessages = canEnablePaidMessages,
            historyVisibleToNewMembers = historyVisibleToNewMembers,
            hasGroupStickerSet = hasGroupStickerSet,
            setChatBackground = setChatBackground,
            hasPersonalChat = hasPersonalChat,
            hasSharedTheme = hasSharedTheme,
        )

    private fun applyBotAndProfile(base: ChatSecondaryMetadata): ChatSecondaryMetadata =
        base.copy(
            botVerified = botVerified,
            botVerificationDescription = botVerificationDescription,
            sponsoredMessagesEnabled = sponsoredMessagesEnabled,
            voiceNotesRestricted = voiceNotesRestricted,
            privateForwards = privateForwards,
            privateCalls = privateCalls,
            phonePrivacyException = phonePrivacyException,
            cannotBeCalled = cannotBeCalled,
            memberListUnavailable = memberListUnavailable,
            cannotBeReported = cannotBeReported,
            noVideoCalls = noVideoCalls,
            hasProfileAudio = hasProfileAudio,
            hasTonWalletCard = hasTonWalletCard,
            businessStartPageTitle = businessStartPageTitle,
            businessStartPageMessage = businessStartPageMessage,
            businessOpeningHoursTimeZoneId = businessOpeningHoursTimeZoneId,
            hasPublicPhoto = hasPublicPhoto,
            hasPersonalPhoto = hasPersonalPhoto,
            showsGiftButton = showsGiftButton,
            acceptedGiftTypeMask = acceptedGiftTypeMask,
            userRatingLevel = userRatingLevel,
            hasCustomEmojiStickerSet = hasCustomEmojiStickerSet,
            mentionAlertsOff = mentionAlertsOff,
            pinnedAlertsOff = pinnedAlertsOff,
            storiesMuted = storiesMuted,
            previewHidden = previewHidden,
            storyPosterHidden = storyPosterHidden,
            hasCustomStorySound = hasCustomStorySound,
            hasCustomSound = hasCustomSound,
            muteUntilEpochSeconds = muteUntilEpochSeconds,
            birthdateCode = birthdateCode,
            mainProfileTabState = mainProfileTabState,
            incomingPaidMessageStarCount = incomingPaidMessageStarCount,
            hasAutomaticTranslation = hasAutomaticTranslation,
            hasLinkedChat = hasLinkedChat,
            joinByRequest = joinByRequest,
            joinToSendMessages = joinToSendMessages,
            hasLocation = hasLocation,
            isDirectMessagesGroup = isDirectMessagesGroup,
            isBroadcastGroup = isBroadcastGroup,
            hasDirectMessagesGroup = hasDirectMessagesGroup,
            hasForumTabs = hasForumTabs,
            isAdministeredDirectMessagesGroup = isAdministeredDirectMessagesGroup,
            signMessages = signMessages,
            showMessageSender = showMessageSender,
            hasForumSidebar = hasForumSidebar,
            isSlowModeEnabled = isSlowModeEnabled,
            boostLevel = boostLevel,
            memberCount = memberCount,
            supergroupCreatedDate = supergroupCreatedDate,
            myRoleState = myRoleState,
            myMemberUntilDate = myMemberUntilDate,
            basicGroupState = basicGroupState,
            publicUsername = publicUsername,
            hasCollectibleUsername = hasCollectibleUsername,
            hasDisabledUsername = hasDisabledUsername,
            hasSecondaryUsername = hasSecondaryUsername,
            hasBotVerificationIcon = hasBotVerificationIcon,
            userLanguageCode = userLanguageCode,
            isCloseFriend = isCloseFriend,
            restrictsNewChats = restrictsNewChats,
            isSupport = isSupport,
            isMutualContact = isMutualContact,
            isContact = isContact,
            addedToAttachmentMenu = addedToAttachmentMenu,
            isVerified = isVerified,
            isBot = isBot,
            botReadsAllGroupMessages = botReadsAllGroupMessages,
            botCanJoinGroups = botCanJoinGroups,
            botNeedsLocation = botNeedsLocation,
        )

    private fun applyPackedAndTail(base: ChatSecondaryMetadata): ChatSecondaryMetadata =
        base.copy(
            botConnectsToBusiness = botConnectsToBusiness,
            botCanManageBots = botCanManageBots,
            botHasTopics = botHasTopics,
            botAllowsTopicCreation = botAllowsTopicCreation,
            botIsGuard = botIsGuard,
            botSupportsGuestQueries = botSupportsGuestQueries,
            botCanJoinAttachmentMenu = botCanJoinAttachmentMenu,
            botHasTopicSidebar = botHasTopicSidebar,
            botActiveUserCount = botActiveUserCount,
            botInlinePlaceholder = botInlinePlaceholder,
            botPrivacyPolicyUrl = botPrivacyPolicyUrl,
            botHasManager = botHasManager,
            ratingAtMaximumLevel = ratingAtMaximumLevel,
            pendingRatingLevel = pendingRatingLevel,
            pendingRatingDate = pendingRatingDate,
            ratingProgressPercent = ratingProgressPercent,
            hasUserNote = hasUserNote,
            botCanSetVerificationDescription = botCanSetVerificationDescription,
            botGroupAdminRights = botGroupAdminRights,
            botChannelAdminRights = botChannelAdminRights,
            botCanEdit = botCanEdit,
            botShortDescription = botShortDescription,
            botCommandCount = botCommandCount,
            botDescription = botDescription,
            botHasDescriptionPhoto = botHasDescriptionPhoto,
            botHasDescriptionAnimation = botHasDescriptionAnimation,
            botRevenueStatistics = botRevenueStatistics,
            botHasWebAppColors = botHasWebAppColors,
            hasAnimatedChatPhoto = hasAnimatedChatPhoto,
            photoByYou = photoByYou,
            businessBotPaused = businessBotPaused,
            businessBotCannotReply = businessBotCannotReply,
            textCompositionFixText = textCompositionFixText,
            textCompositionAddEmojis = textCompositionAddEmojis,
            aiTranslateLanguage = aiTranslateLanguage,
            aiStyleName = aiStyleName,
            botInfoState =
                BotInfoStateLabel.stateOf(
                    botHasMediaPreviews,
                    botCanManageEmojiStatus,
                    botHasMenuButton,
                    botHasAffiliateProgram,
                    botCanVerifyAccounts,
                ),
            businessInfoState = BusinessInfoLabel.stateOf(hasBusinessInfo, hasBusinessStartPage, hasBusinessStartPageSticker),
            businessLocationState = BusinessLocationLabel.stateOfDetail(hasBusinessLocation, businessLocationDetailCode),
            businessOpeningHoursState =
                BusinessOpeningHoursLabel.stateOf(
                    hasBusinessOpeningHours,
                    businessOpeningHoursIntervalCount,
                    businessOpeningHoursDaysCovered,
                    businessOpeningHoursWeeklyQuarterHours,
                ),
            businessGreetingState =
                BusinessGreetingLabel.stateOf(
                    hasBusinessGreetingMessage,
                    businessGreetingInactivityDays,
                    businessGreetingRecipientsCode,
                    businessGreetingNamedChats,
                ),
            businessAwayState =
                BusinessAwayMessageLabel.stateOf(
                    hasBusinessAwayMessage,
                    businessAwayOfflineOnly,
                    businessAwayScheduleCode,
                    businessAwayRecipientsCode,
                    businessAwayNamedChats,
                    businessAwayCustomWindowDays,
                ),
            revenueState = RevenueStateLabel.stateOf(revenueWithdrawalEnabled, hasAvailableRevenue, hasRevenueBalance, hasRevenueTotal),
        )
}

/**
 * Minimal zero-map streaming JSON object reader.
 * Validates JSON syntax identically to `JsonParser` while dispatching
 * known keys directly into a caller-supplied builder.
 */
internal class JsonStreamReader(
    internal val text: String,
) {
    internal var pos: Int = 0
    private val stringBuf = StringBuilder(64)

    fun <T> readObject(
        builder: T,
        dispatch: Map<String, (T, JsonStreamReader) -> Boolean>,
    ): Boolean {
        if (!readNestedObject(builder, dispatch)) return false
        skipWhitespace()
        return pos == text.length
    }

    fun <T> readNestedObject(
        builder: T,
        dispatch: Map<String, (T, JsonStreamReader) -> Boolean>,
    ): Boolean {
        skipWhitespace()
        if (!consume('{')) return false
        skipWhitespace()
        if (consume('}')) return true
        while (true) {
            skipWhitespace()
            val key = parseString() ?: return false
            skipWhitespace()
            if (!consume(':')) return false
            skipWhitespace()
            val handler = dispatch[key]
            val ok = if (handler != null) handler(builder, this) else skipValue()
            if (!ok) return false
            skipWhitespace()
            if (consume('}')) return true
            if (!consume(',')) return false
        }
    }

    fun peekChar(): Char? {
        skipWhitespace()
        return if (pos < text.length) text[pos] else null
    }

    inline fun readArray(onElement: () -> Boolean): Boolean {
        skipWhitespace()
        if (pos >= text.length) return false
        if (text[pos] != '[') {
            return skipValue()
        }
        pos++
        skipWhitespace()
        if (consume(']')) return true
        while (true) {
            skipWhitespace()
            if (!onElement()) return false
            skipWhitespace()
            if (consume(']')) return true
            if (!consume(',')) return false
        }
    }

    inline fun readDouble(
        default: Double,
        onValue: (Double) -> Unit,
    ): Boolean {
        skipWhitespace()
        if (pos >= text.length) return false
        val ch = text[pos]
        if (ch == '-' || ch in '0'..'9') {
            val dbl = parseNumberAsDouble() ?: return false
            onValue(dbl)
            return true
        }
        if (!skipValue()) return false
        onValue(default)
        return true
    }

    inline fun readString(
        default: String,
        onValue: (String) -> Unit,
    ): Boolean {
        skipWhitespace()
        if (pos >= text.length) return false
        return if (text[pos] == '"') {
            val value = parseString() ?: return false
            onValue(value)
            true
        } else {
            if (!skipValue()) return false
            onValue(default)
            true
        }
    }

    inline fun readBoolean(
        default: Boolean,
        onValue: (Boolean) -> Unit,
    ): Boolean {
        skipWhitespace()
        if (pos >= text.length) return false
        return when {
            text.startsWith("true", pos) -> {
                pos += 4
                onValue(true)
                true
            }
            text.startsWith("false", pos) -> {
                pos += 5
                onValue(false)
                true
            }
            else -> {
                if (!skipValue()) return false
                onValue(default)
                true
            }
        }
    }

    inline fun readInt(
        default: Int,
        onValue: (Int) -> Unit,
    ): Boolean {
        skipWhitespace()
        if (pos >= text.length) return false
        val ch = text[pos]
        if (ch == '-' || ch in '0'..'9') {
            val start = pos
            val num = parseLongFast()
            if (num != null) {
                onValue(num.toInt())
                return true
            }
            pos = start
            val dbl = parseNumberAsDouble() ?: return false
            onValue(dbl.toInt())
            return true
        }
        if (!skipValue()) return false
        onValue(default)
        return true
    }

    inline fun readLong(
        default: Long,
        onValue: (Long) -> Unit,
    ): Boolean {
        skipWhitespace()
        if (pos >= text.length) return false
        val ch = text[pos]
        if (ch == '-' || ch in '0'..'9') {
            val start = pos
            val num = parseLongFast()
            if (num != null) {
                onValue(num)
                return true
            }
            pos = start
            val dbl = parseNumberAsDouble() ?: return false
            onValue(dbl.toLong())
            return true
        }
        if (!skipValue()) return false
        onValue(default)
        return true
    }

    inline fun readRequiredLong(onValue: (Long) -> Unit): Boolean {
        skipWhitespace()
        if (pos >= text.length) return false
        val ch = text[pos]
        if (ch == '-' || ch in '0'..'9') {
            val start = pos
            val num = parseLongFast()
            if (num != null) {
                onValue(num)
                return true
            }
            pos = start
            val dbl = parseNumberAsDouble() ?: return false
            onValue(dbl.toLong())
            return true
        }
        return false
    }

    inline fun readLongList(onValue: (List<Long>) -> Unit): Boolean {
        skipWhitespace()
        if (pos >= text.length) return false
        if (text[pos] != '[') {
            if (!skipValue()) return false
            onValue(emptyList())
            return true
        }
        pos++
        skipWhitespace()
        if (consume(']')) {
            onValue(emptyList())
            return true
        }
        val list = ArrayList<Long>()
        while (true) {
            if (!readLongListItem(list)) return false
            skipWhitespace()
            if (consume(']')) break
            if (!consume(',')) return false
        }
        onValue(list)
        return true
    }

    internal fun readLongListItem(list: MutableList<Long>): Boolean {
        skipWhitespace()
        if (pos >= text.length) return false
        val ch = text[pos]
        if (ch != '-' && ch !in '0'..'9') return skipValue()
        val start = pos
        val num = parseLongFast()
        if (num != null) {
            list.add(num)
            return true
        }
        pos = start
        val dbl = parseNumberAsDouble() ?: return false
        list.add(dbl.toLong())
        return true
    }

    inline fun readStringList(onValue: (List<String>) -> Unit): Boolean {
        skipWhitespace()
        if (pos >= text.length) return false
        if (text[pos] != '[') {
            if (!skipValue()) return false
            onValue(emptyList())
            return true
        }
        pos++
        skipWhitespace()
        if (consume(']')) {
            onValue(emptyList())
            return true
        }
        val list = ArrayList<String>()
        while (true) {
            skipWhitespace()
            if (pos >= text.length) return false
            if (text[pos] == '"') {
                val s = parseString() ?: return false
                list.add(s)
            } else if (!skipValue()) {
                return false
            }
            skipWhitespace()
            if (consume(']')) break
            if (!consume(',')) return false
        }
        onValue(list)
        return true
    }

    fun skipValue(): Boolean {
        skipWhitespace()
        if (pos >= text.length) return false
        return when (text[pos]) {
            '"' -> skipString()
            '{' -> skipObject()
            '[' -> skipArray()
            't' -> consumeLiteral("true")
            'f' -> consumeLiteral("false")
            'n' -> consumeLiteral("null")
            '-', in '0'..'9' -> parseNumberAsDouble() != null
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

    private fun consumeLiteral(word: String): Boolean {
        if (text.startsWith(word, pos)) {
            pos += word.length
            return true
        }
        return false
    }

    internal fun parseLongFast(): Long? {
        val len = text.length
        var i = pos
        if (i >= len) return null
        val negative = text[i] == '-'
        if (negative) i++
        if (i >= len || text[i] !in '0'..'9') return null
        return accumulateLongDigits(i, negative)
    }

    private fun accumulateLongDigits(
        startIndex: Int,
        negative: Boolean,
    ): Long? {
        val len = text.length
        var i = startIndex
        var acc = 0L
        val limit = if (negative) Long.MIN_VALUE else -Long.MAX_VALUE
        val multMin = limit / 10L
        while (i < len) {
            val c = text[i]
            if (c in '0'..'9') {
                val digit = c - '0'
                if (acc < multMin) return null
                acc *= 10L
                if (acc < limit + digit) return null
                acc -= digit
                i++
            } else if (isFloatIndicator(c)) {
                return null
            } else {
                break
            }
        }
        pos = i
        return if (negative) acc else -acc
    }

    private fun isFloatIndicator(c: Char): Boolean =
        when (c) {
            '.', 'e', 'E', '+', '-' -> true
            else -> false
        }

    internal fun parseNumberAsDouble(): Double? {
        val start = pos
        if (pos < text.length && text[pos] == '-') pos++
        while (pos < text.length && isNumberChar(text[pos])) {
            pos++
        }
        val raw = text.substring(start, pos)
        if (raw.isEmpty() || raw == "-") return null
        return raw.toDoubleOrNull()
    }

    private fun isNumberChar(ch: Char): Boolean = ch in '0'..'9' || ch == '.' || ch == 'e' || ch == 'E' || ch == '+' || ch == '-'

    internal fun parseString(): String? {
        if (!consume('"')) return null
        val start = pos
        val len = text.length
        // Fast path: unescaped string — single substring, zero StringBuilder writes.
        while (pos < len) {
            val ch = text[pos]
            if (ch == '"') {
                val result = text.substring(start, pos)
                pos++
                return result
            }
            if (ch == '\\') {
                stringBuf.setLength(0)
                stringBuf.append(text, start, pos)
                return parseEscapedStringRest()
            }
            if (ch.code < 0x20) return null
            pos++
        }
        return null
    }

    private fun parseEscapedStringRest(): String? {
        val len = text.length
        while (pos < len) {
            val ch = text[pos++]
            when (ch) {
                '"' -> return stringBuf.toString()
                '\\' -> if (!appendEscape(stringBuf)) return null
                else -> {
                    if (ch.code < 0x20) return null
                    stringBuf.append(ch)
                }
            }
        }
        return null
    }

    private fun skipString(): Boolean {
        if (!consume('"')) return false
        val len = text.length
        while (pos < len) {
            val ch = text[pos++]
            when (ch) {
                '"' -> return true
                '\\' -> if (!skipEscape()) return false
                else -> if (ch.code < 0x20) return false
            }
        }
        return false
    }

    private fun appendEscape(out: StringBuilder): Boolean {
        if (pos >= text.length) return false
        when (text[pos++]) {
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
                val code = text.substring(pos, pos + 4).toIntOrNull(16) ?: return false
                pos += 4
                out.append(code.toChar())
            }
            else -> return false
        }
        return true
    }

    private fun skipEscape(): Boolean {
        if (pos >= text.length) return false
        return when (text[pos++]) {
            '"', '\\', '/', 'b', 'f', 'n', 'r', 't' -> true
            'u' -> {
                if (pos + 4 > text.length) return false
                val ok = text.substring(pos, pos + 4).toIntOrNull(16) != null
                pos += 4
                ok
            }
            else -> false
        }
    }

    internal fun skipWhitespace() {
        val len = text.length
        while (pos < len && isJsonWhitespace(text[pos])) {
            pos++
        }
    }

    private fun isJsonWhitespace(c: Char): Boolean =
        when (c) {
            ' ', '\t', '\n', '\r' -> true
            else -> false
        }

    internal fun consume(expected: Char): Boolean {
        if (pos < text.length && text[pos] == expected) {
            pos++
            return true
        }
        return false
    }
}

private fun registerFieldsGroup1(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["id"] = { b, r ->
        r.readRequiredLong { v ->
            b.hasId = true
            b.id = v
        }
    }
    map["title"] = { b, r -> r.readString("") { v -> b.title = v } }
    map["lastMessage"] = { b, r -> r.readString("") { v -> b.lastMessage = v } }
    map["time"] = { b, r -> r.readString("") { v -> b.time = v } }
    map["unreadCount"] = { b, r -> r.readInt(0) { v -> b.unreadCount = v } }
    map["chatType"] = { b, r ->
        val ok =
            r.readString(ChatType.DIRECT.name) { raw ->
                val parsed = runCatching { ChatType.valueOf(raw) }.getOrNull()
                if (parsed == null) b.invalidChatType = true else b.chatType = parsed
            }
        ok
    }
    map["avatarLetters"] = { b, r -> r.readString("") { v -> b.avatarLetters = v } }
    map["isPinned"] = { b, r -> r.readBoolean(false) { v -> b.isPinned = v } }
    map["isMuted"] = { b, r -> r.readBoolean(false) { v -> b.isMuted = v } }
    map["draftText"] = { b, r -> r.readString("") { v -> b.draftText = v } }
    map["pinnedMessageIds"] = { b, r -> r.readLongList { v -> b.pinnedMessageIds = v } }
    map["isArchived"] = { b, r -> r.readBoolean(false) { v -> b.isArchived = v } }
    map["folderName"] = { b, r -> r.readString("") { v -> b.folderName = v } }
    map["order"] = { b, r -> r.readLong(0L) { v -> b.order = v } }
    map["lastMessageDate"] = { b, r -> r.readLong(0L) { v -> b.lastMessageDate = v } }
    map["lastMessageId"] = { b, r -> r.readLong(0L) { v -> b.lastMessageId = v } }
    map["isMarkedUnread"] = { b, r -> r.readBoolean(false) { v -> b.isMarkedUnread = v } }
    map["avatarPath"] = { b, r -> r.readString("") { v -> b.avatarPath = v.ifBlank { null } } }
    map["avatarFileId"] = { b, r -> r.readInt(0) { v -> b.avatarFileId = v } }
    map["folderPositions"] = { b, r -> r.readStringList { v -> b.folderPositions = decodeFolderPositions(v) } }
    map["unreadMentionCount"] = { b, r -> r.readInt(0) { v -> b.unreadMentionCount = v } }
    map["unreadReactionCount"] = { b, r -> r.readInt(0) { v -> b.unreadReactionCount = v } }
    map["unreadPollVoteCount"] = { b, r -> r.readInt(0) { v -> b.unreadPollVoteCount = v } }
    map["blockListState"] = { b, r -> r.readInt(0) { v -> b.blockListState = v } }
}

private fun registerFieldsGroup2(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["verificationWarningState"] = { b, r -> r.readInt(0) { v -> b.verificationWarningState = v } }
    map["restrictionState"] = { b, r -> r.readInt(0) { v -> b.restrictionState = v } }
    map["paidMessageStarCount"] = { b, r -> r.readLong(0L) { v -> b.paidMessageStarCount = v } }
    map["isInaccessibleUser"] = { b, r -> r.readBoolean(false) { v -> b.isInaccessibleUser = v } }
    map["isDeletedAccount"] = { b, r -> r.readBoolean(false) { v -> b.isDeletedAccount = v } }
    map["hasScheduledMessages"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasScheduledMessages = true } }
    map["hasProtectedContent"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasProtectedContent = true } }
    map["viewAsTopics"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().viewAsTopics = true } }
    map["isTranslatable"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isTranslatable = true } }
    map["hasWelcomeMessages"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasWelcomeMessages = true } }
}

private fun registerFieldsGroup3(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["welcomeMessageCount"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().welcomeMessageCount = v } }
    map["defaultDisableNotification"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().defaultDisableNotification = true } }
    map["videoChatState"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().videoChatState = v } }
    map["videoChatHasDefaultParticipant"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().videoChatHasDefaultParticipant = true } }
    map["pendingJoinRequestCount"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().pendingJoinRequestCount = v } }
    map["hasEmojiStatus"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasEmojiStatus = true } }
    map["emojiStatusExpirationDate"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().emojiStatusExpirationDate = v } }
    map["hasReplyKeyboard"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasReplyKeyboard = true } }
    map["hasGiftColors"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasGiftColors = true } }
    map["hasEmojiBackground"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasEmojiBackground = true } }
}

private fun registerFieldsGroup4(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["hasProfileAccentColor"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasProfileAccentColor = true } }
    map["hasBusinessBotManageBar"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasBusinessBotManageBar = true } }
    map["actionBarState"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().actionBarState = v } }
    map["hasTextComposition"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasTextComposition = true } }
    map["availableReactionsState"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().availableReactionsState = v } }
    map["hasMessageSenderChoice"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasMessageSenderChoice = true } }
    map["messageSenderUserId"] = { b, r -> r.readLong(0L) { v -> if (v != 0L) b.sec().messageSenderUserId = v } }
    map["messageSenderChatId"] = { b, r -> r.readLong(0L) { v -> if (v != 0L) b.sec().messageSenderChatId = v } }
    map["messageSenderName"] = { b, r -> r.readString("") { v -> if (v.isNotEmpty()) b.sec().messageSenderName = v } }
    map["isReadOnlyGroup"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isReadOnlyGroup = true } }
    map["isTextOnlyGroup"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isTextOnlyGroup = true } }
    map["isReactionsOffGroup"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isReactionsOffGroup = true } }
    map["isLinkPreviewsOffGroup"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isLinkPreviewsOffGroup = true } }
}

private fun registerFieldsGroup5(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["isPinningOffGroup"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isPinningOffGroup = true } }
    map["isInvitesOffGroup"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isInvitesOffGroup = true } }
    map["isOtherMessagesOffGroup"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isOtherMessagesOffGroup = true } }
    map["isPollsOffGroup"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isPollsOffGroup = true } }
    map["isInfoLockedGroup"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isInfoLockedGroup = true } }
    map["isTopicsLockedGroup"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isTopicsLockedGroup = true } }
    map["isTagEditableGroup"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isTagEditableGroup = true } }
    map["secretChatState"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().secretChatState = v } }
    map["secretChatOrigin"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().secretChatOrigin = v } }
    map["secretChatLayer"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().secretChatLayer = v } }
}

private fun registerFieldsGroup6(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["hasHiddenMembers"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasHiddenMembers = true } }
    map["hasAggressiveAntiSpamEnabled"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasAggressiveAntiSpamEnabled = true } }
    map["usesUnofficialApp"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().usesUnofficialApp = true } }
    map["groupInCommonCount"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().groupInCommonCount = v } }
    map["hasPinnedStories"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasPinnedStories = true } }
    map["giftCount"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().giftCount = v } }
    map["myBoostCount"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().myBoostCount = v } }
    map["hasPostedToProfileStories"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasPostedToProfileStories = true } }
    map["unrestrictBoostCount"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().unrestrictBoostCount = v } }
    map["restrictedCount"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().restrictedCount = v } }
}

private fun registerFieldsGroup7(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["bannedCount"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().bannedCount = v } }
    map["administratorCount"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().administratorCount = v } }
    map["canSendGift"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().canSendGift = true } }
    map["canHaveSponsoredMessages"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().canHaveSponsoredMessages = true } }
    map["hasPaidMediaAllowed"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasPaidMediaAllowed = true } }
    map["hasGuardBot"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasGuardBot = true } }
    map["hasPrimaryInviteLink"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasPrimaryInviteLink = true } }
    map["hasPaidInviteLink"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasPaidInviteLink = true } }
    map["inviteLinkExpirationDate"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().inviteLinkExpirationDate = v } }
    map["inviteLinkExpiredMemberCount"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().inviteLinkExpiredMemberCount = v } }
}

private fun registerFieldsGroup8(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["isInCommunity"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isInCommunity = true } }
    map["isHiddenInCommunity"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isHiddenInCommunity = true } }
    map["communityHistoryHidden"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().communityHistoryHidden = true } }
    map["communityAddChatRequestCount"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().communityAddChatRequestCount = v } }
    map["revenueWithdrawalEnabled"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().revenueWithdrawalEnabled = true } }
    map["hasAvailableRevenue"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasAvailableRevenue = true } }
    map["hasRevenueBalance"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasRevenueBalance = true } }
    map["hasRevenueTotal"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasRevenueTotal = true } }
    map["wasUpgradedFromBasicGroup"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().wasUpgradedFromBasicGroup = true } }
    map["canHideMembers"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().canHideMembers = true } }
}

private fun registerFieldsGroup9(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["basicGroupCreatedByYou"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().basicGroupCreatedByYou = true } }
    map["canSetLocation"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().canSetLocation = true } }
    map["canSetStickerSet"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().canSetStickerSet = true } }
    map["canToggleAggressiveAntiSpam"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().canToggleAggressiveAntiSpam = true } }
    map["canGetStatistics"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().canGetStatistics = true } }
    map["canGetRevenueStatistics"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().canGetRevenueStatistics = true } }
    map["canGetStarRevenueStatistics"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().canGetStarRevenueStatistics = true } }
    map["canEnablePaidReaction"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().canEnablePaidReaction = true } }
    map["canEnablePaidMessages"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().canEnablePaidMessages = true } }
    map["historyVisibleToNewMembers"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().historyVisibleToNewMembers = true } }
}

private fun registerFieldsGroup10(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["hasGroupStickerSet"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasGroupStickerSet = true } }
    map["setChatBackground"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().setChatBackground = true } }
    map["hasPersonalChat"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasPersonalChat = true } }
    map["hasSharedTheme"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasSharedTheme = true } }
    map["botVerified"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botVerified = true } }
    map["botVerificationDescription"] = { b, r -> r.readString("") { v -> if (v.isNotEmpty()) b.sec().botVerificationDescription = v } }
    map["sponsoredMessagesEnabled"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().sponsoredMessagesEnabled = true } }
    map["voiceNotesRestricted"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().voiceNotesRestricted = true } }
    map["privateForwards"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().privateForwards = true } }
    map["privateCalls"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().privateCalls = true } }
}

private fun registerFieldsGroup11(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["phonePrivacyException"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().phonePrivacyException = true } }
    map["cannotBeCalled"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().cannotBeCalled = true } }
    map["memberListUnavailable"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().memberListUnavailable = true } }
    map["cannotBeReported"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().cannotBeReported = true } }
    map["noVideoCalls"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().noVideoCalls = true } }
    map["hasProfileAudio"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasProfileAudio = true } }
    map["hasTonWalletCard"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasTonWalletCard = true } }
    map["hasBusinessInfo"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasBusinessInfo = true } }
    map["hasBusinessStartPage"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasBusinessStartPage = true } }
    map["hasBusinessStartPageSticker"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasBusinessStartPageSticker = true } }
}

private fun registerFieldsGroup12(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["businessStartPageTitle"] = { b, r -> r.readString("") { v -> if (v.isNotEmpty()) b.sec().businessStartPageTitle = v } }
    map["businessStartPageMessage"] = { b, r -> r.readString("") { v -> if (v.isNotEmpty()) b.sec().businessStartPageMessage = v } }
    map["hasBusinessOpeningHours"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasBusinessOpeningHours = true } }
    map["businessOpeningHoursIntervalCount"] = { b, r ->
        r.readInt(0) { v ->
            val c = v.coerceAtLeast(0)
            if (c != 0) b.sec().businessOpeningHoursIntervalCount = c
        }
    }
    map["businessOpeningHoursDaysCovered"] = { b, r ->
        r.readInt(0) { v ->
            val c = v.coerceIn(0, 7)
            if (c != 0) b.sec().businessOpeningHoursDaysCovered = c
        }
    }
    map["businessOpeningHoursWeeklyQuarterHours"] = { b, r ->
        r.readInt(0) { v ->
            val c = v.coerceIn(0, 672)
            if (c != 0) b.sec().businessOpeningHoursWeeklyQuarterHours = c
        }
    }
    map["businessOpeningHoursTimeZoneId"] = { b, r -> r.readString("") { v -> if (v.isNotEmpty()) b.sec().businessOpeningHoursTimeZoneId = v } }
    map["hasBusinessLocation"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasBusinessLocation = true } }
    map["businessLocationDetailCode"] = { b, r ->
        r.readInt(0) { v ->
            val c = v.coerceIn(0, 3)
            if (c != 0) b.sec().businessLocationDetailCode = c
        }
    }
    map["hasBusinessGreetingMessage"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasBusinessGreetingMessage = true } }
}

private fun registerFieldsGroup13(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["businessGreetingInactivityDays"] = { b, r ->
        r.readInt(0) { v ->
            val c = v.coerceAtLeast(0)
            if (c != 0) b.sec().businessGreetingInactivityDays = c
        }
    }
    map["businessGreetingRecipientsCode"] = { b, r ->
        r.readInt(0) { v ->
            val c = v.coerceIn(0, 32)
            if (c != 0) b.sec().businessGreetingRecipientsCode = c
        }
    }
    map["businessGreetingNamedChats"] = { b, r ->
        r.readInt(0) { v ->
            val c = v.coerceIn(0, 1000)
            if (c != 0) b.sec().businessGreetingNamedChats = c
        }
    }
    map["hasBusinessAwayMessage"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasBusinessAwayMessage = true } }
    map["businessAwayOfflineOnly"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().businessAwayOfflineOnly = true } }
    map["businessAwayScheduleCode"] = { b, r ->
        r.readInt(0) { v ->
            val c = v.coerceIn(0, 3)
            if (c != 0) b.sec().businessAwayScheduleCode = c
        }
    }
    map["businessAwayRecipientsCode"] = { b, r ->
        r.readInt(0) { v ->
            val c = v.coerceIn(0, 32)
            if (c != 0) b.sec().businessAwayRecipientsCode = c
        }
    }
    map["businessAwayNamedChats"] = { b, r ->
        r.readInt(0) { v ->
            val c = v.coerceIn(0, 1000)
            if (c != 0) b.sec().businessAwayNamedChats = c
        }
    }
    map["businessAwayCustomWindowDays"] = { b, r ->
        r.readInt(0) { v ->
            val c = v.coerceIn(0, 1000)
            if (c != 0) b.sec().businessAwayCustomWindowDays = c
        }
    }
    map["hasPublicPhoto"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasPublicPhoto = true } }
}

private fun registerFieldsGroup14(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["hasPersonalPhoto"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasPersonalPhoto = true } }
    map["showsGiftButton"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().showsGiftButton = true } }
    map["acceptedGiftTypeMask"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().acceptedGiftTypeMask = v } }
    map["userRatingLevel"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().userRatingLevel = v } }
    map["hasCustomEmojiStickerSet"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasCustomEmojiStickerSet = true } }
    map["mentionAlertsOff"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().mentionAlertsOff = true } }
    map["pinnedAlertsOff"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().pinnedAlertsOff = true } }
    map["storiesMuted"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().storiesMuted = true } }
    map["previewHidden"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().previewHidden = true } }
    map["storyPosterHidden"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().storyPosterHidden = true } }
}

private fun registerFieldsGroup15(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["hasCustomStorySound"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasCustomStorySound = true } }
    map["hasCustomSound"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasCustomSound = true } }
    map["muteUntilEpochSeconds"] = { b, r -> r.readLong(0L) { v -> if (v != 0L) b.sec().muteUntilEpochSeconds = v } }
    map["birthdateCode"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().birthdateCode = v } }
    map["mainProfileTabState"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().mainProfileTabState = v } }
    map["incomingPaidMessageStarCount"] = { b, r -> r.readLong(0L) { v -> if (v != 0L) b.sec().incomingPaidMessageStarCount = v } }
    map["hasAutomaticTranslation"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasAutomaticTranslation = true } }
    map["hasLinkedChat"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasLinkedChat = true } }
    map["joinByRequest"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().joinByRequest = true } }
    map["joinToSendMessages"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().joinToSendMessages = true } }
}

private fun registerFieldsGroup16(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["hasLocation"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasLocation = true } }
    map["isDirectMessagesGroup"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isDirectMessagesGroup = true } }
    map["isBroadcastGroup"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isBroadcastGroup = true } }
    map["hasDirectMessagesGroup"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasDirectMessagesGroup = true } }
    map["hasForumTabs"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasForumTabs = true } }
    map["isAdministeredDirectMessagesGroup"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isAdministeredDirectMessagesGroup = true } }
    map["signMessages"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().signMessages = true } }
    map["showMessageSender"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().showMessageSender = true } }
    map["hasForumSidebar"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasForumSidebar = true } }
    map["isSlowModeEnabled"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isSlowModeEnabled = true } }
}

private fun registerFieldsGroup17(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["boostLevel"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().boostLevel = v } }
    map["memberCount"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().memberCount = v } }
    map["supergroupCreatedDate"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().supergroupCreatedDate = v } }
    map["myRoleState"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().myRoleState = v } }
    map["myMemberUntilDate"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().myMemberUntilDate = v } }
    map["basicGroupState"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().basicGroupState = v } }
    map["publicUsername"] = { b, r -> r.readString("") { v -> if (v.isNotEmpty()) b.sec().publicUsername = v } }
    map["hasCollectibleUsername"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasCollectibleUsername = true } }
    map["hasDisabledUsername"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasDisabledUsername = true } }
    map["hasSecondaryUsername"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasSecondaryUsername = true } }
}

private fun registerFieldsGroup18(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["hasBotVerificationIcon"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasBotVerificationIcon = true } }
    map["userLanguageCode"] = { b, r -> r.readString("") { v -> if (v.isNotEmpty()) b.sec().userLanguageCode = v } }
    map["isCloseFriend"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isCloseFriend = true } }
    map["restrictsNewChats"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().restrictsNewChats = true } }
    map["isSupport"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isSupport = true } }
    map["isMutualContact"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isMutualContact = true } }
    map["isContact"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isContact = true } }
    map["addedToAttachmentMenu"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().addedToAttachmentMenu = true } }
    map["isVerified"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isVerified = true } }
    map["isBot"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().isBot = true } }
}

private fun registerFieldsGroup19(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["botReadsAllGroupMessages"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botReadsAllGroupMessages = true } }
    map["botCanJoinGroups"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botCanJoinGroups = true } }
    map["botNeedsLocation"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botNeedsLocation = true } }
    map["botConnectsToBusiness"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botConnectsToBusiness = true } }
    map["botCanManageBots"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botCanManageBots = true } }
    map["botHasTopics"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botHasTopics = true } }
    map["botAllowsTopicCreation"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botAllowsTopicCreation = true } }
    map["botIsGuard"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botIsGuard = true } }
    map["botSupportsGuestQueries"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botSupportsGuestQueries = true } }
    map["botCanJoinAttachmentMenu"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botCanJoinAttachmentMenu = true } }
}

private fun registerFieldsGroup20(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["botHasTopicSidebar"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botHasTopicSidebar = true } }
    map["botActiveUserCount"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().botActiveUserCount = v } }
    map["botInlinePlaceholder"] = { b, r -> r.readString("") { v -> if (v.isNotEmpty()) b.sec().botInlinePlaceholder = v } }
    map["botPrivacyPolicyUrl"] = { b, r -> r.readString("") { v -> if (v.isNotEmpty()) b.sec().botPrivacyPolicyUrl = v } }
    map["botHasManager"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botHasManager = true } }
    map["ratingAtMaximumLevel"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().ratingAtMaximumLevel = true } }
    map["pendingRatingLevel"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().pendingRatingLevel = v } }
    map["pendingRatingDate"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().pendingRatingDate = v } }
    map["ratingProgressPercent"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().ratingProgressPercent = v } }
    map["hasUserNote"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasUserNote = true } }
}

private fun registerFieldsGroup21(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["botHasMediaPreviews"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botHasMediaPreviews = true } }
    map["botCanManageEmojiStatus"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botCanManageEmojiStatus = true } }
    map["botHasMenuButton"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botHasMenuButton = true } }
    map["botHasAffiliateProgram"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botHasAffiliateProgram = true } }
    map["botCanVerifyAccounts"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botCanVerifyAccounts = true } }
    map["botCanSetVerificationDescription"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botCanSetVerificationDescription = true } }
    map["botGroupAdminRights"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botGroupAdminRights = true } }
    map["botChannelAdminRights"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botChannelAdminRights = true } }
    map["botCanEdit"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botCanEdit = true } }
    map["botShortDescription"] = { b, r -> r.readString("") { v -> if (v.isNotEmpty()) b.sec().botShortDescription = v } }
}

private fun registerFieldsGroup22(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["botCommandCount"] = { b, r -> r.readInt(0) { v -> if (v != 0) b.sec().botCommandCount = v } }
    map["botDescription"] = { b, r -> r.readString("") { v -> if (v.isNotEmpty()) b.sec().botDescription = v } }
    map["botHasDescriptionPhoto"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botHasDescriptionPhoto = true } }
    map["botHasDescriptionAnimation"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botHasDescriptionAnimation = true } }
    map["botRevenueStatistics"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botRevenueStatistics = true } }
    map["botHasWebAppColors"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().botHasWebAppColors = true } }
    map["hasAnimatedChatPhoto"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().hasAnimatedChatPhoto = true } }
    map["photoByYou"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().photoByYou = true } }
    map["businessBotPaused"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().businessBotPaused = true } }
    map["businessBotCannotReply"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().businessBotCannotReply = true } }
}

private fun registerFieldsGroup23(map: MutableMap<String, (CachedChatBuilder, JsonStreamReader) -> Boolean>) {
    map["textCompositionFixText"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().textCompositionFixText = true } }
    map["textCompositionAddEmojis"] = { b, r -> r.readBoolean(false) { v -> if (v) b.sec().textCompositionAddEmojis = true } }
    map["aiTranslateLanguage"] = { b, r -> r.readString("") { v -> if (v.isNotEmpty()) b.sec().aiTranslateLanguage = v } }
    map["aiStyleName"] = { b, r -> r.readString("") { v -> if (v.isNotEmpty()) b.sec().aiStyleName = v } }
}
