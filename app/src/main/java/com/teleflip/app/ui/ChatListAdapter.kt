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

    override fun onBindViewHolder(
        holder: ChatViewHolder,
        position: Int,
        payloads: MutableList<Any>,
    ) {
        if (payloads.isEmpty()) {
            super.onBindViewHolder(holder, position, payloads)
            return
        }
        var mask = 0
        var hasKnownPayload = false
        for (payload in payloads) {
            if (payload is Int && (payload and ChatDiffCallback.PAYLOAD_ALL) != 0) {
                mask = mask or payload
                hasKnownPayload = true
            }
        }
        if (!hasKnownPayload) {
            super.onBindViewHolder(holder, position, payloads)
            return
        }
        holder.bindPartial(getItem(position), mask)
    }

    override fun onViewRecycled(holder: ChatViewHolder) {
        super.onViewRecycled(holder)
        holder.clearBoundChat()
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

        private var boundChat: ChatModel? = null

        init {
            itemView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    boundChat?.let { onChatFocused?.invoke(it) }
                }
            }

            itemView.setOnClickListener {
                boundChat?.let { onChatSelected(it) }
            }
        }

        fun bind(
            chat: ChatModel,
            position: Int,
        ) {
            boundChat = chat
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

            tvTitle.text = formatChatTitle(chat)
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
            bindLastMessage(chat)
            bindUnreadBadge(chat)

            AccessibilityActionManager.bindActions(itemView, chat, chatAccessibilityActionListener)
        }

        fun bindPartial(
            chat: ChatModel,
            payloadMask: Int,
        ) {
            boundChat = chat
            if ((payloadMask and ChatDiffCallback.PAYLOAD_TIME) != 0) {
                bindMeta(chat)
            }
            if ((payloadMask and ChatDiffCallback.PAYLOAD_PREVIEW) != 0) {
                bindLastMessage(chat)
            }
            if ((payloadMask and ChatDiffCallback.PAYLOAD_UNREAD) != 0) {
                bindUnreadBadge(chat)
            }
            AccessibilityActionManager.bindActions(itemView, chat, chatAccessibilityActionListener)
        }

        private fun bindLastMessage(chat: ChatModel) {
            val context = itemView.context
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
        }

        private fun bindUnreadBadge(chat: ChatModel) {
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
        }

        private fun bindMeta(chat: ChatModel) {
            val metaSuffix = chatMetaSuffix(chat)
            tvTime.text =
                when {
                    chat.time.isBlank() -> metaSuffix.removePrefix(" · ")
                    metaSuffix.isEmpty() -> chat.time
                    else -> chat.time + metaSuffix
                }
            tvTime.contentDescription = chatMetaContentDescription(chat)
        }

        fun clearBoundChat() {
            boundChat = null
        }

        fun clearImage() {
            ivAvatar.clearCoilImage()
        }
    }
}

private const val MAX_VISIBLE_META_SUFFIXES_WITH_TIME = 1
private const val MAX_VISIBLE_META_SUFFIXES_WITHOUT_TIME = 2

internal fun StringBuilder.appendIfNotNull(value: String?) {
    if (value != null) append(value)
}

internal fun StringBuilder.appendCommaSeparated(value: String?) {
    if (value != null) {
        if (isNotEmpty()) append(", ")
        append(value)
    }
}

internal fun formatChatTitle(chat: ChatModel): String =
    when {
        !chat.isSecretChat && !chat.isForum -> chat.title
        chat.isSecretChat && chat.isForum -> "🔒 🧵 ${chat.title}"
        chat.isSecretChat -> "🔒 ${chat.title}"
        else -> "🧵 ${chat.title}"
    }

