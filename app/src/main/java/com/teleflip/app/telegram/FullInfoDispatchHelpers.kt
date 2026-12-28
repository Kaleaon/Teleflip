package com.teleflip.app.telegram

import com.teleflip.app.model.AcceptedGiftTypesLabel
import com.teleflip.app.model.BirthdateLabel
import com.teleflip.app.model.BotCommandCountLabel
import com.teleflip.app.model.BotDescriptionLabel
import com.teleflip.app.model.BotInfoStateLabel
import com.teleflip.app.model.BotPrivacyPolicyLabel
import com.teleflip.app.model.BotShortDescriptionLabel
import com.teleflip.app.model.BotVerificationDescriptionLabel
import com.teleflip.app.model.BotWebAppColorsLabel
import com.teleflip.app.model.BusinessAwayMessageLabel
import com.teleflip.app.model.BusinessGreetingLabel
import com.teleflip.app.model.BusinessInfoLabel
import com.teleflip.app.model.BusinessLocationLabel
import com.teleflip.app.model.BusinessOpeningHoursLabel
import com.teleflip.app.model.BusinessStartPageLabel
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatSecondaryMetadata
import com.teleflip.app.model.InviteLinkExpiredMembersLabel
import com.teleflip.app.model.InviteLinkExpiryLabel
import com.teleflip.app.model.MainProfileTabLabel
import com.teleflip.app.model.PaidInviteLinkLabel
import com.teleflip.app.model.PrimaryInviteLinkLabel
import com.teleflip.app.model.UserRatingLabel
import com.teleflip.app.model.normalizeBusinessTimeZoneId
import org.drinkless.tdlib.TdApi

/**
 * Full-info update dispatchers extracted from [UpdateDispatchFlow] with
 * pre-copy change checks so duplicate TDLib full-info updates preserve
 * [ChatModel] identity and allocate zero copies.
 */
internal fun applyCommunityFullInfo(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateCommunityFullInfo,
) {
    val addChatRequestCount = (update.communityFullInfo?.addChatRequestCount ?: 0).coerceAtLeast(0)
    update.communityFullInfo?.chats?.forEach { communityChat ->
        if (communityChat.chatId != 0L) {
            val isHiddenInCommunity = communityChat.isHidden
            val communityHistoryHidden = !communityChat.canViewHistory
            mutateChat(communityChat.chatId) {
                if (isCommunityChatUnchanged(it, isHiddenInCommunity, communityHistoryHidden, addChatRequestCount)) {
                    it
                } else {
                    it.withSecondaryMetadata { meta ->
                        meta.copy(
                            isInCommunity = true,
                            isHiddenInCommunity = isHiddenInCommunity,
                            communityHistoryHidden = communityHistoryHidden,
                            communityAddChatRequestCount = addChatRequestCount,
                        )
                    }
                }
            }
        }
    }
}

private fun isCommunityChatUnchanged(
    chat: ChatModel,
    isHiddenInCommunity: Boolean,
    communityHistoryHidden: Boolean,
    addChatRequestCount: Int,
): Boolean =
    chat.isInCommunity &&
        chat.isHiddenInCommunity == isHiddenInCommunity &&
        chat.communityHistoryHidden == communityHistoryHidden &&
        chat.communityAddChatRequestCount == addChatRequestCount

