package com.teleflip.app.telegram

import com.teleflip.app.model.BlockedChatLabel
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.BoundedSet
import com.teleflip.app.model.ChatActionBarInfo
import com.teleflip.app.model.ChatDraft
import com.teleflip.app.model.ChatFolderPolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.CustomSoundLabel
import com.teleflip.app.model.CustomStorySoundLabel
import com.teleflip.app.model.MentionNotificationsLabel
import com.teleflip.app.model.MuteDurationLabel
import com.teleflip.app.model.MutedStoriesLabel
import com.teleflip.app.model.PinnedNotificationsLabel
import com.teleflip.app.model.PreviewHiddenLabel
import com.teleflip.app.model.StoryPosterHiddenLabel
import com.teleflip.app.model.TextCompositionLabel
import com.teleflip.app.model.VideoChatLabel
import com.teleflip.app.model.normalizeAiStyleName
import kotlinx.coroutines.flow.StateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Chat-model construction from TdApi.Chat snapshots: type/title/
 * avatar/mute/draft/pin/order resolution and the pending-chat
 * fold, plus the created-chat cache promotion. Extracted
 * verbatim from TelegramManager (CODE-01 slice 121);
 * TelegramManager keeps delegating stubs with the original
 * signatures (addOrUpdateChatForTesting included). Shared chat
 * state arrives by reference; TDLib sends go through the
 * tdClient provider with the manager as result handler, so
 * GetSupergroup/GetUser replies route exactly as before.
 */
