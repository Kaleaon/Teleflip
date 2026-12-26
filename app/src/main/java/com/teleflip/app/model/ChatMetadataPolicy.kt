package com.teleflip.app.model

/**
 * Single critical warning surfaced next to the chat-list timestamp.
 *
 * @property suffix Compact inline tag prefixed with `" · "` (e.g. `" · Scam"`, `" · 5★/msg"`).
 * @property contentDescription Spoken TalkBack description for this warning.
 * @property isAlert True for safety/block warnings that should tint with the error color.
 */
data class CriticalWarning(
    val suffix: String,
    val contentDescription: String,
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
    fun timeContentDescription(chat: ChatModel): String? {
        val warning = criticalWarning(chat)
        val time = chat.time.trim()
        return when {
            warning == null -> time.ifEmpty { null }
            time.isEmpty() -> warning.contentDescription
            else -> "$time, ${warning.contentDescription}"
        }
    }

    /**
     * Collects all active TDLib chat, profile, and supergroup metadata labels from the
     * existing `*Label` helpers for display in the scrollable Chat Metadata section
     * of `ProfileScreenFlow`.
     */
    fun activeMetadataLabels(chat: ChatModel): List<String> =
        buildList {
            addAll(safetyAndStatusLabels(chat))
            addAll(groupCapabilityLabels(chat))
            addAll(profileAttributeLabels(chat))
            addAll(privacyAndPhotoLabels(chat))
        }.map { it.removePrefix(" · ").trim() }.filter { it.isNotEmpty() }
}

private fun safetyWarning(chat: ChatModel): CriticalWarning? =
    when {
        chat.verificationWarningState == 1 ->
            CriticalWarning(
                suffix = " · Scam",
                contentDescription =
                    VerificationWarningLabel.contentDescription(1) ?: "warning, scam",
                isAlert = true,
            )
        chat.verificationWarningState == 2 ->
            CriticalWarning(
                suffix = " · Fake",
                contentDescription =
                    VerificationWarningLabel.contentDescription(2) ?: "warning, fake",
                isAlert = true,
            )
        chat.restrictionState == 1 ->
            CriticalWarning(
                suffix = " · Restricted",
                contentDescription =
                    RestrictedChatLabel.contentDescription(1) ?: "warning, restricted",
                isAlert = true,
            )
        chat.restrictionState == 2 ->
            CriticalWarning(
                suffix = " · Sensitive",
                contentDescription =
                    RestrictedChatLabel.contentDescription(2) ?: "warning, sensitive content",
                isAlert = true,
            )
        else -> null
    }

private fun paidOrAccountWarning(chat: ChatModel): CriticalWarning? =
    when {
        chat.paidMessageStarCount > 0L ->
            CriticalWarning(
                suffix = " · ${chat.paidMessageStarCount}★/msg",
                contentDescription =
                    PaidMessagesLabel.contentDescription(chat.paidMessageStarCount)
                        ?: "paid messages",
                isAlert = false,
            )
        chat.isDeletedAccount ->
            CriticalWarning(
                suffix = " · Deleted",
                contentDescription =
                    DeletedAccountLabel.contentDescription(true) ?: "deleted account",
                isAlert = false,
            )
        chat.isInaccessibleUser ->
            CriticalWarning(
                suffix = " · No access",
                contentDescription =
                    UserAccessLabel.contentDescription(true) ?: "user not accessible",
                isAlert = false,
            )
        else -> null
    }

private fun blockedOrMentionWarning(chat: ChatModel): CriticalWarning? =
    when {
        chat.blockListState == BlockedChatLabel.MAIN ->
            CriticalWarning(
                suffix = " · Blocked",
                contentDescription =
                    BlockedChatLabel.contentDescription(BlockedChatLabel.MAIN) ?: "blocked",
                isAlert = true,
            )
        chat.blockListState == BlockedChatLabel.STORIES ->
            CriticalWarning(
                suffix = " · Stories blocked",
                contentDescription =
                    BlockedChatLabel.contentDescription(BlockedChatLabel.STORIES)
                        ?: "stories blocked",
                isAlert = false,
            )
        chat.unreadMentionCount > 0 ->
            CriticalWarning(
                suffix = " · @${chat.unreadMentionCount}",
                contentDescription =
                    ChatUnreadCountsLabel.contentDescription(chat.unreadMentionCount, 0, 0)
                        ?: "${chat.unreadMentionCount} unread mentions",
                isAlert = false,
            )
        else -> null
    }

