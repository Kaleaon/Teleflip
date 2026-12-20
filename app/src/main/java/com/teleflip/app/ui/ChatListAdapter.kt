package com.teleflip.app.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilityActionListener
import com.teleflip.app.accessibility.AccessibilityActionManager
import com.teleflip.app.model.ActiveStoryLabel
import com.teleflip.app.model.AdministeredDirectMessagesLabel
import com.teleflip.app.model.AdministratorCountLabel
import com.teleflip.app.model.AggressiveAntiSpamLabel
import com.teleflip.app.model.AntiSpamToggleLabel
import com.teleflip.app.model.AttachmentMenuLabel
import com.teleflip.app.model.AutomaticTranslationLabel
import com.teleflip.app.model.AvailableReactionsLabel
import com.teleflip.app.model.BannedMembersLabel
import com.teleflip.app.model.BasicGroupStateLabel
import com.teleflip.app.model.BlockedChatLabel
import com.teleflip.app.model.BoostLevelLabel
import com.teleflip.app.model.BotLabel
import com.teleflip.app.model.BotVerificationLabel
import com.teleflip.app.model.BroadcastGroupLabel
import com.teleflip.app.model.BusinessBotLabel
import com.teleflip.app.model.BusinessInfoLabel
import com.teleflip.app.model.CannotBeCalledLabel
import com.teleflip.app.model.CannotBeReportedLabel
import com.teleflip.app.model.ChatActionBarLabel
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatUnreadCountsLabel
import com.teleflip.app.model.CloseFriendLabel
import com.teleflip.app.model.CommunityLabel
import com.teleflip.app.model.ContactLabel
import com.teleflip.app.model.CustomEmojiStickerSetLabel
import com.teleflip.app.model.DefaultSilentLabel
import com.teleflip.app.model.DeletedAccountLabel
import com.teleflip.app.model.DirectMessagesGroupLabel
import com.teleflip.app.model.EmojiBackgroundLabel
import com.teleflip.app.model.EmojiStatusLabel
import com.teleflip.app.model.GiftAcceptedLabel
import com.teleflip.app.model.GiftButtonLabel
import com.teleflip.app.model.GiftColorsLabel
import com.teleflip.app.model.GiftCountLabel
import com.teleflip.app.model.GroupsInCommonLabel
import com.teleflip.app.model.GuardBotLabel
import com.teleflip.app.model.HasDirectMessagesLabel
import com.teleflip.app.model.HasForumSidebarLabel
import com.teleflip.app.model.HasForumTabsLabel
import com.teleflip.app.model.HiddenMembersLabel
import com.teleflip.app.model.HideMembersLabel
import com.teleflip.app.model.InfoLockedLabel
import com.teleflip.app.model.InvitesOffLabel
import com.teleflip.app.model.JoinByRequestLabel
import com.teleflip.app.model.JoinToSendLabel
import com.teleflip.app.model.LinkPreviewsOffLabel
import com.teleflip.app.model.LinkedChatLabel
import com.teleflip.app.model.LocationGroupLabel
import com.teleflip.app.model.MainProfileTabLabel
import com.teleflip.app.model.MemberCountLabel
import com.teleflip.app.model.MemberListUnavailableLabel
import com.teleflip.app.model.MentionNotificationsLabel
import com.teleflip.app.model.MessageSenderLabel
import com.teleflip.app.model.MutedStoriesLabel
import com.teleflip.app.model.MutualContactLabel
import com.teleflip.app.model.MyBoostLabel
import com.teleflip.app.model.MyRoleLabel
import com.teleflip.app.model.NoVideoCallsLabel
import com.teleflip.app.model.OnlineMembersLabel
import com.teleflip.app.model.OtherMessagesOffLabel
import com.teleflip.app.model.PaidMediaAllowedLabel
import com.teleflip.app.model.PaidMessagesLabel
import com.teleflip.app.model.PaidReactionEnableLabel
import com.teleflip.app.model.PartnerSetBackgroundLabel
import com.teleflip.app.model.PendingJoinRequestsLabel
import com.teleflip.app.model.PersonalChatLabel
import com.teleflip.app.model.PersonalPhotoLabel
import com.teleflip.app.model.PhonePrivacyExceptionLabel
import com.teleflip.app.model.PinnedNotificationsLabel
import com.teleflip.app.model.PinnedStoriesLabel
import com.teleflip.app.model.PinningOffLabel
import com.teleflip.app.model.PollsOffLabel
import com.teleflip.app.model.PrivateCallsLabel
import com.teleflip.app.model.PrivateForwardsLabel
import com.teleflip.app.model.ProfileAccentColorLabel
import com.teleflip.app.model.ProfileAudioLabel
import com.teleflip.app.model.ProfileStoriesLabel
import com.teleflip.app.model.ProtectedContentLabel
import com.teleflip.app.model.PublicPhotoLabel
import com.teleflip.app.model.PublicUsernameLabel
import com.teleflip.app.model.ReactionsOffLabel
import com.teleflip.app.model.ReadOnlyGroupLabel
import com.teleflip.app.model.ReplyKeyboardLabel
import com.teleflip.app.model.RestrictedChatLabel
import com.teleflip.app.model.RestrictedMembersLabel
import com.teleflip.app.model.RestrictedVoiceNotesLabel
import com.teleflip.app.model.RestrictsNewChatsLabel
import com.teleflip.app.model.RevenueStatisticsLabel
import com.teleflip.app.model.ScheduledMessagesLabel
import com.teleflip.app.model.SecretChatStateLabel
import com.teleflip.app.model.SetLocationLabel
import com.teleflip.app.model.SharedThemeLabel
import com.teleflip.app.model.ShowMessageSenderLabel
import com.teleflip.app.model.SignedPostsLabel
import com.teleflip.app.model.SlowModeLabel
import com.teleflip.app.model.SponsoredMessagesEnabledLabel
import com.teleflip.app.model.SponsoredMessagesLabel
import com.teleflip.app.model.StarRevenueStatisticsLabel
import com.teleflip.app.model.StatisticsAccessLabel
import com.teleflip.app.model.StickerSetLabel
import com.teleflip.app.model.SupergroupCreatedLabel
import com.teleflip.app.model.SupportAccountLabel
import com.teleflip.app.model.TagEditableLabel
import com.teleflip.app.model.TextCompositionLabel
import com.teleflip.app.model.TextOnlyGroupLabel
import com.teleflip.app.model.TonWalletCardLabel
import com.teleflip.app.model.TopicsLockedLabel
import com.teleflip.app.model.TranslatableChatLabel
import com.teleflip.app.model.UnofficialAppLabel
import com.teleflip.app.model.UnrestrictBoostLabel
import com.teleflip.app.model.UpgradedGroupLabel
import com.teleflip.app.model.UserAccessLabel
import com.teleflip.app.model.UserLanguageLabel
import com.teleflip.app.model.UserRatingLabel
import com.teleflip.app.model.VerificationWarningLabel
import com.teleflip.app.model.VerifiedLabel
import com.teleflip.app.model.VideoChatLabel
import com.teleflip.app.model.ViewAsTopicsLabel
import com.teleflip.app.model.WelcomeMessagesLabel

