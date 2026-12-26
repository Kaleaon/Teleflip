// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.LiveMessageRetentionPolicy
import com.teleflip.app.model.MemoryTrimPolicy
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageReactionSummary
import com.teleflip.app.model.SavedMessagesFilter
import com.teleflip.app.model.SavedMessagesPolicy
import com.teleflip.app.model.SavedMessagesTagModel
import com.teleflip.app.model.SavedMessagesTopicKind
import com.teleflip.app.model.SavedMessagesTopicModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * TDLib Saved Messages 2.0 flow: topics (`LoadSavedMessagesTopics`,
 * `UpdateSavedMessagesTopic`, `ToggleSavedMessagesTopicIsPinned`),
 * topic-scoped history (`GetSavedMessagesTopicHistory`), emoji tags
 * (`GetSavedMessagesTags`, `UpdateSavedMessagesTags`,
 * `SetSavedMessagesTagLabel`), and filtered search
 * (`SearchSavedMessages`).
 *
 * Scoped topic/search message lists stay completely isolated from the
 * whole-chat `_messages` map so switching topics or filters never
 * overwrites or corrupts cached whole-chat history.
 */
class SavedMessagesFlow(
    private val scope: CoroutineScope,
    private val hasClient: () -> Boolean,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val toMessageModel: (TdApi.Message) -> MessageModel,
    private val extractMessageText: (TdApi.Message) -> String,
    private val formatTime: (Long) -> String,
    private val reportOperationError: (String) -> Unit,
    private val topicFlushDelayMs: Long = DEFAULT_TOPIC_FLUSH_DELAY_MS,
) {
    private val _topics = MutableStateFlow<List<SavedMessagesTopicModel>>(emptyList())
    val topics: StateFlow<List<SavedMessagesTopicModel>> = _topics.asStateFlow()

    private val _topicCount = MutableStateFlow(0)
    val topicCount: StateFlow<Int> = _topicCount.asStateFlow()

    private val _tagsByTopic = MutableStateFlow<Map<Long, List<SavedMessagesTagModel>>>(emptyMap())
    val tagsByTopic: StateFlow<Map<Long, List<SavedMessagesTagModel>>> = _tagsByTopic.asStateFlow()

    private val _activeFilter = MutableStateFlow(SavedMessagesFilter())
    val activeFilter: StateFlow<SavedMessagesFilter> = _activeFilter.asStateFlow()

    private val _scopedMessages = MutableStateFlow<List<MessageModel>>(emptyList())
    val scopedMessages: StateFlow<List<MessageModel>> = _scopedMessages.asStateFlow()

    private val topicHistoryCache = BoundedCache<Long, List<MessageModel>>(MAX_CACHED_TOPICS)
    private val resolvedSourceChatTitles = BoundedCache<Long, String>(MAX_CACHED_SOURCE_TITLES)
    private val sourceChatTitleSemaphore = Semaphore(MAX_CONCURRENT_SOURCE_CHAT_LOOKUPS)
    private val inFlightSourceChatLookups = Collections.synchronizedSet(HashSet<Long>())

    private val topicsLock = Any()
    private val topicMap = LinkedHashMap<Long, SavedMessagesTopicModel>()
    private var topicsDirty = false
    private var topicFlushJob: Job? = null

    internal val sortTopicsInvocations = AtomicInteger(0)

    @Volatile
    var savedMessagesChatId: Long = 0L
        private set

    @Volatile
    private var searchNextFromMessageId: Long = 0L

    fun recordSavedMessagesChatId(chatId: Long) {
        if (chatId != 0L) {
            savedMessagesChatId = chatId
        }
    }

    fun isSavedMessagesChat(
        chatId: Long,
        currentUserId: Long?,
    ): Boolean = chatId != 0L && (chatId == savedMessagesChatId || (currentUserId != null && chatId == currentUserId))

    fun setActiveFilter(filter: SavedMessagesFilter) {
        val previous = _activeFilter.value
        if (previous.isTopicActive &&
            (previous.topicId != filter.topicId || filter.isTagOrQueryActive)
        ) {
            trimCachedTopicToInactive(previous.topicId)
        }
        _activeFilter.value = filter
        searchNextFromMessageId = 0L
        _scopedMessages.value =
            if (filter.isTopicActive && !filter.isTagOrQueryActive) {
                topicHistoryCache[filter.topicId].orEmpty()
            } else {
                emptyList()
            }
    }

    fun clearActiveFilter() {
        val previous = _activeFilter.value
        if (previous.isTopicActive) {
            trimCachedTopicToInactive(previous.topicId)
        }
        _activeFilter.value = SavedMessagesFilter()
        searchNextFromMessageId = 0L
        _scopedMessages.value = emptyList()
    }

    fun clearTagAndQueryFilter(): SavedMessagesFilter {
        val current = _activeFilter.value
        val updated =
            SavedMessagesFilter(
                topicId = current.topicId,
                topicTitle = current.topicTitle,
            )
        setActiveFilter(updated)
        return updated
    }

    fun loadTopics(
        limit: Int = DEFAULT_TOPICS_LIMIT,
        onResult: ((List<SavedMessagesTopicModel>, String?) -> Unit)? = null,
    ) {
        if (!hasClient()) {
            onResult?.invoke(_topics.value, TelegramCallbackErrors.notInitialized("SavedMessagesFlow"))
            return
        }
        scope.launch {
            val error =
                try {
                    val res = sendQuery(TdApi.LoadSavedMessagesTopics(limit))
                    if (res is TdApi.Error && res.code != 404) {
                        res.message ?: "Could not load Saved Messages topics"
                    } else {
                        null
                    }
                } catch (e: Exception) {
                    if (e.message?.contains("404") == true) {
                        null
                    } else {
                        e.message ?: "Could not load Saved Messages topics"
                    }
                }
            flushPendingTopics(allowExit = false)
            withContext(Dispatchers.Main) {
                onResult?.invoke(_topics.value, error)
            }
        }
    }

    fun applyTopicUpdate(update: TdApi.UpdateSavedMessagesTopic) {
        val tdTopic = update.topic ?: return
        val model = mapTdTopic(tdTopic, chatMap, resolvedSourceChatTitles, extractMessageText, formatTime)
        synchronized(topicsLock) {
            if (model.order == 0L) {
                topicMap.remove(model.topicId)
            } else {
                topicMap[model.topicId] = model
            }
            topicsDirty = true
            scheduleTopicFlushLocked()
        }
        if (model.kind == SavedMessagesTopicKind.SAVED_FROM_CHAT &&
            model.sourceChatId != 0L &&
            model.title.startsWith(FALLBACK_CHAT_PREFIX)
        ) {
            resolveSourceChatTitleAsync(model.sourceChatId)
        }
        if (_activeFilter.value.topicId == model.topicId && model.title.isNotBlank()) {
            _activeFilter.update { it.copy(topicTitle = model.title) }
        }
    }

    fun applyTopicCountUpdate(update: TdApi.UpdateSavedMessagesTopicCount) {
        _topicCount.value = update.topicCount.coerceAtLeast(0)
    }

    fun applyTagsUpdate(update: TdApi.UpdateSavedMessagesTags) {
        val mapped = mapTdTags(update.tags)
        _tagsByTopic.update { current ->
            putBoundedTags(
                current = current,
                topicId = update.savedMessagesTopicId,
                tags = mapped,
                activeTopicId = _activeFilter.value.topicId,
                maxEntries = MAX_CACHED_TAG_TOPICS,
            )
        }
        syncActiveFilterTagLabel(mapped)
    }

    fun loadTags(
        topicId: Long = SavedMessagesPolicy.ALL_SAVED_TOPIC_ID,
        onResult: ((List<SavedMessagesTagModel>, String?) -> Unit)? = null,
    ) {
        if (!hasClient()) {
            onResult?.invoke(_tagsByTopic.value[topicId].orEmpty(), TelegramCallbackErrors.notInitialized("SavedMessagesFlow"))
            return
        }
        scope.launch {
            var error: String? = null
            val tags =
                try {
                    when (val res = sendQuery(TdApi.GetSavedMessagesTags(topicId))) {
                        is TdApi.SavedMessagesTags -> {
                            val mapped = mapTdTags(res)
                            _tagsByTopic.update { current ->
                                putBoundedTags(
                                    current = current,
                                    topicId = topicId,
                                    tags = mapped,
                                    activeTopicId = _activeFilter.value.topicId,
                                    maxEntries = MAX_CACHED_TAG_TOPICS,
                                )
                            }
                            syncActiveFilterTagLabel(mapped)
                            mapped
                        }
                        is TdApi.Error -> {
                            error = formatTagError(res.message)
                            _tagsByTopic.value[topicId].orEmpty()
                        }
                        else -> _tagsByTopic.value[topicId].orEmpty()
                    }
                } catch (e: Exception) {
                    error = formatTagError(e.message)
                    _tagsByTopic.value[topicId].orEmpty()
                }
            withContext(Dispatchers.Main) {
                onResult?.invoke(tags, error)
            }
        }
    }

    fun setTagLabel(
        reactionKey: String,
        label: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val reactionType = ReactionMapper.toTdReactionType(reactionKey)
        if (!hasClient() || reactionType == null) {
            val msg = if (reactionType == null) "Unsupported tag reaction" else TelegramCallbackErrors.notInitialized("SavedMessagesFlow")
            onResult(false, msg)
            return
        }
        val cleanLabel = label.trim().take(SavedMessagesPolicy.MAX_TAG_LABEL_LENGTH)
        scope.launch {
            val (ok, err) =
                try {
                    when (val res = sendQuery(TdApi.SetSavedMessagesTagLabel(reactionType, cleanLabel))) {
                        is TdApi.Ok -> {
                            updateCachedTagLabel(reactionKey, cleanLabel)
                            true to null
                        }
                        is TdApi.Error -> false to formatTagError(res.message)
                        else -> false to "Could not update tag label"
                    }
                } catch (e: Exception) {
                    false to formatTagError(e.message)
                }
            withContext(Dispatchers.Main) {
                onResult(ok, err)
            }
        }
    }

    fun toggleTopicPin(
        topicId: Long,
        currentPinned: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (!hasClient()) {
            onResult(currentPinned, TelegramCallbackErrors.notInitialized("SavedMessagesFlow"))
            return
        }
        val targetPinned = !currentPinned
        flushPendingTopics(allowExit = false)
        val previous = _topics.value
        val optimistic =
            synchronized(topicsLock) {
                topicMap[topicId]?.let { topicMap[topicId] = it.copy(isPinned = targetPinned) }
                SavedMessagesPolicy.sortTopics(
                    previous.map { if (it.topicId == topicId) it.copy(isPinned = targetPinned) else it },
                )
            }
        _topics.value = optimistic
        scope.launch {
            val (finalPinned, error) =
                try {
                    when (val res = sendQuery(TdApi.ToggleSavedMessagesTopicIsPinned(topicId, targetPinned))) {
                        is TdApi.Ok -> targetPinned to null
                        is TdApi.Error -> {
                            revertTopicPin(topicId, currentPinned, previous)
                            currentPinned to (res.message ?: "Could not update pin state")
                        }
                        else -> {
                            revertTopicPin(topicId, currentPinned, previous)
                            currentPinned to "Could not update pin state"
                        }
                    }
                } catch (e: Exception) {
                    revertTopicPin(topicId, currentPinned, previous)
                    currentPinned to (e.message ?: "Could not update pin state")
                }
            withContext(Dispatchers.Main) {
                onResult(finalPinned, error)
            }
        }
    }

    fun loadTopicHistory(
        topicId: Long,
        fromMessageId: Long = 0L,
        limit: Int = DEFAULT_HISTORY_LIMIT,
        onResult: ((List<MessageModel>, String?) -> Unit)? = null,
    ) {
        if (!hasClient()) {
            onResult?.invoke(topicHistoryCache[topicId].orEmpty(), TelegramCallbackErrors.notInitialized("SavedMessagesFlow"))
            return
        }
        scope.launch {
            var error: String? = null
            val merged =
                try {
                    when (val res = sendQuery(TdApi.GetSavedMessagesTopicHistory(topicId, fromMessageId, 0, limit))) {
                        is TdApi.Messages -> {
                            val page = res.messages.orEmpty().reversed().map { toMessageModel(it) }
                            val existing = if (fromMessageId == 0L) emptyList() else topicHistoryCache[topicId].orEmpty()
                            val activeFilter = _activeFilter.value
                            val isActive = activeFilter.topicId == topicId && !activeFilter.isTagOrQueryActive
                            val retained = mergeAndTrimMessages(existing = existing, page = page, isActive = isActive)
                            topicHistoryCache[topicId] = retained
                            if (isActive) {
                                _scopedMessages.value = retained
                            }
                            retained
                        }
                        is TdApi.Error -> {
                            error = res.message ?: "Could not load topic history"
                            topicHistoryCache[topicId].orEmpty()
                        }
                        else -> topicHistoryCache[topicId].orEmpty()
                    }
                } catch (e: Exception) {
                    error = e.message ?: "Could not load topic history"
                    topicHistoryCache[topicId].orEmpty()
                }
            withContext(Dispatchers.Main) {
                onResult?.invoke(merged, error)
            }
        }
    }

    fun searchSavedMessages(
        topicId: Long = SavedMessagesPolicy.ALL_SAVED_TOPIC_ID,
        tagKey: String? = null,
        query: String = "",
        fromMessageId: Long = 0L,
        limit: Int = DEFAULT_HISTORY_LIMIT,
        onResult: ((List<MessageModel>, Long, String?) -> Unit)? = null,
    ) {
        if (!hasClient()) {
            onResult?.invoke(emptyList(), 0L, TelegramCallbackErrors.notInitialized("SavedMessagesFlow"))
            return
        }
        val reactionType = tagKey?.takeIf { it.isNotBlank() }?.let { ReactionMapper.toTdReactionType(it) }
        scope.launch {
            var error: String? = null
            var nextId = 0L
            val results =
                try {
                    val req = TdApi.SearchSavedMessages(topicId, reactionType, query.trim(), fromMessageId, 0, limit)
                    when (val res = sendQuery(req)) {
                        is TdApi.FoundChatMessages -> {
                            nextId = res.nextFromMessageId
                            searchNextFromMessageId = nextId
                            val page = res.messages.orEmpty().reversed().map { toMessageModel(it) }
                            val existing = if (fromMessageId == 0L) emptyList() else _scopedMessages.value
                            val isActive = matchesActiveSearch(_activeFilter.value, topicId, tagKey, query)
                            val retained = mergeAndTrimMessages(existing = existing, page = page, isActive = isActive)
                            if (isActive) {
                                _scopedMessages.value = retained
                            }
                            retained
                        }
                        is TdApi.Error -> {
                            error = formatTagError(res.message)
                            _scopedMessages.value
                        }
                        else -> _scopedMessages.value
                    }
                } catch (e: Exception) {
                    error = formatTagError(e.message)
                    _scopedMessages.value
                }
            withContext(Dispatchers.Main) {
                onResult?.invoke(results, nextId, error)
            }
        }
    }

    fun loadOlderScopedMessages(oldestMessageId: Long) {
        val filter = _activeFilter.value
        if (!filter.isActive) return
        if (filter.isTagOrQueryActive) {
            val cursor = if (searchNextFromMessageId != 0L) searchNextFromMessageId else oldestMessageId
            if (cursor != 0L) {
                searchSavedMessages(
                    topicId = filter.topicId,
                    tagKey = filter.tagKey,
                    query = filter.query,
                    fromMessageId = cursor,
                )
            }
        } else if (filter.isTopicActive && oldestMessageId != 0L) {
            loadTopicHistory(topicId = filter.topicId, fromMessageId = oldestMessageId)
        }
    }

    fun findScopedMessage(messageId: Long): MessageModel? = _scopedMessages.value.find { it.id == messageId }

    fun updateScopedMessageReactions(
        messageId: Long,
        reactions: List<MessageReactionSummary>,
        canGetAddedReactions: Boolean? = null,
    ) {
        _scopedMessages.update { list ->
            if (list.none { it.id == messageId }) {
                list
            } else {
                list.map { item ->
                    if (item.id == messageId) {
                        item.copy(
                            reactions = reactions,
                            canGetAddedReactions = canGetAddedReactions ?: item.canGetAddedReactions,
                        )
                    } else {
                        item
                    }
                }
            }
        }
        val activeTopic = _activeFilter.value.topicId
        if (activeTopic != 0L) {
            topicHistoryCache[activeTopic]?.let { cached ->
                if (cached.any { it.id == messageId }) {
                    topicHistoryCache[activeTopic] =
                        cached.map { item ->
                            if (item.id == messageId) item.copy(reactions = reactions) else item
                        }
                }
            }
        }
    }

    fun removeDeletedScopedMessages(deletedIds: Set<Long>) {
        if (deletedIds.isEmpty()) return
        _scopedMessages.update { list ->
            if (list.none { it.id in deletedIds }) list else list.filterNot { it.id in deletedIds }
        }
    }

    fun reportTagOperationError(rawMessage: String?) {
        reportOperationError(formatTagError(rawMessage))
    }

    fun onTrimMemory(level: Int) {
        if (!MemoryTrimPolicy.shouldClearHeavyCaches(level) &&
            !LiveMessageRetentionPolicy.shouldDropInactiveChatsOnTrim(level)
        ) {
            return
        }
        val activeTopicId = _activeFilter.value.topicId
        val trimActive =
            MemoryTrimPolicy.shouldClearLookupCaches(level) ||
                LiveMessageRetentionPolicy.shouldTrimOpenChatOnTrim(level)
        val retainedActiveHistory =
            if (activeTopicId != SavedMessagesPolicy.ALL_SAVED_TOPIC_ID) {
                topicHistoryCache[activeTopicId]?.let { cached ->
                    if (trimActive) {
                        LiveMessageRetentionPolicy.trimMessages(cached, isActiveChat = false)
                    } else {
                        cached
                    }
                }
            } else {
                null
            }
        topicHistoryCache.clear()
        if (retainedActiveHistory != null) {
            topicHistoryCache[activeTopicId] = retainedActiveHistory
        }
        resolvedSourceChatTitles.clear()
        _tagsByTopic.update { current ->
            current.filterKeys { key ->
                key == SavedMessagesPolicy.ALL_SAVED_TOPIC_ID ||
                    (activeTopicId != SavedMessagesPolicy.ALL_SAVED_TOPIC_ID && key == activeTopicId)
            }
        }
        if (trimActive) {
            _scopedMessages.update { current ->
                LiveMessageRetentionPolicy.trimMessages(current, isActiveChat = false)
            }
        }
    }

    internal fun flushTopicsNowForTesting() {
        flushPendingTopics(allowExit = false)
    }

    internal fun cachedTopicIdsForTesting(): Int = topicHistoryCache.size()

    internal fun cachedTopicHistoryForTesting(topicId: Long): List<MessageModel>? = topicHistoryCache[topicId]

    internal fun resolvedSourceChatTitlesCountForTesting(): Int = resolvedSourceChatTitles.size()

    fun clear() {
        savedMessagesChatId = 0L
        searchNextFromMessageId = 0L
        synchronized(topicsLock) {
            topicFlushJob?.cancel()
            topicFlushJob = null
            topicMap.clear()
            topicsDirty = false
        }
        inFlightSourceChatLookups.clear()
        _topics.value = emptyList()
        _topicCount.value = 0
        _tagsByTopic.value = emptyMap()
        _activeFilter.value = SavedMessagesFilter()
        _scopedMessages.value = emptyList()
        topicHistoryCache.clear()
        resolvedSourceChatTitles.clear()
    }

    private fun resolveSourceChatTitleAsync(sourceChatId: Long) {
        if (!hasClient() || resolvedSourceChatTitles.containsKey(sourceChatId)) return
        if (!inFlightSourceChatLookups.add(sourceChatId)) return
        scope.launch {
            try {
                val chat =
                    sourceChatTitleSemaphore.withPermit {
                        try {
                            sendQuery(TdApi.GetChat(sourceChatId)) as? TdApi.Chat
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    }
                val title = chat?.title?.trim().orEmpty()
                if (title.isNotEmpty()) {
                    resolvedSourceChatTitles[sourceChatId] = title
                    applyResolvedSourceChatTitle(sourceChatId, title)
                }
            } finally {
                inFlightSourceChatLookups.remove(sourceChatId)
            }
        }
    }

    private fun applyResolvedSourceChatTitle(
        sourceChatId: Long,
        title: String,
    ) {
        var matchedActiveTopic = false
        val activeTopicId = _activeFilter.value.topicId
        synchronized(topicsLock) {
            var updatedAny = false
            for (entry in topicMap.entries) {
                val topic = entry.value
                if (topic.sourceChatId == sourceChatId && topic.title != title) {
                    entry.setValue(topic.copy(title = title))
                    updatedAny = true
                    if (topic.topicId == activeTopicId) {
                        matchedActiveTopic = true
                    }
                }
            }
            if (updatedAny) {
                topicsDirty = true
                scheduleTopicFlushLocked()
            }
        }
        if (matchedActiveTopic) {
            _activeFilter.update { it.copy(topicTitle = title) }
        }
    }

    private fun scheduleTopicFlushLocked() {
        if (topicFlushJob?.isActive == true) return
        topicFlushJob =
            scope.launch {
                while (true) {
                    if (topicFlushDelayMs > 0L) {
                        delay(topicFlushDelayMs)
                    }
                    if (flushPendingTopics(allowExit = true)) return@launch
                }
            }
    }

    private fun flushPendingTopics(allowExit: Boolean): Boolean {
        val snapshot =
            synchronized(topicsLock) {
                if (!topicsDirty) {
                    if (allowExit) {
                        topicFlushJob = null
                    }
                    return true
                }
                topicsDirty = false
                topicMap.values.toList()
            }
        sortTopicsInvocations.incrementAndGet()
        _topics.value = SavedMessagesPolicy.sortTopics(snapshot)
        return false
    }

    private fun revertTopicPin(
        topicId: Long,
        currentPinned: Boolean,
        previous: List<SavedMessagesTopicModel>,
    ) {
        synchronized(topicsLock) {
            topicMap[topicId]?.let { topicMap[topicId] = it.copy(isPinned = currentPinned) }
        }
        _topics.value = previous
    }

    private fun trimCachedTopicToInactive(topicId: Long) {
        if (topicId == SavedMessagesPolicy.ALL_SAVED_TOPIC_ID) return
        topicHistoryCache.updateIfPresent(topicId) { cached ->
            LiveMessageRetentionPolicy.trimMessages(messages = cached, isActiveChat = false)
        }
    }

    private fun updateCachedTagLabel(
        reactionKey: String,
        label: String,
    ) {
        _tagsByTopic.update { map -> updateTagLabelInMap(map, reactionKey, label) }
        if (_activeFilter.value.tagKey == reactionKey) {
            _activeFilter.update { it.copy(tagLabel = label) }
        }
    }

    private fun syncActiveFilterTagLabel(tags: List<SavedMessagesTagModel>) {
        val activeTagKey = _activeFilter.value.tagKey ?: return
        val matched = tags.find { it.reactionKey == activeTagKey } ?: return
        if (_activeFilter.value.tagLabel != matched.label) {
            _activeFilter.update { it.copy(tagLabel = matched.label, tagEmoji = matched.emoji) }
        }
    }

    companion object {
        private const val DEFAULT_TOPICS_LIMIT = 100
        private const val DEFAULT_HISTORY_LIMIT = 30
        private const val MAX_CACHED_TOPICS = LiveMessageRetentionPolicy.MAX_RESIDENT_CHATS
        private const val MAX_CACHED_TAG_TOPICS = 16
        private const val MAX_CACHED_SOURCE_TITLES = 128
        private const val MAX_CONCURRENT_SOURCE_CHAT_LOOKUPS = 4
        private const val DEFAULT_TOPIC_FLUSH_DELAY_MS = 80L
        private const val FALLBACK_CHAT_PREFIX = "Chat #"
    }
}

private fun mapTdTopic(
    topic: TdApi.SavedMessagesTopic,
    chatMap: MutableMap<Long, ChatModel>,
    resolvedSourceChatTitles: BoundedCache<Long, String>,
    extractMessageText: (TdApi.Message) -> String,
    formatTime: (Long) -> String,
): SavedMessagesTopicModel {
    val (kind, sourceChatId, title) =
        when (val type = topic.type) {
            is TdApi.SavedMessagesTopicTypeMyNotes ->
                Triple(SavedMessagesTopicKind.MY_NOTES, 0L, "My Notes")
            is TdApi.SavedMessagesTopicTypeAuthorHidden ->
                Triple(SavedMessagesTopicKind.AUTHOR_HIDDEN, 0L, "Anonymous Forward")
            is TdApi.SavedMessagesTopicTypeSavedFromChat -> {
                val chatTitle =
                    synchronized(chatMap) { chatMap[type.chatId]?.title }
                        ?: resolvedSourceChatTitles[type.chatId]
                        ?: "Chat #${type.chatId}"
                Triple(SavedMessagesTopicKind.SAVED_FROM_CHAT, type.chatId, chatTitle)
            }
            else -> Triple(SavedMessagesTopicKind.MY_NOTES, 0L, "Saved Topic")
        }
    val preview = topic.lastMessage?.let { extractMessageText(it).replace('\n', ' ').trim() }.orEmpty()
    val time = topic.lastMessage?.date?.takeIf { it > 0 }?.let { formatTime(it.toLong() * 1000L) }.orEmpty()
    return SavedMessagesTopicModel(
        topicId = topic.id,
        kind = kind,
        sourceChatId = sourceChatId,
        title = title,
        isPinned = topic.isPinned,
        order = topic.order,
        lastMessagePreview = preview,
        lastMessageTime = time,
    )
}

private fun updateTagLabelInMap(
    map: Map<Long, List<SavedMessagesTagModel>>,
    reactionKey: String,
    label: String,
): Map<Long, List<SavedMessagesTagModel>> =
    map.mapValues { (_, list) ->
        list.map { tag ->
            if (tag.reactionKey == reactionKey) tag.copy(label = label) else tag
        }
    }

private fun matchesActiveSearch(
    active: SavedMessagesFilter,
    topicId: Long,
    tagKey: String?,
    query: String,
): Boolean =
    active.topicId == topicId &&
        active.tagKey.orEmpty() == tagKey.orEmpty() &&
        active.query.trim() == query.trim()

private fun mergeAndTrimMessages(
    existing: List<MessageModel>,
    page: List<MessageModel>,
    isActive: Boolean,
): List<MessageModel> {
    val combined = (existing + page).distinctBy { it.id }.sortedBy { it.id }
    val anchor =
        LiveMessageRetentionPolicy.anchorForMergedPage(
            existingOldestId = existing.firstOrNull()?.id,
            fetchedOldestId = page.minOfOrNull { it.id },
            existingNewestId = existing.lastOrNull()?.id,
            fetchedNewestId = page.maxOfOrNull { it.id },
            isActiveChat = isActive,
        )
    return LiveMessageRetentionPolicy.trimMessages(
        messages = combined,
        isActiveChat = isActive,
        anchor = anchor,
    )
}

private fun putBoundedTags(
    current: Map<Long, List<SavedMessagesTagModel>>,
    topicId: Long,
    tags: List<SavedMessagesTagModel>,
    activeTopicId: Long,
    maxEntries: Int,
): Map<Long, List<SavedMessagesTagModel>> {
    val result = LinkedHashMap<Long, List<SavedMessagesTagModel>>(current.size + 1)
    for ((key, value) in current) {
        if (key != topicId) {
            result[key] = value
        }
    }
    result[topicId] = tags
    if (result.size <= maxEntries) return result
    val iterator = result.keys.iterator()
    while (iterator.hasNext() && result.size > maxEntries) {
        val candidate = iterator.next()
        if (candidate != SavedMessagesPolicy.ALL_SAVED_TOPIC_ID &&
            candidate != activeTopicId &&
            candidate != topicId
        ) {
            iterator.remove()
        }
    }
    return result
}

private fun mapTdTags(tdTags: TdApi.SavedMessagesTags?): List<SavedMessagesTagModel> =
    tdTags?.tags.orEmpty().mapNotNull { item ->
        val key = ReactionMapper.reactionKey(item.tag) ?: return@mapNotNull null
        val emoji =
            if (key.startsWith(ReactionMapper.CUSTOM_EMOJI_PREFIX)) {
                TelegramManager.getCustomEmojiSticker(key)?.emoji?.ifBlank { "✨" } ?: "✨"
            } else {
                ReactionMapper.displaySymbol(key) ?: key
            }
        SavedMessagesTagModel(
            reactionKey = key,
            emoji = emoji,
            label = item.label.orEmpty(),
            count = item.count.coerceAtLeast(0),
        )
    }

private fun formatTagError(rawMessage: String?): String =
    if (SavedMessagesPolicy.isPremiumRequiredError(rawMessage)) {
        SavedMessagesPolicy.premiumRequiredMessage()
    } else {
        rawMessage?.takeIf { it.isNotBlank() } ?: "Could not load Saved Messages tags"
    }
