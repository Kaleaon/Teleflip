package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.util.concurrent.ConcurrentHashMap

/**
 * Chat draft save / cloud-sync handling, extracted verbatim from
 * TelegramManager (CODE-01 slice 96). TelegramManager keeps
 * delegating stubs; the draft map, coalesced chat-mutation hook,
 * formatted-text parser, TDLib client provider, and result
 * handler arrive as seams so behaviour is unchanged.
 */
class DraftFlow(
    private val chatDrafts: ConcurrentHashMap<Long, String>,
    private val mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    private val parseFormattedText: (String) -> TdApi.FormattedText,
    private val tdClient: () -> Client?,
    private val resultHandler: Client.ResultHandler,
) {
    fun saveChatDraft(
        chatId: Long,
        draftText: String,
    ) {
        val trimmed = draftText.trim()
        if (trimmed.isEmpty()) {
            chatDrafts.remove(chatId)
        } else {
            chatDrafts[chatId] = trimmed
        }
        mutateChat(chatId) { it.copy(draftText = trimmed) }

        val draftMessage =
            if (trimmed.isNotEmpty()) {
                TdApi.DraftMessage(
                    null,
                    (System.currentTimeMillis() / 1000).toInt(),
                    TdApi.DraftMessageContentText(
                        parseFormattedText(trimmed),
                        null,
                    ),
                    0L,
                    null,
                )
            } else {
                null
            }
        val req = TdApi.SetChatDraftMessage(chatId, null, draftMessage)
        tdClient()?.send(req, resultHandler)
    }

    fun handleChatDraftUpdated(
        chatId: Long,
        draftText: String,
    ) {
        val trimmed = draftText.trim()
        if (trimmed.isEmpty()) {
            chatDrafts.remove(chatId)
        } else {
            chatDrafts[chatId] = trimmed
        }
        mutateChat(chatId) { it.copy(draftText = trimmed) }
    }

    fun getChatDraft(chatId: Long): String = chatDrafts[chatId] ?: ""
}
