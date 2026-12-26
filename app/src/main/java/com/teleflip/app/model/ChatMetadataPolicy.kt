package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Single critical warning surfaced next to the chat-list timestamp.
 *
 * @property suffix Compact inline tag prefixed with `" · "` (e.g. `" · Scam"`, `" · 5★/msg"`).
 * @property contentDescription Spoken TalkBack description for this warning.
 * @property isAlert True for safety/block warnings that should tint with the error color.
 */
data class CriticalWarning(
    val suffix: UiText,
    val contentDescription: UiText,
    val isAlert: Boolean = false,
)

/**
 * Tiered metadata policy for TeleFlip's chat list and chat profile screen.
 *
 * Chat list rows stay scannable on 240x320 flip-phone screens by surfacing at most
 * one pre-open critical warning (safety, cost, account status, block, or unread mentions),
 * while all secondary TDLib profile and supergroup labels are collected for `ProfileScreenFlow`.
 */
object ChatMetadataPolicy {
    /**
     * Returns the highest-priority pre-open critical warning for [chat], or null
     * when only everyday/secondary metadata flags are active.
     *
     * Priority order:
     * 1. Scam / Fake (`VerificationWarningLabel`)
     * 2. Restricted / Sensitive content (`RestrictedChatLabel`)
     * 3. Paid-message Star cost (`PaidMessagesLabel`)
     * 4. Deleted / Inaccessible account (`DeletedAccountLabel` / `UserAccessLabel`)
     * 5. Blocked chat (`BlockedChatLabel`)
     * 6. Unread mentions (`ChatUnreadCountsLabel` mention count)
     */
    fun criticalWarning(chat: ChatModel): CriticalWarning? = safetyWarning(chat) ?: paidOrAccountWarning(chat) ?: blockedOrMentionWarning(chat)

    /**
     * Concise TalkBack description for `tv_chat_time`: announces only the timestamp
     * and the single surfaced critical warning (if any).
     */
    fun timeContentDescription(chat: ChatModel): UiText? {
        val warning = criticalWarning(chat)
        val time = chat.time.trim()
        return when {
            warning == null -> time.ifEmpty { null }?.let { UiText.of(it) }
            time.isEmpty() -> warning.contentDescription
            else -> UiText.resource(R.string.label_chat_time_with_warning, time, warning.contentDescription)
        }
    }

    /**
     * Collects all active TDLib chat, profile, and supergroup metadata labels from the
     * existing `*Label` helpers for display in the scrollable Chat Metadata section
     * of `ProfileScreenFlow`.
     */
    fun activeMetadataLabels(chat: ChatModel): List<UiText> =
        buildList {
            addAll(safetyAndStatusLabels(chat))
            addAll(groupCapabilityLabels(chat))
            addAll(profileAttributeLabels(chat))
            addAll(privacyAndPhotoLabels(chat))
        }.map { UiText.stripPrefix(it, " · ") }
}

private fun safetyWarning(chat: ChatModel): CriticalWarning? =
    when {
        chat.verificationWarningState == 1 ->
            CriticalWarning(
                suffix = UiText.resource(R.string.label_cw_scam),
                contentDescription =
                    VerificationWarningLabel.contentDescription(1) ?: UiText.resource(R.string.label_cw_scam_cd),
                isAlert = true,
            )
        chat.verificationWarningState == 2 ->
            CriticalWarning(
                suffix = UiText.resource(R.string.label_cw_fake),
                contentDescription =
                    VerificationWarningLabel.contentDescription(2) ?: UiText.resource(R.string.label_cw_fake_cd),
                isAlert = true,
            )
        chat.restrictionState == 1 ->
            CriticalWarning(
                suffix = UiText.resource(R.string.label_cw_restricted),
                contentDescription =
                    RestrictedChatLabel.contentDescription(1) ?: UiText.resource(R.string.label_cw_restricted_cd),
                isAlert = true,
            )
        chat.restrictionState == 2 ->
            CriticalWarning(
                suffix = UiText.resource(R.string.label_cw_sensitive),
                contentDescription =
                    RestrictedChatLabel.contentDescription(2) ?: UiText.resource(R.string.label_cw_sensitive_cd),
                isAlert = true,
            )
        else -> null
    }

