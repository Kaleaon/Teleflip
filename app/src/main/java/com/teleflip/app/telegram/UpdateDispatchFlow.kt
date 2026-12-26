package com.teleflip.app.telegram

import com.teleflip.app.model.AcceptedGiftTypesLabel
import com.teleflip.app.model.ActiveStoryLabel
import com.teleflip.app.model.BirthdateLabel
import com.teleflip.app.model.BotCommandCountLabel
import com.teleflip.app.model.BotDescriptionLabel
import com.teleflip.app.model.BotInfoStateLabel
import com.teleflip.app.model.BotPrivacyPolicyLabel
import com.teleflip.app.model.BotShortDescriptionLabel
import com.teleflip.app.model.BotVerificationDescriptionLabel
import com.teleflip.app.model.BotWebAppColorsLabel
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.BusinessAwayMessageLabel
import com.teleflip.app.model.BusinessGreetingLabel
import com.teleflip.app.model.BusinessInfoLabel
import com.teleflip.app.model.BusinessLocationLabel
import com.teleflip.app.model.BusinessOpeningHoursLabel
import com.teleflip.app.model.BusinessStartPageLabel
import com.teleflip.app.model.ChatDraft
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatThemeOption
import com.teleflip.app.model.ChatThemePolicy
import com.teleflip.app.model.InviteLinkExpiredMembersLabel
import com.teleflip.app.model.InviteLinkExpiryLabel
import com.teleflip.app.model.MainProfileTabLabel
import com.teleflip.app.model.MessageEffectPickerPolicy
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.PaidInviteLinkLabel
import com.teleflip.app.model.PollCountryCodesLabel
import com.teleflip.app.model.PollOption
import com.teleflip.app.model.PollVoteRestrictionLabel
import com.teleflip.app.model.PrimaryInviteLinkLabel
import com.teleflip.app.model.RevenueStateLabel
import com.teleflip.app.model.TdlibErrorPolicy
import com.teleflip.app.model.TextCompositionLabel
import com.teleflip.app.model.UserRatingLabel
import com.teleflip.app.model.normalizeAiStyleName
import com.teleflip.app.model.normalizeBusinessTimeZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * The TDLib update dispatch: onResult routes every TdApi.Object
 * (updates, auth/connection state, chat/message/file results,
 * errors) to its handler. Extracted verbatim from
 * TelegramManager (CODE-01 slice 128); TelegramManager keeps
 * the override stub delegating here (SubscriberCacheTest calls
 * manager.onResult directly). State stays owned by
 * TelegramManager and arrives by reference; branch handlers
 * arrive as lambdas; the manager itself arrives as
 * resultHandler for the UpdateChatPhoto GetChat re-fetch.
 */
