package com.teleflip.app.telegram

import com.teleflip.app.model.AdminRightsPolicy
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.GroupMembersPage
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
        loadGroupMembersPage(chatId = chatId, offset = 0, limit = DEFAULT_PAGE_LIMIT) { page, error ->
            onResult(page.members, error)
        }
    }

    fun loadGroupMembersPage(
        chatId: Long,
        offset: Int = 0,
        limit: Int = DEFAULT_PAGE_LIMIT,
        onResult: (GroupMembersPage, String?) -> Unit,
    ) {
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceIn(1, DEFAULT_PAGE_LIMIT)
        if (tdClient() == null) {
            val cached = if (safeOffset == 0) groupMembersCache[chatId].orEmpty() else emptyList()
            onResult(
                GroupMembersPage(cached, cached.size, hasMore = false, nextOffset = cached.size),
                TelegramCallbackErrors.notInitialized("GroupMembersFlow"),
            )
            return
        }
        scope.launch {
            try {
                val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
                val (rawSlice, totalCount, nextOffset, hasMore) = fetchMembersPage(chat, safeOffset, safeLimit, sendQuery)
                val models = resolveGroupMembers(rawSlice)
                updateMembersCache(chatId, safeOffset, models)
                val page =
                    GroupMembersPage(
                        members = models,
                        totalCount = totalCount.coerceAtLeast(safeOffset + models.size),
                        hasMore = hasMore,
                        nextOffset = nextOffset,
                    )
                withContext(Dispatchers.Main) { onResult(page, null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val fallback = if (safeOffset == 0) groupMembersCache[chatId].orEmpty() else emptyList()
                val page = GroupMembersPage(fallback, fallback.size, hasMore = false, nextOffset = fallback.size)
                withContext(Dispatchers.Main) { onResult(page, e.message) }
            }
        }
    }

    fun loadGroupAdministrators(
        chatId: Long,
        onResult: (List<GroupMember>, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(cachedAdmins(chatId), TelegramCallbackErrors.notInitialized("GroupMembersFlow"))
            return
        }
        scope.launch {
            try {
                val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
                val rawAdmins =
                    when (val type = chat.type) {
                        is TdApi.ChatTypeBasicGroup -> {
                            val info = sendQuery(TdApi.GetBasicGroupFullInfo(type.basicGroupId)) as TdApi.BasicGroupFullInfo
                            info.members?.filter { isAdminStatus(it.status) }.orEmpty()
                        }
                        is TdApi.ChatTypeSupergroup -> {
                            val result =
                                sendQuery(
                                    TdApi.GetSupergroupMembers().apply {
                                        supergroupId = type.supergroupId
                                        filter = TdApi.SupergroupMembersFilterAdministrators()
                                        offset = 0
                                        limit = DEFAULT_PAGE_LIMIT
                                    },
                                ) as TdApi.ChatMembers
                            result.members?.toList().orEmpty()
                        }
                        else -> error("This chat has no group members")
                    }
                val models = resolveGroupMembers(rawAdmins).sortedByDescending { it.isCreator }
                withContext(Dispatchers.Main) { onResult(models, null) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(cachedAdmins(chatId), e.message) }
            }
        }
    }

    fun searchGroupMembers(
        chatId: Long,
        query: String,
        limit: Int = 50,
        onResult: (List<GroupMember>, String?) -> Unit,
    ) = searchChatMembersForMention(chatId, query, limit, onResult)

    private suspend fun resolveGroupMembers(members: List<TdApi.ChatMember>): List<GroupMember> {
        val userIds = members.mapNotNull { (it.memberId as? TdApi.MessageSenderUser)?.userId }
        val users = UserBatchResolver.resolveUsers(userIds, userCache, sendQuery)
        return members.mapNotNull { member -> mapChatMemberToGroupMember(member, users) }
    }

    private fun updateMembersCache(
        chatId: Long,
        offset: Int,
        models: List<GroupMember>,
    ) {
        if (offset == 0) {
            groupMembersCache[chatId] =
                if (models.size > MAX_CACHED_MEMBERS_PER_CHAT) {
                    models.take(MAX_CACHED_MEMBERS_PER_CHAT)
                } else {
                    models
                }
            return
        }
        if (models.isEmpty()) return
        val existing = groupMembersCache[chatId].orEmpty()
        if (existing.size >= MAX_CACHED_MEMBERS_PER_CHAT) return
        val seen = existing.mapTo(HashSet(existing.size)) { it.userId }
        val merged = ArrayList<GroupMember>(minOf(MAX_CACHED_MEMBERS_PER_CHAT, existing.size + models.size))
        merged.addAll(existing)
        for (member in models) {
            if (merged.size >= MAX_CACHED_MEMBERS_PER_CHAT) break
            if (seen.add(member.userId)) {
                merged.add(member)
            }
        }
        groupMembersCache[chatId] = merged
    }

    private fun cachedAdmins(chatId: Long): List<GroupMember> =
        groupMembersCache[chatId].orEmpty()
            .filter { it.isCreator || it.isAdmin }
            .sortedByDescending { it.isCreator }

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
                val models = resolveGroupMembers(result.members?.toList().orEmpty())
                if (trimmedQuery.isEmpty() && models.isNotEmpty() && groupMembersCache[chatId].isNullOrEmpty()) {
                    groupMembersCache[chatId] =
                        if (models.size > MAX_CACHED_MEMBERS_PER_CHAT) {
                            models.take(MAX_CACHED_MEMBERS_PER_CHAT)
                        } else {
                            models
                        }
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

    companion object {
        const val DEFAULT_PAGE_LIMIT = 200
        const val MAX_CACHED_MEMBERS_PER_CHAT = DEFAULT_PAGE_LIMIT
    }
}

private data class RawMembersPage(
    val members: List<TdApi.ChatMember>,
    val totalCount: Int,
    val nextOffset: Int,
    val hasMore: Boolean,
)

private suspend fun fetchMembersPage(
    chat: TdApi.Chat,
    offset: Int,
    limit: Int,
    sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
): RawMembersPage =
    when (val type = chat.type) {
        is TdApi.ChatTypeBasicGroup -> {
            val info = sendQuery(TdApi.GetBasicGroupFullInfo(type.basicGroupId)) as TdApi.BasicGroupFullInfo
            val allMembers = info.members?.toList().orEmpty()
            val slice = allMembers.drop(offset).take(limit)
            val next = offset + slice.size
            RawMembersPage(slice, allMembers.size, next, hasMore = next < allMembers.size)
        }
        is TdApi.ChatTypeSupergroup -> {
            val result =
                sendQuery(
                    TdApi.GetSupergroupMembers().apply {
                        supergroupId = type.supergroupId
                        filter = TdApi.SupergroupMembersFilterRecent()
                        this.offset = offset
                        this.limit = limit
                    },
                ) as TdApi.ChatMembers
            val slice = result.members?.toList().orEmpty()
            val next = offset + slice.size
            RawMembersPage(slice, result.totalCount, next, hasMore = slice.isNotEmpty() && next < result.totalCount)
        }
        else -> error("This chat has no group members")
    }

private fun isAdminStatus(status: TdApi.ChatMemberStatus?): Boolean = status is TdApi.ChatMemberStatusCreator || status is TdApi.ChatMemberStatusAdministrator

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
