package com.teleflip.app.telegram

import android.util.Log
import com.teleflip.app.model.ActiveStoryLabel
import com.teleflip.app.model.BasicGroupCreatorLabel
import com.teleflip.app.model.BasicGroupStateLabel
import com.teleflip.app.model.BotCommandCountLabel
import com.teleflip.app.model.BotVerificationIconLabel
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatAdminPinRights
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatSecondaryMetadata
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ContactModel
import com.teleflip.app.model.InviteLinkExpiredMembersLabel
import com.teleflip.app.model.InviteLinkExpiryLabel
import com.teleflip.app.model.MemberUntilLabel
import com.teleflip.app.model.MemoryTrimPolicy
import com.teleflip.app.model.MyRoleLabel
import com.teleflip.app.model.PaidInviteLinkLabel
import com.teleflip.app.model.PrimaryInviteLinkLabel
import com.teleflip.app.model.PublicUsernameLabel
import com.teleflip.app.model.RestrictedChatLabel
import com.teleflip.app.model.SecondaryUsernameLabel
import com.teleflip.app.model.SecretChatOriginLabel
import com.teleflip.app.model.SecretChatStateLabel
import com.teleflip.app.model.SlowModeState
import com.teleflip.app.model.StatusRefreshPolicy
import com.teleflip.app.model.VerificationWarningLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Presence and slow-mode state (supergroup forum flag, slow-mode
 * cooldowns, contacts list, live user statuses), extracted
 * verbatim from TelegramManager (CODE-01 slice 108).
 * TelegramManager keeps delegating stubs; the coroutine scope,
 * TDLib client provider, shared chat StateFlow/maps, supergroup
 * id map, user cache and query/cache callbacks arrive as seams
 * so behaviour is unchanged. The slow-mode/contacts/status
 * StateFlows move with the cluster; account switching and the
 * contact-sync/contact-profile/message-send seams reach them
 * through the accessors at the end of the class.
 */
