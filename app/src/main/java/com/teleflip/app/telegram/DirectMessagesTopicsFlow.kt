package com.teleflip.app.telegram

import android.util.Log
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.DirectMessagesPolicy
import com.teleflip.app.model.DirectMessagesTopicModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Resolves the appropriate TDLib [TdApi.MessageTopic] for a chat's active topic.
 * Administered channel direct messages groups use [TdApi.MessageTopicDirectMessages];
 * forum supergroups use [TdApi.MessageTopicForum].
 */
internal fun messageTopicFor(
    chat: ChatModel?,
    topicId: Long,
): TdApi.MessageTopic? =
    when {
        topicId == 0L -> null
        chat?.isAdministeredDirectMessagesGroup == true ->
            TdApi.MessageTopicDirectMessages(topicId)
        else -> TdApi.MessageTopicForum(topicId.toInt())
    }

/**
 * TDLib flow for Channel Direct Messages:
 * - Resolving a channel's linked direct messages chat (`GetSupergroupFullInfo` -> `directMessagesChatId` -> `GetChat`)
 * - Loading and caching administered direct messages subscriber topics (`LoadDirectMessagesChatTopics` + `UpdateDirectMessagesChatTopic`)
 * - Selecting an active subscriber topic on the administered direct messages chat
 * - Resolving the parent channel chat from an administered direct messages group (`linkedChatId`)
 */