internal fun applySupergroupFullInfo(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    chatId: Long,
    fullInfo: TdApi.SupergroupFullInfo,
) {
    val botVerificationDescription =
        BotVerificationDescriptionLabel.normalize(fullInfo.botVerification?.customDescription?.text)
    val mainProfileTabState = MainProfileTabLabel.stateOf(fullInfo.mainProfileTab)
    val botCommandCount = BotCommandCountLabel.groupCount(fullInfo.botCommands)
    val hasPrimaryInviteLink = PrimaryInviteLinkLabel.present(fullInfo.inviteLink)
    val hasPaidInviteLink = PaidInviteLinkLabel.isPaid(fullInfo.inviteLink)
    val inviteLinkExpirationDate = InviteLinkExpiryLabel.expiryOf(fullInfo.inviteLink)
    val inviteLinkExpiredMemberCount = InviteLinkExpiredMembersLabel.countOf(fullInfo.inviteLink)

    mutateChat(chatId) { chat ->
        val meta = chat.secondaryMetadata ?: ChatSecondaryMetadata.EMPTY
        val changed =
            hasSupergroupFullInfoFlagChange(meta, fullInfo) ||
                hasSupergroupFullInfoCountChange(
                    meta, fullInfo, botVerificationDescription, mainProfileTabState, botCommandCount,
                    hasPrimaryInviteLink, hasPaidInviteLink, inviteLinkExpirationDate, inviteLinkExpiredMemberCount,
                )
        if (!changed) {
            chat
        } else {
            chat.withSecondaryMetadata {
                it.copy(
                    hasHiddenMembers = fullInfo.hasHiddenMembers,
                    canGetStarRevenueStatistics = fullInfo.canGetStarRevenueStatistics,
                    canSetLocation = fullInfo.canSetLocation,
                    hasAggressiveAntiSpamEnabled = fullInfo.hasAggressiveAntiSpamEnabled,
                    canSetStickerSet = fullInfo.canSetStickerSet,
                    canHideMembers = fullInfo.canHideMembers,
                    botVerified = fullInfo.botVerification != null,
                    botVerificationDescription = botVerificationDescription,
                    hasCustomEmojiStickerSet = fullInfo.customEmojiStickerSetId != 0L,
                    canEnablePaidReaction = fullInfo.canEnablePaidReaction,
                    canEnablePaidMessages = fullInfo.canEnablePaidMessages,
                    hasSharedTheme = fullInfo.shareTheme != null,
                    historyVisibleToNewMembers = fullInfo.isAllHistoryAvailable,
                    hasGroupStickerSet = fullInfo.stickerSetId != 0L,
                    hasPinnedStories = fullInfo.hasPinnedStories,
                    canToggleAggressiveAntiSpam = fullInfo.canToggleAggressiveAntiSpam,
                    canGetStatistics = fullInfo.canGetStatistics,
                    canGetRevenueStatistics = fullInfo.canGetRevenueStatistics,
                    giftCount = fullInfo.giftCount,
                    myBoostCount = fullInfo.myBoostCount,
                    hasGuardBot = fullInfo.guardBotUserId != 0L,
                    hasPaidMediaAllowed = fullInfo.hasPaidMediaAllowed,
                    unrestrictBoostCount = fullInfo.unrestrictBoostCount,
                    restrictedCount = fullInfo.restrictedCount,
                    isInCommunity = fullInfo.communityId != 0L,
                    canSendGift = fullInfo.canSendGift,
                    bannedCount = fullInfo.bannedCount,
                    wasUpgradedFromBasicGroup = fullInfo.upgradedFromBasicGroupId != 0L,
                    administratorCount = fullInfo.administratorCount,
                    canHaveSponsoredMessages = fullInfo.canHaveSponsoredMessages,
                    mainProfileTabState = mainProfileTabState,
                    memberListUnavailable = !fullInfo.canGetMembers,
                    botCommandCount = botCommandCount,
                    hasPrimaryInviteLink = hasPrimaryInviteLink,
                    hasPaidInviteLink = hasPaidInviteLink,
                    inviteLinkExpirationDate = inviteLinkExpirationDate,
                    inviteLinkExpiredMemberCount = inviteLinkExpiredMemberCount,
                )
            }
        }
    }
}

private fun hasSupergroupFullInfoFlagChange(
    meta: ChatSecondaryMetadata,
    fullInfo: TdApi.SupergroupFullInfo,
): Boolean =
    hasSupergroupFullInfoPrimaryFlagChange(meta, fullInfo) ||
        hasSupergroupFullInfoSecondaryFlagChange(meta, fullInfo)

