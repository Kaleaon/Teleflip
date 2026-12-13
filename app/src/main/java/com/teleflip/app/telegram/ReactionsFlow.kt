package com.teleflip.app.telegram

import android.util.Log
import com.teleflip.app.model.MessageModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Message reactions (optimistic toggle, available-reactions fetch,
 * added-reactions paging), extracted verbatim from TelegramManager
 * (CODE-01 slice 86). TelegramManager keeps delegating stubs; the
 * coroutine scope, TDLib client lookup, shared messages and
 * connection-state flows, query sender, sender-name resolver, and
 * operation-error reporter arrive as seams so behaviour is
 * unchanged.
 */
class ReactionsFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    private val connectionState: StateFlow<String>,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val resolveSenderName: suspend (TdApi.MessageSender?) -> String,
    private val reportOperationError: (String) -> Unit,
) {
    private val tag = "TelegramManager"

    fun toggleMessageReaction(
        chatId: Long,
        messageId: Long,
        emoji: String,
    ) {
        if (emoji.isBlank()) return
        val client = tdClient()
        if (client == null) {
            reportOperationError("TDLib is not initialized")
            return
        }
        val message = messages.value[chatId]?.find { it.id == messageId } ?: return
        val reactionType = ReactionMapper.toTdReactionType(emoji) ?: return
        val existingReaction = message.reactions.find { it.key == emoji }
        val shouldAdd = existingReaction?.isChosen != true
        val previousReactions = message.reactions
        val optimisticReactions = ReactionMapper.applyOptimisticToggle(previousReactions, emoji, shouldAdd)

        messages.update { current ->
            current + (
                chatId to
                    current[chatId].orEmpty().map { item ->
                        if (item.id == messageId) item.copy(reactions = optimisticReactions) else item
                    }
            )
        }

        try {
            val funcObj: TdApi.Function<*> =
                if (shouldAdd) {
                    TdApi.AddMessageReaction(chatId, messageId, reactionType, false, true)
                } else {
                    TdApi.RemoveMessageReaction(chatId, messageId, reactionType)
                }
            client.send(funcObj) { result ->
                if (result is TdApi.Error) {
                    messages.update { current ->
                        current + (
                            chatId to
                                current[chatId].orEmpty().map { item ->
                                    if (item.id == messageId && item.reactions == optimisticReactions) {
                                        item.copy(reactions = previousReactions)
                                    } else {
                                        item
                                    }
                                }
                        )
                    }
                    reportOperationError(result.message)
                }
            }
        } catch (e: Throwable) {
            messages.update { current ->
                current + (
                    chatId to
                        current[chatId].orEmpty().map { item ->
                            if (item.id == messageId && item.reactions == optimisticReactions) {
                                item.copy(reactions = previousReactions)
                            } else {
                                item
                            }
                        }
                )
            }
            Log.w(tag, "Reaction API dispatch skipped: ${e.message}")
        }
    }

    fun fetchAvailableReactions(
        chatId: Long,
        messageId: Long,
        rowSize: Int = ReactionMapper.AVAILABLE_REACTIONS_ROW_SIZE,
        onResult: (AvailableReactionsResult) -> Unit,
    ) {
        if (tdClient() == null || connectionState.value == "Offline") {
            scope.launch(Dispatchers.Main) {
                onResult(ReactionMapper.fallbackAvailableReactions())
            }
            return
        }
        scope.launch(Dispatchers.IO) {
            val response =
                try {
                    withTimeoutOrNull(2_500L) {
                        sendQuery(TdApi.GetMessageAvailableReactions(chatId, messageId, rowSize))
                    }
                } catch (_: Exception) {
                    null
                }
            val mapped =
                if (response is TdApi.AvailableReactions) {
                    ReactionMapper.fromAvailableReactions(response)
                } else {
                    ReactionMapper.fallbackAvailableReactions()
                }
            withContext(Dispatchers.Main) {
                onResult(mapped)
            }
        }
    }

    fun fetchMessageAddedReactions(
        chatId: Long,
        messageId: Long,
        reactionKey: String? = null,
        offset: String = "",
        limit: Int = ReactionMapper.ADDED_REACTIONS_PAGE_LIMIT,
        onResult: (AddedReactionsPage?) -> Unit,
    ) {
        if (tdClient() == null || connectionState.value == "Offline") {
            scope.launch(Dispatchers.Main) {
                onResult(null)
            }
            return
        }
        val boundedLimit = limit.coerceIn(1, ReactionMapper.ADDED_REACTIONS_PAGE_LIMIT)
        val filterType = reactionKey?.let { ReactionMapper.toTdReactionType(it) }
        scope.launch(Dispatchers.IO) {
            val response =
                try {
                    withTimeoutOrNull(5_000L) {
                        sendQuery(
                            TdApi.GetMessageAddedReactions(
                                chatId,
                                messageId,
                                filterType,
                                offset,
                                boundedLimit,
                            ),
                        )
                    }
                } catch (_: Exception) {
                    null
                }
            val page =
                if (response is TdApi.AddedReactions) {
                    val items =
                        response.reactions.orEmpty().mapNotNull { added ->
                            val key = ReactionMapper.reactionKey(added.type) ?: return@mapNotNull null
                            val senderName = resolveSenderName(added.senderId)
                            AddedReactionItem(
                                reactionKey = key,
                                senderName = senderName,
                                isOutgoing = added.isOutgoing,
                                date = added.date,
                            )
                        }
                    AddedReactionsPage(
                        totalCount = response.totalCount,
                        items = items,
                        nextOffset = response.nextOffset.orEmpty(),
                    )
                } else {
                    null
                }
            withContext(Dispatchers.Main) {
                onResult(page)
            }
        }
    }
}
