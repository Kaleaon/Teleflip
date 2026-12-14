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
    private val pendingChats: () -> MutableMap<Long, ChatModel>,
    private val chats: MutableStateFlow<List<ChatModel>>,
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
) {
    fun sendFeatureRequest(
        request: TdApi.Function<*>,
        done: (TdApi.Object) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            done(TdApi.Error(-1, "TDLib is not connected"))
        } else {
            if (request is TdApi.SendMessage) {
                val topic = chatMap[request.chatId]?.activeTopicId ?: 0
                if (topic != 0L && request.topicId == null) request.topicId = TdApi.MessageTopicForum(topic.toInt())
            }
            if (request is TdApi.SendMessageAlbum && request.topicId == null) {
                val topic = chatMap[request.chatId]?.activeTopicId ?: 0
                if (topic != 0L) request.topicId = TdApi.MessageTopicForum(topic.toInt())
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
                synchronized(pendingChats()) { pendingChats()[chatId]?.let { pendingChats()[chatId] = it.copy(isMarkedUnread = unread) } }
                synchronized(chatMap) {
                    val existing = chatMap[chatId]
                    if (existing != null) chatMap[chatId] = existing.copy(isMarkedUnread = unread)
                }
                chats.value = synchronized(chatMap) { chatMap.values.toList() }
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
