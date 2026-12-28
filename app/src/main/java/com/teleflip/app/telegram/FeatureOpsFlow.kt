package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Feature-ops cluster (CODE-01 slice 133): the shared feature
 * request sender (forum-topic stamping) plus mark-unread and
 * delete-selected with their local state mirrors, moved
 * verbatim from TelegramManager. features/pendingChats/tdClient
 * are providers: the manager's feature holders capture
 * ::sendFeatureRequest before those fields initialize.
 */
@Suppress("LongParameterList")
internal class FeatureOpsFlow(
    private val tdClient: () -> Client?,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val features: () -> TelegramFeatures,
    private val mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
) {
    fun sendFeatureRequest(
        request: TdApi.Function<*>,
        done: (TdApi.Object) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            done(TelegramCallbackErrors.notConnectedTdError("FeatureOpsFlow.sendFeatureRequest"))
        } else {
            if (request is TdApi.SendMessage) {
                val chat = chatMap[request.chatId]
                val topic = chat?.activeTopicId ?: 0L
                if (topic != 0L && request.topicId == null) request.topicId = messageTopicFor(chat, topic)
            }
            if (request is TdApi.SendMessageAlbum && request.topicId == null) {
                val chat = chatMap[request.chatId]
                val topic = chat?.activeTopicId ?: 0L
                if (topic != 0L) request.topicId = messageTopicFor(chat, topic)
            }
            client.send(request) { done(it) }
        }
    }

    fun markChatUnread(
        chatId: Long,
        unread: Boolean,
        done: (Result<TdApi.Ok>) -> Unit,
    ) {
        features().markUnread(chatId, unread) { result ->
            if (result.isSuccess) {
                mutateChat(chatId) { it.copy(isMarkedUnread = unread) }
            }
            done(result)
        }
    }

    fun deleteSelectedMessages(
        chatId: Long,
        ids: LongArray,
        forEveryone: Boolean,
        done: (Result<TdApi.Ok>) -> Unit,
    ) {
        features().delete(chatId, ids, forEveryone) { result ->
            if (result.isSuccess) messages.update { map -> map + (chatId to map[chatId].orEmpty().filterNot { it.id in ids }) }
            done(result)
        }
    }
}