@Suppress("LongParameterList")
class DirectMessagesTopicsFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val reportOperationError: (String) -> Unit,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val userCache: BoundedCache<Long, TdApi.User>,
    private val cacheCreatedChat: (TdApi.Chat) -> ChatModel,
    private val updateChat: (Long, (ChatModel) -> ChatModel) -> Unit,
    private val extractMessageText: (TdApi.Message?) -> String,
    private val updateOutgoingPaidMessageStarCount: (Long, Long) -> Unit = { _, _ -> },
    private val topicsCacheLimit: Int = DEFAULT_TOPICS_CACHE_LIMIT,
) {
    private val tag = "DirectMessagesTopicsFlow"
    private val topicsLock = Any()
    private val topicsCache = BoundedCache<Long, LinkedHashMap<Long, DirectMessagesTopicModel>>(topicsCacheLimit)
    private val pendingSenderIds = BoundedCache<Pair<Long, Long>, TdApi.MessageSender>(MAX_PENDING_SENDERS)

    fun cachedTopics(chatId: Long): List<DirectMessagesTopicModel> =
        synchronized(topicsLock) {
            DirectMessagesPolicy.sortTopics(topicsCache[chatId]?.values?.toList().orEmpty())
        }

    fun applyDirectMessagesTopicUpdate(topic: TdApi.DirectMessagesChatTopic?) {
        if (topic == null || topic.chatId == 0L || topic.id == 0L) return
        if (topic.order == 0L) {
            synchronized(topicsLock) {
                topicsCache[topic.chatId]?.remove(topic.id)
                pendingSenderIds.remove(topic.chatId to topic.id)
            }
            return
        }
        val senderName = resolveCachedSenderName(topic.senderId)
        val model = toTopicModel(topic, senderName ?: fallbackSenderName(topic.senderId, topic.id))
        synchronized(topicsLock) {
            val map = topicsCache[topic.chatId] ?: LinkedHashMap()
            map[topic.id] = model
            topicsCache[topic.chatId] = map
            if (senderName == null && topic.senderId != null) {
                pendingSenderIds[topic.chatId to topic.id] = topic.senderId
            } else {
                pendingSenderIds.remove(topic.chatId to topic.id)
            }
        }
    }

    fun loadDirectMessagesTopics(
        chatId: Long,
        limit: Int = DEFAULT_TOPIC_LIMIT,
        onResult: (List<DirectMessagesTopicModel>, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            val cached = cachedTopics(chatId)
            val err = "Cannot load direct messages topics: TDLib is not initialized"
            reportOperationError(err)
            onResult(cached, err)
            return
        }
        scope.launch {
            var errorMessage: String? = null
            try {
                sendQuery(TdApi.LoadDirectMessagesChatTopics(chatId, limit.coerceIn(1, MAX_TOPIC_LIMIT)))
            } catch (e: Exception) {
                val msg = e.message.orEmpty()
                if (!msg.contains("404", ignoreCase = true)) {
                    Log.w(tag, "LoadDirectMessagesChatTopics failed for $chatId: $msg")
                    errorMessage = msg.ifBlank { "Could not load direct messages topics" }
                }
            }
            resolveMissingSenderNames(chatId)
            val sorted = cachedTopics(chatId)
            withContext(Dispatchers.Main) {
                onResult(sorted, if (sorted.isEmpty()) errorMessage else null)
            }
        }
    }

    fun selectDirectMessagesTopic(
        chatId: Long,
        topicId: Long,
        topicName: String,
    ) {
        updateChat(chatId) {
            it.copy(
                activeTopicId = topicId,
                activeTopicName = if (topicId == DirectMessagesPolicy.ALL_TOPICS_ID) "" else topicName,
            )
        }
    }

    fun openChannelDirectMessages(
        channelChatId: Long,
        onResult: (ChatModel?, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(null, "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val channelChat = sendQuery(TdApi.GetChat(channelChatId)) as TdApi.Chat
                val supergroupType =
                    channelChat.type as? TdApi.ChatTypeSupergroup
                        ?: error("Direct messages are only available for channels")
                val fullInfo =
                    sendQuery(TdApi.GetSupergroupFullInfo(supergroupType.supergroupId))
                        as? TdApi.SupergroupFullInfo
                val dmChatId = fullInfo?.directMessagesChatId ?: 0L
                if (dmChatId == 0L) {
                    error("Direct messages are not enabled for this channel")
                }
                val dmTdChat = sendQuery(TdApi.GetChat(dmChatId)) as TdApi.Chat
                val baseModel = cacheCreatedChat(dmTdChat)
                val hydrated = hydrateDirectMessagesChat(baseModel, dmTdChat)
                withContext(Dispatchers.Main) { onResult(hydrated, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(null, e.message ?: "Could not open channel direct messages")
                }
            }
        }
    }

    fun resolveParentChannelChat(
        dmChatId: Long,
        onResult: (ChatModel?, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(null, "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val dmChat = sendQuery(TdApi.GetChat(dmChatId)) as TdApi.Chat
                val supergroupType =
                    dmChat.type as? TdApi.ChatTypeSupergroup
                        ?: error("Not a direct messages group")
                val fullInfo =
                    sendQuery(TdApi.GetSupergroupFullInfo(supergroupType.supergroupId))
                        as? TdApi.SupergroupFullInfo
                val channelChatId = fullInfo?.linkedChatId ?: 0L
                if (channelChatId == 0L) {
                    error("Could not find the linked channel for this direct messages group")
                }
                val channelTdChat = sendQuery(TdApi.GetChat(channelChatId)) as TdApi.Chat
                val channelModel = cacheCreatedChat(channelTdChat)
                withContext(Dispatchers.Main) { onResult(channelModel, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(null, e.message ?: "Could not find linked channel")
                }
            }
        }
    }

    fun clear() {
        synchronized(topicsLock) {
            topicsCache.clear()
            pendingSenderIds.clear()
        }
    }

    private suspend fun hydrateDirectMessagesChat(
        baseModel: ChatModel,
        dmTdChat: TdApi.Chat,
    ): ChatModel {
        val dmType = dmTdChat.type as? TdApi.ChatTypeSupergroup ?: return baseModel
        val dmSupergroup =
            runCatching {
                sendQuery(TdApi.GetSupergroup(dmType.supergroupId)) as? TdApi.Supergroup
            }.getOrNull()
        val dmFullInfo =
            runCatching {
                sendQuery(TdApi.GetSupergroupFullInfo(dmType.supergroupId)) as? TdApi.SupergroupFullInfo
            }.getOrNull()
        val isAdministered = dmSupergroup?.isAdministeredDirectMessagesGroup == true
        val outgoingStarCount =
            if (isAdministered) {
                (dmFullInfo?.outgoingPaidMessageStarCount ?: 0L).coerceAtLeast(0L)
            } else {
                val fullOutgoing = dmFullInfo?.outgoingPaidMessageStarCount ?: 0L
                val groupStars = dmSupergroup?.paidMessageStarCount ?: 0L
                maxOf(fullOutgoing, groupStars).coerceAtLeast(0L)
            }
        updateOutgoingPaidMessageStarCount(dmTdChat.id, outgoingStarCount)
        val displayStarCount =
            maxOf(dmSupergroup?.paidMessageStarCount ?: 0L, outgoingStarCount).coerceAtLeast(0L)
        val updated =
            baseModel
                .copy(paidMessageStarCount = displayStarCount)
                .withSecondaryMetadata { m ->
                    m.copy(
                        isDirectMessagesGroup = dmSupergroup?.isDirectMessagesGroup ?: true,
                        isAdministeredDirectMessagesGroup = isAdministered,
                    )
                }
        updateChat(dmTdChat.id) {
            it
                .copy(paidMessageStarCount = updated.paidMessageStarCount)
                .withSecondaryMetadata { m ->
                    m.copy(
                        isDirectMessagesGroup = updated.isDirectMessagesGroup,
                        isAdministeredDirectMessagesGroup = updated.isAdministeredDirectMessagesGroup,
                    )
                }
        }
        return updated
    }

    private suspend fun resolveMissingSenderNames(chatId: Long) {
        val missing: List<Pair<Long, TdApi.MessageSender>> =
            synchronized(topicsLock) {
                topicsCache[chatId]?.keys?.mapNotNull { topicId ->
                    pendingSenderIds[chatId to topicId]?.let { sender -> topicId to sender }
                }.orEmpty()
            }
        for ((topicId, sender) in missing) {
            val resolved = fetchSenderName(sender) ?: continue
            synchronized(topicsLock) {
                val map = topicsCache[chatId] ?: return@synchronized
                val existing = map[topicId] ?: return@synchronized
                map[topicId] = existing.copy(senderName = resolved)
                pendingSenderIds.remove(chatId to topicId)
            }
        }
    }

    private fun resolveCachedSenderName(sender: TdApi.MessageSender?): String? =
        when (sender) {
            is TdApi.MessageSenderUser ->
                userCache[sender.userId]?.let { formatUserName(it) }
            is TdApi.MessageSenderChat ->
                synchronized(chatMap) { chatMap[sender.chatId]?.title?.trim() }
                    ?.takeIf { it.isNotEmpty() }
            else -> null
        }

    private suspend fun fetchSenderName(sender: TdApi.MessageSender): String? =
        when (sender) {
            is TdApi.MessageSenderUser ->
                runCatching {
                    val user = sendQuery(TdApi.GetUser(sender.userId)) as? TdApi.User
                    if (user != null) {
                        userCache[sender.userId] = user
                        formatUserName(user)
                    } else {
                        null
                    }
                }.getOrNull()
            is TdApi.MessageSenderChat ->
                runCatching {
                    (sendQuery(TdApi.GetChat(sender.chatId)) as? TdApi.Chat)
                        ?.title
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                }.getOrNull()
            else -> null
        }

    private fun toTopicModel(
        topic: TdApi.DirectMessagesChatTopic,
        senderName: String,
    ): DirectMessagesTopicModel {
        val last = topic.lastMessage
        return DirectMessagesTopicModel(
            topicId = topic.id,
            chatId = topic.chatId,
            senderName = senderName,
            order = topic.order,
            unreadCount = topic.unreadCount.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
            isMarkedAsUnread = topic.isMarkedAsUnread,
            lastMessagePreview = extractMessageText(last).trim(),
            lastMessageDateSeconds = (last?.date ?: 0).coerceAtLeast(0),
            lastMessageIsOutgoing = last?.isOutgoing == true,
            canSendUnpaidMessages = topic.canSendUnpaidMessages,
        )
    }

    private fun formatUserName(user: TdApi.User): String? {
        val full = "${user.firstName.orEmpty()} ${user.lastName.orEmpty()}".trim()
        return full.takeIf { it.isNotEmpty() }
    }

    private fun fallbackSenderName(
        sender: TdApi.MessageSender?,
        topicId: Long,
    ): String =
        when (sender) {
            is TdApi.MessageSenderUser -> "User #${sender.userId}"
            is TdApi.MessageSenderChat -> "Chat #${sender.chatId}"
            else -> "Subscriber #$topicId"
        }

    companion object {
        private const val DEFAULT_TOPICS_CACHE_LIMIT = 32
        private const val MAX_PENDING_SENDERS = 256
        private const val DEFAULT_TOPIC_LIMIT = 50
        private const val MAX_TOPIC_LIMIT = 100
    }
}