@Suppress("LongParameterList", "LargeClass")
class UpdateDispatchFlow(
    private val scope: CoroutineScope,
    private val tag: String,
    private val authState: MutableStateFlow<AuthState>,
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    private val activeLiveShares: MutableStateFlow<List<com.teleflip.app.model.ActiveLiveShare>>,
    private val emojiChatThemes: MutableStateFlow<List<ChatThemeOption>>,
    private val availableMessageEffectIds: MutableStateFlow<List<Long>>,
    private val mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    private val pollTargetsByPollId: MutableMap<Long, MutableSet<Pair<Long, Long>>>,
    private val lastReadOutboxIds: BoundedCache<Long, Long>,
    private val tdClient: () -> Client?,
    private val resultHandler: Client.ResultHandler,
    private val setAuthQueryInProgress: (Boolean) -> Unit,
    private val applySupergroupForumState: (TdApi.Supergroup) -> Unit,
    private val getChatIdForSupergroup: (Long) -> Long,
    private val updateSlowModeStateFromSupergroupInfo: (
        chatId: Long,
        delaySeconds: Int,
        expiresInSeconds: Double,
    ) -> Unit,
    private val applyForumTopicInfo: (TdApi.ForumTopicInfo) -> Unit,
    private val applyForumTopicPin: (TdApi.UpdateForumTopic) -> Unit,
    private val applyDirectMessagesTopic: (TdApi.DirectMessagesChatTopic?) -> Unit = {},
    private val handleCallSignalingData: (Int, ByteArray) -> Unit,
    private val handleCallUpdate: (TdApi.Call) -> Unit,
    private val applyChatActiveStories: (TdApi.ChatActiveStories) -> Unit,
    private val updateUserCache: (TdApi.User) -> Unit,
    private val applyUserStatus: (Long, TdApi.UserStatus?) -> Unit,
    private val handleAuthState: (TdApi.AuthorizationState) -> Unit,
    private val handleConnectionState: (TdApi.ConnectionState) -> Unit,
    private val addOrUpdateChat: (TdApi.Chat) -> Unit,
    private val updateChatLastMessage: (Long, TdApi.Message?, Array<TdApi.ChatPosition>?) -> Unit,
    private val updateChatPosition: (Long, TdApi.ChatPosition) -> Unit,
    private val applyChatTitle: (Long, String) -> Unit,
    private val handleChatDraftUpdated: (Long, ChatDraft) -> Unit,
    private val handleChatActionUpdate: (TdApi.UpdateChatAction) -> Unit,
    private val handleChatMessageAutoDeleteTimeUpdated: (Long, Int) -> Unit,
    private val handleChatNotificationSettingsUpdated: (Long, TdApi.ChatNotificationSettings) -> Unit,
    private val handleScopeNotificationSettingsUpdated: (
        TdApi.NotificationSettingsScope,
        TdApi.ScopeNotificationSettings,
    ) -> Unit,
    private val handleIncomingMessage: (TdApi.Message) -> Unit,
    private val recordChatWallpaper: (Long, TdApi.ChatBackground?) -> Unit,
    private val recordChatTheme: (Long, TdApi.ChatTheme?) -> Unit,
    private val pollOptions: (TdApi.Poll) -> List<PollOption>,
    private val handleMessageContentUpdated: (Long, Long, TdApi.MessageContent?) -> Unit,
    private val handleMessageContentOpened: (Long, Long) -> Unit = { _, _ -> },
    private val handleMessageEphemeralContentUpdated: (Long, Long, TdApi.EphemeralMessageContent?) -> Unit = { _, _, _ -> },
    private val handleMessageFactCheckUpdated: (Long, Long, TdApi.FactCheck?) -> Unit = { _, _, _ -> },
    private val handleMessageMentionRead: (Long, Long) -> Unit = { _, _ -> },
    private val handleMessageContainsUnreadPollVotesUpdated: (Long, Long, Boolean) -> Unit = { _, _, _ -> },
    private val handleMessageUnreadReactionsUpdated: (Long, Long, Int) -> Unit = { _, _, _ -> },
    private val handleMessageSuggestedPostInfoUpdated: (Long, Long, TdApi.SuggestedPostInfo?) -> Unit = { _, _, _ -> },
    private val handleMessageEditedFlag: (Long, Long, Int) -> Unit,
    private val reconcileSentMessage: (Long, TdApi.Message) -> Unit,
    private val reportOperationError: (String) -> Unit,
    private val handleChatsResult: (TdApi.Chats) -> Unit,
    private val clearLoadInFlight: () -> Unit,
    private val handleUpdateChatFolders: (Array<TdApi.ChatFolderInfo>?, Int) -> Unit,
    private val handleChatFolderReceived: (TdApi.ChatFolder) -> Unit,
    private val handleUpdateUnreadChatCount: (TdApi.UpdateUnreadChatCount) -> Unit,
    private val handleMessagesList: (Array<TdApi.Message>) -> Unit,
    private val handleFileUpdate: (TdApi.File) -> Unit,
    private val clearAuthTimeoutSafeguard: () -> Unit,
    private val retryConnection: () -> Unit,
    private val resolveCachedSenderName: (TdApi.MessageSender?) -> String = { "" },
    private val updateOutgoingPaidMessageStarCount: (Long, Long) -> Unit = { _, _ -> },
    private val compactIndexedMessagesIfNeeded: (Map<Long, List<MessageModel>>) -> Unit = {},
    private val applySavedMessagesTopic: (TdApi.UpdateSavedMessagesTopic) -> Unit = {},
    private val applySavedMessagesTopicCount: (TdApi.UpdateSavedMessagesTopicCount) -> Unit = {},
    private val applySavedMessagesTags: (TdApi.UpdateSavedMessagesTags) -> Unit = {},
    private val syncSavedMessageReactions: (Long, List<com.teleflip.app.model.MessageReactionSummary>, Boolean) -> Unit = { _, _, _ -> },
    private val removeSavedMessagesDeleted: (Set<Long>) -> Unit = {},
    private val applyBasicGroupState: (TdApi.BasicGroup) -> Unit = {},
    private val applyBasicGroupFullInfo: (Long, TdApi.BasicGroupFullInfo) -> Unit = { _, _ -> },
    private val applySecretChatState: (TdApi.SecretChat) -> Unit = {},
    private val onMessagePinPreviewSync: (Long, Long, Boolean) -> Unit = { _, _, _ -> },
    private val handleDefaultReactionTypeUpdated: (TdApi.ReactionType?) -> Unit = {},
) {
    fun onResult(obj: TdApi.Object?) {
        if (obj == null) return

        // Chat-level unread counts and chat-flag updates sync live
        // via the file-level dispatchers below (keeps this class
        // under detekt's LargeClass limit). Reflects TDLib state
        // only; never marks anything read itself.
        if (applyChatCountUpdate(mutateChat, obj) ||
            applyChatFlagUpdate(mutateChat, obj, resolveCachedSenderName, tdClient) ||
            applySavedMessagesUpdate(
                obj,
                applySavedMessagesTopic,
                applySavedMessagesTopicCount,
                applySavedMessagesTags,
            )
        ) {
            return
        }

        when (obj.constructor) {
            TdApi.UpdateSupergroup.CONSTRUCTOR -> {
                applySupergroupForumState((obj as TdApi.UpdateSupergroup).supergroup)
            }
            TdApi.Supergroup.CONSTRUCTOR -> {
                applySupergroupForumState(obj as TdApi.Supergroup)
            }
            TdApi.UpdateBasicGroup.CONSTRUCTOR -> {
                applyBasicGroupState((obj as TdApi.UpdateBasicGroup).basicGroup)
            }
            TdApi.BasicGroup.CONSTRUCTOR -> {
                applyBasicGroupState(obj as TdApi.BasicGroup)
            }
            TdApi.UpdateBasicGroupFullInfo.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateBasicGroupFullInfo
                update.basicGroupFullInfo?.let { applyBasicGroupFullInfo(update.basicGroupId, it) }
            }
            TdApi.UpdateSecretChat.CONSTRUCTOR -> {
                (obj as TdApi.UpdateSecretChat).secretChat?.let { applySecretChatState(it) }
            }
            TdApi.SecretChat.CONSTRUCTOR -> {
                applySecretChatState(obj as TdApi.SecretChat)
            }
            TdApi.UpdateCommunityFullInfo.CONSTRUCTOR -> {
                // Slice 484: per-chat community listing;
                // display only, never marks read.
                val update = obj as TdApi.UpdateCommunityFullInfo
                val addChatRequestCount = (update.communityFullInfo?.addChatRequestCount ?: 0).coerceAtLeast(0)
                update.communityFullInfo?.chats?.forEach { communityChat ->
                    if (communityChat.chatId != 0L) {
                        mutateChat(communityChat.chatId) {
                            it.copy(
                                isInCommunity = true,
                                isHiddenInCommunity = communityChat.isHidden,
                                communityHistoryHidden = !communityChat.canViewHistory,
                                communityAddChatRequestCount = addChatRequestCount,
                            )
                        }
                    }
                }
            }
            TdApi.UpdateSupergroupFullInfo.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateSupergroupFullInfo
                val fullInfo = update.supergroupFullInfo
                if (fullInfo != null) {
                    val chatId = getChatIdForSupergroup(update.supergroupId)
                    if (chatId != 0L) {
                        updateSlowModeStateFromSupergroupInfo(chatId, fullInfo.slowModeDelay, fullInfo.slowModeDelayExpiresIn)
                        updateOutgoingPaidMessageStarCount(chatId, fullInfo.outgoingPaidMessageStarCount)
                        mutateChat(chatId) {
                            it.copy(
                                hasHiddenMembers = fullInfo.hasHiddenMembers, canGetStarRevenueStatistics = fullInfo.canGetStarRevenueStatistics,
                                canSetLocation = fullInfo.canSetLocation, hasAggressiveAntiSpamEnabled = fullInfo.hasAggressiveAntiSpamEnabled,
                                canSetStickerSet = fullInfo.canSetStickerSet, canHideMembers = fullInfo.canHideMembers,
                                botVerified = fullInfo.botVerification != null,
                                botVerificationDescription =
                                    BotVerificationDescriptionLabel.normalize(fullInfo.botVerification?.customDescription?.text),
                                hasCustomEmojiStickerSet = fullInfo.customEmojiStickerSetId != 0L,
                                canEnablePaidReaction = fullInfo.canEnablePaidReaction, canEnablePaidMessages = fullInfo.canEnablePaidMessages,
                                hasSharedTheme = fullInfo.shareTheme != null, historyVisibleToNewMembers = fullInfo.isAllHistoryAvailable,
                                hasGroupStickerSet = fullInfo.stickerSetId != 0L,
                                hasPinnedStories = fullInfo.hasPinnedStories, canToggleAggressiveAntiSpam = fullInfo.canToggleAggressiveAntiSpam,
                                canGetStatistics = fullInfo.canGetStatistics, canGetRevenueStatistics = fullInfo.canGetRevenueStatistics,
                                giftCount = fullInfo.giftCount, myBoostCount = fullInfo.myBoostCount, hasGuardBot = fullInfo.guardBotUserId != 0L,
                                hasPaidMediaAllowed = fullInfo.hasPaidMediaAllowed, unrestrictBoostCount = fullInfo.unrestrictBoostCount,
                                restrictedCount = fullInfo.restrictedCount, isInCommunity = fullInfo.communityId != 0L, canSendGift = fullInfo.canSendGift,
                                bannedCount = fullInfo.bannedCount, wasUpgradedFromBasicGroup = fullInfo.upgradedFromBasicGroupId != 0L,
                                administratorCount = fullInfo.administratorCount, canHaveSponsoredMessages = fullInfo.canHaveSponsoredMessages,
                                mainProfileTabState = MainProfileTabLabel.stateOf(fullInfo.mainProfileTab), memberListUnavailable = !fullInfo.canGetMembers,
                                botCommandCount = BotCommandCountLabel.groupCount(fullInfo.botCommands),
                                hasPrimaryInviteLink = PrimaryInviteLinkLabel.present(fullInfo.inviteLink),
                                hasPaidInviteLink = PaidInviteLinkLabel.isPaid(fullInfo.inviteLink),
                                inviteLinkExpirationDate = InviteLinkExpiryLabel.expiryOf(fullInfo.inviteLink),
                                inviteLinkExpiredMemberCount = InviteLinkExpiredMembersLabel.countOf(fullInfo.inviteLink),
                            )
                        }
                    }
                }
            }
            TdApi.UpdateUserFullInfo.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateUserFullInfo
                val fullInfo = update.userFullInfo
                if (fullInfo != null && update.userId != 0L) {
                    updateOutgoingPaidMessageStarCount(update.userId, fullInfo.outgoingPaidMessageStarCount)
                    // Private chat id == user id, the
                    // same assumption the paid-star
                    // fold above already makes.
                    mutateChat(update.userId) {
                        it.copy(
                            usesUnofficialApp = fullInfo.usesUnofficialApp,
                            groupInCommonCount = fullInfo.groupInCommonCount, botHasManager = (fullInfo.botInfo?.managerBotUserId ?: 0L) != 0L,
                            giftCount = fullInfo.giftCount, botPrivacyPolicyUrl = BotPrivacyPolicyLabel.normalize(fullInfo.botInfo?.privacyPolicyUrl),
                            setChatBackground = fullInfo.setChatBackground,
                            botInfoState =
                                BotInfoStateLabel.stateOf(
                                    fullInfo.botInfo?.hasMediaPreviews ?: false,
                                    fullInfo.botInfo?.canManageEmojiStatus ?: false,
                                    fullInfo.botInfo?.menuButton != null,
                                    fullInfo.botInfo?.affiliateProgram != null,
                                    fullInfo.botInfo?.verificationParameters != null,
                                ),
                            hasPersonalChat = fullInfo.personalChatId != 0L,
                            hasSharedTheme = fullInfo.shareTheme != null,
                            botCanSetVerificationDescription = fullInfo.botInfo?.verificationParameters?.canSetCustomDescription == true,
                            botVerified = fullInfo.botVerification != null,
                            botVerificationDescription =
                                BotVerificationDescriptionLabel.normalize(fullInfo.botVerification?.customDescription?.text),
                            botGroupAdminRights = fullInfo.botInfo?.defaultGroupAdministratorRights != null,
                            sponsoredMessagesEnabled = fullInfo.hasSponsoredMessagesEnabled,
                            voiceNotesRestricted = fullInfo.hasRestrictedVoiceAndVideoNoteMessages,
                            privateForwards = fullInfo.hasPrivateForwards,
                            privateCalls = fullInfo.hasPrivateCalls, botChannelAdminRights = fullInfo.botInfo?.defaultChannelAdministratorRights != null,
                            botCanEdit =
                                fullInfo.botInfo?.let {
                                    it.editCommandsLink != null || it.editDescriptionLink != null ||
                                        it.editDescriptionMediaLink != null || it.editSettingsLink != null
                                } ?: false,
                            botShortDescription = BotShortDescriptionLabel.normalize(fullInfo.botInfo?.shortDescription),
                            botDescription = BotDescriptionLabel.normalize(fullInfo.botInfo?.description),
                            phonePrivacyException = fullInfo.needPhoneNumberPrivacyException, botCommandCount = fullInfo.botInfo?.commands?.size ?: 0,
                            cannotBeCalled = !fullInfo.canBeCalled, botHasDescriptionPhoto = fullInfo.botInfo?.photo != null,
                            noVideoCalls = !fullInfo.supportsVideoCalls, botHasDescriptionAnimation = fullInfo.botInfo?.animation != null,
                            hasProfileAudio = fullInfo.firstProfileAudio != null,
                            businessLocationState =
                                BusinessLocationLabel.stateOf(
                                    fullInfo.businessInfo?.location != null,
                                    !fullInfo.businessInfo?.location?.address.isNullOrBlank(),
                                    fullInfo.businessInfo?.location?.location != null,
                                ),
                            hasTonWalletCard = fullInfo.tonWalletCard != null,
                            businessInfoState =
                                BusinessInfoLabel.stateOf(
                                    fullInfo.businessInfo != null,
                                    fullInfo.businessInfo?.startPage != null,
                                    fullInfo.businessInfo?.startPage?.sticker != null,
                                ),
                            businessStartPageTitle = BusinessStartPageLabel.normalize(fullInfo.businessInfo?.startPage?.title),
                            businessStartPageMessage = BusinessStartPageLabel.normalize(fullInfo.businessInfo?.startPage?.message),
                            businessOpeningHoursState =
                                fullInfo.businessInfo?.let { it.openingHours?.openingHours ?: it.localOpeningHours?.openingHours }?.let { intervals ->
                                    val spans = intervals.map { it.startMinute to it.endMinute }
                                    BusinessOpeningHoursLabel.stateOf(
                                        true, intervals.size, BusinessOpeningHoursLabel.daysCoveredOf(spans),
                                        BusinessOpeningHoursLabel.weeklyQuarterHoursOf(spans),
                                    )
                                } ?: BusinessOpeningHoursLabel.stateOf(
                                    fullInfo.businessInfo?.let { it.openingHours != null || it.localOpeningHours != null } ?: false, 0,
                                ),
                            businessOpeningHoursTimeZoneId =
                                normalizeBusinessTimeZoneId(fullInfo.businessInfo?.openingHours?.timeZoneId),
                            botRevenueStatistics = fullInfo.botInfo?.canGetRevenueStatistics ?: false,
                            hasPublicPhoto = fullInfo.publicPhoto != null, botHasWebAppColors = BotWebAppColorsLabel.hasCustomColors(fullInfo.botInfo),
                            hasPersonalPhoto = fullInfo.personalPhoto != null,
                            showsGiftButton = fullInfo.giftSettings?.showGiftButton ?: false,
                            businessAwayState =
                                BusinessAwayMessageLabel.stateOf(
                                    fullInfo.businessInfo?.awayMessageSettings != null,
                                    fullInfo.businessInfo?.awayMessageSettings?.offlineOnly == true,
                                    when (fullInfo.businessInfo?.awayMessageSettings?.schedule) {
                                        is TdApi.BusinessAwayMessageScheduleAlways -> 1
                                        is TdApi.BusinessAwayMessageScheduleOutsideOfOpeningHours -> 2
                                        is TdApi.BusinessAwayMessageScheduleCustom -> 3
                                        else -> 0
                                    },
                                    fullInfo.businessInfo?.awayMessageSettings?.recipients?.let {
                                        BusinessAwayMessageLabel.recipientsCodeOf(
                                            it.selectExistingChats, it.selectNewChats, it.selectContacts, it.selectNonContacts, it.excludeSelected,
                                        )
                                    } ?: 0,
                                    fullInfo.businessInfo?.awayMessageSettings?.recipients?.let {
                                        ((it.chatIds?.size ?: 0) + (it.excludedChatIds?.size ?: 0)).coerceAtMost(1000)
                                    } ?: 0,
                                    (fullInfo.businessInfo?.awayMessageSettings?.schedule as? TdApi.BusinessAwayMessageScheduleCustom)?.let {
                                        val span = it.endDate.toLong() - it.startDate
                                        if (span <= 0) 0 else ((span + 86399) / 86400).coerceAtMost(1000).toInt()
                                    } ?: 0,
                                ),
                            acceptedGiftTypeMask =
                                fullInfo.giftSettings?.acceptedGiftTypes?.let {
                                    AcceptedGiftTypesLabel.maskOf(
                                        it.unlimitedGifts, it.limitedGifts, it.upgradedGifts, it.giftsFromChannels, it.premiumSubscription,
                                    )
                                } ?: 0,
                            userRatingLevel = fullInfo.rating?.level ?: 0, ratingAtMaximumLevel = fullInfo.rating?.isMaximumLevelReached ?: false,
                            birthdateCode = BirthdateLabel.codeOf(fullInfo.birthdate), pendingRatingLevel = fullInfo.pendingRating?.level ?: 0,
                            pendingRatingDate = fullInfo.pendingRatingDate.coerceAtLeast(0), hasUserNote = !fullInfo.note?.text.isNullOrBlank(),
                            ratingProgressPercent =
                                fullInfo.rating?.let {
                                    UserRatingLabel.progressPercentOf(it.rating, it.currentLevelRating, it.nextLevelRating, it.isMaximumLevelReached)
                                } ?: 0,
                            mainProfileTabState = MainProfileTabLabel.stateOf(fullInfo.mainProfileTab),
                            hasPostedToProfileStories = fullInfo.hasPostedToProfileStories,
                            incomingPaidMessageStarCount = fullInfo.incomingPaidMessageStarCount.coerceAtLeast(0L),
                            isInCommunity = fullInfo.communityId != 0L,
                            businessGreetingState =
                                BusinessGreetingLabel.stateOf(
                                    fullInfo.businessInfo?.greetingMessageSettings != null,
                                    fullInfo.businessInfo?.greetingMessageSettings?.inactivityDays ?: 0,
                                    fullInfo.businessInfo?.greetingMessageSettings?.recipients?.let {
                                        BusinessGreetingLabel.recipientsCodeOf(
                                            it.selectExistingChats, it.selectNewChats, it.selectContacts, it.selectNonContacts, it.excludeSelected,
                                        )
                                    } ?: 0,
                                    fullInfo.businessInfo?.greetingMessageSettings?.recipients?.let {
                                        ((it.chatIds?.size ?: 0) + (it.excludedChatIds?.size ?: 0)).coerceAtMost(1000)
                                    } ?: 0,
                                ),
                        )
                    }
                }
            }
            TdApi.UpdateForumTopicInfo.CONSTRUCTOR -> {
                applyForumTopicInfo((obj as TdApi.UpdateForumTopicInfo).info)
            }
            TdApi.UpdateForumTopic.CONSTRUCTOR -> {
                applyForumTopicPin(obj as TdApi.UpdateForumTopic)
            }
            TdApi.UpdateDirectMessagesChatTopic.CONSTRUCTOR -> {
                applyDirectMessagesTopic((obj as TdApi.UpdateDirectMessagesChatTopic).topic)
            }
            TdApi.UpdateChatIsMarkedAsUnread.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateChatIsMarkedAsUnread
                mutateChat(update.chatId) { it.copy(isMarkedUnread = update.isMarkedAsUnread) }
            }
            TdApi.UpdateChatReadInbox.CONSTRUCTOR -> {
                applyChatReadInbox(mutateChat, obj as TdApi.UpdateChatReadInbox)
            }
            TdApi.UpdateNewCallSignalingData.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateNewCallSignalingData
                handleCallSignalingData(update.callId, update.data)
            }
            TdApi.UpdateCall.CONSTRUCTOR -> {
                val updateCall = obj as TdApi.UpdateCall
                scope.launch(Dispatchers.Main) { handleCallUpdate(updateCall.call) }
            }
            TdApi.UpdateChatActiveStories.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateChatActiveStories
                update.activeStories?.let { applyChatActiveStories(it) }
            }
            TdApi.UpdateUser.CONSTRUCTOR -> {
                val updateUser = obj as TdApi.UpdateUser
                updateUserCache(updateUser.user)
            }
            TdApi.UpdateUserStatus.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateUserStatus
                applyUserStatus(update.userId, update.status)
            }
            TdApi.User.CONSTRUCTOR -> {
                val user = obj as TdApi.User
                updateUserCache(user)
            }
            TdApi.UpdateAuthorizationState.CONSTRUCTOR -> {
                val auth = (obj as TdApi.UpdateAuthorizationState).authorizationState
                handleAuthState(auth)
            }
            TdApi.UpdateConnectionState.CONSTRUCTOR -> {
                val conn = (obj as TdApi.UpdateConnectionState).state
                handleConnectionState(conn)
            }
            TdApi.UpdateNewChat.CONSTRUCTOR -> {
                val updateChat = (obj as TdApi.UpdateNewChat).chat
                addOrUpdateChat(updateChat)
            }
            TdApi.UpdateChatLastMessage.CONSTRUCTOR -> {
                val updateLast = obj as TdApi.UpdateChatLastMessage
                updateChatLastMessage(updateLast.chatId, updateLast.lastMessage, updateLast.positions)
            }
            TdApi.UpdateChatPosition.CONSTRUCTOR -> {
                val updatePosition = obj as TdApi.UpdateChatPosition
                updateChatPosition(updatePosition.chatId, updatePosition.position)
            }
            TdApi.UpdateChatTitle.CONSTRUCTOR -> {
                // C1: a title changed here or on another client
                // refreshes the chat list without a reload.
                val update = obj as TdApi.UpdateChatTitle
                applyChatTitle(update.chatId, update.title)
            }
            TdApi.UpdateChatPhoto.CONSTRUCTOR -> {
                val updatePhoto = obj as TdApi.UpdateChatPhoto
                // A photo change carries no new file data — re-fetch
                // the chat so addOrUpdateChat re-resolves photo.small,
                // requests the download, and updates the model. The
                // TdApi.Chat case below routes the GetChat response
                // back here. Without this, a changed profile photo
                // was silently dropped and the stale avatar survived
                // until the next full chat-list reload (Joe-reported
                // pic bug, Dec 4 2026).
                tdClient()?.send(TdApi.GetChat(updatePhoto.chatId), resultHandler)
            }
            TdApi.UpdateChatDraftMessage.CONSTRUCTOR -> {
                val updateDraft = obj as TdApi.UpdateChatDraftMessage
                handleChatDraftUpdated(updateDraft.chatId, DraftFlow.fromTdDraft(updateDraft.draftMessage))
            }
            TdApi.UpdateChatAction.CONSTRUCTOR -> {
                handleChatActionUpdate(obj as TdApi.UpdateChatAction)
            }
            TdApi.UpdateChatMessageAutoDeleteTime.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateChatMessageAutoDeleteTime
                handleChatMessageAutoDeleteTimeUpdated(update.chatId, update.messageAutoDeleteTime)
            }
            TdApi.UpdateChatNotificationSettings.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateChatNotificationSettings
                handleChatNotificationSettingsUpdated(update.chatId, update.notificationSettings)
            }
            TdApi.UpdateScopeNotificationSettings.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateScopeNotificationSettings
                handleScopeNotificationSettingsUpdated(update.scope, update.notificationSettings)
            }
            TdApi.UpdateNewMessage.CONSTRUCTOR -> {
                val updateMsg = obj as TdApi.UpdateNewMessage
                handleIncomingMessage(updateMsg.message)
            }
            TdApi.UpdateActiveLiveLocationMessages.CONSTRUCTOR -> {
                // B3 step 2: TDLib's list of Joe's own running shares.
                // expiresIn is seconds left at receipt; pin it to a
                // wall-clock expiry so the refresh loop and the stop
                // option can reason about it later.
                val update = obj as TdApi.UpdateActiveLiveLocationMessages
                val now = System.currentTimeMillis()
                activeLiveShares.value =
                    update.messages.orEmpty().mapNotNull { message ->
                        val content = message.content as? TdApi.MessageLiveLocation
                        val expiresIn = content?.expiresIn ?: 0
                        if (expiresIn <= 0) {
                            null
                        } else {
                            com.teleflip.app.model.ActiveLiveShare(
                                chatId = message.chatId,
                                messageId = message.id,
                                expiresAtMillis = now + expiresIn * 1000L,
                            )
                        }
                    }
            }
            TdApi.UpdateChatBackground.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateChatBackground
                recordChatWallpaper(update.chatId, update.background)
            }
            TdApi.UpdateChatTheme.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateChatTheme
                recordChatTheme(update.chatId, update.theme)
            }
            TdApi.UpdateEmojiChatThemes.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateEmojiChatThemes
                emojiChatThemes.value =
                    ChatThemePolicy.pickerOptions(
                        update.chatThemes.orEmpty().map { theme ->
                            ChatThemeOption(
                                name = theme.name.orEmpty(),
                                lightAccent = theme.lightSettings?.accentColor ?: 0,
                                darkAccent = theme.darkSettings?.accentColor ?: 0,
                            )
                        },
                    )
            }
            TdApi.UpdateAvailableMessageEffects.CONSTRUCTOR -> {
                // B13 slice 2: reaction ids are the text-sendable
                // effects; sticker ids belong to sticker sends.
                val update = obj as TdApi.UpdateAvailableMessageEffects
                availableMessageEffectIds.value =
                    MessageEffectPickerPolicy
                        .usableIds(update.reactionEffectIds)
            }
            TdApi.UpdateDefaultReactionType.CONSTRUCTOR -> {
                handleDefaultReactionTypeUpdated((obj as TdApi.UpdateDefaultReactionType).reactionType)
            }
            TdApi.UpdatePoll.CONSTRUCTOR -> {
                handlePollUpdate((obj as TdApi.UpdatePoll).poll)
            }
            TdApi.UpdateMessageIsPinned.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateMessageIsPinned
                messages.update { current ->
                    val existing = current[update.chatId] ?: return@update current
                    if (existing.none { it.id == update.messageId && it.isPinned != update.isPinned }) {
                        current
                    } else {
                        current + (
                            update.chatId to
                                existing.map {
                                    if (it.id == update.messageId) it.copy(isPinned = update.isPinned) else it
                                }
                        )
                    }
                }
                // Mirror into the chat model's pinned-message ids (the
                // list the pinned banner reads), so a pin/unpin from
                // another device or a server sync reaches the banner
                // too — the row flag alone never got there.
                mutateChat(update.chatId) { existing ->
                    val currentIds = existing.getEffectivePinnedMessageIds()
                    val newIds = applyMessagePin(currentIds, update.messageId, update.isPinned)
                    if (newIds != currentIds) {
                        existing.copy(
                            pinnedMessageIds = newIds,
                            pinnedMessageId = newIds.lastOrNull() ?: 0L,
                        )
                    } else {
                        existing
                    }
                }
                onMessagePinPreviewSync(update.chatId, update.messageId, update.isPinned)
            }
            TdApi.UpdateMessageInteractionInfo.CONSTRUCTOR -> {
                // C7 + reactions: live view/forward counts and structured reactions.
                val update = obj as TdApi.UpdateMessageInteractionInfo
                val views = update.interactionInfo?.viewCount ?: 0
                val forwards = update.interactionInfo?.forwardCount ?: 0
                val replies = update.interactionInfo?.replyInfo?.replyCount ?: 0
                val (mappedReactions, canGetAdded) = ReactionMapper.fromInteractionInfo(update.interactionInfo)
                syncSavedMessageReactions(update.messageId, mappedReactions, canGetAdded)
                val mappedPaidReactors =
                    ReactionMapper.fromPaidReactors(update.interactionInfo, resolveCachedSenderName)
                messages.update { current ->
                    val existing = current[update.chatId] ?: return@update current
                    val needsUpdate =
                        existing.any {
                            val countsChanged =
                                it.viewCount != views || it.forwardCount != forwards || it.replyCount != replies
                            val reactionsChanged =
                                it.reactions != mappedReactions ||
                                    it.canGetAddedReactions != canGetAdded ||
                                    it.paidReactors != mappedPaidReactors
                            it.id == update.messageId && (countsChanged || reactionsChanged)
                        }
                    if (!needsUpdate) {
                        current
                    } else {
                        current + (
                            update.chatId to
                                existing.map {
                                    if (it.id == update.messageId) {
                                        it.copy(
                                            viewCount = views,
                                            forwardCount = forwards,
                                            replyCount = replies,
                                            reactions = mappedReactions,
                                            canGetAddedReactions = canGetAdded,
                                            paidReactors = mappedPaidReactors,
                                        )
                                    } else {
                                        it
                                    }
                                }
                        )
                    }
                }
            }
            TdApi.UpdateDeleteMessages.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateDeleteMessages
                if (update.isPermanent) {
                    val deleted = update.messageIds.toSet()
                    removeSavedMessagesDeleted(deleted)
                    var removed = false
                    messages.update { current ->
                        removed = false
                        val existing = current[update.chatId] ?: return@update current
                        if (existing.none { it.id in deleted }) {
                            current
                        } else {
                            removed = true
                            current + (update.chatId to existing.filterNot { it.id in deleted })
                        }
                    }
                    if (removed) {
                        compactIndexedMessagesIfNeeded(messages.value)
                    }
                }
            }
            TdApi.UpdateMessageContent.CONSTRUCTOR -> {
                val updateContent = obj as TdApi.UpdateMessageContent
                handleMessageContentUpdated(updateContent.chatId, updateContent.messageId, updateContent.newContent)
            }
            TdApi.UpdateMessageContentOpened.CONSTRUCTOR -> {
                val updateOpened = obj as TdApi.UpdateMessageContentOpened
                handleMessageContentOpened(updateOpened.chatId, updateOpened.messageId)
            }
            TdApi.UpdateMessageLiveLocationViewed.CONSTRUCTOR -> {
                // Someone viewed the user's live location:
                // mark the outgoing row. Display only; this
                // never marks anything read.
                val update = obj as TdApi.UpdateMessageLiveLocationViewed
                messages.update { current ->
                    val existing = current[update.chatId] ?: return@update current
                    val needsUpdate =
                        existing.any {
                            it.id == update.messageId &&
                                it.isOutbound &&
                                !it.liveLocationViewed
                        }
                    if (!needsUpdate) {
                        current
                    } else {
                        current + (
                            update.chatId to
                                existing.map {
                                    if (it.id == update.messageId && it.isOutbound) {
                                        it.copy(liveLocationViewed = true)
                                    } else {
                                        it
                                    }
                                }
                        )
                    }
                }
            }
            TdApi.UpdateMessageEphemeralContent.CONSTRUCTOR -> {
                val updateEphemeral = obj as TdApi.UpdateMessageEphemeralContent
                handleMessageEphemeralContentUpdated(
                    updateEphemeral.chatId,
                    updateEphemeral.messageId,
                    updateEphemeral.ephemeralContent,
                )
            }
            TdApi.UpdateMessageFactCheck.CONSTRUCTOR -> {
                val updateFactCheck = obj as TdApi.UpdateMessageFactCheck
                handleMessageFactCheckUpdated(
                    updateFactCheck.chatId,
                    updateFactCheck.messageId,
                    updateFactCheck.factCheck,
                )
            }
            TdApi.UpdateMessageMentionRead.CONSTRUCTOR -> {
                val updateMentionRead = obj as TdApi.UpdateMessageMentionRead
                handleMessageMentionRead(updateMentionRead.chatId, updateMentionRead.messageId)
            }
            TdApi.UpdateMessageContainsUnreadPollVotes.CONSTRUCTOR -> {
                val updatePollVotes = obj as TdApi.UpdateMessageContainsUnreadPollVotes
                handleMessageContainsUnreadPollVotesUpdated(
                    updatePollVotes.chatId,
                    updatePollVotes.messageId,
                    updatePollVotes.containsUnreadPollVotes,
                )
            }
            TdApi.UpdateMessageUnreadReactions.CONSTRUCTOR -> {
                val updateReactions = obj as TdApi.UpdateMessageUnreadReactions
                handleMessageUnreadReactionsUpdated(
                    updateReactions.chatId,
                    updateReactions.messageId,
                    updateReactions.unreadReactionCount,
                )
            }
            TdApi.UpdateMessageSuggestedPostInfo.CONSTRUCTOR -> {
                val updateSuggestedPost = obj as TdApi.UpdateMessageSuggestedPostInfo
                handleMessageSuggestedPostInfoUpdated(
                    updateSuggestedPost.chatId,
                    updateSuggestedPost.messageId,
                    updateSuggestedPost.suggestedPostInfo,
                )
            }
            TdApi.UpdateMessageEdited.CONSTRUCTOR -> {
                val updateEdited = obj as TdApi.UpdateMessageEdited
                handleMessageEditedFlag(updateEdited.chatId, updateEdited.messageId, updateEdited.editDate)
                val hasButtons = updateEdited.replyMarkup is TdApi.ReplyMarkupInlineKeyboard || updateEdited.replyMarkup is TdApi.ReplyMarkupShowKeyboard
                messages.update { current ->
                    val existing = current[updateEdited.chatId] ?: return@update current
                    if (existing.none { it.id == updateEdited.messageId && it.hasBotButtons != hasButtons }) {
                        current
                    } else {
                        current + (
                            updateEdited.chatId to
                                existing.map {
                                    if (it.id == updateEdited.messageId) it.copy(hasBotButtons = hasButtons) else it
                                }
                        )
                    }
                }
            }
            TdApi.UpdateChatReadOutbox.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateChatReadOutbox
                lastReadOutboxIds[update.chatId] = update.lastReadOutboxMessageId
                messages.update { current ->
                    val existing = current[update.chatId] ?: return@update current
                    if (existing.none { it.isOutbound && it.status == MessageStatus.SENT && it.id <= update.lastReadOutboxMessageId }) {
                        current
                    } else {
                        current + (
                            update.chatId to
                                existing.map { message ->
                                    if (message.isOutbound && message.status == MessageStatus.SENT && message.id <= update.lastReadOutboxMessageId) {
                                        message.copy(status = MessageStatus.READ)
                                    } else {
                                        message
                                    }
                                }
                        )
                    }
                }
            }
            TdApi.UpdateMessageSendSucceeded.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateMessageSendSucceeded
                reconcileSentMessage(update.oldMessageId, update.message)
            }
            TdApi.UpdateMessageSendFailed.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateMessageSendFailed
                reconcileSentMessage(update.oldMessageId, update.message)
                reportOperationError("Message failed to send: ${update.error.message}")
            }
            TdApi.Chats.CONSTRUCTOR -> {
                handleChatsResult(obj as TdApi.Chats)
            }
            TdApi.Chat.CONSTRUCTOR -> {
                addOrUpdateChat(obj as TdApi.Chat)
            }
            TdApi.UpdateChatFolders.CONSTRUCTOR -> {
                val updateFolders = obj as TdApi.UpdateChatFolders
                handleUpdateChatFolders(updateFolders.chatFolders, updateFolders.mainChatListPosition)
            }
            TdApi.ChatFolder.CONSTRUCTOR -> {
                val folder = obj as TdApi.ChatFolder
                handleChatFolderReceived(folder)
            }
            TdApi.UpdateUnreadChatCount.CONSTRUCTOR -> {
                handleUpdateUnreadChatCount(obj as TdApi.UpdateUnreadChatCount)
            }
            TdApi.Messages.CONSTRUCTOR -> {
                val msgs = (obj as TdApi.Messages).messages
                handleMessagesList(msgs)
            }
            TdApi.UpdateFile.CONSTRUCTOR -> {
                val fileUpdate = obj as TdApi.UpdateFile
                handleFileUpdate(fileUpdate.file)
            }
            TdApi.File.CONSTRUCTOR -> {
                val file = obj as TdApi.File
                handleFileUpdate(file)
            }
            TdApi.EmailAddressAuthenticationCodeInfo.CONSTRUCTOR -> {
                clearAuthTimeoutSafeguard()
                setAuthQueryInProgress(false)
                val info = obj as TdApi.EmailAddressAuthenticationCodeInfo
                when (val curr = authState.value) {
                    is AuthState.WaitEmailCode -> {
                        authState.value =
                            curr.copy(
                                emailAddressPattern = info.emailAddressPattern?.ifBlank { curr.emailAddressPattern } ?: curr.emailAddressPattern,
                                codeLength = if (info.length > 0) info.length else curr.codeLength,
                                errorMessage = null,
                            )
                    }
                    is AuthState.WaitEmailAddress -> {
                        authState.value =
                            AuthState.WaitEmailCode(
                                emailAddressPattern = info.emailAddressPattern.orEmpty(),
                                codeLength = info.length,
                            )
                    }
                    else -> {
                        authState.value = AuthState.WaitPasswordRecoveryCode(recoveryEmailPattern = info.emailAddressPattern ?: "")
                    }
                }
            }
            TdApi.Ok.CONSTRUCTOR -> {
                clearAuthTimeoutSafeguard()
                setAuthQueryInProgress(false)
            }
            TdApi.Error.CONSTRUCTOR -> {
                // A failed GetChats must not wedge pagination: clear the
                // in-flight flag so the next scroll can retry the load.
                // (Merged here: this `when` is exclusive, so a separate
                // Error branch above used to swallow every TdApi.Error
                // and the auth error mapping below never ran — 2FA/login
                // errors never reached the auth screen, CI 730.)
                clearLoadInFlight()
                val err = obj as TdApi.Error
                val msg = err.message ?: ""
                // Dec 26 2026 login wedge: this 400 means TDLib
                // still holds the earlier authorization query, so
                // it must not clear the in-flight guard or its
                // timeout — that would re-invite the retry loop
                // AuthFlow's latched guard exists to prevent. The
                // pending query's own answer clears both.
                if (!msg.contains("another authorization query has started", ignoreCase = true)) {
                    clearAuthTimeoutSafeguard()
                    setAuthQueryInProgress(false)
                }
                val userMsg = TdlibErrorPolicy.formatUserError(err.code, err.message)
                // Expected user-facing errors (no admin rights, no
                // write access, stale target, rate limit) are not
                // bugs: local log + a popup the user can act on,
                // never an ERROR bug report (triage Dec 10 18:39).
                // Silent expected errors (background-sweep stale
                // supergroups, Dec 20) log only — no popup burst.
                // The popup only fires once logged in; during auth
                // the errorMessage mapping below owns the surface.
                val errorKind = TdlibErrorPolicy.classify(err.code, err.message)
                if (TdlibErrorPolicy.shouldReport(errorKind)) {
                    com.teleflip.app.report.AdbReporter.reportError(tag, "TDLib Server Error [Code: ${err.code}]: ${err.message}")
                } else {
                    com.teleflip.app.report.AdbReporter.reportWarning(tag, "Expected TDLib error [Code: ${err.code}]: ${err.message}")
                    if (TdlibErrorPolicy.shouldPopup(errorKind) && authState.value is AuthState.Ready && msg.isNotBlank()) {
                        reportOperationError(userMsg)
                    }
                }
                if (msg.contains("lock file", ignoreCase = true) || msg.contains("already in use", ignoreCase = true)) {
                    com.teleflip.app.report.AdbReporter.reportWarning(tag, "Database lock contention detected. Attempting clean retry after release...")
                    scope.launch(Dispatchers.IO) {
                        delay(1500L)
                        retryConnection()
                    }
                    return
                }
                when (val curr = authState.value) {
                    is AuthState.WaitPhoneNumber -> authState.value = curr.copy(errorMessage = userMsg)
                    is AuthState.WaitOtherDeviceConfirmation -> authState.value = curr.copy(errorMessage = userMsg)
                    is AuthState.WaitCode -> authState.value = curr.copy(errorMessage = userMsg)
                    is AuthState.WaitEmailAddress -> authState.value = curr.copy(errorMessage = userMsg)
                    is AuthState.WaitEmailCode -> authState.value = curr.copy(errorMessage = userMsg)
                    is AuthState.WaitPassword -> authState.value = curr.copy(errorMessage = userMsg)
                    is AuthState.WaitPasswordRecoveryCode -> authState.value = curr.copy(errorMessage = userMsg)
                    is AuthState.WaitRegistration -> authState.value = curr.copy(errorMessage = userMsg)
                    else -> {
                        if (authState.value !is AuthState.Ready && authState.value !is AuthState.Initial && authState.value !is AuthState.WaitParameters) {
                            authState.value = AuthState.WaitPhoneNumber(errorMessage = userMsg)
                        }
                    }
                }
            }
        }
    }

    private fun handlePollUpdate(poll: TdApi.Poll) {
        val targets =
            synchronized(pollTargetsByPollId) {
                val set = pollTargetsByPollId[poll.id]
                if (set.isNullOrEmpty()) emptyList() else set.toList()
            }
        if (targets.isEmpty()) return
        if (targets.size == 1) {
            handleSinglePollTarget(poll, targets[0])
        } else {
            handleMultiPollTargets(poll, targets)
        }
    }

    private fun handleSinglePollTarget(
        poll: TdApi.Poll,
        target: Pair<Long, Long>,
    ) {
        val chatId = target.first
        val messageId = target.second
        var isStale = false
        messages.update { current ->
            isStale = false
            val chatMessages = current[chatId]
            if (chatMessages == null) {
                isStale = true
                return@update current
            }
            val index = chatMessages.indexOfFirst { it.id == messageId }
            if (index < 0) {
                isStale = true
                return@update current
            }
            val updatedList = chatMessages.toMutableList()
            updatedList[index] = applyPollToMessage(chatMessages[index], poll, pollOptions(poll))
            current + (chatId to updatedList)
        }
        if (isStale) {
            pruneStalePollTargets(poll.id, listOf(target))
        }
    }

    private fun handleMultiPollTargets(
        poll: TdApi.Poll,
        targets: List<Pair<Long, Long>>,
    ) {
        val targetsByChat = groupPollTargetsByChat(targets)
        var staleTargets: MutableList<Pair<Long, Long>>? = null
        messages.update { current ->
            val staleCollector = mutableListOf<Pair<Long, Long>>()
            val updatedMap = applyPollToResidentChats(current, targetsByChat, poll, pollOptions, staleCollector)
            staleTargets = if (staleCollector.isEmpty()) null else staleCollector
            updatedMap ?: current
        }
        staleTargets?.let { stale ->
            pruneStalePollTargets(poll.id, stale)
        }
    }

    private fun pruneStalePollTargets(
        pollId: Long,
        staleTargets: List<Pair<Long, Long>>,
    ) {
        synchronized(pollTargetsByPollId) {
            val targets = pollTargetsByPollId[pollId] ?: return
            for (stale in staleTargets) {
                targets.remove(stale)
            }
            if (targets.isEmpty()) {
                pollTargetsByPollId.remove(pollId)
            }
        }
    }
}

