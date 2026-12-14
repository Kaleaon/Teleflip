package com.teleflip.app.telegram

import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.BoundedSet
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Local message-list mutation (status update, resend, reply-preview
 * resolution, append with chat-list last-message sync), extracted
 * verbatim from TelegramManager (CODE-01 slice 103).
 * TelegramManager keeps delegating stubs; the TDLib client
 * provider, shared message/chat flows and map, downloaded-path
 * cache, and the sender/text/sort/error hooks arrive as seams so
 * behaviour is unchanged. The reply-preview dedupe cache moved
 * with the cluster.
 */
@Suppress("LongParameterList")
class MessageAppendFlow(
    private val tdClient: () -> Client?,
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    private val chats: MutableStateFlow<List<ChatModel>>,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val downloadedFilePaths: BoundedCache<Int, String>,
    private val getSenderDisplayName: (TdApi.Message) -> String,
    private val extractMessageTextForMessage: (TdApi.Message?) -> String,
    private val sortChatList: (List<ChatModel>) -> List<ChatModel>,
    private val reportOperationError: (String) -> Unit,
    private val applyMessageRetention: (Map<Long, List<MessageModel>>, Long, List<MessageModel>) -> Map<Long, List<MessageModel>> =
        { current, chatId, updated -> current + (chatId to updated) },
) {
    fun updateMessageStatus(
        chatId: Long,
        messageId: Long,
        newStatus: MessageStatus,
    ) {
        val currentMap = messages.value.toMutableMap()
        val chatMsgs = (currentMap[chatId] ?: emptyList()).toMutableList()
        val index = chatMsgs.indexOfFirst { it.id == messageId }
        if (index >= 0) {
            val oldMsg = chatMsgs[index]
            chatMsgs[index] = oldMsg.copy(status = newStatus)
            currentMap[chatId] = chatMsgs
            messages.value = currentMap
        }
    }

    fun resendMessage(
        chatId: Long,
        messageId: Long,
    ) {
        val client = tdClient()
        if (client == null) {
            reportOperationError("Cannot retry message: TDLib is not initialized")
            return
        }
        client.send(
            TdApi.ResendMessages().apply {
                this.chatId = chatId
                messageIds = longArrayOf(messageId)
            },
        ) { result ->
            if (result is TdApi.Error) reportOperationError(result.message)
        }
    }

    // Heap slice 5: dedupe set for reply-preview fetches, LRU-bounded;
    // an evicted entry only risks one repeat GetMessage if that old
    // reply row re-renders with a blank preview.
    private val requestedReplyPreviews =
        BoundedSet<Pair<Long, Long>>(TelegramManager.REPLY_PREVIEW_CACHE_LIMIT)

    fun clearRequestedReplyPreviews() {
        requestedReplyPreviews.clear()
    }

    fun resolveReplyPreviewAsync(
        chatId: Long,
        replyToId: Long,
    ) {
        if (replyToId == 0L || !requestedReplyPreviews.add(chatId to replyToId)) return
        tdClient()?.send(TdApi.GetMessage(chatId, replyToId)) { result ->
            val msg = result as? TdApi.Message ?: return@send
            val sender = getSenderDisplayName(msg)
            val snippet = extractMessageTextForMessage(msg).replace('\n', ' ').trim().take(40)
            val preview = if (snippet.isNotBlank()) "$sender: $snippet" else sender
            if (preview.isNotBlank()) {
                messages.update { current ->
                    val existing = current[chatId] ?: return@update current
                    if (existing.none { it.replyToMessageId == replyToId && it.replyToPreview.isBlank() }) {
                        current
                    } else {
                        current + (
                            chatId to
                                existing.map { m ->
                                    if (m.replyToMessageId == replyToId && m.replyToPreview.isBlank()) {
                                        m.copy(replyToPreview = preview)
                                    } else {
                                        m
                                    }
                                }
                        )
                    }
                }
            }
        }
    }

    fun appendMessage(
        chatId: Long,
        message: MessageModel,
    ) {
        var needAsyncReplyLookup = false
        messages.update { current ->
            val messages = current[chatId].orEmpty()
            val index = messages.indexOfFirst { it.id == message.id }
            val updated = messages.toMutableList()
            val replyTarget =
                if (message.replyToMessageId != 0L && message.replyToPreview.isBlank()) {
                    messages.find { it.id == message.replyToMessageId }
                } else {
                    null
                }
            val resolvedPreview =
                if (replyTarget != null) {
                    val snippet = replyTarget.text.ifBlank { replyTarget.mediaCaption }.replace('\n', ' ').trim().take(40)
                    "${replyTarget.senderName}: $snippet"
                } else {
                    if (message.replyToMessageId != 0L && message.replyToPreview.isBlank()) {
                        needAsyncReplyLookup = true
                    }
                    message.replyToPreview
                }
            val resolved =
                message.copy(
                    mediaFilePath = downloadedFilePaths[message.mediaFileId] ?: message.mediaFilePath,
                    replyToPreview = resolvedPreview,
                )
            if (index < 0) updated.add(resolved) else updated[index] = resolved
            applyMessageRetention(current, chatId, updated)
        }
        if (needAsyncReplyLookup) {
            resolveReplyPreviewAsync(chatId, message.replyToMessageId)
        }

        synchronized(chatMap) {
            val existing = chatMap[chatId]
            if (existing != null && message.id >= existing.lastMessageId) {
                val nowSec = System.currentTimeMillis() / 1000L
                chatMap[chatId] =
                    existing.copy(
                        lastMessage = message.text,
                        time = message.time,
                        lastMessageId = message.id,
                        lastMessageDate = maxOf(existing.lastMessageDate, nowSec),
                    )
                val sortedList = sortChatList(chatMap.values.toList())
                chatMap.clear()
                sortedList.forEach { chatMap[it.id] = it }
            }
        }
        chats.value = synchronized(chatMap) { chatMap.values.toList() }
    }
}
