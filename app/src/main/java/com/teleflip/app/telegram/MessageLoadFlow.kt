package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.BoundedSet
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ForumTopicNavPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Message-history loading (chat/forum-topic pages), the
 * pinned-message seed, history batches for export, and sender
 * display-name resolution, extracted verbatim from
 * TelegramManager (CODE-01 slice 105). TelegramManager keeps
 * delegating stubs; the TDLib client lookup, result handler,
 * query sender, shared chat StateFlow/map and user cache arrive
 * as seams so behaviour is unchanged. The pinned-seed request
 * set and pending sender-name refs move with the cluster;
 * session reset and updateUserCache reach them through the
 * clear/remove accessors below.
 */
@Suppress("LongParameterList")
class MessageLoadFlow(
    private val tdClient: () -> Client?,
    private val resultHandler: Client.ResultHandler,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val chats: MutableStateFlow<List<ChatModel>>,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val userCache: BoundedCache<Long, TdApi.User>,
    private val pinnedSeedCacheLimit: Int,
) {
    /**
     * Chats whose pinned-message seed was already requested this
     * session (once per open). Heap slice 6: LRU-bounded — an
     * evicted chat just re-seeds once on its next open.
     */
    private val pinnedSeedRequested = BoundedSet<Long>(pinnedSeedCacheLimit)

    fun loadMessages(
        chatId: Long,
        fromMessageId: Long = 0,
        limit: Int = 30,
        wholeChatHistory: Boolean = false,
        offset: Int = 0,
    ) {
        if (fromMessageId == 0L) requestPinnedMessageSeed(chatId)
        // Forum slice 2: a chosen topic fetches its own history
        // (GetForumTopicHistory, javap-verified on tdlib core
        // 0.1.3) instead of a whole-chat page filtered client-side,
        // where a busy sibling topic could fill the page and leave
        // this topic looking empty. Paging anchors must therefore
        // be messages from the active topic; callers jumping to a
        // message that may live in another topic (pinned banner)
        // pass wholeChatHistory. The display filter stays as
        // belt-and-braces for already-loaded messages.
        val chat = synchronized(chatMap) { chatMap[chatId] }
        val topicId =
            if (wholeChatHistory) {
                0L
            } else {
                ForumTopicNavPolicy.historyTopicId(
                    isForum = chat?.isForum == true,
                    activeTopicId = chat?.activeTopicId ?: 0L,
                )
            }
        if (topicId != 0L) {
            tdClient()?.send(
                TdApi.GetForumTopicHistory(chatId, topicId.toInt(), fromMessageId, offset, limit),
                resultHandler,
            )
        } else {
            tdClient()?.send(TdApi.GetChatHistory(chatId, fromMessageId, offset, limit, false), resultHandler)
        }
    }

    /**
     * Seed the chat's pinned-message ids from the server (pinned
     * filter), once per chat per session, so the pinned banner survives
     * restarts even when the pinned message is older than the loaded
     * history page. `TdApi.Chat` carries no pinned-message field, so
     * without this the ids live only in memory and are empty after
     * every restart. No-op when TDLib is not up (the seed retries on
     * the next open); a failed search leaves the model alone.
     */
    private fun requestPinnedMessageSeed(chatId: Long) {
        val client = tdClient() ?: return
        val firstTime = pinnedSeedRequested.add(chatId)
        if (!firstTime) return
        val req =
            TdApi.SearchChatMessages().apply {
                this.chatId = chatId
                this.query = ""
                this.fromMessageId = 0L
                this.offset = 0
                this.limit = 100
                this.filter = TdApi.SearchMessagesFilterPinned()
            }
        client.send(req) { obj ->
            if (obj is TdApi.FoundChatMessages) {
                applyPinnedMessageSeed(chatId, obj.messages.map { it.id })
            }
        }
    }

    /** Merge a pinned-message seed (server truth) into the chat model. */
    @androidx.annotation.VisibleForTesting
    internal fun applyPinnedMessageSeed(
        chatId: Long,
        seedIds: List<Long>,
    ) {
        val existing = synchronized(chatMap) { chatMap[chatId] } ?: chats.value.find { it.id == chatId } ?: return
        val merged = mergePinnedSeed(existing.getEffectivePinnedMessageIds(), seedIds)
        if (merged == existing.getEffectivePinnedMessageIds()) return
        synchronized(chatMap) {
            val current = chatMap[chatId] ?: return
            val fresh = mergePinnedSeed(current.getEffectivePinnedMessageIds(), seedIds)
            chatMap[chatId] =
                current.copy(
                    pinnedMessageIds = fresh,
                    pinnedMessageId = fresh.lastOrNull() ?: 0L,
                )
        }
        chats.value = synchronized(chatMap) { chatMap.values.toList() }
    }

    suspend fun getChatHistoryBatch(
        chatId: Long,
        fromMessageId: Long = 0,
        limit: Int = 100,
    ): List<TdApi.Message> {
        return try {
            val res = sendQuery(TdApi.GetChatHistory(chatId, fromMessageId, 0, limit, false))
            if (res is TdApi.Messages) {
                res.messages.toList()
            } else {
                emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun resolveSenderName(sender: TdApi.MessageSender?): String {
        if (sender == null) return "Unknown"
        return when (sender) {
            is TdApi.MessageSenderUser -> {
                val cachedUser = userCache[sender.userId]
                if (cachedUser != null) {
                    val name = "${cachedUser.firstName} ${cachedUser.lastName}".trim()
                    if (name.isNotEmpty()) return name
                }
                try {
                    val res = sendQuery(TdApi.GetUser(sender.userId))
                    if (res is TdApi.User) {
                        userCache[sender.userId] = res
                        val name = "${res.firstName} ${res.lastName}".trim()
                        if (name.isNotEmpty()) name else "User ${sender.userId}"
                    } else {
                        "User ${sender.userId}"
                    }
                } catch (_: Exception) {
                    "User ${sender.userId}"
                }
            }
            is TdApi.MessageSenderChat -> {
                val cachedChat = chatMap[sender.chatId]
                if (cachedChat != null) return cachedChat.title
                try {
                    val res = sendQuery(TdApi.GetChat(sender.chatId))
                    if (res is TdApi.Chat) {
                        res.title
                    } else {
                        "Chat ${sender.chatId}"
                    }
                } catch (_: Exception) {
                    "Chat ${sender.chatId}"
                }
            }
            else -> "Unknown"
        }
    }

    private val pendingSenderUserIds = java.util.concurrent.ConcurrentHashMap<Long, MutableSet<Pair<Long, Long>>>()

    fun getSenderDisplayName(message: TdApi.Message): String {
        if (message.isOutgoing) return "You"
        when (val sender = message.senderId) {
            is TdApi.MessageSenderUser -> {
                val user = userCache[sender.userId]
                if (user != null) {
                    val fullName = "${user.firstName} ${user.lastName.orEmpty()}".trim()
                    return if (fullName.isNotBlank()) fullName else "Contact"
                } else if (sender.userId > 0L) {
                    if (message.chatId != 0L && message.id != 0L) {
                        pendingSenderUserIds.computeIfAbsent(sender.userId) {
                            java.util.concurrent.ConcurrentHashMap.newKeySet()
                        }.add(message.chatId to message.id)
                    }
                    tdClient()?.send(TdApi.GetUser(sender.userId), resultHandler)
                }
            }
            is TdApi.MessageSenderChat -> {
                val chat = chatMap[sender.chatId]
                if (chat != null) return chat.title
            }
        }
        return "Contact"
    }

    fun clearPinnedSeedRequested() {
        pinnedSeedRequested.clear()
    }

    fun removePendingSenderRefs(userId: Long): MutableSet<Pair<Long, Long>>? = pendingSenderUserIds.remove(userId)
}