class ChatListAdapter(
    private val onChatFocused: ((ChatModel) -> Unit)? = null,
    private val onChatAction: ((actionId: Int, chat: ChatModel) -> Boolean)? = null,
    private val onChatSelected: (ChatModel) -> Unit = {},
) : RecyclerView.Adapter<ChatListAdapter.ChatViewHolder>() {
    private val differ = BoundedListDiffer(this, ChatDiffCallback())

    private val chatAccessibilityActionListener =
        AccessibilityActionListener<ChatModel> { actionId, item ->
            if (actionId == R.id.action_chat_open) {
                onChatSelected(item)
                true
            } else {
                onChatAction?.invoke(actionId, item) ?: false
            }
        }

    val currentList: List<ChatModel>
        get() = differ.currentList

    override fun getItemCount(): Int = currentList.size

    private fun getItem(position: Int): ChatModel = currentList[position]

    private val focusRestorer = RecyclerViewFocusRestorer()

    override fun onAttachedToRecyclerView(recyclerView: RecyclerView) {
        super.onAttachedToRecyclerView(recyclerView)
        focusRestorer.onAttachedToRecyclerView(recyclerView)
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        super.onDetachedFromRecyclerView(recyclerView)
        focusRestorer.onDetachedFromRecyclerView(recyclerView)
    }

    fun submitList(newItems: List<ChatModel>?) {
        submitList(newItems, null)
    }

    fun submitList(
        newItems: List<ChatModel>?,
        commitCallback: Runnable?,
    ) {
        val rv = focusRestorer.attachedRecyclerView
        var focusedChatId: Long? = null
        var oldPos = -1

        if (rv != null && rv.hasFocus()) {
            val focusedChild = rv.focusedChild
            if (focusedChild != null) {
                oldPos = rv.getChildAdapterPosition(focusedChild)
                if (oldPos in 0 until currentList.size) {
                    focusedChatId = getItem(oldPos)?.id
                }
            }
        }

        differ.submitList(
            newItems,
            Runnable {
                if (rv != null && focusedChatId != null) {
                    val list = currentList
                    var targetPos = list.indexOfFirst { it.id == focusedChatId }
                    if (targetPos == -1 && list.isNotEmpty() && oldPos != -1) {
                        targetPos = oldPos.coerceIn(0, list.size - 1)
                    }

                    if (targetPos != -1 && list.isNotEmpty()) {
                        focusRestorer.restoreFocusTo(rv, targetPos)
                    }
                }
                commitCallback?.run()
            },
        )
    }

    fun getItemAt(position: Int): ChatModel? {
        return if (position in 0 until currentList.size) getItem(position) else null
    }

    fun getPositionForChatId(chatId: Long): Int {
        return currentList.indexOfFirst { it.id == chatId }
    }

    override fun onCreateViewHolder(
        parent: ViewGroup,
        viewType: Int,
    ): ChatViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.view_chat_item, parent, false)
        return ChatViewHolder(view)
    }

    override fun onBindViewHolder(
        holder: ChatViewHolder,
        position: Int,
    ) {
        holder.bind(getItem(position), position)
    }

    override fun onViewRecycled(holder: ChatViewHolder) {
        super.onViewRecycled(holder)
        holder.clearImage()
        AccessibilityActionManager.clearActions(holder.itemView)
    }

    inner class ChatViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvShortcut: TextView = itemView.findViewById(R.id.tv_shortcut_num)
        private val ivAvatar: ImageView = itemView.findViewById(R.id.iv_avatar)
        private val tvAvatar: TextView = itemView.findViewById(R.id.tv_avatar)
        private val tvTitle: TextView = itemView.findViewById(R.id.tv_chat_title)
        private val tvStarBadge: TextView = itemView.findViewById(R.id.tv_star_badge)
        private val tvMuteBadge: TextView? = itemView.findViewById(R.id.tv_mute_badge)
        private val tvPinBadge: TextView? = itemView.findViewById(R.id.tv_pin_badge)
        private val tvTime: TextView = itemView.findViewById(R.id.tv_chat_time)
        private val tvLastMsg: TextView = itemView.findViewById(R.id.tv_last_message)
        private val tvUnread: TextView = itemView.findViewById(R.id.tv_unread_count)

        fun bind(
            chat: ChatModel,
            position: Int,
        ) {
            val context = itemView.context
            ivAvatar.contentDescription = ContentDescriptionFormatter.getAvatarDescription(context, chat.title)

            // Keypad shortcut 1-9
            if (position < 9) {
                tvShortcut.visibility = View.VISIBLE
                tvShortcut.text = (position + 1).toString()
            } else {
                tvShortcut.visibility = View.INVISIBLE
            }

            // Render photo avatar or fallback to colored letter initials
            ivAvatar.loadCircularAvatarOrFallback(chat.avatarPath, chat.avatarLetters, tvAvatar)

            val titlePrefix =
                buildString {
                    if (chat.isSecretChat) append("🔒 ")
                    if (chat.isForum) append("🧵 ")
                }
            tvTitle.text = "$titlePrefix${chat.title}"
            tvStarBadge.visibility = if (chat.isPremium) View.VISIBLE else View.GONE
            tvMuteBadge?.visibility = if (chat.isMuted) View.VISIBLE else View.GONE

            val showPinOrFolder = chat.isPinned || chat.folderName.isNotBlank() || chat.isArchived
            tvPinBadge?.visibility = if (showPinOrFolder) View.VISIBLE else View.GONE
            tvPinBadge?.text =
                when {
                    chat.isPinned -> "📌"
                    chat.isArchived -> "📦"
                    chat.folderName.isNotBlank() -> "📁"
                    else -> ""
                }

            bindMeta(chat)

            when {
                chat.activeChatAction.isNotBlank() -> {
                    tvLastMsg.text = chat.activeChatAction
                    tvLastMsg.setTextColor(ThemeApplier.resolveColor(context, R.attr.tfTextAccent))
                }
                chat.draftText.isNotBlank() -> {
                    tvLastMsg.text = "Draft: ${chat.draftText}"
                    tvLastMsg.setTextColor(ThemeApplier.resolveColor(context, R.attr.tfFocusGold))
                }
                else -> {
                    tvLastMsg.text = chat.lastMessage
                    tvLastMsg.setTextColor(ThemeApplier.resolveColor(context, R.attr.tfTextSecondary))
                }
            }

            val hasUnreadBadge =
                chat.unreadCount > 0 ||
                    chat.isMarkedUnread ||
                    ChatUnreadCountsLabel.hasAny(
                        chat.unreadMentionCount,
                        chat.unreadReactionCount,
                        chat.unreadPollVoteCount,
                    )
            if (hasUnreadBadge) {
                tvUnread.visibility = View.VISIBLE
                tvUnread.text = if (chat.unreadCount > 0) chat.unreadCount.toString() else "•"
            } else {
                tvUnread.visibility = View.GONE
            }
            tvUnread.contentDescription =
                ChatUnreadCountsLabel.contentDescription(
                    chat.unreadMentionCount,
                    chat.unreadReactionCount,
                    chat.unreadPollVoteCount,
                )

            itemView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    onChatFocused?.invoke(chat)
                }
            }

            itemView.setOnClickListener {
                onChatSelected(chat)
            }

            AccessibilityActionManager.bindActions(itemView, chat, chatAccessibilityActionListener)
        }

        private fun bindMeta(chat: ChatModel) {
            val metaSuffix = metaSuffix(chat)
            tvTime.text =
                if (chat.time.isBlank()) {
                    metaSuffix.removePrefix(" · ")
                } else {
                    chat.time + metaSuffix
                }
            tvTime.contentDescription = metaContentDescription(chat)
        }

        private fun profileContentDescription(chat: ChatModel): String? =
            listOfNotNull(
                PublicUsernameLabel.contentDescription(chat.publicUsername),
                UserLanguageLabel.contentDescription(chat.userLanguageCode),
                ActiveStoryLabel.contentDescription(chat.activeStoryState),
                HiddenMembersLabel.contentDescription(chat.hasHiddenMembers),
                AggressiveAntiSpamLabel.contentDescription(chat.hasAggressiveAntiSpamEnabled),
                UnofficialAppLabel.contentDescription(chat.usesUnofficialApp),
                GroupsInCommonLabel.contentDescription(chat.groupInCommonCount),
                PinnedStoriesLabel.contentDescription(chat.hasPinnedStories),
                GiftCountLabel.contentDescription(chat.giftCount),
                MyBoostLabel.contentDescription(chat.myBoostCount),
                ProfileStoriesLabel.contentDescription(chat.hasPostedToProfileStories),
                UnrestrictBoostLabel.contentDescription(chat.unrestrictBoostCount),
                RestrictedMembersLabel.contentDescription(chat.restrictedCount),
                BannedMembersLabel.contentDescription(chat.bannedCount),
                AdministratorCountLabel.contentDescription(chat.administratorCount),
                GiftAcceptedLabel.contentDescription(chat.canSendGift),
                SponsoredMessagesLabel.contentDescription(chat.canHaveSponsoredMessages),
                PaidMediaAllowedLabel.contentDescription(chat.hasPaidMediaAllowed),
                GuardBotLabel.contentDescription(chat.hasGuardBot),
                CommunityLabel.contentDescription(chat.isInCommunity),
                UpgradedGroupLabel.contentDescription(chat.wasUpgradedFromBasicGroup),
                HideMembersLabel.contentDescription(chat.canHideMembers),
                SetLocationLabel.contentDescription(chat.canSetLocation),
                StickerSetLabel.contentDescription(chat.canSetStickerSet),
                AntiSpamToggleLabel.contentDescription(chat.canToggleAggressiveAntiSpam),
                StatisticsAccessLabel.contentDescription(chat.canGetStatistics),
                RevenueStatisticsLabel.contentDescription(chat.canGetRevenueStatistics),
                StarRevenueStatisticsLabel.contentDescription(chat.canGetStarRevenueStatistics),
                PaidReactionEnableLabel.contentDescription(chat.canEnablePaidReaction),
                PartnerSetBackgroundLabel.contentDescription(chat.setChatBackground),
                PersonalChatLabel.contentDescription(chat.hasPersonalChat),
                SharedThemeLabel.contentDescription(chat.hasSharedTheme),
                BotVerificationLabel.contentDescription(chat.botVerified),
                SponsoredMessagesEnabledLabel.contentDescription(chat.sponsoredMessagesEnabled),
                RestrictedVoiceNotesLabel.contentDescription(chat.voiceNotesRestricted),
                PrivateForwardsLabel.contentDescription(chat.privateForwards),
                PrivateCallsLabel.contentDescription(chat.privateCalls),
                PhonePrivacyExceptionLabel.contentDescription(chat.phonePrivacyException),
                CannotBeCalledLabel.contentDescription(chat.cannotBeCalled && !chat.isBot),
                NoVideoCallsLabel.contentDescription(chat.noVideoCalls && !chat.isBot && !chat.cannotBeCalled),
                ProfileAudioLabel.contentDescription(chat.hasProfileAudio),
                TonWalletCardLabel.contentDescription(chat.hasTonWalletCard),
                BusinessInfoLabel.contentDescription(chat.hasBusinessInfo),
                PublicPhotoLabel.contentDescription(chat.hasPublicPhoto),
                PersonalPhotoLabel.contentDescription(chat.hasPersonalPhoto),
                GiftButtonLabel.contentDescription(chat.showsGiftButton),
                UserRatingLabel.contentDescription(chat.userRatingLevel),
                CustomEmojiStickerSetLabel.contentDescription(chat.hasCustomEmojiStickerSet),
                MentionNotificationsLabel.contentDescription(chat.mentionAlertsOff),
                PinnedNotificationsLabel.contentDescription(chat.pinnedAlertsOff),
                MutedStoriesLabel.contentDescription(chat.storiesMuted),
                MemberListUnavailableLabel.contentDescription(chat.memberListUnavailable),
                CannotBeReportedLabel.contentDescription(chat.cannotBeReported),
                MainProfileTabLabel.contentDescription(chat.mainProfileTabState),
            ).joinToString(", ").ifEmpty { null }

        private fun metaSuffix(chat: ChatModel): String = selectVisibleMetaSuffix(chat)

        private fun metaContentDescription(chat: ChatModel): String? =
            listOfNotNull(
                SecretChatStateLabel.contentDescription(chat.secretChatState),
                VerificationWarningLabel.contentDescription(chat.verificationWarningState),
                RestrictedChatLabel.contentDescription(chat.restrictionState),
                PaidMessagesLabel.contentDescription(chat.paidMessageStarCount),
                RestrictsNewChatsLabel.contentDescription(chat.restrictsNewChats),
                UserAccessLabel.contentDescription(chat.isInaccessibleUser),
                DeletedAccountLabel.contentDescription(chat.isDeletedAccount),
                AutomaticTranslationLabel.contentDescription(chat.hasAutomaticTranslation),
                LinkedChatLabel.contentDescription(chat.hasLinkedChat),
                JoinByRequestLabel.contentDescription(chat.joinByRequest),
                JoinToSendLabel.contentDescription(chat.joinToSendMessages),
                LocationGroupLabel.contentDescription(chat.hasLocation),
                DirectMessagesGroupLabel.contentDescription(chat.isDirectMessagesGroup),
                BroadcastGroupLabel.contentDescription(chat.isBroadcastGroup),
                HasDirectMessagesLabel.contentDescription(chat.hasDirectMessagesGroup),
                HasForumTabsLabel.contentDescription(chat.hasForumTabs),
                AdministeredDirectMessagesLabel.contentDescription(chat.isAdministeredDirectMessagesGroup),
                SignedPostsLabel.contentDescription(chat.signMessages),
                ShowMessageSenderLabel.contentDescription(chat.showMessageSender),
                HasForumSidebarLabel.contentDescription(chat.hasForumSidebar),
                SlowModeLabel.contentDescription(chat.isSlowModeEnabled),
                BoostLevelLabel.contentDescription(chat.boostLevel), MemberCountLabel.contentDescription(chat.memberCount),
                BasicGroupStateLabel.contentDescription(chat.basicGroupState),
                SupergroupCreatedLabel.contentDescription(chat.supergroupCreatedDate), MyRoleLabel.contentDescription(chat.myRoleState),
                profileContentDescription(chat),
                CloseFriendLabel.contentDescription(chat.isCloseFriend),
                SupportAccountLabel.contentDescription(chat.isSupport),
                VerifiedLabel.contentDescription(chat.isVerified), BotLabel.contentDescription(chat.isBot),
                MutualContactLabel.contentDescription(chat.isMutualContact),
                ContactLabel.contentDescription(chat.isContact, chat.isMutualContact),
                AttachmentMenuLabel.contentDescription(chat.addedToAttachmentMenu),
                ScheduledMessagesLabel.contentDescription(chat.hasScheduledMessages),
                ProtectedContentLabel.contentDescription(canBeSaved = !chat.hasProtectedContent),
                ViewAsTopicsLabel.contentDescription(chat.viewAsTopics),
                TranslatableChatLabel.contentDescription(chat.isTranslatable),
                WelcomeMessagesLabel.contentDescription(chat.hasWelcomeMessages),
                DefaultSilentLabel.contentDescription(chat.defaultDisableNotification),
                BlockedChatLabel.contentDescription(chat.blockListState),
                VideoChatLabel.contentDescription(chat.videoChatState),
                PendingJoinRequestsLabel.contentDescription(chat.pendingJoinRequestCount),
                EmojiStatusLabel.contentDescription(chat.hasEmojiStatus),
                ReplyKeyboardLabel.contentDescription(
                    chat.hasReplyKeyboard,
                ),
                GiftColorsLabel.contentDescription(
                    chat.hasGiftColors,
                ),
                EmojiBackgroundLabel.contentDescription(chat.hasEmojiBackground),
                ProfileAccentColorLabel.contentDescription(chat.hasProfileAccentColor),
                BusinessBotLabel.contentDescription(
                    chat.hasBusinessBotManageBar,
                ),
                ChatActionBarLabel.contentDescription(
                    chat.actionBarState,
                ),
                TextCompositionLabel.contentDescription(
                    chat.hasTextComposition,
                ),
                AvailableReactionsLabel.contentDescription(
                    chat.availableReactionsState,
                ),
                MessageSenderLabel.contentDescription(
                    chat.hasMessageSenderChoice,
                ),
                OnlineMembersLabel.contentDescription(
                    chat.onlineMemberCount,
                ),
                ReadOnlyGroupLabel.contentDescription(
                    chat.isReadOnlyGroup,
                ),
                TextOnlyGroupLabel.contentDescription(
                    chat.isTextOnlyGroup,
                ),
                ReactionsOffLabel.contentDescription(
                    chat.isReactionsOffGroup,
                ),
                LinkPreviewsOffLabel.contentDescription(
                    chat.isLinkPreviewsOffGroup,
                ),
                PinningOffLabel.contentDescription(
                    chat.isPinningOffGroup,
                ),
                InvitesOffLabel.contentDescription(
                    chat.isInvitesOffGroup,
                ),
                OtherMessagesOffLabel.contentDescription(
                    chat.isOtherMessagesOffGroup,
                ),
                PollsOffLabel.contentDescription(chat.isPollsOffGroup),
                InfoLockedLabel.contentDescription(chat.isInfoLockedGroup),
                TopicsLockedLabel.contentDescription(chat.isTopicsLockedGroup),
                TagEditableLabel.contentDescription(chat.isTagEditableGroup),
            ).joinToString(", ").ifEmpty { null }

        fun clearImage() {
            ivAvatar.clearCoilImage()
        }
    }
}