@Suppress("LongParameterList")
class PresenceFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val chats: MutableStateFlow<List<ChatModel>>,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val pendingChats: MutableMap<Long, ChatModel>,
    private val supergroupToChatIdMap: BoundedCache<Long, Long>,
    private val userCache: BoundedCache<Long, TdApi.User>,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val updateUserCache: (TdApi.User) -> Unit,
    private val scheduleChatListFlush: (needsSort: Boolean) -> Unit,
    private val tag: String,
    // Basic-group id map (slice 349), mirroring
    // supergroupToChatIdMap; the default keeps
    // older constructions compiling, the manager
    // passes the shared one.
    private val basicGroupToChatIdMap: BoundedCache<Long, Long> =
        BoundedCache(2048),
    private val openChatId: () -> Long = { 0L },
    private val currentUserId: () -> Long? = { null },
    private val maxSlowModeEntries: Int = TelegramManager.SLOW_MODE_STATE_CACHE_LIMIT,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val onChatAdminPinRights: (Long, ChatAdminPinRights) -> Unit = { _, _ -> },
) {
    /**
     * Record a supergroup's forum state on its chat model. Forum
     * state lives on TdApi.Supergroup, not TdApi.Chat, and was
     * never read before: ChatModel.isForum stayed false for every
     * real forum supergroup, so topic navigation never engaged
     * from the chat list (Joe, Dec 10 2026). Slice 309 also
     * records the scam/fake verification warning, the
     * restriction/sensitive-content marking, the
     * paid-message star cost, the automatic-
     * translation flag, the linked-chat flag, the
     * join-by-request flag, and the join-to-send
     * flag from the same object, which
     * were likewise never read. Display only;
     * never marks anything read.
     */
    fun applySupergroupForumState(supergroup: TdApi.Supergroup) {
        val chatId = supergroupToChatIdMap[supergroup.id] ?: return
        val isForum = supergroup.isForum && !supergroup.isChannel
        val verificationWarningState =
            VerificationWarningLabel.stateOf(isScam = supergroup.verificationStatus?.isScam ?: false, isFake = supergroup.verificationStatus?.isFake ?: false)
        val isVerified = supergroup.verificationStatus?.isVerified ?: false
        val restrictionState =
            RestrictedChatLabel.stateOf(
                hasRestriction = supergroup.restrictionInfo != null,
                hasSensitiveContent =
                    supergroup.restrictionInfo?.hasSensitiveContent
                        ?: false,
            )
        val paidMessageStarCount = supergroup.paidMessageStarCount.coerceAtLeast(0L)
        val myRoleState =
            MyRoleLabel.stateOf(
                isCreator = supergroup.status is TdApi.ChatMemberStatusCreator,
                isAdministrator = supergroup.status is TdApi.ChatMemberStatusAdministrator,
            )
        onChatAdminPinRights(chatId, extractAdminPinRights(supergroup.status))
        val publicUsername = PublicUsernameLabel.normalize(supergroup.usernames?.activeUsernames)
        val hasCollectibleUsername = PublicUsernameLabel.hasCollectible(supergroup.usernames?.collectibleUsernames)
        val hasDisabledUsername = PublicUsernameLabel.hasDisabled(supergroup.usernames?.disabledUsernames)
        val hasSecondaryUsername = SecondaryUsernameLabel.hasSecondary(supergroup.usernames?.secondaryUsername)
        val hasBotVerificationIcon = BotVerificationIconLabel.hasIcon(supergroup.verificationStatus?.botVerificationIconCustomEmojiId)
        val activeStoryState =
            ActiveStoryLabel.stateOf(
                isUnread = supergroup.activeStoryState is TdApi.ActiveStoryStateUnread,
                isRead = supergroup.activeStoryState is TdApi.ActiveStoryStateRead,
                isLive = supergroup.activeStoryState is TdApi.ActiveStoryStateLive,
            )
        val changedPending =
            applySupergroupStateTo(
                pendingChats,
                chatId,
                isForum,
                verificationWarningState,
                isVerified,
                restrictionState,
                paidMessageStarCount,
                supergroup.hasAutomaticTranslation,
                supergroup.hasLinkedChat,
                supergroup.joinByRequest,
                supergroup.joinToSendMessages,
                supergroup.hasLocation,
                supergroup.isDirectMessagesGroup,
                supergroup.isBroadcastGroup,
                supergroup.hasDirectMessagesGroup,
                supergroup.hasForumTabs,
                supergroup.isAdministeredDirectMessagesGroup,
                supergroup.signMessages,
                supergroup.showMessageSender,
                supergroup.hasForumSidebar,
                supergroup.isSlowModeEnabled,
                supergroup.boostLevel.coerceAtLeast(0),
                supergroup.memberCount.coerceAtLeast(0),
                supergroup.date.coerceAtLeast(0),
                myRoleState, MemberUntilLabel.untilOf(supergroup.status), isMemberStatus(supergroup.status),
                publicUsername,
                hasCollectibleUsername,
                hasDisabledUsername, hasSecondaryUsername, hasBotVerificationIcon,
                activeStoryState,
            )
        val changedLive =
            applySupergroupStateTo(
                chatMap,
                chatId,
                isForum,
                verificationWarningState,
                isVerified,
                restrictionState,
                paidMessageStarCount,
                supergroup.hasAutomaticTranslation,
                supergroup.hasLinkedChat,
                supergroup.joinByRequest,
                supergroup.joinToSendMessages,
                supergroup.hasLocation,
                supergroup.isDirectMessagesGroup,
                supergroup.isBroadcastGroup,
                supergroup.hasDirectMessagesGroup,
                supergroup.hasForumTabs,
                supergroup.isAdministeredDirectMessagesGroup,
                supergroup.signMessages,
                supergroup.showMessageSender,
                supergroup.hasForumSidebar,
                supergroup.isSlowModeEnabled,
                supergroup.boostLevel.coerceAtLeast(0),
                supergroup.memberCount.coerceAtLeast(0),
                supergroup.date.coerceAtLeast(0),
                myRoleState, MemberUntilLabel.untilOf(supergroup.status), isMemberStatus(supergroup.status),
                publicUsername,
                hasCollectibleUsername,
                hasDisabledUsername, hasSecondaryUsername, hasBotVerificationIcon,
                activeStoryState,
            )
        if (changedPending || changedLive) {
            scheduleChatListFlush(false)
        }
    }

    @Suppress("LongParameterList")
    private fun applySupergroupStateTo(
        chatsById: MutableMap<Long, ChatModel>,
        chatId: Long,
        isForum: Boolean,
        verificationWarningState: Int,
        isVerified: Boolean,
        restrictionState: Int,
        paidMessageStarCount: Long,
        hasAutomaticTranslation: Boolean,
        hasLinkedChat: Boolean,
        joinByRequest: Boolean,
        joinToSendMessages: Boolean,
        hasLocation: Boolean,
        isDirectMessagesGroup: Boolean,
        isBroadcastGroup: Boolean,
        hasDirectMessagesGroup: Boolean,
        hasForumTabs: Boolean,
        isAdministeredDirectMessagesGroup: Boolean,
        signMessages: Boolean,
        showMessageSender: Boolean,
        hasForumSidebar: Boolean,
        isSlowModeEnabled: Boolean,
        boostLevel: Int,
        memberCount: Int,
        supergroupCreatedDate: Int,
        myRoleState: Int,
        myMemberUntilDate: Int,
        isMember: Boolean,
        publicUsername: String,
        hasCollectibleUsername: Boolean,
        hasDisabledUsername: Boolean,
        hasSecondaryUsername: Boolean,
        hasBotVerificationIcon: Boolean,
        activeStoryState: Int,
    ): Boolean {
        var changed = false
        synchronized(chatsById) {
            chatsById[chatId]?.let { existing ->
                val coreChanged =
                    existing.isForum != isForum ||
                        existing.verificationWarningState != verificationWarningState ||
                        existing.restrictionState != restrictionState ||
                        existing.paidMessageStarCount != paidMessageStarCount
                val membershipChanged = existing.isMember != isMember
                val meta = existing.secondaryMetadata ?: ChatSecondaryMetadata.EMPTY
                val secondaryChanged =
                    hasSupergroupFlagChange(
                        meta, isVerified, hasAutomaticTranslation, hasLinkedChat, joinByRequest,
                        joinToSendMessages, hasLocation, isDirectMessagesGroup, isBroadcastGroup,
                        hasDirectMessagesGroup, hasForumTabs, isAdministeredDirectMessagesGroup,
                        signMessages, showMessageSender, hasForumSidebar, isSlowModeEnabled,
                    ) ||
                        hasSupergroupMetaChange(
                            meta, boostLevel, memberCount, supergroupCreatedDate, myRoleState,
                            myMemberUntilDate, publicUsername, hasCollectibleUsername,
                            hasDisabledUsername, hasSecondaryUsername, hasBotVerificationIcon,
                            activeStoryState,
                        )
                if (coreChanged || membershipChanged || secondaryChanged) {
                    val nextSecondary =
                        if (secondaryChanged) {
                            meta.copy(
                                isVerified = isVerified,
                                hasAutomaticTranslation = hasAutomaticTranslation,
                                hasLinkedChat = hasLinkedChat,
                                joinByRequest = joinByRequest,
                                joinToSendMessages = joinToSendMessages,
                                hasLocation = hasLocation,
                                isDirectMessagesGroup = isDirectMessagesGroup,
                                isBroadcastGroup = isBroadcastGroup,
                                hasDirectMessagesGroup = hasDirectMessagesGroup,
                                hasForumTabs = hasForumTabs,
                                isAdministeredDirectMessagesGroup = isAdministeredDirectMessagesGroup,
                                signMessages = signMessages,
                                showMessageSender = showMessageSender,
                                hasForumSidebar = hasForumSidebar,
                                isSlowModeEnabled = isSlowModeEnabled,
                                boostLevel = boostLevel,
                                memberCount = memberCount,
                                supergroupCreatedDate = supergroupCreatedDate,
                                myRoleState = myRoleState,
                                myMemberUntilDate = myMemberUntilDate,
                                publicUsername = publicUsername,
                                hasCollectibleUsername = hasCollectibleUsername,
                                hasDisabledUsername = hasDisabledUsername,
                                hasSecondaryUsername = hasSecondaryUsername,
                                hasBotVerificationIcon = hasBotVerificationIcon,
                                activeStoryState = activeStoryState,
                            ).orNullIfEmpty()
                        } else {
                            existing.secondaryMetadata
                        }
                    chatsById[chatId] =
                        existing.copy(
                            isForum = isForum,
                            verificationWarningState = verificationWarningState,
                            restrictionState = restrictionState,
                            paidMessageStarCount = paidMessageStarCount,
                            isMember = isMember,
                            secondaryMetadata = nextSecondary,
                        )
                    changed = true
                }
            }
        }
        return changed
    }

    /**
     * Record a basic group's member count, Joe's
     * role and its active/upgraded state (slice
     * 350) on its chat model (slice 349). All live
     * on TdApi.BasicGroup, not TdApi.Chat, and were
     * never read: a basic group showed no member
     * count and no admin/creator marker, unlike a
     * supergroup. They reuse the same ChatModel
     * fields, so populate carry-over, ChatCache
     * persistence and the chat-list markers cover
     * basic groups unchanged. Display only; never
     * marks anything read.
     */
    fun applyBasicGroupState(basicGroup: TdApi.BasicGroup) {
        val chatId = basicGroupToChatIdMap[basicGroup.id] ?: return
        val memberCount = basicGroup.memberCount.coerceAtLeast(0)
        val myRoleState =
            MyRoleLabel.stateOf(
                isCreator = basicGroup.status is TdApi.ChatMemberStatusCreator,
                isAdministrator = basicGroup.status is TdApi.ChatMemberStatusAdministrator,
            )
        val isMember = isMemberStatus(basicGroup.status)
        onChatAdminPinRights(chatId, extractAdminPinRights(basicGroup.status))
        val basicGroupState =
            BasicGroupStateLabel.stateOf(
                isActive = basicGroup.isActive,
                upgradedToSupergroupId = basicGroup.upgradedToSupergroupId,
            )
        val myMemberUntilDate = MemberUntilLabel.untilOf(basicGroup.status)
        val changedPending =
            applyBasicGroupStateTo(pendingChats, chatId, memberCount, myRoleState, isMember, basicGroupState, myMemberUntilDate)
        val changedLive =
            applyBasicGroupStateTo(chatMap, chatId, memberCount, myRoleState, isMember, basicGroupState, myMemberUntilDate)
        if (changedPending || changedLive) {
            scheduleChatListFlush(false)
        }
    }

    private fun extractAdminPinRights(status: TdApi.ChatMemberStatus?): ChatAdminPinRights =
        when (status) {
            is TdApi.ChatMemberStatusCreator ->
                ChatAdminPinRights(
                    isCreator = true,
                    canPinMessages = true,
                    canEditMessages = true,
                )
            is TdApi.ChatMemberStatusAdministrator ->
                ChatAdminPinRights(
                    isCreator = false,
                    canPinMessages = status.rights?.canPinMessages == true,
                    canEditMessages = status.rights?.canEditMessages == true,
                )
            else -> ChatAdminPinRights()
        }

    private fun isMemberStatus(status: TdApi.ChatMemberStatus?): Boolean =
        when (status) {
            is TdApi.ChatMemberStatusLeft -> false
            is TdApi.ChatMemberStatusRestricted -> status.isMember
            else -> true
        }

    /**
     * Record a basic group's hide-members and
     * anti-spam-toggle rights (slice 471) on its
     * chat model. Both live on
     * TdApi.BasicGroupFullInfo, and
     * UpdateBasicGroupFullInfo was never
     * dispatched, so a basic group where the user
     * holds those rights looked exactly like one
     * where they do not; only the supergroup
     * fold (slices 371/374) ever set the shared
     * fields. They reuse the same ChatModel
     * fields, so populate carry-over, ChatCache
     * persistence and the metadata labels cover
     * basic groups unchanged. Display only;
     * never marks anything read and never
     * changes either setting.
     */
    fun applyBasicGroupFullInfo(
        basicGroupId: Long,
        info: TdApi.BasicGroupFullInfo,
    ) {
        val chatId = basicGroupToChatIdMap[basicGroupId] ?: return
        val botCommandCount = BotCommandCountLabel.groupCount(info.botCommands)
        val createdByYou = BasicGroupCreatorLabel.isCreator(info.creatorUserId, currentUserId())
        val hasPrimaryInviteLink = PrimaryInviteLinkLabel.present(info.inviteLink)
        val hasPaidInviteLink = PaidInviteLinkLabel.isPaid(info.inviteLink)
        val inviteLinkExpirationDate = InviteLinkExpiryLabel.expiryOf(info.inviteLink)
        val inviteLinkExpiredMemberCount = InviteLinkExpiredMembersLabel.countOf(info.inviteLink)
        val changedPending =
            applyBasicGroupFullInfoTo(
                pendingChats,
                chatId,
                info.canHideMembers,
                info.canToggleAggressiveAntiSpam,
                botCommandCount,
                hasPrimaryInviteLink,
                hasPaidInviteLink,
                inviteLinkExpirationDate,
                inviteLinkExpiredMemberCount,
                createdByYou,
            )
        val changedLive =
            applyBasicGroupFullInfoTo(
                chatMap,
                chatId,
                info.canHideMembers,
                info.canToggleAggressiveAntiSpam,
                botCommandCount,
                hasPrimaryInviteLink,
                hasPaidInviteLink,
                inviteLinkExpirationDate,
                inviteLinkExpiredMemberCount,
                createdByYou,
            )
        if (changedPending || changedLive) {
            scheduleChatListFlush(false)
        }
    }

    /**
     * Record a secret chat's pending/closed state
     * (slice 352) on its chat model. The state
     * lives on TdApi.SecretChat, not TdApi.Chat,
     * and UpdateSecretChat was never dispatched,
     * so a pending or closed secret chat looked
     * like a working one. The update carries only
     * the secret-chat id, so the chat is found by
     * scanning for its secretChatId. Display only;
     * never marks anything read.
     */
    fun applySecretChatState(secretChat: TdApi.SecretChat) {
        val state =
            SecretChatStateLabel.stateOf(
                isPending = secretChat.state is TdApi.SecretChatStatePending,
                isClosed = secretChat.state is TdApi.SecretChatStateClosed,
            )
        val origin = SecretChatOriginLabel.originOf(secretChat.isOutbound)
        val layer = secretChat.layer.coerceAtLeast(0)
        val changedPending = applySecretChatStateTo(pendingChats, secretChat.id, state, origin, layer)
        val changedLive = applySecretChatStateTo(chatMap, secretChat.id, state, origin, layer)
        if (changedPending || changedLive) {
            scheduleChatListFlush(false)
        }
    }

    private val _slowModeStates = MutableStateFlow<Map<Long, SlowModeState>>(emptyMap())
    val slowModeStates: StateFlow<Map<Long, SlowModeState>> = _slowModeStates.asStateFlow()

    fun getChatIdForSupergroup(supergroupId: Long): Long {
        val cached = supergroupToChatIdMap[supergroupId]
        if (cached != null) return cached
        val chatModel =
            chats.value.find {
                (it.chatType == ChatType.GROUP || it.chatType == ChatType.CHANNEL)
            }
        return chatModel?.id ?: 0L
    }

    fun getSlowModeState(chatId: Long): SlowModeState? {
        val now = clockMs()
        val state = _slowModeStates.value[chatId] ?: return null
        if (isExpiredSlowMode(state, now)) {
            _slowModeStates.update { current -> pruneExpiredSlowMode(current, now) }
            return null
        }
        return state
    }

    fun getSlowModeRemainingSeconds(chatId: Long): Int {
        val now = clockMs()
        val state = _slowModeStates.value[chatId] ?: return 0
        if (isExpiredSlowMode(state, now)) {
            _slowModeStates.update { current -> pruneExpiredSlowMode(current, now) }
            return 0
        }
        return state.remainingSeconds(now)
    }

    fun updateSlowModeCooldown(
        chatId: Long,
        seconds: Int,
    ) {
        if (seconds <= 0) return
        val now = clockMs()
        val expiresAtMs = now + (seconds * 1000L)
        _slowModeStates.update { current ->
            val pruned = pruneExpiredSlowMode(current, now)
            val existing = pruned[chatId]
            val delay = if ((existing?.delaySeconds ?: 0) > 0) existing!!.delaySeconds else seconds
            boundedPutSlowMode(pruned, chatId, SlowModeState(chatId, delay, expiresAtMs))
        }
    }

    fun updateSlowModeStateFromSupergroupInfo(
        chatId: Long,
        delaySeconds: Int,
        expiresInSeconds: Double,
    ) {
        val now = clockMs()
        if (delaySeconds <= 0) {
            _slowModeStates.update { current ->
                val pruned = pruneExpiredSlowMode(current, now)
                if (!pruned.containsKey(chatId)) pruned else pruned - chatId
            }
            return
        }
        val expiresAtMs =
            if (expiresInSeconds > 0) {
                now + (expiresInSeconds * 1000).toLong()
            } else {
                0L
            }
        val state = SlowModeState(chatId, delaySeconds, expiresAtMs)
        _slowModeStates.update { current ->
            val pruned = pruneExpiredSlowMode(current, now)
            boundedPutSlowMode(pruned, chatId, state)
        }
    }

    private fun isExpiredSlowMode(
        state: SlowModeState,
        nowMs: Long,
    ): Boolean = state.expiresAtEpochMs > 0L && state.expiresAtEpochMs <= nowMs

    private fun pruneExpiredSlowMode(
        current: Map<Long, SlowModeState>,
        nowMs: Long,
    ): Map<Long, SlowModeState> {
        if (current.isEmpty()) return current
        var pruned: LinkedHashMap<Long, SlowModeState>? = null
        for ((key, value) in current) {
            if (isExpiredSlowMode(value, nowMs)) {
                if (pruned == null) {
                    pruned = LinkedHashMap(current)
                }
                pruned.remove(key)
            }
        }
        return pruned ?: current
    }

    private fun boundedPutSlowMode(
        current: Map<Long, SlowModeState>,
        chatId: Long,
        state: SlowModeState,
    ): Map<Long, SlowModeState> {
        if (current.containsKey(chatId) && current[chatId] == state && current.size <= maxSlowModeEntries) {
            return current
        }
        val next = LinkedHashMap(current)
        next.remove(chatId)
        next[chatId] = state
        while (next.size > maxSlowModeEntries) {
            next.remove(next.keys.first())
        }
        return next
    }

    private val contactsLock = Any()
    private val contactIndexByUserId = HashMap<Long, Int>()
    private val _contacts = MutableStateFlow<List<ContactModel>>(emptyList())
    val contacts: StateFlow<List<ContactModel>> = _contacts.asStateFlow()

    // Live presence: TDLib reports status changes as updateUserStatus, which
    // the dispatcher applies here. The map is the source of truth for "is
    // this user online right now"; readers fall back to the cached User
    // object for users whose status has never arrived live.
    private val _userStatuses = MutableStateFlow<Map<Long, TdApi.UserStatus>>(emptyMap())
    val userStatuses: StateFlow<Map<Long, TdApi.UserStatus>> = _userStatuses.asStateFlow()

    /** Last status TDLib reported for [userId], from live updates or the user cache. */
    fun getUserStatus(userId: Long): TdApi.UserStatus? = _userStatuses.value[userId] ?: userCache[userId]?.status

    /**
     * Apply a status TDLib reported for a user: keep the live map fresh and
     * refresh the contacts entry, so online / last-seen never goes stale
     * after the initial load.
     */
    fun applyUserStatus(
        userId: Long,
        status: TdApi.UserStatus?,
    ) {
        if (status == null) return
        // Heap slice 2 (Dec 12 OOM family): the connect-time status
        // flood mostly re-reports what the map already holds, and
        // each replacement copied the whole map. Skip the copy when
        // nothing the app reads changed; the contacts refresh below
        // still runs (it no-ops on its own when already current).
        if (!PresenceUpdatePolicy.equivalent(_userStatuses.value[userId], status)) {
            _userStatuses.update {
                PresenceUpdatePolicy.boundedStatuses(it, userId, status, TelegramManager.USER_STATUS_CACHE_LIMIT)
            }
        }
        synchronized(contactsLock) {
            val index = contactIndexByUserId[userId] ?: return
            val current = _contacts.value
            if (index >= current.size) return
            val old = current[index]
            if (old.userId != userId) return
            val newIsOnline = isUserOnline(status)
            val newLastSeen = lastSeenMillis(status)
            if (old.isOnline == newIsOnline && old.lastSeenMillis == newLastSeen) return
            val updated = current.toMutableList()
            updated[index] = old.copy(isOnline = newIsOnline, lastSeenMillis = newLastSeen)
            _contacts.value = updated
        }
    }

    /**
     * Apply a batch of user statuses in a single bounded [_userStatuses] update.
     * When [refreshContacts] is false (the default for bulk contact reloads that
     * publish the full sorted [_contacts] list immediately after), skips
     * scanning and copying [_contacts].
     */
    fun applyUserStatuses(
        statuses: Map<Long, TdApi.UserStatus>,
        refreshContacts: Boolean = false,
    ) {
        if (statuses.isEmpty()) return
        _userStatuses.update { current ->
            PresenceUpdatePolicy.boundedStatuses(
                current = current,
                updates = statuses,
                maxEntries = TelegramManager.USER_STATUS_CACHE_LIMIT,
            )
        }
        if (!refreshContacts) return
        synchronized(contactsLock) {
            val current = _contacts.value
            if (current.isEmpty()) return
            var updated: MutableList<ContactModel>? = null
            for (index in current.indices) {
                val old = current[index]
                val status = statuses[old.userId] ?: continue
                val newIsOnline = isUserOnline(status)
                val newLastSeen = lastSeenMillis(status)
                if (old.isOnline == newIsOnline && old.lastSeenMillis == newLastSeen) continue
                val target = updated ?: current.toMutableList().also { updated = it }
                target[index] = old.copy(isOnline = newIsOnline, lastSeenMillis = newLastSeen)
            }
            updated?.let { _contacts.value = it }
        }
    }

    /** Ask TDLib for one user's fresh status; the result flows through [userStatuses]. */
    fun refreshUserStatus(userId: Long) {
        // Best-effort presence refresh (triage #4): racing client
        // teardown used to escape as an uncaught "TDLib client is
        // null" ERROR report. Fail soft — cached status stays, the
        // next chat open retries.
        if (!StatusRefreshPolicy.shouldAttempt(tdClient() != null)) return
        scope.launch {
            try {
                val user =
                    withTimeoutOrNull(3000L) {
                        sendQuery(TdApi.GetUser(userId))
                    } as? TdApi.User
                if (user != null) updateUserCache(user)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(tag, "Status refresh skipped (${StatusRefreshPolicy.classifyError(e.message)}): ${e.message}")
            }
        }
    }

    /** Mutable slow-mode flow for the chat-profile/message-send seams. */
    val mutableSlowModeStates: MutableStateFlow<Map<Long, SlowModeState>>
        get() = _slowModeStates

    /** Contact sync replaces the whole contacts list. */
    fun setContacts(contacts: List<ContactModel>) {
        synchronized(contactsLock) {
            contactIndexByUserId.clear()
            for (index in contacts.indices) {
                val id = contacts[index].userId
                if (!contactIndexByUserId.containsKey(id)) {
                    contactIndexByUserId[id] = index
                }
            }
            _contacts.value = contacts
        }
    }

    /** Account switch: drop the previous account's contacts and statuses. */
    fun clearContactsAndUserStatuses() {
        synchronized(contactsLock) {
            contactIndexByUserId.clear()
            _contacts.value = emptyList()
        }
        _userStatuses.value = emptyMap()
    }

    /** Account switch: drop the previous account's slow-mode cooldowns. */
    fun clearSlowModeStates() {
        _slowModeStates.value = emptyMap()
    }

    /**
     * Trim non-active slow-mode entries under lookup-cache memory
     * pressure, retaining only the currently open chat when active.
     */
    fun onTrimMemory(level: Int) {
        if (!MemoryTrimPolicy.shouldClearLookupCaches(level)) return
        val activeChatId = openChatId()
        val now = clockMs()
        _slowModeStates.update { current ->
            if (current.isEmpty()) return@update current
            val active =
                if (activeChatId != 0L) {
                    current[activeChatId]?.takeUnless { isExpiredSlowMode(it, now) }
                } else {
                    null
                }
            when {
                active == null -> emptyMap()
                current.size == 1 && current[activeChatId] == active -> current
                else -> mapOf(activeChatId to active)
            }
        }
    }
}

