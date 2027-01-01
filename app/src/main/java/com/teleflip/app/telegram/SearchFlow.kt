package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatSecondaryMetadata
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSearchResult
import com.teleflip.app.model.PublicUsernameLabel
import com.teleflip.app.model.SearchErrorReason
import com.teleflip.app.model.SearchFilterPolicy
import com.teleflip.app.model.SearchOutcome
import com.teleflip.app.model.SharedMediaPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume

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
    private val userCache: BoundedCache<Long, TdApi.User> = BoundedCache(DEFAULT_CACHE_LIMIT),
    private val chatIdToUserId: BoundedCache<Long, Long> = BoundedCache(DEFAULT_CACHE_LIMIT),
) {
    fun hasCachedChat(chatId: Long): Boolean = readStagedChat(chatId) != null

    fun searchChats(
        query: String,
        onResult: (SearchOutcome<ChatModel>) -> Unit,
    ) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            onResult(SearchOutcome.Success(emptyList()))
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
            onResult(SearchOutcome.Success(localMatched.take(MAX_SEARCH_RESULTS)))
            return
        }

        val collectedIds = LinkedHashSet<Long>()
        val searchPending = AtomicInteger(2)
        val searchDone = AtomicBoolean(false)
        val errorRef = AtomicReference<SearchErrorReason?>(null)

        fun proceedToResolve() {
            if (!searchDone.compareAndSet(false, true)) return
            val ids = synchronized(collectedIds) { collectedIds.toList() }
            if (ids.isEmpty()) {
                val outcome = buildChatOutcome(localMatched.take(MAX_SEARCH_RESULTS), errorRef.get())
                scope.launch(Dispatchers.Main) { onResult(outcome) }
                return
            }
            resolveChatsById(ids, localMatched, errorRef.get(), onResult = onResult)
        }

        val timeoutJob =
            scope.launch {
                delay(SEARCH_RESOLVE_TIMEOUT_MS)
                if (searchPending.get() > 0) {
                    errorRef.compareAndSet(null, SearchErrorReason.TIMEOUT)
                    proceedToResolve()
                }
            }

        val searchHandler =
            Client.ResultHandler { obj ->
                if (obj is TdApi.Chats) {
                    synchronized(collectedIds) {
                        for (id in obj.chatIds) {
                            collectedIds.add(id)
                        }
                    }
                } else {
                    errorRef.compareAndSet(null, toSearchErrorReason(obj))
                }
                if (searchPending.decrementAndGet() == 0) {
                    timeoutJob.cancel()
                    proceedToResolve()
                }
            }

        client.send(TdApi.SearchChats(trimmed, null, SEARCH_PAGE_LIMIT), searchHandler)
        client.send(TdApi.SearchChatsOnServer(trimmed, null, SEARCH_PAGE_LIMIT), searchHandler)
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
            resolveChatsById(obj.chatIds.distinct().take(clampedLimit), emptyList(), null) { outcome ->
                onResult(outcome.items)
            }
        }
    }

    fun getRecentlyFoundChats(
        limit: Int = SEARCH_PAGE_LIMIT,
        onResult: (List<ChatModel>) -> Unit,
    ) = fetchRecentlyFoundChats(
        limit = limit.coerceIn(1, MAX_SEARCH_RESULTS),
        client = tdClient(),
        scope = scope,
        resolveIds = { ids, cb -> resolveChatsById(ids, emptyList(), null) { cb(it.items) } },
        onResult = onResult,
    )

    fun addRecentlyFoundChat(chatId: Long) {
        if (chatId == 0L) return
        tdClient()?.send(TdApi.AddRecentlyFoundChat(chatId)) { }
    }

    fun removeRecentlyFoundChat(
        chatId: Long,
        onResult: ((Boolean) -> Unit)? = null,
    ) = sendOkTdRequest(tdClient(), scope, if (chatId == 0L) null else TdApi.RemoveRecentlyFoundChat(chatId), onResult)

    fun clearRecentlyFoundChats(onResult: ((Boolean) -> Unit)? = null) = sendOkTdRequest(tdClient(), scope, TdApi.ClearRecentlyFoundChats(), onResult)

    private fun resolveChatsById(
        ids: List<Long>,
        localFallback: List<ChatModel>,
        initialError: SearchErrorReason?,
        onChatLoaded: (TdApi.Chat) -> Unit = { chat -> resultHandler.onResult(chat) },
        onResult: (SearchOutcome<ChatModel>) -> Unit,
    ) {
        val uniqueIds = ids.distinct().take(MAX_SEARCH_RESULTS)
        val resolvedById = ConcurrentHashMap<Long, ChatModel>()
        val missingIds = mutableListOf<Long>()
        for (id in uniqueIds) {
            val cached = readStagedChat(id)
            if (cached != null) {
                resolvedById[id] = cached
            } else {
                missingIds.add(id)
            }
        }
        if (missingIds.isEmpty()) {
            val combined = combineOrderedChats(uniqueIds, resolvedById, localFallback, MAX_SEARCH_RESULTS)
            val outcome = buildChatOutcome(combined, initialError)
            scope.launch(Dispatchers.Main) { onResult(outcome) }
            return
        }
        runBoundedSearchBatch(
            scope = scope,
            missingIds = missingIds,
            initialError = initialError,
            fetchOne = { id, errorRef -> fetchSingleChatForSearch(id, onChatLoaded, resolvedById, errorRef) },
            onFinished = { error ->
                val combined = combineOrderedChats(uniqueIds, resolvedById, localFallback, MAX_SEARCH_RESULTS)
                onResult(buildChatOutcome(combined, error))
            },
        )
    }

    private suspend fun fetchSingleChatForSearch(
        id: Long,
        onChatLoaded: (TdApi.Chat) -> Unit,
        resolvedById: ConcurrentHashMap<Long, ChatModel>,
        errorRef: AtomicReference<SearchErrorReason?>,
    ) {
        val currentClient = tdClient() ?: return
        val chatObj =
            suspendCancellableCoroutine<TdApi.Object> { cont ->
                currentClient.send(TdApi.GetChat(id)) { obj ->
                    if (cont.isActive) {
                        cont.resume(obj)
                    }
                }
            }
        if (chatObj is TdApi.Chat) {
            onChatLoaded(chatObj)
            readStagedChat(chatObj.id)?.let { resolvedById[id] = it }
        } else {
            errorRef.compareAndSet(null, toSearchErrorReason(chatObj))
        }
    }

    private fun readStagedChat(chatId: Long): ChatModel? =
        synchronized(pendingChats) { pendingChats[chatId] }
            ?: synchronized(chatMap) { chatMap[chatId] }

    private fun findCachedDirectChat(userId: Long): ChatModel? {
        val directHit = readStagedChat(userId)?.takeIf { it.chatType == ChatType.DIRECT && !it.isSecretChat }
        if (directHit != null) return directHit
        val pendingHit =
            synchronized(pendingChats) {
                pendingChats.values.firstOrNull { chat ->
                    chat.chatType == ChatType.DIRECT && !chat.isSecretChat && chatIdToUserId[chat.id] == userId
                }
            }
        return pendingHit
            ?: synchronized(chatMap) {
                chatMap.values.firstOrNull { chat ->
                    chat.chatType == ChatType.DIRECT && !chat.isSecretChat && chatIdToUserId[chat.id] == userId
                }
            }
    }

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
        onFound: (SearchOutcome<ChatModel>) -> Unit,
    ) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            onFound(SearchOutcome.Success(emptyList()))
            return
        }
        val client = tdClient()
        if (client == null) {
            onFound(SearchOutcome.Success(emptyList()))
            return
        }
        val requestHandled = AtomicBoolean(false)
        val requestTimeout =
            scope.launch {
                delay(SEARCH_RESOLVE_TIMEOUT_MS)
                if (requestHandled.compareAndSet(false, true)) {
                    scope.launch(Dispatchers.Main) { onFound(SearchOutcome.Failure(SearchErrorReason.TIMEOUT)) }
                }
            }
        // typeFilter is null = all public chat types (this tdlib has
        // no Group filter — only Bot and Channel — so null is the only
        // way to include groups, which is what Joe asked for).
        client.send(TdApi.SearchPublicChats(trimmed, null)) { obj ->
            if (!requestHandled.compareAndSet(false, true)) return@send
            requestTimeout.cancel()
            if (obj !is TdApi.Chats) {
                val reason = toSearchErrorReason(obj)
                scope.launch(Dispatchers.Main) { onFound(SearchOutcome.Failure(reason)) }
                return@send
            }
            val ids = obj.chatIds
            if (ids.isEmpty()) {
                scope.launch(Dispatchers.Main) { onFound(SearchOutcome.Success(emptyList())) }
                return@send
            }
            resolveChatsById(
                ids = ids.distinct().take(MAX_SEARCH_RESULTS),
                localFallback = emptyList(),
                initialError = null,
                onChatLoaded = addPublicSearchChat,
                onResult = onFound,
            )
        }
    }

    fun searchContacts(
        query: String,
        onResult: (SearchOutcome<ChatModel>) -> Unit,
    ) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            onResult(SearchOutcome.Success(emptyList()))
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
            onResult(SearchOutcome.Success(localContacts.take(MAX_SEARCH_RESULTS)))
            return
        }

        val requestHandled = AtomicBoolean(false)
        val requestTimeout =
            scope.launch {
                delay(SEARCH_RESOLVE_TIMEOUT_MS)
                if (requestHandled.compareAndSet(false, true)) {
                    val outcome = buildChatOutcome(localContacts.take(MAX_SEARCH_RESULTS), SearchErrorReason.TIMEOUT)
                    scope.launch(Dispatchers.Main) { onResult(outcome) }
                }
            }

        val req = TdApi.SearchContacts(trimmed, SEARCH_PAGE_LIMIT)
        client.send(req) { obj ->
            if (!requestHandled.compareAndSet(false, true)) return@send
            requestTimeout.cancel()
            if (obj !is TdApi.Users) {
                val outcome = buildChatOutcome(localContacts.take(MAX_SEARCH_RESULTS), toSearchErrorReason(obj))
                scope.launch(Dispatchers.Main) { onResult(outcome) }
                return@send
            }
            if (obj.userIds.isEmpty()) {
                scope.launch(Dispatchers.Main) {
                    onResult(SearchOutcome.Success(localContacts.take(MAX_SEARCH_RESULTS)))
                }
                return@send
            }
            resolveContactUsers(obj.userIds.distinct(), localContacts, onResult)
        }
    }

    private fun resolveContactUsers(
        userIds: List<Long>,
        localContacts: List<ChatModel>,
        onResult: (SearchOutcome<ChatModel>) -> Unit,
    ) {
        val uniqueUserIds = userIds.distinct().take(MAX_SEARCH_RESULTS)
        val resolvedById = ConcurrentHashMap<Long, ChatModel>()
        val missingUserIds = mutableListOf<Long>()
        for (userId in uniqueUserIds) {
            val cachedChat = findCachedDirectChat(userId)
            if (cachedChat != null) {
                resolvedById[userId] = cachedChat
            } else {
                val cachedUser = userCache[userId]
                if (cachedUser != null) {
                    resolvedById[userId] = buildContactPreviewChat(cachedUser)
                } else {
                    missingUserIds.add(userId)
                }
            }
        }
        if (missingUserIds.isEmpty()) {
            val combined = combineOrderedChats(uniqueUserIds, resolvedById, localContacts, MAX_SEARCH_RESULTS)
            val outcome = buildChatOutcome(combined, null)
            scope.launch(Dispatchers.Main) { onResult(outcome) }
            return
        }
        runBoundedSearchBatch(
            scope = scope,
            missingIds = missingUserIds,
            initialError = null,
            fetchOne = { userId, errorRef -> fetchSingleContactUserForSearch(userId, resolvedById, errorRef) },
            onFinished = { error ->
                val combined = combineOrderedChats(uniqueUserIds, resolvedById, localContacts, MAX_SEARCH_RESULTS)
                onResult(buildChatOutcome(combined, error))
            },
        )
    }

    private suspend fun fetchSingleContactUserForSearch(
        userId: Long,
        resolvedById: ConcurrentHashMap<Long, ChatModel>,
        errorRef: AtomicReference<SearchErrorReason?>,
    ) {
        val currentClient = tdClient() ?: return
        val userObj =
            suspendCancellableCoroutine<TdApi.Object> { cont ->
                currentClient.send(TdApi.GetUser(userId)) { obj ->
                    if (cont.isActive) {
                        cont.resume(obj)
                    }
                }
            }
        if (userObj is TdApi.User) {
            resultHandler.onResult(userObj)
            resolvedById[userId] = findCachedDirectChat(userId) ?: buildContactPreviewChat(userObj)
        } else {
            errorRef.compareAndSet(null, toSearchErrorReason(userObj))
        }
    }

    fun searchMessages(
        query: String,
        offset: String = "",
        limit: Int = 20,
        attachmentFilter: SearchFilterPolicy.AttachmentFilter = SearchFilterPolicy.AttachmentFilter.ALL,
        minDate: Int = 0,
        maxDate: Int = 0,
        onResult: (SearchOutcome<MessageSearchResult>) -> Unit,
    ) {
        val trimmed = query.trim()
        if (!SearchFilterPolicy.canExecuteSearch(trimmed, attachmentFilter, null, minDate, maxDate)) {
            onResult(SearchOutcome.Success(emptyList(), totalCount = 0, nextOffset = ""))
            return
        }

        val client = tdClient()
        if (client == null) {
            val chatTitleMap = synchronized(chatMap) { chatMap.values.associate { it.id to it.title } }
            val maxResults = collectOfflineMessageMatches(messages(), chatTitleMap, trimmed, attachmentFilter)
            onResult(SearchOutcome.Success(maxResults, totalCount = maxResults.size, nextOffset = ""))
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

        val delivered = AtomicBoolean(false)
        val timeoutJob =
            scope.launch {
                delay(SEARCH_RESOLVE_TIMEOUT_MS)
                if (delivered.compareAndSet(false, true)) {
                    scope.launch(Dispatchers.Main) { onResult(SearchOutcome.Failure(SearchErrorReason.TIMEOUT)) }
                }
            }

        client.send(req) { obj ->
            if (!delivered.compareAndSet(false, true)) return@send
            timeoutJob.cancel()
            val outcome =
                if (obj is TdApi.FoundMessages) {
                    val chatTitleMap = synchronized(chatMap) { chatMap.values.associate { it.id to it.title } }
                    val list =
                        obj.messages.map { msg ->
                            buildTdSearchResult(msg, chatTitleMap[msg.chatId] ?: "Chat #${msg.chatId}")
                        }
                    SearchOutcome.Success(
                        items = list.take(50),
                        totalCount = obj.totalCount,
                        nextOffset = obj.nextOffset,
                    )
                } else {
                    SearchOutcome.Failure(toSearchErrorReason(obj))
                }
            scope.launch(Dispatchers.Main) { onResult(outcome) }
        }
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
        ) { outcome ->
            onResult(outcome.items)
        }
    }

    fun searchChatMessagesFiltered(
        params: TelegramManager.ChatMessageSearchParams,
        onResult: (SearchOutcome<MessageSearchResult>) -> Unit,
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
            onResult(SearchOutcome.Success(emptyList(), totalCount = 0, nextFromMessageId = 0L))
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
            onResult(SearchOutcome.Success(matches, totalCount = matches.size, nextFromMessageId = 0L))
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
        onResult: (SearchOutcome<MessageSearchResult>) -> Unit,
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

        val delivered = AtomicBoolean(false)
        val timeoutJob =
            scope.launch {
                delay(SEARCH_RESOLVE_TIMEOUT_MS)
                if (delivered.compareAndSet(false, true)) {
                    scope.launch(Dispatchers.Main) { onResult(SearchOutcome.Failure(SearchErrorReason.TIMEOUT)) }
                }
            }

        client.send(req) { obj ->
            if (!delivered.compareAndSet(false, true)) return@send
            timeoutJob.cancel()
            val outcome =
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
                    SearchOutcome.Success(
                        items = list,
                        totalCount = obj.totalCount,
                        nextFromMessageId = nextCursor,
                    )
                } else {
                    SearchOutcome.Failure(toSearchErrorReason(obj))
                }
            scope.launch(Dispatchers.Main) { onResult(outcome) }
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
        const val DEFAULT_CACHE_LIMIT = 2048
    }
}