private const val MAX_VISIBLE_META_SUFFIXES_WITH_TIME = 1
private const val MAX_VISIBLE_META_SUFFIXES_WITHOUT_TIME = 2

private fun selectVisibleMetaSuffix(chat: ChatModel): String {
    val maxSuffixes =
        if (chat.time.isBlank()) {
            MAX_VISIBLE_META_SUFFIXES_WITHOUT_TIME
        } else {
            MAX_VISIBLE_META_SUFFIXES_WITH_TIME
        }
    val selected = ArrayList<String>(maxSuffixes)
    collectVisibleSuffixes(selected, maxSuffixes, warningMetaSuffixes(chat))
    if (selected.size < maxSuffixes) {
        collectVisibleSuffixes(selected, maxSuffixes, actionableMetaSuffixes(chat))
    }
    if (selected.size < maxSuffixes) {
        collectVisibleSuffixes(selected, maxSuffixes, identityAndGroupMetaSuffixes(chat))
    }
    if (selected.size < maxSuffixes) {
        collectVisibleSuffixes(selected, maxSuffixes, secondaryGroupMetaSuffixes(chat))
    }
    if (selected.size < maxSuffixes) {
        collectVisibleSuffixes(selected, maxSuffixes, secondaryProfileMetaSuffixes(chat))
    }
    return selected.joinToString(separator = "")
}

