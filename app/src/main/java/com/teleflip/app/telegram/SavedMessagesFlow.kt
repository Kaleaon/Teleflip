// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageReactionSummary
import com.teleflip.app.model.SavedMessagesFilter
import com.teleflip.app.model.SavedMessagesPolicy
import com.teleflip.app.model.SavedMessagesTagModel
import com.teleflip.app.model.SavedMessagesTopicKind
import com.teleflip.app.model.SavedMessagesTopicModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.TdApi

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
            onResult?.invoke(_topics.value, "TDLib is not initialized")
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
            withContext(Dispatchers.Main) {
                onResult?.invoke(_topics.value, error)
            }
        }
    }

    fun applyTopicUpdate(update: TdApi.UpdateSavedMessagesTopic) {
        val tdTopic = update.topic ?: return
        val model = mapTdTopic(tdTopic)
        _topics.update { current -> SavedMessagesPolicy.upsertTopic(current, model) }
        if (model.kind == SavedMessagesTopicKind.SAVED_FROM_CHAT &&
            model.sourceChatId != 0L &&
            model.title.startsWith(FALLBACK_CHAT_PREFIX)
        ) {
            resolveSourceChatTitleAsync(model.topicId, model.sourceChatId)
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
        _tagsByTopic.update { current -> current + (update.savedMessagesTopicId to mapped) }
        syncActiveFilterTagLabel(mapped)
    }

    fun loadTags(
        topicId: Long = SavedMessagesPolicy.ALL_SAVED_TOPIC_ID,
        onResult: ((List<SavedMessagesTagModel>, String?) -> Unit)? = null,
    ) {
        if (!hasClient()) {
            onResult?.invoke(_tagsByTopic.value[topicId].orEmpty(), "TDLib is not initialized")
            return
        }
        scope.launch {
            var error: String? = null
            val tags =
                try {
                    when (val res = sendQuery(TdApi.GetSavedMessagesTags(topicId))) {
                        is TdApi.SavedMessagesTags -> {
                            val mapped = mapTdTags(res)
                            _tagsByTopic.update { it + (topicId to mapped) }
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
            val msg = if (reactionType == null) "Unsupported tag reaction" else "TDLib is not initialized"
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
            onResult(currentPinned, "TDLib is not initialized")
            return
        }
        val targetPinned = !currentPinned
        val previous = _topics.value
        _topics.value =
            SavedMessagesPolicy.sortTopics(
                previous.map { if (it.topicId == topicId) it.copy(isPinned = targetPinned) else it },
            )
        scope.launch {
            val (finalPinned, error) =
                try {
                    when (val res = sendQuery(TdApi.ToggleSavedMessagesTopicIsPinned(topicId, targetPinned))) {
                        is TdApi.Ok -> targetPinned to null
                        is TdApi.Error -> {
                            _topics.value = previous
                            currentPinned to (res.message ?: "Could not update pin state")
                        }
                        else -> {
                            _topics.value = previous
                            currentPinned to "Could not update pin state"
                        }
                    }
                } catch (e: Exception) {
                    _topics.value = previous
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
            onResult?.invoke(topicHistoryCache[topicId].orEmpty(), "TDLib is not initialized")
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
                            val combined = (existing + page).distinctBy { it.id }.sortedBy { it.id }
                            topicHistoryCache[topicId] = combined
                            if (_activeFilter.value.topicId == topicId && !_activeFilter.value.isTagOrQueryActive) {
                                _scopedMessages.value = combined
                            }
                            combined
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
            onResult?.invoke(emptyList(), 0L, "TDLib is not initialized")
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
                            val combined = (existing + page).distinctBy { it.id }.sortedBy { it.id }
                            if (matchesActiveSearch(topicId, tagKey, query)) {
                                _scopedMessages.value = combined
                            }
                            combined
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

    fun clear() {
        savedMessagesChatId = 0L
        searchNextFromMessageId = 0L
        _topics.value = emptyList()
        _topicCount.value = 0
        _tagsByTopic.value = emptyMap()
        _activeFilter.value = SavedMessagesFilter()
        _scopedMessages.value = emptyList()
        topicHistoryCache.clear()
        resolvedSourceChatTitles.clear()
    }

    private fun mapTdTopic(topic: TdApi.SavedMessagesTopic): SavedMessagesTopicModel {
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
                            ?: "$FALLBACK_CHAT_PREFIX${type.chatId}"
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

    private fun resolveSourceChatTitleAsync(
        topicId: Long,
        sourceChatId: Long,
    ) {
        if (!hasClient()) return
        scope.launch {
            val chat =
                try {
                    sendQuery(TdApi.GetChat(sourceChatId)) as? TdApi.Chat
                } catch (_: Exception) {
                    null
                }
            val title = chat?.title?.trim().orEmpty()
            if (title.isNotEmpty()) {
                resolvedSourceChatTitles[sourceChatId] = title
                _topics.update { current ->
                    current.map { if (it.topicId == topicId) it.copy(title = title) else it }
                }
                if (_activeFilter.value.topicId == topicId) {
                    _activeFilter.update { it.copy(topicTitle = title) }
                }
            }
        }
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

    private fun updateCachedTagLabel(
        reactionKey: String,
        label: String,
    ) {
        _tagsByTopic.update { map ->
            map.mapValues { (_, list) ->
                list.map { tag ->
                    if (tag.reactionKey == reactionKey) tag.copy(label = label) else tag
                }
            }
        }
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

    private fun matchesActiveSearch(
        topicId: Long,
        tagKey: String?,
        query: String,
    ): Boolean {
        val active = _activeFilter.value
        return active.topicId == topicId &&
            active.tagKey.orEmpty() == tagKey.orEmpty() &&
            active.query.trim() == query.trim()
    }

    private fun formatTagError(rawMessage: String?): String =
        if (SavedMessagesPolicy.isPremiumRequiredError(rawMessage)) {
            SavedMessagesPolicy.premiumRequiredMessage()
        } else {
            rawMessage?.takeIf { it.isNotBlank() } ?: "Could not load Saved Messages tags"
        }

    companion object {
        private const val DEFAULT_TOPICS_LIMIT = 100
        private const val DEFAULT_HISTORY_LIMIT = 30
        private const val MAX_CACHED_TOPICS = 32
        private const val MAX_CACHED_SOURCE_TITLES = 128
        private const val FALLBACK_CHAT_PREFIX = "Chat #"
    }
}