@Suppress("LongParameterList")
class ChatModelFlow(
    private val supergroupToChatIdMap: BoundedCache<Long, Long>,
    private val forumCheckedSupergroups: BoundedSet<Long>,
    private val lastReadOutboxIds: BoundedCache<Long, Long>,
    private val chatIdToUserId: BoundedCache<Long, Long>,
    private val subscriberCache: BoundedCache<Long, Boolean>,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val pendingChats: MutableMap<Long, ChatModel>,
    private val fileReferenceIndex: FileReferenceIndex,
    private val chatDrafts: ConcurrentHashMap<Long, ChatDraft>,
    private val chatNotificationSettingsCache: BoundedCache<Long, TdApi.ChatNotificationSettings>,
    private val downloadedFilePaths: BoundedCache<Int, String>,
    private val avatarDownloadsInFlight: MutableSet<Int>,
    private val chatActions: StateFlow<Map<Long, String>>,
    private val chats: StateFlow<List<ChatModel>>,
    private val tdClient: () -> Client?,
    private val resultHandler: Client.ResultHandler,
    private val recordChatWallpaper: (Long, TdApi.ChatBackground?) -> Unit,
    private val recordChatTheme: (Long, TdApi.ChatTheme?) -> Unit,
    private val extractMessageTextForMessage: (TdApi.Message?) -> String,
    private val formatTime: (Long) -> String,
    private val localFilePath: (TdApi.File) -> String?,
    private val requestFileDownload: (Int, Int, Boolean) -> Unit,
    private val mainListPosition: (Array<TdApi.ChatPosition>) -> TdApi.ChatPosition?,
    private val isNotificationSettingsMuted: (TdApi.ChatNotificationSettings?, ChatType) -> Boolean,
    private val getPersistedMutedChatIds: () -> MutableSet<String>,
    private val persistChatMuted: (Long, Boolean) -> Unit,
    private val scheduleChatListFlush: () -> Unit,
    // Basic-group id map + once-per-session check set
    // (slice 349), mirroring the supergroup pair
    // above; defaults keep older constructions
    // compiling, the manager passes the shared ones.
    private val basicGroupToChatIdMap: BoundedCache<Long, Long> =
        BoundedCache(2048),
    private val checkedBasicGroups: BoundedSet<Long> =
        BoundedSet(2048),
    private val isPersistedChatMuted: (Long) -> Boolean = { chatId ->
        getPersistedMutedChatIds().contains(chatId.toString())
    },
    private val userChatIndex: UserChatIndex = UserChatIndex(),
    private val resolveCachedSenderName: (TdApi.MessageSender?) -> String = { "" },
) {
    private val suppressMutePersistence = ThreadLocal<Boolean>()

    fun addOrUpdatePublicSearchChat(chat: TdApi.Chat) {
        val previous = suppressMutePersistence.get()
        suppressMutePersistence.set(true)
        try {
            addOrUpdateChat(chat)
        } finally {
            if (previous == null) {
                suppressMutePersistence.remove()
            } else {
                suppressMutePersistence.set(previous)
            }
        }
    }

    fun cacheCreatedChat(chat: TdApi.Chat): ChatModel {
        addOrUpdateChat(chat)
        val model =
            synchronized(pendingChats) { pendingChats[chat.id] }
                ?: synchronized(chatMap) { chatMap[chat.id] }
                ?: chats.value.first { it.id == chat.id }
        synchronized(chatMap) {
            chatMap[model.id] = model
            val list = listOf(model) + chatMap.values.filter { it.id != model.id }
            chatMap.clear()
            list.forEach { chatMap[it.id] = it }
        }
        scheduleChatListFlush()
        return model
    }

    fun addOrUpdateChat(chat: TdApi.Chat) {
        if (chat.type is TdApi.ChatTypeSupergroup) {
            val supergroupType = chat.type as TdApi.ChatTypeSupergroup
            supergroupToChatIdMap[supergroupType.supergroupId] = chat.id
            // Channels included since slice 309: the
            // scam/fake warning lives on the same
            // Supergroup object as forum state, and
            // channels are where it matters most.
            // Still once per supergroup per session.
            if (forumCheckedSupergroups.add(supergroupType.supergroupId)) {
                tdClient()?.send(TdApi.GetSupergroup(supergroupType.supergroupId), resultHandler)
            }
        }
        if (chat.type is TdApi.ChatTypeBasicGroup) {
            val basicGroupType = chat.type as TdApi.ChatTypeBasicGroup
            basicGroupToChatIdMap[basicGroupType.basicGroupId] = chat.id
            // Member count and Joe's role live on
            // TdApi.BasicGroup, not TdApi.Chat, and
            // were never read (slice 349): a basic
            // group showed neither, unlike a
            // supergroup. Once per group per
            // session; UpdateBasicGroup keeps it
            // current.
            if (checkedBasicGroups.add(basicGroupType.basicGroupId)) {
                tdClient()?.send(TdApi.GetBasicGroup(basicGroupType.basicGroupId), resultHandler)
            }
        }
        lastReadOutboxIds[chat.id] = chat.lastReadOutboxMessageId
        recordChatWallpaper(chat.id, chat.background)
        recordChatTheme(chat.id, chat.theme)
        val title = chat.title.ifBlank { "Chat #${chat.id}" }
        val lastMsg = chat.lastMessage
        val lastMsgText = extractMessageTextForMessage(lastMsg)
        val timeStr = if (lastMsg != null) formatTime(lastMsg.date.toLong() * 1000) else ""

        val type =
            when (chat.type.constructor) {
                TdApi.ChatTypePrivate.CONSTRUCTOR, TdApi.ChatTypeSecret.CONSTRUCTOR -> ChatType.DIRECT
                TdApi.ChatTypeBasicGroup.CONSTRUCTOR -> ChatType.GROUP
                TdApi.ChatTypeSupergroup.CONSTRUCTOR -> if ((chat.type as TdApi.ChatTypeSupergroup).isChannel) ChatType.CHANNEL else ChatType.GROUP
                else -> ChatType.CHANNEL
            }

        var isPremium = false
        if (chat.type.constructor == TdApi.ChatTypePrivate.CONSTRUCTOR) {
            val privateUserId = (chat.type as TdApi.ChatTypePrivate).userId
            chatIdToUserId[chat.id] = privateUserId
            userChatIndex.index(chat.id, privateUserId)
            val cachedPremium = subscriberCache[privateUserId]
            if (cachedPremium != null) {
                isPremium = cachedPremium
            } else {
                tdClient()?.send(TdApi.GetUser(privateUserId), resultHandler)
            }
        }

        val letters =
            title.split(" ")
                .filter { it.isNotBlank() }
                .take(2)
                .map { it.first().uppercaseChar() }
                .joinToString("")
                .ifEmpty { "TG" }

        val photo = chat.photo
        val small = photo?.small
        var avatarPath: String? = null
        var avatarFileId = 0
        if (small != null) {
            avatarFileId = small.id
            val resolvedAvatar =
                localFilePath(small) ?: downloadedFilePaths[small.id]?.takeIf { File(it).isFile }
            if (resolvedAvatar != null) {
                avatarPath = resolvedAvatar
            } else if (small.local.canBeDownloaded && !small.local.isDownloadingActive) {
                // Avatars are decoration: lowest priority, no
                // pending-download record (that prefs set copy +
                // apply per chat was part of the startup storm),
                // and never twice for the same file.
                if (avatarDownloadsInFlight.add(small.id)) {
                    requestFileDownload(small.id, 1, false)
                }
            }
        }

        // The staged model is the newest known state: a snapshot
        // arriving inside the flush window must carry its pin/order
        // over, not reset them from a stale snapshot just because
        // the chat has not reached the live map yet.
        val existingModel = synchronized(pendingChats) { pendingChats[chat.id] } ?: chatMap[chat.id]
        val mainPosition = chat.positions?.let { mainListPosition(it) }
        // Snapshots can be stale: a GetChat response sent before a pin
        // toggle can arrive after the UpdateChatPosition that confirmed
        // it. A live model therefore keeps its pin/order; the snapshot
        // only initializes a chat with no live model yet. See ChatPinState.
        val isPinnedChat = resolveSnapshotPinned(existingModel?.isPinned, mainPosition?.isPinned)
        chat.notificationSettings?.let {
            chatNotificationSettingsCache[chat.id] = it
        }
        val isMutedChat =
            chat.notificationSettings?.let {
                isNotificationSettingsMuted(it, type)
            } ?: (existingModel?.isMuted ?: isPersistedChatMuted(chat.id))
        if (suppressMutePersistence.get() != true) {
            persistChatMuted(chat.id, isMutedChat)
        }
        val mentionAlertsOff =
            chat.notificationSettings?.let { MentionNotificationsLabel.isOff(it) } ?: (existingModel?.mentionAlertsOff ?: false)
        val pinnedAlertsOff =
            chat.notificationSettings?.let { PinnedNotificationsLabel.isOff(it) } ?: (existingModel?.pinnedAlertsOff ?: false)
        val storiesMuted =
            chat.notificationSettings?.let { MutedStoriesLabel.isMuted(it) } ?: (existingModel?.storiesMuted ?: false)
        val previewHidden =
            chat.notificationSettings?.let { PreviewHiddenLabel.isHidden(it) } ?: (existingModel?.previewHidden ?: false)
        val storyPosterHidden =
            chat.notificationSettings?.let { StoryPosterHiddenLabel.isHidden(it) } ?: (existingModel?.storyPosterHidden ?: false)
        val hasCustomStorySound =
            chat.notificationSettings?.let { CustomStorySoundLabel.isCustom(it) } ?: (existingModel?.hasCustomStorySound ?: false)
        val hasCustomSound =
            chat.notificationSettings?.let { CustomSoundLabel.isCustom(it) } ?: (existingModel?.hasCustomSound ?: false)
        val muteUntilEpochSeconds =
            chat.notificationSettings?.let { MuteDurationLabel.untilEpochSeconds(it) } ?: (existingModel?.muteUntilEpochSeconds ?: 0L)
        val cloudDraft = DraftFlow.fromTdDraft(chat.draftMessage)
        if (!cloudDraft.isEmpty && !chatDrafts.containsKey(chat.id)) {
            chatDrafts[chat.id] = cloudDraft
        }
        val draftStr = chatDrafts[chat.id]?.text ?: cloudDraft.text

        val existingPinnedIds = existingModel?.getEffectivePinnedMessageIds() ?: emptyList()
        val newModel =
            ChatModel(
                id = chat.id,
                isSecretChat = chat.type is TdApi.ChatTypeSecret,
                secretChatId = (chat.type as? TdApi.ChatTypeSecret)?.secretChatId ?: 0,
                title = title,
                lastMessage = lastMsgText,
                time = timeStr,
                unreadCount = chat.unreadCount,
                isMarkedUnread = chat.isMarkedAsUnread,
                chatType = type,
                avatarLetters = letters,
                isPinned = isPinnedChat,
                avatarPath = avatarPath,
                avatarFileId = avatarFileId,
                isPremium = isPremium,
                isMuted = isMutedChat,
                draftText = draftStr,
                pinnedMessageId = existingModel?.pinnedMessageId ?: existingPinnedIds.lastOrNull() ?: 0L,
                pinnedMessageIds = existingPinnedIds,
                // Folder assignment + archive state are app-side, not in
                // TdApi.Chat: a refresh must carry them over, or every
                // GetChat/updateNewChat silently un-files the chat from
                // its folder (Joe-reported Dec 9 2026: contacts assigned
                // to Personal vanished from the folder list as the list
                // re-fetched them while scrolling) and un-archives it.
                // Same carry-over pattern as pin/order above.
                folderName = existingModel?.folderName ?: "",
                folderPositions = ChatFolderPolicy.mergeFolderPositions(existingModel?.folderPositions ?: emptyMap(), chat.positions),
                isArchived = existingModel?.isArchived ?: false,
                // Forum state + chosen topic are app-side (from
                // TdApi.Supergroup / selectForumTopic), not in
                // TdApi.Chat: without carry-over every refresh
                // reset isForum/activeTopic and the chat fell back
                // to the flattened view mid-conversation.
                isForum = existingModel?.isForum ?: false,
                // Same supergroup-side carry-over as
                // isForum above (slice 309).
                verificationWarningState =
                    existingModel?.verificationWarningState ?: 0,
                restrictionState =
                    existingModel?.restrictionState ?: 0,
                paidMessageStarCount =
                    existingModel?.paidMessageStarCount ?: 0L,
                incomingPaidMessageStarCount = existingModel?.incomingPaidMessageStarCount ?: 0L,
                hasAutomaticTranslation =
                    existingModel?.hasAutomaticTranslation ?: false,
                hasLinkedChat =
                    existingModel?.hasLinkedChat ?: false,
                joinByRequest =
                    existingModel?.joinByRequest ?: false,
                joinToSendMessages =
                    existingModel?.joinToSendMessages ?: false,
                hasLocation =
                    existingModel?.hasLocation ?: false,
                isDirectMessagesGroup =
                    existingModel?.isDirectMessagesGroup ?: false,
                isBroadcastGroup =
                    existingModel?.isBroadcastGroup ?: false,
                hasDirectMessagesGroup =
                    existingModel?.hasDirectMessagesGroup ?: false,
                hasForumTabs = existingModel?.hasForumTabs ?: false, botInlinePlaceholder = existingModel?.botInlinePlaceholder ?: "",
                isAdministeredDirectMessagesGroup =
                    existingModel?.isAdministeredDirectMessagesGroup ?: false,
                signMessages = existingModel?.signMessages ?: false, botCommandCount = existingModel?.botCommandCount ?: 0,
                showMessageSender =
                    existingModel?.showMessageSender ?: false,
                hasForumSidebar =
                    existingModel?.hasForumSidebar ?: false,
                isSlowModeEnabled =
                    existingModel?.isSlowModeEnabled ?: false,
                boostLevel = existingModel?.boostLevel ?: 0, botPrivacyPolicyUrl = existingModel?.botPrivacyPolicyUrl ?: "",
                memberCount = existingModel?.memberCount ?: 0, botHasManager = existingModel?.botHasManager ?: false,
                supergroupCreatedDate = existingModel?.supergroupCreatedDate ?: 0, pendingRatingLevel = existingModel?.pendingRatingLevel ?: 0,
                pendingRatingDate = existingModel?.pendingRatingDate ?: 0, hasUserNote = existingModel?.hasUserNote ?: false,
                ratingProgressPercent = existingModel?.ratingProgressPercent ?: 0,
                myRoleState = existingModel?.myRoleState ?: 0, myMemberUntilDate = existingModel?.myMemberUntilDate ?: 0,
                isMember = existingModel?.isMember ?: true,
                ratingAtMaximumLevel = existingModel?.ratingAtMaximumLevel ?: false,
                basicGroupState = existingModel?.basicGroupState ?: 0, botInfoState = existingModel?.botInfoState ?: 0,
                publicUsername = existingModel?.publicUsername ?: "", hasCollectibleUsername = existingModel?.hasCollectibleUsername ?: false,
                hasDisabledUsername = existingModel?.hasDisabledUsername ?: false, hasSecondaryUsername = existingModel?.hasSecondaryUsername ?: false,
                hasBotVerificationIcon = existingModel?.hasBotVerificationIcon ?: false,
                userLanguageCode = existingModel?.userLanguageCode ?: "",
                // Live-only (UpdateChatActiveStories);
                // carry over so a refresh does not wipe
                // the last reported story state.
                activeStoryState = existingModel?.activeStoryState ?: 0,
                botCanSetVerificationDescription = existingModel?.botCanSetVerificationDescription ?: false,
                botGroupAdminRights = existingModel?.botGroupAdminRights ?: false, botShortDescription = existingModel?.botShortDescription ?: "",
                botDescription = existingModel?.botDescription ?: "", botHasDescriptionPhoto = existingModel?.botHasDescriptionPhoto ?: false,
                botChannelAdminRights = existingModel?.botChannelAdminRights ?: false, botCanEdit = existingModel?.botCanEdit ?: false,
                // User-side flag (TdApi.User), not in
                // TdApi.Chat: carry over like the
                // supergroup fields above.
                isCloseFriend = existingModel?.isCloseFriend ?: false, botCanJoinAttachmentMenu = existingModel?.botCanJoinAttachmentMenu ?: false,
                restrictsNewChats = existingModel?.restrictsNewChats ?: false, botHasTopicSidebar = existingModel?.botHasTopicSidebar ?: false,
                isSupport = existingModel?.isSupport ?: false, botSupportsGuestQueries = existingModel?.botSupportsGuestQueries ?: false,
                isMutualContact = existingModel?.isMutualContact ?: false, botActiveUserCount = existingModel?.botActiveUserCount ?: 0,
                isContact = existingModel?.isContact ?: false, botCanManageBots = existingModel?.botCanManageBots ?: false,
                isInaccessibleUser = existingModel?.isInaccessibleUser ?: false, botHasTopics = existingModel?.botHasTopics ?: false,
                addedToAttachmentMenu = existingModel?.addedToAttachmentMenu ?: false, botAllowsTopicCreation = existingModel?.botAllowsTopicCreation ?: false,
                isDeletedAccount = existingModel?.isDeletedAccount ?: false, botIsGuard = existingModel?.botIsGuard ?: false,
                isVerified = existingModel?.isVerified ?: false, botCanJoinGroups = existingModel?.botCanJoinGroups ?: false,
                isBot = existingModel?.isBot ?: false, botReadsAllGroupMessages = existingModel?.botReadsAllGroupMessages ?: false,
                activeTopicId = existingModel?.activeTopicId ?: 0L, botNeedsLocation = existingModel?.botNeedsLocation ?: false,
                activeTopicName = existingModel?.activeTopicName ?: "", botConnectsToBusiness = existingModel?.botConnectsToBusiness ?: false,
                order = resolveSnapshotOrder(existingModel?.order, mainPosition?.order),
                lastMessageDate = lastMsg?.date?.toLong() ?: existingModel?.lastMessageDate ?: 0L,
                lastMessageId = lastMsg?.id ?: existingModel?.lastMessageId ?: 0L,
                lastReadInboxMessageId = chat.lastReadInboxMessageId,
                selfDestructTimerSec = chat.messageAutoDeleteTime,
                canBeDeletedOnlyForSelf = chat.canBeDeletedOnlyForSelf,
                canBeDeletedForAllUsers = chat.canBeDeletedForAllUsers,
                activeChatAction = chatActions.value[chat.id] ?: existingModel?.activeChatAction ?: "",
                unreadMentionCount = chat.unreadMentionCount,
                unreadReactionCount = chat.unreadReactionCount,
                unreadPollVoteCount = chat.unreadPollVoteCount,
                hasScheduledMessages = chat.hasScheduledMessages,
                hasProtectedContent = chat.hasProtectedContent,
                viewAsTopics = chat.viewAsTopics, botHasDescriptionAnimation = existingModel?.botHasDescriptionAnimation ?: false,
                isTranslatable = chat.isTranslatable, botRevenueStatistics = existingModel?.botRevenueStatistics ?: false,
                hasWelcomeMessages = chat.hasWelcomeMessages, welcomeMessageCount = if (chat.hasWelcomeMessages) existingModel?.welcomeMessageCount ?: 0 else 0,
                botHasWebAppColors = existingModel?.botHasWebAppColors ?: false,
                cannotBeReported = !chat.canBeReported,
                defaultDisableNotification = chat.defaultDisableNotification,
                blockListState = blockListStateOf(chat.blockList),
                videoChatState = videoChatStateOf(chat.videoChat), videoChatHasDefaultParticipant = videoChatHasDefaultParticipantOf(chat.videoChat),
                pendingJoinRequestCount =
                    chat.pendingJoinRequests?.totalCount ?: 0,
                hasEmojiStatus = chat.emojiStatus != null, emojiStatusExpirationDate = chat.emojiStatus?.expirationDate ?: 0,
                hasAnimatedChatPhoto = chat.photo?.hasAnimation == true,
                businessBotPaused = chat.businessBotManageBar?.isBotPaused == true, photoByYou = chat.photo?.isPersonal == true,
                businessBotCannotReply =
                    chat.businessBotManageBar?.let { !it.isBotPaused && !it.canBotReply } == true,
                hasReplyKeyboard =
                    chat.replyMarkupMessageId != 0L,
                hasGiftColors = chat.upgradedGiftColors != null, hasProfileAccentColor = chat.profileAccentColorId != -1,
                hasEmojiBackground =
                    chat.backgroundCustomEmojiId != 0L ||
                        chat.profileBackgroundCustomEmojiId != 0L,
                hasBusinessBotManageBar =
                    chat.businessBotManageBar != null,
                actionBarState = chatActionBarState(chat.actionBar),
                actionBarInfo = chatActionBarInfo(chat.actionBar),
                hasTextComposition =
                    chat.textCompositionParameters != null,
                textCompositionFixText =
                    chat.textCompositionParameters?.fixText == true,
                textCompositionAddEmojis =
                    chat.textCompositionParameters?.addEmojis == true,
                aiTranslateLanguage =
                    TextCompositionLabel.normalizeLanguage(
                        chat.textCompositionParameters?.translateToLanguageCode,
                    ),
                aiStyleName =
                    normalizeAiStyleName(
                        chat.textCompositionParameters?.styleName,
                    ),
                availableReactionsState =
                    availableReactionsStateOf(
                        chat.availableReactions,
                    ),
                hasMessageSenderChoice =
                    chat.messageSenderId != null,
                messageSenderInfo =
                    extractMessageSenderIdentity(
                        sender = chat.messageSenderId,
                        existingModel = existingModel,
                        targetChatId = chat.id,
                        fallbackChatTitle = chat.title.orEmpty(),
                        resolveCachedSenderName = resolveCachedSenderName,
                    ).toInfoOrNull(),
                // Live-only (UpdateChatOnlineMemberCount);
                // carry over so a refresh does not wipe
                // the last reported count.
                onlineMemberCount =
                    existingModel?.onlineMemberCount ?: 0,
                isReadOnlyGroup =
                    readOnlyGroupOf(type, chat.permissions),
                isTextOnlyGroup =
                    textOnlyGroupOf(type, chat.permissions),
                isReactionsOffGroup =
                    reactionsOffGroupOf(type, chat.permissions),
                isLinkPreviewsOffGroup =
                    linkPreviewsOffGroupOf(type, chat.permissions),
                isPinningOffGroup = pinningOffGroupOf(type, chat.permissions), businessAwayState = existingModel?.businessAwayState ?: 0,
                isInvitesOffGroup =
                    invitesOffGroupOf(type, chat.permissions),
                isOtherMessagesOffGroup =
                    otherMessagesOffGroupOf(type, chat.permissions),
                isPollsOffGroup =
                    pollsOffGroupOf(type, chat.permissions),
                isInfoLockedGroup =
                    infoLockedGroupOf(type, chat.permissions),
                isTopicsLockedGroup =
                    topicsLockedGroupOf(
                        type,
                        (existingModel?.isForum ?: false) ||
                            chat.viewAsTopics,
                        chat.permissions,
                    ),
                isTagEditableGroup =
                    tagEditableGroupOf(type, chat.permissions),
                // SecretChat-side state (TdApi.SecretChat), not in TdApi.Chat: carry over so a refresh does not wipe it.
                secretChatState = existingModel?.secretChatState ?: 0, userRatingLevel = existingModel?.userRatingLevel ?: 0,
                birthdateCode = existingModel?.birthdateCode ?: 0, secretChatOrigin = existingModel?.secretChatOrigin ?: 0,
                secretChatLayer = existingModel?.secretChatLayer ?: 0,
                // FullInfo-side flags, not in TdApi.Chat: carry over so a refresh does not wipe the last reported state.
                hasHiddenMembers = existingModel?.hasHiddenMembers ?: false, canGetRevenueStatistics = existingModel?.canGetRevenueStatistics ?: false,
                hasAggressiveAntiSpamEnabled = existingModel?.hasAggressiveAntiSpamEnabled ?: false, botVerified = existingModel?.botVerified ?: false,
                botVerificationDescription = existingModel?.botVerificationDescription ?: "",
                usesUnofficialApp = existingModel?.usesUnofficialApp ?: false, canGetStatistics = existingModel?.canGetStatistics ?: false,
                canToggleAggressiveAntiSpam = existingModel?.canToggleAggressiveAntiSpam ?: false, hasPersonalChat = existingModel?.hasPersonalChat ?: false,
                canGetStarRevenueStatistics = existingModel?.canGetStarRevenueStatistics ?: false, hasSharedTheme = existingModel?.hasSharedTheme ?: false,
                canEnablePaidReaction = existingModel?.canEnablePaidReaction ?: false, basicGroupCreatedByYou = existingModel?.basicGroupCreatedByYou ?: false,
                canEnablePaidMessages = existingModel?.canEnablePaidMessages ?: false, setChatBackground = existingModel?.setChatBackground ?: false,
                groupInCommonCount = existingModel?.groupInCommonCount ?: 0, canSetStickerSet = existingModel?.canSetStickerSet ?: false,
                hasPinnedStories = existingModel?.hasPinnedStories ?: false, canSetLocation = existingModel?.canSetLocation ?: false,
                hasPostedToProfileStories = existingModel?.hasPostedToProfileStories ?: false, unrestrictBoostCount = existingModel?.unrestrictBoostCount ?: 0,
                wasUpgradedFromBasicGroup = existingModel?.wasUpgradedFromBasicGroup ?: false, administratorCount = existingModel?.administratorCount ?: 0,
                canHaveSponsoredMessages = existingModel?.canHaveSponsoredMessages ?: false, hasPaidMediaAllowed = existingModel?.hasPaidMediaAllowed ?: false,
                canHideMembers = existingModel?.canHideMembers ?: false, hasTonWalletCard = existingModel?.hasTonWalletCard ?: false,
                businessInfoState = existingModel?.businessInfoState ?: 0,
                businessStartPageTitle = existingModel?.businessStartPageTitle ?: "",
                businessStartPageMessage = existingModel?.businessStartPageMessage ?: "",
                businessOpeningHoursState = existingModel?.businessOpeningHoursState ?: 0,
                businessOpeningHoursTimeZoneId = existingModel?.businessOpeningHoursTimeZoneId ?: "",
                businessLocationState = existingModel?.businessLocationState ?: 0,
                hasPublicPhoto = existingModel?.hasPublicPhoto ?: false, businessGreetingState = existingModel?.businessGreetingState ?: 0,
                isInCommunity = existingModel?.isInCommunity ?: false, restrictedCount = existingModel?.restrictedCount ?: 0,
                giftCount = existingModel?.giftCount ?: 0, hasGuardBot = existingModel?.hasGuardBot ?: false, canSendGift = existingModel?.canSendGift ?: false,
                myBoostCount = existingModel?.myBoostCount ?: 0, bannedCount = existingModel?.bannedCount ?: 0, pinnedAlertsOff = pinnedAlertsOff,
                hasCustomEmojiStickerSet = existingModel?.hasCustomEmojiStickerSet ?: false, mentionAlertsOff = mentionAlertsOff, storiesMuted = storiesMuted,
                hasPersonalPhoto = existingModel?.hasPersonalPhoto ?: false, showsGiftButton = existingModel?.showsGiftButton ?: false,
                acceptedGiftTypeMask = existingModel?.acceptedGiftTypeMask ?: 0,
                sponsoredMessagesEnabled = existingModel?.sponsoredMessagesEnabled ?: false, mainProfileTabState = existingModel?.mainProfileTabState ?: 0,
                voiceNotesRestricted = existingModel?.voiceNotesRestricted ?: false, privateForwards = existingModel?.privateForwards ?: false,
                privateCalls = existingModel?.privateCalls ?: false, phonePrivacyException = existingModel?.phonePrivacyException ?: false,
                cannotBeCalled = existingModel?.cannotBeCalled ?: false, memberListUnavailable = existingModel?.memberListUnavailable ?: false,
                noVideoCalls = existingModel?.noVideoCalls ?: false, hasProfileAudio = existingModel?.hasProfileAudio ?: false, hasCustomSound = hasCustomSound,
                previewHidden = previewHidden, storyPosterHidden = storyPosterHidden, hasCustomStorySound = hasCustomStorySound,
                muteUntilEpochSeconds = muteUntilEpochSeconds, historyVisibleToNewMembers = existingModel?.historyVisibleToNewMembers ?: false,
                hasGroupStickerSet = existingModel?.hasGroupStickerSet ?: false, revenueState = existingModel?.revenueState ?: 0,
                hasPrimaryInviteLink = existingModel?.hasPrimaryInviteLink ?: false,
                hasPaidInviteLink = existingModel?.hasPaidInviteLink ?: false,
                inviteLinkExpirationDate = existingModel?.inviteLinkExpirationDate ?: 0,
                inviteLinkExpiredMemberCount = existingModel?.inviteLinkExpiredMemberCount ?: 0,
                isHiddenInCommunity = existingModel?.isHiddenInCommunity ?: false,
                communityHistoryHidden = existingModel?.communityHistoryHidden ?: false,
                communityAddChatRequestCount = existingModel?.communityAddChatRequestCount ?: 0,
            )

        synchronized(pendingChats) {
            pendingChats[chat.id] = newModel
        }
        fileReferenceIndex.indexChatAvatar(chat.id, avatarFileId)
        scheduleChatListFlush()
    }
}