private fun collectVisibleSuffixes(
    destination: MutableList<String>,
    limit: Int,
    candidates: List<String>,
) {
    for (suffix in candidates) {
        if (destination.size >= limit) break
        if (suffix.isNotBlank()) {
            destination += suffix
        }
    }
}

private fun warningMetaSuffixes(chat: ChatModel): List<String> =
    listOfNotNull(
        VerificationWarningLabel.metaSuffix(chat.verificationWarningState),
        RestrictedChatLabel.metaSuffix(chat.restrictionState),
        PaidMessagesLabel.metaSuffix(chat.paidMessageStarCount),
        RestrictsNewChatsLabel.metaSuffix(chat.restrictsNewChats),
        UserAccessLabel.metaSuffix(chat.isInaccessibleUser),
        DeletedAccountLabel.metaSuffix(chat.isDeletedAccount),
        BlockedChatLabel.metaSuffix(chat.blockListState),
        SecretChatStateLabel.metaSuffix(chat.secretChatState),
        BasicGroupStateLabel.metaSuffix(chat.basicGroupState),
    )

private fun actionableMetaSuffixes(chat: ChatModel): List<String> =
    listOfNotNull(
        ChatUnreadCountsLabel.metaSuffix(chat.unreadMentionCount, chat.unreadReactionCount, chat.unreadPollVoteCount),
        VideoChatLabel.metaSuffix(chat.videoChatState),
        PendingJoinRequestsLabel.metaSuffix(chat.pendingJoinRequestCount),
        ScheduledMessagesLabel.metaSuffix(chat.hasScheduledMessages),
    )

