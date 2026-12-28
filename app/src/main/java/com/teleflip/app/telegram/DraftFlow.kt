package com.teleflip.app.telegram

import com.teleflip.app.model.ChatDraft
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.QuoteReplyPolicy
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.util.concurrent.ConcurrentHashMap

/**
 * Chat draft save / cloud-sync handling, extracted from
 * TelegramManager (CODE-01 slice 96). Stores both draft text
 * and active reply targets (including optional quoted snippets)
 * in [ChatDraft] and syncs them via [TdApi.DraftMessage].
 */
class DraftFlow(
    private val chatDrafts: ConcurrentHashMap<Long, ChatDraft>,
    private val mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    private val parseFormattedText: (String) -> TdApi.FormattedText,
    private val tdClient: () -> Client?,
    private val resultHandler: Client.ResultHandler,
) {
    fun saveChatDraft(
        chatId: Long,
        draftText: String,
        replyToMessageId: Long = 0L,
        quoteText: String? = null,
        quotePosition: Int = 0,
    ) {
        // Keep any effect / suggested-post info
        // synced from another client; local edits
        // carry no such choice of their own.
        val draft =
            normalizeDraft(
                draftText,
                replyToMessageId,
                quoteText,
                quotePosition,
                chatDrafts[chatId],
            )
        if (draft.isEmpty) {
            chatDrafts.remove(chatId)
        } else {
            chatDrafts[chatId] = draft
        }
        mutateChat(chatId) { it.copy(draftText = draft.text) }

        val draftMessage =
            if (!draft.isEmpty) {
                val replyTo = buildReplyTo(draft)
                TdApi.DraftMessage(
                    replyTo,
                    (System.currentTimeMillis() / 1000).toInt(),
                    TdApi.DraftMessageContentText(
                        parseFormattedText(draft.text),
                        null,
                    ),
                    draft.effectId,
                    buildSuggestedPostInfo(draft),
                )
            } else {
                null
            }
        val req = TdApi.SetChatDraftMessage(chatId, null, draftMessage)
        tdClient()?.send(req, resultHandler)
    }

    fun handleChatDraftUpdated(
        chatId: Long,
        draft: ChatDraft,
    ) {
        val normalized =
            normalizeDraft(draft.text, draft.replyToMessageId, draft.quoteText, draft.quotePosition, draft)
        if (normalized.isEmpty) {
            chatDrafts.remove(chatId)
        } else {
            chatDrafts[chatId] = normalized
        }
        mutateChat(chatId) { it.copy(draftText = normalized.text) }
    }

    fun handleChatDraftUpdated(
        chatId: Long,
        draftText: String,
    ) = handleChatDraftUpdated(chatId, ChatDraft(text = draftText))

    fun getChatDraft(chatId: Long): String = chatDrafts[chatId]?.text ?: ""

    fun getChatDraftState(chatId: Long): ChatDraft? = chatDrafts[chatId]

    private fun normalizeDraft(
        draftText: String,
        replyToMessageId: Long,
        quoteText: String?,
        quotePosition: Int,
        synced: ChatDraft? = null,
    ): ChatDraft {
        val trimmed = draftText.trim()
        val normalizedReplyId = if (replyToMessageId > 0L) replyToMessageId else 0L
        val normalizedQuote =
            quoteText
                ?.takeIf { normalizedReplyId != 0L && it.isNotEmpty() }
                ?.let { QuoteReplyPolicy.clampQuoteText(it) }
        val normalizedQuotePos = if (normalizedQuote != null) quotePosition.coerceAtLeast(0) else 0
        return ChatDraft(
            text = trimmed,
            replyToMessageId = normalizedReplyId,
            quoteText = normalizedQuote,
            quotePosition = normalizedQuotePos,
            effectId = (synced?.effectId ?: 0L).coerceAtLeast(0L),
            suggestedPostStarCount = (synced?.suggestedPostStarCount ?: 0L).coerceAtLeast(0L),
            suggestedPostGramCentCount = (synced?.suggestedPostGramCentCount ?: 0L).coerceAtLeast(0L),
            suggestedPostSendDate = (synced?.suggestedPostSendDate ?: 0).coerceAtLeast(0),
        )
    }

    private fun buildSuggestedPostInfo(draft: ChatDraft): TdApi.InputSuggestedPostInfo? {
        val price =
            when {
                draft.suggestedPostStarCount > 0L ->
                    TdApi.SuggestedPostPriceStar(draft.suggestedPostStarCount)
                draft.suggestedPostGramCentCount > 0L ->
                    TdApi.SuggestedPostPriceGram(draft.suggestedPostGramCentCount)
                else -> null
            }
        if (price == null && draft.suggestedPostSendDate == 0) return null
        return TdApi.InputSuggestedPostInfo(price, draft.suggestedPostSendDate)
    }

    private fun buildReplyTo(draft: ChatDraft): TdApi.InputMessageReplyTo? {
        if (draft.replyToMessageId == 0L) return null
        val quote =
            draft.quoteText?.takeIf { it.isNotEmpty() }?.let { text ->
                TdApi.InputTextQuote(
                    TdApi.FormattedText(text, emptyArray()),
                    emptyArray(),
                    draft.quotePosition,
                )
            }
        return TdApi.InputMessageReplyToMessage(draft.replyToMessageId, quote, 0, "")
    }

    companion object {
        fun fromTdDraft(draftMessage: TdApi.DraftMessage?): ChatDraft {
            if (draftMessage == null) return ChatDraft()
            val text = (draftMessage.content as? TdApi.DraftMessageContentText)?.text?.text.orEmpty().trim()
            val replyTo = draftMessage.replyTo as? TdApi.InputMessageReplyToMessage
            val replyToMessageId = replyTo?.messageId?.takeIf { it > 0L } ?: 0L
            val quoteText =
                replyTo?.quote?.text?.text
                    ?.takeIf { replyToMessageId != 0L && it.isNotEmpty() }
                    ?.let { QuoteReplyPolicy.clampQuoteText(it) }
            val quotePosition = if (quoteText != null) (replyTo?.quote?.position ?: 0).coerceAtLeast(0) else 0
            return ChatDraft(
                text = text,
                replyToMessageId = replyToMessageId,
                quoteText = quoteText,
                quotePosition = quotePosition,
                effectId = draftMessage.effectId.coerceAtLeast(0L),
                suggestedPostStarCount =
                    (draftMessage.suggestedPostInfo?.price as? TdApi.SuggestedPostPriceStar)
                        ?.starCount?.coerceAtLeast(0L) ?: 0L,
                suggestedPostGramCentCount =
                    (draftMessage.suggestedPostInfo?.price as? TdApi.SuggestedPostPriceGram)
                        ?.gramCentCount?.coerceAtLeast(0L) ?: 0L,
                suggestedPostSendDate =
                    (draftMessage.suggestedPostInfo?.sendDate ?: 0).coerceAtLeast(0),
            )
        }
    }
}