/** BlockedChatLabel code for a TDLib block list. */
internal fun blockListStateOf(blockList: TdApi.BlockList?): Int =
    when (blockList) {
        is TdApi.BlockListMain -> BlockedChatLabel.MAIN
        is TdApi.BlockListStories -> BlockedChatLabel.STORIES
        else -> BlockedChatLabel.NONE
    }

/** VideoChatLabel code for a TDLib video chat. */
internal fun videoChatStateOf(videoChat: TdApi.VideoChat?): Int =
    when {
        videoChat == null || videoChat.groupCallId == 0 ->
            VideoChatLabel.NONE
        videoChat.hasParticipants -> VideoChatLabel.LIVE
        else -> VideoChatLabel.EMPTY
    }

/** True when an existing video chat has a default participant. */
internal fun videoChatHasDefaultParticipantOf(vc: TdApi.VideoChat?): Boolean = vc != null && vc.groupCallId != 0 && vc.defaultParticipantId != null

/**
 * Maps a TDLib chat action bar to structured
 * metadata for the in-chat action banner. Shared by
 * populate and UpdateChatActionBar dispatch.
 */
internal fun chatActionBarInfo(bar: TdApi.ChatActionBar?): ChatActionBarInfo? =
    when (bar) {
        is TdApi.ChatActionBarReportSpam ->
            ChatActionBarInfo(
                state = 1,
                canUnarchive = bar.canUnarchive,
            )
        is TdApi.ChatActionBarAddContact ->
            ChatActionBarInfo(state = 2)
        is TdApi.ChatActionBarSharePhoneNumber ->
            ChatActionBarInfo(state = 3)
        is TdApi.ChatActionBarReportAddBlock ->
            ChatActionBarInfo(
                state = 4,
                canUnarchive = bar.canUnarchive,
            )
        is TdApi.ChatActionBarInviteMembers ->
            ChatActionBarInfo(state = 5)
        is TdApi.ChatActionBarJoinRequest ->
            ChatActionBarInfo(
                state = 6,
                joinRequestTitle = bar.title.orEmpty(),
                joinRequestIsChannel = bar.isChannel,
                joinRequestDate = bar.requestDate,
            )
        is TdApi.ChatActionBarBotInvite ->
            ChatActionBarInfo(
                state = 7,
                canUnarchive = bar.canUnarchive,
                botInviterUserId = bar.inviterUserId,
                botOwnerUserId = bar.ownerUserId,
            )
        else -> null
    }