private const val MAX_CONCURRENT_SEARCH_RPCS = 6
private const val BATCH_RESOLVE_TIMEOUT_MS = 2000L

private fun fetchRecentlyFoundChats(
    limit: Int,
    client: Client?,
    scope: CoroutineScope,
    resolveIds: (List<Long>, (List<ChatModel>) -> Unit) -> Unit,
    onResult: (List<ChatModel>) -> Unit,
) {
    if (client == null) {
        onResult(emptyList())
        return
    }
    client.send(TdApi.SearchChats("", null, limit)) { obj ->
        if (obj !is TdApi.Chats || obj.chatIds.isEmpty()) {
            scope.launch(Dispatchers.Main) { onResult(emptyList()) }
            return@send
        }
        resolveIds(obj.chatIds.distinct().take(limit), onResult)
    }
}

private fun sendOkTdRequest(
    client: Client?,
    scope: CoroutineScope,
    request: TdApi.Function<TdApi.Ok>?,
    onResult: ((Boolean) -> Unit)?,
) {
    if (client == null || request == null) {
        onResult?.invoke(false)
        return
    }
    client.send(request) { obj ->
        val ok = obj is TdApi.Ok
        if (onResult != null) {
            scope.launch(Dispatchers.Main) { onResult(ok) }
        }
    }
}