private fun safetyAndStatusLabels(chat: ChatModel): List<String> {
    val meta = chat.secondaryMetadata ?: ChatSecondaryMetadata.EMPTY
    return listOfNotNull(
        BasicGroupStateLabel.metaSuffix(meta.basicGroupState),
        SecretChatStateLabel.metaSuffix(meta.secretChatState),
        SecretChatOriginLabel.metaSuffix(meta.secretChatOrigin),
        SecretChatLayerLabel.metaSuffix(meta.secretChatLayer),
        VerificationWarningLabel.metaSuffix(chat.verificationWarningState),
        RestrictedChatLabel.metaSuffix(chat.restrictionState),
        PaidMessagesLabel.metaSuffix(chat.paidMessageStarCount),
        PaidMessagesLabel.incomingMetaSuffix(meta.incomingPaidMessageStarCount),
        RestrictsNewChatsLabel.metaSuffix(meta.restrictsNewChats),
        UserAccessLabel.metaSuffix(chat.isInaccessibleUser),
        DeletedAccountLabel.metaSuffix(chat.isDeletedAccount),
        BlockedChatLabel.metaSuffix(chat.blockListState),
        ChatUnreadCountsLabel.metaSuffix(
            chat.unreadMentionCount,
            chat.unreadReactionCount,
            chat.unreadPollVoteCount,
        ),
        ScheduledMessagesLabel.metaSuffix(meta.hasScheduledMessages),
        ProtectedContentLabel.metaSuffix(canBeSaved = !meta.hasProtectedContent),
        ViewAsTopicsLabel.metaSuffix(meta.viewAsTopics),
        TranslatableChatLabel.metaSuffix(meta.isTranslatable),
        AutomaticTranslationLabel.metaSuffix(meta.hasAutomaticTranslation),
        WelcomeMessagesLabel.metaSuffix(meta.hasWelcomeMessages),
        WelcomeMessagesLabel.countMetaSuffix(meta.welcomeMessageCount),
        DefaultSilentLabel.metaSuffix(meta.defaultDisableNotification),
        VideoChatLabel.metaSuffix(meta.videoChatState),
        VideoChatLabel.defaultParticipantMetaSuffix(meta.videoChatHasDefaultParticipant),
        PendingJoinRequestsLabel.metaSuffix(meta.pendingJoinRequestCount),
        ChatActionBarLabel.metaSuffix(meta.actionBarState),
        TextCompositionLabel.metaSuffix(meta.hasTextComposition),
        TextCompositionLabel.fixTextMetaSuffix(meta.textCompositionFixText),
        TextCompositionLabel.addEmojisMetaSuffix(meta.textCompositionAddEmojis),
        TextCompositionLabel.translateMetaSuffix(meta.aiTranslateLanguage),
        TextCompositionLabel.styleMetaSuffix(meta.aiStyleName),
        AvailableReactionsLabel.metaSuffix(meta.availableReactionsState),
        MessageSenderLabel.metaSuffix(meta.hasMessageSenderChoice),
        BusinessBotLabel.metaSuffix(meta.hasBusinessBotManageBar),
        BusinessBotLabel.pausedMetaSuffix(meta.businessBotPaused),
        BusinessBotLabel.cannotReplyMetaSuffix(meta.businessBotCannotReply),
        ReplyKeyboardLabel.metaSuffix(meta.hasReplyKeyboard),
    )
}