private fun hasSupergroupFullInfoPrimaryFlagChange(
    meta: ChatSecondaryMetadata,
    fullInfo: TdApi.SupergroupFullInfo,
): Boolean =
    meta.hasHiddenMembers != fullInfo.hasHiddenMembers ||
        meta.canGetStarRevenueStatistics != fullInfo.canGetStarRevenueStatistics ||
        meta.canSetLocation != fullInfo.canSetLocation ||
        meta.hasAggressiveAntiSpamEnabled != fullInfo.hasAggressiveAntiSpamEnabled ||
        meta.canSetStickerSet != fullInfo.canSetStickerSet ||
        meta.canHideMembers != fullInfo.canHideMembers ||
        meta.botVerified != (fullInfo.botVerification != null) ||
        meta.hasCustomEmojiStickerSet != (fullInfo.customEmojiStickerSetId != 0L)

private fun hasSupergroupFullInfoSecondaryFlagChange(
    meta: ChatSecondaryMetadata,
    fullInfo: TdApi.SupergroupFullInfo,
): Boolean =
    meta.canEnablePaidReaction != fullInfo.canEnablePaidReaction ||
        meta.canEnablePaidMessages != fullInfo.canEnablePaidMessages ||
        meta.hasSharedTheme != (fullInfo.shareTheme != null) ||
        meta.historyVisibleToNewMembers != fullInfo.isAllHistoryAvailable ||
        meta.hasGroupStickerSet != (fullInfo.stickerSetId != 0L) ||
        meta.hasPinnedStories != fullInfo.hasPinnedStories ||
        meta.canToggleAggressiveAntiSpam != fullInfo.canToggleAggressiveAntiSpam

@Suppress("LongParameterList")
private fun hasSupergroupFullInfoCountChange(
    meta: ChatSecondaryMetadata,
    fullInfo: TdApi.SupergroupFullInfo,
    botVerificationDescription: String,
    mainProfileTabState: Int,
    botCommandCount: Int,
    hasPrimaryInviteLink: Boolean,
    hasPaidInviteLink: Boolean,
    inviteLinkExpirationDate: Int,
    inviteLinkExpiredMemberCount: Int,
): Boolean =
    hasSupergroupFullInfoStatsChange(meta, fullInfo, botVerificationDescription) ||
        hasSupergroupFullInfoModChange(meta, fullInfo) ||
        hasSupergroupFullInfoTailChange(
            meta,
            fullInfo,
            mainProfileTabState,
            botCommandCount,
            hasPrimaryInviteLink,
            hasPaidInviteLink,
            inviteLinkExpirationDate,
            inviteLinkExpiredMemberCount,
        )

private fun hasSupergroupFullInfoStatsChange(
    meta: ChatSecondaryMetadata,
    fullInfo: TdApi.SupergroupFullInfo,
    botVerificationDescription: String,
): Boolean =
    meta.botVerificationDescription != botVerificationDescription ||
        meta.canGetStatistics != fullInfo.canGetStatistics ||
        meta.canGetRevenueStatistics != fullInfo.canGetRevenueStatistics ||
        meta.giftCount != fullInfo.giftCount ||
        meta.myBoostCount != fullInfo.myBoostCount ||
        meta.hasGuardBot != (fullInfo.guardBotUserId != 0L) ||
        meta.hasPaidMediaAllowed != fullInfo.hasPaidMediaAllowed

private fun hasSupergroupFullInfoModChange(
    meta: ChatSecondaryMetadata,
    fullInfo: TdApi.SupergroupFullInfo,
): Boolean =
    meta.unrestrictBoostCount != fullInfo.unrestrictBoostCount ||
        meta.restrictedCount != fullInfo.restrictedCount ||
        meta.isInCommunity != (fullInfo.communityId != 0L) ||
        meta.canSendGift != fullInfo.canSendGift ||
        meta.bannedCount != fullInfo.bannedCount ||
        meta.wasUpgradedFromBasicGroup != (fullInfo.upgradedFromBasicGroupId != 0L) ||
        meta.administratorCount != fullInfo.administratorCount

