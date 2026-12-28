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
     * Curated, plain-language highlights (at most three) surfaced in the
     * profile screen header without dumping raw TDLib protocol, presence-only
     * bot asset, or business marker flags above primary actions.
     */
    fun profileHighlights(chat: ChatModel): List<String> = buildProfileHighlights(chat)

    /**
     * Secondary metadata grouped into plain-language sections (`Safety & Status`,
     * `Capabilities`, `Business & Bot`, `Privacy`) for `ChatDetailsDialog`.
     */
    fun groupedDetails(chat: ChatModel): List<ProfileDetailSection> = buildGroupedProfileDetails(chat)

    /**
     * Plain-text representation of [groupedDetails] suitable for clipboard copy.
     */
    fun formatDetailsForCopy(chat: ChatModel): String = formatGroupedDetailsForCopy(chat)

    /**
     * Collects all active TDLib chat, profile, and supergroup metadata labels from the
     * existing `*Label` helpers.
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

private fun safetyAndStatusLabels(chat: ChatModel): List<UiText> {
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
        BooleanMetadataLabel.RESTRICTS_NEW_CHATS.metaSuffix(meta.restrictsNewChats),
        BooleanMetadataLabel.USER_ACCESS.metaSuffix(chat.isInaccessibleUser),
        BooleanMetadataLabel.DELETED_ACCOUNT.metaSuffix(chat.isDeletedAccount),
        BlockedChatLabel.metaSuffix(chat.blockListState),
        ChatUnreadCountsLabel.metaSuffix(
            chat.unreadMentionCount,
            chat.unreadReactionCount,
            chat.unreadPollVoteCount,
        ),
        BooleanMetadataLabel.SCHEDULED_MESSAGES.metaSuffix(meta.hasScheduledMessages),
        ProtectedContentLabel.metaSuffix(canBeSaved = !meta.hasProtectedContent),
        BooleanMetadataLabel.VIEW_AS_TOPICS.metaSuffix(meta.viewAsTopics),
        BooleanMetadataLabel.TRANSLATABLE_CHAT.metaSuffix(meta.isTranslatable),
        BooleanMetadataLabel.AUTOMATIC_TRANSLATION.metaSuffix(meta.hasAutomaticTranslation),
        WelcomeMessagesLabel.metaSuffix(meta.hasWelcomeMessages),
        WelcomeMessagesLabel.countMetaSuffix(meta.welcomeMessageCount),
        BooleanMetadataLabel.DEFAULT_SILENT.metaSuffix(meta.defaultDisableNotification),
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
        MessageSenderLabel.metaSuffix(meta.hasMessageSenderChoice, meta.messageSenderName),
        BusinessBotLabel.metaSuffix(meta.hasBusinessBotManageBar),
        BusinessBotLabel.pausedMetaSuffix(meta.businessBotPaused),
        BusinessBotLabel.cannotReplyMetaSuffix(meta.businessBotCannotReply),
        BooleanMetadataLabel.REPLY_KEYBOARD.metaSuffix(meta.hasReplyKeyboard),
    )
}

private fun groupCapabilityLabels(chat: ChatModel): List<UiText> {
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
        BooleanMetadataLabel.LINKED_CHAT.metaSuffix(meta.hasLinkedChat),
        BooleanMetadataLabel.JOIN_BY_REQUEST.metaSuffix(meta.joinByRequest),
        BooleanMetadataLabel.JOIN_TO_SEND.metaSuffix(meta.joinToSendMessages),
        BooleanMetadataLabel.LOCATION_GROUP.metaSuffix(meta.hasLocation),
        BooleanMetadataLabel.DIRECT_MESSAGES_GROUP.metaSuffix(meta.isDirectMessagesGroup),
        BooleanMetadataLabel.BROADCAST_GROUP.metaSuffix(meta.isBroadcastGroup),
        BooleanMetadataLabel.HAS_DIRECT_MESSAGES.metaSuffix(meta.hasDirectMessagesGroup),
        BooleanMetadataLabel.HAS_FORUM_TABS.metaSuffix(meta.hasForumTabs),
        BooleanMetadataLabel.ADMINISTERED_DIRECT_MESSAGES.metaSuffix(meta.isAdministeredDirectMessagesGroup),
        BooleanMetadataLabel.SIGNED_POSTS.metaSuffix(meta.signMessages),
        BooleanMetadataLabel.SHOW_MESSAGE_SENDER.metaSuffix(meta.showMessageSender),
        BooleanMetadataLabel.HAS_FORUM_SIDEBAR.metaSuffix(meta.hasForumSidebar),
        BooleanMetadataLabel.SLOW_MODE.metaSuffix(meta.isSlowModeEnabled),
        BoostLevelLabel.metaSuffix(meta.boostLevel),
        MyBoostLabel.metaSuffix(meta.myBoostCount),
        UnrestrictBoostLabel.metaSuffix(meta.unrestrictBoostCount),
        BooleanMetadataLabel.READ_ONLY_GROUP.metaSuffix(meta.isReadOnlyGroup),
        BooleanMetadataLabel.TEXT_ONLY_GROUP.metaSuffix(meta.isTextOnlyGroup),
        BooleanMetadataLabel.REACTIONS_OFF.metaSuffix(meta.isReactionsOffGroup),
        BooleanMetadataLabel.LINK_PREVIEWS_OFF.metaSuffix(meta.isLinkPreviewsOffGroup),
        BooleanMetadataLabel.PINNING_OFF.metaSuffix(meta.isPinningOffGroup),
        BooleanMetadataLabel.INVITES_OFF.metaSuffix(meta.isInvitesOffGroup),
        BooleanMetadataLabel.OTHER_MESSAGES_OFF.metaSuffix(meta.isOtherMessagesOffGroup),
        BooleanMetadataLabel.POLLS_OFF.metaSuffix(meta.isPollsOffGroup),
        BooleanMetadataLabel.INFO_LOCKED.metaSuffix(meta.isInfoLockedGroup),
        BooleanMetadataLabel.TOPICS_LOCKED.metaSuffix(meta.isTopicsLockedGroup),
        BooleanMetadataLabel.TAG_EDITABLE.metaSuffix(meta.isTagEditableGroup),
        BooleanMetadataLabel.HIDDEN_MEMBERS.metaSuffix(meta.hasHiddenMembers),
        BooleanMetadataLabel.AGGRESSIVE_ANTI_SPAM.metaSuffix(meta.hasAggressiveAntiSpamEnabled),
        BooleanMetadataLabel.PAID_MEDIA_ALLOWED.metaSuffix(meta.hasPaidMediaAllowed),
        BooleanMetadataLabel.GUARD_BOT.metaSuffix(meta.hasGuardBot),
        PrimaryInviteLinkLabel.metaSuffix(meta.hasPrimaryInviteLink),
        PaidInviteLinkLabel.metaSuffix(meta.hasPaidInviteLink),
        InviteLinkExpiryLabel.metaSuffix(meta.inviteLinkExpirationDate),
        InviteLinkExpiredMembersLabel.metaSuffix(meta.inviteLinkExpiredMemberCount),
        BooleanMetadataLabel.COMMUNITY.metaSuffix(meta.isInCommunity),
        BooleanMetadataLabel.HIDDEN_IN_COMMUNITY.metaSuffix(meta.isHiddenInCommunity),
        BooleanMetadataLabel.COMMUNITY_HISTORY.metaSuffix(meta.communityHistoryHidden),
        CommunityAddChatRequestsLabel.metaSuffix(meta.communityAddChatRequestCount),
        BooleanMetadataLabel.UPGRADED_GROUP.metaSuffix(meta.wasUpgradedFromBasicGroup),
        BooleanMetadataLabel.HIDE_MEMBERS.metaSuffix(meta.canHideMembers),
        BasicGroupCreatorLabel.metaSuffix(meta.basicGroupCreatedByYou),
        BooleanMetadataLabel.SET_LOCATION.metaSuffix(meta.canSetLocation),
        BooleanMetadataLabel.STICKER_SET.metaSuffix(meta.canSetStickerSet),
        BooleanMetadataLabel.CUSTOM_EMOJI_STICKER_SET.metaSuffix(meta.hasCustomEmojiStickerSet),
        BooleanMetadataLabel.ANTI_SPAM_TOGGLE.metaSuffix(meta.canToggleAggressiveAntiSpam),
        BooleanMetadataLabel.STATISTICS_ACCESS.metaSuffix(meta.canGetStatistics),
        BooleanMetadataLabel.REVENUE_STATISTICS.metaSuffix(meta.canGetRevenueStatistics),
        BooleanMetadataLabel.STAR_REVENUE_STATISTICS.metaSuffix(meta.canGetStarRevenueStatistics),
        BooleanMetadataLabel.REVENUE_WITHDRAWAL.metaSuffix(meta.revenueWithdrawalEnabled),
        BooleanMetadataLabel.REVENUE_AVAILABLE.metaSuffix(meta.hasAvailableRevenue),
        BooleanMetadataLabel.REVENUE_BALANCE.metaSuffix(meta.hasRevenueBalance),
        BooleanMetadataLabel.REVENUE_TOTAL.metaSuffix(meta.hasRevenueTotal),
        BooleanMetadataLabel.PAID_REACTION_ENABLE.metaSuffix(meta.canEnablePaidReaction),
        BooleanMetadataLabel.PAID_MESSAGE_ENABLE.metaSuffix(meta.canEnablePaidMessages),
        BooleanMetadataLabel.HISTORY_VISIBILITY.metaSuffix(meta.historyVisibleToNewMembers),
        BooleanMetadataLabel.GROUP_STICKER_SET.metaSuffix(meta.hasGroupStickerSet),
        BooleanMetadataLabel.MEMBER_LIST_UNAVAILABLE.metaSuffix(meta.memberListUnavailable),
    )
}

private fun profileAttributeLabels(chat: ChatModel): List<UiText> {
    val meta = chat.secondaryMetadata ?: return emptyList()
    return listOfNotNull(
        PublicUsernameLabel.metaSuffix(meta.publicUsername),
        PublicUsernameLabel.collectibleMetaSuffix(meta.hasCollectibleUsername),
        PublicUsernameLabel.disabledMetaSuffix(meta.hasDisabledUsername),
        SecondaryUsernameLabel.metaSuffix(meta.hasSecondaryUsername),
        BotVerificationIconLabel.metaSuffix(meta.hasBotVerificationIcon),
        UserLanguageLabel.metaSuffix(meta.userLanguageCode),
        BooleanMetadataLabel.VERIFIED.metaSuffix(meta.isVerified),
        BooleanMetadataLabel.BOT.metaSuffix(meta.isBot),
        BooleanMetadataLabel.BOT_GROUP_READ.metaSuffix(meta.botReadsAllGroupMessages),
        BooleanMetadataLabel.BOT_GROUP_JOIN.metaSuffix(meta.botCanJoinGroups),
        BooleanMetadataLabel.BOT_LOCATION.metaSuffix(meta.botNeedsLocation),
        BooleanMetadataLabel.BOT_BUSINESS_CONNECT.metaSuffix(meta.botConnectsToBusiness),
        BooleanMetadataLabel.BOT_MANAGE_BOTS.metaSuffix(meta.botCanManageBots),
        BooleanMetadataLabel.BOT_TOPICS.metaSuffix(meta.botHasTopics),
        BooleanMetadataLabel.BOT_TOPIC_CREATION.metaSuffix(meta.botAllowsTopicCreation),
        BooleanMetadataLabel.BOT_GUARD.metaSuffix(meta.botIsGuard),
        BooleanMetadataLabel.BOT_GUEST_QUERIES.metaSuffix(meta.botSupportsGuestQueries),
        BooleanMetadataLabel.BOT_MENU_CAPABLE.metaSuffix(meta.botCanJoinAttachmentMenu),
        BooleanMetadataLabel.BOT_TOPIC_SIDEBAR.metaSuffix(meta.botHasTopicSidebar),
        BotActiveUsersLabel.metaSuffix(meta.botActiveUserCount),
        BotInlinePlaceholderLabel.metaSuffix(meta.botInlinePlaceholder),
        BotPrivacyPolicyLabel.metaSuffix(meta.botPrivacyPolicyUrl),
        BooleanMetadataLabel.BOT_MANAGER.metaSuffix(meta.botHasManager),
        BooleanMetadataLabel.BOT_MEDIA_PREVIEWS.metaSuffix(meta.botHasMediaPreviews),
        BooleanMetadataLabel.BOT_EMOJI_STATUS.metaSuffix(meta.botCanManageEmojiStatus),
        BooleanMetadataLabel.BOT_MENU_BUTTON.metaSuffix(meta.botHasMenuButton),
        BooleanMetadataLabel.BOT_AFFILIATE_PROGRAM.metaSuffix(meta.botHasAffiliateProgram),
        BooleanMetadataLabel.BOT_CAN_VERIFY.metaSuffix(meta.botCanVerifyAccounts),
        BooleanMetadataLabel.BOT_VERIFY_DESCRIPTION.metaSuffix(meta.botCanSetVerificationDescription),
        BooleanMetadataLabel.BOT_GROUP_ADMIN_RIGHTS.metaSuffix(meta.botGroupAdminRights),
        BooleanMetadataLabel.BOT_CHANNEL_ADMIN_RIGHTS.metaSuffix(meta.botChannelAdminRights),
        BooleanMetadataLabel.BOT_EDITABLE.metaSuffix(meta.botCanEdit),
        BotShortDescriptionLabel.metaSuffix(meta.botShortDescription),
        BotCommandCountLabel.metaSuffix(meta.botCommandCount),
        BotDescriptionLabel.metaSuffix(meta.botDescription),
        BooleanMetadataLabel.BOT_DESCRIPTION_PHOTO.metaSuffix(meta.botHasDescriptionPhoto),
        BooleanMetadataLabel.BOT_DESCRIPTION_ANIMATION.metaSuffix(meta.botHasDescriptionAnimation),
        BooleanMetadataLabel.BOT_REVENUE_STATISTICS.metaSuffix(meta.botRevenueStatistics),
        BotWebAppColorsLabel.metaSuffix(meta.botHasWebAppColors),
        BooleanMetadataLabel.BOT_VERIFICATION.metaSuffix(meta.botVerified),
        BotVerificationDescriptionLabel.metaSuffix(meta.botVerificationDescription),
        BooleanMetadataLabel.SUPPORT_ACCOUNT.metaSuffix(meta.isSupport),
        BooleanMetadataLabel.MUTUAL_CONTACT.metaSuffix(meta.isMutualContact),
        ContactLabel.metaSuffix(meta.isContact, meta.isMutualContact),
        BooleanMetadataLabel.CLOSE_FRIEND.metaSuffix(meta.isCloseFriend),
        BooleanMetadataLabel.ATTACHMENT_MENU.metaSuffix(meta.addedToAttachmentMenu),
        ActiveStoryLabel.metaSuffix(meta.activeStoryState),
        BooleanMetadataLabel.PINNED_STORIES.metaSuffix(meta.hasPinnedStories),
        BooleanMetadataLabel.PROFILE_STORIES.metaSuffix(meta.hasPostedToProfileStories),
        GroupsInCommonLabel.metaSuffix(meta.groupInCommonCount),
        GiftCountLabel.metaSuffix(meta.giftCount),
        BooleanMetadataLabel.GIFT_ACCEPTED.metaSuffix(meta.canSendGift),
        BooleanMetadataLabel.GIFT_BUTTON.metaSuffix(meta.showsGiftButton),
        AcceptedGiftTypesLabel.metaSuffix(meta.acceptedGiftTypeMask),
        BooleanMetadataLabel.GIFT_COLORS.metaSuffix(meta.hasGiftColors),
        BooleanMetadataLabel.EMOJI_STATUS.metaSuffix(meta.hasEmojiStatus),
        EmojiStatusExpiryLabel.metaSuffix(meta.emojiStatusExpirationDate),
        BooleanMetadataLabel.EMOJI_BACKGROUND.metaSuffix(meta.hasEmojiBackground),
        BooleanMetadataLabel.PROFILE_ACCENT_COLOR.metaSuffix(meta.hasProfileAccentColor),
        BooleanMetadataLabel.PARTNER_SET_BACKGROUND.metaSuffix(meta.setChatBackground),
        BooleanMetadataLabel.PERSONAL_CHAT.metaSuffix(meta.hasPersonalChat),
        BooleanMetadataLabel.SHARED_THEME.metaSuffix(meta.hasSharedTheme),
        BooleanMetadataLabel.UNOFFICIAL_APP.metaSuffix(meta.usesUnofficialApp),
        BooleanMetadataLabel.SPONSORED_MESSAGES.metaSuffix(meta.canHaveSponsoredMessages),
        BooleanMetadataLabel.SPONSORED_MESSAGES_ENABLED.metaSuffix(meta.sponsoredMessagesEnabled),
        UserRatingLabel.metaSuffix(
            meta.userRatingLevel,
            meta.ratingAtMaximumLevel,
            meta.pendingRatingLevel,
            meta.pendingRatingDate,
            meta.ratingProgressPercent,
        ),
        BirthdateLabel.metaSuffix(meta.birthdateCode),
        BooleanMetadataLabel.USER_NOTE.metaSuffix(meta.hasUserNote),
        MainProfileTabLabel.metaSuffix(meta.mainProfileTabState),
    )
}

private fun privacyAndPhotoLabels(chat: ChatModel): List<UiText> {
    val meta = chat.secondaryMetadata ?: return emptyList()
    return buildList {
        addAll(
            listOfNotNull(
                BooleanMetadataLabel.RESTRICTED_VOICE_NOTES.metaSuffix(meta.voiceNotesRestricted),
                BooleanMetadataLabel.PRIVATE_FORWARDS.metaSuffix(meta.privateForwards),
                BooleanMetadataLabel.PRIVATE_CALLS.metaSuffix(meta.privateCalls),
                BooleanMetadataLabel.PHONE_PRIVACY_EXCEPTION.metaSuffix(meta.phonePrivacyException),
                BooleanMetadataLabel.CANNOT_BE_CALLED.metaSuffix(meta.cannotBeCalled && !meta.isBot),
                BooleanMetadataLabel.NO_VIDEO_CALLS.metaSuffix(meta.noVideoCalls && !meta.isBot && !meta.cannotBeCalled),
                BooleanMetadataLabel.PROFILE_AUDIO.metaSuffix(meta.hasProfileAudio),
                BooleanMetadataLabel.TON_WALLET_CARD.metaSuffix(meta.hasTonWalletCard),
            ),
        )
        addAll(businessPrivacyLabels(meta))
        addAll(
            listOfNotNull(
                BooleanMetadataLabel.PUBLIC_PHOTO.metaSuffix(meta.hasPublicPhoto),
                BooleanMetadataLabel.PERSONAL_PHOTO.metaSuffix(meta.hasPersonalPhoto),
                BooleanMetadataLabel.ANIMATED_CHAT_PHOTO.metaSuffix(meta.hasAnimatedChatPhoto),
                BooleanMetadataLabel.CONTACT_PHOTO_SET_BY_YOU.metaSuffix(meta.photoByYou),
                MentionNotificationsLabel.metaSuffix(meta.mentionAlertsOff),
                PinnedNotificationsLabel.metaSuffix(meta.pinnedAlertsOff),
                MutedStoriesLabel.metaSuffix(meta.storiesMuted),
                PreviewHiddenLabel.metaSuffix(meta.previewHidden),
                StoryPosterHiddenLabel.metaSuffix(meta.storyPosterHidden),
                CustomStorySoundLabel.metaSuffix(meta.hasCustomStorySound),
                CustomSoundLabel.metaSuffix(meta.hasCustomSound),
                MuteDurationLabel.metaSuffix(meta.muteUntilEpochSeconds),
                BooleanMetadataLabel.CANNOT_BE_REPORTED.metaSuffix(meta.cannotBeReported),
            ),
        )
    }
}

private fun businessPrivacyLabels(meta: ChatSecondaryMetadata): List<UiText> =
    listOfNotNull(
        BusinessInfoLabel.metaSuffix(meta.hasBusinessInfo),
        BusinessStartPageLabel.metaSuffix(meta.hasBusinessStartPage),
        BusinessStartPageLabel.titleMetaSuffix(meta.businessStartPageTitle),
        BusinessStartPageLabel.messageMetaSuffix(meta.businessStartPageMessage),
        BusinessStartPageLabel.stickerMetaSuffix(meta.hasBusinessStartPageSticker),
        BusinessOpeningHoursLabel.metaSuffix(meta.hasBusinessOpeningHours),
        BusinessOpeningHoursLabel.intervalContentDescription(meta.businessOpeningHoursIntervalCount)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
        BusinessOpeningHoursLabel.daysContentDescription(meta.businessOpeningHoursDaysCovered)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
        BusinessOpeningHoursLabel.weeklyContentDescription(meta.businessOpeningHoursWeeklyQuarterHours)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
        BusinessOpeningHoursLabel.timeZoneMetaSuffix(meta.businessOpeningHoursTimeZoneId),
        BusinessLocationLabel.metaSuffix(meta.hasBusinessLocation),
        BusinessLocationLabel.detailMetaSuffix(meta.businessLocationDetailCode),
        BusinessGreetingLabel.metaSuffix(meta.hasBusinessGreetingMessage),
        BusinessGreetingLabel.inactivityMetaSuffix(meta.businessGreetingInactivityDays),
        BusinessGreetingLabel.recipientsContentDescription(meta.businessGreetingRecipientsCode)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
        BusinessGreetingLabel.namedChatsContentDescription(meta.businessGreetingNamedChats)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
        BusinessAwayMessageLabel.contentDescription(meta.hasBusinessAwayMessage)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
        BusinessAwayMessageLabel.offlineOnlyMetaSuffix(meta.businessAwayOfflineOnly),
        BusinessAwayMessageLabel.scheduleContentDescription(meta.businessAwayScheduleCode)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
        BusinessAwayMessageLabel.recipientsContentDescription(meta.businessAwayRecipientsCode)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
        BusinessAwayMessageLabel.namedChatsContentDescription(meta.businessAwayNamedChats)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
        BusinessAwayMessageLabel.customWindowContentDescription(meta.businessAwayCustomWindowDays)
            ?.let { UiText.resource(R.string.label_meta_suffix, it) },
    )