private fun paidOrAccountWarning(chat: ChatModel): CriticalWarning? =
    when {
        chat.paidMessageStarCount > 0L ->
            CriticalWarning(
                suffix = UiText.resource(R.string.label_cw_paid_stars, chat.paidMessageStarCount),
                contentDescription =
                    PaidMessagesLabel.contentDescription(chat.paidMessageStarCount)
                        ?: UiText.resource(R.string.label_cw_paid_cd),
                isAlert = false,
            )
        chat.isDeletedAccount ->
            CriticalWarning(
                suffix = UiText.resource(R.string.label_cw_deleted),
                contentDescription =
                    DeletedAccountLabel.contentDescription(true) ?: UiText.resource(R.string.label_cw_deleted_cd),
                isAlert = false,
            )
        chat.isInaccessibleUser ->
            CriticalWarning(
                suffix = UiText.resource(R.string.label_cw_no_access),
                contentDescription =
                    UserAccessLabel.contentDescription(true) ?: UiText.resource(R.string.label_cw_no_access_cd),
                isAlert = false,
            )
        else -> null
    }

private fun blockedOrMentionWarning(chat: ChatModel): CriticalWarning? =
    when {
        chat.blockListState == BlockedChatLabel.MAIN ->
            CriticalWarning(
                suffix = UiText.resource(R.string.label_cw_blocked),
                contentDescription =
                    BlockedChatLabel.contentDescription(BlockedChatLabel.MAIN)
                        ?: UiText.resource(R.string.label_cw_blocked_cd),
                isAlert = true,
            )
        chat.blockListState == BlockedChatLabel.STORIES ->
            CriticalWarning(
                suffix = UiText.resource(R.string.label_cw_stories_blocked),
                contentDescription =
                    BlockedChatLabel.contentDescription(BlockedChatLabel.STORIES)
                        ?: UiText.resource(R.string.label_cw_stories_blocked_cd),
                isAlert = false,
            )
        chat.unreadMentionCount > 0 ->
            CriticalWarning(
                suffix = UiText.resource(R.string.label_cw_unread_mentions, chat.unreadMentionCount),
                contentDescription =
                    ChatUnreadCountsLabel.contentDescription(chat.unreadMentionCount, 0, 0)
                        ?: UiText.plural(
                            R.plurals.label_unread_mentions_cd,
                            chat.unreadMentionCount,
                            chat.unreadMentionCount,
                        ),
                isAlert = false,
            )
        else -> null
    }

private fun safetyAndStatusLabels(chat: ChatModel): List<UiText> =
    listOfNotNull(
        BasicGroupStateLabel.metaSuffix(chat.basicGroupState),
        SecretChatStateLabel.metaSuffix(chat.secretChatState),
        SecretChatOriginLabel.metaSuffix(chat.secretChatOrigin),
        SecretChatLayerLabel.metaSuffix(chat.secretChatLayer),
        VerificationWarningLabel.metaSuffix(chat.verificationWarningState),
        RestrictedChatLabel.metaSuffix(chat.restrictionState),
        PaidMessagesLabel.metaSuffix(chat.paidMessageStarCount),
        PaidMessagesLabel.incomingMetaSuffix(chat.incomingPaidMessageStarCount),
        RestrictsNewChatsLabel.metaSuffix(chat.restrictsNewChats),
        UserAccessLabel.metaSuffix(chat.isInaccessibleUser),
        DeletedAccountLabel.metaSuffix(chat.isDeletedAccount),
        BlockedChatLabel.metaSuffix(chat.blockListState),
        ChatUnreadCountsLabel.metaSuffix(
            chat.unreadMentionCount,
            chat.unreadReactionCount,
            chat.unreadPollVoteCount,
        ),
        ScheduledMessagesLabel.metaSuffix(chat.hasScheduledMessages),
        ProtectedContentLabel.metaSuffix(canBeSaved = !chat.hasProtectedContent),
        ViewAsTopicsLabel.metaSuffix(chat.viewAsTopics),
        TranslatableChatLabel.metaSuffix(chat.isTranslatable),
        AutomaticTranslationLabel.metaSuffix(chat.hasAutomaticTranslation),
        WelcomeMessagesLabel.metaSuffix(chat.hasWelcomeMessages),
        WelcomeMessagesLabel.countMetaSuffix(chat.welcomeMessageCount),
        DefaultSilentLabel.metaSuffix(chat.defaultDisableNotification),
        VideoChatLabel.metaSuffix(chat.videoChatState),
        VideoChatLabel.defaultParticipantMetaSuffix(chat.videoChatHasDefaultParticipant),
        PendingJoinRequestsLabel.metaSuffix(chat.pendingJoinRequestCount),
        ChatActionBarLabel.metaSuffix(chat.actionBarState),
        TextCompositionLabel.metaSuffix(chat.hasTextComposition),
        TextCompositionLabel.fixTextMetaSuffix(chat.textCompositionFixText),
        TextCompositionLabel.addEmojisMetaSuffix(chat.textCompositionAddEmojis),
        TextCompositionLabel.translateMetaSuffix(chat.aiTranslateLanguage),
        TextCompositionLabel.styleMetaSuffix(chat.aiStyleName),
        AvailableReactionsLabel.metaSuffix(chat.availableReactionsState),
        MessageSenderLabel.metaSuffix(chat.hasMessageSenderChoice),
        BusinessBotLabel.metaSuffix(chat.hasBusinessBotManageBar),
        BusinessBotLabel.pausedMetaSuffix(chat.businessBotPaused),
        BusinessBotLabel.cannotReplyMetaSuffix(chat.businessBotCannotReply),
        ReplyKeyboardLabel.metaSuffix(chat.hasReplyKeyboard),
    )