@Suppress("LongParameterList")
private fun hasSupergroupFullInfoTailChange(
    meta: ChatSecondaryMetadata,
    fullInfo: TdApi.SupergroupFullInfo,
    mainProfileTabState: Int,
    botCommandCount: Int,
    hasPrimaryInviteLink: Boolean,
    hasPaidInviteLink: Boolean,
    inviteLinkExpirationDate: Int,
    inviteLinkExpiredMemberCount: Int,
): Boolean =
    meta.canHaveSponsoredMessages != fullInfo.canHaveSponsoredMessages ||
        meta.mainProfileTabState != mainProfileTabState ||
        meta.memberListUnavailable != !fullInfo.canGetMembers ||
        meta.botCommandCount != botCommandCount ||
        meta.hasPrimaryInviteLink != hasPrimaryInviteLink ||
        meta.hasPaidInviteLink != hasPaidInviteLink ||
        meta.inviteLinkExpirationDate != inviteLinkExpirationDate ||
        meta.inviteLinkExpiredMemberCount != inviteLinkExpiredMemberCount

internal fun applyUserFullInfo(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    userId: Long,
    fullInfo: TdApi.UserFullInfo,
) {
    val computed = computeUserFullInfoDerived(fullInfo)
    mutateChat(userId) { chat ->
        val meta = chat.secondaryMetadata ?: ChatSecondaryMetadata.EMPTY
        val changed =
            hasUserFullInfoBasicChange(meta, fullInfo, computed) ||
                hasUserFullInfoBotChange(meta, fullInfo, computed) ||
                hasUserFullInfoBusinessChange(meta, fullInfo, computed) ||
                hasUserFullInfoRatingChange(meta, fullInfo, computed)
        if (!changed) {
            chat
        } else {
            chat.withSecondaryMetadata { applyUserFullInfoCopy(it, fullInfo, computed) }
        }
    }
}

@Suppress("LongParameterList")
private class UserFullInfoDerived(
    val botPrivacyPolicyUrl: String,
    val botInfoState: Int,
    val botVerificationDescription: String,
    val botCanEdit: Boolean,
    val botShortDescription: String,
    val botDescription: String,
    val botCommandCount: Int,
    val botHasWebAppColors: Boolean,
    val businessLocationState: Int,
    val businessInfoState: Int,
    val businessStartPageTitle: String,
    val businessStartPageMessage: String,
    val businessOpeningHoursState: Int,
    val businessOpeningHoursTimeZoneId: String,
    val businessAwayState: Int,
    val businessGreetingState: Int,
    val acceptedGiftTypeMask: Int,
    val birthdateCode: Int,
    val pendingRatingDate: Int,
    val hasUserNote: Boolean,
    val ratingProgressPercent: Int,
    val mainProfileTabState: Int,
    val incomingPaidMessageStarCount: Long,
)

