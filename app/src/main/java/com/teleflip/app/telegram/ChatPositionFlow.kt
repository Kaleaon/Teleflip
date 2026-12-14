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
 */
class ChatPositionFlow(
    private val chatMap: MutableMap<Long, ChatModel>,
    private val extractMessageTextForMessage: (TdApi.Message?) -> String,
    private val formatTime: (Long) -> String,
    private val scheduleChatListFlush: () -> Unit,
) {
    fun updateChatLastMessage(
        chatId: Long,
        msg: TdApi.Message?,
        positions: Array<TdApi.ChatPosition>? = null,
    ) {
        synchronized(chatMap) {
            val old = chatMap[chatId]
            if (old != null) {
                val lastMsgText = if (msg != null) extractMessageTextForMessage(msg) else old.lastMessage
                val timeStr = if (msg != null) formatTime(msg.date.toLong() * 1000) else old.time
                val mainPosition = positions?.let { mainListPosition(it) }
                chatMap[chatId] =
                    old.copy(
                        lastMessage = lastMsgText,
                        time = timeStr,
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
        }
        scheduleChatListFlush()
    }

    fun updateChatPosition(
        chatId: Long,
        position: TdApi.ChatPosition,
    ) {
        when (val list = position.list) {
            is TdApi.ChatListMain -> {
                synchronized(chatMap) {
                    val old = chatMap[chatId]
                    if (old != null) {
                        chatMap[chatId] = old.copy(order = position.order, isPinned = position.isPinned)
                    }
                }
                scheduleChatListFlush()
            }
            is TdApi.ChatListArchive -> {
                synchronized(chatMap) {
                    val old = chatMap[chatId]
                    if (old != null && position.order > 0L) {
                        chatMap[chatId] = old.copy(isArchived = true, order = position.order, isPinned = position.isPinned)
                    } else if (old != null && old.isArchived && position.order == 0L) {
                        chatMap[chatId] = old.copy(isArchived = false)
                    }
                }
                scheduleChatListFlush()
            }
            is TdApi.ChatListFolder -> {
                val folderId = list.chatFolderId
                synchronized(chatMap) {
                    val old = chatMap[chatId]
                    if (old != null) {
                        val updatedPositions =
                            ChatFolderPolicy.applySingleFolderPosition(
                                existing = old.folderPositions,
                                folderId = folderId,
                                order = position.order,
                                isPinned = position.isPinned,
                            )
                        chatMap[chatId] = old.copy(folderPositions = updatedPositions)
                    }
                }
                scheduleChatListFlush()
            }
            else -> return
        }
    }

    internal fun mainListPosition(positions: Array<TdApi.ChatPosition>): TdApi.ChatPosition? = positions.firstOrNull { it.list is TdApi.ChatListMain }
}