private fun identityAndGroupMetaSuffixes(chat: ChatModel): List<String> =
    listOfNotNull(
        PublicUsernameLabel.metaSuffix(chat.publicUsername),
        ActiveStoryLabel.metaSuffix(chat.activeStoryState),
        CloseFriendLabel.metaSuffix(chat.isCloseFriend),
        MutualContactLabel.metaSuffix(chat.isMutualContact),
        ContactLabel.metaSuffix(chat.isContact, chat.isMutualContact),
        VerifiedLabel.metaSuffix(chat.isVerified),
        SupportAccountLabel.metaSuffix(chat.isSupport),
        BotLabel.metaSuffix(chat.isBot),
        MemberCountLabel.metaSuffix(chat.memberCount),
        SupergroupCreatedLabel.metaSuffix(chat.supergroupCreatedDate),
        MyRoleLabel.metaSuffix(chat.myRoleState),
    )

private fun secondaryGroupMetaSuffixes(chat: ChatModel): List<String> =
    listOfNotNull(
        ProtectedContentLabel.metaSuffix(canBeSaved = !chat.hasProtectedContent),
        ViewAsTopicsLabel.metaSuffix(chat.viewAsTopics),
        HasForumTabsLabel.metaSuffix(chat.hasForumTabs),
        HasForumSidebarLabel.metaSuffix(chat.hasForumSidebar),
        SlowModeLabel.metaSuffix(chat.isSlowModeEnabled),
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
        AutomaticTranslationLabel.metaSuffix(chat.hasAutomaticTranslation),
        TranslatableChatLabel.metaSuffix(chat.isTranslatable),
        LinkedChatLabel.metaSuffix(chat.hasLinkedChat),
        JoinByRequestLabel.metaSuffix(chat.joinByRequest),
        JoinToSendLabel.metaSuffix(chat.joinToSendMessages),
        LocationGroupLabel.metaSuffix(chat.hasLocation),
        DirectMessagesGroupLabel.metaSuffix(chat.isDirectMessagesGroup),
        BroadcastGroupLabel.metaSuffix(chat.isBroadcastGroup),
        HasDirectMessagesLabel.metaSuffix(chat.hasDirectMessagesGroup),
        AdministeredDirectMessagesLabel.metaSuffix(chat.isAdministeredDirectMessagesGroup),
        SignedPostsLabel.metaSuffix(chat.signMessages),
        ShowMessageSenderLabel.metaSuffix(chat.showMessageSender),
        BoostLevelLabel.metaSuffix(chat.boostLevel),
        WelcomeMessagesLabel.metaSuffix(chat.hasWelcomeMessages),
        AttachmentMenuLabel.metaSuffix(chat.addedToAttachmentMenu),
        DefaultSilentLabel.metaSuffix(chat.defaultDisableNotification),
        EmojiStatusLabel.metaSuffix(chat.hasEmojiStatus),
        ReplyKeyboardLabel.metaSuffix(chat.hasReplyKeyboard),
        GiftColorsLabel.metaSuffix(chat.hasGiftColors),
        EmojiBackgroundLabel.metaSuffix(chat.hasEmojiBackground),
        ProfileAccentColorLabel.metaSuffix(chat.hasProfileAccentColor),
        BusinessBotLabel.metaSuffix(chat.hasBusinessBotManageBar),
        ChatActionBarLabel.metaSuffix(chat.actionBarState),
        TextCompositionLabel.metaSuffix(chat.hasTextComposition),
        AvailableReactionsLabel.metaSuffix(chat.availableReactionsState),
        MessageSenderLabel.metaSuffix(chat.hasMessageSenderChoice),
        OnlineMembersLabel.metaSuffix(chat.onlineMemberCount),
    )