private fun groupPollTargetsByChat(targets: List<Pair<Long, Long>>): Map<Long, List<Long>> {
    val grouped = LinkedHashMap<Long, MutableList<Long>>()
    for (target in targets) {
        grouped.getOrPut(target.first) { mutableListOf() }.add(target.second)
    }
    return grouped
}

private fun applyPollToResidentChats(
    current: Map<Long, List<MessageModel>>,
    targetsByChat: Map<Long, List<Long>>,
    poll: TdApi.Poll,
    pollOptions: (TdApi.Poll) -> List<PollOption>,
    staleOut: MutableList<Pair<Long, Long>>,
): MutableMap<Long, List<MessageModel>>? {
    var updatedMap: MutableMap<Long, List<MessageModel>>? = null
    var options: List<PollOption>? = null
    for ((chatId, targetMessageIds) in targetsByChat) {
        val chatMessages = current[chatId]
        if (chatMessages == null) {
            targetMessageIds.forEach { staleOut.add(chatId to it) }
            continue
        }
        val (updatedList, resolvedOptions) =
            patchChatPollMessages(
                chatMessages = chatMessages,
                targetMessageIds = targetMessageIds,
                poll = poll,
                cachedOptions = options,
                pollOptions = pollOptions,
                onStaleMessageId = { staleOut.add(chatId to it) },
            )
        options = resolvedOptions
        if (updatedList != null) {
            val targetMap = updatedMap ?: current.toMutableMap().also { updatedMap = it }
            targetMap[chatId] = updatedList
        }
    }
    return updatedMap
}

