package com.teleflip.app.telegram

import android.util.Log
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ForumTopicCreatePolicy
import com.teleflip.app.model.ForumTopicGatePolicy
import com.teleflip.app.model.ForumTopicManagePolicy
import com.teleflip.app.model.ForumTopicModel
import com.teleflip.app.model.ForumTopicNavPolicy
import com.teleflip.app.model.ForumTopicOwnReadLabel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Forum topics (paged load, create, pin/hide toggles, active-topic
 * selection, live info/pin updates, closed-topic send refusal),
 * extracted verbatim from TelegramManager (CODE-01 slice 88).
 * TelegramManager keeps delegating stubs; the coroutine scope,
 * TDLib client lookup, query sender, operation-error reporter,
 * topic/rights caches, active-topic lookup, and chat-state updater
 * arrive as seams so behaviour is unchanged.
 */
class ForumTopicsFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val reportOperationError: (String) -> Unit,
    private val topicsCache: BoundedCache<Long, List<ForumTopicModel>>,
    private val manageRightsCache: BoundedCache<Long, Boolean>,
    private val deleteRightsCache: BoundedCache<Long, Boolean> = BoundedCache(DEFAULT_RIGHTS_CACHE_LIMIT),
    private val activeTopicId: (Long) -> Long,
    private val updateChat: (Long, (ChatModel) -> ChatModel) -> Unit,
) {
    private val tag = "TelegramManager"

    /** Cached topic management rights for [chatId] (null fields = unknown). */
    fun forumTopicRights(chatId: Long): ForumTopicManagePolicy.ChatRights =
        ForumTopicManagePolicy.ChatRights(
            canManageTopics = manageRightsCache[chatId],
            canDeleteMessages = deleteRightsCache[chatId],
        )

    /** Slice 5b: plain refusal for a closed active topic, or null. */
    fun forumTopicSendRefusal(chatId: Long): String? {
        val topicId = activeTopicId(chatId)
        if (topicId == 0L) return null
        val topic = topicsCache[chatId]?.firstOrNull { it.topicId == topicId }
        return ForumTopicGatePolicy.closedSendRefusal(topic, manageRightsCache[chatId])
    }

    /** Learn whether the user may manage topics or delete messages here. */
    private fun refreshForumManageRights(chatId: Long) {
        scope.launch {
            try {
                val me = sendQuery(TdApi.GetMe()) as TdApi.User
                val self =
                    sendQuery(
                        TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id)),
                    ) as TdApi.ChatMember
                when (val status = self.status) {
                    is TdApi.ChatMemberStatusCreator -> {
                        manageRightsCache[chatId] = true
                        deleteRightsCache[chatId] = true
                    }
                    is TdApi.ChatMemberStatusAdministrator -> {
                        manageRightsCache[chatId] = status.rights.canManageTopics
                        deleteRightsCache[chatId] = status.rights.canDeleteMessages
                    }
                    else -> {
                        manageRightsCache[chatId] = false
                        deleteRightsCache[chatId] = false
                    }
                }
            } catch (e: Exception) {
                // Rights stay unknown; unknown never blocks.
                Log.w(tag, "forum rights lookup failed: ${e.message}")
            }
        }
    }

    /**
     * Slice 5b: hide or show the General topic
     * (ToggleGeneralForumTopicIsHidden), optimistic in the
     * cached list with revert on error, like the pin toggle.
     */
    fun setGeneralTopicHidden(
        chatId: Long,
        hidden: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val existing = topicsCache[chatId].orEmpty()
        topicsCache[chatId] =
            existing.map {
                if (ForumTopicGatePolicy.isGeneral(it)) it.copy(isHidden = hidden) else it
            }
        val client = tdClient()
        if (client == null) {
            topicsCache[chatId] = existing
            onResult(!hidden, "TDLib is not initialized")
            return
        }
        try {
            val req =
                TdApi.ToggleGeneralForumTopicIsHidden().apply {
                    this.chatId = chatId
                    this.isHidden = hidden
                }
            client.send(req) { obj ->
                if (obj is TdApi.Ok) {
                    scope.launch(Dispatchers.Main) { onResult(hidden, null) }
                } else {
                    topicsCache[chatId] = existing
                    val errMsg =
                        (obj as? TdApi.Error)?.message
                            ?: "Could not change General topic visibility"
                    scope.launch(Dispatchers.Main) { onResult(!hidden, errMsg) }
                }
            }
        } catch (e: Exception) {
            Log.w(tag, "setGeneralTopicHidden failed: ${e.message}")
            topicsCache[chatId] = existing
            onResult(!hidden, e.message)
        }
    }

    // Slice 530: own-last-message-read from
    // the paged topic. Kept out of
    // loadForumTopics: inline ?: branches
    // there pushed its detekt complexity
    // over the threshold. Display only;
    // never marks anything read.
    private fun ownLastMessageRead(topic: TdApi.ForumTopic): Boolean {
        val last = topic.lastMessage ?: return false
        return ForumTopicOwnReadLabel.isOwnLastMessageRead(
            lastMessageId = last.id,
            lastMessageIsOutgoing = last.isOutgoing,
            lastReadOutboxMessageId = topic.lastReadOutboxMessageId,
        )
    }

    fun loadForumTopics(
        chatId: Long,
        onResult: (List<ForumTopicModel>) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            reportOperationError("Cannot load forum topics: TDLib is not initialized")
            onResult(topicsCache[chatId].orEmpty())
            return
        }
        refreshForumManageRights(chatId)
        // Page past the first 100 topics: a busy forum can hold
        // more, and the old single request silently hid the
        // rest. Capped at 10 pages so a pathological total
        // cannot keep the D-pad menu waiting forever.

        fun loadPage(
            offsetDate: Int,
            offsetMessageId: Long,
            offsetForumTopicId: Int,
            loaded: List<ForumTopicModel>,
            pagesLeft: Int,
        ) {
            client.send(
                TdApi.GetForumTopics().apply {
                    this.chatId = chatId
                    query = ""
                    this.offsetDate = offsetDate
                    this.offsetMessageId = offsetMessageId
                    this.offsetForumTopicId = offsetForumTopicId
                    limit = 100
                },
            ) { result ->
                val page = result as? TdApi.ForumTopics
                if (page == null) {
                    if (result is TdApi.Error) reportOperationError(result.message)
                    val fallback = loaded.ifEmpty { topicsCache[chatId].orEmpty() }
                    scope.launch(Dispatchers.Main) { onResult(fallback) }
                    return@send
                }
                val merged =
                    ForumTopicNavPolicy.mergeTopicPage(
                        loaded,
                        page.topics.map { topic ->
                            ForumTopicModel(
                                topicId = topic.info.forumTopicId.toLong(),
                                name = topic.info.name,
                                unreadCount = topic.unreadCount,
                                iconEmoji =
                                    ForumTopicCreatePolicy.iconEmojiFor(
                                        topic.info.icon?.color ?: 0,
                                        topic.info.icon?.customEmojiId ?: 0L,
                                    ),
                                isClosed = topic.info.isClosed,
                                isPinned = topic.isPinned,
                                isGeneral = topic.info.isGeneral,
                                isHidden = topic.info.isHidden,
                                isOutgoing = topic.info.isOutgoing,
                                isNameImplicit = topic.info.isNameImplicit,
                                creationDateSeconds = topic.info.creationDate.coerceAtLeast(0),
                                unreadMentionCount = topic.unreadMentionCount.coerceAtLeast(0),
                                unreadReactionCount = topic.unreadReactionCount.coerceAtLeast(0),
                                unreadPollVoteCount = topic.unreadPollVoteCount.coerceAtLeast(0),
                                hasDraft = topic.draftMessage != null,
                                order = topic.order,
                                // Slice 528: date only,
                                // never text/sender.
                                lastMessageDateSeconds =
                                    (topic.lastMessage?.date ?: 0).coerceAtLeast(0),
                                // Slice 530: computed
                                // here; raw ids never
                                // reach the model.
                                isOwnLastMessageRead = ownLastMessageRead(topic),
                                isMuted =
                                    topic.notificationSettings?.let {
                                        !it.useDefaultMuteFor && it.muteFor > 0
                                    } ?: false,
                            )
                        },
                    )
                val more =
                    pagesLeft > 1 &&
                        ForumTopicNavPolicy.hasNextTopicPage(
                            totalCount = page.totalCount,
                            loadedCount = merged.size,
                            nextOffsetForumTopicId = page.nextOffsetForumTopicId,
                        )
                if (more) {
                    loadPage(
                        offsetDate = page.nextOffsetDate,
                        offsetMessageId = page.nextOffsetMessageId,
                        offsetForumTopicId = page.nextOffsetForumTopicId,
                        loaded = merged,
                        pagesLeft = pagesLeft - 1,
                    )
                } else {
                    val topics = ForumTopicNavPolicy.sortTopics(merged)
                    topicsCache[chatId] = topics
                    scope.launch(Dispatchers.Main) { onResult(topics) }
                }
            }
        }
        loadPage(
            offsetDate = 0,
            offsetMessageId = 0L,
            offsetForumTopicId = 0,
            loaded = emptyList(),
            pagesLeft = 10,
        )
    }

    /**
     * Live UpdateForumTopicInfo: rename / close / hide / a topic
     * created elsewhere reaches the cached list without a
     * reload, and a renamed active topic updates its label.
     * Chats whose topics were never loaded are skipped — the
     * next loadForumTopics fetches current state anyway.
     */
    fun applyForumTopicInfo(info: TdApi.ForumTopicInfo) {
        val cached = topicsCache[info.chatId] ?: return
        topicsCache[info.chatId] =
            ForumTopicNavPolicy.applyTopicInfo(
                topics = cached,
                topicId = info.forumTopicId.toLong(),
                name = info.name,
                isClosed = info.isClosed,
                isHidden = info.isHidden,
                isNameImplicit = info.isNameImplicit,
            ).map { topic ->
                // Slices 523-524: fold creation date
                // and the creator flag via copy;
                // applyTopicInfo is near the detekt
                // parameter threshold. Without this,
                // a topic appended by a live info
                // update lost isOutgoing (paged load
                // and create already fold it), so
                // Joe's own topic looked like
                // someone else's until a reload.
                if (topic.topicId == info.forumTopicId.toLong()) {
                    topic.copy(
                        creationDateSeconds = info.creationDate.coerceAtLeast(0),
                        isOutgoing = info.isOutgoing,
                        iconEmoji =
                            ForumTopicCreatePolicy.iconEmojiFor(
                                info.icon?.color ?: 0,
                                info.icon?.customEmojiId ?: 0L,
                            ),
                    )
                } else {
                    topic
                }
            }
        if (!info.isHidden) {
            renameActiveForumTopic(info.chatId, info.forumTopicId.toLong(), info.name)
        }
    }

    private fun renameActiveForumTopic(
        chatId: Long,
        topicId: Long,
        name: String,
    ) {
        updateChat(chatId) {
            if (it.activeTopicId == topicId) it.copy(activeTopicName = name) else it
        }
    }

    /** Live UpdateForumTopic pin/draft/unread-count/mute change into the cached list. */
    fun applyForumTopicPin(update: TdApi.UpdateForumTopic) {
        val cached = topicsCache[update.chatId] ?: return
        val pinned =
            ForumTopicNavPolicy.applyTopicPin(
                topics = cached,
                topicId = update.forumTopicId.toLong(),
                isPinned = update.isPinned,
                hasDraft = update.draftMessage != null,
                unreadMentionCount = update.unreadMentionCount,
                unreadReactionCount = update.unreadReactionCount,
                unreadPollVoteCount = update.unreadPollVoteCount,
            )
        // Slice 522: fold the live mute state via copy
        // here; applyTopicPin is at the detekt parameter
        // threshold and ForumTopicNavPolicy at its
        // function-count threshold.
        val isMuted =
            update.notificationSettings?.let {
                !it.useDefaultMuteFor && it.muteFor > 0
            } ?: false
        topicsCache[update.chatId] =
            pinned.map { topic ->
                if (topic.topicId == update.forumTopicId.toLong()) topic.copy(isMuted = isMuted) else topic
            }
    }

    fun createForumTopic(
        chatId: Long,
        name: String,
        iconEmoji: String = "💬",
        iconColour: Int = 0x6FB9F0,
        onResult: (ForumTopicModel?, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(null, "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val info =
                    sendQuery(
                        TdApi.CreateForumTopic().apply {
                            this.chatId = chatId
                            this.name = name.trim()
                            this.icon = TdApi.ForumTopicIcon(iconColour, 0L)
                        },
                    ) as TdApi.ForumTopicInfo
                val topic =
                    ForumTopicModel(
                        topicId = info.forumTopicId.toLong(),
                        name = info.name,
                        unreadCount = 0,
                        iconEmoji =
                            if (info.icon != null) {
                                ForumTopicCreatePolicy.iconEmojiFor(
                                    info.icon.color,
                                    info.icon.customEmojiId,
                                )
                            } else {
                                iconEmoji
                            },
                        isGeneral = info.isGeneral,
                        isOutgoing = info.isOutgoing,
                        isNameImplicit = info.isNameImplicit,
                        creationDateSeconds = info.creationDate.coerceAtLeast(0),
                    )
                topicsCache[chatId] = topicsCache[chatId].orEmpty() + topic
                selectForumTopic(chatId, topic.topicId, topic.name)
                withContext(Dispatchers.Main) { onResult(topic, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(null, e.message ?: "Could not create topic") }
            }
        }
    }

    fun toggleForumTopicPin(
        chatId: Long,
        topicId: Long,
        currentPinned: Boolean,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val newPinned = !currentPinned
        val existing = topicsCache[chatId].orEmpty()
        val updated =
            existing.map {
                if (it.topicId == topicId) it.copy(isPinned = newPinned) else it
            }.let { ForumTopicNavPolicy.sortTopics(it) }
        topicsCache[chatId] = updated

        val client = tdClient()
        if (client == null) {
            topicsCache[chatId] = existing
            onResult?.invoke(currentPinned, "TDLib is not initialized")
            return
        }

        try {
            val req =
                TdApi.ToggleForumTopicIsPinned().apply {
                    this.chatId = chatId
                    this.forumTopicId = topicId.toInt()
                    this.isPinned = newPinned
                }
            client.send(req) { obj ->
                if (obj is TdApi.Ok) {
                    scope.launch(Dispatchers.Main) {
                        onResult?.invoke(newPinned, null)
                    }
                } else {
                    val errMsg = (obj as? TdApi.Error)?.message ?: "Failed to toggle topic pin"
                    val reverted =
                        existing.map {
                            if (it.topicId == topicId) it.copy(isPinned = currentPinned) else it
                        }.let { ForumTopicNavPolicy.sortTopics(it) }
                    topicsCache[chatId] = reverted
                    scope.launch(Dispatchers.Main) {
                        onResult?.invoke(currentPinned, errMsg)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(tag, "toggleForumTopicPin failed: ${e.message}")
            val reverted =
                existing.map {
                    if (it.topicId == topicId) it.copy(isPinned = currentPinned) else it
                }.let { ForumTopicNavPolicy.sortTopics(it) }
            topicsCache[chatId] = reverted
            onResult?.invoke(currentPinned, e.message)
        }
    }

    fun toggleForumTopicPin(
        chatId: Long,
        topicId: Long,
        currentPinned: Boolean,
        onResult: (Boolean) -> Unit,
    ) {
        toggleForumTopicPin(chatId, topicId, currentPinned) { isPinned, _ ->
            onResult(isPinned)
        }
    }

    fun renameForumTopic(
        chatId: Long,
        topicId: Long,
        newName: String,
        onResult: (String?, String?) -> Unit,
    ) {
        val normalized = ForumTopicCreatePolicy.normalizeName(newName)
        val existing = topicsCache[chatId].orEmpty()
        val previousName = existing.firstOrNull { it.topicId == topicId }?.name
        topicsCache[chatId] = ForumTopicManagePolicy.applyRename(existing, topicId, normalized)
        renameActiveForumTopic(chatId, topicId, normalized)

        val client = tdClient()
        if (client == null) {
            topicsCache[chatId] = existing
            if (previousName != null) renameActiveForumTopic(chatId, topicId, previousName)
            onResult(null, "TDLib is not initialized")
            return
        }

        try {
            val req =
                TdApi.EditForumTopic().apply {
                    this.chatId = chatId
                    this.forumTopicId = topicId.toInt()
                    this.name = normalized
                    this.editIconCustomEmoji = false
                    this.iconCustomEmojiId = 0L
                }
            client.send(req) { obj ->
                if (obj is TdApi.Ok) {
                    scope.launch(Dispatchers.Main) { onResult(normalized, null) }
                } else {
                    topicsCache[chatId] = existing
                    if (previousName != null) renameActiveForumTopic(chatId, topicId, previousName)
                    val errMsg = (obj as? TdApi.Error)?.message ?: "Could not rename topic"
                    scope.launch(Dispatchers.Main) { onResult(null, errMsg) }
                }
            }
        } catch (e: Exception) {
            Log.w(tag, "renameForumTopic failed: ${e.message}")
            topicsCache[chatId] = existing
            if (previousName != null) renameActiveForumTopic(chatId, topicId, previousName)
            onResult(null, e.message ?: "Could not rename topic")
        }
    }

    fun toggleForumTopicClosed(
        chatId: Long,
        topicId: Long,
        currentClosed: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val newClosed = !currentClosed
        val existing = topicsCache[chatId].orEmpty()
        topicsCache[chatId] = ForumTopicManagePolicy.applyClosed(existing, topicId, newClosed)

        val client = tdClient()
        if (client == null) {
            topicsCache[chatId] = existing
            onResult(currentClosed, "TDLib is not initialized")
            return
        }

        try {
            val req =
                TdApi.ToggleForumTopicIsClosed().apply {
                    this.chatId = chatId
                    this.forumTopicId = topicId.toInt()
                    this.isClosed = newClosed
                }
            client.send(req) { obj ->
                if (obj is TdApi.Ok) {
                    scope.launch(Dispatchers.Main) { onResult(newClosed, null) }
                } else {
                    topicsCache[chatId] = existing
                    val errMsg = (obj as? TdApi.Error)?.message ?: "Could not update topic closed state"
                    scope.launch(Dispatchers.Main) { onResult(currentClosed, errMsg) }
                }
            }
        } catch (e: Exception) {
            Log.w(tag, "toggleForumTopicClosed failed: ${e.message}")
            topicsCache[chatId] = existing
            onResult(currentClosed, e.message ?: "Could not update topic closed state")
        }
    }

    fun deleteForumTopic(
        chatId: Long,
        topicId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult(false, "TDLib is not initialized")
            return
        }

        try {
            val req =
                TdApi.DeleteForumTopic().apply {
                    this.chatId = chatId
                    this.forumTopicId = topicId.toInt()
                }
            client.send(req) { obj ->
                if (obj is TdApi.Ok) {
                    topicsCache[chatId] =
                        ForumTopicManagePolicy.applyDelete(topicsCache[chatId].orEmpty(), topicId)
                    if (activeTopicId(chatId) == topicId) {
                        selectForumTopic(chatId, ForumTopicNavPolicy.ALL_TOPICS_ID, "")
                    }
                    scope.launch(Dispatchers.Main) { onResult(true, null) }
                } else {
                    val errMsg = (obj as? TdApi.Error)?.message ?: "Could not delete topic"
                    scope.launch(Dispatchers.Main) { onResult(false, errMsg) }
                }
            }
        } catch (e: Exception) {
            Log.w(tag, "deleteForumTopic failed: ${e.message}")
            onResult(false, e.message ?: "Could not delete topic")
        }
    }

    // Slice 568: mentions sibling of slice
    // 567's poll-vote clear. Explicit Topic Actions
    // menu pick only; nothing calls this
    // automatically, so mentions are never marked
    // read behind Joe's back (bug d). The
    // cached count zeroes optimistically and
    // is restored if TDLib refuses.
    fun readAllForumTopicMentions(
        chatId: Long,
        topicId: Long,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        if (chatId == 0L || topicId <= 0L || topicId > Int.MAX_VALUE) {
            onResult?.invoke(false)
            return
        }
        val previousCount =
            topicsCache[chatId]?.firstOrNull { it.topicId == topicId }?.unreadMentionCount ?: 0
        // Inline map, not a ManagePolicy helper:
        // that object sits at its detekt
        // TooManyFunctions threshold.
        topicsCache[chatId] =
            topicsCache[chatId].orEmpty().map {
                if (it.topicId == topicId && it.unreadMentionCount != 0) {
                    it.copy(unreadMentionCount = 0)
                } else {
                    it
                }
            }

        fun restoreCount() {
            topicsCache[chatId] =
                topicsCache[chatId].orEmpty().map {
                    if (it.topicId == topicId) it.copy(unreadMentionCount = previousCount) else it
                }
        }

        val client = tdClient()
        if (client == null) {
            restoreCount()
            onResult?.invoke(false)
            return
        }
        try {
            val req =
                TdApi.ReadAllForumTopicMentions().apply {
                    this.chatId = chatId
                    this.forumTopicId = topicId.toInt()
                }
            client.send(req) { obj ->
                if (obj is TdApi.Ok) {
                    scope.launch(Dispatchers.Main) { onResult?.invoke(true) }
                } else {
                    restoreCount()
                    scope.launch(Dispatchers.Main) { onResult?.invoke(false) }
                }
            }
        } catch (e: Exception) {
            Log.w(tag, "readAllForumTopicMentions failed: ${e.message}")
            restoreCount()
            onResult?.invoke(false)
        }
    }

    // Slice 567: forum sibling of slice 566's
    // chat-level clear. Explicit Topic Actions
    // menu pick only; nothing calls this
    // automatically, so votes are never marked
    // read behind Joe's back (bug d). The
    // cached count zeroes optimistically and
    // is restored if TDLib refuses.
    fun readAllForumTopicPollVotes(
        chatId: Long,
        topicId: Long,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        if (chatId == 0L || topicId <= 0L || topicId > Int.MAX_VALUE) {
            onResult?.invoke(false)
            return
        }
        val previousCount =
            topicsCache[chatId]?.firstOrNull { it.topicId == topicId }?.unreadPollVoteCount ?: 0
        // Inline map, not a ManagePolicy helper:
        // that object sits at its detekt
        // TooManyFunctions threshold.
        topicsCache[chatId] =
            topicsCache[chatId].orEmpty().map {
                if (it.topicId == topicId && it.unreadPollVoteCount != 0) {
                    it.copy(unreadPollVoteCount = 0)
                } else {
                    it
                }
            }

        fun restoreCount() {
            topicsCache[chatId] =
                topicsCache[chatId].orEmpty().map {
                    if (it.topicId == topicId) it.copy(unreadPollVoteCount = previousCount) else it
                }
        }

        val client = tdClient()
        if (client == null) {
            restoreCount()
            onResult?.invoke(false)
            return
        }
        try {
            val req =
                TdApi.ReadAllForumTopicPollVotes().apply {
                    this.chatId = chatId
                    this.forumTopicId = topicId.toInt()
                }
            client.send(req) { obj ->
                if (obj is TdApi.Ok) {
                    scope.launch(Dispatchers.Main) { onResult?.invoke(true) }
                } else {
                    restoreCount()
                    scope.launch(Dispatchers.Main) { onResult?.invoke(false) }
                }
            }
        } catch (e: Exception) {
            Log.w(tag, "readAllForumTopicPollVotes failed: ${e.message}")
            restoreCount()
            onResult?.invoke(false)
        }
    }

    fun selectForumTopic(
        chatId: Long,
        topicId: Long,
        topicName: String,
    ) {
        // chatMap is what the send path reads for the active
        // topic; updating only _chats left sends landing outside
        // the chosen topic.
        updateChat(chatId) {
            it.copy(
                isForum = true,
                activeTopicId = topicId,
                activeTopicName = if (topicId == 0L) "" else topicName,
            )
        }
    }

    companion object {
        private const val DEFAULT_RIGHTS_CACHE_LIMIT = 64
    }
}
