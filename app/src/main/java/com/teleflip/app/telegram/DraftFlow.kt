package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.util.concurrent.ConcurrentHashMap

/**
 * Chat draft save / cloud-sync handling, extracted verbatim from
 * TelegramManager (CODE-01 slice 96). TelegramManager keeps
 * delegating stubs; the draft map and chat map (both by
 * reference, so synchronized blocks guard the same objects),
 * chat state flow, coalesced-flush scheduler, chat-list sorter,
 * formatted-text parser, TDLib client provider, and result
 * handler arrive as seams so behaviour is unchanged.
 */
class DraftFlow(
    private val chatDrafts: ConcurrentHashMap<Long, String>,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val chats: MutableStateFlow<List<ChatModel>>,
    private val scheduleChatListFlush: () -> Unit,
    private val sortChatList: (List<ChatModel>) -> List<ChatModel>,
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
        synchronized(chatMap) {
            val existing = chatMap[chatId]
            if (existing != null) chatMap[chatId] = existing.copy(draftText = trimmed)
        }
        // Perf round 2: coalesced flush instead of an immediate
        // whole-list emission per draft save (the collector
        // re-filters and re-submits the entire chat list).
        scheduleChatListFlush()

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
        synchronized(chatMap) {
            val existing = chatMap[chatId]
            if (existing != null) chatMap[chatId] = existing.copy(draftText = trimmed)
        }
        // Immediate emission, unlike saveChatDraft's coalesced
        // flush: a cloud draft sync is a rare remote event, not a
        // per-keystroke local save, and chats.value must carry the
        // synced draft at once (CI #1005: coalescing here left the
        // published list stale and broke draft-sync semantics).
        chats.value = synchronized(chatMap) { sortChatList(chatMap.values.toList()) }
    }

    fun getChatDraft(chatId: Long): String = chatDrafts[chatId] ?: ""
}