private fun groupCapabilityLabels(chat: ChatModel): List<String> {
    val meta = chat.secondaryMetadata ?: return emptyList()
    return listOfNotNull(
        MemberCountLabel.metaSuffix(meta.memberCount),
        OnlineMembersLabel.metaSuffix(meta.onlineMemberCount),
        SupergroupCreatedLabel.metaSuffix(meta.supergroupCreatedDate),
        MyRoleLabel.metaSuffix(meta.myRoleState),
        MemberUntilLabel.metaSuffix(meta.myMemberUntilDate),
        AdministratorCountLabel.metaSuffix(meta.administratorCount),
        RestrictedMembersLabel.metaSuffix(meta.restrictedCount),
        BannedMembersLabel.metaSuffix(meta.bannedCount),
        LinkedChatLabel.metaSuffix(meta.hasLinkedChat),
        JoinByRequestLabel.metaSuffix(meta.joinByRequest),
        JoinToSendLabel.metaSuffix(meta.joinToSendMessages),
        LocationGroupLabel.metaSuffix(meta.hasLocation),
        DirectMessagesGroupLabel.metaSuffix(meta.isDirectMessagesGroup),
        BroadcastGroupLabel.metaSuffix(meta.isBroadcastGroup),
        HasDirectMessagesLabel.metaSuffix(meta.hasDirectMessagesGroup),
        HasForumTabsLabel.metaSuffix(meta.hasForumTabs),
        AdministeredDirectMessagesLabel.metaSuffix(meta.isAdministeredDirectMessagesGroup),
        SignedPostsLabel.metaSuffix(meta.signMessages),
        ShowMessageSenderLabel.metaSuffix(meta.showMessageSender),
        HasForumSidebarLabel.metaSuffix(meta.hasForumSidebar),
        SlowModeLabel.metaSuffix(meta.isSlowModeEnabled),
        BoostLevelLabel.metaSuffix(meta.boostLevel),
        MyBoostLabel.metaSuffix(meta.myBoostCount),
        UnrestrictBoostLabel.metaSuffix(meta.unrestrictBoostCount),
        ReadOnlyGroupLabel.metaSuffix(meta.isReadOnlyGroup),
        TextOnlyGroupLabel.metaSuffix(meta.isTextOnlyGroup),
        ReactionsOffLabel.metaSuffix(meta.isReactionsOffGroup),
        LinkPreviewsOffLabel.metaSuffix(meta.isLinkPreviewsOffGroup),
        PinningOffLabel.metaSuffix(meta.isPinningOffGroup),
        InvitesOffLabel.metaSuffix(meta.isInvitesOffGroup),
        OtherMessagesOffLabel.metaSuffix(meta.isOtherMessagesOffGroup),
        PollsOffLabel.metaSuffix(meta.isPollsOffGroup),
        InfoLockedLabel.metaSuffix(meta.isInfoLockedGroup),
        TopicsLockedLabel.metaSuffix(meta.isTopicsLockedGroup),
        TagEditableLabel.metaSuffix(meta.isTagEditableGroup),
        HiddenMembersLabel.metaSuffix(meta.hasHiddenMembers),
        AggressiveAntiSpamLabel.metaSuffix(meta.hasAggressiveAntiSpamEnabled),
        PaidMediaAllowedLabel.metaSuffix(meta.hasPaidMediaAllowed),
        GuardBotLabel.metaSuffix(meta.hasGuardBot),
        PrimaryInviteLinkLabel.metaSuffix(meta.hasPrimaryInviteLink),
        PaidInviteLinkLabel.metaSuffix(meta.hasPaidInviteLink),
        InviteLinkExpiryLabel.metaSuffix(meta.inviteLinkExpirationDate),
        InviteLinkExpiredMembersLabel.metaSuffix(meta.inviteLinkExpiredMemberCount),
        CommunityLabel.metaSuffix(meta.isInCommunity),
        HiddenInCommunityLabel.metaSuffix(meta.isHiddenInCommunity),
        CommunityHistoryLabel.metaSuffix(meta.communityHistoryHidden),
        CommunityAddChatRequestsLabel.metaSuffix(meta.communityAddChatRequestCount),
        UpgradedGroupLabel.metaSuffix(meta.wasUpgradedFromBasicGroup),
        HideMembersLabel.metaSuffix(meta.canHideMembers),
        BasicGroupCreatorLabel.metaSuffix(meta.basicGroupCreatedByYou),
        SetLocationLabel.metaSuffix(meta.canSetLocation),
        StickerSetLabel.metaSuffix(meta.canSetStickerSet),
        CustomEmojiStickerSetLabel.metaSuffix(meta.hasCustomEmojiStickerSet),
        AntiSpamToggleLabel.metaSuffix(meta.canToggleAggressiveAntiSpam),
        StatisticsAccessLabel.metaSuffix(meta.canGetStatistics),
        RevenueStatisticsLabel.metaSuffix(meta.canGetRevenueStatistics),
        StarRevenueStatisticsLabel.metaSuffix(meta.canGetStarRevenueStatistics),
        RevenueWithdrawalLabel.metaSuffix(meta.revenueWithdrawalEnabled),
        RevenueAvailableLabel.metaSuffix(meta.hasAvailableRevenue),
        RevenueBalanceLabel.metaSuffix(meta.hasRevenueBalance),
        RevenueTotalLabel.metaSuffix(meta.hasRevenueTotal),
        PaidReactionEnableLabel.metaSuffix(meta.canEnablePaidReaction),
        PaidMessageEnableLabel.metaSuffix(meta.canEnablePaidMessages),
        HistoryVisibilityLabel.metaSuffix(meta.historyVisibleToNewMembers),
        GroupStickerSetLabel.metaSuffix(meta.hasGroupStickerSet),
        MemberListUnavailableLabel.metaSuffix(meta.memberListUnavailable),
    )
}