private fun patchChatPollMessages(
    chatMessages: List<MessageModel>,
    targetMessageIds: List<Long>,
    poll: TdApi.Poll,
    cachedOptions: List<PollOption>?,
    pollOptions: (TdApi.Poll) -> List<PollOption>,
    onStaleMessageId: (Long) -> Unit,
): Pair<List<MessageModel>?, List<PollOption>?> {
    var options = cachedOptions
    var updatedList: MutableList<MessageModel>? = null
    val matchedIds = HashSet<Long>(targetMessageIds.size)
    for (index in chatMessages.indices) {
        val message = chatMessages[index]
        if (!matchesPollTarget(message.id, targetMessageIds)) continue
        val resolvedOptions = options ?: pollOptions(poll).also { options = it }
        val targetList = updatedList ?: chatMessages.toMutableList().also { updatedList = it }
        targetList[index] = applyPollToMessage(message, poll, resolvedOptions)
        matchedIds.add(message.id)
        if (matchedIds.size == targetMessageIds.size) break
    }
    reportMissingPollTargets(targetMessageIds, matchedIds, onStaleMessageId)
    return updatedList to options
}

private fun matchesPollTarget(
    messageId: Long,
    targetMessageIds: List<Long>,
): Boolean =
    if (targetMessageIds.size == 1) {
        messageId == targetMessageIds[0]
    } else {
        targetMessageIds.contains(messageId)
    }

