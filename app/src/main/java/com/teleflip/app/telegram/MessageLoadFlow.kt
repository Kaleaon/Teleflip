package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.BoundedSet
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.DirectMessagesPolicy
import com.teleflip.app.model.ForumTopicNavPolicy
import com.teleflip.app.model.PinnedBannerPolicy
import com.teleflip.app.model.PinnedMessagePreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
    private val mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val userCache: BoundedCache<Long, TdApi.User>,
    private val pinnedSeedCacheLimit: Int,
    private val pendingSenderCacheLimit: Int = TelegramManager.PENDING_SENDER_CACHE_LIMIT,
    private val onMessagesResult: (Long, Long, Array<TdApi.Message>) -> Unit = { _, _, _ -> },
    private val pinnedPreviewCache: PinnedPreviewCache? = null,
    private val extractMessageText: (TdApi.Message) -> String = { "" },
) {
    private val _messageLoadStates = MutableStateFlow<Map<MessageLoadKey, LoadState>>(emptyMap())
    val messageLoadStates: StateFlow<Map<MessageLoadKey, LoadState>> = _messageLoadStates.asStateFlow()

    fun messageLoadStateFor(
        chatId: Long,
        topicId: Long = 0L,
    ): LoadState = _messageLoadStates.value[MessageLoadKey(chatId, topicId)] ?: LoadState.IDLE

    fun markMessagesLoading(
        chatId: Long,
        topicId: Long = 0L,
    ) {
        updateMessageLoadState(MessageLoadKey(chatId, topicId), LoadState.LOADING)
    }

    fun markMessagesLoaded(
        chatId: Long,
        topicId: Long = 0L,
    ) {
        updateMessageLoadState(MessageLoadKey(chatId, topicId), LoadState.LOADED)
    }

    fun markMessagesError(
        chatId: Long,
        topicId: Long = 0L,
    ) {
        updateMessageLoadState(MessageLoadKey(chatId, topicId), LoadState.ERROR)
    }

    fun clearMessageLoadStates() {
        _messageLoadStates.value = emptyMap()
    }

    private fun updateMessageLoadState(
        key: MessageLoadKey,
        state: LoadState,
    ) {
        _messageLoadStates.update { current ->
            if (current[key] == state) current else current + (key to state)
        }
    }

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
        val client = tdClient() ?: return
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
        val isAdministeredDm = chat?.isAdministeredDirectMessagesGroup == true
        val topicId = resolveHistoryTopicId(chat, wholeChatHistory)
        val loadKey = MessageLoadKey(chatId, topicId)
        updateMessageLoadState(loadKey, LoadState.LOADING)
        val requestHandler =
            Client.ResultHandler { obj ->
                when (obj) {
                    is TdApi.Messages -> onMessagesResult(chatId, topicId, obj.messages)
                    is TdApi.Error -> {
                        updateMessageLoadState(loadKey, LoadState.ERROR)
                        resultHandler.onResult(obj)
                    }
                    else -> resultHandler.onResult(obj)
                }
            }
        client.send(
            buildHistoryRequest(chatId, topicId, isAdministeredDm, fromMessageId, offset, limit),
            requestHandler,
        )
    }

    private fun resolveHistoryTopicId(
        chat: ChatModel?,
        wholeChatHistory: Boolean,
    ): Long =
        when {
            wholeChatHistory -> 0L
            chat?.isAdministeredDirectMessagesGroup == true ->
                DirectMessagesPolicy.historyTopicId(
                    isAdministeredDirectMessagesGroup = true,
                    activeTopicId = chat.activeTopicId,
                )
            else ->
                ForumTopicNavPolicy.historyTopicId(
                    isForum = chat?.isForum == true,
                    activeTopicId = chat?.activeTopicId ?: 0L,
                )
        }

    private fun buildHistoryRequest(
        chatId: Long,
        topicId: Long,
        isAdministeredDm: Boolean,
        fromMessageId: Long,
        offset: Int,
        limit: Int,
    ): TdApi.Function<TdApi.Messages> =
        when {
            topicId != 0L && isAdministeredDm ->
                TdApi.GetDirectMessagesChatTopicHistory(chatId, topicId, fromMessageId, offset, limit)
            topicId != 0L ->
                TdApi.GetForumTopicHistory(chatId, topicId.toInt(), fromMessageId, offset, limit)
            else ->
                TdApi.GetChatHistory(chatId, fromMessageId, offset, limit, false)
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
                val previews =
                    obj.messages.map { msg ->
                        val rawText = extractMessageText(msg)
                        val snippet =
                            PinnedBannerPolicy.sanitizeSnippet(rawText)
                                .ifBlank { PinnedBannerPolicy.DEFAULT_PINNED_SNIPPET }
                        PinnedMessagePreview(
                            messageId = msg.id,
                            senderName = getSenderDisplayName(msg),
                            snippet = snippet,
                            timestampSeconds = msg.date,
                        )
                    }
                pinnedPreviewCache?.putAll(chatId, previews)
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
        mutateChat(chatId) { current ->
            val fresh = mergePinnedSeed(current.getEffectivePinnedMessageIds(), seedIds)
            if (fresh != current.getEffectivePinnedMessageIds()) {
                current.copy(
                    pinnedMessageIds = fresh,
                    pinnedMessageId = fresh.lastOrNull() ?: 0L,
                )
            } else {
                current
            }
        }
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

    private val pendingSenderUserIds =
        BoundedCache<Long, MutableSet<Pair<Long, Long>>>(pendingSenderCacheLimit)

    fun getSenderDisplayName(message: TdApi.Message): String {
        if (message.isOutgoing) return "You"
        when (val sender = message.senderId) {
            is TdApi.MessageSenderUser -> {
                val user = userCache[sender.userId]
                if (user != null) {
                    val fullName = "${user.firstName} ${user.lastName.orEmpty()}".trim()
                    return if (fullName.isNotBlank()) fullName else "Contact"
                } else if (sender.userId > 0L) {
                    enqueuePendingSenderLookup(sender.userId, message.chatId, message.id)
                }
            }
            is TdApi.MessageSenderChat -> {
                val chat = chatMap[sender.chatId]
                if (chat != null) return chat.title
            }
        }
        return "Contact"
    }

    private fun enqueuePendingSenderLookup(
        userId: Long,
        chatId: Long,
        messageId: Long,
    ) {
        val client = tdClient() ?: return
        val shouldFetch =
            synchronized(pendingSenderUserIds) {
                val existing = pendingSenderUserIds[userId]
                if (existing != null) {
                    if (chatId != 0L && messageId != 0L) {
                        existing.add(chatId to messageId)
                    }
                    false
                } else {
                    val refs = java.util.concurrent.ConcurrentHashMap.newKeySet<Pair<Long, Long>>()
                    if (chatId != 0L && messageId != 0L) {
                        refs.add(chatId to messageId)
                    }
                    pendingSenderUserIds[userId] = refs
                    true
                }
            }
        if (!shouldFetch) return
        try {
            client.send(TdApi.GetUser(userId)) { obj ->
                if (obj is TdApi.Error) {
                    pendingSenderUserIds.remove(userId)
                } else {
                    if (obj !is TdApi.User) {
                        pendingSenderUserIds.remove(userId)
                    }
                    resultHandler.onResult(obj)
                }
            }
        } catch (_: Exception) {
            pendingSenderUserIds.remove(userId)
        }
    }

    fun clearPinnedSeedRequested() {
        pinnedSeedRequested.clear()
    }

    fun clearPendingSenderRefs() {
        pendingSenderUserIds.clear()
    }

    fun removePendingSenderRefs(userId: Long): MutableSet<Pair<Long, Long>>? = pendingSenderUserIds.remove(userId)
}