@Suppress("LongParameterList")
private fun applyBasicGroupStateTo(
    chatsById: MutableMap<Long, ChatModel>,
    chatId: Long,
    memberCount: Int,
    myRoleState: Int,
    isMember: Boolean,
    basicGroupState: Int,
    myMemberUntilDate: Int,
): Boolean {
    var changed = false
    synchronized(chatsById) {
        chatsById[chatId]?.let { existing ->
            val secondaryChanged = hasBasicGroupStateChange(existing, memberCount, myRoleState, myMemberUntilDate, basicGroupState)
            val membershipChanged = existing.isMember != isMember
            if (secondaryChanged || membershipChanged) {
                val updated =
                    if (secondaryChanged) {
                        existing.withSecondaryMetadata {
                            it.copy(
                                memberCount = memberCount,
                                myRoleState = myRoleState,
                                myMemberUntilDate = myMemberUntilDate,
                                basicGroupState = basicGroupState,
                            )
                        }
                    } else {
                        existing
                    }
                chatsById[chatId] = if (membershipChanged) updated.copy(isMember = isMember) else updated
                changed = true
            }
        }
    }
    return changed
}

private fun hasBasicGroupStateChange(
    existing: ChatModel,
    memberCount: Int,
    myRoleState: Int,
    myMemberUntilDate: Int,
    basicGroupState: Int,
): Boolean =
    existing.memberCount != memberCount ||
        existing.myRoleState != myRoleState ||
        existing.myMemberUntilDate != myMemberUntilDate ||
        existing.basicGroupState != basicGroupState