private fun computeUserFullInfoDerived(fullInfo: TdApi.UserFullInfo): UserFullInfoDerived {
    val bot = fullInfo.botInfo
    val biz = fullInfo.businessInfo
    return UserFullInfoDerived(
        botPrivacyPolicyUrl = BotPrivacyPolicyLabel.normalize(bot?.privacyPolicyUrl),
        botInfoState =
            BotInfoStateLabel.stateOf(
                bot?.hasMediaPreviews ?: false,
                bot?.canManageEmojiStatus ?: false,
                bot?.menuButton != null,
                bot?.affiliateProgram != null,
                bot?.verificationParameters != null,
            ),
        botVerificationDescription =
            BotVerificationDescriptionLabel.normalize(fullInfo.botVerification?.customDescription?.text),
        botCanEdit =
            bot?.let {
                it.editCommandsLink != null || it.editDescriptionLink != null ||
                    it.editDescriptionMediaLink != null || it.editSettingsLink != null
            } ?: false,
        botShortDescription = BotShortDescriptionLabel.normalize(bot?.shortDescription),
        botDescription = BotDescriptionLabel.normalize(bot?.description),
        botCommandCount = bot?.commands?.size ?: 0,
        botHasWebAppColors = BotWebAppColorsLabel.hasCustomColors(bot),
        businessLocationState =
            BusinessLocationLabel.stateOf(
                biz?.location != null,
                !biz?.location?.address.isNullOrBlank(),
                biz?.location?.location != null,
            ),
        businessInfoState =
            BusinessInfoLabel.stateOf(
                biz != null,
                biz?.startPage != null,
                biz?.startPage?.sticker != null,
            ),
        businessStartPageTitle = BusinessStartPageLabel.normalize(biz?.startPage?.title),
        businessStartPageMessage = BusinessStartPageLabel.normalize(biz?.startPage?.message),
        businessOpeningHoursState = computeBusinessOpeningHoursState(biz),
        businessOpeningHoursTimeZoneId = normalizeBusinessTimeZoneId(biz?.openingHours?.timeZoneId),
        businessAwayState = computeBusinessAwayState(biz?.awayMessageSettings),
        businessGreetingState = computeBusinessGreetingState(biz?.greetingMessageSettings),
        acceptedGiftTypeMask =
            fullInfo.giftSettings?.acceptedGiftTypes?.let {
                AcceptedGiftTypesLabel.maskOf(
                    it.unlimitedGifts, it.limitedGifts, it.upgradedGifts, it.giftsFromChannels, it.premiumSubscription,
                )
            } ?: 0,
        birthdateCode = BirthdateLabel.codeOf(fullInfo.birthdate),
        pendingRatingDate = fullInfo.pendingRatingDate.coerceAtLeast(0),
        hasUserNote = !fullInfo.note?.text.isNullOrBlank(),
        ratingProgressPercent =
            fullInfo.rating?.let {
                UserRatingLabel.progressPercentOf(it.rating, it.currentLevelRating, it.nextLevelRating, it.isMaximumLevelReached)
            } ?: 0,
        mainProfileTabState = MainProfileTabLabel.stateOf(fullInfo.mainProfileTab),
        incomingPaidMessageStarCount = fullInfo.incomingPaidMessageStarCount.coerceAtLeast(0L),
    )
}

private fun computeBusinessOpeningHoursState(biz: TdApi.BusinessInfo?): Int {
    val intervals = biz?.let { it.openingHours?.openingHours ?: it.localOpeningHours?.openingHours }
    return if (intervals != null) {
        val spans = intervals.map { it.startMinute to it.endMinute }
        BusinessOpeningHoursLabel.stateOf(
            true,
            intervals.size,
            BusinessOpeningHoursLabel.daysCoveredOf(spans),
            BusinessOpeningHoursLabel.weeklyQuarterHoursOf(spans),
        )
    } else {
        BusinessOpeningHoursLabel.stateOf(
            biz?.let { it.openingHours != null || it.localOpeningHours != null } ?: false,
            0,
        )
    }
}

private fun computeBusinessAwayState(away: TdApi.BusinessAwayMessageSettings?): Int {
    val scheduleCode =
        when (away?.schedule) {
            is TdApi.BusinessAwayMessageScheduleAlways -> 1
            is TdApi.BusinessAwayMessageScheduleOutsideOfOpeningHours -> 2
            is TdApi.BusinessAwayMessageScheduleCustom -> 3
            else -> 0
        }
    val recipientsCode =
        away?.recipients?.let {
            BusinessAwayMessageLabel.recipientsCodeOf(
                it.selectExistingChats, it.selectNewChats, it.selectContacts, it.selectNonContacts, it.excludeSelected,
            )
        } ?: 0
    val chatCount =
        away?.recipients?.let {
            ((it.chatIds?.size ?: 0) + (it.excludedChatIds?.size ?: 0)).coerceAtMost(1000)
        } ?: 0
    val customDays =
        (away?.schedule as? TdApi.BusinessAwayMessageScheduleCustom)?.let {
            val span = it.endDate.toLong() - it.startDate
            if (span <= 0) 0 else ((span + 86399) / 86400).coerceAtMost(1000).toInt()
        } ?: 0
    return BusinessAwayMessageLabel.stateOf(
        away != null,
        away?.offlineOnly == true,
        scheduleCode,
        recipientsCode,
        chatCount,
        customDays,
    )
}