private fun reportMissingPollTargets(
    targetMessageIds: List<Long>,
    matchedIds: Set<Long>,
    onStaleMessageId: (Long) -> Unit,
) {
    if (matchedIds.size == targetMessageIds.size) return
    for (targetMessageId in targetMessageIds) {
        if (targetMessageId !in matchedIds) {
            onStaleMessageId(targetMessageId)
        }
    }
}

private fun applyPollToMessage(
    message: MessageModel,
    poll: TdApi.Poll,
    resolvedOptions: List<PollOption>,
): MessageModel =
    message.copy(
        pollQuestion = poll.question.text,
        pollOptions = resolvedOptions,
        pollIsAnonymous = poll.isAnonymous,
        pollIsClosed = poll.isClosed,
        pollTotalVoters = poll.totalVoterCount,
        pollMembersOnly = poll.membersOnly,
        pollVoteRestriction =
            PollVoteRestrictionLabel.encode(
                poll.voteRestrictionReason,
            ),
        pollCountryCodes =
            PollCountryCodesLabel.encode(
                poll.countryCodes,
            ),
        pollAllowsRevoting = poll.allowsRevoting,
        pollCanGetVoters = poll.canGetVoters,
        pollResultsHidden = !poll.canSeeResults,
        pollCloseDate = poll.closeDate,
    )