/**
 * Maps a TDLib chat action bar to the model's
 * actionBarState code (see ChatModel). Shared by
 * populate and UpdateChatActionBar dispatch.
 */
internal fun chatActionBarState(bar: TdApi.ChatActionBar?): Int = chatActionBarInfo(bar)?.state ?: 0

/**
 * Maps TDLib available reactions to the model's
 * availableReactionsState code (see ChatModel).
 * Shared by populate and
 * UpdateChatAvailableReactions dispatch.
 */
internal fun availableReactionsStateOf(reactions: TdApi.ChatAvailableReactions?): Int =
    when (reactions) {
        is TdApi.ChatAvailableReactionsSome ->
            if (reactions.reactions.isNullOrEmpty()) 2 else 1
        else -> 0
    }

/**
 * True when a group chat's permissions bar the
 * signed-in user from sending basic messages
 * (see ChatModel.isReadOnlyGroup). Channels are
 * excluded: they would tag every broadcast the
 * user does not own. Shared by populate and
 * UpdateChatPermissions dispatch.
 */
internal fun readOnlyGroupOf(
    type: ChatType,
    permissions: TdApi.ChatPermissions?,
): Boolean =
    type == ChatType.GROUP &&
        permissions?.canSendBasicMessages == false

/**
 * True when a group chat's permissions allow
 * basic messages but bar every media kind
 * (see ChatModel.isTextOnlyGroup). A read-only
 * group is not text-only: basic messages must
 * be allowed. Channels are excluded for the
 * same reason as readOnlyGroupOf. Shared by
 * populate and UpdateChatPermissions dispatch.
 */
