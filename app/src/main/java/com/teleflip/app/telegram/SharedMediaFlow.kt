package com.teleflip.app.telegram

import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.SharedMediaPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Shared-media browser (parity queue B9), jump-to-message,
 * and jump-to-date (CODE-01 slice 134), extracted verbatim
 * from TelegramManager (CODE-01 slice 79).
 * TelegramManager keeps delegating stubs for both entry points;
 * the coroutine scope, TDLib client lookup, sender-name and
 * message-text extraction, message-list merging, and history
 * loading arrive as seams so behaviour is unchanged.
 */
@Suppress("LongParameterList")
class SharedMediaFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val getSenderDisplayName: (TdApi.Message) -> String,
    private val extractMessageText: (TdApi.MessageContent?) -> String,
    private val handleMessagesList: (Array<TdApi.Message>) -> Unit,
    private val loadMessages: (Long, Long, Int, Boolean, Int) -> Unit,
    private val toMessageModel: (TdApi.Message) -> MessageModel,
    private val onHistoryLoading: (Long) -> Unit = {},
    private val onHistoryError: (Long) -> Unit = {},
) {
    // =========================================================================
    // Shared-Media Browser (parity queue B9)
    // =========================================================================

    /**
     * One page of a chat's shared media in [category], newest
     * first, via SearchChatMessages with the matching
     * SearchMessagesFilter (javap-verified against tdlib core
     * 0.1.3, including FoundChatMessages.nextFromMessageId as the
     * older-page cursor). Pass [fromMessageId] 0 for the newest
     * page, then the previous page's nextFromMessageId. Null when
     * TDLib is down or the search fails, so the caller can say so
     * instead of claiming the chat has none.
     */
    fun loadSharedMedia(
        chatId: Long,
        category: SharedMediaPolicy.Category,
        fromMessageId: Long,
        onResult: (SharedMediaPolicy.Page?) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult(null)
            return
        }
        val req =
            TdApi.SearchChatMessages().apply {
                this.chatId = chatId
                this.query = ""
                this.fromMessageId = fromMessageId
                this.offset = 0
                this.limit = SharedMediaPolicy.PAGE_SIZE
                this.filter = sharedMediaFilter(category)
            }
        client.send(req) { obj ->
            if (obj is TdApi.FoundChatMessages) {
                val keepViewerModel = SharedMediaPolicy.opensInViewer(category)
                val page =
                    SharedMediaPolicy.Page(
                        totalCount = obj.totalCount,
                        items =
                            obj.messages.map { msg ->
                                SharedMediaPolicy.Item(
                                    messageId = msg.id,
                                    detail = sharedMediaDetail(msg.content),
                                    senderName = getSenderDisplayName(msg),
                                    dateLabel = sharedMediaDateLabel(msg.date),
                                    viewerMessage = if (keepViewerModel) toMessageModel(msg) else null,
                                )
                            },
                        nextFromMessageId = obj.nextFromMessageId,
                    )
                scope.launch(Dispatchers.Main) { onResult(page) }
            } else {
                scope.launch(Dispatchers.Main) { onResult(null) }
            }
        }
    }

    private fun sharedMediaFilter(category: SharedMediaPolicy.Category): TdApi.SearchMessagesFilter =
        when (category) {
            SharedMediaPolicy.Category.PHOTOS -> TdApi.SearchMessagesFilterPhoto()
            SharedMediaPolicy.Category.VIDEOS -> TdApi.SearchMessagesFilterVideo()
            SharedMediaPolicy.Category.GIFS -> TdApi.SearchMessagesFilterAnimation()
            SharedMediaPolicy.Category.FILES -> TdApi.SearchMessagesFilterDocument()
            SharedMediaPolicy.Category.LINKS -> TdApi.SearchMessagesFilterUrl()
            SharedMediaPolicy.Category.VOICE -> TdApi.SearchMessagesFilterVoiceNote()
            SharedMediaPolicy.Category.AUDIO -> TdApi.SearchMessagesFilterAudio()
        }

    /** Row detail per content kind; captions win where they exist. */
    private fun sharedMediaDetail(content: TdApi.MessageContent?): String =
        when (content) {
            is TdApi.MessagePhoto -> content.caption.text.ifBlank { "📷 Photo" }
            is TdApi.MessageVideo ->
                content.caption.text.ifBlank {
                    "📹 Video ${SharedMediaPolicy.durationLabel(content.video.duration)}".trim()
                }
            is TdApi.MessageAnimation -> content.caption.text.ifBlank { "🎞️ GIF" }
            is TdApi.MessageDocument -> {
                val size = SharedMediaPolicy.sizeLabel(content.document.document.size)
                val caption = content.caption.text.trim()
                listOf(content.document.fileName, size, caption)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                    .ifBlank { "📄 File" }
            }
            is TdApi.MessageAudio -> {
                val title =
                    listOf(content.audio.performer, content.audio.title)
                        .filter { it.isNotBlank() }
                        .joinToString(" — ")
                        .ifBlank { content.audio.fileName }
                        .ifBlank { "🎵 Audio" }
                val duration = SharedMediaPolicy.durationLabel(content.audio.duration)
                if (duration.isEmpty()) title else "$title · $duration"
            }
            is TdApi.MessageVoiceNote -> {
                val duration = SharedMediaPolicy.durationLabel(content.voiceNote.duration)
                val caption = content.caption.text.trim()
                listOf("🎤 Voice note", duration, caption)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
            }
            else -> extractMessageText(content)
        }

    private fun sharedMediaDateLabel(epochSec: Int): String =
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
            .format(java.util.Date(epochSec.toLong() * 1000))

    /**
     * Jump-to-date (parity queue B7): resolve the message TDLib
     * places at [dateEpochSec] in [chatId], merge it and a bounded
     * surrounding history window into the message flow, and report its
     * id so the conversation can scroll to it. The merge is by id
     * (handleMessagesList), so the old page slots into the loaded
     * list sorted; the gap between it and recent history fills in
     * as Joe scrolls. Null when TDLib is down or no message exists
     * at that date (empty chat, date before the first message).
     */
    fun jumpToDate(
        chatId: Long,
        dateEpochSec: Int,
        onResult: (Long?) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult(null)
            return
        }
        client.send(TdApi.GetChatMessageByDate(chatId, dateEpochSec)) { obj ->
            if (obj is TdApi.Message) {
                handleMessagesList(arrayOf(obj))
                loadMessages(chatId, obj.id, 30, true, -15)
                scope.launch(Dispatchers.Main) { onResult(obj.id) }
            } else {
                scope.launch(Dispatchers.Main) { onResult(null) }
            }
        }
    }

    /**
     * Jump the conversation to one known message (shared-media
     * selection): merge the message and a history page ending at
     * it, same as jumpToDate, and report success so the caller can
     * scroll/focus through the pending-target path.
     */
    fun jumpToMessage(
        chatId: Long,
        messageId: Long,
        onResult: (Boolean) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult(false)
            return
        }
        onHistoryLoading(chatId)
        client.send(TdApi.GetMessage(chatId, messageId)) { obj ->
            if (obj is TdApi.Message) {
                handleMessagesList(arrayOf(obj))
                loadMessages(chatId, obj.id, 30, true, -15)
                scope.launch(Dispatchers.Main) { onResult(true) }
            } else {
                onHistoryError(chatId)
                scope.launch(Dispatchers.Main) { onResult(false) }
            }
        }
    }

    /**
     * Load a history window centered around [lastReadInboxMessageId]
     * using a negative offset so both the read boundary and the first
     * unread messages arrive in one page. Still succeeds when
     * [lastReadInboxMessageId] itself was deleted; reports false on
     * error or empty result so callers can fall back to newest history.
     */
    fun loadUnreadWindow(
        chatId: Long,
        lastReadInboxMessageId: Long,
        onResult: (Boolean) -> Unit,
    ) {
        val client = tdClient()
        if (client == null || lastReadInboxMessageId <= 0L) {
            onResult(false)
            return
        }
        onHistoryLoading(chatId)
        client.send(TdApi.GetChatHistory(chatId, lastReadInboxMessageId, -15, 30, false)) { obj ->
            if (obj is TdApi.Messages && obj.messages.isNotEmpty()) {
                handleMessagesList(obj.messages)
                scope.launch(Dispatchers.Main) { onResult(true) }
            } else {
                onHistoryError(chatId)
                scope.launch(Dispatchers.Main) { onResult(false) }
            }
        }
    }
}