private fun secondaryProfileMetaSuffixes(chat: ChatModel): List<String> =
    listOfNotNull(
        UserLanguageLabel.metaSuffix(chat.userLanguageCode),
        HiddenMembersLabel.metaSuffix(chat.hasHiddenMembers),
        AggressiveAntiSpamLabel.metaSuffix(chat.hasAggressiveAntiSpamEnabled),
        UnofficialAppLabel.metaSuffix(chat.usesUnofficialApp),
        GroupsInCommonLabel.metaSuffix(chat.groupInCommonCount),
        PinnedStoriesLabel.metaSuffix(chat.hasPinnedStories),
        GiftCountLabel.metaSuffix(chat.giftCount),
        MyBoostLabel.metaSuffix(chat.myBoostCount),
        ProfileStoriesLabel.metaSuffix(chat.hasPostedToProfileStories),
        UnrestrictBoostLabel.metaSuffix(chat.unrestrictBoostCount),
        RestrictedMembersLabel.metaSuffix(chat.restrictedCount),
        BannedMembersLabel.metaSuffix(chat.bannedCount),
        AdministratorCountLabel.metaSuffix(chat.administratorCount),
        GiftAcceptedLabel.metaSuffix(chat.canSendGift),
        SponsoredMessagesLabel.metaSuffix(chat.canHaveSponsoredMessages),
        PaidMediaAllowedLabel.metaSuffix(chat.hasPaidMediaAllowed),
        GuardBotLabel.metaSuffix(chat.hasGuardBot),
        CommunityLabel.metaSuffix(chat.isInCommunity),
        UpgradedGroupLabel.metaSuffix(chat.wasUpgradedFromBasicGroup),
        HideMembersLabel.metaSuffix(chat.canHideMembers),
        SetLocationLabel.metaSuffix(chat.canSetLocation),
        StickerSetLabel.metaSuffix(chat.canSetStickerSet),
        AntiSpamToggleLabel.metaSuffix(chat.canToggleAggressiveAntiSpam),
        StatisticsAccessLabel.metaSuffix(chat.canGetStatistics),
        RevenueStatisticsLabel.metaSuffix(chat.canGetRevenueStatistics),
        StarRevenueStatisticsLabel.metaSuffix(chat.canGetStarRevenueStatistics),
        PaidReactionEnableLabel.metaSuffix(chat.canEnablePaidReaction),
        PartnerSetBackgroundLabel.metaSuffix(chat.setChatBackground),
        PersonalChatLabel.metaSuffix(chat.hasPersonalChat),
        SharedThemeLabel.metaSuffix(chat.hasSharedTheme),
        BotVerificationLabel.metaSuffix(chat.botVerified),
        SponsoredMessagesEnabledLabel.metaSuffix(chat.sponsoredMessagesEnabled),
        RestrictedVoiceNotesLabel.metaSuffix(chat.voiceNotesRestricted),
        PrivateForwardsLabel.metaSuffix(chat.privateForwards),
        PrivateCallsLabel.metaSuffix(chat.privateCalls),
        PhonePrivacyExceptionLabel.metaSuffix(chat.phonePrivacyException),
        CannotBeCalledLabel.metaSuffix(chat.cannotBeCalled && !chat.isBot),
        NoVideoCallsLabel.metaSuffix(chat.noVideoCalls && !chat.isBot && !chat.cannotBeCalled),
        ProfileAudioLabel.metaSuffix(chat.hasProfileAudio),
        TonWalletCardLabel.metaSuffix(chat.hasTonWalletCard),
        BusinessInfoLabel.metaSuffix(chat.hasBusinessInfo),
        PublicPhotoLabel.metaSuffix(chat.hasPublicPhoto),
        PersonalPhotoLabel.metaSuffix(chat.hasPersonalPhoto),
        GiftButtonLabel.metaSuffix(chat.showsGiftButton),
        UserRatingLabel.metaSuffix(chat.userRatingLevel),
        CustomEmojiStickerSetLabel.metaSuffix(chat.hasCustomEmojiStickerSet),
        MentionNotificationsLabel.metaSuffix(chat.mentionAlertsOff),
        PinnedNotificationsLabel.metaSuffix(chat.pinnedAlertsOff),
        MutedStoriesLabel.metaSuffix(chat.storiesMuted),
        MemberListUnavailableLabel.metaSuffix(chat.memberListUnavailable),
        CannotBeReportedLabel.metaSuffix(chat.cannotBeReported),
        MainProfileTabLabel.metaSuffix(chat.mainProfileTabState),
    )