private fun applySavedMessagesUpdate(
    obj: TdApi.Object,
    applyTopic: (TdApi.UpdateSavedMessagesTopic) -> Unit,
    applyTopicCount: (TdApi.UpdateSavedMessagesTopicCount) -> Unit,
    applyTags: (TdApi.UpdateSavedMessagesTags) -> Unit,
): Boolean {
    when (obj.constructor) {
        TdApi.UpdateSavedMessagesTopic.CONSTRUCTOR ->
            applyTopic(obj as TdApi.UpdateSavedMessagesTopic)
        TdApi.UpdateSavedMessagesTopicCount.CONSTRUCTOR ->
            applyTopicCount(obj as TdApi.UpdateSavedMessagesTopicCount)
        TdApi.UpdateSavedMessagesTags.CONSTRUCTOR ->
            applyTags(obj as TdApi.UpdateSavedMessagesTags)
        else -> return false
    }
    return true
}

private fun applyChatCountUpdate(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    obj: TdApi.Object,
): Boolean {
    when (obj.constructor) {
        TdApi.UpdateChatUnreadMentionCount.CONSTRUCTOR ->
            applyUnreadMentionCount(mutateChat, obj as TdApi.UpdateChatUnreadMentionCount)
        TdApi.UpdateChatUnreadReactionCount.CONSTRUCTOR ->
            applyUnreadReactionCount(mutateChat, obj as TdApi.UpdateChatUnreadReactionCount)
        TdApi.UpdateChatUnreadPollVoteCount.CONSTRUCTOR ->
            applyUnreadPollVoteCount(mutateChat, obj as TdApi.UpdateChatUnreadPollVoteCount)
        TdApi.UpdateChatHasScheduledMessages.CONSTRUCTOR ->
            applyHasScheduledMessages(mutateChat, obj as TdApi.UpdateChatHasScheduledMessages)
        TdApi.UpdateChatHasProtectedContent.CONSTRUCTOR ->
            applyHasProtectedContent(mutateChat, obj as TdApi.UpdateChatHasProtectedContent)
        TdApi.UpdateChatViewAsTopics.CONSTRUCTOR ->
            applyViewAsTopics(mutateChat, obj as TdApi.UpdateChatViewAsTopics)
        TdApi.UpdateChatIsTranslatable.CONSTRUCTOR ->
            applyIsTranslatable(mutateChat, obj as TdApi.UpdateChatIsTranslatable)
        else -> return false
    }
    return true
}