private fun profileAttributeLabels(chat: ChatModel): List<String> {
    val meta = chat.secondaryMetadata ?: return emptyList()
    return listOfNotNull(
        PublicUsernameLabel.metaSuffix(meta.publicUsername),
        PublicUsernameLabel.collectibleMetaSuffix(meta.hasCollectibleUsername),
        PublicUsernameLabel.disabledMetaSuffix(meta.hasDisabledUsername),
        SecondaryUsernameLabel.metaSuffix(meta.hasSecondaryUsername),
        BotVerificationIconLabel.metaSuffix(meta.hasBotVerificationIcon),
        UserLanguageLabel.metaSuffix(meta.userLanguageCode),
        VerifiedLabel.metaSuffix(meta.isVerified),
        BotLabel.metaSuffix(meta.isBot),
        BotGroupReadLabel.metaSuffix(meta.botReadsAllGroupMessages),
        BotGroupJoinLabel.metaSuffix(meta.botCanJoinGroups),
        BotLocationLabel.metaSuffix(meta.botNeedsLocation),
        BotBusinessConnectLabel.metaSuffix(meta.botConnectsToBusiness),
        BotManageBotsLabel.metaSuffix(meta.botCanManageBots),
        BotTopicsLabel.metaSuffix(meta.botHasTopics),
        BotTopicCreationLabel.metaSuffix(meta.botAllowsTopicCreation),
        BotGuardLabel.metaSuffix(meta.botIsGuard),
        BotGuestQueriesLabel.metaSuffix(meta.botSupportsGuestQueries),
        BotMenuCapableLabel.metaSuffix(meta.botCanJoinAttachmentMenu),
        BotTopicSidebarLabel.metaSuffix(meta.botHasTopicSidebar),
        BotActiveUsersLabel.metaSuffix(meta.botActiveUserCount),
        BotInlinePlaceholderLabel.metaSuffix(meta.botInlinePlaceholder),
        BotPrivacyPolicyLabel.metaSuffix(meta.botPrivacyPolicyUrl),
        BotManagerLabel.metaSuffix(meta.botHasManager),
        BotMediaPreviewsLabel.metaSuffix(meta.botHasMediaPreviews),
        BotEmojiStatusLabel.metaSuffix(meta.botCanManageEmojiStatus),
        BotMenuButtonLabel.metaSuffix(meta.botHasMenuButton),
        BotAffiliateProgramLabel.metaSuffix(meta.botHasAffiliateProgram),
        BotCanVerifyLabel.metaSuffix(meta.botCanVerifyAccounts),
        BotVerifyDescriptionLabel.metaSuffix(meta.botCanSetVerificationDescription),
        BotGroupAdminRightsLabel.metaSuffix(meta.botGroupAdminRights),
        BotChannelAdminRightsLabel.metaSuffix(meta.botChannelAdminRights),
        BotEditableLabel.metaSuffix(meta.botCanEdit),
        BotShortDescriptionLabel.metaSuffix(meta.botShortDescription),
        BotCommandCountLabel.metaSuffix(meta.botCommandCount),
        BotDescriptionLabel.metaSuffix(meta.botDescription),
        BotDescriptionPhotoLabel.metaSuffix(meta.botHasDescriptionPhoto),
        BotDescriptionAnimationLabel.metaSuffix(meta.botHasDescriptionAnimation),
        BotRevenueStatisticsLabel.metaSuffix(meta.botRevenueStatistics),
        BotWebAppColorsLabel.metaSuffix(meta.botHasWebAppColors),
        BotVerificationLabel.metaSuffix(meta.botVerified),
        BotVerificationDescriptionLabel.metaSuffix(meta.botVerificationDescription),
        SupportAccountLabel.metaSuffix(meta.isSupport),
        MutualContactLabel.metaSuffix(meta.isMutualContact),
        ContactLabel.metaSuffix(meta.isContact, meta.isMutualContact),
        CloseFriendLabel.metaSuffix(meta.isCloseFriend),
        AttachmentMenuLabel.metaSuffix(meta.addedToAttachmentMenu),
        ActiveStoryLabel.metaSuffix(meta.activeStoryState),
        PinnedStoriesLabel.metaSuffix(meta.hasPinnedStories),
        ProfileStoriesLabel.metaSuffix(meta.hasPostedToProfileStories),
        GroupsInCommonLabel.metaSuffix(meta.groupInCommonCount),
        GiftCountLabel.metaSuffix(meta.giftCount),
        GiftAcceptedLabel.metaSuffix(meta.canSendGift),
        GiftButtonLabel.metaSuffix(meta.showsGiftButton), AcceptedGiftTypesLabel.metaSuffix(meta.acceptedGiftTypeMask),
        GiftColorsLabel.metaSuffix(meta.hasGiftColors),
        EmojiStatusLabel.metaSuffix(meta.hasEmojiStatus), EmojiStatusExpiryLabel.metaSuffix(meta.emojiStatusExpirationDate),
        EmojiBackgroundLabel.metaSuffix(meta.hasEmojiBackground),
        ProfileAccentColorLabel.metaSuffix(meta.hasProfileAccentColor),
        PartnerSetBackgroundLabel.metaSuffix(meta.setChatBackground),
        PersonalChatLabel.metaSuffix(meta.hasPersonalChat),
        SharedThemeLabel.metaSuffix(meta.hasSharedTheme),
        UnofficialAppLabel.metaSuffix(meta.usesUnofficialApp),
        SponsoredMessagesLabel.metaSuffix(meta.canHaveSponsoredMessages),
        SponsoredMessagesEnabledLabel.metaSuffix(meta.sponsoredMessagesEnabled),
        UserRatingLabel.metaSuffix(
            meta.userRatingLevel,
            meta.ratingAtMaximumLevel,
            meta.pendingRatingLevel,
            meta.pendingRatingDate,
            meta.ratingProgressPercent,
        ),
        BirthdateLabel.metaSuffix(meta.birthdateCode), UserNoteLabel.metaSuffix(meta.hasUserNote),
        MainProfileTabLabel.metaSuffix(meta.mainProfileTabState),
    )
}