internal fun textOnlyGroupOf(
    type: ChatType,
    permissions: TdApi.ChatPermissions?,
): Boolean =
    type == ChatType.GROUP &&
        permissions != null &&
        permissions.canSendBasicMessages &&
        !permissions.canSendAudios &&
        !permissions.canSendDocuments &&
        !permissions.canSendPhotos &&
        !permissions.canSendVideos &&
        !permissions.canSendVideoNotes &&
        !permissions.canSendVoiceNotes

/**
 * True when a group chat's permissions bar
 * reacting to messages while basic messages
 * are allowed (see ChatModel.isReactionsOffGroup).
 * A read-only group is not reactions-off: basic
 * messages must be allowed, so the marker never
 * piles onto the read-only one. Channels are
 * excluded; their reaction availability rides
 * availableReactions. Shared by populate and
 * UpdateChatPermissions dispatch.
 */
internal fun reactionsOffGroupOf(
    type: ChatType,
    permissions: TdApi.ChatPermissions?,
): Boolean =
    type == ChatType.GROUP &&
        permissions != null &&
        permissions.canSendBasicMessages &&
        !permissions.canReactToMessages

/**
 * True when a group chat's permissions bar
 * adding link previews while basic messages
 * are allowed (see ChatModel.isLinkPreviewsOffGroup).
 * A read-only group is not link-previews-off:
 * basic messages must be allowed, so the marker
 * never piles onto the read-only one. Channels
 * are excluded for the same reason as
 * readOnlyGroupOf. Shared by populate and
 * UpdateChatPermissions dispatch.
 */
