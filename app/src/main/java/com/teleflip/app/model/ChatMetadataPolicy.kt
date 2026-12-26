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
     * 4. Deleted / Inaccessible account (`BooleanMetadataLabel.DELETED_ACCOUNT` / `BooleanMetadataLabel.USER_ACCESS`)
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
                    BooleanMetadataLabel.DELETED_ACCOUNT.contentDescription(true) ?: UiText.resource(R.string.label_cw_deleted_cd),
                isAlert = false,
            )
        chat.isInaccessibleUser ->
            CriticalWarning(
                suffix = UiText.resource(R.string.label_cw_no_access),
                contentDescription =
                    BooleanMetadataLabel.USER_ACCESS.contentDescription(true) ?: UiText.resource(R.string.label_cw_no_access_cd),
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
        BooleanMetadataLabel.RESTRICTS_NEW_CHATS.metaSuffix(chat.restrictsNewChats),
        BooleanMetadataLabel.USER_ACCESS.metaSuffix(chat.isInaccessibleUser),
        BooleanMetadataLabel.DELETED_ACCOUNT.metaSuffix(chat.isDeletedAccount),
        BlockedChatLabel.metaSuffix(chat.blockListState),
        ChatUnreadCountsLabel.metaSuffix(
            chat.unreadMentionCount,
            chat.unreadReactionCount,
            chat.unreadPollVoteCount,
        ),
        BooleanMetadataLabel.SCHEDULED_MESSAGES.metaSuffix(chat.hasScheduledMessages),
        ProtectedContentLabel.metaSuffix(canBeSaved = !chat.hasProtectedContent),
        BooleanMetadataLabel.VIEW_AS_TOPICS.metaSuffix(chat.viewAsTopics),
        BooleanMetadataLabel.TRANSLATABLE_CHAT.metaSuffix(chat.isTranslatable),
        BooleanMetadataLabel.AUTOMATIC_TRANSLATION.metaSuffix(chat.hasAutomaticTranslation),
        WelcomeMessagesLabel.metaSuffix(chat.hasWelcomeMessages),
        WelcomeMessagesLabel.countMetaSuffix(chat.welcomeMessageCount),
        BooleanMetadataLabel.DEFAULT_SILENT.metaSuffix(chat.defaultDisableNotification),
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
        MessageSenderLabel.metaSuffix(chat.hasMessageSenderChoice, chat.messageSenderName),
        BusinessBotLabel.metaSuffix(chat.hasBusinessBotManageBar),
        BusinessBotLabel.pausedMetaSuffix(chat.businessBotPaused),
        BusinessBotLabel.cannotReplyMetaSuffix(chat.businessBotCannotReply),
        BooleanMetadataLabel.REPLY_KEYBOARD.metaSuffix(chat.hasReplyKeyboard),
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
        BooleanMetadataLabel.LINKED_CHAT.metaSuffix(chat.hasLinkedChat),
        BooleanMetadataLabel.JOIN_BY_REQUEST.metaSuffix(chat.joinByRequest),
        BooleanMetadataLabel.JOIN_TO_SEND.metaSuffix(chat.joinToSendMessages),
        BooleanMetadataLabel.LOCATION_GROUP.metaSuffix(chat.hasLocation),
        BooleanMetadataLabel.DIRECT_MESSAGES_GROUP.metaSuffix(chat.isDirectMessagesGroup),
        BooleanMetadataLabel.BROADCAST_GROUP.metaSuffix(chat.isBroadcastGroup),
        BooleanMetadataLabel.HAS_DIRECT_MESSAGES.metaSuffix(chat.hasDirectMessagesGroup),
        BooleanMetadataLabel.HAS_FORUM_TABS.metaSuffix(chat.hasForumTabs),
        BooleanMetadataLabel.ADMINISTERED_DIRECT_MESSAGES.metaSuffix(chat.isAdministeredDirectMessagesGroup),
        BooleanMetadataLabel.SIGNED_POSTS.metaSuffix(chat.signMessages),
        BooleanMetadataLabel.SHOW_MESSAGE_SENDER.metaSuffix(chat.showMessageSender),
        BooleanMetadataLabel.HAS_FORUM_SIDEBAR.metaSuffix(chat.hasForumSidebar),
        BooleanMetadataLabel.SLOW_MODE.metaSuffix(chat.isSlowModeEnabled),
        BoostLevelLabel.metaSuffix(chat.boostLevel),
        MyBoostLabel.metaSuffix(chat.myBoostCount),
        UnrestrictBoostLabel.metaSuffix(chat.unrestrictBoostCount),
        BooleanMetadataLabel.READ_ONLY_GROUP.metaSuffix(chat.isReadOnlyGroup),
        BooleanMetadataLabel.TEXT_ONLY_GROUP.metaSuffix(chat.isTextOnlyGroup),
        BooleanMetadataLabel.REACTIONS_OFF.metaSuffix(chat.isReactionsOffGroup),
        BooleanMetadataLabel.LINK_PREVIEWS_OFF.metaSuffix(chat.isLinkPreviewsOffGroup),
        BooleanMetadataLabel.PINNING_OFF.metaSuffix(chat.isPinningOffGroup),
        BooleanMetadataLabel.INVITES_OFF.metaSuffix(chat.isInvitesOffGroup),
        BooleanMetadataLabel.OTHER_MESSAGES_OFF.metaSuffix(chat.isOtherMessagesOffGroup),
        BooleanMetadataLabel.POLLS_OFF.metaSuffix(chat.isPollsOffGroup),
        BooleanMetadataLabel.INFO_LOCKED.metaSuffix(chat.isInfoLockedGroup),
        BooleanMetadataLabel.TOPICS_LOCKED.metaSuffix(chat.isTopicsLockedGroup),
        BooleanMetadataLabel.TAG_EDITABLE.metaSuffix(chat.isTagEditableGroup),
        BooleanMetadataLabel.HIDDEN_MEMBERS.metaSuffix(chat.hasHiddenMembers),
        BooleanMetadataLabel.AGGRESSIVE_ANTI_SPAM.metaSuffix(chat.hasAggressiveAntiSpamEnabled),
        BooleanMetadataLabel.PAID_MEDIA_ALLOWED.metaSuffix(chat.hasPaidMediaAllowed),
        BooleanMetadataLabel.GUARD_BOT.metaSuffix(chat.hasGuardBot),
        PrimaryInviteLinkLabel.metaSuffix(chat.hasPrimaryInviteLink),
        PaidInviteLinkLabel.metaSuffix(chat.hasPaidInviteLink),
        InviteLinkExpiryLabel.metaSuffix(chat.inviteLinkExpirationDate),
        InviteLinkExpiredMembersLabel.metaSuffix(chat.inviteLinkExpiredMemberCount),
        BooleanMetadataLabel.COMMUNITY.metaSuffix(chat.isInCommunity),
        BooleanMetadataLabel.HIDDEN_IN_COMMUNITY.metaSuffix(chat.isHiddenInCommunity),
        BooleanMetadataLabel.COMMUNITY_HISTORY.metaSuffix(chat.communityHistoryHidden),
        CommunityAddChatRequestsLabel.metaSuffix(chat.communityAddChatRequestCount),
        BooleanMetadataLabel.UPGRADED_GROUP.metaSuffix(chat.wasUpgradedFromBasicGroup),
        BooleanMetadataLabel.HIDE_MEMBERS.metaSuffix(chat.canHideMembers),
        BasicGroupCreatorLabel.metaSuffix(chat.basicGroupCreatedByYou),
        BooleanMetadataLabel.SET_LOCATION.metaSuffix(chat.canSetLocation),
        BooleanMetadataLabel.STICKER_SET.metaSuffix(chat.canSetStickerSet),
        BooleanMetadataLabel.CUSTOM_EMOJI_STICKER_SET.metaSuffix(chat.hasCustomEmojiStickerSet),
        BooleanMetadataLabel.ANTI_SPAM_TOGGLE.metaSuffix(chat.canToggleAggressiveAntiSpam),
        BooleanMetadataLabel.STATISTICS_ACCESS.metaSuffix(chat.canGetStatistics),
        BooleanMetadataLabel.REVENUE_STATISTICS.metaSuffix(chat.canGetRevenueStatistics),
        BooleanMetadataLabel.STAR_REVENUE_STATISTICS.metaSuffix(chat.canGetStarRevenueStatistics),
        BooleanMetadataLabel.REVENUE_WITHDRAWAL.metaSuffix(chat.revenueWithdrawalEnabled),
        BooleanMetadataLabel.REVENUE_AVAILABLE.metaSuffix(chat.hasAvailableRevenue),
        BooleanMetadataLabel.REVENUE_BALANCE.metaSuffix(chat.hasRevenueBalance),
        BooleanMetadataLabel.REVENUE_TOTAL.metaSuffix(chat.hasRevenueTotal),
        BooleanMetadataLabel.PAID_REACTION_ENABLE.metaSuffix(chat.canEnablePaidReaction),
        BooleanMetadataLabel.PAID_MESSAGE_ENABLE.metaSuffix(chat.canEnablePaidMessages),
        BooleanMetadataLabel.HISTORY_VISIBILITY.metaSuffix(chat.historyVisibleToNewMembers),
        BooleanMetadataLabel.GROUP_STICKER_SET.metaSuffix(chat.hasGroupStickerSet),
        BooleanMetadataLabel.MEMBER_LIST_UNAVAILABLE.metaSuffix(chat.memberListUnavailable),
    )

