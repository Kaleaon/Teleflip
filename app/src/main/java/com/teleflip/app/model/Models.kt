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
    // TDLib main chat list order (higher = closer to top). 0 when unknown.
    val order: Long = 0L,
    // Unix timestamp (seconds) of the last message, used as sort fallback.
    val lastMessageDate: Long = 0L,
    val lastMessageId: Long = 0L,
    val lastReadInboxMessageId: Long = 0L,
    val canBeDeletedOnlyForSelf: Boolean = true,
    val canBeDeletedForAllUsers: Boolean = false,
    val activeChatAction: String = "",
    // Chat-level unread counts from TDLib (TdApi.Chat
    // unreadMentionCount / unreadReactionCount /
    // unreadPollVoteCount), kept live by their UpdateChatUnread*
    // updates. Display only; 0 when none. Rendering them never
    // marks anything read.
    val unreadMentionCount: Int = 0,
    val unreadReactionCount: Int = 0,
    val unreadPollVoteCount: Int = 0,
    // TdApi.Chat.hasScheduledMessages, kept live by
    // UpdateChatHasScheduledMessages. Display only: the chat
    // list marks chats with messages waiting to send later.
    val hasScheduledMessages: Boolean = false,
    // TdApi.Chat.hasProtectedContent, kept live by
    // UpdateChatHasProtectedContent. Display only: content in
    // this chat cannot be saved, copied, or forwarded.
    val hasProtectedContent: Boolean = false,
    // TdApi.Chat.viewAsTopics, kept live by
    // UpdateChatViewAsTopics. Display only: this forum chat
    // opens as a topic list, not a single message stream.
    val viewAsTopics: Boolean = false,
    // TdApi.Chat.isTranslatable, kept live by
    // UpdateChatIsTranslatable. Display only: Telegram
    // offers translation for this chat's messages.
    val isTranslatable: Boolean = false,
    // TdApi.Chat.hasWelcomeMessages, kept live by
    // UpdateChatHasWelcomeMessages. Display only: this
    // chat carries welcome messages for new members.
    val hasWelcomeMessages: Boolean = false,
    // Slice 491: number of welcome messages
    // (UpdateChatWelcomeMessages.messages
    // size; that update was never
    // dispatched, so only the presence
    // flag above was known). Positive-only:
    // 0 is none or unknown and renders
    // nothing. Display only; the message
    // contents are never stored or shown.
    val welcomeMessageCount: Int = 0,
    // TdApi.Chat.defaultDisableNotification, kept live
    // by UpdateChatDefaultDisableNotification. Display
    // only: notifications are off by default here.
    val defaultDisableNotification: Boolean = false,
    // TdApi.Chat.blockList, kept live by
    // UpdateChatBlockList. BlockedChatLabel codes:
    // 0 not blocked, 1 blocked, 2 stories blocked.
    // Display only.
    val blockListState: Int = 0,
    // TdApi.Chat.videoChat, kept live by
    // UpdateChatVideoChat. VideoChatLabel codes:
    // 0 none, 1 video chat, 2 live with
    // participants. Display only.
    val videoChatState: Int = 0,
    // Slice 432: TdApi.VideoChat
    // .defaultParticipantId != null while a
    // video chat exists, kept live by
    // UpdateChatVideoChat. Positive-only:
    // false = unknown / no video chat / no
    // default participant. The raw sender id
    // is never stored or shown. Display only.
    val videoChatHasDefaultParticipant: Boolean = false,
    // TdApi.Chat.pendingJoinRequests.totalCount,
    // kept live by UpdateChatPendingJoinRequests.
    // 0 when none. Display only.
    val pendingJoinRequestCount: Int = 0,
    // TdApi.Chat.emojiStatus != null, kept live
    // by UpdateChatEmojiStatus. Display only.
    val hasEmojiStatus: Boolean = false,
    // TdApi.EmojiStatus.expirationDate (epoch
    // seconds) via Chat.emojiStatus and
    // UpdateChatEmojiStatus (slice 479).
    // Positive-only: 0 is unknown, no status,
    // or no expiry and renders nothing.
    // Display only.
    val emojiStatusExpirationDate: Int = 0,
    // TdApi.Chat.replyMarkupMessageId != 0, kept
    // live by UpdateChatReplyMarkup. Display only.
    val hasReplyKeyboard: Boolean = false,
    // TdApi.Chat.upgradedGiftColors != null, kept
    // live by UpdateChatAccentColors. Display only.
    val hasGiftColors: Boolean = false,
    // TdApi.Chat.backgroundCustomEmojiId or
    // profileBackgroundCustomEmojiId != 0, kept
    // live by UpdateChatAccentColors. Display only.
    val hasEmojiBackground: Boolean = false,
    // TdApi.Chat.profileAccentColorId != -1
    // (a deliberate profile accent color),
    // kept live by UpdateChatAccentColors
    // (slice 385). Positive-only: false is
    // unknown or default and renders
    // nothing. Display only.
    val hasProfileAccentColor: Boolean = false,
    // TdApi.Chat.businessBotManageBar != null,
    // kept live by
    // UpdateChatBusinessBotManageBar.
    // Display only.
    val hasBusinessBotManageBar: Boolean = false,
    // TdApi.Chat.actionBar kind, kept live by
    // UpdateChatActionBar. 0 none, 1 report spam,
    // 2 add contact, 3 share phone number,
    // 4 report/add/block, 5 invite members,
    // 6 join request, 7 bot invite.
    val actionBarState: Int = 0,
    // Structured TdApi.ChatActionBar metadata
    // (canUnarchive, join-request details, bot
    // invite ids), kept live by UpdateChatActionBar.
    val actionBarInfo: ChatActionBarInfo? = null,
    // TdApi.Chat.textCompositionParameters != null
    // (AI text-composition settings set for this
    // chat), kept live by
    // UpdateChatTextCompositionParameters.
    // Display only.
    val hasTextComposition: Boolean = false,
    // TdApi.Chat.availableReactions kind, kept
    // live by UpdateChatAvailableReactions.
    // 0 all, 1 limited set, 2 none. Display only.
    val availableReactionsState: Int = 0,
    // TdApi.Chat.messageSenderId != null (a sender
    // is selected for outgoing messages and the
    // user can change it), kept live by
    // UpdateChatMessageSender.
    val hasMessageSenderChoice: Boolean = false,
    val messageSenderInfo: ChatMessageSenderInfo? = null,
    // UpdateChatOnlineMemberCount.onlineMemberCount
    // for group chats. TdApi.Chat carries no such
    // field, so this is live-only: populate carries
    // the existing value over a refresh, and it is
    // deliberately not persisted in ChatCache (a
    // stale online count on cold start would lie
    // about presence). 0 = none reported. Display
    // only.
    val onlineMemberCount: Int = 0,
    // TdApi.Chat.permissions.canSendBasicMessages
    // is false in a group chat (restricted or
    // admin-only posting), kept live by
    // UpdateChatPermissions. Groups only: channels
    // would tag every broadcast the user does not
    // own. Display only.
    val isReadOnlyGroup: Boolean = false,
    // Group permissions allow basic messages but
    // bar every media kind (audios, documents,
    // photos, videos, video/voice notes), kept
    // live by UpdateChatPermissions. Mutually
    // exclusive with isReadOnlyGroup. Groups
    // only. Display only.
    val isTextOnlyGroup: Boolean = false,
    // Group permissions bar reacting to messages
    // (canReactToMessages false) while basic
    // messages are allowed, kept live by
    // UpdateChatPermissions. Groups only;
    // channels use availableReactions instead.
    // Display only.
    val isReactionsOffGroup: Boolean = false,
    // Group permissions bar adding link previews
    // (canAddLinkPreviews false) while basic
    // messages are allowed, kept live by
    // UpdateChatPermissions. Groups only.
    // Display only.
    val isLinkPreviewsOffGroup: Boolean = false,
    // Group permissions bar pinning messages
    // (canPinMessages false) while basic
    // messages are allowed, kept live by
    // UpdateChatPermissions. Groups only.
    // Display only.
    val isPinningOffGroup: Boolean = false,
    // Group permissions bar inviting users
    // (canInviteUsers false) while basic
    // messages are allowed, kept live by
    // UpdateChatPermissions. Groups only.
    // Display only.
    val isInvitesOffGroup: Boolean = false,
    // Group permissions bar sending animations,
    // games, stickers and dice and using inline
    // bots (canSendOtherMessages false) while
    // basic messages are allowed, kept live by
    // UpdateChatPermissions. Groups only.
    // Display only.
    val isOtherMessagesOffGroup: Boolean = false,
    // Group permissions bar sending polls
    // (canSendPolls false) while basic
    // messages are allowed, kept live by
    // UpdateChatPermissions. Groups only.
    // Display only.
    val isPollsOffGroup: Boolean = false,
    // Group permissions bar changing the
    // group's name, photo or description
    // (canChangeInfo false) while basic
    // messages are allowed, kept live by
    // UpdateChatPermissions. Groups only.
    // Display only.
    val isInfoLockedGroup: Boolean = false,
    // Forum-group permissions bar creating new
    // topics (canCreateTopics false) while
    // basic messages are allowed, kept live by
    // UpdateChatPermissions. Forum groups only
    // (isForum or viewAsTopics), so a plain
    // group never shows it. Display only.
    val isTopicsLockedGroup: Boolean = false,
    // Group permissions allow editing your own
    // member tag (canEditTag true), kept live by
    // UpdateChatPermissions. Positive-only: the
    // false default is the ordinary case, so
    // only groups where Joe can actually edit
    // his tag render. Groups only. Display
    // only.
    val isTagEditableGroup: Boolean = false,
    // TdApi.SecretChat.state for a secret chat,
    // kept live by UpdateSecretChat (slice 352).
    // SecretChatStateLabel codes: 0 unknown or
    // ready, 1 pending, 2 closed. Warning-only:
    // a ready secret chat is ordinary and renders
    // nothing. Display only.
    val secretChatState: Int = 0,
    // Who started the secret chat, from
    // TdApi.SecretChat.isOutbound via
    // UpdateSecretChat (slice 412).
    // SecretChatOriginLabel codes: 0 unknown
    // or not a secret chat, 1 started by you,
    // 2 started by them. Display only.
    val secretChatOrigin: Int = 0,
    // TdApi.SecretChat.layer (protocol layer of
    // the secret chat), kept live by
    // UpdateSecretChat (slice 431). Positive-only:
    // 0 = unknown or not a secret chat, silent.
    // Display only.
    val secretChatLayer: Int = 0,
    // Supergroup member list is hidden from
    // ordinary members, from
    // TdApi.SupergroupFullInfo.hasHiddenMembers
    // via UpdateSupergroupFullInfo (slice 353).
    // Positive-only: visible members are the
    // ordinary case and render nothing.
    // Supergroups only. Display only.
    val hasHiddenMembers: Boolean = false,
    // Aggressive anti-spam is enabled for the
    // supergroup, from TdApi.SupergroupFullInfo
    // .hasAggressiveAntiSpamEnabled via
    // UpdateSupergroupFullInfo (slice 354).
    // Positive-only: ordinary anti-spam is the
    // common case and renders nothing, but with
    // aggressive filtering on, posts can be
    // auto-deleted without an admin acting.
    // Supergroups only. Display only.
    val hasAggressiveAntiSpamEnabled: Boolean = false,
    // Direct-chat partner uses an unofficial
    // Telegram app, from TdApi.UserFullInfo
    // .usesUnofficialApp via UpdateUserFullInfo
    // (slice 355). Positive-only: official apps
    // are the common case and render nothing,
    // but an unofficial client is the one
    // Telegram flags as potentially unsafe.
    // Direct chats only. Display only.
    val usesUnofficialApp: Boolean = false,
    // Groups shared with a direct-chat partner,
    // from TdApi.UserFullInfo.groupInCommonCount
    // via UpdateUserFullInfo (slice 356). Zero
    // or unknown renders nothing; a positive
    // count is identity context before opening
    // the chat. Direct chats only. Display only.
    val groupInCommonCount: Int = 0,
    // Supergroup has pinned profile stories,
    // from TdApi.SupergroupFullInfo
    // .hasPinnedStories via
    // UpdateSupergroupFullInfo (slice 357).
    // Positive-only: no pinned stories is the
    // common case and renders nothing, but
    // pinned stories are permanent profile
    // content a flip-phone user would
    // otherwise never know exists.
    // Supergroups only. Display only.
    val hasPinnedStories: Boolean = false,
    // Profile gifts received, from TdApi
    // .UserFullInfo.giftCount (direct chats)
    // or TdApi.SupergroupFullInfo.giftCount
    // (groups/channels) via the FullInfo
    // updates (slice 358). Zero or unknown
    // renders nothing; a positive count is
    // profile content a flip-phone user
    // would otherwise never know exists.
    // Display only.
    val giftCount: Int = 0,
    // Boosts given by the current user, from
    // TdApi.SupergroupFullInfo.myBoostCount
    // via UpdateSupergroupFullInfo (slice
    // 359). Zero or unknown renders nothing;
    // a positive count is the user's own
    // contribution, otherwise invisible next
    // to the chat's overall boost level.
    // Groups/channels only. Display only.
    val myBoostCount: Int = 0,
    // Direct-chat partner has posted
    // stories to their profile, from
    // TdApi.UserFullInfo
    // .hasPostedToProfileStories via
    // UpdateUserFullInfo (slice 360).
    // Positive-only: no profile stories
    // is the common case and renders
    // nothing, but posted profile stories
    // are permanent profile content a
    // flip-phone user would otherwise
    // never know exists. Direct chats
    // only. Display only.
    val hasPostedToProfileStories: Boolean = false,
    // Boosts still needed to unrestrict a
    // restricted supergroup, from TdApi
    // .SupergroupFullInfo.unrestrictBoostCount
    // via UpdateSupergroupFullInfo (slice
    // 361). Zero or unknown renders nothing;
    // a positive count means the group is
    // restricted and this many boosts would
    // lift it -- otherwise invisible.
    // Groups/channels only. Display only.
    val unrestrictBoostCount: Int = 0,
    // Members currently restricted in a
    // supergroup, from TdApi
    // .SupergroupFullInfo.restrictedCount
    // via UpdateSupergroupFullInfo (slice
    // 362). Zero or unknown renders nothing;
    // a positive count means restrictions
    // are in force -- otherwise invisible.
    // Groups/channels only. Display only.
    val restrictedCount: Int = 0,
    // Members currently banned in a
    // supergroup, from TdApi
    // .SupergroupFullInfo.bannedCount
    // via UpdateSupergroupFullInfo (slice
    // 363). Zero or unknown renders nothing;
    // a positive count means bans
    // are in force -- otherwise invisible.
    // Groups/channels only. Display only.
    val bannedCount: Int = 0,
    // Administrators of a supergroup, from
    // TdApi.SupergroupFullInfo
    // .administratorCount via
    // UpdateSupergroupFullInfo (slice 364).
    // One or fewer renders nothing; more
    // means a team runs the group, not a
    // single owner -- otherwise invisible.
    // Groups/channels only. Display only.
    val administratorCount: Int = 0,
    // Whether a gift can be sent to this
    // supergroup/channel, from TdApi
    // .SupergroupFullInfo.canSendGift via
    // UpdateSupergroupFullInfo (slice 365).
    // Positive-only: false is unknown or
    // not eligible and renders nothing, so
    // no chat is falsely marked giftable.
    // Groups/channels only. Display only.
    val canSendGift: Boolean = false,
    // Whether this supergroup/channel may
    // carry sponsored messages, from TdApi
    // .SupergroupFullInfo
    // .canHaveSponsoredMessages via
    // UpdateSupergroupFullInfo (slice 366).
    // Positive-only: false is unknown or
    // not eligible and renders nothing.
    // Groups/channels only. Display only.
    val canHaveSponsoredMessages: Boolean = false,
    // Whether paid media posts are allowed
    // in this supergroup/channel, from
    // TdApi.SupergroupFullInfo
    // .hasPaidMediaAllowed via
    // UpdateSupergroupFullInfo (slice 367).
    // Positive-only: false is unknown or
    // not allowed and renders nothing.
    // Groups/channels only. Display only.
    val hasPaidMediaAllowed: Boolean = false,
    // Whether a guard bot screens joiners
    // of this supergroup/channel, from
    // TdApi.SupergroupFullInfo
    // .guardBotUserId (nonzero) via
    // UpdateSupergroupFullInfo (slice 368).
    // Positive-only: false is unknown or
    // unguarded and renders nothing.
    // Groups/channels only. Display only.
    val hasGuardBot: Boolean = false,
    // Whether this group/channel has a
    // primary invite link, from TdApi
    // .BasicGroupFullInfo.inviteLink via
    // UpdateBasicGroupFullInfo or TdApi
    // .SupergroupFullInfo.inviteLink via
    // UpdateSupergroupFullInfo (slice 483).
    // Only presence is kept, never the
    // link text. Positive-only: false is
    // unknown or no link and renders
    // nothing. Groups only. Display only.
    val hasPrimaryInviteLink: Boolean = false,
    // Slice 512: the primary invite link
    // carries subscriptionPricing (paid
    // join), from the same FullInfo
    // inviteLink folds as slice 483.
    // Presence only, price never stored.
    // Positive-only: false is unknown, no
    // link, or a free link and renders
    // nothing. Groups only. Display only.
    val hasPaidInviteLink: Boolean = false,
    // Slice 513: primary invite link
    // expirationDate (epoch seconds) from
    // the same FullInfo inviteLink folds;
    // 0 is unknown, no link, or no expiry
    // and renders nothing, and a past
    // expiry renders nothing too, so the
    // label counts down instead of going
    // stale. Link text never stored.
    // Groups only. Display only.
    val inviteLinkExpirationDate: Int = 0,
    // Slice 515: primary invite link
    // expiredMemberCount from the same
    // FullInfo inviteLink folds; 0 is
    // unknown, no link, or nobody lapsed
    // and renders nothing. Link text
    // never stored. Groups only.
    // Display only.
    val inviteLinkExpiredMemberCount: Int = 0,
    // Whether this chat belongs to a
    // community, from TdApi
    // .SupergroupFullInfo.communityId
    // (nonzero) via UpdateSupergroupFullInfo
    // (slice 369), or TdApi.UserFullInfo
    // .communityId via UpdateUserFullInfo
    // for a private chat (slice 472; that
    // fold never set it, so a person in a
    // community looked standalone).
    // Positive-only: false is unknown or
    // standalone and renders nothing.
    // Display only.
    val isInCommunity: Boolean = false,
    // Whether this chat is hidden inside
    // its community, from TdApi
    // .CommunityChat.isHidden via
    // UpdateCommunityFullInfo (slice 484;
    // that update was never dispatched).
    // Positive-only: false is unknown or
    // listed and renders nothing.
    // Display only.
    val isHiddenInCommunity: Boolean = false,
    // Slice 485: community chat history cannot be viewed
    // (CommunityChat.canViewHistory false at fold); false
    // is viewable or unknown and renders nothing.
    val communityHistoryHidden: Boolean = false,
    // Slice 486: pending requests to add a chat to this
    // chat's community (CommunityFullInfo
    // .addChatRequestCount); 0 is none or unknown and
    // renders nothing. Display only.
    val communityAddChatRequestCount: Int = 0,
    // Slices 487-490 packed (slice 511):
    // revenue state mask from
    // UpdateChatRevenueAmount -- bit 1
    // withdrawal enabled, bit 2 revenue
    // available, bit 4 revenue balance,
    // bit 8 revenue earned in total. Raw
    // amounts and currency never stored
    // or shown. 0 is none or unknown and
    // renders nothing. Packing the four
    // former Boolean slots frees three
    // constructor slots at the JVM
    // 255-slot limit. Display only.
    val revenueState: Int = 0,
    // Whether this supergroup was upgraded
    // from a basic group, from TdApi
    // .SupergroupFullInfo
    // .upgradedFromBasicGroupId (nonzero)
    // via UpdateSupergroupFullInfo
    // (slice 370). Positive-only: false is
    // unknown or never upgraded and renders
    // nothing. Groups only. Display only.
    val wasUpgradedFromBasicGroup: Boolean = false,
    // Whether the member list of this group
    // can be hidden, from TdApi
    // .SupergroupFullInfo.canHideMembers via
    // UpdateSupergroupFullInfo (slice 371) or
    // .BasicGroupFullInfo.canHideMembers via
    // UpdateBasicGroupFullInfo (slice 471).
    // Positive-only: false is unknown or
    // cannot hide and renders nothing.
    // Groups only. Display only.
    val canHideMembers: Boolean = false,
    // Whether the user created this basic
    // group, from TdApi.BasicGroupFullInfo
    // .creatorUserId matched against the
    // user's own id at fold time (slice 493);
    // the raw creator id is never stored.
    // Positive-only: false is unknown, not a
    // basic group, or created by someone else
    // and renders nothing. Display only.
    val basicGroupCreatedByYou: Boolean = false,
    // Whether this supergroup's location
    // can be set by the user, from TdApi
    // .SupergroupFullInfo.canSetLocation via
    // UpdateSupergroupFullInfo (slice 372).
    // Positive-only: false is unknown or
    // cannot set and renders nothing.
    // Groups only. Display only.
    val canSetLocation: Boolean = false,
    // Whether this supergroup's sticker set
    // can be set by the user, from TdApi
    // .SupergroupFullInfo.canSetStickerSet
    // via UpdateSupergroupFullInfo (373).
    // Positive-only: false is unknown or
    // cannot set and renders nothing.
    // Groups only. Display only.
    val canSetStickerSet: Boolean = false,
    // Whether aggressive anti-spam can be
    // toggled by the user, from TdApi
    // .SupergroupFullInfo
    // .canToggleAggressiveAntiSpam via
    // UpdateSupergroupFullInfo (374) or
    // .BasicGroupFullInfo
    // .canToggleAggressiveAntiSpam via
    // UpdateBasicGroupFullInfo (471).
    // Positive-only: false is unknown or
    // cannot toggle and renders nothing.
    // Groups only. Display only.
    val canToggleAggressiveAntiSpam: Boolean = false,
    // Whether the user can view group
    // statistics, from TdApi
    // .SupergroupFullInfo
    // .canGetStatistics via
    // UpdateSupergroupFullInfo (375).
    // Positive-only: false is unknown or
    // no access and renders nothing.
    // Groups only. Display only.
    val canGetStatistics: Boolean = false,
    // Whether the user can view revenue
    // statistics, from TdApi
    // .SupergroupFullInfo
    // .canGetRevenueStatistics via
    // UpdateSupergroupFullInfo (376).
    // Positive-only: false is unknown or
    // no access and renders nothing.
    // Groups only. Display only.
    val canGetRevenueStatistics: Boolean = false,
    // Whether the user can view Star
    // revenue statistics, from TdApi
    // .SupergroupFullInfo
    // .canGetStarRevenueStatistics via
    // UpdateSupergroupFullInfo (377).
    // Positive-only: false is unknown or
    // no access and renders nothing.
    // Groups only. Display only.
    val canGetStarRevenueStatistics: Boolean = false,
    // Whether the user can enable paid
    // reactions, from TdApi
    // .SupergroupFullInfo
    // .canEnablePaidReaction via
    // UpdateSupergroupFullInfo (378).
    // Positive-only: false is unknown or
    // cannot enable and renders nothing.
    // Groups only. Display only.
    val canEnablePaidReaction: Boolean = false,
    // Slice 468: SupergroupFullInfo
    // .canEnablePaidMessages;
    // positive-only, display only.
    val canEnablePaidMessages: Boolean = false,
    // Slice 469: SupergroupFullInfo
    // .isAllHistoryAvailable;
    // positive-only, display only.
    val historyVisibleToNewMembers: Boolean = false,
    // Slice 470: SupergroupFullInfo
    // .stickerSetId != 0; positive-only,
    // raw id never stored, display only.
    val hasGroupStickerSet: Boolean = false,
    // Direct-chat partner set a custom chat
    // background for both sides, from TdApi
    // .UserFullInfo.setChatBackground via
    // UpdateUserFullInfo (slice 379).
    // Positive-only: false is unknown or not
    // set and renders nothing. Direct chats
    // only. Display only.
    val setChatBackground: Boolean = false,
    // Direct-chat partner has a personal
    // chat, from TdApi.UserFullInfo
    // .personalChatId != 0 via
    // UpdateUserFullInfo (slice 380).
    // Positive-only: false is unknown or
    // none and renders nothing. Direct
    // chats only. Display only.
    val hasPersonalChat: Boolean = false,
    // Chat has a shared profile theme,
    // from TdApi.UserFullInfo.shareTheme
    // or TdApi.SupergroupFullInfo
    // .shareTheme != null via the
    // FullInfo updates (slice 381).
    // Positive-only: false is unknown or
    // none and renders nothing. Basic
    // groups stay false. Display only.
    val hasSharedTheme: Boolean = false,
    // Chat is verified by a bot, from
    // TdApi.UserFullInfo.botVerification
    // or TdApi.SupergroupFullInfo
    // .botVerification != null via the
    // FullInfo updates (slice 382).
    // Distinct from official isVerified.
    // Positive-only: false is unknown or
    // none and renders nothing. Basic
    // groups stay false. Display only.
    val botVerified: Boolean = false,
    // What the bot verification says, from
    // TdApi.BotVerification
    // .customDescription text via the
    // FullInfo updates (slice 494).
    // Positive-only: empty is unknown,
    // not bot-verified, or blank and
    // renders nothing. Display only.
    val botVerificationDescription: String = "",
    // Direct-chat partner has sponsored
    // messages enabled, from TdApi
    // .UserFullInfo
    // .hasSponsoredMessagesEnabled via
    // the FullInfo update (slice 383).
    // Distinct from canHaveSponsored
    // Messages (channels). Positive-only:
    // false is unknown or off and renders
    // nothing. Display only.
    val sponsoredMessagesEnabled: Boolean = false,
    // Direct-chat partner restricts voice
    // and video-note messages, from TdApi
    // .UserFullInfo.hasRestrictedVoiceAnd
    // VideoNoteMessages (slice 386).
    // Positive-only: false is unknown or
    // unrestricted. Display only.
    val voiceNotesRestricted: Boolean = false,
    // Direct-chat partner keeps forwards
    // private, from TdApi.UserFullInfo
    // .hasPrivateForwards (slice 387):
    // forwarded copies do not link back
    // to them. Positive-only: false is
    // unknown or linkable. Display only.
    val privateForwards: Boolean = false,
    // Direct-chat partner keeps calls
    // private, from TdApi.UserFullInfo
    // .hasPrivateCalls (slice 388).
    // Positive-only: false is unknown or
    // not private. Display only.
    val privateCalls: Boolean = false,
    // A phone-number privacy exception
    // is needed for this direct-chat
    // partner, from TdApi.UserFullInfo
    // .needPhoneNumberPrivacyException
    // (slice 389). Positive-only: false
    // is unknown or not needed.
    val phonePrivacyException: Boolean = false,
    // Direct-chat partner cannot be
    // called, stored inverted from
    // TdApi.UserFullInfo.canBeCalled
    // (slice 390): false is unknown
    // (no FullInfo yet) or callable
    // and renders nothing; bots are
    // suppressed at display. Positive-
    // only. Display only.
    val cannotBeCalled: Boolean = false,
    // Supergroup member list cannot be
    // fetched, stored inverted from
    // TdApi.SupergroupFullInfo
    // .canGetMembers (slice 391):
    // false is unknown (no FullInfo
    // yet) or fetchable and renders
    // nothing. Positive-only.
    // Display only.
    val memberListUnavailable: Boolean = false,
    // Chat cannot be reported, stored
    // inverted from TdApi.Chat
    // .canBeReported (slice 392):
    // false is unknown or reportable
    // and renders nothing. Positive-
    // only. Display only.
    val cannotBeReported: Boolean = false,
    // Direct-chat partner does not
    // support video calls, stored
    // inverted from TdApi.UserFullInfo
    // .supportsVideoCalls (slice 393):
    // false is unknown (no FullInfo
    // yet) or video-capable and
    // renders nothing; bots and
    // cannot-be-called partners are
    // suppressed at display so the
    // tags never double up. Positive-
    // only. Display only.
    val noVideoCalls: Boolean = false,
    // Direct-chat partner has profile
    // audio, from TdApi.UserFullInfo
    // .firstProfileAudio (slice 394):
    // false is unknown (no FullInfo
    // yet) or no audio and renders
    // nothing. Positive-only.
    // Display only.
    val hasProfileAudio: Boolean = false,
    // Direct-chat partner has a TON
    // wallet card, from TdApi
    // .UserFullInfo.tonWalletCard
    // (slice 395): false is unknown
    // (no FullInfo yet) or no card
    // and renders nothing. Positive-
    // only; the address/amount are
    // never stored. Display only.
    val hasTonWalletCard: Boolean = false,
    // Packed business-info mask
    // (slice 509) in the slice-396
    // slot: 0 = unknown / no business
    // info, 1 = business info
    // (TdApi.UserFullInfo.businessInfo,
    // slice 396), 3 = plus a start
    // page (.businessInfo.startPage,
    // slice 473), 7 = plus a sticker
    // on that page (.startPage
    // .sticker, slice 509). Packing
    // the two former Boolean slots
    // frees one constructor slot at
    // the JVM 255-slot limit.
    // Positive-only; the location,
    // hours, page and sticker are
    // never stored. Display only.
    val businessInfoState: Int = 0,
    // Title of that start page, from
    // TdApi.UserFullInfo.businessInfo
    // .startPage.title (slice 495):
    // empty is unknown, no start page,
    // or blank and renders nothing.
    // Positive-only; the page sticker
    // is never stored. Display only.
    val businessStartPageTitle: String = "",
    // Message of that start page, from
    // TdApi.UserFullInfo.businessInfo
    // .startPage.message (slice 496):
    // empty is unknown, no start page,
    // or blank and renders nothing.
    // Positive-only; the page sticker
    // is never stored. Display only.
    val businessStartPageMessage: String = "",
    // Packed business opening-hours
    // state (slices 501/504/508) in
    // the slice-474 slot: 0 = unknown
    // / no published hours, else 1 +
    // weekly interval count * 8 + days
    // of the week covered + 800008 *
    // weekly open quarter-hours (TdApi
    // .UserFullInfo.businessInfo
    // .openingHours / .localOpeningHours
    // intervals). Packed because
    // ChatModel's synthetic constructor
    // is at the JVM 255-slot limit
    // (slice 497). Positive-only; the
    // interval times are never stored.
    // Display only.
    val businessOpeningHoursState: Int = 0,
    // Business time zone id (slice
    // 510) in the slot slice 509's
    // mask pack freed, from TdApi
    // .UserFullInfo.businessInfo
    // .openingHours.timeZoneId (the
    // business's own zone, never the
    // localOpeningHours conversion):
    // empty is unknown / no published
    // hours and renders nothing.
    // Positive-only. Display only.
    val businessOpeningHoursTimeZoneId: String = "",
    // Packed business-location state
    // (slice 500) in the slice-475
    // slot: 0 = unknown / no published
    // location, 1 = location published
    // with unknown detail, 2 = address
    // only, 3 = map pin only, 4 =
    // address and pin (TdApi
    // .UserFullInfo.businessInfo
    // .location address / coordinates
    // presence). Packed because
    // ChatModel's synthetic constructor
    // is at the JVM 255-slot limit
    // (slice 497). Positive-only; the
    // address text and coordinates are
    // never stored. Display only.
    val businessLocationState: Int = 0,
    // Packed greeting state (slices
    // 498/503) in the slice-476 slot:
    // 0 = unknown / no greeting
    // message, else 1 + inactivity
    // days * 33 + recipients code
    // (TdApi.UserFullInfo.businessInfo
    // .greetingMessageSettings
    // .inactivityDays and .recipients
    // kind). Packed because
    // ChatModel's synthetic
    // constructor is at the JVM
    // 255-slot limit (slice 497).
    // Positive-only; the message and
    // recipient chat ids are never
    // stored. Display only.
    val businessGreetingState: Int = 0,
    // Direct-chat partner's business
    // sends an away message, from
    // TdApi.UserFullInfo.businessInfo
    // .awayMessageSettings (slice
    // 477): false is unknown (no
    // FullInfo yet), no business info,
    // or no away message and renders
    // nothing. Positive-only; the
    // message, recipients, and
    // schedule are never stored.
    // Display only.
    // Packed away state (slices
    // 497/499): 0 = unknown / no away
    // message, 1 = away message set,
    // 2 = offline-only, 3-5 = schedule
    // always / outside opening hours /
    // custom, 6-8 = those schedules
    // while offline-only (TdApi
    // .UserFullInfo.businessInfo
    // .awayMessageSettings.offlineOnly
    // and .schedule kind). Packed into
    // the slice-477 slot because
    // ChatModel's synthetic
    // constructor is at the JVM
    // 255-slot limit: one more field
    // makes the class unloadable
    // (ClassFormatError, verified
    // locally). Positive-only; the
    // message and custom dates are
    // never stored. Slice 502 packs
    // the recipients kind above the
    // base (state = base + 9 * code);
    // recipient ids are never stored.
    // Display only.
    val businessAwayState: Int = 0,
    // Direct-chat partner has a public
    // photo, from TdApi.UserFullInfo
    // .publicPhoto (slice 397): false
    // is unknown (no FullInfo yet) or
    // no public photo and renders
    // nothing. Positive-only; the
    // photo itself is never stored.
    // Display only.
    val hasPublicPhoto: Boolean = false,
    // Direct-chat partner has a personal
    // photo, from TdApi.UserFullInfo
    // .personalPhoto (slice 398): false
    // is unknown (no FullInfo yet) or
    // no personal photo and renders
    // nothing. Positive-only; the
    // photo itself is never stored.
    // Display only.
    val hasPersonalPhoto: Boolean = false,
    // Direct-chat partner shows a gift
    // button, from TdApi.UserFullInfo
    // .giftSettings.showGiftButton
    // (slice 399): false is unknown
    // (no FullInfo yet) or no gift
    // button and renders nothing.
    // Positive-only. Display only.
    val showsGiftButton: Boolean = false,
    // Gift types the partner accepts,
    // from TdApi.UserFullInfo
    // .giftSettings.acceptedGiftTypes
    // (slice 478): bitmask 1/2/4/8/16
    // for unlimited/limited/upgraded/
    // channel/premium-subscription;
    // 0 is unknown or none accepted
    // and renders nothing.
    // Positive-only. Display only.
    val acceptedGiftTypeMask: Int = 0,
    // Direct-chat partner's Telegram
    // rating level, from TdApi
    // .UserFullInfo.rating.level
    // (slice 400): 0 is unknown (no
    // FullInfo yet) or unrated and
    // renders nothing. Positive-only;
    // the rating score itself is
    // never stored. Display only.
    val userRatingLevel: Int = 0,
    // Supergroup has a custom emoji
    // sticker set, from TdApi
    // .SupergroupFullInfo
    // .customEmojiStickerSetId
    // (slice 401): false is unknown
    // (no FullInfo yet) or no set and
    // renders nothing. Positive-only;
    // the set id itself is never
    // stored. Display only.
    val hasCustomEmojiStickerSet: Boolean = false,
    // Mention notifications turned
    // off for this chat, from TdApi
    // .ChatNotificationSettings
    // .disableMentionNotifications
    // when not using the default
    // (slice 402): false is unknown
    // or mentions still alert and
    // renders nothing. Positive-only.
    // Display only.
    val mentionAlertsOff: Boolean = false,
    // Pinned-message notifications
    // turned off for this chat, from
    // TdApi.ChatNotificationSettings
    // .disablePinnedMessageNotifications
    // when not using the default
    // (slice 403): false is unknown
    // or pinned messages still alert
    // and renders nothing.
    // Positive-only. Display only.
    val pinnedAlertsOff: Boolean = false,
    // Story notifications muted for
    // this chat, from TdApi
    // .ChatNotificationSettings
    // .muteStories when not using
    // the default (slice 404): false
    // is unknown or stories still
    // alert and renders nothing.
    // Positive-only. Display only.
    val storiesMuted: Boolean = false,
    // Notification previews hidden
    // for this chat, from TdApi
    // .ChatNotificationSettings
    // .showPreview when not using
    // the default (slice 405):
    // false is unknown or previews
    // still show and renders
    // nothing. Positive-only.
    // Display only.
    val previewHidden: Boolean = false,
    // Story posters hidden for
    // this chat, from TdApi
    // .ChatNotificationSettings
    // .showStoryPoster when not
    // using the default (slice
    // 407): false is unknown or
    // posters still show and
    // renders nothing.
    // Positive-only. Display only.
    val storyPosterHidden: Boolean = false,
    // Custom story notification
    // sound for this chat, from
    // TdApi.ChatNotificationSettings
    // .storySoundId when not using
    // the default (slice 408):
    // false is unknown or default
    // sound and renders nothing.
    // Positive-only. Display only.
    val hasCustomStorySound: Boolean = false,
    // Custom notification sound for
    // this chat, from TdApi
    // .ChatNotificationSettings
    // .soundId when not using the
    // default (slice 409): false is
    // unknown, default sound, or
    // sound-muted (soundId 0, tracked
    // separately) and renders
    // nothing. Positive-only.
    // Display only.
    val hasCustomSound: Boolean = false,
    // Custom mute expiry (epoch
    // seconds), from TdApi
    // .ChatNotificationSettings
    // .muteFor (time left, converted
    // at receipt) when not using the
    // default (slice 410): 0 is
    // unknown, default/scope mute,
    // or unmuted and renders
    // nothing; the badge alone does
    // not say for how long.
    // Positive-only. Display only.
    val muteUntilEpochSeconds: Long = 0L,
    // Partner birthdate code
    // (year * 10000 + month * 100
    // + day, year 0 when hidden),
    // from TdApi.UserFullInfo
    // .birthdate via the FullInfo
    // update (slice 411): 0 is
    // unknown or not shared and
    // renders nothing.
    // Positive-only. Display only.
    val birthdateCode: Int = 0,
    // Profile main tab code (0 unknown or
    // Posts, 1 gifts, 2 media, 3 files,
    // 4 links, 5 voice, 6 gifs, 7 music),
    // from TdApi.UserFullInfo.mainProfileTab
    // or TdApi.SupergroupFullInfo
    // .mainProfileTab via the FullInfo
    // updates (slice 384). Only deliberate
    // non-Posts tabs render. Display only.
    val mainProfileTabState: Int = 0,
    // Telegram scam/fake marking (0 none,
    // 1 scam, 2 fake): from TdApi.Supergroup
    // .verificationStatus via PresenceFlow, or
    // for a direct chat TdApi.User
    // .verificationStatus via UserCacheFlow
    // (slice 342). Basic groups stay 0.
    // Display only.
    val verificationWarningState: Int = 0,
    // Telegram restriction marking (0 none,
    // 1 restricted, 2 sensitive content): from
    // TdApi.Supergroup.restrictionInfo via
    // PresenceFlow, or for a direct chat
    // TdApi.User.restrictionInfo via
    // UserCacheFlow (slice 345). Basic groups
    // stay 0. Display only.
    val restrictionState: Int = 0,
    // Telegram Stars a general user must pay
    // per message sent here, from
    // TdApi.Supergroup.paidMessageStarCount
    // (kept live via PresenceFlow) or, for a
    // direct chat, TdApi.User
    // .paidMessageStarCount (kept live via
    // UserCacheFlow, slice 337). 0 means
    // sending is free. Display only.
    val paidMessageStarCount: Long = 0L,
    // Telegram Stars this direct-chat partner
    // must pay per message sent to the current
    // user, from TdApi.UserFullInfo
    // .incomingPaidMessageStarCount via
    // UpdateDispatchFlow (slice 464). 0 means
    // unknown or free. Display only.
    val incomingPaidMessageStarCount: Long = 0L,
    // True when this supergroup/channel auto-
    // translates its messages, from
    // TdApi.Supergroup.hasAutomaticTranslation,
    // kept live via PresenceFlow. Supergroups
    // only. Display only.
    val hasAutomaticTranslation: Boolean = false,
    // True when this supergroup/channel has a
    // linked discussion chat, from
    // TdApi.Supergroup.hasLinkedChat, kept live
    // via PresenceFlow. Supergroups only.
    // Display only.
    val hasLinkedChat: Boolean = false,
    // True when joining this supergroup/channel
    // needs admin approval, from
    // TdApi.Supergroup.joinByRequest, kept live
    // via PresenceFlow. Supergroups only.
    // Display only.
    val joinByRequest: Boolean = false,
    // True when users must join this supergroup
    // before sending messages to it, from
    // TdApi.Supergroup.joinToSendMessages, kept
    // live via PresenceFlow. Supergroups only.
    // Display only.
    val joinToSendMessages: Boolean = false,
    // True when this supergroup is tied to a
    // location (a nearby/location group), from
    // TdApi.Supergroup.hasLocation, kept live
    // via PresenceFlow. Supergroups only.
    // Display only.
    val hasLocation: Boolean = false,
    // True when this supergroup is a channel's
    // direct-messages group, from
    // TdApi.Supergroup.isDirectMessagesGroup,
    // kept live via PresenceFlow. Display only.
    val isDirectMessagesGroup: Boolean = false,
    // True when this supergroup is a broadcast
    // group, from TdApi.Supergroup.isBroadcastGroup,
    // kept live via PresenceFlow. Display only.
    val isBroadcastGroup: Boolean = false,
    // True when this supergroup/channel has a
    // direct messages group, from
    // TdApi.Supergroup.hasDirectMessagesGroup,
    // kept live via PresenceFlow. Display only.
    val hasDirectMessagesGroup: Boolean = false,
    // True when this forum supergroup shows topic
    // tabs, from TdApi.Supergroup.hasForumTabs,
    // kept live via PresenceFlow. Display only.
    val hasForumTabs: Boolean = false,
    // True when this direct-messages group is one
    // Joe administers, from TdApi.Supergroup
    // .isAdministeredDirectMessagesGroup, kept
    // live via PresenceFlow. Display only.
    val isAdministeredDirectMessagesGroup: Boolean = false,
    // True when posts in this channel/group are
    // signed with the sender's name, from
    // TdApi.Supergroup.signMessages, kept live
    // via PresenceFlow. Display only.
    val signMessages: Boolean = false,
    // True when sender names are shown on
    // messages in this group, from
    // TdApi.Supergroup.showMessageSender, kept
    // live via PresenceFlow. Display only.
    val showMessageSender: Boolean = false,
    // True when this forum group shows its topic
    // sidebar, from
    // TdApi.Supergroup.hasForumSidebar, kept
    // live via PresenceFlow. Display only.
    val hasForumSidebar: Boolean = false,
    // True when this supergroup enforces slow
    // mode, from
    // TdApi.Supergroup.isSlowModeEnabled, kept
    // live via PresenceFlow. Display only.
    val isSlowModeEnabled: Boolean = false,
    // Boost level of this supergroup/channel, from
    // TdApi.Supergroup.boostLevel, kept live via
    // PresenceFlow. 0 when unboosted. Display only.
    val boostLevel: Int = 0,
    // Member count of this group/channel, from
    // TdApi.Supergroup.memberCount or, for a basic
    // group, TdApi.BasicGroup.memberCount (slice
    // 349), kept live via PresenceFlow. 0 when
    // unknown. Display only.
    val memberCount: Int = 0,
    // Creation time (Unix seconds) of this
    // supergroup/channel, from TdApi.Supergroup.date,
    // kept live via PresenceFlow. 0 when unknown.
    // Display only.
    val supergroupCreatedDate: Int = 0,
    // Joe's own role in this group/channel, from
    // TdApi.Supergroup.status or, for a basic
    // group, TdApi.BasicGroup.status (slice 349):
    // 0 member or unknown, 1 administrator,
    // 2 creator, kept
    // live via PresenceFlow. Only admin/creator
    // render, so plain membership stays silent.
    // Display only.
    val myRoleState: Int = 0,
    // Slice 516: when Joe's own plain
    // membership ends, from TdApi
    // .ChatMemberStatusMember
    // .memberUntilDate in the same
    // status folds; 0 is unknown, not
    // a plain member, or permanent
    // and renders nothing, and a past
    // end renders nothing too.
    // Groups only. Display only.
    val myMemberUntilDate: Int = 0,
    // Basic-group state, from TdApi.BasicGroup
    // .isActive / .upgradedToSupergroupId
    // (slice 350), kept live via PresenceFlow:
    // 0 active, unknown or not a basic group,
    // 1 inactive, 2 upgraded to a supergroup.
    // Only inactive/upgraded render, so an
    // ordinary group stays silent. Display only.
    val basicGroupState: Int = 0,
    // Public @username of this chat, from
    // TdApi.Supergroup.usernames.activeUsernames
    // (PresenceFlow) or, for a direct chat,
    // TdApi.User.usernames.activeUsernames
    // (UserCacheFlow, slice 347); first active
    // name, no @. Empty for private groups/users
    // with no public handle. Display only.
    val publicUsername: String = "",
    // True when this chat/user holds a collectible
    // (Fragment) username, from TdApi.Usernames
    // .collectibleUsernames (slice 460), folded
    // by PresenceFlow / UserCacheFlow beside
    // publicUsername. False = unknown or none,
    // silent; the collectible names themselves
    // are never stored or shown. Display only.
    val hasCollectibleUsername: Boolean = false,
    // True when this chat/user holds a disabled
    // username, from TdApi.Usernames
    // .disabledUsernames (slice 461), folded
    // by PresenceFlow / UserCacheFlow beside
    // publicUsername. False = unknown or none,
    // silent; the disabled names themselves
    // are never stored or shown. Display only.
    val hasDisabledUsername: Boolean = false,
    // True when this chat/user holds a secondary
    // username, from TdApi.Usernames
    // .secondaryUsername (slice 462), folded
    // by PresenceFlow / UserCacheFlow beside
    // publicUsername. False = unknown or none,
    // silent; the secondary name itself is
    // never stored or shown. Display only.
    val hasSecondaryUsername: Boolean = false,
    // True when this chat/user carries a custom
    // bot-verification icon, from TdApi
    // .VerificationStatus
    // .botVerificationIconCustomEmojiId
    // (slice 463), folded by PresenceFlow /
    // UserCacheFlow. False = unknown or none,
    // silent; the emoji id itself is never
    // stored or shown. Display only.
    val hasBotVerificationIcon: Boolean = false,
    // IETF language tag of this direct chat's
    // user, from TdApi.User.languageCode
    // (UserCacheFlow, slice 348); in practice
    // reported for bot accounts. Empty when
    // TDLib reports none. Display only.
    val userLanguageCode: String = "",
    // Active-story state, from TdApi.Supergroup
    // .activeStoryState (PresenceFlow) or, for a
    // direct chat, TdApi.User.activeStoryState
    // (UserCacheFlow, slice 346), and kept live
    // by UpdateChatActiveStories. 0 none, 1 unread,
    // 2 read, 3 live. Live-only: populate carries
    // it over a refresh and it is deliberately not
    // persisted in ChatCache (a persisted unread
    // flag would go stale once the story is read
    // or expires). Display only; rendering it
    // never marks a story or message read.
    val activeStoryState: Int = 0,
    // True when this direct chat's user is marked
    // a close friend, from TdApi.User
    // .isCloseFriend, kept live via UserCacheFlow
    // (UpdateUser / GetUser replies). Display
    // only; never marks anything read.
    val isCloseFriend: Boolean = false,
    // True when this direct chat's user restricts
    // new chats from non-contacts, from TdApi.User
    // .restrictsNewChats, kept live via
    // UserCacheFlow. A warning to see before
    // opening/messaging. Display only.
    val restrictsNewChats: Boolean = false,
    // True when this direct chat's user is an
    // official Telegram support account, from
    // TdApi.User.isSupport, kept live via
    // UserCacheFlow. Helps tell real support from
    // an impostor. Display only.
    val isSupport: Boolean = false,
    // True when this direct chat's user is a
    // mutual contact (in Joe's contacts and Joe
    // in theirs), from TdApi.User.isMutualContact,
    // kept live via UserCacheFlow. Display only.
    val isMutualContact: Boolean = false,
    // True when this direct chat's user is in
    // Joe's contacts, from TdApi.User.isContact,
    // kept live via UserCacheFlow (slice 338).
    // The chat list shows it only when not also
    // mutual, so the two markers never stack.
    // Display only.
    val isContact: Boolean = false,
    // True when this direct chat's user is not
    // accessible (TdApi.User.haveAccess is
    // false): only minimal info is available and
    // no actions can be performed with them.
    // Kept live via UserCacheFlow (slice 339),
    // stored inverted so the false default means
    // accessible. A warning to see before
    // opening. Display only.
    val isInaccessibleUser: Boolean = false,
    // True when this direct chat's user (a bot)
    // is added to the attachment menu, from
    // TdApi.User.addedToAttachmentMenu, kept
    // live via UserCacheFlow (slice 340).
    // Display only; never marks anything read.
    val addedToAttachmentMenu: Boolean = false,
    // True when this direct chat's user is a
    // deleted account (TdApi.User.type is
    // UserTypeDeleted), kept live via
    // UserCacheFlow (slice 341). A warning to
    // see before opening: nobody is on the
    // other end. Display only.
    val isDeletedAccount: Boolean = false,
    // True when Telegram marks this chat verified
    // (verificationStatus.isVerified): for a
    // supergroup/channel via PresenceFlow, for a
    // direct chat via UserCacheFlow (slice 343).
    // The trust counterpart of the scam/fake
    // warning; unverified chats stay silent.
    // Display only; never marks anything read.
    val isVerified: Boolean = false,
    // True when this direct chat's user is a bot
    // (TdApi.User.type is UserTypeBot), kept live
    // via UserCacheFlow (slice 344). ChatType.BOT
    // is never assigned -- private chats all map
    // to DIRECT -- so without this a bot looked
    // like a person in the chat list. Display
    // only; never marks anything read.
    val isBot: Boolean = false,
    // True when this direct chat's bot can read
    // all group messages, not just ones addressed
    // to it (TdApi.UserTypeBot
    // .canReadAllGroupMessages), kept live via
    // UserCacheFlow (slice 413). Positive-only:
    // false is unknown, not a bot, or privacy
    // mode on, and renders nothing. Display
    // only; never marks anything read.
    val botReadsAllGroupMessages: Boolean = false,
    // True when this direct chat's bot can be
    // added to groups (TdApi.UserTypeBot
    // .canJoinGroups), kept live via
    // UserCacheFlow (slice 414). Positive-only:
    // false is unknown, not a bot, or direct
    // chat only, and renders nothing. Display
    // only; never marks anything read.
    val botCanJoinGroups: Boolean = false,
    // True when this direct chat's bot needs the
    // user's location to work (TdApi.UserTypeBot
    // .needLocation), kept live via UserCacheFlow
    // (slice 415). Positive-only: false is
    // unknown, not a bot, or no location needed,
    // and renders nothing. Display only; never
    // marks anything read or shares location.
    val botNeedsLocation: Boolean = false,
    // True when this direct chat's bot can connect
    // to a business account (TdApi.UserTypeBot
    // .canConnectToBusiness), kept live via
    // UserCacheFlow (slice 416). Positive-only:
    // false is unknown, not a bot, or no business
    // connection, and renders nothing. Display
    // only; never marks anything read or connects
    // anything.
    val botConnectsToBusiness: Boolean = false,
    // True when this direct chat's bot can manage
    // other bots (TdApi.UserTypeBot.canManageBots),
    // kept live via UserCacheFlow (slice 417).
    // Positive-only: false is unknown, not a bot,
    // or cannot manage bots, and renders nothing.
    // Display only; never marks anything read or
    // manages anything.
    val botCanManageBots: Boolean = false,
    // True when this direct chat's bot has topics
    // (TdApi.UserTypeBot.hasTopics), kept live via
    // UserCacheFlow (slice 418). Positive-only:
    // false is unknown, not a bot, or no topics,
    // and renders nothing. Display only; never
    // marks anything read or opens a topic.
    val botHasTopics: Boolean = false,
    // True when this direct chat's bot allows users
    // to create topics (TdApi.UserTypeBot
    // .allowsUsersToCreateTopics), kept live via
    // UserCacheFlow (slice 419). Positive-only:
    // false is unknown, not a bot, or topic creation
    // not allowed, and renders nothing. Display
    // only; never marks anything read or creates
    // a topic.
    val botAllowsTopicCreation: Boolean = false,
    // True when this direct chat's bot is a guard
    // bot (TdApi.UserTypeBot.isGuard), kept live
    // via UserCacheFlow (slice 420). Positive-only:
    // false is unknown, not a bot, or not a guard,
    // and renders nothing. Display only; never
    // marks anything read.
    val botIsGuard: Boolean = false,
    // True when this direct chat's bot supports
    // guest queries (TdApi.UserTypeBot
    // .supportsGuestQueries), kept live via
    // UserCacheFlow (slice 421). Positive-only:
    // false is unknown, not a bot, or no guest
    // queries, and renders nothing. Display
    // only; never marks anything read.
    val botSupportsGuestQueries: Boolean = false,
    // True when this direct chat's bot can be
    // added to the attachment menu (TdApi
    // .UserTypeBot.canBeAddedToAttachmentMenu),
    // kept live via UserCacheFlow (slice 422).
    // Positive-only: false is unknown, not a
    // bot, or cannot be added, and renders
    // nothing. Display only; never marks read.
    val botCanJoinAttachmentMenu: Boolean = false,
    // True when this direct chat's bot has a
    // topic sidebar (TdApi.UserTypeBot
    // .hasTopicSidebar), kept live via
    // UserCacheFlow (slice 423). Positive-only:
    // false is unknown, not a bot, or no topic
    // sidebar, and renders nothing. Display
    // only; never marks anything read.
    val botHasTopicSidebar: Boolean = false,
    // Monthly active users of this direct
    // chat's bot (TdApi.UserTypeBot
    // .activeUserCount), kept live via
    // UserCacheFlow (slice 424). Positive-
    // only: 0 is unknown, not a bot, or no
    // reported users, and renders nothing.
    // Display only; never marks anything read.
    val botActiveUserCount: Int = 0,
    // Inline-query placeholder of this direct
    // chat's bot (TdApi.UserTypeBot
    // .inlineQueryPlaceholder), kept live via
    // UserCacheFlow (slice 426). Positive-
    // only: empty is unknown, not a bot, or
    // no placeholder, and renders nothing.
    // Display only; never marks anything read.
    val botInlinePlaceholder: String = "",
    // Privacy-policy URL of this direct
    // chat's bot (TdApi.UserFullInfo
    // .botInfo.privacyPolicyUrl), kept live
    // via UpdateDispatchFlow (slice 427).
    // Positive-only: empty is unknown, not
    // a bot, or no policy, and renders
    // nothing. Display only; never marks
    // anything read, never fetches the URL.
    val botPrivacyPolicyUrl: String = "",
    // Slice 428: botInfo.managerBotUserId != 0;
    // positive-only, raw id never shown.
    val botHasManager: Boolean = false,
    // Slice 429: rating.isMaximumLevelReached;
    // positive-only, score never stored.
    val ratingAtMaximumLevel: Boolean = false,
    // Slice 430: pendingRating.level; positive-
    // only (0 = none/unknown), score never
    // stored, silent when equal to current level.
    val pendingRatingLevel: Int = 0,
    // Slice 466: pendingRatingDate epoch seconds;
    // positive-only (0 = none/unknown), shown
    // only beside a pending level. Display only.
    val pendingRatingDate: Int = 0,
    // Slice 492: progress toward the next
    // rating level as a percent (1..99),
    // derived at fold time from TdApi
    // .UserRating rating / currentLevelRating
    // / nextLevelRating; the scores
    // themselves are never stored.
    // Positive-only: 0 is unknown, unrated,
    // at the maximum, or no progress yet
    // and renders nothing. Display only.
    val ratingProgressPercent: Int = 0,
    // Slice 467: UserFullInfo.note presence
    // (your private note on this user);
    // positive-only, note text never stored.
    val hasUserNote: Boolean = false,
    // Slice 514: slices 433-437 botInfo flags
    // (hasMediaPreviews, canManageEmojiStatus,
    // menuButton, affiliateProgram and
    // verificationParameters presence) packed
    // into one mask; see BotInfoStateLabel.
    // Positive-only, display only; menu text/
    // url, program terms/IDs and verification
    // organization/icon/description are never
    // stored.
    val botInfoState: Int = 0,
    // Slice 511: botInfo
    // .verificationParameters
    // .canSetCustomDescription, in a
    // slot the revenue mask pack freed;
    // positive-only, organization/icon/
    // description never stored.
    val botCanSetVerificationDescription: Boolean = false,
    // Slice 438: botInfo.defaultGroup-
    // AdministratorRights presence;
    // positive-only, rights never stored.
    val botGroupAdminRights: Boolean = false,
    // Slice 439: botInfo.defaultChannel-
    // AdministratorRights presence;
    // positive-only, rights never stored.
    val botChannelAdminRights: Boolean = false,
    // Slice 440: botInfo.edit*Link presence;
    // positive-only, links never stored.
    val botCanEdit: Boolean = false,
    // Slice 441: botInfo.shortDescription;
    // positive-only, display only.
    val botShortDescription: String = "",
    // Slice 442: botInfo.commands size;
    // slice 482: a group's botCommands
    // total (basic/supergroup FullInfo).
    // Positive-only, display only.
    val botCommandCount: Int = 0,
    // Slice 443: botInfo.description;
    // positive-only, display only.
    val botDescription: String = "",
    // Slice 444: botInfo.photo presence;
    // positive-only, photo never stored.
    val botHasDescriptionPhoto: Boolean = false,
    // Slice 445: botInfo.animation presence;
    // positive-only, animation never stored.
    val botHasDescriptionAnimation: Boolean = false,
    // Slice 446: botInfo.canGetRevenue-
    // Statistics; positive-only, display.
    val botRevenueStatistics: Boolean = false,
    // Slice 447: botInfo webApp*Color x4
    // presence; positive-only, display.
    val botHasWebAppColors: Boolean = false,
    // Slice 448: Chat.photo.hasAnimation;
    // positive-only, display only.
    val hasAnimatedChatPhoto: Boolean = false,
    // Slice 465: Chat.photo.isPersonal (photo
    // the current user set for the contact);
    // positive-only, display only.
    val photoByYou: Boolean = false,
    // Slice 449: businessBotManageBar
    // .isBotPaused; positive-only, display.
    val businessBotPaused: Boolean = false,
    // Slice 450: textCompositionParameters
    // .fixText; positive-only, display.
    val textCompositionFixText: Boolean = false,
    // Slice 451: textCompositionParameters
    // .addEmojis; positive-only, display.
    val textCompositionAddEmojis: Boolean = false,
    // Slice 452: textCompositionParameters
    // .translateToLanguageCode, normalized;
    // empty = unknown / no translation.
    val aiTranslateLanguage: String = "",
    // Slice 458: textCompositionParameters
    // .styleName, normalized; empty = no style.
    val aiStyleName: String = "",
    // Slice 459: businessBotManageBar
    // .canBotReply == false while not
    // paused; positive-only, display.
    val businessBotCannotReply: Boolean = false,
    // True when this chat is the user's Saved Messages private chat.
    val isSavedMessages: Boolean = false,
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
    // Sender-set video start point in seconds
    // (TDLib MessageVideo.startTimestamp,
    // slice 584); 0 = from the beginning /
    // unknown / legacy cache. Display only.
    val videoStartTimestampSeconds: Int = 0,
    // Voice note already listened to (TDLib
    // MessageVoiceNote.isListened, slice 585);
    // false = unlistened / unknown / legacy
    // cache, so nothing claims either way
    // unless TDLib said listened. Display only;
    // never marks anything listened or read.
    val voiceNoteListened: Boolean = false,
    // Video note already viewed (TDLib
    // MessageVideoNote.isViewed, slice 586);
    // false = unviewed / unknown / legacy
    // cache, so nothing claims either way
    // unless TDLib said viewed. Display only;
    // never marks anything viewed or read.
    val videoNoteViewed: Boolean = false,
    // Video can stream before a full download
    // (TDLib Video.supportsStreaming, slice
    // 587); false = download-first / unknown /
    // legacy cache, so nothing claims either
    // way unless TDLib said streamable.
    // Display only; never starts playback.
    val videoSupportsStreaming: Boolean = false,
    // Video carries stickers (TDLib
    // Video.hasStickers, slice 588); false =
    // no stickers / unknown / legacy cache, so
    // nothing claims either way unless TDLib
    // said stickers. Display only.
    val videoHasStickers: Boolean = false,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    // Pin precision in meters (TDLib Location
    // .horizontalAccuracy, slice 583); 0 means
    // unknown / legacy cache, so no accuracy
    // is ever invented. Display only.
    val locationAccuracyMeters: Double = 0.0,
    // Live location (B3): total sharing window and seconds left
    // (0 expires = sharing ended); both 0 for a static pin.
    val livePeriodSeconds: Int = 0,
    val liveExpiresInSeconds: Int = 0,
    // Direction of travel in degrees (TDLib
    // LiveLocation.heading, slice 589); 0 =
    // unknown / legacy cache, so no heading is
    // ever invented. Display only.
    val liveHeadingDegrees: Int = 0,
    // Proximity-alert radius in meters (TDLib
    // LiveLocation.proximityAlertRadius, slice
    // 590); 0 = no alert / legacy cache, so no
    // alert is ever invented. Display only.
    val liveProximityRadiusMeters: Int = 0,
    // True once UpdateMessageLiveLocationViewed reports
    // someone viewed this outgoing live location.
    // Live-only: TdApi.Message has no such field, so a
    // history reload resets it, and it is deliberately
    // not persisted. Display only.
    val liveLocationViewed: Boolean = false,
    // Venue (C9): named place pinned at latitude/longitude;
    // both blank for a plain pin or live share.
    val venueTitle: String = "",
    val venueAddress: String = "",
    // Venue category from the places provider (Venue.type,
    // e.g. "restaurant"); blank when the sender's client
    // attached none. Display only.
    val venueType: String = "",
    val stickerEmoji: String = "",
    val isPremiumSticker: Boolean = false,
    val stickerSetId: Long = 0L,
    val replyToMessageId: Long = 0L,
    val replyToPreview: String = "",
    val isEdited: Boolean = false,
    val isPinned: Boolean = false,
    val reactions: List<MessageReactionSummary> = emptyList(),
    val canGetAddedReactions: Boolean = false,
    val paidReactors: List<PaidReactorSummary> = emptyList(),
    val forwardedFrom: String = "",
    val pollQuestion: String = "",
    val pollOptions: List<PollOption> = emptyList(),
    val pollIsAnonymous: Boolean = true,
    val pollIsClosed: Boolean = false,
    val pollTotalVoters: Int = 0,
    val pollIsQuiz: Boolean = false,
    val pollCorrectOptionIndex: Int = -1,
    val pollExplanation: String = "",
    val pollAllowsMultipleAnswers: Boolean = false,
    // True when voting is restricted to chat members
    // (TDLib Poll.membersOnly); display only.
    val pollMembersOnly: Boolean = false,
    // Why this user cannot vote (TDLib
    // Poll.voteRestrictionReason), encoded as "",
    // "country:<code>", "membership" or "other";
    // display only.
    val pollVoteRestriction: String = "",
    // Countries whose users may vote (TDLib
    // Poll.countryCodes), comma-joined ISO codes;
    // "" means every country may vote. Display only.
    val pollCountryCodes: String = "",
    // True when the vote can be changed after
    // voting (TDLib Poll.allowsRevoting,
    // slice 574); display only.
    val pollAllowsRevoting: Boolean = false,
    // True when the voter list can be seen
    // (TDLib Poll.canGetVoters, slice 575);
    // display only, never fetches voters.
    val pollCanGetVoters: Boolean = false,
    // True when poll results cannot be seen
    // yet (inverse of TDLib Poll.canSeeResults,
    // slice 576); stored inverted so legacy
    // caches default to not-hidden. Display
    // only.
    val pollResultsHidden: Boolean = false,
    // Unix time the poll closes (TDLib
    // Poll.closeDate, slice 577); 0 means no
    // scheduled close, so legacy caches never
    // claim one. Display only.
    val pollCloseDate: Int = 0,
    // True when TDLib says this user may add
    // an option (MessagePoll.canAddOption,
    // slice 579). False is not allowed /
    // unknown / legacy cache, so the add row
    // is never offered on a guess.
    val pollCanAddOption: Boolean = false,
    // Poll description text (MessagePoll
    // .description, slice 580); "" means
    // none / unknown / legacy cache, so no
    // description line is ever invented.
    // Display only.
    val pollDescription: String = "",
    // Kind of media attached to the poll itself
    // (MessagePoll.media, slice 581), e.g.
    // "photo"; "" means none / unknown /
    // legacy cache, so no line is invented.
    // Display only; never fetched or opened.
    val pollMediaKind: String = "",
    val checklistTitle: String = "",
    val checklistTasks: List<ChecklistTask> = emptyList(),
    val checklistOthersCanAddTasks: Boolean = false,
    val checklistCanAddTasks: Boolean = false,
    val checklistOthersCanMarkTasksAsDone: Boolean = false,
    val checklistCanMarkTasksAsDone: Boolean = false,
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
    // Stars the sender paid to send this message (TDLib
    // paidMessageStarCount); 0 for ordinary messages.
    val paidMessageStarCount: Long = 0L,
    // Times the sender boosted this chat (TDLib
    // senderBoostCount); 0 for ordinary senders.
    val senderBoostCount: Int = 0,
    // Fact-check note attached to the message (TDLib
    // factCheck): the note text and the country it applies
    // to; both blank when there is no fact check.
    val factCheckText: String = "",
    val factCheckCountryCode: String = "",
    // Inline bot that produced this message (TDLib
    // viaBotUserId, resolved to a username at extraction);
    // blank for ordinary messages or until resolved.
    val viaBotUsername: String = "",
    // True when this message @-mentions the signed-in user and
    // that mention is still unread (TDLib
    // containsUnreadMention); display only, never marks read.
    val containsUnreadMention: Boolean = false,
    // True when a poll the user created has votes not yet
    // seen (TDLib containsUnreadPollVotes); display only,
    // never marks read.
    val containsUnreadPollVotes: Boolean = false,
    // Restriction / sensitive-content flag (TDLib
    // restrictionInfo): reason text (blank when none) plus
    // the sensitive-content flag; display only.
    val restrictionReason: String = "",
    val hasSensitiveContent: Boolean = false,
    // Imported-message origin (TDLib importInfo): the original
    // sender name and original send date (epoch seconds) for
    // history imported from another app; blank/0 otherwise.
    val importedSenderName: String = "",
    val importedDateSeconds: Int = 0,
    // True when media-timestamp entities (e.g. "1:23" in a
    // caption) refer to this message's own media rather
    // than the replied-to message's (TDLib
    // hasTimestampedMedia); display only.
    val hasTimestampedMedia: Boolean = false,
    // Reactions on this message not yet seen (TDLib
    // unreadReactions count); 0 when none. Display only,
    // never marks anything read.
    val unreadReactionCount: Int = 0,
    // Seconds until this message auto-deletes (TDLib
    // autoDeleteIn); 0 when it never does. Display only.
    val autoDeleteInSeconds: Double = 0.0,
    // Business bot that sent this message (TDLib
    // senderBusinessBotUserId); 0 when sent directly.
    // Display only.
    val senderBusinessBotUserId: Long = 0L,
    // True when sent by a scheduled action while the
    // sender was offline, e.g. an away/greeting message
    // (TDLib isFromOffline); display only.
    val isFromOffline: Boolean = false,
    // False when the content is protected and cannot be
    // saved locally or copied (TDLib canBeSaved); display
    // only. Defaults true so existing callers stay savable.
    val canBeSaved: Boolean = true,
    // Non-zero when this message belongs to a media album
    // (grouped photos/videos/audio/documents; TDLib
    // mediaAlbumId, 0 = none); display only.
    val mediaAlbumId: Long = 0L,
    // True when a guest bot sent this message for someone
    // (TDLib guestBotCallerId present); display only.
    val hasGuestBotCaller: Boolean = false,
    // True when this is a suggested channel post paid for
    // in Telegram Stars / TON Grams (TDLib
    // isPaidStarSuggestedPost / isPaidGramSuggestedPost);
    // display only.
    val isPaidStarSuggestedPost: Boolean = false,
    val isPaidGramSuggestedPost: Boolean = false,
    // Suggested-post state (TDLib suggestedPostInfo):
    // "pending" / "approved" / "declined", empty when the
    // message is not a suggested post, plus its optional
    // Stars / Gram-hundredths price; display only.
    val suggestedPostState: String = "",
    val suggestedPostStarCount: Long = 0L,
    val suggestedPostGramCentCount: Long = 0L,
    // IETF language tag of the language this message can be
    // summarized in (TDLib summaryLanguageCode); empty when
    // no summary is available. Display only — requesting a
    // summary is not wired here.
    val summaryLanguageCode: String = "",
    // Seconds left before the self-destruct timer expires
    // (TDLib selfDestructIn); 0 when self-destruction
    // isn't scheduled yet. Display only.
    val selfDestructInSeconds: Double = 0.0,
    // True when TDLib carries ephemeral content for this
    // message (Message.ephemeralContent): content visible
    // only to the signed-in user, shown instead of the
    // regular content. Display only.
    val isEphemeral: Boolean = false,
    // Sender's user id when the sender is a user (0 for chat
    // senders / unknown): powers "Message <sender>" from a
    // group message's Options menu.
    val senderUserId: Long = 0L,
    // Bot invoices and payment receipts (Stars and fiat).
    val invoiceTitle: String = "",
    val invoiceDescription: String = "",
    val invoiceCurrency: String = "",
    val invoiceTotalAmount: Long = 0L,
    val invoiceIsTest: Boolean = false,
    // True when the seller needs a shipping address
    // at checkout (TDLib MessageInvoice.needShipping-
    // Address, slice 591); false = not needed /
    // legacy cache, so it is never invented.
    // Display only.
    val invoiceNeedShippingAddress: Boolean = false,
    val invoiceReceiptMessageId: Long = 0L,
    val paymentReceiptInvoiceChatId: Long = 0L,
    val paymentReceiptInvoiceMessageId: Long = 0L,
    val paymentReceiptIsRecurring: Boolean = false,
    val paymentReceiptIsFirstRecurring: Boolean = false,
    val hasSpoiler: Boolean = false,
    val isViewOnce: Boolean = false,
    val isExpiredMedia: Boolean = false,
    val storySenderChatId: Long = 0L,
    val storyId: Int = 0,
    // Send date, epoch seconds (TDLib Message.date); 0 when
    // unknown (local echo, legacy cache). Drives the date
    // dividers between days; display only.
    val dateSeconds: Int = 0,
    // True when this message is a channel post (TDLib
    // Message.isChannelPost), e.g. auto-forwarded into
    // a discussion group; display only, never marks
    // anything read.
    val isChannelPost: Boolean = false,
) {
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
)

data class StickerItem(
    val fileId: Int,
    val emoji: String = "",
    val filePath: String? = null,
    val setName: String = "",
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