private fun groupCapabilityLabels(chat: ChatModel): List<UiText> =
    listOfNotNull(
        MemberCountLabel.metaSuffix(chat.memberCount),
        OnlineMembersLabel.metaSuffix(chat.onlineMemberCount),
        SupergroupCreatedLabel.metaSuffix(chat.supergroupCreatedDate),
        MyRoleLabel.metaSuffix(chat.myRoleState),
        MemberUntilLabel.metaSuffix(chat.myMemberUntilDate),
        AdministratorCountLabel.metaSuffix(chat.administratorCount),
        RestrictedMembersLabel.metaSuffix(chat.restrictedCount),
        BannedMembersLabel.metaSuffix(chat.bannedCount),
        LinkedChatLabel.metaSuffix(chat.hasLinkedChat),
        JoinByRequestLabel.metaSuffix(chat.joinByRequest),
        JoinToSendLabel.metaSuffix(chat.joinToSendMessages),
        LocationGroupLabel.metaSuffix(chat.hasLocation),
        DirectMessagesGroupLabel.metaSuffix(chat.isDirectMessagesGroup),
        BroadcastGroupLabel.metaSuffix(chat.isBroadcastGroup),
        HasDirectMessagesLabel.metaSuffix(chat.hasDirectMessagesGroup),
        HasForumTabsLabel.metaSuffix(chat.hasForumTabs),
        AdministeredDirectMessagesLabel.metaSuffix(chat.isAdministeredDirectMessagesGroup),
        SignedPostsLabel.metaSuffix(chat.signMessages),
        ShowMessageSenderLabel.metaSuffix(chat.showMessageSender),
        HasForumSidebarLabel.metaSuffix(chat.hasForumSidebar),
        SlowModeLabel.metaSuffix(chat.isSlowModeEnabled),
        BoostLevelLabel.metaSuffix(chat.boostLevel),
        MyBoostLabel.metaSuffix(chat.myBoostCount),
        UnrestrictBoostLabel.metaSuffix(chat.unrestrictBoostCount),
        ReadOnlyGroupLabel.metaSuffix(chat.isReadOnlyGroup),
        TextOnlyGroupLabel.metaSuffix(chat.isTextOnlyGroup),
        ReactionsOffLabel.metaSuffix(chat.isReactionsOffGroup),
        LinkPreviewsOffLabel.metaSuffix(chat.isLinkPreviewsOffGroup),
        PinningOffLabel.metaSuffix(chat.isPinningOffGroup),
        InvitesOffLabel.metaSuffix(chat.isInvitesOffGroup),
        OtherMessagesOffLabel.metaSuffix(chat.isOtherMessagesOffGroup),
        PollsOffLabel.metaSuffix(chat.isPollsOffGroup),
        InfoLockedLabel.metaSuffix(chat.isInfoLockedGroup),
        TopicsLockedLabel.metaSuffix(chat.isTopicsLockedGroup),
        TagEditableLabel.metaSuffix(chat.isTagEditableGroup),
        HiddenMembersLabel.metaSuffix(chat.hasHiddenMembers),
        AggressiveAntiSpamLabel.metaSuffix(chat.hasAggressiveAntiSpamEnabled),
        PaidMediaAllowedLabel.metaSuffix(chat.hasPaidMediaAllowed),
        GuardBotLabel.metaSuffix(chat.hasGuardBot),
        PrimaryInviteLinkLabel.metaSuffix(chat.hasPrimaryInviteLink),
        PaidInviteLinkLabel.metaSuffix(chat.hasPaidInviteLink),
        InviteLinkExpiryLabel.metaSuffix(chat.inviteLinkExpirationDate),
        InviteLinkExpiredMembersLabel.metaSuffix(chat.inviteLinkExpiredMemberCount),
        CommunityLabel.metaSuffix(chat.isInCommunity),
        HiddenInCommunityLabel.metaSuffix(chat.isHiddenInCommunity),
        CommunityHistoryLabel.metaSuffix(chat.communityHistoryHidden),
        CommunityAddChatRequestsLabel.metaSuffix(chat.communityAddChatRequestCount),
        UpgradedGroupLabel.metaSuffix(chat.wasUpgradedFromBasicGroup),
        HideMembersLabel.metaSuffix(chat.canHideMembers),
        BasicGroupCreatorLabel.metaSuffix(chat.basicGroupCreatedByYou),
        SetLocationLabel.metaSuffix(chat.canSetLocation),
        StickerSetLabel.metaSuffix(chat.canSetStickerSet),
        CustomEmojiStickerSetLabel.metaSuffix(chat.hasCustomEmojiStickerSet),
        AntiSpamToggleLabel.metaSuffix(chat.canToggleAggressiveAntiSpam),
        StatisticsAccessLabel.metaSuffix(chat.canGetStatistics),
        RevenueStatisticsLabel.metaSuffix(chat.canGetRevenueStatistics),
        StarRevenueStatisticsLabel.metaSuffix(chat.canGetStarRevenueStatistics),
        RevenueWithdrawalLabel.metaSuffix(chat.revenueWithdrawalEnabled),
        RevenueAvailableLabel.metaSuffix(chat.hasAvailableRevenue),
        RevenueBalanceLabel.metaSuffix(chat.hasRevenueBalance),
        RevenueTotalLabel.metaSuffix(chat.hasRevenueTotal),
        PaidReactionEnableLabel.metaSuffix(chat.canEnablePaidReaction),
        PaidMessageEnableLabel.metaSuffix(chat.canEnablePaidMessages),
        HistoryVisibilityLabel.metaSuffix(chat.historyVisibleToNewMembers),
        GroupStickerSetLabel.metaSuffix(chat.hasGroupStickerSet),
        MemberListUnavailableLabel.metaSuffix(chat.memberListUnavailable),
    )