@Suppress("LongParameterList")
private fun applyBasicGroupFullInfoTo(
    chatsById: MutableMap<Long, ChatModel>,
    chatId: Long,
    canHideMembers: Boolean,
    canToggleAggressiveAntiSpam: Boolean,
    botCommandCount: Int,
    hasPrimaryInviteLink: Boolean,
    hasPaidInviteLink: Boolean,
    inviteLinkExpirationDate: Int,
    inviteLinkExpiredMemberCount: Int,
    createdByYou: Boolean,
): Boolean {
    var changed = false
    synchronized(chatsById) {
        chatsById[chatId]?.let { existing ->
            if (hasBasicGroupFullInfoChange(
                    existing,
                    canHideMembers,
                    canToggleAggressiveAntiSpam,
                    botCommandCount,
                    hasPrimaryInviteLink,
                    hasPaidInviteLink,
                    inviteLinkExpirationDate,
                    inviteLinkExpiredMemberCount,
                    createdByYou,
                )
            ) {
                chatsById[chatId] =
                    existing.withSecondaryMetadata {
                        it.copy(
                            canHideMembers = canHideMembers,
                            canToggleAggressiveAntiSpam = canToggleAggressiveAntiSpam,
                            botCommandCount = botCommandCount,
                            hasPrimaryInviteLink = hasPrimaryInviteLink,
                            hasPaidInviteLink = hasPaidInviteLink,
                            inviteLinkExpirationDate = inviteLinkExpirationDate,
                            inviteLinkExpiredMemberCount = inviteLinkExpiredMemberCount,
                            basicGroupCreatedByYou = createdByYou,
                        )
                    }
                changed = true
            }
        }
    }
    return changed
}

