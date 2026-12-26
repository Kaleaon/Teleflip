package com.teleflip.app.telegram

import com.teleflip.app.model.AdminRightsPolicy
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.MemberBanPolicy
import com.teleflip.app.model.MemberModerationContext
import com.teleflip.app.model.MemberRestrictionPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Group member list / mention search / admin-role / remove /
 * banned-list / ban-unban, extracted verbatim from
 * TelegramManager (CODE-01 slice 82). TelegramManager keeps
 * delegating stubs; the coroutine scope, TDLib client lookup,
 * query sender, operation-error reporter, and the shared
 * group-members and user caches arrive as seams so behaviour
 * is unchanged.
 */
class GroupMembersFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val reportOperationError: (String) -> Unit,
    private val groupMembersCache: BoundedCache<Long, List<GroupMember>>,
    private val userCache: BoundedCache<Long, TdApi.User>,
) {
    fun getGroupMembers(chatId: Long): List<GroupMember> = groupMembersCache[chatId].orEmpty()

    fun loadGroupMembers(
        chatId: Long,
        onResult: (List<GroupMember>, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(groupMembersCache[chatId].orEmpty(), TelegramCallbackErrors.notInitialized("GroupMembersFlow"))
            return
        }
        scope.launch {
            try {
                val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
                val members =
                    when (val type = chat.type) {
                        is TdApi.ChatTypeBasicGroup -> {
                            val info = sendQuery(TdApi.GetBasicGroupFullInfo(type.basicGroupId)) as TdApi.BasicGroupFullInfo
                            info.members.toList()
                        }
                        is TdApi.ChatTypeSupergroup -> {
                            val result =
                                sendQuery(
                                    TdApi.GetSupergroupMembers().apply {
                                        supergroupId = type.supergroupId
                                        filter = TdApi.SupergroupMembersFilterRecent()
                                        limit = 200
                                    },
                                ) as TdApi.ChatMembers
                            result.members.toList()
                        }
                        else -> error("This chat has no group members")
                    }
                val userIds = members.mapNotNull { (it.memberId as? TdApi.MessageSenderUser)?.userId }
                val users = UserBatchResolver.resolveUsers(userIds, userCache, sendQuery)
                val models =
                    members.mapNotNull { member ->
                        mapChatMemberToGroupMember(member, users)
                    }
                groupMembersCache[chatId] = models
                withContext(Dispatchers.Main) { onResult(models, null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(groupMembersCache[chatId].orEmpty(), e.message) }
            }
        }
    }

    private fun mapChatMemberToGroupMember(
        member: TdApi.ChatMember,
        users: Map<Long, TdApi.User>,
    ): GroupMember? {
        val userId = (member.memberId as? TdApi.MessageSenderUser)?.userId ?: return null
        val user = users[userId] ?: return null
        val creator = member.status is TdApi.ChatMemberStatusCreator
        val admin = creator || member.status is TdApi.ChatMemberStatusAdministrator
        val username = user.usernames?.activeUsernames?.firstOrNull().orEmpty()
        val displayName = "${user.firstName} ${user.lastName}".trim().ifEmpty { username.ifEmpty { "User $userId" } }
        return GroupMember(
            userId = userId,
            name = displayName,
            username = username,
            role =
                if (creator) {
                    "Owner"
                } else if (admin) {
                    "Admin"
                } else {
                    "Member"
                },
            status = if (user.status is TdApi.UserStatusOnline) "online" else "offline",
            isAdmin = admin,
            isCreator = creator,
            joinedChatDate = member.joinedChatDate.coerceAtLeast(0),
        )
    }

    fun searchChatMembersForMention(
        chatId: Long,
        query: String,
        limit: Int = 50,
        onResult: (List<GroupMember>, String?) -> Unit,
    ) {
        val trimmedQuery = query.trim()
        if (tdClient() == null) {
            onResult(filterGroupMembersForMention(groupMembersCache[chatId].orEmpty(), trimmedQuery), TelegramCallbackErrors.notInitialized("GroupMembersFlow"))
            return
        }
        scope.launch {
            try {
                val result =
                    sendQuery(
                        TdApi.SearchChatMembers(chatId, trimmedQuery, limit, null),
                    ) as TdApi.ChatMembers
                val members = result.members.toList()
                val userIds = members.mapNotNull { (it.memberId as? TdApi.MessageSenderUser)?.userId }
                val users = UserBatchResolver.resolveUsers(userIds, userCache, sendQuery)
                val models =
                    members.mapNotNull { member ->
                        mapChatMemberToGroupMember(member, users)
                    }
                if (trimmedQuery.isEmpty() && models.isNotEmpty() && groupMembersCache[chatId].isNullOrEmpty()) {
                    groupMembersCache[chatId] = models
                }
                withContext(Dispatchers.Main) { onResult(models, null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val fallback = filterGroupMembersForMention(groupMembersCache[chatId].orEmpty(), trimmedQuery)
                withContext(Dispatchers.Main) { onResult(fallback, e.message) }
            }
        }
    }

    private fun filterGroupMembersForMention(
        members: List<GroupMember>,
        query: String,
    ): List<GroupMember> {
        if (query.isBlank()) return members
        val needle = query.trim().removePrefix("@").lowercase()
        if (needle.isEmpty()) return members
        return members.filter { member ->
            member.name.lowercase().contains(needle) ||
                member.username.lowercase().contains(needle)
        }
    }

    fun setChatMemberAdminRole(
        chatId: Long,
        userId: Long,
        makeAdmin: Boolean,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                val status: TdApi.ChatMemberStatus =
                    if (makeAdmin) {
                        val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
                        val me = sendQuery(TdApi.GetMe()) as TdApi.User
                        val self = sendQuery(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id))) as TdApi.ChatMember
                        val rights =
                            when (val selfStatus = self.status) {
                                is TdApi.ChatMemberStatusCreator ->
                                    TdApi.ChatAdministratorRights().apply {
                                        canManageChat = true
                                        canDeleteMessages = true
                                        canInviteUsers = true
                                        canRestrictMembers = true
                                        canPromoteMembers = true
                                        canChangeInfo = true
                                        if ((chat.type as? TdApi.ChatTypeSupergroup)?.isChannel == true) {
                                            canPostMessages = true
                                            canEditMessages = true
                                        } else {
                                            canPinMessages = true
                                            canManageTopics = true
                                        }
                                    }
                                is TdApi.ChatMemberStatusAdministrator -> selfStatus.rights
                                else -> error("Administrator permission required")
                            }
                        TdApi.ChatMemberStatusAdministrator().apply {
                            canBeEdited = true
                            this.rights = rights
                        }
                    } else {
                        TdApi.ChatMemberStatusMember()
                    }
                sendQuery(TdApi.SetChatMemberStatus(chatId, TdApi.MessageSenderUser(userId), status))
                groupMembersCache.remove(chatId)
                withContext(Dispatchers.Main) { onResult?.invoke(true) }
            } catch (e: Exception) {
                reportOperationError(e.message ?: "Could not change member role")
                withContext(Dispatchers.Main) { onResult?.invoke(false) }
            }
        }
    }

    fun removeChatMember(
        chatId: Long,
        userId: Long,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                sendQuery(TdApi.SetChatMemberStatus(chatId, TdApi.MessageSenderUser(userId), TdApi.ChatMemberStatusLeft()))
                groupMembersCache.remove(chatId)
                withContext(Dispatchers.Main) { onResult?.invoke(true) }
            } catch (e: Exception) {
                reportOperationError(e.message ?: "Could not remove member")
                withContext(Dispatchers.Main) { onResult?.invoke(false) }
            }
        }
    }

    /**
     * C2: banned members of a supergroup/channel, for the unban
     * list. Basic groups have no banned list and report why.
     */
    fun loadBannedMembers(
        chatId: Long,
        onResult: (List<GroupMember>, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(emptyList(), TelegramCallbackErrors.notInitialized("GroupMembersFlow"))
            return
        }
        scope.launch {
            try {
                val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
                val type =
                    chat.type as? TdApi.ChatTypeSupergroup
                        ?: error("Bans only work in supergroups and channels, not basic groups")
                val result =
                    sendQuery(
                        TdApi.GetSupergroupMembers().apply {
                            supergroupId = type.supergroupId
                            filter = TdApi.SupergroupMembersFilterBanned("")
                            limit = 200
                        },
                    ) as TdApi.ChatMembers
                val members = result.members.toList()
                val userIds = members.mapNotNull { (it.memberId as? TdApi.MessageSenderUser)?.userId }
                val users = UserBatchResolver.resolveUsers(userIds, userCache, sendQuery)
                val models =
                    members.mapNotNull { member ->
                        val userId =
                            (member.memberId as? TdApi.MessageSenderUser)?.userId
                                ?: return@mapNotNull null
                        val user = users[userId] ?: return@mapNotNull null
                        GroupMember(
                            userId = userId,
                            name = "${user.firstName} ${user.lastName}".trim(),
                            username = user.usernames?.activeUsernames?.firstOrNull().orEmpty(),
                            role = "Banned",
                            status =
                                if (user.status is TdApi.UserStatusOnline) {
                                    "online"
                                } else {
                                    "offline"
                                },
                            isBanned = true,
                            bannedUntilDate =
                                (member.status as? TdApi.ChatMemberStatusBanned)
                                    ?.bannedUntilDate ?: 0,
                            joinedChatDate = member.joinedChatDate.coerceAtLeast(0),
                        )
                    }
                withContext(Dispatchers.Main) { onResult(models, null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(emptyList(), e.message) }
            }
        }
    }

    /** C2: ban forever (bannedUntilDate 0); the right is re-checked. */
    fun banChatMember(
        chatId: Long,
        userId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        setBanStatus(chatId, userId, banned = true, bannedUntilDate = 0, onResult = onResult)
    }

    /** Ban a member until [bannedUntilDate] (Unix seconds, 0 = permanent). */
    fun banChatMember(
        chatId: Long,
        userId: Long,
        bannedUntilDate: Int,
        onResult: (Boolean, String?) -> Unit,
    ) {
        setBanStatus(chatId, userId, banned = true, bannedUntilDate = bannedUntilDate, onResult = onResult)
    }

    /** C2: unban to left, so they may rejoin but are not re-added. */
    fun unbanChatMember(
        chatId: Long,
        userId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        setBanStatus(chatId, userId, banned = false, bannedUntilDate = 0, onResult = onResult)
    }

    private fun setBanStatus(
        chatId: Long,
        userId: Long,
        banned: Boolean,
        bannedUntilDate: Int,
        onResult: (Boolean, String?) -> Unit,
    ) {
        scope.launch {
            try {
                val ctx = fetchModerationContext(chatId, userId)
                val refusal =
                    MemberBanPolicy.refusalReason(
                        selfStatus = ctx.selfStatus,
                        adminCanRestrictMembers =
                            ctx.selfAdminRights?.isGranted(AdminRightsPolicy.AdminRightKey.RESTRICT_MEMBERS) == true,
                        isSupergroup = ctx.isSupergroup,
                        targetIsCreator = ctx.targetIsCreator,
                        targetIsSelf = ctx.targetIsSelf,
                    )
                if (refusal != null) error(refusal)
                val status: TdApi.ChatMemberStatus =
                    if (banned) {
                        GroupMemberStatusMapper.buildBannedStatus(bannedUntilDate)
                    } else {
                        TdApi.ChatMemberStatusLeft()
                    }
                sendQuery(TdApi.SetChatMemberStatus(chatId, TdApi.MessageSenderUser(userId), status))
                groupMembersCache.remove(chatId)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not change ban status")
                }
            }
        }
    }

    fun loadMemberModerationContext(
        chatId: Long,
        userId: Long,
        onResult: (MemberModerationContext?, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(null, TelegramCallbackErrors.notInitialized("GroupMembersFlow"))
            return
        }
        scope.launch {
            try {
                val ctx = fetchModerationContext(chatId, userId)
                withContext(Dispatchers.Main) { onResult(ctx, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(null, e.message ?: "Could not load member permissions")
                }
            }
        }
    }

    fun loadRestrictedMembers(
        chatId: Long,
        onResult: (List<GroupMember>, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(emptyList(), TelegramCallbackErrors.notInitialized("GroupMembersFlow"))
            return
        }
        scope.launch {
            try {
                val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
                val type =
                    chat.type as? TdApi.ChatTypeSupergroup
                        ?: error("Member restrictions only work in supergroups, not basic groups")
                if (type.isChannel) {
                    error("Member restrictions are not supported in channels")
                }
                val result =
                    sendQuery(
                        TdApi.GetSupergroupMembers().apply {
                            supergroupId = type.supergroupId
                            filter = TdApi.SupergroupMembersFilterRestricted("")
                            limit = 200
                        },
                    ) as TdApi.ChatMembers
                val members = result.members.toList()
                val userIds = members.mapNotNull { (it.memberId as? TdApi.MessageSenderUser)?.userId }
                val users = UserBatchResolver.resolveUsers(userIds, userCache, sendQuery)
                val models =
                    members.mapNotNull { member ->
                        val userId =
                            (member.memberId as? TdApi.MessageSenderUser)?.userId
                                ?: return@mapNotNull null
                        val user = users[userId] ?: return@mapNotNull null
                        val username = user.usernames?.activeUsernames?.firstOrNull().orEmpty()
                        val displayName =
                            "${user.firstName} ${user.lastName}".trim()
                                .ifEmpty { username.ifEmpty { "User $userId" } }
                        GroupMember(
                            userId = userId,
                            name = displayName,
                            username = username,
                            role = "Restricted",
                            status = if (user.status is TdApi.UserStatusOnline) "online" else "offline",
                            isRestricted = true,
                            restrictedUntilDate =
                                (member.status as? TdApi.ChatMemberStatusRestricted)
                                    ?.restrictedUntilDate ?: 0,
                            joinedChatDate = member.joinedChatDate.coerceAtLeast(0),
                        )
                    }
                withContext(Dispatchers.Main) { onResult(models, null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(emptyList(), e.message) }
            }
        }
    }

    fun restrictChatMember(
        chatId: Long,
        userId: Long,
        permissions: GroupInfoEditPolicy.MemberPermissions,
        restrictedUntilDate: Int,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("GroupMembersFlow"))
            return
        }
        scope.launch {
            try {
                val ctx = fetchModerationContext(chatId, userId)
                val refusal =
                    MemberRestrictionPolicy.refusalReason(
                        selfStatus = ctx.selfStatus,
                        adminCanRestrictMembers =
                            ctx.selfAdminRights?.isGranted(AdminRightsPolicy.AdminRightKey.RESTRICT_MEMBERS) == true,
                        isSupergroup = ctx.isSupergroup,
                        isChannel = ctx.isChannel,
                        targetIsCreator = ctx.targetIsCreator,
                        targetIsSelf = ctx.targetIsSelf,
                    )
                if (refusal != null) error(refusal)
                val status = GroupMemberStatusMapper.buildRestrictedStatus(permissions, restrictedUntilDate)
                sendQuery(TdApi.SetChatMemberStatus(chatId, TdApi.MessageSenderUser(userId), status))
                groupMembersCache.remove(chatId)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not restrict member")
                }
            }
        }
    }

    fun unrestrictChatMember(
        chatId: Long,
        userId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("GroupMembersFlow"))
            return
        }
        scope.launch {
            try {
                val ctx = fetchModerationContext(chatId, userId)
                val refusal =
                    MemberRestrictionPolicy.refusalReason(
                        selfStatus = ctx.selfStatus,
                        adminCanRestrictMembers =
                            ctx.selfAdminRights?.isGranted(AdminRightsPolicy.AdminRightKey.RESTRICT_MEMBERS) == true,
                        isSupergroup = ctx.isSupergroup,
                        isChannel = ctx.isChannel,
                        targetIsCreator = ctx.targetIsCreator,
                        targetIsSelf = ctx.targetIsSelf,
                    )
                if (refusal != null) error(refusal)
                sendQuery(
                    TdApi.SetChatMemberStatus(
                        chatId,
                        TdApi.MessageSenderUser(userId),
                        TdApi.ChatMemberStatusMember(),
                    ),
                )
                groupMembersCache.remove(chatId)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not lift restrictions")
                }
            }
        }
    }

    fun setChatMemberAdminRights(
        chatId: Long,
        userId: Long,
        rights: AdminRightsPolicy.AdminRights,
        customTitle: String? = null,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("GroupMembersFlow"))
            return
        }
        scope.launch {
            try {
                val cleanedTitle =
                    if (customTitle != null) {
                        AdminRightsPolicy.cleanCustomTitle(customTitle)
                            ?: error("Custom title must be ${AdminRightsPolicy.MAX_CUSTOM_TITLE_LENGTH} characters or fewer")
                    } else {
                        null
                    }
                val ctx = fetchModerationContext(chatId, userId)
                ctx.adminRightsRefusal?.let { error(it) }
                val callerRights = ctx.selfAdminRights ?: AdminRightsPolicy.AdminRights.empty()
                val clamped = rights.clampTo(callerRights, ctx.isChannel)
                if (!clamped.hasAnyRight()) {
                    error("Select at least one admin right, or choose Demote to Member")
                }
                val status = GroupMemberStatusMapper.buildAdministratorStatus(clamped)
                sendQuery(TdApi.SetChatMemberStatus(chatId, TdApi.MessageSenderUser(userId), status))
                if (!ctx.isChannel && cleanedTitle != null && cleanedTitle != ctx.targetCustomTitle) {
                    sendQuery(TdApi.SetChatMemberTag(chatId, userId, cleanedTitle))
                }
                groupMembersCache.remove(chatId)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not update admin rights")
                }
            }
        }
    }

    fun demoteChatMember(
        chatId: Long,
        userId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(false, TelegramCallbackErrors.notInitialized("GroupMembersFlow"))
            return
        }
        scope.launch {
            try {
                val ctx = fetchModerationContext(chatId, userId)
                ctx.adminRightsRefusal?.let { error(it) }
                sendQuery(
                    TdApi.SetChatMemberStatus(
                        chatId,
                        TdApi.MessageSenderUser(userId),
                        TdApi.ChatMemberStatusMember(),
                    ),
                )
                groupMembersCache.remove(chatId)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not demote administrator")
                }
            }
        }
    }

    private suspend fun fetchModerationContext(
        chatId: Long,
        userId: Long,
    ): MemberModerationContext {
        val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
        val me = sendQuery(TdApi.GetMe()) as TdApi.User
        val self = sendQuery(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id))) as TdApi.ChatMember
        val target = sendQuery(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(userId))) as TdApi.ChatMember
        return GroupMemberStatusMapper.buildModerationContext(chat, me.id, self, userId, target)
    }
}