private fun profileAttributeLabels(chat: ChatModel): List<UiText> =
    listOfNotNull(
        PublicUsernameLabel.metaSuffix(chat.publicUsername),
        PublicUsernameLabel.collectibleMetaSuffix(chat.hasCollectibleUsername),
        PublicUsernameLabel.disabledMetaSuffix(chat.hasDisabledUsername),
        SecondaryUsernameLabel.metaSuffix(chat.hasSecondaryUsername),
        BotVerificationIconLabel.metaSuffix(chat.hasBotVerificationIcon),
        UserLanguageLabel.metaSuffix(chat.userLanguageCode),
        VerifiedLabel.metaSuffix(chat.isVerified),
        BotLabel.metaSuffix(chat.isBot),
        BotGroupReadLabel.metaSuffix(chat.botReadsAllGroupMessages),
        BotGroupJoinLabel.metaSuffix(chat.botCanJoinGroups),
        BotLocationLabel.metaSuffix(chat.botNeedsLocation),
        BotBusinessConnectLabel.metaSuffix(chat.botConnectsToBusiness),
        BotManageBotsLabel.metaSuffix(chat.botCanManageBots),
        BotTopicsLabel.metaSuffix(chat.botHasTopics),
        BotTopicCreationLabel.metaSuffix(chat.botAllowsTopicCreation),
        BotGuardLabel.metaSuffix(chat.botIsGuard),
        BotGuestQueriesLabel.metaSuffix(chat.botSupportsGuestQueries),
        BotMenuCapableLabel.metaSuffix(chat.botCanJoinAttachmentMenu),
        BotTopicSidebarLabel.metaSuffix(chat.botHasTopicSidebar),
        BotActiveUsersLabel.metaSuffix(chat.botActiveUserCount),
        BotInlinePlaceholderLabel.metaSuffix(chat.botInlinePlaceholder),
        BotPrivacyPolicyLabel.metaSuffix(chat.botPrivacyPolicyUrl),
        BotManagerLabel.metaSuffix(chat.botHasManager),
        BotMediaPreviewsLabel.metaSuffix(chat.botHasMediaPreviews),
        BotEmojiStatusLabel.metaSuffix(chat.botCanManageEmojiStatus),
        BotMenuButtonLabel.metaSuffix(chat.botHasMenuButton),
        BotAffiliateProgramLabel.metaSuffix(chat.botHasAffiliateProgram),
        BotCanVerifyLabel.metaSuffix(chat.botCanVerifyAccounts),
        BotVerifyDescriptionLabel.metaSuffix(chat.botCanSetVerificationDescription),
        BotGroupAdminRightsLabel.metaSuffix(chat.botGroupAdminRights),
        BotChannelAdminRightsLabel.metaSuffix(chat.botChannelAdminRights),
        BotEditableLabel.metaSuffix(chat.botCanEdit),
        BotShortDescriptionLabel.metaSuffix(chat.botShortDescription),
        BotCommandCountLabel.metaSuffix(chat.botCommandCount),
        BotDescriptionLabel.metaSuffix(chat.botDescription),
        BotDescriptionPhotoLabel.metaSuffix(chat.botHasDescriptionPhoto),
        BotDescriptionAnimationLabel.metaSuffix(chat.botHasDescriptionAnimation),
        BotRevenueStatisticsLabel.metaSuffix(chat.botRevenueStatistics),
        BotWebAppColorsLabel.metaSuffix(chat.botHasWebAppColors),
        BotVerificationLabel.metaSuffix(chat.botVerified),
        BotVerificationDescriptionLabel.metaSuffix(chat.botVerificationDescription),
        SupportAccountLabel.metaSuffix(chat.isSupport),
        MutualContactLabel.metaSuffix(chat.isMutualContact),
        ContactLabel.metaSuffix(chat.isContact, chat.isMutualContact),
        CloseFriendLabel.metaSuffix(chat.isCloseFriend),
        AttachmentMenuLabel.metaSuffix(chat.addedToAttachmentMenu),
        ActiveStoryLabel.metaSuffix(chat.activeStoryState),
        PinnedStoriesLabel.metaSuffix(chat.hasPinnedStories),
        ProfileStoriesLabel.metaSuffix(chat.hasPostedToProfileStories),
        GroupsInCommonLabel.metaSuffix(chat.groupInCommonCount),
        GiftCountLabel.metaSuffix(chat.giftCount),
        GiftAcceptedLabel.metaSuffix(chat.canSendGift),
        GiftButtonLabel.metaSuffix(chat.showsGiftButton), AcceptedGiftTypesLabel.metaSuffix(chat.acceptedGiftTypeMask),
        GiftColorsLabel.metaSuffix(chat.hasGiftColors),
        EmojiStatusLabel.metaSuffix(chat.hasEmojiStatus), EmojiStatusExpiryLabel.metaSuffix(chat.emojiStatusExpirationDate),
        EmojiBackgroundLabel.metaSuffix(chat.hasEmojiBackground),
        ProfileAccentColorLabel.metaSuffix(chat.hasProfileAccentColor),
        PartnerSetBackgroundLabel.metaSuffix(chat.setChatBackground),
        PersonalChatLabel.metaSuffix(chat.hasPersonalChat),
        SharedThemeLabel.metaSuffix(chat.hasSharedTheme),
        UnofficialAppLabel.metaSuffix(chat.usesUnofficialApp),
        SponsoredMessagesLabel.metaSuffix(chat.canHaveSponsoredMessages),
        SponsoredMessagesEnabledLabel.metaSuffix(chat.sponsoredMessagesEnabled),
        UserRatingLabel.metaSuffix(
            chat.userRatingLevel,
            chat.ratingAtMaximumLevel,
            chat.pendingRatingLevel,
            chat.pendingRatingDate,
            chat.ratingProgressPercent,
        ),
        BirthdateLabel.metaSuffix(chat.birthdateCode), UserNoteLabel.metaSuffix(chat.hasUserNote),
        MainProfileTabLabel.metaSuffix(chat.mainProfileTabState),
    )