private fun profileAttributeLabels(chat: ChatModel): List<UiText> =
    listOfNotNull(
        PublicUsernameLabel.metaSuffix(chat.publicUsername),
        PublicUsernameLabel.collectibleMetaSuffix(chat.hasCollectibleUsername),
        PublicUsernameLabel.disabledMetaSuffix(chat.hasDisabledUsername),
        SecondaryUsernameLabel.metaSuffix(chat.hasSecondaryUsername),
        BotVerificationIconLabel.metaSuffix(chat.hasBotVerificationIcon),
        UserLanguageLabel.metaSuffix(chat.userLanguageCode),
        BooleanMetadataLabel.VERIFIED.metaSuffix(chat.isVerified),
        BooleanMetadataLabel.BOT.metaSuffix(chat.isBot),
        BooleanMetadataLabel.BOT_GROUP_READ.metaSuffix(chat.botReadsAllGroupMessages),
        BooleanMetadataLabel.BOT_GROUP_JOIN.metaSuffix(chat.botCanJoinGroups),
        BooleanMetadataLabel.BOT_LOCATION.metaSuffix(chat.botNeedsLocation),
        BooleanMetadataLabel.BOT_BUSINESS_CONNECT.metaSuffix(chat.botConnectsToBusiness),
        BooleanMetadataLabel.BOT_MANAGE_BOTS.metaSuffix(chat.botCanManageBots),
        BooleanMetadataLabel.BOT_TOPICS.metaSuffix(chat.botHasTopics),
        BooleanMetadataLabel.BOT_TOPIC_CREATION.metaSuffix(chat.botAllowsTopicCreation),
        BooleanMetadataLabel.BOT_GUARD.metaSuffix(chat.botIsGuard),
        BooleanMetadataLabel.BOT_GUEST_QUERIES.metaSuffix(chat.botSupportsGuestQueries),
        BooleanMetadataLabel.BOT_MENU_CAPABLE.metaSuffix(chat.botCanJoinAttachmentMenu),
        BooleanMetadataLabel.BOT_TOPIC_SIDEBAR.metaSuffix(chat.botHasTopicSidebar),
        BotActiveUsersLabel.metaSuffix(chat.botActiveUserCount),
        BotInlinePlaceholderLabel.metaSuffix(chat.botInlinePlaceholder),
        BotPrivacyPolicyLabel.metaSuffix(chat.botPrivacyPolicyUrl),
        BooleanMetadataLabel.BOT_MANAGER.metaSuffix(chat.botHasManager),
        BooleanMetadataLabel.BOT_MEDIA_PREVIEWS.metaSuffix(chat.botHasMediaPreviews),
        BooleanMetadataLabel.BOT_EMOJI_STATUS.metaSuffix(chat.botCanManageEmojiStatus),
        BooleanMetadataLabel.BOT_MENU_BUTTON.metaSuffix(chat.botHasMenuButton),
        BooleanMetadataLabel.BOT_AFFILIATE_PROGRAM.metaSuffix(chat.botHasAffiliateProgram),
        BooleanMetadataLabel.BOT_CAN_VERIFY.metaSuffix(chat.botCanVerifyAccounts),
        BooleanMetadataLabel.BOT_VERIFY_DESCRIPTION.metaSuffix(chat.botCanSetVerificationDescription),
        BooleanMetadataLabel.BOT_GROUP_ADMIN_RIGHTS.metaSuffix(chat.botGroupAdminRights),
        BooleanMetadataLabel.BOT_CHANNEL_ADMIN_RIGHTS.metaSuffix(chat.botChannelAdminRights),
        BooleanMetadataLabel.BOT_EDITABLE.metaSuffix(chat.botCanEdit),
        BotShortDescriptionLabel.metaSuffix(chat.botShortDescription),
        BotCommandCountLabel.metaSuffix(chat.botCommandCount),
        BotDescriptionLabel.metaSuffix(chat.botDescription),
        BooleanMetadataLabel.BOT_DESCRIPTION_PHOTO.metaSuffix(chat.botHasDescriptionPhoto),
        BooleanMetadataLabel.BOT_DESCRIPTION_ANIMATION.metaSuffix(chat.botHasDescriptionAnimation),
        BooleanMetadataLabel.BOT_REVENUE_STATISTICS.metaSuffix(chat.botRevenueStatistics),
        BotWebAppColorsLabel.metaSuffix(chat.botHasWebAppColors),
        BooleanMetadataLabel.BOT_VERIFICATION.metaSuffix(chat.botVerified),
        BotVerificationDescriptionLabel.metaSuffix(chat.botVerificationDescription),
        BooleanMetadataLabel.SUPPORT_ACCOUNT.metaSuffix(chat.isSupport),
        BooleanMetadataLabel.MUTUAL_CONTACT.metaSuffix(chat.isMutualContact),
        ContactLabel.metaSuffix(chat.isContact, chat.isMutualContact),
        BooleanMetadataLabel.CLOSE_FRIEND.metaSuffix(chat.isCloseFriend),
        BooleanMetadataLabel.ATTACHMENT_MENU.metaSuffix(chat.addedToAttachmentMenu),
        ActiveStoryLabel.metaSuffix(chat.activeStoryState),
        BooleanMetadataLabel.PINNED_STORIES.metaSuffix(chat.hasPinnedStories),
        BooleanMetadataLabel.PROFILE_STORIES.metaSuffix(chat.hasPostedToProfileStories),
        GroupsInCommonLabel.metaSuffix(chat.groupInCommonCount),
        GiftCountLabel.metaSuffix(chat.giftCount),
        BooleanMetadataLabel.GIFT_ACCEPTED.metaSuffix(chat.canSendGift),
        BooleanMetadataLabel.GIFT_BUTTON.metaSuffix(chat.showsGiftButton),
        AcceptedGiftTypesLabel.metaSuffix(chat.acceptedGiftTypeMask),
        BooleanMetadataLabel.GIFT_COLORS.metaSuffix(chat.hasGiftColors),
        BooleanMetadataLabel.EMOJI_STATUS.metaSuffix(chat.hasEmojiStatus),
        EmojiStatusExpiryLabel.metaSuffix(chat.emojiStatusExpirationDate),
        BooleanMetadataLabel.EMOJI_BACKGROUND.metaSuffix(chat.hasEmojiBackground),
        BooleanMetadataLabel.PROFILE_ACCENT_COLOR.metaSuffix(chat.hasProfileAccentColor),
        BooleanMetadataLabel.PARTNER_SET_BACKGROUND.metaSuffix(chat.setChatBackground),
        BooleanMetadataLabel.PERSONAL_CHAT.metaSuffix(chat.hasPersonalChat),
        BooleanMetadataLabel.SHARED_THEME.metaSuffix(chat.hasSharedTheme),
        BooleanMetadataLabel.UNOFFICIAL_APP.metaSuffix(chat.usesUnofficialApp),
        BooleanMetadataLabel.SPONSORED_MESSAGES.metaSuffix(chat.canHaveSponsoredMessages),
        BooleanMetadataLabel.SPONSORED_MESSAGES_ENABLED.metaSuffix(chat.sponsoredMessagesEnabled),
        UserRatingLabel.metaSuffix(
            chat.userRatingLevel,
            chat.ratingAtMaximumLevel,
            chat.pendingRatingLevel,
            chat.pendingRatingDate,
            chat.ratingProgressPercent,
        ),
        BirthdateLabel.metaSuffix(chat.birthdateCode),
        BooleanMetadataLabel.USER_NOTE.metaSuffix(chat.hasUserNote),
        MainProfileTabLabel.metaSuffix(chat.mainProfileTabState),
    )