@Suppress("LongParameterList")
private fun hasBasicGroupFullInfoChange(
    existing: ChatModel,
    canHideMembers: Boolean,
    canToggleAggressiveAntiSpam: Boolean,
    botCommandCount: Int,
    hasPrimaryInviteLink: Boolean,
    hasPaidInviteLink: Boolean,
    inviteLinkExpirationDate: Int,
    inviteLinkExpiredMemberCount: Int,
    createdByYou: Boolean,
): Boolean =
    existing.canHideMembers != canHideMembers ||
        existing.canToggleAggressiveAntiSpam != canToggleAggressiveAntiSpam ||
        existing.botCommandCount != botCommandCount ||
        existing.hasPrimaryInviteLink != hasPrimaryInviteLink ||
        existing.hasPaidInviteLink != hasPaidInviteLink ||
        existing.inviteLinkExpirationDate != inviteLinkExpirationDate ||
        existing.inviteLinkExpiredMemberCount != inviteLinkExpiredMemberCount ||
        existing.basicGroupCreatedByYou != createdByYou

private fun applySecretChatStateTo(
    chatsById: MutableMap<Long, ChatModel>,
    secretChatId: Int,
    state: Int,
    origin: Int,
    layer: Int,
): Boolean {
    var changed = false
    synchronized(chatsById) {
        val entry =
            chatsById.entries.firstOrNull {
                it.value.isSecretChat && it.value.secretChatId == secretChatId
            }
        entry?.let {
            val existing = it.value
            if (existing.secretChatState != state ||
                existing.secretChatOrigin != origin ||
                existing.secretChatLayer != layer
            ) {
                chatsById[it.key] =
                    existing.withSecondaryMetadata { meta ->
                        meta.copy(
                            secretChatState = state,
                            secretChatOrigin = origin,
                            secretChatLayer = layer,
                        )
                    }
                changed = true
            }
        }
    }
    return changed
}