internal fun linkPreviewsOffGroupOf(
    type: ChatType,
    permissions: TdApi.ChatPermissions?,
): Boolean =
    type == ChatType.GROUP &&
        permissions != null &&
        permissions.canSendBasicMessages &&
        !permissions.canAddLinkPreviews

/**
 * True when a group chat's permissions bar
 * pinning messages while basic messages are
 * allowed (see ChatModel.isPinningOffGroup).
 * A read-only group is not pinning-off: basic
 * messages must be allowed, so the marker
 * never piles onto the read-only one. Channels
 * are excluded for the same reason as
 * readOnlyGroupOf. Shared by populate and
 * UpdateChatPermissions dispatch.
 */
internal fun pinningOffGroupOf(
    type: ChatType,
    permissions: TdApi.ChatPermissions?,
): Boolean =
    type == ChatType.GROUP &&
        permissions != null &&
        permissions.canSendBasicMessages &&
        !permissions.canPinMessages

/**
 * True when a group chat's permissions bar
 * inviting users while basic messages are
 * allowed (see ChatModel.isInvitesOffGroup).
 * A read-only group is not invites-off: basic
 * messages must be allowed, so the marker
 * never piles onto the read-only one. Channels
 * are excluded for the same reason as
 * readOnlyGroupOf. Shared by populate and
 * UpdateChatPermissions dispatch.
 */