private fun privacyAndPhotoLabels(chat: ChatModel): List<UiText> =
    listOfNotNull(
        BooleanMetadataLabel.RESTRICTED_VOICE_NOTES.metaSuffix(chat.voiceNotesRestricted),
        BooleanMetadataLabel.PRIVATE_FORWARDS.metaSuffix(chat.privateForwards),
        BooleanMetadataLabel.PRIVATE_CALLS.metaSuffix(chat.privateCalls),
        BooleanMetadataLabel.PHONE_PRIVACY_EXCEPTION.metaSuffix(chat.phonePrivacyException),
        BooleanMetadataLabel.CANNOT_BE_CALLED.metaSuffix(chat.cannotBeCalled && !chat.isBot),
        BooleanMetadataLabel.NO_VIDEO_CALLS.metaSuffix(chat.noVideoCalls && !chat.isBot && !chat.cannotBeCalled),
        BooleanMetadataLabel.PROFILE_AUDIO.metaSuffix(chat.hasProfileAudio),
        BooleanMetadataLabel.TON_WALLET_CARD.metaSuffix(chat.hasTonWalletCard),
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
        BooleanMetadataLabel.PUBLIC_PHOTO.metaSuffix(chat.hasPublicPhoto),
        BooleanMetadataLabel.PERSONAL_PHOTO.metaSuffix(chat.hasPersonalPhoto),
        BooleanMetadataLabel.ANIMATED_CHAT_PHOTO.metaSuffix(chat.hasAnimatedChatPhoto),
        BooleanMetadataLabel.CONTACT_PHOTO_SET_BY_YOU.metaSuffix(chat.photoByYou),
        MentionNotificationsLabel.metaSuffix(chat.mentionAlertsOff),
        PinnedNotificationsLabel.metaSuffix(chat.pinnedAlertsOff),
        MutedStoriesLabel.metaSuffix(chat.storiesMuted),
        PreviewHiddenLabel.metaSuffix(chat.previewHidden),
        StoryPosterHiddenLabel.metaSuffix(chat.storyPosterHidden),
        CustomStorySoundLabel.metaSuffix(chat.hasCustomStorySound),
        CustomSoundLabel.metaSuffix(chat.hasCustomSound),
        MuteDurationLabel.metaSuffix(chat.muteUntilEpochSeconds),
        BooleanMetadataLabel.CANNOT_BE_REPORTED.metaSuffix(chat.cannotBeReported),
    )
