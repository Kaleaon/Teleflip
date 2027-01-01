package com.teleflip.app.telegram

import android.content.Context
import android.util.Log
import com.teleflip.app.model.AvailableMessageSender
import com.teleflip.app.model.ChatMessageSenderInfo
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.storage.ChatCacheStore
import com.teleflip.app.storage.StagedUploadCachePruner
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.storage.StorageMediaCategory
import com.teleflip.app.storage.StorageUsageSummary
import com.teleflip.app.storage.VideoNoteCachePruner
import com.teleflip.app.storage.VoiceRecordingCachePruner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Miscellaneous chat operations (add member, media-cache clear,
 * read receipts, sponsored messages, forwarding), extracted
 * verbatim from TelegramManager (CODE-01 slice 100).
 * TelegramManager keeps delegating stubs; the coroutine scope,
 * TDLib client provider, context, result handler, and log tag
 * arrive as seams so behaviour is unchanged.
 * switchStorageLocation stays in TelegramManager: it carries
 * mutable client-lifecycle state that needs a seam design pass.
 */
@Suppress("LongParameterList")
class ChatOpsFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val context: Context,
    private val resultHandler: Client.ResultHandler,
    private val tag: String,
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    private val mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    private val chatMap: MutableMap<Long, ChatModel> = mutableMapOf(),
    private val flushChatListNow: () -> Unit = {},
    private val mutateChats: (Collection<Long>, (ChatModel) -> ChatModel) -> Boolean = { ids, transform ->
        var anyChanged = false
        for (id in ids) {
            if (mutateChat(id, transform)) anyChanged = true
        }
        anyChanged
    },
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object = TdQueryFlow(tdClient)::sendQuery,
    private val resolveCachedSenderName: (TdApi.MessageSender?) -> String = { "" },
) {
    internal var ioDispatcher: CoroutineDispatcher = Dispatchers.IO

    fun addChatMember(
        chatId: Long,
        userId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult(false, "Not connected")
            return
        }
        val req =
            TdApi.AddChatMember().apply {
                this.chatId = chatId
                this.userId = userId
                this.forwardLimit = 50
            }
        client.send(req) { obj ->
            scope.launch(Dispatchers.Main) {
                if (obj is TdApi.Ok) {
                    onResult(true, null)
                } else if (obj is TdApi.Error) {
                    onResult(false, obj.message)
                } else {
                    onResult(false, "Unable to add member")
                }
            }
        }
    }

    fun getChatAvailableMessageSenders(
        chatId: Long,
        onResult: (List<AvailableMessageSender>?, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            scope.launch(Dispatchers.Main) {
                onResult(null, "Not connected")
            }
            return
        }
        scope.launch(ioDispatcher) {
            val result =
                runCatching { sendQuery(TdApi.GetChatAvailableMessageSenders(chatId)) }
                    .getOrNull()
            val (senders, error) =
                when (result) {
                    is TdApi.ChatMessageSenders -> {
                        val resolved =
                            result.senders.orEmpty().mapNotNull { tdSender ->
                                val displayName = resolveMessageSenderDisplayName(tdSender.sender)
                                toAvailableMessageSender(chatId, tdSender, displayName)
                            }
                        resolved to null
                    }
                    is TdApi.Error -> null to result.message.ifBlank { "Unable to load message senders" }
                    else -> null to "Unable to load message senders"
                }
            withContext(Dispatchers.Main) {
                onResult(senders, error)
            }
        }
    }

    fun setChatMessageSender(
        chatId: Long,
        sender: AvailableMessageSender,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            scope.launch(Dispatchers.Main) {
                onResult(false, "Not connected")
            }
            return
        }
        val tdSender: TdApi.MessageSender =
            if (sender.isUser) {
                TdApi.MessageSenderUser(sender.userId)
            } else {
                TdApi.MessageSenderChat(sender.chatId)
            }
        scope.launch(ioDispatcher) {
            val result =
                runCatching { sendQuery(TdApi.SetChatMessageSender(chatId, tdSender)) }
                    .getOrNull()
            val (ok, error) =
                when (result) {
                    is TdApi.Ok -> {
                        mutateChat(chatId) { current ->
                            current.withSecondaryMetadata { meta ->
                                meta.copy(
                                    hasMessageSenderChoice = true,
                                    messageSenderInfo =
                                        ChatMessageSenderInfo(
                                            userId = sender.userId,
                                            chatId = sender.chatId,
                                            displayName = sender.displayName,
                                        ),
                                )
                            }
                        }
                        flushChatListNow()
                        true to null
                    }
                    is TdApi.Error -> false to result.message.ifBlank { "Unable to change sender" }
                    else -> false to "Unable to change sender"
                }
            withContext(Dispatchers.Main) {
                onResult(ok, error)
            }
        }
    }

    private suspend fun resolveMessageSenderDisplayName(sender: TdApi.MessageSender?): String {
        val cached = resolveCachedSenderName(sender).trim()
        if (cached.isNotEmpty()) return cached
        return when (sender) {
            is TdApi.MessageSenderUser -> {
                val user = runCatching { sendQuery(TdApi.GetUser(sender.userId)) }.getOrNull() as? TdApi.User
                user?.let(::formatTdUserDisplayName) ?: "User ${sender.userId}"
            }
            is TdApi.MessageSenderChat -> {
                val chat = runCatching { sendQuery(TdApi.GetChat(sender.chatId)) }.getOrNull() as? TdApi.Chat
                chat?.title?.trim()?.takeIf { it.isNotEmpty() } ?: "Channel ${sender.chatId}"
            }
            else -> ""
        }
    }

    fun removeChatActionBar(
        chatId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult(false, "Not connected")
            return
        }
        val req = TdApi.RemoveChatActionBar(chatId)
        client.send(req) { obj ->
            if (obj is TdApi.Ok) {
                mutateChat(chatId) {
                    if (it.actionBarState == 0 && it.actionBarInfo == null) {
                        it
                    } else {
                        it.copy(
                            actionBarInfo = null,
                            secondaryMetadata = it.secondaryMetadata?.copy(actionBarState = 0)?.orNullIfEmpty(),
                        )
                    }
                }
            }
            scope.launch(Dispatchers.Main) {
                if (obj is TdApi.Ok) {
                    onResult(true, null)
                } else if (obj is TdApi.Error) {
                    onResult(false, obj.message)
                } else {
                    onResult(false, "Unable to dismiss banner")
                }
            }
        }
    }

    fun clearMediaCache(
        ttlDays: Int = 0,
        onResult: (Boolean, Long) -> Unit,
    ) {
        scope.launch(Dispatchers.IO) {
            var localFreedBytes = 0L
            try {
                for (root in StorageManager.getKnownCacheDirectories(context)) {
                    // Sweep only actual cache roots; never filesDir, TDLib session DB or exports.
                    root.listFiles()?.forEach { file ->
                        if (!ChatCacheStore.ownsEntry(file.name)) {
                            localFreedBytes += file.length()
                            file.deleteRecursively()
                        }
                    }
                }
                val client = tdClient()
                if (client == null) {
                    withContext(Dispatchers.Main) {
                        onResult(true, localFreedBytes)
                    }
                    return@launch
                }
                val req = buildGlobalOptimizeStorageRequest(ttlDays)
                client.send(req) { obj ->
                    val tdFreedBytes = (obj as? TdApi.StorageStatistics)?.size?.coerceAtLeast(0L) ?: 0L
                    scope.launch(Dispatchers.Main) {
                        onResult(true, localFreedBytes + tdFreedBytes)
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, 0L)
                }
            }
        }
    }

    private fun buildGlobalOptimizeStorageRequest(ttlDays: Int): TdApi.OptimizeStorage {
        val isTtlScoped = ttlDays > 0
        return TdApi.OptimizeStorage().apply {
            this.size = if (isTtlScoped) -1L else 0L
            this.ttl = if (isTtlScoped) ttlDays * StorageManager.SECONDS_PER_DAY else 0
            this.count = if (isTtlScoped) -1 else 0
            this.immunityDelay = if (isTtlScoped) -1 else 0
            this.returnDeletedFileStatistics = true
        }
    }

    fun pruneMediaCacheByPolicy(
        maxBytes: Long = StorageManager.getMediaCacheMaxBytes(context),
        ttlDays: Int = StorageManager.getKeepMediaDuration(context).days,
        immunityDelaySeconds: Int = -1,
        onResult: (Boolean, Long) -> Unit = { _, _ -> },
    ) {
        val req =
            buildPolicyOptimizeStorageRequest(
                maxBytes = maxBytes,
                ttlDays = ttlDays,
                immunityDelaySeconds = immunityDelaySeconds,
            )
        val client = if (req != null) tdClient() else null
        if (req == null) {
            scope.launch(Dispatchers.Main) { onResult(true, 0L) }
        } else if (client == null) {
            scope.launch(Dispatchers.Main) { onResult(false, 0L) }
        } else {
            client.send(req) { obj ->
                val ok = obj is TdApi.StorageStatistics
                val freedBytes = (obj as? TdApi.StorageStatistics)?.size?.coerceAtLeast(0L) ?: 0L
                scope.launch(Dispatchers.Main) { onResult(ok, freedBytes) }
            }
        }
    }

    fun getStorageStatistics(
        chatLimit: Int = DEFAULT_STORAGE_CHAT_LIMIT,
        onResult: (StorageUsageSummary?, String?) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            scope.launch(Dispatchers.Main) {
                onResult(null, "Not connected")
            }
            return
        }
        client.send(TdApi.GetStorageStatistics(chatLimit)) { obj ->
            val summaryAndError: Pair<StorageUsageSummary?, String?> =
                when (obj) {
                    is TdApi.StorageStatistics -> {
                        val titleSnapshot =
                            synchronized(chatMap) {
                                chatMap.mapValues { (_, chat) -> chat.title }
                            }
                        StorageFileTypeMapper.toSummary(obj) { chatId -> titleSnapshot[chatId] } to null
                    }
                    is TdApi.Error -> null to obj.message
                    else -> null to "Unable to load storage usage"
                }
            scope.launch(Dispatchers.Main) {
                onResult(summaryAndError.first, summaryAndError.second)
            }
        }
    }

    fun getNetworkStatistics(
        onlyCurrent: Boolean = false,
        onResult: (com.teleflip.app.storage.NetworkUsageSummary?, String?) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            scope.launch(Dispatchers.Main) {
                onResult(null, "Not connected")
            }
            return
        }
        client.send(TdApi.GetNetworkStatistics(onlyCurrent)) { obj ->
            val summaryAndError: Pair<com.teleflip.app.storage.NetworkUsageSummary?, String?> =
                when (obj) {
                    is TdApi.NetworkStatistics -> NetworkStatisticsMapper.toSummary(obj) to null
                    is TdApi.Error -> null to obj.message
                    else -> null to "Unable to load network usage"
                }
            scope.launch(Dispatchers.Main) {
                onResult(summaryAndError.first, summaryAndError.second)
            }
        }
    }

    fun resetNetworkStatistics(onResult: (Boolean, String?) -> Unit) {
        val client = tdClient()
        if (client == null) {
            scope.launch(Dispatchers.Main) {
                onResult(false, "Not connected")
            }
            return
        }
        client.send(TdApi.ResetNetworkStatistics()) { obj ->
            val okAndError: Pair<Boolean, String?> =
                when (obj) {
                    is TdApi.Ok -> true to null
                    is TdApi.Error -> false to obj.message
                    else -> false to "Unable to reset network statistics"
                }
            scope.launch(Dispatchers.Main) {
                onResult(okAndError.first, okAndError.second)
            }
        }
    }

    fun optimizeStorageCache(
        chatIds: LongArray = longArrayOf(),
        mediaCategories: List<StorageMediaCategory> = emptyList(),
        onResult: (Boolean, Long, String?) -> Unit,
    ) {
        scope.launch(ioDispatcher) {
            runCatching { VideoNoteCachePruner.pruneCache(context) }
            runCatching { VoiceRecordingCachePruner.pruneCache(context) }
            runCatching { StagedUploadCachePruner.pruneCache(context) }
        }
        val client = tdClient()
        if (client == null) {
            scope.launch(Dispatchers.Main) {
                onResult(false, 0L, "Not connected")
            }
            return
        }
        val tdFileTypes =
            if (mediaCategories.isEmpty()) {
                null
            } else {
                mediaCategories.flatMap { StorageFileTypeMapper.tdFileTypesFor(it) }.toTypedArray()
            }
        val req =
            TdApi.OptimizeStorage().apply {
                this.size = 0L
                this.ttl = 0
                this.count = 0
                this.immunityDelay = 0
                this.fileTypes = tdFileTypes
                this.chatIds = if (chatIds.isEmpty()) null else chatIds
                this.returnDeletedFileStatistics = true
            }
        client.send(req) { obj ->
            scope.launch(Dispatchers.Main) {
                when (obj) {
                    is TdApi.StorageStatistics -> onResult(true, obj.size.coerceAtLeast(0L), null)
                    is TdApi.Error -> onResult(false, 0L, obj.message)
                    else -> onResult(false, 0L, "Unable to clear cache")
                }
            }
        }
    }

    fun markMessagesAsRead(
        chatId: Long,
        messageIds: LongArray,
        forceRead: Boolean = false,
        forumTopicId: Long = 0L,
    ) {
        if (messageIds.isEmpty()) return
        // Viewing a forum topic reports that source so TDLib
        // clears the topic's unread state, not just the chat's.
        val source =
            if (forumTopicId != 0L) TdApi.MessageSourceForumTopicHistory() else null
        tdClient()?.send(TdApi.ViewMessages(chatId, messageIds, source, forceRead), resultHandler)
    }

    fun openMessageContent(
        chatId: Long,
        messageId: Long,
    ) {
        if (chatId == 0L || messageId == 0L) return
        tdClient()?.send(TdApi.OpenMessageContent(chatId, messageId), resultHandler)
    }

    fun markChatAsRead(chatId: Long) {
        markSingleChatAsRead(chatId)
        flushChatListNow()
    }

    fun markChatsAsRead(chatIds: Collection<Long>): Int {
        val uniqueIds = chatIds.distinct()
        if (uniqueIds.isEmpty()) return 0
        val chatSnapshots =
            synchronized(chatMap) {
                uniqueIds.mapNotNull { id -> chatMap[id]?.let { id to it } }.toMap()
            }
        mutateChats(uniqueIds) { it.copy(unreadCount = 0, isMarkedUnread = false) }
        dispatchBulkMarkReadRpcs(uniqueIds, chatSnapshots)
        return uniqueIds.size
    }

    fun markChatsAsUnread(chatIds: Collection<Long>): Int {
        val uniqueIds = chatIds.distinct()
        uniqueIds.forEach { chatId ->
            tdClient()?.send(TdApi.ToggleChatIsMarkedAsUnread(chatId, true), resultHandler)
            mutateChat(chatId) { it.copy(isMarkedUnread = true) }
        }
        if (uniqueIds.isNotEmpty()) {
            flushChatListNow()
        }
        return uniqueIds.size
    }

    private fun dispatchBulkMarkReadRpcs(
        uniqueIds: List<Long>,
        chatSnapshots: Map<Long, ChatModel>,
    ) {
        val semaphore = Semaphore(MAX_CONCURRENT_BULK_READ_RPCS)
        scope.launch(ioDispatcher) {
            val messagesSnapshot = messages.value
            for (chatId in uniqueIds) {
                val chat = chatSnapshots[chatId]
                val viewReq = buildForceReadViewRequest(chatId, chat, messagesSnapshot[chatId])
                val toggleReq =
                    if (chat?.isMarkedUnread == true) {
                        TdApi.ToggleChatIsMarkedAsUnread(chatId, false)
                    } else {
                        null
                    }
                if (viewReq == null && toggleReq == null) continue
                launch {
                    viewReq?.let { sendBulkReadRpc(semaphore, it) }
                    toggleReq?.let { sendBulkReadRpc(semaphore, it) }
                }
            }
        }
    }

    private fun buildForceReadViewRequest(
        chatId: Long,
        chat: ChatModel?,
        chatMsgs: List<MessageModel>?,
    ): TdApi.ViewMessages? {
        val unreadIds =
            chatMsgs
                .orEmpty()
                .filter { !it.isOutbound }
                .map { it.id }
                .toLongArray()
        return when {
            unreadIds.isNotEmpty() -> TdApi.ViewMessages(chatId, unreadIds, null, true)
            chat != null && chat.lastMessageId != 0L && chat.unreadCount > 0 ->
                TdApi.ViewMessages(chatId, longArrayOf(chat.lastMessageId), null, true)
            else -> null
        }
    }

    private suspend fun sendBulkReadRpc(
        semaphore: Semaphore,
        query: TdApi.Function<*>,
    ) {
        semaphore.withPermit {
            try {
                withTimeoutOrNull(BULK_READ_RPC_TIMEOUT_MS) {
                    sendQuery(query)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(tag, "Bulk mark-read RPC failed: ${e.message}")
            }
        }
    }

    private fun markSingleChatAsRead(chatId: Long) {
        val chat = synchronized(chatMap) { chatMap[chatId] }
        val chatMsgs = messages.value[chatId] ?: emptyList()
        val unreadIds = chatMsgs.filter { !it.isOutbound }.map { it.id }.toLongArray()
        if (unreadIds.isNotEmpty()) {
            // Explicit user action from the chat-list menu on a closed
            // chat: force-read is correct here (see markMessagesAsRead).
            markMessagesAsRead(chatId, unreadIds, forceRead = true)
        } else if (chat != null && chat.lastMessageId != 0L && chat.unreadCount > 0) {
            // Closed chat with no cached messages loaded in memory: view the
            // latest message with forceRead = true so TDLib clears the unread count.
            markMessagesAsRead(chatId, longArrayOf(chat.lastMessageId), forceRead = true)
        }
        if (chat?.isMarkedUnread == true) {
            tdClient()?.send(TdApi.ToggleChatIsMarkedAsUnread(chatId, false), resultHandler)
        }
        mutateChat(chatId) { it.copy(unreadCount = 0, isMarkedUnread = false) }
    }

    fun readAllChatMentions(
        chatId: Long,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        if (chatId == 0L) {
            onResult?.invoke(false)
            return
        }
        mutateChat(chatId) {
            if (it.unreadMentionCount != 0) it.copy(unreadMentionCount = 0) else it
        }
        val client = tdClient()
        if (client == null) {
            onResult?.invoke(true)
            return
        }
        client.send(TdApi.ReadAllChatMentions(chatId)) { obj ->
            val ok = obj is TdApi.Ok
            scope.launch(Dispatchers.Main) {
                onResult?.invoke(ok)
            }
        }
    }

    fun readAllChatReactions(
        chatId: Long,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        if (chatId == 0L) {
            onResult?.invoke(false)
            return
        }
        mutateChat(chatId) {
            if (it.unreadReactionCount != 0) it.copy(unreadReactionCount = 0) else it
        }
        val client = tdClient()
        if (client == null) {
            onResult?.invoke(true)
            return
        }
        client.send(TdApi.ReadAllChatReactions(chatId)) { obj ->
            val ok = obj is TdApi.Ok
            scope.launch(Dispatchers.Main) {
                onResult?.invoke(ok)
            }
        }
    }

    // Slice 566: the poll-vote sibling of the two clears
    // above. Explicit menu action only; nothing calls this
    // automatically, so votes are never marked read behind
    // Joe's back (bug d).
    fun readAllChatPollVotes(
        chatId: Long,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        if (chatId == 0L) {
            onResult?.invoke(false)
            return
        }
        mutateChat(chatId) {
            if (it.unreadPollVoteCount != 0) it.copy(unreadPollVoteCount = 0) else it
        }
        val client = tdClient()
        if (client == null) {
            onResult?.invoke(true)
            return
        }
        client.send(TdApi.ReadAllChatPollVotes(chatId)) { obj ->
            val ok = obj is TdApi.Ok
            scope.launch(Dispatchers.Main) {
                onResult?.invoke(ok)
            }
        }
    }

    fun loadSponsoredMessages(chatId: Long) {
        try {
            tdClient()?.send(TdApi.GetChatSponsoredMessages(chatId), resultHandler)
        } catch (e: Exception) {
            Log.w(tag, "Sponsored messages not available in this TDLib version: ${e.message}")
        }
    }

    fun forwardMessage(
        fromChatId: Long,
        toChatId: Long,
        messageId: Long,
        sendCopy: Boolean = false,
        removeCaption: Boolean = false,
        onComplete: ((Boolean) -> Unit)? = null,
    ) {
        val client = tdClient()
        if (client == null) {
            onComplete?.invoke(false)
            return
        }

        try {
            val req =
                TdApi.ForwardMessages().apply {
                    this.chatId = toChatId
                    this.fromChatId = fromChatId
                    this.messageIds = longArrayOf(messageId)
                    this.sendCopy = sendCopy
                    this.removeCaption = removeCaption
                }
            client.send(req) { result ->
                val success = result is TdApi.Messages
                scope.launch(Dispatchers.Main) {
                    onComplete?.invoke(success)
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to forward message: ${e.message}")
            onComplete?.invoke(false)
        }
    }

    fun sendForwardComment(
        chatId: Long,
        text: String,
        onComplete: ((Boolean, String?) -> Unit)? = null,
    ) = sendForwardCommentImpl(scope, tdClient, tag, chatId, text, onComplete)

    companion object {
        const val DEFAULT_STORAGE_CHAT_LIMIT: Int = 100
        const val MAX_CONCURRENT_BULK_READ_RPCS: Int = 4
        internal const val BULK_READ_RPC_TIMEOUT_MS: Long = 10_000L

        internal fun buildPolicyOptimizeStorageRequest(
            maxBytes: Long,
            ttlDays: Int,
            immunityDelaySeconds: Int = -1,
            returnDeletedFileStatistics: Boolean = true,
        ): TdApi.OptimizeStorage? {
            val hasSizeCap = maxBytes > 0L
            val hasTtlCap = ttlDays > 0
            if (!hasSizeCap && !hasTtlCap) return null
            return TdApi.OptimizeStorage().apply {
                this.size = if (hasSizeCap) maxBytes else -1L
                this.ttl = if (hasTtlCap) ttlDays * StorageManager.SECONDS_PER_DAY else -1
                this.count = -1
                this.immunityDelay = immunityDelaySeconds
                this.returnDeletedFileStatistics = returnDeletedFileStatistics
            }
        }
    }
}

private fun sendForwardCommentImpl(
    scope: CoroutineScope,
    tdClient: () -> Client?,
    tag: String,
    chatId: Long,
    text: String,
    onComplete: ((Boolean, String?) -> Unit)?,
) {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) {
        onComplete?.invoke(true, null)
        return
    }
    val client = tdClient()
    if (client == null) {
        onComplete?.invoke(false, "Not connected")
        return
    }
    try {
        val content = TdApi.InputMessageText(TdApi.FormattedText(trimmed, emptyArray()), null, false)
        val req =
            TdApi.SendMessage().apply {
                this.chatId = chatId
                this.inputMessageContent = content
            }
        client.send(req) { result ->
            val success = result is TdApi.Message
            val error = (result as? TdApi.Error)?.message
            scope.launch(Dispatchers.Main) {
                onComplete?.invoke(success, error)
            }
        }
    } catch (e: Exception) {
        Log.e(tag, "Failed to send forward comment: ${e.message}")
        onComplete?.invoke(false, e.message)
    }
}
