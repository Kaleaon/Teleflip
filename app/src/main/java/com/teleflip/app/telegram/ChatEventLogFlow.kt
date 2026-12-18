package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatEventLogActionFormatter
import com.teleflip.app.model.ChatEventLogPolicy
import com.teleflip.app.model.GroupInfoEditPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * TDLib Recent Actions (`GetChatEventLog`) flow for supergroups and channels.
 *
 * Verifies supergroup/channel type and administrator or creator rights before
 * issuing `GetChatEventLog` or `GetSupergroupMembers`, matching the gating
 * pattern in [GroupInfoEditFlow] and user display-name resolution in
 * [GroupMembersFlow].
 */
class ChatEventLogFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val userCache: BoundedCache<Long, TdApi.User>,
) {
    fun loadChatEventLog(
        chatId: Long,
        request: ChatEventLogPolicy.Request = ChatEventLogPolicy.Request(),
        onResult: (ChatEventLogPolicy.Page?, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(null, "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                verifyEventLogAccess(chatId)
                val limit = request.limit.coerceIn(1, ChatEventLogPolicy.DEFAULT_LIMIT)
                val tdFilters = ChatEventLogActionFormatter.toTdFilters(request.filters)
                val result =
                    sendQuery(
                        TdApi.GetChatEventLog(
                            chatId,
                            request.query.trim(),
                            request.fromEventId,
                            limit,
                            tdFilters,
                            request.userIds.toLongArray(),
                        ),
                    ) as TdApi.ChatEvents
                val rawEvents = result.events?.toList().orEmpty()
                val items = rawEvents.map { event -> mapEvent(event) }
                val oldestId = items.lastOrNull()?.id ?: 0L
                val page =
                    ChatEventLogPolicy.Page(
                        events = items,
                        oldestEventId = oldestId,
                        hasMore = items.isNotEmpty(),
                    )
                withContext(Dispatchers.Main) { onResult(page, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(null, e.message ?: "Could not load Recent Actions")
                }
            }
        }
    }

    fun loadChatAdministrators(
        chatId: Long,
        onResult: (List<ChatEventLogPolicy.AdminOption>, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(emptyList(), "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val supergroup = verifyEventLogAccess(chatId)
                val result =
                    sendQuery(
                        TdApi.GetSupergroupMembers().apply {
                            supergroupId = supergroup.supergroupId
                            filter = TdApi.SupergroupMembersFilterAdministrators()
                            limit = ADMIN_LIST_LIMIT
                        },
                    ) as TdApi.ChatMembers
                val admins =
                    result.members?.mapNotNull { member ->
                        val userId = (member.memberId as? TdApi.MessageSenderUser)?.userId ?: return@mapNotNull null
                        val name = resolveUserDisplayName(userId)
                        val roleLabel =
                            if (member.status is TdApi.ChatMemberStatusCreator) "Owner" else "Admin"
                        ChatEventLogPolicy.AdminOption(
                            userId = userId,
                            displayName = name,
                            roleLabel = roleLabel,
                        )
                    }.orEmpty().sortedWith(
                        compareBy<ChatEventLogPolicy.AdminOption> { it.roleLabel != "Owner" }
                            .thenBy { it.displayName.lowercase() },
                    )
                withContext(Dispatchers.Main) { onResult(admins, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(emptyList(), e.message ?: "Could not load administrators")
                }
            }
        }
    }

    private suspend fun verifyEventLogAccess(chatId: Long): TdApi.ChatTypeSupergroup {
        val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
        val supergroup = chat.type as? TdApi.ChatTypeSupergroup
        if (supergroup == null) {
            error(
                ChatEventLogPolicy.accessRefusalReason(
                    isSupergroup = false,
                    selfStatus = GroupInfoEditPolicy.SelfStatus.OTHER,
                ) ?: "Recent Actions are only available in supergroups and channels",
            )
        }
        val me = sendQuery(TdApi.GetMe()) as TdApi.User
        val self =
            sendQuery(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id)))
                as TdApi.ChatMember
        val status =
            when (self.status) {
                is TdApi.ChatMemberStatusCreator -> GroupInfoEditPolicy.SelfStatus.CREATOR
                is TdApi.ChatMemberStatusAdministrator -> GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR
                is TdApi.ChatMemberStatusMember -> GroupInfoEditPolicy.SelfStatus.MEMBER
                else -> GroupInfoEditPolicy.SelfStatus.OTHER
            }
        val refusal = ChatEventLogPolicy.accessRefusalReason(isSupergroup = true, selfStatus = status)
        if (refusal != null) {
            error(refusal)
        }
        return supergroup
    }

    private suspend fun mapEvent(event: TdApi.ChatEvent): ChatEventLogPolicy.EventItem {
        val actorUserId = (event.memberId as? TdApi.MessageSenderUser)?.userId
        val actorName = resolveSenderName(event.memberId)
        val targetNames = resolveActionUserNames(event.action)
        val formatted =
            ChatEventLogActionFormatter.formatAction(event.action) { userId ->
                targetNames[userId] ?: "User $userId"
            }
        return ChatEventLogPolicy.EventItem(
            id = event.id,
            dateSeconds = event.date,
            actorUserId = actorUserId,
            actorName = actorName,
            summary = formatted.summary,
            fullDescription = formatted.fullDescription,
            deletedMessageText = formatted.deletedMessageText,
            oldMessageText = formatted.oldMessageText,
            newMessageText = formatted.newMessageText,
        )
    }

    private suspend fun resolveActionUserNames(action: TdApi.ChatEventAction?): Map<Long, String> {
        val userId =
            when (action) {
                is TdApi.ChatEventMemberInvited -> action.userId
                is TdApi.ChatEventMemberPromoted -> action.userId
                is TdApi.ChatEventMemberTagChanged -> action.userId
                is TdApi.ChatEventMemberSubscriptionExtended -> action.userId
                is TdApi.ChatEventMemberJoinedByRequest -> action.approverUserId
                is TdApi.ChatEventMemberRestricted ->
                    (action.memberId as? TdApi.MessageSenderUser)?.userId
                else -> null
            } ?: return emptyMap()
        if (userId <= 0L) return emptyMap()
        return mapOf(userId to resolveUserDisplayName(userId))
    }

    private suspend fun resolveSenderName(sender: TdApi.MessageSender?): String =
        when (sender) {
            is TdApi.MessageSenderUser -> resolveUserDisplayName(sender.userId)
            is TdApi.MessageSenderChat -> resolveChatTitle(sender.chatId)
            else -> "Unknown"
        }

    private suspend fun resolveUserDisplayName(userId: Long): String {
        val cached = userCache[userId]
        val user =
            cached
                ?: runCatching { sendQuery(TdApi.GetUser(userId)) as? TdApi.User }
                    .getOrNull()
                    ?.also { userCache[userId] = it }
        if (user == null) return "User $userId"
        val username = user.usernames?.activeUsernames?.firstOrNull().orEmpty()
        return "${user.firstName.orEmpty()} ${user.lastName.orEmpty()}"
            .trim()
            .ifEmpty { username.ifEmpty { "User $userId" } }
    }

    private suspend fun resolveChatTitle(chatId: Long): String {
        val chat = runCatching { sendQuery(TdApi.GetChat(chatId)) as? TdApi.Chat }.getOrNull()
        return chat?.title?.takeIf { it.isNotBlank() } ?: "Chat $chatId"
    }

    companion object {
        private const val ADMIN_LIST_LIMIT = 200
    }
}