private fun privacyAndPhotoLabels(chat: ChatModel): List<String> {
    val meta = chat.secondaryMetadata ?: return emptyList()
    return buildList {
        addAll(
            listOfNotNull(
                RestrictedVoiceNotesLabel.metaSuffix(meta.voiceNotesRestricted),
                PrivateForwardsLabel.metaSuffix(meta.privateForwards),
                PrivateCallsLabel.metaSuffix(meta.privateCalls),
                PhonePrivacyExceptionLabel.metaSuffix(meta.phonePrivacyException),
                CannotBeCalledLabel.metaSuffix(meta.cannotBeCalled && !meta.isBot),
                NoVideoCallsLabel.metaSuffix(meta.noVideoCalls && !meta.isBot && !meta.cannotBeCalled),
                ProfileAudioLabel.metaSuffix(meta.hasProfileAudio),
                TonWalletCardLabel.metaSuffix(meta.hasTonWalletCard),
            ),
        )
        addAll(businessPrivacyLabels(meta))
        addAll(
            listOfNotNull(
                PublicPhotoLabel.metaSuffix(meta.hasPublicPhoto),
                PersonalPhotoLabel.metaSuffix(meta.hasPersonalPhoto),
                AnimatedChatPhotoLabel.metaSuffix(meta.hasAnimatedChatPhoto),
                ContactPhotoSetByYouLabel.metaSuffix(meta.photoByYou),
                MentionNotificationsLabel.metaSuffix(meta.mentionAlertsOff),
                PinnedNotificationsLabel.metaSuffix(meta.pinnedAlertsOff),
                MutedStoriesLabel.metaSuffix(meta.storiesMuted),
                PreviewHiddenLabel.metaSuffix(meta.previewHidden),
                StoryPosterHiddenLabel.metaSuffix(meta.storyPosterHidden),
                CustomStorySoundLabel.metaSuffix(meta.hasCustomStorySound),
                CustomSoundLabel.metaSuffix(meta.hasCustomSound),
                MuteDurationLabel.metaSuffix(meta.muteUntilEpochSeconds),
                CannotBeReportedLabel.metaSuffix(meta.cannotBeReported),
            ),
        )
    }
}

