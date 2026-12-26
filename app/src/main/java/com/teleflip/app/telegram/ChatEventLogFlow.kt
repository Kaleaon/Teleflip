package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatEventLogActionFormatter
import com.teleflip.app.model.ChatEventLogPolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.GroupInfoEditPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
    private val chatMap: Map<Long, ChatModel> = emptyMap(),
) {
    fun loadChatEventLog(
        chatId: Long,
        request: ChatEventLogPolicy.Request = ChatEventLogPolicy.Request(),
        onResult: (ChatEventLogPolicy.Page?, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(null, TelegramCallbackErrors.notInitialized("ChatEventLogFlow"))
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
                val userIds = collectEventUserIds(rawEvents)
                val chatIds =
                    rawEvents.mapNotNull { (it.memberId as? TdApi.MessageSenderChat)?.chatId }
                val users =
                    UserBatchResolver.resolveUsers(
                        userIds = userIds,
                        userCache = userCache,
                        sendQuery = sendQuery,
                        ignoreErrors = true,
                    )
                val chatTitles = resolveChatTitles(chatIds)
                val items = rawEvents.map { event -> mapEvent(event, users, chatTitles) }
                val oldestId = items.lastOrNull()?.id ?: 0L
                val page =
                    ChatEventLogPolicy.Page(
                        events = items,
                        oldestEventId = oldestId,
                        hasMore = items.isNotEmpty(),
                    )
                withContext(Dispatchers.Main) { onResult(page, null) }
            } catch (e: CancellationException) {
                throw e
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
            onResult(emptyList(), TelegramCallbackErrors.notInitialized("ChatEventLogFlow"))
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
                val members = result.members?.toList().orEmpty()
                val userIds = members.mapNotNull { (it.memberId as? TdApi.MessageSenderUser)?.userId }
                val users =
                    UserBatchResolver.resolveUsers(
                        userIds = userIds,
                        userCache = userCache,
                        sendQuery = sendQuery,
                        ignoreErrors = true,
                    )
                val admins =
                    members.mapNotNull { member ->
                        val userId = (member.memberId as? TdApi.MessageSenderUser)?.userId ?: return@mapNotNull null
                        val name = formatUserDisplayName(userId, users[userId])
                        val roleLabel =
                            if (member.status is TdApi.ChatMemberStatusCreator) "Owner" else "Admin"
                        ChatEventLogPolicy.AdminOption(
                            userId = userId,
                            displayName = name,
                            roleLabel = roleLabel,
                        )
                    }.sortedWith(
                        compareBy<ChatEventLogPolicy.AdminOption> { it.roleLabel != "Owner" }
                            .thenBy { it.displayName.lowercase() },
                    )
                withContext(Dispatchers.Main) { onResult(admins, null) }
            } catch (e: CancellationException) {
                throw e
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

    private fun collectEventUserIds(events: List<TdApi.ChatEvent>): List<Long> =
        buildList {
            for (event in events) {
                (event.memberId as? TdApi.MessageSenderUser)?.userId?.let { add(it) }
                extractActionUserId(event.action)?.let { add(it) }
            }
        }

    private fun mapEvent(
        event: TdApi.ChatEvent,
        users: Map<Long, TdApi.User>,
        chatTitles: Map<Long, String>,
    ): ChatEventLogPolicy.EventItem {
        val actorUserId = (event.memberId as? TdApi.MessageSenderUser)?.userId
        val actorName = resolveSenderName(event.memberId, users, chatTitles)
        val formatted =
            ChatEventLogActionFormatter.formatAction(event.action) { userId ->
                if (userId > 0L) formatUserDisplayName(userId, users[userId]) else "User $userId"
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

    private fun extractActionUserId(action: TdApi.ChatEventAction?): Long? =
        when (action) {
            is TdApi.ChatEventMemberInvited -> action.userId
            is TdApi.ChatEventMemberPromoted -> action.userId
            is TdApi.ChatEventMemberTagChanged -> action.userId
            is TdApi.ChatEventMemberSubscriptionExtended -> action.userId
            is TdApi.ChatEventMemberJoinedByRequest -> action.approverUserId
            is TdApi.ChatEventMemberRestricted ->
                (action.memberId as? TdApi.MessageSenderUser)?.userId
            else -> null
        }?.takeIf { it > 0L }

    private fun resolveSenderName(
        sender: TdApi.MessageSender?,
        users: Map<Long, TdApi.User>,
        chatTitles: Map<Long, String>,
    ): String =
        when (sender) {
            is TdApi.MessageSenderUser -> formatUserDisplayName(sender.userId, users[sender.userId])
            is TdApi.MessageSenderChat -> chatTitles[sender.chatId] ?: "Chat ${sender.chatId}"
            else -> "Unknown"
        }

    private fun formatUserDisplayName(
        userId: Long,
        user: TdApi.User?,
    ): String {
        if (user == null) return "User $userId"
        val username = user.usernames?.activeUsernames?.firstOrNull().orEmpty()
        return "${user.firstName.orEmpty()} ${user.lastName.orEmpty()}"
            .trim()
            .ifEmpty { username.ifEmpty { "User $userId" } }
    }

    private suspend fun resolveChatTitles(chatIds: Iterable<Long>): Map<Long, String> {
        val uniqueIds = LinkedHashSet<Long>()
        for (chatId in chatIds) {
            uniqueIds.add(chatId)
        }
        if (uniqueIds.isEmpty()) return emptyMap()

        val resolved = LinkedHashMap<Long, String>(uniqueIds.size)
        val missingIds = ArrayList<Long>()
        for (chatId in uniqueIds) {
            val cachedTitle = synchronized(chatMap) { chatMap[chatId]?.title?.takeIf { it.isNotBlank() } }
            if (cachedTitle != null) {
                resolved[chatId] = cachedTitle
            } else {
                missingIds.add(chatId)
            }
        }
        if (missingIds.isNotEmpty()) {
            val semaphore = Semaphore(UserBatchResolver.DEFAULT_MAX_CONCURRENCY)
            val fetched =
                coroutineScope {
                    missingIds.map { chatId ->
                        async {
                            semaphore.withPermit {
                                chatId to resolveChatTitle(chatId)
                            }
                        }
                    }.awaitAll()
                }
            for ((chatId, title) in fetched) {
                resolved[chatId] = title
            }
        }
        return resolved
    }

    private suspend fun resolveChatTitle(chatId: Long): String {
        val cachedTitle = synchronized(chatMap) { chatMap[chatId]?.title?.takeIf { it.isNotBlank() } }
        if (cachedTitle != null) return cachedTitle
        val chat =
            try {
                sendQuery(TdApi.GetChat(chatId)) as? TdApi.Chat
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        return chat?.title?.takeIf { it.isNotBlank() } ?: "Chat $chatId"
    }

    companion object {
        private const val ADMIN_LIST_LIMIT = 200
    }
}