private fun applyChatFlagUpdate(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    obj: TdApi.Object,
    resolveCachedSenderName: (TdApi.MessageSender?) -> String,
    tdClient: () -> Client?,
): Boolean {
    when (obj.constructor) {
        TdApi.UpdateChatHasWelcomeMessages.CONSTRUCTOR ->
            applyHasWelcomeMessages(mutateChat, obj as TdApi.UpdateChatHasWelcomeMessages)
        TdApi.UpdateChatWelcomeMessages.CONSTRUCTOR ->
            applyWelcomeMessages(mutateChat, obj as TdApi.UpdateChatWelcomeMessages)
        TdApi.UpdateChatDefaultDisableNotification.CONSTRUCTOR ->
            applyDefaultDisableNotification(
                mutateChat,
                obj as TdApi.UpdateChatDefaultDisableNotification,
            )
        TdApi.UpdateChatBlockList.CONSTRUCTOR ->
            applyBlockList(mutateChat, obj as TdApi.UpdateChatBlockList)
        TdApi.UpdateChatVideoChat.CONSTRUCTOR ->
            applyVideoChat(mutateChat, obj as TdApi.UpdateChatVideoChat)
        TdApi.UpdateChatPendingJoinRequests.CONSTRUCTOR ->
            applyPendingJoinRequests(mutateChat, obj as TdApi.UpdateChatPendingJoinRequests)
        TdApi.UpdateChatEmojiStatus.CONSTRUCTOR ->
            applyEmojiStatus(mutateChat, obj as TdApi.UpdateChatEmojiStatus)
        TdApi.UpdateChatReplyMarkup.CONSTRUCTOR ->
            applyReplyMarkup(mutateChat, obj as TdApi.UpdateChatReplyMarkup)
        TdApi.UpdateChatAccentColors.CONSTRUCTOR ->
            applyAccentColors(mutateChat, obj as TdApi.UpdateChatAccentColors)
        else -> return applyChatFlagUpdateMore(mutateChat, obj, resolveCachedSenderName, tdClient)
    }
    return true
}

// Second half of the chat-flag dispatcher, split
// out when the send-as branch (slice 296) pushed
// applyChatFlagUpdate to detekt's cyclomatic
// complexity threshold.
private fun applyChatFlagUpdateMore(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    obj: TdApi.Object,
    resolveCachedSenderName: (TdApi.MessageSender?) -> String,
    tdClient: () -> Client?,
): Boolean {
    when (obj.constructor) {
        TdApi.UpdateChatBusinessBotManageBar.CONSTRUCTOR ->
            applyBusinessBotManageBar(
                mutateChat,
                obj as TdApi.UpdateChatBusinessBotManageBar,
            )
        TdApi.UpdateChatActionBar.CONSTRUCTOR ->
            applyChatActionBar(
                mutateChat,
                obj as TdApi.UpdateChatActionBar,
            )
        TdApi.UpdateChatTextCompositionParameters.CONSTRUCTOR ->
            applyTextCompositionParameters(
                mutateChat,
                obj as TdApi.UpdateChatTextCompositionParameters,
            )
        TdApi.UpdateChatAvailableReactions.CONSTRUCTOR ->
            applyAvailableReactions(
                mutateChat,
                obj as TdApi.UpdateChatAvailableReactions,
            )
        TdApi.UpdateChatMessageSender.CONSTRUCTOR ->
            applyMessageSender(
                mutateChat,
                obj as TdApi.UpdateChatMessageSender,
                resolveCachedSenderName,
                tdClient,
            )
        TdApi.UpdateChatOnlineMemberCount.CONSTRUCTOR ->
            applyOnlineMemberCount(
                mutateChat,
                obj as TdApi.UpdateChatOnlineMemberCount,
            )
        TdApi.UpdateChatPermissions.CONSTRUCTOR ->
            applyChatPermissions(
                mutateChat,
                obj as TdApi.UpdateChatPermissions,
            )
        TdApi.UpdateChatActiveStories.CONSTRUCTOR ->
            applyChatActiveStories(
                mutateChat,
                obj as TdApi.UpdateChatActiveStories,
            )
        TdApi.UpdateChatRevenueAmount.CONSTRUCTOR ->
            applyChatRevenueAmount(
                mutateChat,
                obj as TdApi.UpdateChatRevenueAmount,
            )
        else -> return false
    }
    return true
}

// Slice 487: revenue withdrawal state for
// the chat; display only, never withdraws
// anything or marks anything read.
private fun applyChatRevenueAmount(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatRevenueAmount,
) {
    val revenueWithdrawalEnabled =
        update.revenueAmount?.withdrawalEnabled == true
    val hasAvailableRevenue =
        (update.revenueAmount?.availableAmount ?: 0L) > 0L
    val hasRevenueBalance =
        (update.revenueAmount?.balanceAmount ?: 0L) > 0L
    val hasRevenueTotal =
        (update.revenueAmount?.totalAmount ?: 0L) > 0L
    val revenueState =
        RevenueStateLabel.stateOf(revenueWithdrawalEnabled, hasAvailableRevenue, hasRevenueBalance, hasRevenueTotal)
    mutateChat(update.chatId) {
        if (it.revenueState != revenueState) it.copy(revenueState = revenueState) else it
    }
}

private fun applyChatReadInbox(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatReadInbox,
) {
    // The inbox read position moved (chat opened here or on another device):
    // sync the unread badge and inbox read cursor live. Reflects TDLib state
    // only; this never marks anything read itself.
    mutateChat(update.chatId) {
        if (it.unreadCount != update.unreadCount ||
            it.lastReadInboxMessageId != update.lastReadInboxMessageId
        ) {
            it.copy(
                unreadCount = update.unreadCount,
                lastReadInboxMessageId = update.lastReadInboxMessageId,
            )
        } else {
            it
        }
    }
}

private fun applyUnreadMentionCount(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatUnreadMentionCount,
) {
    mutateChat(update.chatId) {
        if (it.unreadMentionCount != update.unreadMentionCount) {
            it.copy(unreadMentionCount = update.unreadMentionCount)
        } else {
            it
        }
    }
}

private fun applyUnreadReactionCount(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatUnreadReactionCount,
) {
    mutateChat(update.chatId) {
        if (it.unreadReactionCount != update.unreadReactionCount) {
            it.copy(unreadReactionCount = update.unreadReactionCount)
        } else {
            it
        }
    }
}

private fun applyUnreadPollVoteCount(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatUnreadPollVoteCount,
) {
    mutateChat(update.chatId) {
        if (it.unreadPollVoteCount != update.unreadPollVoteCount) {
            it.copy(unreadPollVoteCount = update.unreadPollVoteCount)
        } else {
            it
        }
    }
}

private fun applyHasScheduledMessages(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatHasScheduledMessages,
) {
    mutateChat(update.chatId) {
        if (it.hasScheduledMessages != update.hasScheduledMessages) {
            it.copy(hasScheduledMessages = update.hasScheduledMessages)
        } else {
            it
        }
    }
}

private fun applyHasProtectedContent(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatHasProtectedContent,
) {
    mutateChat(update.chatId) {
        if (it.hasProtectedContent != update.hasProtectedContent) {
            it.copy(hasProtectedContent = update.hasProtectedContent)
        } else {
            it
        }
    }
}

private fun applyViewAsTopics(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatViewAsTopics,
) {
    mutateChat(update.chatId) {
        if (it.viewAsTopics != update.viewAsTopics) {
            it.copy(viewAsTopics = update.viewAsTopics)
        } else {
            it
        }
    }
}

private fun applyIsTranslatable(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatIsTranslatable,
) {
    mutateChat(update.chatId) {
        if (it.isTranslatable != update.isTranslatable) {
            it.copy(isTranslatable = update.isTranslatable)
        } else {
            it
        }
    }
}

private fun applyHasWelcomeMessages(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatHasWelcomeMessages,
) {
    mutateChat(update.chatId) {
        val count = if (update.hasWelcomeMessages) it.welcomeMessageCount else 0
        if (it.hasWelcomeMessages != update.hasWelcomeMessages || it.welcomeMessageCount != count) {
            it.copy(hasWelcomeMessages = update.hasWelcomeMessages, welcomeMessageCount = count)
        } else {
            it
        }
    }
}

private fun applyWelcomeMessages(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatWelcomeMessages,
) {
    val count = (update.messages?.size ?: 0).coerceAtLeast(0)
    mutateChat(update.chatId) {
        if (it.welcomeMessageCount != count || it.hasWelcomeMessages != (count > 0)) {
            it.copy(hasWelcomeMessages = count > 0, welcomeMessageCount = count)
        } else {
            it
        }
    }
}

private fun applyDefaultDisableNotification(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatDefaultDisableNotification,
) {
    mutateChat(update.chatId) {
        if (it.defaultDisableNotification != update.defaultDisableNotification) {
            it.copy(
                defaultDisableNotification = update.defaultDisableNotification,
            )
        } else {
            it
        }
    }
}

private fun applyBlockList(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatBlockList,
) {
    val state = blockListStateOf(update.blockList)
    mutateChat(update.chatId) {
        if (it.blockListState != state) {
            it.copy(blockListState = state)
        } else {
            it
        }
    }
}

private fun applyVideoChat(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatVideoChat,
) {
    val state = videoChatStateOf(update.videoChat)
    val hasDefaultParticipant = videoChatHasDefaultParticipantOf(update.videoChat)
    mutateChat(update.chatId) {
        if (it.videoChatState != state || it.videoChatHasDefaultParticipant != hasDefaultParticipant) {
            it.copy(videoChatState = state, videoChatHasDefaultParticipant = hasDefaultParticipant)
        } else {
            it
        }
    }
}