private fun runBoundedSearchBatch(
    scope: CoroutineScope,
    missingIds: List<Long>,
    initialError: SearchErrorReason?,
    fetchOne: suspend (Long, AtomicReference<SearchErrorReason?>) -> Unit,
    onFinished: (SearchErrorReason?) -> Unit,
) {
    val pending = AtomicInteger(missingIds.size)
    val delivered = AtomicBoolean(false)
    val errorRef = AtomicReference<SearchErrorReason?>(initialError)
    var fetchJob: Job? = null

    fun finish() {
        if (delivered.compareAndSet(false, true)) {
            fetchJob?.cancel()
            val error = errorRef.get()
            scope.launch(Dispatchers.Main) { onFinished(error) }
        }
    }

    val timeoutJob =
        scope.launch {
            delay(BATCH_RESOLVE_TIMEOUT_MS)
            if (pending.get() > 0) {
                errorRef.compareAndSet(null, SearchErrorReason.TIMEOUT)
                finish()
            }
        }

    val semaphore = Semaphore(MAX_CONCURRENT_SEARCH_RPCS)
    fetchJob =
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            for (id in missingIds) {
                launch(start = CoroutineStart.UNDISPATCHED) {
                    semaphore.withPermit {
                        fetchOne(id, errorRef)
                    }
                    if (pending.decrementAndGet() == 0) {
                        timeoutJob.cancel()
                        finish()
                    }
                }
            }
        }
}