internal fun invitesOffGroupOf(
    type: ChatType,
    permissions: TdApi.ChatPermissions?,
): Boolean =
    type == ChatType.GROUP &&
        permissions != null &&
        permissions.canSendBasicMessages &&
        !permissions.canInviteUsers

/**
 * True when a group chat's permissions bar
 * sending animations, games, stickers and
 * dice and using inline bots while basic
 * messages are allowed (see
 * ChatModel.isOtherMessagesOffGroup). A
 * read-only group is not other-messages-off:
 * basic messages must be allowed, so the
 * marker never piles onto the read-only one.
 * Channels are excluded for the same reason
 * as readOnlyGroupOf. Shared by populate and
 * UpdateChatPermissions dispatch.
 */
internal fun otherMessagesOffGroupOf(
    type: ChatType,
    permissions: TdApi.ChatPermissions?,
): Boolean =
    type == ChatType.GROUP &&
        permissions != null &&
        permissions.canSendBasicMessages &&
        !permissions.canSendOtherMessages

/**
 * True when a group chat's permissions bar
 * sending polls while basic messages are
 * allowed (see ChatModel.isPollsOffGroup). A
 * read-only group is not polls-off: basic
 * messages must be allowed, so the marker
 * never piles onto the read-only one.
 * Channels are excluded for the same reason
 * as readOnlyGroupOf. Shared by populate and
 * UpdateChatPermissions dispatch.
 */