@Suppress("LongParameterList")
private fun hasSupergroupFlagChange(
    meta: ChatSecondaryMetadata,
    isVerified: Boolean,
    hasAutomaticTranslation: Boolean,
    hasLinkedChat: Boolean,
    joinByRequest: Boolean,
    joinToSendMessages: Boolean,
    hasLocation: Boolean,
    isDirectMessagesGroup: Boolean,
    isBroadcastGroup: Boolean,
    hasDirectMessagesGroup: Boolean,
    hasForumTabs: Boolean,
    isAdministeredDirectMessagesGroup: Boolean,
    signMessages: Boolean,
    showMessageSender: Boolean,
    hasForumSidebar: Boolean,
    isSlowModeEnabled: Boolean,
): Boolean =
    hasSupergroupCoreFlagChange(
        meta,
        isVerified,
        hasAutomaticTranslation,
        hasLinkedChat,
        joinByRequest,
        joinToSendMessages,
        hasLocation,
        isDirectMessagesGroup,
        isBroadcastGroup,
    ) ||
        hasSupergroupUiFlagChange(
            meta,
            hasDirectMessagesGroup,
            hasForumTabs,
            isAdministeredDirectMessagesGroup,
            signMessages,
            showMessageSender,
            hasForumSidebar,
            isSlowModeEnabled,
        )