private fun combineOrderedChats(
    orderedIds: List<Long>,
    resolvedById: Map<Long, ChatModel>,
    localFallback: List<ChatModel>,
    maxResults: Int,
): List<ChatModel> =
    (orderedIds.mapNotNull { resolvedById[it] } + localFallback)
        .distinctBy { it.id }
        .take(maxResults)

private fun buildContactPreviewChat(user: TdApi.User): ChatModel {
    val fullName = listOfNotNull(user.firstName, user.lastName).joinToString(" ").trim()
    val username = user.usernames?.activeUsernames?.firstOrNull()?.takeIf { it.isNotBlank() }
    val title =
        when {
            fullName.isNotBlank() -> fullName
            username != null -> "@$username"
            !user.phoneNumber.isNullOrBlank() -> user.phoneNumber
            else -> "User #${user.id}"
        }
    val letters =
        title.split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .map { it.first().uppercaseChar() }
            .joinToString("")
            .ifEmpty { "TG" }
    val smallPhoto = user.profilePhoto?.small
    val avatarPath =
        smallPhoto?.local?.takeIf { it.isDownloadingCompleted && it.path.isNotBlank() }?.path
    return ChatModel(
        id = user.id,
        title = title,
        lastMessage = "",
        time = "",
        unreadCount = 0,
        chatType = ChatType.DIRECT,
        avatarLetters = letters,
        avatarPath = avatarPath,
        avatarFileId = smallPhoto?.id ?: 0,
        isPremium = user.isPremium,
        secondaryMetadata =
            ChatSecondaryMetadata(
                isVerified = user.verificationStatus?.isVerified ?: false,
                isBot = user.type is TdApi.UserTypeBot,
                isContact = user.isContact,
                isMutualContact = user.isMutualContact,
                publicUsername = PublicUsernameLabel.normalize(user.usernames?.activeUsernames),
            ).orNullIfEmpty(),
    )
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

private fun findOfflineUnreadMessageId(
    localMessages: List<MessageModel>,
    fromMessageId: Long,
    predicate: (MessageModel) -> Boolean,
): Long? {
    val matching = localMessages.filter(predicate)
    val beforeCursor = if (fromMessageId != 0L) matching.lastOrNull { it.id < fromMessageId } else null
    return beforeCursor?.id ?: matching.lastOrNull()?.id
}

private fun toSearchErrorReason(obj: TdApi.Object?): SearchErrorReason =
    if (obj is TdApi.Error) {
        SearchErrorReason.fromTdError(obj.code, obj.message)
    } else {
        SearchErrorReason.SERVER_ERROR
    }

private fun buildChatOutcome(
    items: List<ChatModel>,
    error: SearchErrorReason?,
): SearchOutcome<ChatModel> =
    when {
        error == null -> SearchOutcome.Success(items)
        items.isNotEmpty() -> SearchOutcome.Partial(items, error)
        else -> SearchOutcome.Failure(error)
    }

private fun collectOfflineMessageMatches(
    allMessages: Map<Long, List<MessageModel>>,
    chatTitleMap: Map<Long, String>,
    trimmed: String,
    attachmentFilter: SearchFilterPolicy.AttachmentFilter,
): List<MessageSearchResult> {
    val results = mutableListOf<MessageSearchResult>()
    for ((cId, msgList) in allMessages) {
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
    return results.take(50)
}
