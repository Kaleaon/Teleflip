package com.teleflip.app.telegram

import com.teleflip.app.model.ChatFolderPolicy
import com.teleflip.app.model.ChatModel
import org.drinkless.tdlib.TdApi

/**
 * Chat-list position updates: a TDLib last-message or position
 * change is folded into the cached chat model (main list,
 * archive and folder positions), then a coalesced chat-list
 * flush is scheduled. Extracted verbatim from TelegramManager
 * (CODE-01 slice 118); TelegramManager keeps delegating stubs
 * with the original signatures. chatMap stays owned by the
 * manager and arrives by reference; extractMessageTextForMessage,
 * formatTime and scheduleChatListFlush arrive as lambda seams.
 *
 * Every update is applied to BOTH the live map and the pending
 * (staged, not yet flushed) map, the same rule mutateChat
 * follows. Applying only to the live map dropped pin/order
 * updates for chats still staged during the startup sync storm
 * (UpdateNewChat stages the model, the confirming
 * UpdateChatPosition arrives inside the 120 ms flush window and
 * found no live model), and a staged snapshot then overwrote
 * the live pin at flush — pinned groups fell out of the top of
 * the list and the order jumped as positions trickled in
 * (Joe-reported Dec 19 2026).
 */
class ChatPositionFlow(
    private val chatMap: MutableMap<Long, ChatModel>,
    private val pendingChats: MutableMap<Long, ChatModel>,
    private val extractMessageTextForMessage: (TdApi.Message?) -> String,
    private val formatTime: (Long) -> String,
    private val scheduleChatListFlush: () -> Unit,
) {
    /** Apply [transform] to the chat in both maps, wherever it lives. */
    private fun applyToBothMaps(
        chatId: Long,
        transform: (ChatModel) -> ChatModel,
    ) {
        synchronized(pendingChats) {
            pendingChats[chatId]?.let { pendingChats[chatId] = transform(it) }
        }
        synchronized(chatMap) {
            chatMap[chatId]?.let { chatMap[chatId] = transform(it) }
        }
    }

    fun updateChatLastMessage(
        chatId: Long,
        msg: TdApi.Message?,
        positions: Array<TdApi.ChatPosition>? = null,
    ) {
        val mainPosition = positions?.let { mainListPosition(it) }
        applyToBothMaps(chatId) { old ->
            old.copy(
                lastMessage = if (msg != null) extractMessageTextForMessage(msg) else old.lastMessage,
                time = if (msg != null) formatTime(msg.date.toLong() * 1000) else old.time,
                lastMessageDate = msg?.date?.toLong() ?: old.lastMessageDate,
                lastMessageId = msg?.id ?: old.lastMessageId,
                // A main position carried by the update is fresh
                // (update stream order); when the update carries
                // none, keep the live values instead of
                // defaulting to unpinned / order 0. See ChatPinState.
                order = resolveLastMessageOrder(old.order, mainPosition?.order),
                isPinned = resolveLastMessagePinned(old.isPinned, mainPosition?.isPinned),
                folderPositions = ChatFolderPolicy.mergeFolderPositions(old.folderPositions, positions),
            )
        }
        scheduleChatListFlush()
    }

    fun updateChatPosition(
        chatId: Long,
        position: TdApi.ChatPosition,
    ) {
        when (val list = position.list) {
            is TdApi.ChatListMain -> {
                applyToBothMaps(chatId) { old ->
                    old.copy(order = position.order, isPinned = position.isPinned)
                }
                scheduleChatListFlush()
            }
            is TdApi.ChatListArchive -> {
                applyToBothMaps(chatId) { old ->
                    when {
                        position.order > 0L ->
                            old.copy(isArchived = true, order = position.order, isPinned = position.isPinned)
                        old.isArchived -> old.copy(isArchived = false)
                        else -> old
                    }
                }
                scheduleChatListFlush()
            }
            is TdApi.ChatListFolder -> {
                val folderId = list.chatFolderId
                applyToBothMaps(chatId) { old ->
                    old.copy(
                        folderPositions =
                            ChatFolderPolicy.applySingleFolderPosition(
                                existing = old.folderPositions,
                                folderId = folderId,
                                order = position.order,
                                isPinned = position.isPinned,
                            ),
                    )
                }
                scheduleChatListFlush()
            }
            else -> return
        }
    }

    internal fun mainListPosition(positions: Array<TdApi.ChatPosition>): TdApi.ChatPosition? = positions.firstOrNull { it.list is TdApi.ChatListMain }
}