private fun computeBusinessGreetingState(greeting: TdApi.BusinessGreetingMessageSettings?): Int {
    val recipientsCode =
        greeting?.recipients?.let {
            BusinessGreetingLabel.recipientsCodeOf(
                it.selectExistingChats, it.selectNewChats, it.selectContacts, it.selectNonContacts, it.excludeSelected,
            )
        } ?: 0
    val chatCount =
        greeting?.recipients?.let {
            ((it.chatIds?.size ?: 0) + (it.excludedChatIds?.size ?: 0)).coerceAtMost(1000)
        } ?: 0
    return BusinessGreetingLabel.stateOf(
        greeting != null,
        greeting?.inactivityDays ?: 0,
        recipientsCode,
        chatCount,
    )
}

private fun hasUserFullInfoBasicChange(
    meta: ChatSecondaryMetadata,
    fullInfo: TdApi.UserFullInfo,
    c: UserFullInfoDerived,
): Boolean =
    hasUserFullInfoProfileChange(meta, fullInfo, c) ||
        hasUserFullInfoPrivacyChange(meta, fullInfo)

private fun hasUserFullInfoProfileChange(
    meta: ChatSecondaryMetadata,
    fullInfo: TdApi.UserFullInfo,
    c: UserFullInfoDerived,
): Boolean =
    meta.usesUnofficialApp != fullInfo.usesUnofficialApp ||
        meta.groupInCommonCount != fullInfo.groupInCommonCount ||
        meta.giftCount != fullInfo.giftCount ||
        meta.setChatBackground != fullInfo.setChatBackground ||
        meta.hasPersonalChat != (fullInfo.personalChatId != 0L) ||
        meta.hasSharedTheme != (fullInfo.shareTheme != null) ||
        meta.botVerified != (fullInfo.botVerification != null) ||
        meta.botVerificationDescription != c.botVerificationDescription

private fun hasUserFullInfoPrivacyChange(
    meta: ChatSecondaryMetadata,
    fullInfo: TdApi.UserFullInfo,
): Boolean =
    meta.sponsoredMessagesEnabled != fullInfo.hasSponsoredMessagesEnabled ||
        meta.voiceNotesRestricted != fullInfo.hasRestrictedVoiceAndVideoNoteMessages ||
        meta.privateForwards != fullInfo.hasPrivateForwards ||
        meta.privateCalls != fullInfo.hasPrivateCalls ||
        meta.phonePrivacyException != fullInfo.needPhoneNumberPrivacyException ||
        meta.cannotBeCalled != !fullInfo.canBeCalled ||
        meta.noVideoCalls != !fullInfo.supportsVideoCalls

private fun hasUserFullInfoBotChange(
    meta: ChatSecondaryMetadata,
    fullInfo: TdApi.UserFullInfo,
    c: UserFullInfoDerived,
): Boolean {
    val bot = fullInfo.botInfo
    return hasUserFullInfoBotAdminChange(meta, bot, c) ||
        hasUserFullInfoBotMetaChange(meta, bot, c)
}