internal fun pollsOffGroupOf(
    type: ChatType,
    permissions: TdApi.ChatPermissions?,
): Boolean =
    type == ChatType.GROUP &&
        permissions != null &&
        permissions.canSendBasicMessages &&
        !permissions.canSendPolls

/**
 * True when a group chat's permissions bar
 * changing the group's name, photo or
 * description while basic messages are
 * allowed (see ChatModel.isInfoLockedGroup).
 * A read-only group is not info-locked:
 * basic messages must be allowed, so the
 * marker never piles onto the read-only
 * one. Channels are excluded for the same
 * reason as readOnlyGroupOf. Shared by
 * populate and UpdateChatPermissions
 * dispatch.
 */
internal fun infoLockedGroupOf(
    type: ChatType,
    permissions: TdApi.ChatPermissions?,
): Boolean =
    type == ChatType.GROUP &&
        permissions != null &&
        permissions.canSendBasicMessages &&
        !permissions.canChangeInfo

/**
 * True when a forum group's permissions bar
 * creating new topics while basic messages
 * are allowed (see ChatModel.isTopicsLockedGroup).
 * Forum state gates it: a plain group has no
 * topics, so canCreateTopics false there is
 * not a restriction worth marking. A read-only
 * group is not topics-locked: basic messages
 * must be allowed, so the marker never piles
 * onto the read-only one. Channels are
 * excluded for the same reason as
 * readOnlyGroupOf. Shared by populate and
 * UpdateChatPermissions dispatch.
 */
internal fun topicsLockedGroupOf(
    type: ChatType,
    isForum: Boolean,
    permissions: TdApi.ChatPermissions?,
): Boolean =
    type == ChatType.GROUP &&
        isForum &&
        permissions != null &&
        permissions.canSendBasicMessages &&
        !permissions.canCreateTopics

/**
 * True when a group's permissions allow Joe to
 * edit his own member tag (see
 * ChatModel.isTagEditableGroup). Positive-only:
 * canEditTag false is the ordinary case, so
 * marking it would tag nearly every group.
 * Independent of canSendBasicMessages -- tag
 * editing is not sending, so a read-only group
 * can still allow it. Channels are excluded
 * for the same reason as readOnlyGroupOf.
 * Shared by populate and
 * UpdateChatPermissions dispatch.
 */
internal fun tagEditableGroupOf(
    type: ChatType,
    permissions: TdApi.ChatPermissions?,
): Boolean =
    type == ChatType.GROUP &&
        permissions != null &&
        permissions.canEditTag