private class BoundedSuffixAccumulator(
    private val limit: Int,
) {
    private var count = 0
    private var first: String? = null
    private var second: String? = null

    val isFull: Boolean
        get() = count >= limit

    fun add(suffix: String?) {
        if (count >= limit || suffix.isNullOrBlank()) return
        if (count == 0) {
            first = suffix
        } else {
            second = suffix
        }
        count++
    }

    fun result(): String =
        when (count) {
            0 -> ""
            1 -> first.orEmpty()
            else -> first.orEmpty() + second.orEmpty()
        }
}

internal fun chatMetaSuffix(chat: ChatModel): String {
    val maxSuffixes =
        if (chat.time.isBlank()) {
            MAX_VISIBLE_META_SUFFIXES_WITHOUT_TIME
        } else {
            MAX_VISIBLE_META_SUFFIXES_WITH_TIME
        }
    val acc = BoundedSuffixAccumulator(maxSuffixes)
    collectWarningMetaSuffixes(acc, chat)
    if (!acc.isFull) collectActionableMetaSuffixes(acc, chat)
    if (!acc.isFull) collectIdentityAndGroupMetaSuffixes(acc, chat)
    if (!acc.isFull) collectSecondaryGroupMetaSuffixes(acc, chat)
    if (!acc.isFull) collectSecondaryProfileMetaSuffixes(acc, chat)
    return acc.result()
}

private fun collectWarningMetaSuffixes(
    acc: BoundedSuffixAccumulator,
    chat: ChatModel,
) {
    acc.add(VerificationWarningLabel.metaSuffix(chat.verificationWarningState))
    acc.add(RestrictedChatLabel.metaSuffix(chat.restrictionState))
    acc.add(PaidMessagesLabel.metaSuffix(chat.paidMessageStarCount))
    acc.add(RestrictsNewChatsLabel.metaSuffix(chat.restrictsNewChats))
    acc.add(UserAccessLabel.metaSuffix(chat.isInaccessibleUser))
    acc.add(DeletedAccountLabel.metaSuffix(chat.isDeletedAccount))
    acc.add(BlockedChatLabel.metaSuffix(chat.blockListState))
    acc.add(SecretChatStateLabel.metaSuffix(chat.secretChatState))
    acc.add(BasicGroupStateLabel.metaSuffix(chat.basicGroupState))
}

private fun collectActionableMetaSuffixes(
    acc: BoundedSuffixAccumulator,
    chat: ChatModel,
) {
    acc.add(
        ChatUnreadCountsLabel.metaSuffix(
            chat.unreadMentionCount,
            chat.unreadReactionCount,
            chat.unreadPollVoteCount,
        ),
    )
    acc.add(VideoChatLabel.metaSuffix(chat.videoChatState))
    acc.add(PendingJoinRequestsLabel.metaSuffix(chat.pendingJoinRequestCount))
    acc.add(ScheduledMessagesLabel.metaSuffix(chat.hasScheduledMessages))
}

private fun collectIdentityAndGroupMetaSuffixes(
    acc: BoundedSuffixAccumulator,
    chat: ChatModel,
) {
    acc.add(PublicUsernameLabel.metaSuffix(chat.publicUsername))
    acc.add(ActiveStoryLabel.metaSuffix(chat.activeStoryState))
    acc.add(CloseFriendLabel.metaSuffix(chat.isCloseFriend))
    acc.add(MutualContactLabel.metaSuffix(chat.isMutualContact))
    acc.add(ContactLabel.metaSuffix(chat.isContact, chat.isMutualContact))
    acc.add(VerifiedLabel.metaSuffix(chat.isVerified))
    acc.add(SupportAccountLabel.metaSuffix(chat.isSupport))
    acc.add(BotLabel.metaSuffix(chat.isBot))
    acc.add(MemberCountLabel.metaSuffix(chat.memberCount))
    acc.add(SupergroupCreatedLabel.metaSuffix(chat.supergroupCreatedDate))
    acc.add(MyRoleLabel.metaSuffix(chat.myRoleState))
}