private fun hasUserFullInfoBotAdminChange(
    meta: ChatSecondaryMetadata,
    bot: TdApi.BotInfo?,
    c: UserFullInfoDerived,
): Boolean =
    meta.botHasManager != ((bot?.managerBotUserId ?: 0L) != 0L) ||
        meta.botPrivacyPolicyUrl != c.botPrivacyPolicyUrl ||
        meta.botInfoState != c.botInfoState ||
        meta.botCanSetVerificationDescription != (bot?.verificationParameters?.canSetCustomDescription == true) ||
        meta.botGroupAdminRights != (bot?.defaultGroupAdministratorRights != null) ||
        meta.botChannelAdminRights != (bot?.defaultChannelAdministratorRights != null) ||
        meta.botCanEdit != c.botCanEdit

private fun hasUserFullInfoBotMetaChange(
    meta: ChatSecondaryMetadata,
    bot: TdApi.BotInfo?,
    c: UserFullInfoDerived,
): Boolean =
    meta.botShortDescription != c.botShortDescription ||
        meta.botDescription != c.botDescription ||
        meta.botCommandCount != c.botCommandCount ||
        meta.botHasDescriptionPhoto != (bot?.photo != null) ||
        meta.botHasDescriptionAnimation != (bot?.animation != null) ||
        meta.botRevenueStatistics != (bot?.canGetRevenueStatistics ?: false) ||
        meta.botHasWebAppColors != c.botHasWebAppColors

private fun hasUserFullInfoBusinessChange(
    meta: ChatSecondaryMetadata,
    fullInfo: TdApi.UserFullInfo,
    c: UserFullInfoDerived,
): Boolean =
    hasUserFullInfoBusinessProfileChange(meta, fullInfo, c) ||
        hasUserFullInfoBusinessPhotoGiftChange(meta, fullInfo, c)

private fun hasUserFullInfoBusinessProfileChange(
    meta: ChatSecondaryMetadata,
    fullInfo: TdApi.UserFullInfo,
    c: UserFullInfoDerived,
): Boolean =
    meta.hasProfileAudio != (fullInfo.firstProfileAudio != null) ||
        meta.businessLocationState != c.businessLocationState ||
        meta.hasTonWalletCard != (fullInfo.tonWalletCard != null) ||
        meta.businessInfoState != c.businessInfoState ||
        meta.businessStartPageTitle != c.businessStartPageTitle ||
        meta.businessStartPageMessage != c.businessStartPageMessage ||
        meta.businessOpeningHoursState != c.businessOpeningHoursState ||
        meta.businessOpeningHoursTimeZoneId != c.businessOpeningHoursTimeZoneId

private fun hasUserFullInfoBusinessPhotoGiftChange(
    meta: ChatSecondaryMetadata,
    fullInfo: TdApi.UserFullInfo,
    c: UserFullInfoDerived,
): Boolean =
    meta.hasPublicPhoto != (fullInfo.publicPhoto != null) ||
        meta.hasPersonalPhoto != (fullInfo.personalPhoto != null) ||
        meta.showsGiftButton != (fullInfo.giftSettings?.showGiftButton ?: false) ||
        meta.businessAwayState != c.businessAwayState ||
        meta.businessGreetingState != c.businessGreetingState ||
        meta.acceptedGiftTypeMask != c.acceptedGiftTypeMask

private fun hasUserFullInfoRatingChange(
    meta: ChatSecondaryMetadata,
    fullInfo: TdApi.UserFullInfo,
    c: UserFullInfoDerived,
): Boolean =
    meta.userRatingLevel != (fullInfo.rating?.level ?: 0) ||
        meta.ratingAtMaximumLevel != (fullInfo.rating?.isMaximumLevelReached ?: false) ||
        meta.birthdateCode != c.birthdateCode ||
        meta.pendingRatingLevel != (fullInfo.pendingRating?.level ?: 0) ||
        meta.pendingRatingDate != c.pendingRatingDate ||
        meta.hasUserNote != c.hasUserNote ||
        meta.ratingProgressPercent != c.ratingProgressPercent ||
        meta.mainProfileTabState != c.mainProfileTabState ||
        meta.hasPostedToProfileStories != fullInfo.hasPostedToProfileStories ||
        meta.incomingPaidMessageStarCount != c.incomingPaidMessageStarCount ||
        meta.isInCommunity != (fullInfo.communityId != 0L)

