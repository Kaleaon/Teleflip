package com.teleflip.app.telegram

import android.util.Log
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ForumTopicGatePolicy
import com.teleflip.app.model.ForumTopicModel
import com.teleflip.app.model.ForumTopicNavPolicy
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
    private val activeTopicId: (Long) -> Long,
    private val updateChat: (Long, (ChatModel) -> ChatModel) -> Unit,
) {
    private val tag = "TelegramManager"

    /** Slice 5b: plain refusal for a closed active topic, or null. */
    fun forumTopicSendRefusal(chatId: Long): String? {
        val topicId = activeTopicId(chatId)
        if (topicId == 0L) return null
        val topic = topicsCache[chatId]?.firstOrNull { it.topicId == topicId }
        return ForumTopicGatePolicy.closedSendRefusal(topic, manageRightsCache[chatId])
    }

    /** Slice 5b: learn whether the user may manage topics here. */
    private fun refreshForumManageRights(chatId: Long) {
        scope.launch {
            try {
                val me = sendQuery(TdApi.GetMe()) as TdApi.User
                val self =
                    sendQuery(
                        TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id)),
                    ) as TdApi.ChatMember
                manageRightsCache[chatId] =
                    when (val status = self.status) {
                        is TdApi.ChatMemberStatusCreator -> true
                        is TdApi.ChatMemberStatusAdministrator ->
                            status.rights.canManageTopics
                        else -> false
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
                                iconEmoji = "💬",
                                isClosed = topic.info.isClosed,
                                isPinned = topic.isPinned,
                                isGeneral = topic.info.isGeneral,
                                isHidden = topic.info.isHidden,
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
            )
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

    /** Live UpdateForumTopic pin change into the cached list. */
    fun applyForumTopicPin(update: TdApi.UpdateForumTopic) {
        val cached = topicsCache[update.chatId] ?: return
        topicsCache[update.chatId] =
            ForumTopicNavPolicy.applyTopicPin(
                topics = cached,
                topicId = update.forumTopicId.toLong(),
                isPinned = update.isPinned,
            )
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
                val topic = ForumTopicModel(info.forumTopicId.toLong(), info.name, 0, iconEmoji)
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
            }.sortedByDescending { it.isPinned }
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
                        }.sortedByDescending { it.isPinned }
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
                }.sortedByDescending { it.isPinned }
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
}