private fun collectSecondaryGroupMetaSuffixes(
    acc: BoundedSuffixAccumulator,
    chat: ChatModel,
) {
    acc.add(ProtectedContentLabel.metaSuffix(canBeSaved = !chat.hasProtectedContent))
    acc.add(ViewAsTopicsLabel.metaSuffix(chat.viewAsTopics))
    acc.add(HasForumTabsLabel.metaSuffix(chat.hasForumTabs))
    acc.add(HasForumSidebarLabel.metaSuffix(chat.hasForumSidebar))
    acc.add(SlowModeLabel.metaSuffix(chat.isSlowModeEnabled))
    acc.add(ReadOnlyGroupLabel.metaSuffix(chat.isReadOnlyGroup))
    acc.add(TextOnlyGroupLabel.metaSuffix(chat.isTextOnlyGroup))
    acc.add(ReactionsOffLabel.metaSuffix(chat.isReactionsOffGroup))
    acc.add(LinkPreviewsOffLabel.metaSuffix(chat.isLinkPreviewsOffGroup))
    acc.add(PinningOffLabel.metaSuffix(chat.isPinningOffGroup))
    acc.add(InvitesOffLabel.metaSuffix(chat.isInvitesOffGroup))
    acc.add(OtherMessagesOffLabel.metaSuffix(chat.isOtherMessagesOffGroup))
    acc.add(PollsOffLabel.metaSuffix(chat.isPollsOffGroup))
    acc.add(InfoLockedLabel.metaSuffix(chat.isInfoLockedGroup))
    acc.add(TopicsLockedLabel.metaSuffix(chat.isTopicsLockedGroup))
    acc.add(TagEditableLabel.metaSuffix(chat.isTagEditableGroup))
    acc.add(AutomaticTranslationLabel.metaSuffix(chat.hasAutomaticTranslation))
    acc.add(TranslatableChatLabel.metaSuffix(chat.isTranslatable))
    acc.add(LinkedChatLabel.metaSuffix(chat.hasLinkedChat))
    acc.add(JoinByRequestLabel.metaSuffix(chat.joinByRequest))
    acc.add(JoinToSendLabel.metaSuffix(chat.joinToSendMessages))
    acc.add(LocationGroupLabel.metaSuffix(chat.hasLocation))
    acc.add(DirectMessagesGroupLabel.metaSuffix(chat.isDirectMessagesGroup))
    acc.add(BroadcastGroupLabel.metaSuffix(chat.isBroadcastGroup))
    acc.add(HasDirectMessagesLabel.metaSuffix(chat.hasDirectMessagesGroup))
    acc.add(AdministeredDirectMessagesLabel.metaSuffix(chat.isAdministeredDirectMessagesGroup))
    acc.add(SignedPostsLabel.metaSuffix(chat.signMessages))
    acc.add(ShowMessageSenderLabel.metaSuffix(chat.showMessageSender))
    acc.add(BoostLevelLabel.metaSuffix(chat.boostLevel))
    acc.add(WelcomeMessagesLabel.metaSuffix(chat.hasWelcomeMessages))
    acc.add(AttachmentMenuLabel.metaSuffix(chat.addedToAttachmentMenu))
    acc.add(DefaultSilentLabel.metaSuffix(chat.defaultDisableNotification))
    acc.add(EmojiStatusLabel.metaSuffix(chat.hasEmojiStatus))
    acc.add(ReplyKeyboardLabel.metaSuffix(chat.hasReplyKeyboard))
    acc.add(GiftColorsLabel.metaSuffix(chat.hasGiftColors))
    acc.add(EmojiBackgroundLabel.metaSuffix(chat.hasEmojiBackground))
    acc.add(ProfileAccentColorLabel.metaSuffix(chat.hasProfileAccentColor))
    acc.add(BusinessBotLabel.metaSuffix(chat.hasBusinessBotManageBar))
    acc.add(ChatActionBarLabel.metaSuffix(chat.actionBarState))
    acc.add(TextCompositionLabel.metaSuffix(chat.hasTextComposition))
    acc.add(AvailableReactionsLabel.metaSuffix(chat.availableReactionsState))
    acc.add(MessageSenderLabel.metaSuffix(chat.hasMessageSenderChoice))
    acc.add(OnlineMembersLabel.metaSuffix(chat.onlineMemberCount))
}