@Suppress("LongParameterList")
private fun hasSupergroupCoreFlagChange(
    meta: ChatSecondaryMetadata,
    isVerified: Boolean,
    hasAutomaticTranslation: Boolean,
    hasLinkedChat: Boolean,
    joinByRequest: Boolean,
    joinToSendMessages: Boolean,
    hasLocation: Boolean,
    isDirectMessagesGroup: Boolean,
    isBroadcastGroup: Boolean,
): Boolean =
    meta.isVerified != isVerified ||
        meta.hasAutomaticTranslation != hasAutomaticTranslation ||
        meta.hasLinkedChat != hasLinkedChat ||
        meta.joinByRequest != joinByRequest ||
        meta.joinToSendMessages != joinToSendMessages ||
        meta.hasLocation != hasLocation ||
        meta.isDirectMessagesGroup != isDirectMessagesGroup ||
        meta.isBroadcastGroup != isBroadcastGroup

@Suppress("LongParameterList")
private fun hasSupergroupUiFlagChange(
    meta: ChatSecondaryMetadata,
    hasDirectMessagesGroup: Boolean,
    hasForumTabs: Boolean,
    isAdministeredDirectMessagesGroup: Boolean,
    signMessages: Boolean,
    showMessageSender: Boolean,
    hasForumSidebar: Boolean,
    isSlowModeEnabled: Boolean,
): Boolean =
    meta.hasDirectMessagesGroup != hasDirectMessagesGroup ||
        meta.hasForumTabs != hasForumTabs ||
        meta.isAdministeredDirectMessagesGroup != isAdministeredDirectMessagesGroup ||
        meta.signMessages != signMessages ||
        meta.showMessageSender != showMessageSender ||
        meta.hasForumSidebar != hasForumSidebar ||
        meta.isSlowModeEnabled != isSlowModeEnabled

@Suppress("LongParameterList")
private fun hasSupergroupMetaChange(
    meta: ChatSecondaryMetadata,
    boostLevel: Int,
    memberCount: Int,
    supergroupCreatedDate: Int,
    myRoleState: Int,
    myMemberUntilDate: Int,
    publicUsername: String,
    hasCollectibleUsername: Boolean,
    hasDisabledUsername: Boolean,
    hasSecondaryUsername: Boolean,
    hasBotVerificationIcon: Boolean,
    activeStoryState: Int,
): Boolean =
    meta.boostLevel != boostLevel ||
        meta.memberCount != memberCount ||
        meta.supergroupCreatedDate != supergroupCreatedDate ||
        meta.myRoleState != myRoleState ||
        meta.myMemberUntilDate != myMemberUntilDate ||
        meta.publicUsername != publicUsername ||
        meta.hasCollectibleUsername != hasCollectibleUsername ||
        meta.hasDisabledUsername != hasDisabledUsername ||
        meta.hasSecondaryUsername != hasSecondaryUsername ||
        meta.hasBotVerificationIcon != hasBotVerificationIcon ||
        meta.activeStoryState != activeStoryState
