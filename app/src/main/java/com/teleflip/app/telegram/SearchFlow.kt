package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSearchResult
import com.teleflip.app.model.SearchFilterPolicy
import com.teleflip.app.model.SharedMediaPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Chat/contact/public-group search, global message search, and
 * in-chat message search, extracted verbatim from TelegramManager
 * (CODE-01 slice 80). TelegramManager keeps delegating stubs (and
 * the nested ChatMessageSearchParams type); the coroutine scope,
 * TDLib client lookup, chat/message stores, result handler, and
 * sender/text/time formatting arrive as seams so behaviour is
 * unchanged.
 */
@Suppress("LongParameterList")
class SearchFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val pendingChats: MutableMap<Long, ChatModel>,
    private val messages: () -> Map<Long, List<MessageModel>>,
    private val resultHandler: Client.ResultHandler,
    private val getSenderDisplayName: (TdApi.Message) -> String,
    private val extractMessageTextForMessage: (TdApi.Message?) -> String,
    private val formatTime: (Long) -> String,
    private val addPublicSearchChat: (TdApi.Chat) -> Unit = { chat -> resultHandler.onResult(chat) },
) {
    fun searchChats(
        query: String,
        onResult: (List<ChatModel>) -> Unit,
    ) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            onResult(emptyList())
            return
        }
        val lowerQuery = trimmed.lowercase()
        val localMatched =
            synchronized(chatMap) {
                chatMap.values.filter {
                    it.title.lowercase().contains(lowerQuery) || it.lastMessage.lowercase().contains(lowerQuery)
                }
            }
        val client = tdClient()
        if (client == null) {
            onResult(localMatched)
            return
        }

        val collectedIds = LinkedHashSet<Long>()
        val searchPending = AtomicInteger(2)
        val searchDone = AtomicBoolean(false)

        fun proceedToResolve() {
            if (!searchDone.compareAndSet(false, true)) return
            val ids = synchronized(collectedIds) { collectedIds.toList() }
            if (ids.isEmpty()) {
                scope.launch(Dispatchers.Main) {
                    onResult(localMatched.take(MAX_SEARCH_RESULTS))
                }
                return
            }
            resolveChatsById(ids, localMatched, onResult)
        }

        val searchHandler =
            Client.ResultHandler { obj ->
                if (obj is TdApi.Chats) {
                    synchronized(collectedIds) {
                        for (id in obj.chatIds) {
                            collectedIds.add(id)
                        }
                    }
                }
                if (searchPending.decrementAndGet() == 0) proceedToResolve()
            }

        client.send(TdApi.SearchChats(trimmed, null, SEARCH_PAGE_LIMIT), searchHandler)
        client.send(TdApi.SearchChatsOnServer(trimmed, null, SEARCH_PAGE_LIMIT), searchHandler)
        scope.launch {
            delay(SEARCH_RESOLVE_TIMEOUT_MS)
            if (searchPending.get() > 0) proceedToResolve()
        }
    }

    fun getRecentlyOpenedChats(
        limit: Int = SEARCH_PAGE_LIMIT,
        onResult: (List<ChatModel>) -> Unit,
    ) {
        val clampedLimit = limit.coerceIn(1, MAX_SEARCH_RESULTS)
        val cachedChats = synchronized(chatMap) { chatMap.values.take(clampedLimit) }
        val client = tdClient()
        if (client == null) {
            onResult(cachedChats)
            return
        }
        client.send(TdApi.GetRecentlyOpenedChats(clampedLimit)) { obj ->
            if (obj !is TdApi.Chats || obj.chatIds.isEmpty()) {
                scope.launch(Dispatchers.Main) {
                    onResult(emptyList())
                }
                return@send
            }
            resolveChatsById(obj.chatIds.distinct().take(clampedLimit), emptyList(), onResult)
        }
    }

    fun addRecentlyFoundChat(chatId: Long) {
        if (chatId == 0L) return
        tdClient()?.send(TdApi.AddRecentlyFoundChat(chatId)) { }
    }

    private fun resolveChatsById(
        ids: List<Long>,
        localFallback: List<ChatModel>,
        onResult: (List<ChatModel>) -> Unit,
    ) {
        val pending = AtomicInteger(ids.size)
        val delivered = AtomicBoolean(false)
        val resolved = Collections.synchronizedList(mutableListOf<ChatModel>())

        fun finish() {
            if (delivered.compareAndSet(false, true)) {
                val combined =
                    (synchronized(resolved) { resolved.toList() } + localFallback)
                        .distinctBy { it.id }
                        .take(MAX_SEARCH_RESULTS)
                scope.launch(Dispatchers.Main) { onResult(combined) }
            }
        }

        for (id in ids) {
            val currentClient = tdClient()
            if (currentClient == null) {
                if (pending.decrementAndGet() == 0) finish()
                continue
            }
            currentClient.send(TdApi.GetChat(id)) { chatObj ->
                if (chatObj is TdApi.Chat) {
                    resultHandler.onResult(chatObj)
                    readStagedChat(chatObj.id)?.let { resolved.add(it) }
                }
                if (pending.decrementAndGet() == 0) finish()
            }
        }
        scope.launch {
            delay(SEARCH_RESOLVE_TIMEOUT_MS)
            if (pending.get() > 0) finish()
        }
    }

    private fun readStagedChat(chatId: Long): ChatModel? =
        synchronized(pendingChats) { pendingChats[chatId] }
            ?: synchronized(chatMap) { chatMap[chatId] }

    /**
     * Public-group search (Joe-requested Dec 9 2026: "properly search
     * for groups ... so it works fully"). [TdApi.SearchPublicChats]
     * finds public groups and channels by username and title — chats
     * the user is NOT in yet — which [searchChats] never sees (it only
     * covers the user's own chats). Each hit is resolved with GetChat
     * through the manager's own [onResult] path so it lands in chatMap
     * like any other chat, then the collected models go back on Main.
     * A 2 s fallback delivers whatever arrived, so a dropped GetChat
     * never leaves the search spinning.
     */
    fun searchPublicChats(
        query: String,
        onFound: (List<ChatModel>) -> Unit,
    ) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            onFound(emptyList())
            return
        }
        val client = tdClient()
        if (client == null) {
            onFound(emptyList())
            return
        }
        // typeFilter is null = all public chat types (this tdlib has
        // no Group filter — only Bot and Channel — so null is the only
        // way to include groups, which is what Joe asked for).
        client.send(TdApi.SearchPublicChats(trimmed, null)) { obj ->
            if (obj !is TdApi.Chats) {
                scope.launch(Dispatchers.Main) { onFound(emptyList()) }
                return@send
            }
            val ids = obj.chatIds
            if (ids.isEmpty()) {
                scope.launch(Dispatchers.Main) { onFound(emptyList()) }
                return@send
            }
            val pending = AtomicInteger(ids.size)
            val delivered = AtomicBoolean(false)
            val collected = Collections.synchronizedList(mutableListOf<ChatModel>())

            fun finish() {
                if (delivered.compareAndSet(false, true)) {
                    scope.launch(Dispatchers.Main) { onFound(collected.toList()) }
                }
            }
            for (id in ids) {
                tdClient()?.send(TdApi.GetChat(id)) { chatObj ->
                    if (chatObj is TdApi.Chat) {
                        addPublicSearchChat(chatObj)
                        // addOrUpdateChat stages the model in pendingChats
                        // and only flushes it to chatMap on the 120 ms
                        // batch job, so read the staged model here —
                        // chatMap will not have it yet.
                        val model =
                            synchronized(pendingChats) { pendingChats[id] }
                                ?: synchronized(chatMap) { chatMap[id] }
                        model?.let { collected.add(it) }
                    }
                    if (pending.decrementAndGet() == 0) finish()
                }
            }
            scope.launch {
                delay(2000)
                if (pending.get() > 0) finish()
            }
        }
    }

    fun searchContacts(
        query: String,
        onResult: (List<ChatModel>) -> Unit,
    ) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            onResult(emptyList())
            return
        }
        val lowerQuery = trimmed.lowercase()
        val localContacts =
            synchronized(chatMap) {
                chatMap.values.filter {
                    it.chatType == ChatType.DIRECT && (it.title.lowercase().contains(lowerQuery) || it.lastMessage.lowercase().contains(lowerQuery))
                }
            }
        val client = tdClient()
        if (client == null) {
            onResult(localContacts)
            return
        }

        val req = TdApi.SearchContacts(trimmed, SEARCH_PAGE_LIMIT)
        client.send(req) { obj ->
            if (obj !is TdApi.Users || obj.userIds.isEmpty()) {
                scope.launch(Dispatchers.Main) {
                    onResult(localContacts.take(MAX_SEARCH_RESULTS))
                }
                return@send
            }
            resolveContactUsers(obj.userIds.distinct(), localContacts, onResult)
        }
    }

    private fun resolveContactUsers(
        userIds: List<Long>,
        localContacts: List<ChatModel>,
        onResult: (List<ChatModel>) -> Unit,
    ) {
        val pending = AtomicInteger(userIds.size)
        val delivered = AtomicBoolean(false)
        val resolved = Collections.synchronizedList(mutableListOf<ChatModel>())

        fun finish() {
            if (delivered.compareAndSet(false, true)) {
                val combined =
                    (synchronized(resolved) { resolved.toList() } + localContacts)
                        .distinctBy { it.id }
                        .take(MAX_SEARCH_RESULTS)
                scope.launch(Dispatchers.Main) { onResult(combined) }
            }
        }

        for (userId in userIds) {
            val currentClient = tdClient()
            if (currentClient == null) {
                if (pending.decrementAndGet() == 0) finish()
                continue
            }
            currentClient.send(TdApi.GetUser(userId)) { userObj ->
                if (userObj is TdApi.User) {
                    resultHandler.onResult(userObj)
                }
            }
            currentClient.send(TdApi.CreatePrivateChat(userId, false)) { chatObj ->
                if (chatObj is TdApi.Chat) {
                    resultHandler.onResult(chatObj)
                    readStagedChat(chatObj.id)?.let { resolved.add(it) }
                }
                if (pending.decrementAndGet() == 0) finish()
            }
        }
        scope.launch {
            delay(SEARCH_RESOLVE_TIMEOUT_MS)
            if (pending.get() > 0) finish()
        }
    }

    fun searchMessages(
        query: String,
        offset: String = "",
        limit: Int = 20,
        attachmentFilter: SearchFilterPolicy.AttachmentFilter = SearchFilterPolicy.AttachmentFilter.ALL,
        minDate: Int = 0,
        maxDate: Int = 0,
        onResult: (totalCount: Int, results: List<MessageSearchResult>, nextOffset: String) -> Unit,
    ) {
        val trimmed = query.trim()
        if (!SearchFilterPolicy.canExecuteSearch(trimmed, attachmentFilter, null, minDate, maxDate)) {
            onResult(0, emptyList(), "")
            return
        }

        val client = tdClient()
        if (client == null) {
            val results = mutableListOf<MessageSearchResult>()
            val chatTitleMap = synchronized(chatMap) { chatMap.values.associate { it.id to it.title } }
            for ((cId, msgList) in messages()) {
                val chatTitle = chatTitleMap[cId] ?: "Chat #$cId"
                for (msg in msgList) {
                    if (SearchFilterPolicy.matchesOfflineMessage(msg, trimmed, attachmentFilter)) {
                        results.add(
                            MessageSearchResult(
                                messageId = msg.id,
                                chatId = msg.chatId,
                                chatTitle = chatTitle,
                                senderName = msg.senderName,
                                text = msg.text.ifBlank { msg.mediaCaption },
                                time = msg.time,
                                attachmentSummary = SearchFilterPolicy.offlineAttachmentSummary(msg),
                            ),
                        )
                    }
                }
            }
            val maxResults = results.take(50)
            onResult(maxResults.size, maxResults, "")
            return
        }

        val req =
            TdApi.SearchMessages().apply {
                this.chatList = null
                this.query = trimmed
                this.offset = offset
                this.limit = limit.coerceAtMost(50)
                this.filter = searchMessagesFilter(attachmentFilter)
                this.chatTypeFilter = null
                this.minDate = minDate
                this.maxDate = maxDate
            }

        client.send(req) { obj ->
            if (obj is TdApi.FoundMessages) {
                val nextOff = obj.nextOffset
                val total = obj.totalCount
                val chatTitleMap = synchronized(chatMap) { chatMap.values.associate { it.id to it.title } }
                val list =
                    obj.messages.map { msg ->
                        buildTdSearchResult(msg, chatTitleMap[msg.chatId] ?: "Chat #${msg.chatId}")
                    }
                scope.launch(Dispatchers.Main) {
                    onResult(total, list.take(50), nextOff)
                }
            } else {
                scope.launch(Dispatchers.Main) {
                    onResult(0, emptyList(), "")
                }
            }
        }
    }

    private fun searchMessagesFilter(filter: SearchFilterPolicy.AttachmentFilter): TdApi.SearchMessagesFilter? =
        when (filter) {
            SearchFilterPolicy.AttachmentFilter.ALL -> null
            SearchFilterPolicy.AttachmentFilter.MEDIA -> TdApi.SearchMessagesFilterPhotoAndVideo()
            SearchFilterPolicy.AttachmentFilter.FILES -> TdApi.SearchMessagesFilterDocument()
            SearchFilterPolicy.AttachmentFilter.LINKS -> TdApi.SearchMessagesFilterUrl()
            SearchFilterPolicy.AttachmentFilter.MUSIC -> TdApi.SearchMessagesFilterAudio()
            SearchFilterPolicy.AttachmentFilter.VOICE -> TdApi.SearchMessagesFilterVoiceNote()
        }

    private fun buildTdSearchResult(
        msg: TdApi.Message,
        chatTitle: String,
    ): MessageSearchResult {
        val dateMillis = msg.date.toLong() * 1000L
        return MessageSearchResult(
            messageId = msg.id,
            chatId = msg.chatId,
            chatTitle = chatTitle,
            senderName = getSenderDisplayName(msg),
            text = extractMessageTextForMessage(msg),
            time = formatTime(dateMillis),
            dateMillis = dateMillis,
            dateLabel = SearchFilterPolicy.formatCalendarDate(dateMillis),
            attachmentSummary = searchAttachmentSummary(msg.content),
        )
    }

    private fun searchAttachmentSummary(content: TdApi.MessageContent?): String =
        when (content) {
            is TdApi.MessagePhoto -> "📷 Photo"
            is TdApi.MessageVideo -> formatTimedAttachment("📹 Video", content.video.duration)
            is TdApi.MessageDocument -> formatDocumentAttachment(content.document)
            is TdApi.MessageAudio -> formatAudioAttachment(content.audio)
            is TdApi.MessageVoiceNote -> formatTimedAttachment("🎤 Voice note", content.voiceNote.duration)
            is TdApi.MessageAnimation -> "🎞️ GIF"
            is TdApi.MessageVideoNote -> "🎥 Video note"
            is TdApi.MessageText -> formatTextLinkAttachment(content)
            else -> ""
        }

    private fun formatTimedAttachment(
        prefix: String,
        durationSec: Int,
    ): String {
        val dur = SharedMediaPolicy.durationLabel(durationSec)
        return if (dur.isEmpty()) prefix else "$prefix · $dur"
    }

    private fun formatDocumentAttachment(doc: TdApi.Document): String {
        val size = SharedMediaPolicy.sizeLabel(doc.document.size)
        return listOf("📄 ${doc.fileName.ifBlank { "File" }}", size)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
    }

    private fun formatAudioAttachment(audio: TdApi.Audio): String {
        val label =
            listOf(audio.performer, audio.title)
                .filter { it.isNotBlank() }
                .joinToString(" — ")
                .ifBlank { audio.fileName }
                .ifBlank { "Audio" }
        return formatTimedAttachment("🎵 $label", audio.duration)
    }

    private fun formatTextLinkAttachment(content: TdApi.MessageText): String {
        val url = content.linkPreview?.url?.takeIf { it.isNotBlank() }
        return when {
            url != null -> "🔗 $url"
            SearchFilterPolicy.containsLink(content.text.text) -> "🔗 Link"
            else -> ""
        }
    }

    // =========================================================================
    // In-Chat Message Search
    // =========================================================================
    fun searchChatMessages(
        chatId: Long,
        query: String,
        onResult: (List<MessageSearchResult>) -> Unit,
    ) {
        searchChatMessagesFiltered(
            TelegramManager.ChatMessageSearchParams(chatId = chatId, query = query, limit = 50),
        ) { _, results, _ ->
            onResult(results)
        }
    }

    fun searchChatMessagesFiltered(
        params: TelegramManager.ChatMessageSearchParams,
        onResult: (totalCount: Int, results: List<MessageSearchResult>, nextFromMessageId: Long) -> Unit,
    ) {
        val trimmed = params.query.trim()
        if (!SearchFilterPolicy.canExecuteSearch(
                trimmed,
                params.attachmentFilter,
                params.senderUserId,
                params.minDate,
                params.maxDate,
            )
        ) {
            onResult(0, emptyList(), 0L)
            return
        }

        val client = tdClient()
        if (client == null) {
            val localMsgs = messages()[params.chatId].orEmpty()
            val chatTitleMap = synchronized(chatMap) { chatMap.values.associate { it.id to it.title } }
            val chatTitle = chatTitleMap[params.chatId] ?: "Chat"
            val matches =
                localMsgs.filter {
                    SearchFilterPolicy.matchesOfflineMessage(
                        it,
                        trimmed,
                        params.attachmentFilter,
                        params.senderNameFilter,
                    )
                }.map {
                    MessageSearchResult(
                        messageId = it.id,
                        chatId = it.chatId,
                        chatTitle = chatTitle,
                        senderName = it.senderName,
                        text = it.text.ifBlank { it.mediaCaption },
                        time = it.time,
                        attachmentSummary = SearchFilterPolicy.offlineAttachmentSummary(it),
                    )
                }.take(params.limit.coerceAtMost(50))
            onResult(matches.size, matches, 0L)
            return
        }

        if (params.maxDate > 0 && params.fromMessageId == 0L) {
            client.send(TdApi.GetChatMessageByDate(params.chatId, params.maxDate)) { anchorObj ->
                val anchorId = (anchorObj as? TdApi.Message)?.id ?: 0L
                sendTdChatMessageSearch(client, params.copy(fromMessageId = anchorId), trimmed, onResult)
            }
        } else {
            sendTdChatMessageSearch(client, params, trimmed, onResult)
        }
    }

    private fun sendTdChatMessageSearch(
        client: Client,
        params: TelegramManager.ChatMessageSearchParams,
        trimmed: String,
        onResult: (totalCount: Int, results: List<MessageSearchResult>, nextFromMessageId: Long) -> Unit,
    ) {
        val req =
            TdApi.SearchChatMessages().apply {
                this.chatId = params.chatId
                this.query = trimmed
                this.senderId = params.senderUserId?.let { TdApi.MessageSenderUser(it) }
                this.fromMessageId = params.fromMessageId
                this.offset = 0
                this.limit = params.limit.coerceAtMost(50)
                this.filter = searchMessagesFilter(params.attachmentFilter)
            }

        client.send(req) { obj ->
            if (obj is TdApi.FoundChatMessages) {
                val chatTitleMap = synchronized(chatMap) { chatMap.values.associate { it.id to it.title } }
                val chatTitle = chatTitleMap[params.chatId] ?: "Chat"
                val bounded =
                    obj.messages.filter { msg ->
                        (params.minDate <= 0 || msg.date >= params.minDate) &&
                            (params.maxDate <= 0 || msg.date <= params.maxDate)
                    }
                val list = bounded.map { msg -> buildTdSearchResult(msg, chatTitle) }
                val oldestDate = obj.messages.lastOrNull()?.date ?: 0
                val nextCursor =
                    if (params.minDate > 0 && oldestDate in 1 until params.minDate) {
                        0L
                    } else {
                        obj.nextFromMessageId
                    }
                scope.launch(Dispatchers.Main) {
                    onResult(obj.totalCount, list, nextCursor)
                }
            } else {
                scope.launch(Dispatchers.Main) {
                    onResult(0, emptyList(), 0L)
                }
            }
        }
    }

    fun findNextUnreadMention(
        chatId: Long,
        fromMessageId: Long = 0L,
        onResult: (Long?) -> Unit,
    ) = findNextUnreadFilteredMessage(
        chatId = chatId,
        fromMessageId = fromMessageId,
        filter = TdApi.SearchMessagesFilterUnreadMention(),
        offlinePredicate = { it.containsUnreadMention },
        onResult = onResult,
    )

    fun findNextUnreadReaction(
        chatId: Long,
        fromMessageId: Long = 0L,
        onResult: (Long?) -> Unit,
    ) = findNextUnreadFilteredMessage(
        chatId = chatId,
        fromMessageId = fromMessageId,
        filter = TdApi.SearchMessagesFilterUnreadReaction(),
        offlinePredicate = { it.unreadReactionCount > 0 },
        onResult = onResult,
    )

    private fun findNextUnreadFilteredMessage(
        chatId: Long,
        fromMessageId: Long,
        filter: TdApi.SearchMessagesFilter,
        offlinePredicate: (MessageModel) -> Boolean,
        onResult: (Long?) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult(findOfflineUnreadMessageId(messages()[chatId].orEmpty(), fromMessageId, offlinePredicate))
            return
        }
        val req =
            TdApi.SearchChatMessages().apply {
                this.chatId = chatId
                this.query = ""
                this.fromMessageId = fromMessageId
                this.offset = 0
                this.limit = 1
                this.filter = filter
            }
        client.send(req) { obj ->
            val msgId = (obj as? TdApi.FoundChatMessages)?.messages?.firstOrNull()?.id
            scope.launch(Dispatchers.Main) {
                onResult(msgId)
            }
        }
    }

    private companion object {
        const val SEARCH_PAGE_LIMIT = 20
        const val MAX_SEARCH_RESULTS = 50
        const val SEARCH_RESOLVE_TIMEOUT_MS = 2000L
    }
}

private fun findOfflineUnreadMessageId(
    localMessages: List<MessageModel>,
    fromMessageId: Long,
    predicate: (MessageModel) -> Boolean,
): Long? {
    val matching = localMessages.filter(predicate)
    val beforeCursor = if (fromMessageId != 0L) matching.lastOrNull { it.id < fromMessageId } else null
    return beforeCursor?.id ?: matching.lastOrNull()?.id
}