private fun collectSecondaryProfileMetaSuffixes(
    acc: BoundedSuffixAccumulator,
    chat: ChatModel,
) {
    acc.add(UserLanguageLabel.metaSuffix(chat.userLanguageCode))
    acc.add(HiddenMembersLabel.metaSuffix(chat.hasHiddenMembers))
    acc.add(AggressiveAntiSpamLabel.metaSuffix(chat.hasAggressiveAntiSpamEnabled))
    acc.add(UnofficialAppLabel.metaSuffix(chat.usesUnofficialApp))
    acc.add(GroupsInCommonLabel.metaSuffix(chat.groupInCommonCount))
    acc.add(PinnedStoriesLabel.metaSuffix(chat.hasPinnedStories))
    acc.add(GiftCountLabel.metaSuffix(chat.giftCount))
    acc.add(MyBoostLabel.metaSuffix(chat.myBoostCount))
    acc.add(ProfileStoriesLabel.metaSuffix(chat.hasPostedToProfileStories))
    acc.add(UnrestrictBoostLabel.metaSuffix(chat.unrestrictBoostCount))
    acc.add(RestrictedMembersLabel.metaSuffix(chat.restrictedCount))
    acc.add(BannedMembersLabel.metaSuffix(chat.bannedCount))
    acc.add(AdministratorCountLabel.metaSuffix(chat.administratorCount))
    acc.add(GiftAcceptedLabel.metaSuffix(chat.canSendGift))
    acc.add(SponsoredMessagesLabel.metaSuffix(chat.canHaveSponsoredMessages))
    acc.add(PaidMediaAllowedLabel.metaSuffix(chat.hasPaidMediaAllowed))
    acc.add(GuardBotLabel.metaSuffix(chat.hasGuardBot))
    acc.add(CommunityLabel.metaSuffix(chat.isInCommunity))
    acc.add(UpgradedGroupLabel.metaSuffix(chat.wasUpgradedFromBasicGroup))
    acc.add(HideMembersLabel.metaSuffix(chat.canHideMembers))
    acc.add(SetLocationLabel.metaSuffix(chat.canSetLocation))
    acc.add(StickerSetLabel.metaSuffix(chat.canSetStickerSet))
    acc.add(AntiSpamToggleLabel.metaSuffix(chat.canToggleAggressiveAntiSpam))
    acc.add(StatisticsAccessLabel.metaSuffix(chat.canGetStatistics))
    acc.add(RevenueStatisticsLabel.metaSuffix(chat.canGetRevenueStatistics))
    acc.add(StarRevenueStatisticsLabel.metaSuffix(chat.canGetStarRevenueStatistics))
    acc.add(PaidReactionEnableLabel.metaSuffix(chat.canEnablePaidReaction))
    acc.add(PartnerSetBackgroundLabel.metaSuffix(chat.setChatBackground))
    acc.add(PersonalChatLabel.metaSuffix(chat.hasPersonalChat))
    acc.add(SharedThemeLabel.metaSuffix(chat.hasSharedTheme))
    acc.add(BotVerificationLabel.metaSuffix(chat.botVerified))
    acc.add(SponsoredMessagesEnabledLabel.metaSuffix(chat.sponsoredMessagesEnabled))
    acc.add(RestrictedVoiceNotesLabel.metaSuffix(chat.voiceNotesRestricted))
    acc.add(PrivateForwardsLabel.metaSuffix(chat.privateForwards))
    acc.add(PrivateCallsLabel.metaSuffix(chat.privateCalls))
    acc.add(PhonePrivacyExceptionLabel.metaSuffix(chat.phonePrivacyException))
    acc.add(CannotBeCalledLabel.metaSuffix(chat.cannotBeCalled && !chat.isBot))
    acc.add(NoVideoCallsLabel.metaSuffix(chat.noVideoCalls && !chat.isBot && !chat.cannotBeCalled))
    acc.add(ProfileAudioLabel.metaSuffix(chat.hasProfileAudio))
    acc.add(TonWalletCardLabel.metaSuffix(chat.hasTonWalletCard))
    acc.add(BusinessInfoLabel.metaSuffix(chat.hasBusinessInfo))
    acc.add(PublicPhotoLabel.metaSuffix(chat.hasPublicPhoto))
    acc.add(PersonalPhotoLabel.metaSuffix(chat.hasPersonalPhoto))
    acc.add(GiftButtonLabel.metaSuffix(chat.showsGiftButton))
    acc.add(UserRatingLabel.metaSuffix(chat.userRatingLevel))
    acc.add(CustomEmojiStickerSetLabel.metaSuffix(chat.hasCustomEmojiStickerSet))
    acc.add(MentionNotificationsLabel.metaSuffix(chat.mentionAlertsOff))
    acc.add(PinnedNotificationsLabel.metaSuffix(chat.pinnedAlertsOff))
    acc.add(MutedStoriesLabel.metaSuffix(chat.storiesMuted))
    acc.add(MemberListUnavailableLabel.metaSuffix(chat.memberListUnavailable))
    acc.add(CannotBeReportedLabel.metaSuffix(chat.cannotBeReported))
    acc.add(MainProfileTabLabel.metaSuffix(chat.mainProfileTabState))
}