private fun applyUserFullInfoCopy(
    meta: ChatSecondaryMetadata,
    fullInfo: TdApi.UserFullInfo,
    c: UserFullInfoDerived,
): ChatSecondaryMetadata {
    val bot = fullInfo.botInfo
    return meta.copy(
        usesUnofficialApp = fullInfo.usesUnofficialApp,
        groupInCommonCount = fullInfo.groupInCommonCount,
        botHasManager = (bot?.managerBotUserId ?: 0L) != 0L,
        giftCount = fullInfo.giftCount,
        botPrivacyPolicyUrl = c.botPrivacyPolicyUrl,
        setChatBackground = fullInfo.setChatBackground,
        botInfoState = c.botInfoState,
        hasPersonalChat = fullInfo.personalChatId != 0L,
        hasSharedTheme = fullInfo.shareTheme != null,
        botCanSetVerificationDescription = bot?.verificationParameters?.canSetCustomDescription == true,
        botVerified = fullInfo.botVerification != null,
        botVerificationDescription = c.botVerificationDescription,
        botGroupAdminRights = bot?.defaultGroupAdministratorRights != null,
        sponsoredMessagesEnabled = fullInfo.hasSponsoredMessagesEnabled,
        voiceNotesRestricted = fullInfo.hasRestrictedVoiceAndVideoNoteMessages,
        privateForwards = fullInfo.hasPrivateForwards,
        privateCalls = fullInfo.hasPrivateCalls,
        botChannelAdminRights = bot?.defaultChannelAdministratorRights != null,
        botCanEdit = c.botCanEdit,
        botShortDescription = c.botShortDescription,
        botDescription = c.botDescription,
        phonePrivacyException = fullInfo.needPhoneNumberPrivacyException,
        botCommandCount = c.botCommandCount,
        cannotBeCalled = !fullInfo.canBeCalled,
        botHasDescriptionPhoto = bot?.photo != null,
        noVideoCalls = !fullInfo.supportsVideoCalls,
        botHasDescriptionAnimation = bot?.animation != null,
        hasProfileAudio = fullInfo.firstProfileAudio != null,
        businessLocationState = c.businessLocationState,
        hasTonWalletCard = fullInfo.tonWalletCard != null,
        businessInfoState = c.businessInfoState,
        businessStartPageTitle = c.businessStartPageTitle,
        businessStartPageMessage = c.businessStartPageMessage,
        businessOpeningHoursState = c.businessOpeningHoursState,
        businessOpeningHoursTimeZoneId = c.businessOpeningHoursTimeZoneId,
        botRevenueStatistics = bot?.canGetRevenueStatistics ?: false,
        hasPublicPhoto = fullInfo.publicPhoto != null,
        botHasWebAppColors = c.botHasWebAppColors,
        hasPersonalPhoto = fullInfo.personalPhoto != null,
        showsGiftButton = fullInfo.giftSettings?.showGiftButton ?: false,
        businessAwayState = c.businessAwayState,
        acceptedGiftTypeMask = c.acceptedGiftTypeMask,
        userRatingLevel = fullInfo.rating?.level ?: 0,
        ratingAtMaximumLevel = fullInfo.rating?.isMaximumLevelReached ?: false,
        birthdateCode = c.birthdateCode,
        pendingRatingLevel = fullInfo.pendingRating?.level ?: 0,
        pendingRatingDate = c.pendingRatingDate,
        hasUserNote = c.hasUserNote,
        ratingProgressPercent = c.ratingProgressPercent,
        mainProfileTabState = c.mainProfileTabState,
        hasPostedToProfileStories = fullInfo.hasPostedToProfileStories,
        incomingPaidMessageStarCount = c.incomingPaidMessageStarCount,
        isInCommunity = fullInfo.communityId != 0L,
        businessGreetingState = c.businessGreetingState,
    )
}
