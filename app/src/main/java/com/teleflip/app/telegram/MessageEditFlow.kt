package com.teleflip.app.telegram

import android.util.Log
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Message text and caption editing, extracted verbatim from
 * TelegramManager (CODE-01 slice 98). TelegramManager keeps
 * delegating stubs; the scope, TDLib client provider, message
 * and chat state flows, formatted-text parser, content-update
 * handler, and operation-error reporting arrive as seams so
 * behaviour is unchanged.
 */
@Suppress("LongParameterList")
class MessageEditFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    private val chats: MutableStateFlow<List<ChatModel>>,
    private val parseFormattedText: (String) -> TdApi.FormattedText,
    private val handleMessageContentUpdated: (Long, Long, TdApi.MessageContent?) -> Unit,
    private val reportOperationError: (String) -> Unit,
    private val tag: String,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
) {
    fun editMessageText(
        chatId: Long,
        messageId: Long,
        newText: String,
        onComplete: ((Boolean) -> Unit)? = null,
    ) {
        val trimmed = newText.trim()
        if (trimmed.isEmpty()) {
            onComplete?.invoke(false)
            return
        }

        val client = tdClient()
        if (client == null) {
            onComplete?.invoke(false)
            return
        }

        try {
            val content =
                TdApi.InputMessageText(
                    parseFormattedText(trimmed),
                    null,
                    true,
                )
            val req =
                TdApi.EditMessageText().apply {
                    this.chatId = chatId
                    this.messageId = messageId
                    this.inputMessageContent = content
                }
            client.send(req) { result ->
                val ok = result is TdApi.Message || result is TdApi.Ok
                if (result is TdApi.Error) reportOperationError(result.message)
                if (result is TdApi.Message) handleMessageContentUpdated(chatId, messageId, result.content)
                scope.launch(Dispatchers.Main) {
                    onComplete?.invoke(ok)
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to edit message via TDLib: ${e.message}")
            onComplete?.invoke(false)
        }
    }

    fun editMessageCaption(
        chatId: Long,
        messageId: Long,
        newCaption: String,
        onComplete: ((Boolean) -> Unit)? = null,
    ) {
        val trimmed = newCaption.trim()
        val parsedCaption = parseFormattedText(trimmed)

        val currentMap = messages.value.toMutableMap()
        val chatMsgs = (currentMap[chatId] ?: emptyList()).toMutableList()
        val idx = chatMsgs.indexOfFirst { it.id == messageId }
        if (idx >= 0) {
            val updatedMsg = chatMsgs[idx].copy(mediaCaption = parsedCaption.text, isEdited = true)
            chatMsgs[idx] = updatedMsg
            currentMap[chatId] = chatMsgs
            messages.value = currentMap

            if (idx == chatMsgs.lastIndex) {
                chats.value =
                    chats.value.map {
                        if (it.id == chatId) {
                            val newSummary = updatedMsg.text.ifBlank { parsedCaption.text }
                            it.copy(lastMessage = newSummary)
                        } else {
                            it
                        }
                    }
            }
        }

        val client = tdClient()
        if (client == null) {
            onComplete?.invoke(idx >= 0)
            return
        }

        try {
            val req =
                TdApi.EditMessageCaption().apply {
                    this.chatId = chatId
                    this.messageId = messageId
                    this.replyMarkup = null
                    this.caption = parsedCaption
                }
            client.send(req) { result ->
                val ok = result is TdApi.Message || result is TdApi.Ok
                if (result is TdApi.Message) handleMessageContentUpdated(chatId, messageId, result.content)
                scope.launch(Dispatchers.Main) {
                    onComplete?.invoke(ok)
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to edit message caption via TDLib: ${e.message}")
            onComplete?.invoke(idx >= 0)
        }
    }

    fun deleteMessage(
        chatId: Long,
        messageId: Long,
    ) {
        scope.launch {
            try {
                sendQuery(TdApi.DeleteMessages(chatId, longArrayOf(messageId), true))
                messages.update { it + (chatId to it[chatId].orEmpty().filter { message -> message.id != messageId }) }
            } catch (e: Exception) {
                reportOperationError(e.message ?: "Could not delete message")
            }
        }
    }
}