// Public handle, user language and active story, in that order;
// extracted so the meta functions stay under detekt's LongMethod
// limit as markers accumulate.
private fun appendProfileContentDescription(
    sb: StringBuilder,
    chat: ChatModel,
) {
    sb.appendCommaSeparated(PublicUsernameLabel.contentDescription(chat.publicUsername))
    sb.appendCommaSeparated(UserLanguageLabel.contentDescription(chat.userLanguageCode))
    sb.appendCommaSeparated(ActiveStoryLabel.contentDescription(chat.activeStoryState))
    sb.appendCommaSeparated(HiddenMembersLabel.contentDescription(chat.hasHiddenMembers))
    sb.appendCommaSeparated(AggressiveAntiSpamLabel.contentDescription(chat.hasAggressiveAntiSpamEnabled))
    sb.appendCommaSeparated(UnofficialAppLabel.contentDescription(chat.usesUnofficialApp))
    sb.appendCommaSeparated(GroupsInCommonLabel.contentDescription(chat.groupInCommonCount))
    sb.appendCommaSeparated(PinnedStoriesLabel.contentDescription(chat.hasPinnedStories))
    sb.appendCommaSeparated(GiftCountLabel.contentDescription(chat.giftCount))
    sb.appendCommaSeparated(MyBoostLabel.contentDescription(chat.myBoostCount))
    sb.appendCommaSeparated(ProfileStoriesLabel.contentDescription(chat.hasPostedToProfileStories))
    sb.appendCommaSeparated(UnrestrictBoostLabel.contentDescription(chat.unrestrictBoostCount))
    sb.appendCommaSeparated(RestrictedMembersLabel.contentDescription(chat.restrictedCount))
    sb.appendCommaSeparated(BannedMembersLabel.contentDescription(chat.bannedCount))
    sb.appendCommaSeparated(AdministratorCountLabel.contentDescription(chat.administratorCount))
    sb.appendCommaSeparated(GiftAcceptedLabel.contentDescription(chat.canSendGift))
    sb.appendCommaSeparated(SponsoredMessagesLabel.contentDescription(chat.canHaveSponsoredMessages))
    sb.appendCommaSeparated(PaidMediaAllowedLabel.contentDescription(chat.hasPaidMediaAllowed))
    sb.appendCommaSeparated(GuardBotLabel.contentDescription(chat.hasGuardBot))
    sb.appendCommaSeparated(CommunityLabel.contentDescription(chat.isInCommunity))
    sb.appendCommaSeparated(UpgradedGroupLabel.contentDescription(chat.wasUpgradedFromBasicGroup))
    sb.appendCommaSeparated(HideMembersLabel.contentDescription(chat.canHideMembers))
    sb.appendCommaSeparated(SetLocationLabel.contentDescription(chat.canSetLocation))
    sb.appendCommaSeparated(StickerSetLabel.contentDescription(chat.canSetStickerSet))
    sb.appendCommaSeparated(AntiSpamToggleLabel.contentDescription(chat.canToggleAggressiveAntiSpam))
    sb.appendCommaSeparated(StatisticsAccessLabel.contentDescription(chat.canGetStatistics))
    sb.appendCommaSeparated(RevenueStatisticsLabel.contentDescription(chat.canGetRevenueStatistics))
    sb.appendCommaSeparated(StarRevenueStatisticsLabel.contentDescription(chat.canGetStarRevenueStatistics))
    sb.appendCommaSeparated(PaidReactionEnableLabel.contentDescription(chat.canEnablePaidReaction))
    sb.appendCommaSeparated(PartnerSetBackgroundLabel.contentDescription(chat.setChatBackground))
    sb.appendCommaSeparated(PersonalChatLabel.contentDescription(chat.hasPersonalChat))
    sb.appendCommaSeparated(SharedThemeLabel.contentDescription(chat.hasSharedTheme))
    sb.appendCommaSeparated(BotVerificationLabel.contentDescription(chat.botVerified))
    sb.appendCommaSeparated(SponsoredMessagesEnabledLabel.contentDescription(chat.sponsoredMessagesEnabled))
    sb.appendCommaSeparated(RestrictedVoiceNotesLabel.contentDescription(chat.voiceNotesRestricted))
    sb.appendCommaSeparated(PrivateForwardsLabel.contentDescription(chat.privateForwards))
    sb.appendCommaSeparated(PrivateCallsLabel.contentDescription(chat.privateCalls))
    sb.appendCommaSeparated(PhonePrivacyExceptionLabel.contentDescription(chat.phonePrivacyException))
    sb.appendCommaSeparated(CannotBeCalledLabel.contentDescription(chat.cannotBeCalled && !chat.isBot))
    sb.appendCommaSeparated(NoVideoCallsLabel.contentDescription(chat.noVideoCalls && !chat.isBot && !chat.cannotBeCalled))
    sb.appendCommaSeparated(ProfileAudioLabel.contentDescription(chat.hasProfileAudio))
    sb.appendCommaSeparated(TonWalletCardLabel.contentDescription(chat.hasTonWalletCard))
    sb.appendCommaSeparated(BusinessInfoLabel.contentDescription(chat.hasBusinessInfo))
    sb.appendCommaSeparated(PublicPhotoLabel.contentDescription(chat.hasPublicPhoto))
    sb.appendCommaSeparated(PersonalPhotoLabel.contentDescription(chat.hasPersonalPhoto))
    sb.appendCommaSeparated(GiftButtonLabel.contentDescription(chat.showsGiftButton))
    sb.appendCommaSeparated(UserRatingLabel.contentDescription(chat.userRatingLevel))
    sb.appendCommaSeparated(CustomEmojiStickerSetLabel.contentDescription(chat.hasCustomEmojiStickerSet))
    sb.appendCommaSeparated(MentionNotificationsLabel.contentDescription(chat.mentionAlertsOff))
    sb.appendCommaSeparated(PinnedNotificationsLabel.contentDescription(chat.pinnedAlertsOff))
    sb.appendCommaSeparated(MutedStoriesLabel.contentDescription(chat.storiesMuted))
    sb.appendCommaSeparated(MemberListUnavailableLabel.contentDescription(chat.memberListUnavailable))
    sb.appendCommaSeparated(CannotBeReportedLabel.contentDescription(chat.cannotBeReported))
    sb.appendCommaSeparated(MainProfileTabLabel.contentDescription(chat.mainProfileTabState))
}