private fun applyPendingJoinRequests(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatPendingJoinRequests,
) {
    val count = update.pendingJoinRequests?.totalCount ?: 0
    mutateChat(update.chatId) {
        if (it.pendingJoinRequestCount != count) {
            it.copy(pendingJoinRequestCount = count)
        } else {
            it
        }
    }
}

private fun applyEmojiStatus(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatEmojiStatus,
) {
    val hasEmojiStatus = update.emojiStatus != null
    val expirationDate = update.emojiStatus?.expirationDate ?: 0
    mutateChat(update.chatId) {
        if (it.hasEmojiStatus != hasEmojiStatus || it.emojiStatusExpirationDate != expirationDate) {
            it.copy(hasEmojiStatus = hasEmojiStatus, emojiStatusExpirationDate = expirationDate)
        } else {
            it
        }
    }
}

private fun applyReplyMarkup(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatReplyMarkup,
) {
    val hasReplyKeyboard =
        update.replyMarkupMessage != null
    mutateChat(update.chatId) {
        if (it.hasReplyKeyboard != hasReplyKeyboard) {
            it.copy(hasReplyKeyboard = hasReplyKeyboard)
        } else {
            it
        }
    }
}

private fun applyAccentColors(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatAccentColors,
) {
    val hasGiftColors =
        update.upgradedGiftColors != null
    val hasEmojiBackground =
        update.backgroundCustomEmojiId != 0L ||
            update.profileBackgroundCustomEmojiId != 0L
    val hasProfileAccentColor =
        update.profileAccentColorId != -1
    mutateChat(update.chatId) {
        if (it.hasGiftColors != hasGiftColors ||
            it.hasEmojiBackground != hasEmojiBackground ||
            it.hasProfileAccentColor != hasProfileAccentColor
        ) {
            it.copy(
                hasGiftColors = hasGiftColors,
                hasEmojiBackground = hasEmojiBackground,
                hasProfileAccentColor = hasProfileAccentColor,
            )
        } else {
            it
        }
    }
}

private fun applyBusinessBotManageBar(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatBusinessBotManageBar,
) {
    val hasBusinessBotManageBar =
        update.businessBotManageBar != null
    val businessBotPaused =
        update.businessBotManageBar?.isBotPaused == true
    val businessBotCannotReply =
        update.businessBotManageBar?.let { !it.isBotPaused && !it.canBotReply } == true
    mutateChat(update.chatId) {
        if (it.hasBusinessBotManageBar != hasBusinessBotManageBar || it.businessBotPaused != businessBotPaused ||
            it.businessBotCannotReply != businessBotCannotReply
        ) {
            it.copy(
                hasBusinessBotManageBar = hasBusinessBotManageBar,
                businessBotPaused = businessBotPaused,
                businessBotCannotReply = businessBotCannotReply,
            )
        } else {
            it
        }
    }
}

private fun applyChatActionBar(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatActionBar,
) {
    val actionBarInfo = chatActionBarInfo(update.actionBar)
    val actionBarState = actionBarInfo?.state ?: 0
    mutateChat(update.chatId) {
        if (it.actionBarState != actionBarState || it.actionBarInfo != actionBarInfo) {
            it.copy(
                actionBarState = actionBarState,
                actionBarInfo = actionBarInfo,
            )
        } else {
            it
        }
    }
}

private fun applyAvailableReactions(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatAvailableReactions,
) {
    val availableReactionsState =
        availableReactionsStateOf(update.availableReactions)
    mutateChat(update.chatId) {
        if (it.availableReactionsState != availableReactionsState) {
            it.copy(
                availableReactionsState = availableReactionsState,
            )
        } else {
            it
        }
    }
}

private fun applyTextCompositionParameters(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatTextCompositionParameters,
) {
    val hasTextComposition =
        update.textCompositionParameters != null
    val textCompositionFixText =
        update.textCompositionParameters?.fixText == true
    val textCompositionAddEmojis =
        update.textCompositionParameters?.addEmojis == true
    val aiTranslateLanguage =
        TextCompositionLabel.normalizeLanguage(
            update.textCompositionParameters?.translateToLanguageCode,
        )
    val aiStyleName =
        normalizeAiStyleName(
            update.textCompositionParameters?.styleName,
        )
    mutateChat(update.chatId) {
        it.copy(
            hasTextComposition = hasTextComposition,
            textCompositionFixText = textCompositionFixText,
            textCompositionAddEmojis = textCompositionAddEmojis,
            aiTranslateLanguage = aiTranslateLanguage,
            aiStyleName = aiStyleName,
        )
    }
}

private fun applyMessageSender(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatMessageSender,
    resolveCachedSenderName: (TdApi.MessageSender?) -> String,
    tdClient: () -> Client?,
) {
    var needsNameFetch = false
    mutateChat(update.chatId) { current ->
        val identity =
            extractMessageSenderIdentity(
                sender = update.messageSenderId,
                existingModel = current,
                targetChatId = update.chatId,
                fallbackChatTitle = current.title,
                resolveCachedSenderName = resolveCachedSenderName,
            )
        needsNameFetch = identity.hasChoice && identity.displayName.isEmpty()
        val info = identity.toInfoOrNull()
        val unchanged =
            current.hasMessageSenderChoice == identity.hasChoice &&
                current.messageSenderInfo == info
        if (unchanged) {
            current
        } else {
            current.copy(
                hasMessageSenderChoice = identity.hasChoice,
                messageSenderInfo = info,
            )
        }
    }
    if (needsNameFetch) {
        fetchMissingSenderName(update.chatId, update.messageSenderId, mutateChat, tdClient)
    }
}

private fun fetchMissingSenderName(
    chatId: Long,
    sender: TdApi.MessageSender?,
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    tdClient: () -> Client?,
) {
    val client = tdClient() ?: return
    when (sender) {
        is TdApi.MessageSenderUser ->
            client.send(TdApi.GetUser(sender.userId)) { obj ->
                val resolved = (obj as? TdApi.User)?.let(::formatTdUserDisplayName).orEmpty()
                if (resolved.isNotEmpty()) {
                    mutateChat(chatId) { current ->
                        val info = current.messageSenderInfo
                        if (info != null && info.userId == sender.userId && info.displayName != resolved) {
                            current.copy(messageSenderInfo = info.copy(displayName = resolved))
                        } else {
                            current
                        }
                    }
                }
            }
        is TdApi.MessageSenderChat ->
            client.send(TdApi.GetChat(sender.chatId)) { obj ->
                val resolved = (obj as? TdApi.Chat)?.title?.trim().orEmpty()
                if (resolved.isNotEmpty()) {
                    mutateChat(chatId) { current ->
                        val info = current.messageSenderInfo
                        if (info != null && info.chatId == sender.chatId && info.displayName != resolved) {
                            current.copy(messageSenderInfo = info.copy(displayName = resolved))
                        } else {
                            current
                        }
                    }
                }
            }
        else -> Unit
    }
}

private fun applyOnlineMemberCount(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatOnlineMemberCount,
) {
    mutateChat(update.chatId) {
        if (it.onlineMemberCount != update.onlineMemberCount) {
            it.copy(
                onlineMemberCount = update.onlineMemberCount,
            )
        } else {
            it
        }
    }
}

private fun applyChatActiveStories(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatActiveStories,
) {
    val stories = update.activeStories.stories.orEmpty()
    val state =
        ActiveStoryLabel.stateOfStories(
            hasStories = stories.isNotEmpty(),
            hasUnread = stories.any { it.storyId > update.activeStories.maxReadStoryId },
            hasLive = stories.any { it.isLive },
        )
    mutateChat(update.activeStories.chatId) {
        if (it.activeStoryState != state) it.copy(activeStoryState = state) else it
    }
}

private fun applyChatPermissions(
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    update: TdApi.UpdateChatPermissions,
) {
    mutateChat(update.chatId) {
        val isReadOnlyGroup =
            readOnlyGroupOf(it.chatType, update.permissions)
        val isTextOnlyGroup =
            textOnlyGroupOf(it.chatType, update.permissions)
        val isReactionsOffGroup =
            reactionsOffGroupOf(it.chatType, update.permissions)
        val isLinkPreviewsOffGroup =
            linkPreviewsOffGroupOf(it.chatType, update.permissions)
        val isPinningOffGroup =
            pinningOffGroupOf(it.chatType, update.permissions)
        val isInvitesOffGroup =
            invitesOffGroupOf(it.chatType, update.permissions)
        val isOtherMessagesOffGroup =
            otherMessagesOffGroupOf(it.chatType, update.permissions)
        val isPollsOffGroup =
            pollsOffGroupOf(it.chatType, update.permissions)
        val isInfoLockedGroup =
            infoLockedGroupOf(it.chatType, update.permissions)
        val isTopicsLockedGroup =
            topicsLockedGroupOf(
                it.chatType,
                it.isForum || it.viewAsTopics,
                update.permissions,
            )
        val isTagEditableGroup =
            tagEditableGroupOf(it.chatType, update.permissions)
        val updated =
            it.copy(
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
            )
        if (updated != it) updated else it
    }
}
