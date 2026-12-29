package com.teleflip.app.telegram

import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.GroupSettingsPolicy
import com.teleflip.app.model.PaidMessageSettingsPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * TDLib flow for the dedicated Group / Channel Settings submenu:
 * public username, content protection, new-member history visibility,
 * channel post signatures, linked discussion group, Topics mode, and
 * allowed reactions.
 *
 * Every write re-fetches chat type and caller permissions from TDLib
 * before sending the mutation, matching [GroupInfoEditFlow].
 */
@Suppress("LongParameterList")
class GroupSettingsFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val onProtectedContentUpdated: (Long, Boolean) -> Unit = { _, _ -> },
    private val onSignMessagesUpdated: (Long, Boolean) -> Unit = { _, _ -> },
    private val onLinkedChatUpdated: (Long, Boolean) -> Unit = { _, _ -> },
    private val onDirectMessagesUpdated: (Long, Boolean) -> Unit = { _, _ -> },
    private val onForumStateUpdated: (Long, Boolean) -> Unit = { _, _ -> },
    private val onAggressiveAntiSpamUpdated: (Long, Boolean) -> Unit = { _, _ -> },
    private val onHiddenMembersUpdated: (Long, Boolean) -> Unit = { _, _ -> },
    private val onAvailableReactionsUpdated: (Long, Int) -> Unit = { _, _ -> },
) {
    private data class SelfRole(
        val status: GroupInfoEditPolicy.SelfStatus,
        val adminCanChangeInfo: Boolean,
        val adminCanManageDirectMessages: Boolean,
    )

    fun loadGroupSettings(
        chatId: Long,
        onResult: (GroupSettingsPolicy.Settings?, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(null, TelegramCallbackErrors.notInitialized("GroupSettingsFlow"))
            return
        }
        scope.launch {
            try {
                val settings = settingsState(chatId)
                withContext(Dispatchers.Main) { onResult(settings, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(null, e.message ?: "Could not load group settings")
                }
            }
        }
    }

    fun updateGroupUsername(
        chatId: Long,
        rawUsername: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val cleaned = GroupSettingsPolicy.cleanUsername(rawUsername)
        if (cleaned == null) {
            onResult(
                false,
                "Username must be ${GroupSettingsPolicy.MIN_USERNAME_LENGTH}-" +
                    "${GroupSettingsPolicy.MAX_USERNAME_LENGTH} letters, numbers, or underscores",
            )
            return
        }
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("GroupSettingsFlow"))
            return
        }
        scope.launch {
            try {
                val settings = settingsState(chatId)
                val supergroupId =
                    settings.supergroupId
                        ?: error("Public usernames are only available for supergroups and channels")
                if (!settings.capabilities.canEditUsername) {
                    error("Only the chat owner can change the public username")
                }
                if (cleaned.isNotEmpty() && !cleaned.equals(settings.username, ignoreCase = true)) {
                    verifyUsernameAvailable(chatId, cleaned)
                }
                sendQuery(TdApi.SetSupergroupUsername(supergroupId, cleaned))
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not update username")
                }
            }
        }
    }

    fun toggleProtectedContent(
        chatId: Long,
        enabled: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("GroupSettingsFlow"))
            return
        }
        scope.launch {
            try {
                val settings = settingsState(chatId)
                if (!settings.capabilities.canToggleProtectedContent) {
                    error("Only the chat owner can change content protection")
                }
                sendQuery(TdApi.ToggleChatHasProtectedContent(chatId, enabled))
                onProtectedContentUpdated(chatId, enabled)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not update content protection")
                }
            }
        }
    }

    fun toggleHistoryVisibility(
        chatId: Long,
        isAllHistoryAvailable: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("GroupSettingsFlow"))
            return
        }
        scope.launch {
            try {
                val settings = settingsState(chatId)
                val supergroupId = settings.supergroupId
                if (supergroupId == null || settings.isChannel) {
                    error("Chat history visibility is only available for supergroups")
                }
                if (!settings.capabilities.canToggleHistory) {
                    error("You need the Change info permission to change chat history visibility")
                }
                sendQuery(
                    TdApi.ToggleSupergroupIsAllHistoryAvailable(supergroupId, isAllHistoryAvailable),
                )
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not update chat history visibility")
                }
            }
        }
    }

    fun toggleSignMessages(
        chatId: Long,
        enabled: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("GroupSettingsFlow"))
            return
        }
        scope.launch {
            try {
                val settings = settingsState(chatId)
                val supergroupId = settings.supergroupId
                if (supergroupId == null || !settings.isChannel) {
                    error("Post signatures are only available for channels")
                }
                if (!settings.capabilities.canToggleSignMessages) {
                    error("You need the Change info permission to change post signatures")
                }
                val showSender = if (enabled) settings.flags.showMessageSender else false
                sendQuery(TdApi.ToggleSupergroupSignMessages(supergroupId, enabled, showSender))
                onSignMessagesUpdated(chatId, enabled)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not update post signatures")
                }
            }
        }
    }

    fun loadSuitableDiscussionChats(
        chatId: Long,
        onResult: (List<GroupSettingsPolicy.DiscussionChatOption>, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(emptyList(), TelegramCallbackErrors.notInitialized("GroupSettingsFlow"))
            return
        }
        scope.launch {
            try {
                val settings = settingsState(chatId)
                if (!settings.isChannel) {
                    error("Discussion groups can only be linked to channels")
                }
                if (!settings.capabilities.canManageDiscussionGroup) {
                    error("You need the Change info permission to manage the discussion group")
                }
                val chats = sendQuery(TdApi.GetSuitableDiscussionChats()) as TdApi.Chats
                val options =
                    (chats.chatIds ?: LongArray(0)).map { candidateId ->
                        val title =
                            runCatching {
                                (sendQuery(TdApi.GetChat(candidateId)) as? TdApi.Chat)
                                    ?.title
                                    ?.trim()
                            }.getOrNull().orEmpty().ifEmpty { "Group #$candidateId" }
                        GroupSettingsPolicy.DiscussionChatOption(candidateId, title)
                    }
                withContext(Dispatchers.Main) { onResult(options, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(emptyList(), e.message ?: "Could not load suitable discussion groups")
                }
            }
        }
    }

    fun setDiscussionGroup(
        chatId: Long,
        discussionChatId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("GroupSettingsFlow"))
            return
        }
        scope.launch {
            try {
                val settings = settingsState(chatId)
                if (!settings.isChannel) {
                    error("Discussion groups can only be linked to channels")
                }
                if (!settings.capabilities.canManageDiscussionGroup) {
                    error("You need the Change info permission to manage the discussion group")
                }
                sendQuery(TdApi.SetChatDiscussionGroup(chatId, discussionChatId))
                onLinkedChatUpdated(chatId, discussionChatId != 0L)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not update discussion group")
                }
            }
        }
    }

    fun setDirectMessagesGroup(
        chatId: Long,
        isEnabled: Boolean,
        paidMessageStarCount: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val effectiveStarCount = if (isEnabled) paidMessageStarCount else 0L
        if (!PaidMessageSettingsPolicy.isValidStarCount(effectiveStarCount)) {
            onResult(
                false,
                "Star price must be between 0 and ${PaidMessageSettingsPolicy.MAX_STAR_COUNT}",
            )
            return
        }
        if (tdClient() == null) {
            onResult(false, "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val settings = settingsState(chatId)
                if (!settings.isChannel) {
                    error("Direct messages can only be configured for channels")
                }
                if (!settings.capabilities.canManageDirectMessages) {
                    error("You need permission to manage channel direct messages")
                }
                sendQuery(TdApi.SetChatDirectMessagesGroup(chatId, isEnabled, effectiveStarCount))
                onDirectMessagesUpdated(chatId, isEnabled)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not update direct messages settings")
                }
            }
        }
    }

    fun toggleTopicsMode(
        chatId: Long,
        enabled: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("GroupSettingsFlow"))
            return
        }
        scope.launch {
            try {
                val settings = settingsState(chatId)
                val supergroupId = settings.supergroupId
                if (supergroupId == null || settings.isChannel) {
                    error("Topics mode is only available for supergroups")
                }
                if (!settings.capabilities.canToggleTopics) {
                    error("Only the group owner can toggle Topics mode")
                }
                val hasForumTabs = if (enabled) settings.flags.hasForumTabs else false
                val hasForumSidebar = if (enabled) settings.flags.hasForumSidebar else false
                sendQuery(
                    TdApi.ToggleSupergroupIsForum(
                        supergroupId,
                        enabled,
                        hasForumTabs,
                        hasForumSidebar,
                    ),
                )
                onForumStateUpdated(chatId, enabled)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not update Topics mode")
                }
            }
        }
    }

    fun toggleAggressiveAntiSpam(
        chatId: Long,
        enabled: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) = runSupergroupFlagToggle(
        chatId = chatId,
        supergroupError = "Aggressive anti-spam is only available for supergroups",
        capabilityCheck = { it.capabilities.canToggleAggressiveAntiSpam },
        capabilityError = "Aggressive anti-spam cannot be changed for this group",
        query = { supergroupId -> TdApi.ToggleSupergroupHasAggressiveAntiSpamEnabled(supergroupId, enabled) },
        onUpdated = { onAggressiveAntiSpamUpdated(chatId, enabled) },
        fallbackError = "Could not update aggressive anti-spam",
        onResult = onResult,
    )

    fun toggleHideMembers(
        chatId: Long,
        enabled: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) = runSupergroupFlagToggle(
        chatId = chatId,
        supergroupError = "Hide members is only available for supergroups",
        capabilityCheck = { it.capabilities.canHideMembers },
        capabilityError = "Hide members cannot be changed for this group",
        query = { supergroupId -> TdApi.ToggleSupergroupHasHiddenMembers(supergroupId, enabled) },
        onUpdated = { onHiddenMembersUpdated(chatId, enabled) },
        fallbackError = "Could not update hide members",
        onResult = onResult,
    )

    @Suppress("LongParameterList")
    private fun runSupergroupFlagToggle(
        chatId: Long,
        supergroupError: String,
        capabilityCheck: (GroupSettingsPolicy.Settings) -> Boolean,
        capabilityError: String,
        query: (Long) -> TdApi.Function<*>,
        onUpdated: () -> Unit,
        fallbackError: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("GroupSettingsFlow"))
            return
        }
        scope.launch {
            try {
                val settings = settingsState(chatId)
                val supergroupId = settings.supergroupId
                if (supergroupId == null || settings.isChannel) error(supergroupError)
                if (!capabilityCheck(settings)) error(capabilityError)
                sendQuery(query(supergroupId))
                onUpdated()
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(false, e.message ?: fallbackError) }
            }
        }
    }

    fun setAvailableReactions(
        chatId: Long,
        mode: GroupSettingsPolicy.ReactionMode,
        selectedEmojis: List<String> = emptyList(),
        onResult: (Boolean, String?) -> Unit,
    ) {
        val cleanedEmojis = selectedEmojis.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (mode == GroupSettingsPolicy.ReactionMode.LIMITED && cleanedEmojis.isEmpty()) {
            onResult(false, "Select at least one reaction, or choose Off")
            return
        }
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("GroupSettingsFlow"))
            return
        }
        scope.launch {
            try {
                val settings = settingsState(chatId)
                if (!settings.capabilities.canManageReactions) {
                    error("You need the Change info permission to change allowed reactions")
                }
                val maxCount = settings.reactions.maxReactionCount.coerceAtLeast(1)
                val tdReactions = buildTdAvailableReactions(mode, cleanedEmojis, maxCount)
                sendQuery(TdApi.SetChatAvailableReactions(chatId, tdReactions))
                onAvailableReactionsUpdated(chatId, mode.stateCode)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not update allowed reactions")
                }
            }
        }
    }

    private suspend fun verifyUsernameAvailable(
        chatId: Long,
        username: String,
    ) {
        when (sendQuery(TdApi.CheckChatUsername(chatId, username))) {
            is TdApi.CheckChatUsernameResultOk -> Unit
            is TdApi.CheckChatUsernameResultUsernameOccupied ->
                error("Username @$username is already taken")
            is TdApi.CheckChatUsernameResultUsernameInvalid ->
                error("Username @$username is invalid")
            is TdApi.CheckChatUsernameResultUsernamePurchasable ->
                error("Username @$username is only available via Fragment")
            is TdApi.CheckChatUsernameResultPublicChatsTooMany ->
                error("You have too many public groups or channels")
            is TdApi.CheckChatUsernameResultPublicGroupsUnavailable ->
                error("Public groups are unavailable for this account")
        }
    }

    private suspend fun settingsState(chatId: Long): GroupSettingsPolicy.Settings {
        val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
        var supergroupId: Long? = null
        var isChannel = false
        var supergroup: TdApi.Supergroup? = null
        var fullInfo: TdApi.SupergroupFullInfo? = null
        when (val type = chat.type) {
            is TdApi.ChatTypeBasicGroup -> Unit
            is TdApi.ChatTypeSupergroup -> {
                supergroupId = type.supergroupId
                isChannel = type.isChannel
                supergroup =
                    sendQuery(TdApi.GetSupergroup(type.supergroupId)) as? TdApi.Supergroup
                fullInfo =
                    sendQuery(TdApi.GetSupergroupFullInfo(type.supergroupId))
                        as? TdApi.SupergroupFullInfo
            }
            else -> error("Only groups and channels have configurable settings")
        }
        val role = resolveSelfRole(chatId)
        val linkedChatId = fullInfo?.linkedChatId ?: 0L
        val linkedChatTitle = resolveLinkedChatTitle(linkedChatId)
        val directMessagesChatId = fullInfo?.directMessagesChatId ?: 0L
        val hasDirectMessages = supergroup?.hasDirectMessagesGroup == true
        val directMessagesStarCount =
            if (isChannel && (hasDirectMessages || directMessagesChatId != 0L)) {
                resolveDirectMessagesStarCount(
                    directMessagesChatId = directMessagesChatId,
                    fallbackStarCount = supergroup?.paidMessageStarCount ?: 0L,
                )
            } else {
                0L
            }
        val capabilities =
            GroupSettingsPolicy.capabilitiesFor(
                status = role.status,
                adminCanChangeInfo = role.adminCanChangeInfo,
                isSupergroup = supergroupId != null,
                isChannel = isChannel,
                adminCanManageDirectMessages = role.adminCanManageDirectMessages,
                canToggleAggressiveAntiSpam = fullInfo?.canToggleAggressiveAntiSpam == true,
                canHideMembers = fullInfo?.canHideMembers == true,
            )
        return GroupSettingsPolicy.Settings(
            chatId = chatId,
            title = chat.title.orEmpty(),
            supergroupId = supergroupId,
            isChannel = isChannel,
            username = extractUsername(supergroup?.usernames),
            flags =
                GroupSettingsPolicy.Flags(
                    hasProtectedContent = chat.hasProtectedContent,
                    isAllHistoryAvailable = fullInfo?.isAllHistoryAvailable == true,
                    signMessages = supergroup?.signMessages == true,
                    showMessageSender = supergroup?.showMessageSender == true,
                    isForum = supergroup?.isForum == true,
                    hasForumTabs = supergroup?.hasForumTabs == true,
                    hasForumSidebar = supergroup?.hasForumSidebar == true,
                    hasAggressiveAntiSpamEnabled = fullInfo?.hasAggressiveAntiSpamEnabled == true,
                    hasHiddenMembers = fullInfo?.hasHiddenMembers == true,
                ),
            linkedChat = GroupSettingsPolicy.LinkedChat(linkedChatId, linkedChatTitle),
            directMessages =
                GroupSettingsPolicy.DirectMessagesSettings(
                    isEnabled = hasDirectMessages,
                    paidMessageStarCount = directMessagesStarCount,
                    directMessagesChatId = directMessagesChatId,
                ),
            reactions = extractReactionSettings(chat.availableReactions),
            capabilities = capabilities,
        )
    }

    private suspend fun resolveDirectMessagesStarCount(
        directMessagesChatId: Long,
        fallbackStarCount: Long,
    ): Long {
        if (directMessagesChatId == 0L) return fallbackStarCount.coerceAtLeast(0L)
        val resolved =
            runCatching {
                val dmChat = sendQuery(TdApi.GetChat(directMessagesChatId)) as? TdApi.Chat
                val dmSgId = (dmChat?.type as? TdApi.ChatTypeSupergroup)?.supergroupId ?: return@runCatching null
                (sendQuery(TdApi.GetSupergroup(dmSgId)) as? TdApi.Supergroup)?.paidMessageStarCount
            }.getOrNull()
        return (resolved ?: fallbackStarCount).coerceAtLeast(0L)
    }

    private suspend fun resolveSelfRole(chatId: Long): SelfRole {
        val me = sendQuery(TdApi.GetMe()) as TdApi.User
        val self =
            sendQuery(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id)))
                as TdApi.ChatMember
        val status =
            when (self.status) {
                is TdApi.ChatMemberStatusCreator -> GroupInfoEditPolicy.SelfStatus.CREATOR
                is TdApi.ChatMemberStatusAdministrator ->
                    GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR
                is TdApi.ChatMemberStatusMember -> GroupInfoEditPolicy.SelfStatus.MEMBER
                else -> GroupInfoEditPolicy.SelfStatus.OTHER
            }
        val rights = (self.status as? TdApi.ChatMemberStatusAdministrator)?.rights
        return SelfRole(
            status = status,
            adminCanChangeInfo = rights?.canChangeInfo == true,
            adminCanManageDirectMessages = rights?.canManageDirectMessages == true,
        )
    }

    private suspend fun resolveLinkedChatTitle(linkedChatId: Long): String? {
        if (linkedChatId == 0L) return null
        return runCatching {
            (sendQuery(TdApi.GetChat(linkedChatId)) as? TdApi.Chat)?.title?.trim()
        }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    private fun extractUsername(usernames: TdApi.Usernames?): String {
        val editable = usernames?.editableUsername?.trim().orEmpty()
        if (editable.isNotEmpty()) return editable
        return usernames?.activeUsernames?.firstOrNull()?.trim().orEmpty()
    }

    private fun extractReactionSettings(reactions: TdApi.ChatAvailableReactions?): GroupSettingsPolicy.ReactionSettings =
        when (reactions) {
            is TdApi.ChatAvailableReactionsSome -> {
                val emojis =
                    reactions.reactions
                        .orEmpty()
                        .mapNotNull { (it as? TdApi.ReactionTypeEmoji)?.emoji }
                        .filter { it.isNotBlank() }
                val mode =
                    if (reactions.reactions.isNullOrEmpty()) {
                        GroupSettingsPolicy.ReactionMode.OFF
                    } else {
                        GroupSettingsPolicy.ReactionMode.LIMITED
                    }
                val maxCount =
                    reactions.maxReactionCount.takeIf { it > 0 }
                        ?: GroupSettingsPolicy.DEFAULT_MAX_REACTION_COUNT
                GroupSettingsPolicy.ReactionSettings(
                    mode = mode,
                    selectedEmojis = emojis,
                    maxReactionCount = maxCount,
                )
            }
            is TdApi.ChatAvailableReactionsAll -> {
                val maxCount =
                    reactions.maxReactionCount.takeIf { it > 0 }
                        ?: GroupSettingsPolicy.DEFAULT_MAX_REACTION_COUNT
                GroupSettingsPolicy.ReactionSettings(
                    mode = GroupSettingsPolicy.ReactionMode.ALL,
                    selectedEmojis = emptyList(),
                    maxReactionCount = maxCount,
                )
            }
            else -> GroupSettingsPolicy.ReactionSettings()
        }

    private fun buildTdAvailableReactions(
        mode: GroupSettingsPolicy.ReactionMode,
        selectedEmojis: List<String>,
        maxReactionCount: Int,
    ): TdApi.ChatAvailableReactions =
        when (mode) {
            GroupSettingsPolicy.ReactionMode.ALL ->
                TdApi.ChatAvailableReactionsAll(maxReactionCount)
            GroupSettingsPolicy.ReactionMode.LIMITED ->
                TdApi.ChatAvailableReactionsSome(
                    selectedEmojis.map { TdApi.ReactionTypeEmoji(it) }.toTypedArray(),
                    maxReactionCount,
                )
            GroupSettingsPolicy.ReactionMode.OFF ->
                TdApi.ChatAvailableReactionsSome(emptyArray(), maxReactionCount)
        }
}