private fun businessPrivacyLabels(meta: ChatSecondaryMetadata): List<String> =
    listOfNotNull(
        BusinessInfoLabel.metaSuffix(meta.hasBusinessInfo),
        BusinessStartPageLabel.metaSuffix(meta.hasBusinessStartPage),
        BusinessStartPageLabel.titleMetaSuffix(meta.businessStartPageTitle),
        BusinessStartPageLabel.messageMetaSuffix(meta.businessStartPageMessage),
        BusinessStartPageLabel.stickerMetaSuffix(meta.hasBusinessStartPageSticker),
        BusinessOpeningHoursLabel.metaSuffix(meta.hasBusinessOpeningHours),
        BusinessOpeningHoursLabel.intervalContentDescription(meta.businessOpeningHoursIntervalCount)?.let { " \u00b7 $it" },
        BusinessOpeningHoursLabel.daysContentDescription(meta.businessOpeningHoursDaysCovered)?.let { " \u00b7 $it" },
        BusinessOpeningHoursLabel.weeklyContentDescription(meta.businessOpeningHoursWeeklyQuarterHours)?.let { " \u00b7 $it" },
        BusinessOpeningHoursLabel.timeZoneMetaSuffix(meta.businessOpeningHoursTimeZoneId),
        BusinessLocationLabel.metaSuffix(meta.hasBusinessLocation),
        BusinessLocationLabel.detailMetaSuffix(meta.businessLocationDetailCode),
        BusinessGreetingLabel.metaSuffix(meta.hasBusinessGreetingMessage),
        BusinessGreetingLabel.inactivityMetaSuffix(meta.businessGreetingInactivityDays),
        BusinessGreetingLabel.recipientsContentDescription(meta.businessGreetingRecipientsCode)?.let { " \u00b7 $it" },
        BusinessGreetingLabel.namedChatsContentDescription(meta.businessGreetingNamedChats)?.let { " \u00b7 $it" },
        BusinessAwayMessageLabel.contentDescription(meta.hasBusinessAwayMessage)?.let { " \u00b7 $it" },
        BusinessAwayMessageLabel.offlineOnlyMetaSuffix(meta.businessAwayOfflineOnly),
        BusinessAwayMessageLabel.scheduleContentDescription(meta.businessAwayScheduleCode)?.let { " \u00b7 $it" },
        BusinessAwayMessageLabel.recipientsContentDescription(meta.businessAwayRecipientsCode)?.let { " \u00b7 $it" },
        BusinessAwayMessageLabel.namedChatsContentDescription(meta.businessAwayNamedChats)?.let { " \u00b7 $it" },
        BusinessAwayMessageLabel.customWindowContentDescription(meta.businessAwayCustomWindowDays)?.let { " \u00b7 $it" },
    )