private fun privacyAndPhotoLabels(chat: ChatModel): List<UiText> =
    listOfNotNull(
        RestrictedVoiceNotesLabel.metaSuffix(chat.voiceNotesRestricted),
        PrivateForwardsLabel.metaSuffix(chat.privateForwards),
        PrivateCallsLabel.metaSuffix(chat.privateCalls),
        PhonePrivacyExceptionLabel.metaSuffix(chat.phonePrivacyException),
        CannotBeCalledLabel.metaSuffix(chat.cannotBeCalled && !chat.isBot),
        NoVideoCallsLabel.metaSuffix(chat.noVideoCalls && !chat.isBot && !chat.cannotBeCalled),
        ProfileAudioLabel.metaSuffix(chat.hasProfileAudio),
        TonWalletCardLabel.metaSuffix(chat.hasTonWalletCard),
        BusinessInfoLabel.metaSuffix(chat.hasBusinessInfo),
        BusinessStartPageLabel.metaSuffix(chat.hasBusinessStartPage),
        BusinessStartPageLabel.titleMetaSuffix(chat.businessStartPageTitle),
        BusinessStartPageLabel.messageMetaSuffix(chat.businessStartPageMessage),
        BusinessStartPageLabel.stickerMetaSuffix(chat.hasBusinessStartPageSticker),
        BusinessOpeningHoursLabel.metaSuffix(chat.hasBusinessOpeningHours),
        BusinessOpeningHoursLabel.intervalContentDescription(chat.businessOpeningHoursIntervalCount)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
        BusinessOpeningHoursLabel.daysContentDescription(chat.businessOpeningHoursDaysCovered)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
        BusinessOpeningHoursLabel.weeklyContentDescription(chat.businessOpeningHoursWeeklyQuarterHours)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
        BusinessOpeningHoursLabel.timeZoneMetaSuffix(chat.businessOpeningHoursTimeZoneId),
        BusinessLocationLabel.metaSuffix(chat.hasBusinessLocation),
        BusinessLocationLabel.detailMetaSuffix(chat.businessLocationDetailCode),
        BusinessGreetingLabel.metaSuffix(chat.hasBusinessGreetingMessage),
        BusinessGreetingLabel.inactivityMetaSuffix(chat.businessGreetingInactivityDays),
        BusinessGreetingLabel.recipientsContentDescription(chat.businessGreetingRecipientsCode)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
        BusinessGreetingLabel.namedChatsContentDescription(chat.businessGreetingNamedChats)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
        BusinessAwayMessageLabel.contentDescription(chat.hasBusinessAwayMessage)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
        BusinessAwayMessageLabel.offlineOnlyMetaSuffix(chat.businessAwayOfflineOnly),
        BusinessAwayMessageLabel.scheduleContentDescription(chat.businessAwayScheduleCode)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
        BusinessAwayMessageLabel.recipientsContentDescription(chat.businessAwayRecipientsCode)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
        BusinessAwayMessageLabel.namedChatsContentDescription(chat.businessAwayNamedChats)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
        BusinessAwayMessageLabel.customWindowContentDescription(chat.businessAwayCustomWindowDays)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
        PublicPhotoLabel.metaSuffix(chat.hasPublicPhoto),
        PersonalPhotoLabel.metaSuffix(chat.hasPersonalPhoto),
        AnimatedChatPhotoLabel.metaSuffix(chat.hasAnimatedChatPhoto),
        ContactPhotoSetByYouLabel.metaSuffix(chat.photoByYou),
        MentionNotificationsLabel.metaSuffix(chat.mentionAlertsOff),
        PinnedNotificationsLabel.metaSuffix(chat.pinnedAlertsOff),
        MutedStoriesLabel.metaSuffix(chat.storiesMuted),
        PreviewHiddenLabel.metaSuffix(chat.previewHidden),
        StoryPosterHiddenLabel.metaSuffix(chat.storyPosterHidden),
        CustomStorySoundLabel.metaSuffix(chat.hasCustomStorySound),
        CustomSoundLabel.metaSuffix(chat.hasCustomSound),
        MuteDurationLabel.metaSuffix(chat.muteUntilEpochSeconds),
        CannotBeReportedLabel.metaSuffix(chat.cannotBeReported),
    )
