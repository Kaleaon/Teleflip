package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.MemberBanPolicy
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
            onResult(groupMembersCache[chatId].orEmpty(), "TDLib is not initialized")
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
                val models =
                    members.mapNotNull { member ->
                        mapChatMemberToGroupMember(member)
                    }
                groupMembersCache[chatId] = models
                withContext(Dispatchers.Main) { onResult(models, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(groupMembersCache[chatId].orEmpty(), e.message) }
            }
        }
    }

    private suspend fun mapChatMemberToGroupMember(member: TdApi.ChatMember): GroupMember? {
        val userId = (member.memberId as? TdApi.MessageSenderUser)?.userId ?: return null
        val user = userCache[userId] ?: (sendQuery(TdApi.GetUser(userId)) as TdApi.User).also { userCache[userId] = it }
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
            onResult(filterGroupMembersForMention(groupMembersCache[chatId].orEmpty(), trimmedQuery), "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val result =
                    sendQuery(
                        TdApi.SearchChatMembers(chatId, trimmedQuery, limit, null),
                    ) as TdApi.ChatMembers
                val models =
                    result.members.mapNotNull { member ->
                        mapChatMemberToGroupMember(member)
                    }
                if (trimmedQuery.isEmpty() && models.isNotEmpty() && groupMembersCache[chatId].isNullOrEmpty()) {
                    groupMembersCache[chatId] = models
                }
                withContext(Dispatchers.Main) { onResult(models, null) }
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
            onResult(emptyList(), "TDLib is not initialized")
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
                val models =
                    result.members.mapNotNull { member ->
                        val userId =
                            (member.memberId as? TdApi.MessageSenderUser)?.userId
                                ?: return@mapNotNull null
                        val user =
                            userCache[userId]
                                ?: (sendQuery(TdApi.GetUser(userId)) as TdApi.User)
                                    .also { userCache[userId] = it }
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
                        )
                    }
                withContext(Dispatchers.Main) { onResult(models, null) }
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
        setBanStatus(chatId, userId, banned = true, onResult)
    }

    /** C2: unban to left, so they may rejoin but are not re-added. */
    fun unbanChatMember(
        chatId: Long,
        userId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        setBanStatus(chatId, userId, banned = false, onResult)
    }

    private fun setBanStatus(
        chatId: Long,
        userId: Long,
        banned: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) {
        scope.launch {
            try {
                val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
                val me = sendQuery(TdApi.GetMe()) as TdApi.User
                val self =
                    sendQuery(
                        TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id)),
                    ) as TdApi.ChatMember
                val target =
                    sendQuery(
                        TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(userId)),
                    ) as TdApi.ChatMember
                val selfStatus =
                    when (self.status) {
                        is TdApi.ChatMemberStatusCreator ->
                            GroupInfoEditPolicy.SelfStatus.CREATOR
                        is TdApi.ChatMemberStatusAdministrator ->
                            GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR
                        is TdApi.ChatMemberStatusMember ->
                            GroupInfoEditPolicy.SelfStatus.MEMBER
                        else -> GroupInfoEditPolicy.SelfStatus.OTHER
                    }
                val refusal =
                    MemberBanPolicy.refusalReason(
                        selfStatus = selfStatus,
                        adminCanRestrictMembers =
                            (self.status as? TdApi.ChatMemberStatusAdministrator)
                                ?.rights?.canRestrictMembers == true,
                        isSupergroup = chat.type is TdApi.ChatTypeSupergroup,
                        targetIsCreator =
                            target.status is TdApi.ChatMemberStatusCreator,
                        targetIsSelf = userId == me.id,
                    )
                if (refusal != null) error(refusal)
                val status: TdApi.ChatMemberStatus =
                    if (banned) {
                        TdApi.ChatMemberStatusBanned(0)
                    } else {
                        TdApi.ChatMemberStatusLeft()
                    }
                sendQuery(
                    TdApi.SetChatMemberStatus(
                        chatId,
                        TdApi.MessageSenderUser(userId),
                        status,
                    ),
                )
                groupMembersCache.remove(chatId)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not change ban status")
                }
            }
        }
    }
}