internal fun chatMetaContentDescription(chat: ChatModel): String? {
    val sb = StringBuilder()
    sb.appendCommaSeparated(SecretChatStateLabel.contentDescription(chat.secretChatState))
    sb.appendCommaSeparated(VerificationWarningLabel.contentDescription(chat.verificationWarningState))
    sb.appendCommaSeparated(RestrictedChatLabel.contentDescription(chat.restrictionState))
    sb.appendCommaSeparated(PaidMessagesLabel.contentDescription(chat.paidMessageStarCount))
    sb.appendCommaSeparated(RestrictsNewChatsLabel.contentDescription(chat.restrictsNewChats))
    sb.appendCommaSeparated(UserAccessLabel.contentDescription(chat.isInaccessibleUser))
    sb.appendCommaSeparated(DeletedAccountLabel.contentDescription(chat.isDeletedAccount))
    sb.appendCommaSeparated(AutomaticTranslationLabel.contentDescription(chat.hasAutomaticTranslation))
    sb.appendCommaSeparated(LinkedChatLabel.contentDescription(chat.hasLinkedChat))
    sb.appendCommaSeparated(JoinByRequestLabel.contentDescription(chat.joinByRequest))
    sb.appendCommaSeparated(JoinToSendLabel.contentDescription(chat.joinToSendMessages))
    sb.appendCommaSeparated(LocationGroupLabel.contentDescription(chat.hasLocation))
    sb.appendCommaSeparated(DirectMessagesGroupLabel.contentDescription(chat.isDirectMessagesGroup))
    sb.appendCommaSeparated(BroadcastGroupLabel.contentDescription(chat.isBroadcastGroup))
    sb.appendCommaSeparated(HasDirectMessagesLabel.contentDescription(chat.hasDirectMessagesGroup))
    sb.appendCommaSeparated(HasForumTabsLabel.contentDescription(chat.hasForumTabs))
    sb.appendCommaSeparated(AdministeredDirectMessagesLabel.contentDescription(chat.isAdministeredDirectMessagesGroup))
    sb.appendCommaSeparated(SignedPostsLabel.contentDescription(chat.signMessages))
    sb.appendCommaSeparated(ShowMessageSenderLabel.contentDescription(chat.showMessageSender))
    sb.appendCommaSeparated(HasForumSidebarLabel.contentDescription(chat.hasForumSidebar))
    sb.appendCommaSeparated(SlowModeLabel.contentDescription(chat.isSlowModeEnabled))
    sb.appendCommaSeparated(BoostLevelLabel.contentDescription(chat.boostLevel))
    sb.appendCommaSeparated(MemberCountLabel.contentDescription(chat.memberCount))
    sb.appendCommaSeparated(BasicGroupStateLabel.contentDescription(chat.basicGroupState))
    sb.appendCommaSeparated(SupergroupCreatedLabel.contentDescription(chat.supergroupCreatedDate))
    sb.appendCommaSeparated(MyRoleLabel.contentDescription(chat.myRoleState))
    appendProfileContentDescription(sb, chat)
    sb.appendCommaSeparated(CloseFriendLabel.contentDescription(chat.isCloseFriend))
    sb.appendCommaSeparated(SupportAccountLabel.contentDescription(chat.isSupport))
    sb.appendCommaSeparated(VerifiedLabel.contentDescription(chat.isVerified))
    sb.appendCommaSeparated(BotLabel.contentDescription(chat.isBot))
    sb.appendCommaSeparated(MutualContactLabel.contentDescription(chat.isMutualContact))
    sb.appendCommaSeparated(ContactLabel.contentDescription(chat.isContact, chat.isMutualContact))
    sb.appendCommaSeparated(AttachmentMenuLabel.contentDescription(chat.addedToAttachmentMenu))
    sb.appendCommaSeparated(ScheduledMessagesLabel.contentDescription(chat.hasScheduledMessages))
    sb.appendCommaSeparated(ProtectedContentLabel.contentDescription(canBeSaved = !chat.hasProtectedContent))
    sb.appendCommaSeparated(ViewAsTopicsLabel.contentDescription(chat.viewAsTopics))
    sb.appendCommaSeparated(TranslatableChatLabel.contentDescription(chat.isTranslatable))
    sb.appendCommaSeparated(WelcomeMessagesLabel.contentDescription(chat.hasWelcomeMessages))
    sb.appendCommaSeparated(DefaultSilentLabel.contentDescription(chat.defaultDisableNotification))
    sb.appendCommaSeparated(BlockedChatLabel.contentDescription(chat.blockListState))
    sb.appendCommaSeparated(VideoChatLabel.contentDescription(chat.videoChatState))
    sb.appendCommaSeparated(PendingJoinRequestsLabel.contentDescription(chat.pendingJoinRequestCount))
    sb.appendCommaSeparated(EmojiStatusLabel.contentDescription(chat.hasEmojiStatus))
    sb.appendCommaSeparated(ReplyKeyboardLabel.contentDescription(chat.hasReplyKeyboard))
    sb.appendCommaSeparated(GiftColorsLabel.contentDescription(chat.hasGiftColors))
    sb.appendCommaSeparated(EmojiBackgroundLabel.contentDescription(chat.hasEmojiBackground))
    sb.appendCommaSeparated(ProfileAccentColorLabel.contentDescription(chat.hasProfileAccentColor))
    sb.appendCommaSeparated(BusinessBotLabel.contentDescription(chat.hasBusinessBotManageBar))
    sb.appendCommaSeparated(ChatActionBarLabel.contentDescription(chat.actionBarState))
    sb.appendCommaSeparated(TextCompositionLabel.contentDescription(chat.hasTextComposition))
    sb.appendCommaSeparated(AvailableReactionsLabel.contentDescription(chat.availableReactionsState))
    sb.appendCommaSeparated(MessageSenderLabel.contentDescription(chat.hasMessageSenderChoice))
    sb.appendCommaSeparated(OnlineMembersLabel.contentDescription(chat.onlineMemberCount))
    sb.appendCommaSeparated(ReadOnlyGroupLabel.contentDescription(chat.isReadOnlyGroup))
    sb.appendCommaSeparated(TextOnlyGroupLabel.contentDescription(chat.isTextOnlyGroup))
    sb.appendCommaSeparated(ReactionsOffLabel.contentDescription(chat.isReactionsOffGroup))
    sb.appendCommaSeparated(LinkPreviewsOffLabel.contentDescription(chat.isLinkPreviewsOffGroup))
    sb.appendCommaSeparated(PinningOffLabel.contentDescription(chat.isPinningOffGroup))
    sb.appendCommaSeparated(InvitesOffLabel.contentDescription(chat.isInvitesOffGroup))
    sb.appendCommaSeparated(OtherMessagesOffLabel.contentDescription(chat.isOtherMessagesOffGroup))
    sb.appendCommaSeparated(PollsOffLabel.contentDescription(chat.isPollsOffGroup))
    sb.appendCommaSeparated(InfoLockedLabel.contentDescription(chat.isInfoLockedGroup))
    sb.appendCommaSeparated(TopicsLockedLabel.contentDescription(chat.isTopicsLockedGroup))
    sb.appendCommaSeparated(TagEditableLabel.contentDescription(chat.isTagEditableGroup))
    return if (sb.isEmpty()) null else sb.toString()
}
