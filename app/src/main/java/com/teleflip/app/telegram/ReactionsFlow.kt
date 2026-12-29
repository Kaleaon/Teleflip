package com.teleflip.app.telegram

import android.util.Log
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.PaidReactorSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    private val findFallbackMessage: (Long, Long) -> MessageModel? = { _, _ -> null },
    private val onOptimisticReactionsChanged: (Long, Long, List<com.teleflip.app.model.MessageReactionSummary>) -> Unit = { _, _, _ -> },
) {
    private val tag = "TelegramManager"

    private val _defaultReactionEmoji = MutableStateFlow(ReactionMapper.DEFAULT_REACTION_EMOJI)
    val defaultReactionEmoji: StateFlow<String> = _defaultReactionEmoji.asStateFlow()

    fun applyDefaultReactionType(reactionType: TdApi.ReactionType?) {
        _defaultReactionEmoji.value = resolveDefaultReactionEmoji(reactionType)
    }

    fun setDefaultReactionType(
        emoji: String,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val reactionType =
            if (emoji.isBlank() || emoji == ReactionMapper.PAID_KEY) {
                null
            } else {
                ReactionMapper.toTdReactionType(emoji)
            }
        val client = tdClient()
        when {
            reactionType == null -> {
                onResult?.invoke(false, "Invalid reaction")
            }
            client == null -> {
                reportOperationError("TDLib is not initialized")
                onResult?.invoke(false, TelegramCallbackErrors.notInitialized("ReactionsFlow"))
            }
            else -> {
                val previous = _defaultReactionEmoji.value
                _defaultReactionEmoji.value = emoji
                try {
                    client.send(TdApi.SetDefaultReactionType(reactionType)) { result ->
                        if (result is TdApi.Error) {
                            if (_defaultReactionEmoji.value == emoji) {
                                _defaultReactionEmoji.value = previous
                            }
                            val msg = result.message ?: "Could not update quick reaction"
                            reportOperationError(msg)
                            scope.launch(Dispatchers.Main) {
                                onResult?.invoke(false, msg)
                            }
                        } else {
                            scope.launch(Dispatchers.Main) {
                                onResult?.invoke(true, null)
                            }
                        }
                    }
                } catch (e: Throwable) {
                    if (_defaultReactionEmoji.value == emoji) {
                        _defaultReactionEmoji.value = previous
                    }
                    val msg = e.message ?: "Could not update quick reaction"
                    Log.w(tag, "SetDefaultReactionType dispatch skipped: $msg")
                    onResult?.invoke(false, msg)
                }
            }
        }
    }

    fun toggleMessageReaction(
        chatId: Long,
        messageId: Long,
        emoji: String,
    ) {
        if (emoji.isBlank() || emoji == ReactionMapper.PAID_KEY) return
        val client = tdClient()
        if (client == null) {
            reportOperationError("TDLib is not initialized")
            return
        }
        val message = messages.value[chatId]?.find { it.id == messageId } ?: findFallbackMessage(chatId, messageId) ?: return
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
        onOptimisticReactionsChanged(chatId, messageId, optimisticReactions)

        try {
            val funcObj: TdApi.Function<*> =
                if (shouldAdd) {
                    TdApi.AddMessageReaction(chatId, messageId, reactionType, false, true)
                } else {
                    TdApi.RemoveMessageReaction(chatId, messageId, reactionType)
                }
            client.send(funcObj) { result ->
                if (result is TdApi.Error) {
                    revertOptimisticReactions(chatId, messageId, optimisticReactions, previousReactions)
                    reportOperationError(formatReactionError(result.message))
                }
            }
        } catch (e: Throwable) {
            revertOptimisticReactions(chatId, messageId, optimisticReactions, previousReactions)
            Log.w(tag, "Reaction API dispatch skipped: ${e.message}")
        }
    }

    private fun revertOptimisticReactions(
        chatId: Long,
        messageId: Long,
        optimisticReactions: List<com.teleflip.app.model.MessageReactionSummary>,
        previousReactions: List<com.teleflip.app.model.MessageReactionSummary>,
    ) {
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
        onOptimisticReactionsChanged(chatId, messageId, previousReactions)
    }

    private fun formatReactionError(rawMessage: String?): String =
        if (com.teleflip.app.model.SavedMessagesPolicy.isPremiumRequiredError(rawMessage)) {
            com.teleflip.app.model.SavedMessagesPolicy.premiumRequiredMessage()
        } else {
            rawMessage ?: "Could not update reaction"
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

    fun addPaidMessageReaction(
        chatId: Long,
        messageId: Long,
        starCount: Long,
        type: PaidReactionSenderChoice,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (starCount <= 0L) {
            scope.launch(Dispatchers.Main) {
                onResult(false, "Star count must be at least 1")
            }
            return
        }
        if (tdClient() == null || connectionState.value == "Offline") {
            scope.launch(Dispatchers.Main) {
                onResult(false, TelegramCallbackErrors.notInitialized("ReactionsFlow"))
            }
            return
        }
        scope.launch(Dispatchers.IO) {
            val addResponse =
                try {
                    withTimeoutOrNull(PAID_REACTION_TIMEOUT_MS) {
                        sendQuery(
                            TdApi.AddPendingPaidMessageReaction(
                                chatId,
                                messageId,
                                starCount,
                                type.toTdPaidReactionType(),
                            ),
                        )
                    }
                } catch (e: Exception) {
                    TdApi.Error(0, e.message ?: "Could not send Star reaction")
                }
            if (addResponse !is TdApi.Ok) {
                val msg = (addResponse as? TdApi.Error)?.message ?: "Could not send Star reaction"
                withContext(Dispatchers.Main) { onResult(false, msg) }
                return@launch
            }
            val commitResponse =
                try {
                    withTimeoutOrNull(PAID_REACTION_TIMEOUT_MS) {
                        sendQuery(TdApi.CommitPendingPaidMessageReactions(chatId, messageId))
                    }
                } catch (e: Exception) {
                    TdApi.Error(0, e.message ?: "Could not commit Star reaction")
                }
            if (commitResponse is TdApi.Ok) {
                applyOptimisticPaidReactionUpdate(chatId, messageId, starCount)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } else {
                runCatching {
                    withTimeoutOrNull(2_000L) {
                        sendQuery(TdApi.RemovePendingPaidMessageReactions(chatId, messageId))
                    }
                }
                val msg = (commitResponse as? TdApi.Error)?.message ?: "Could not commit Star reaction"
                withContext(Dispatchers.Main) { onResult(false, msg) }
            }
        }
    }

    fun setPaidMessageReactionType(
        chatId: Long,
        messageId: Long,
        type: PaidReactionSenderChoice,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient() == null || connectionState.value == "Offline") {
            scope.launch(Dispatchers.Main) {
                onResult(false, TelegramCallbackErrors.notInitialized("ReactionsFlow"))
            }
            return
        }
        scope.launch(Dispatchers.IO) {
            val response =
                try {
                    withTimeoutOrNull(PAID_REACTION_TIMEOUT_MS) {
                        sendQuery(
                            TdApi.SetPaidMessageReactionType(
                                chatId,
                                messageId,
                                type.toTdPaidReactionType(),
                            ),
                        )
                    }
                } catch (e: Exception) {
                    TdApi.Error(0, e.message ?: "Could not update Star reaction privacy")
                }
            if (response is TdApi.Ok) {
                applyOptimisticPaidReactionTypeUpdate(chatId, messageId, type)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } else {
                val msg = (response as? TdApi.Error)?.message ?: "Could not update Star reaction privacy"
                withContext(Dispatchers.Main) { onResult(false, msg) }
            }
        }
    }

    fun fetchAvailablePaidReactionSenders(
        chatId: Long,
        onResult: (List<PaidReactionSenderChoice.Chat>) -> Unit,
    ) {
        if (tdClient() == null || connectionState.value == "Offline") {
            scope.launch(Dispatchers.Main) { onResult(emptyList()) }
            return
        }
        scope.launch(Dispatchers.IO) {
            val response =
                try {
                    withTimeoutOrNull(5_000L) {
                        sendQuery(TdApi.GetChatAvailablePaidMessageReactionSenders(chatId))
                    }
                } catch (_: Exception) {
                    null
                }
            val channels =
                if (response is TdApi.MessageSenders) {
                    response.senders.orEmpty().mapNotNull { sender ->
                        val chatSender = sender as? TdApi.MessageSenderChat ?: return@mapNotNull null
                        val title = resolveSenderName(chatSender).ifBlank { "Channel" }
                        PaidReactionSenderChoice.Chat(chatSender.chatId, title)
                    }
                } else {
                    emptyList()
                }
            withContext(Dispatchers.Main) { onResult(channels) }
        }
    }

    fun resolvePaidReactorNames(
        reactors: List<PaidReactorSummary>,
        onResult: (List<PaidReactorSummary>) -> Unit,
    ) {
        if (reactors.isEmpty() || tdClient() == null || connectionState.value == "Offline") {
            scope.launch(Dispatchers.Main) { onResult(reactors) }
            return
        }
        scope.launch(Dispatchers.IO) {
            val resolved =
                reactors.map { reactor ->
                    if (reactor.isAnonymous || reactor.senderName.isNotBlank() || reactor.senderId == 0L) {
                        reactor
                    } else {
                        val tdSender: TdApi.MessageSender =
                            if (reactor.isChatSender) {
                                TdApi.MessageSenderChat(reactor.senderId)
                            } else {
                                TdApi.MessageSenderUser(reactor.senderId)
                            }
                        val name =
                            try {
                                resolveSenderName(tdSender)
                            } catch (_: Exception) {
                                ""
                            }
                        if (name.isNotBlank()) reactor.copy(senderName = name) else reactor
                    }
                }
            withContext(Dispatchers.Main) { onResult(resolved) }
        }
    }

    private fun applyOptimisticPaidReactionUpdate(
        chatId: Long,
        messageId: Long,
        starCount: Long,
    ) {
        messages.update { current ->
            val list = current[chatId] ?: return@update current
            current + (
                chatId to
                    list.map { item ->
                        if (item.id == messageId) {
                            item.copy(
                                reactions = ReactionMapper.applyOptimisticPaidReaction(item.reactions, starCount),
                            )
                        } else {
                            item
                        }
                    }
            )
        }
    }

    private fun applyOptimisticPaidReactionTypeUpdate(
        chatId: Long,
        messageId: Long,
        type: PaidReactionSenderChoice,
    ) {
        messages.update { current ->
            val list = current[chatId] ?: return@update current
            current + (
                chatId to
                    list.map { item ->
                        if (item.id == messageId && item.paidReactors.any { it.isMe }) {
                            val updatedReactors =
                                item.paidReactors.map { reactor ->
                                    if (!reactor.isMe) {
                                        reactor
                                    } else {
                                        when (type) {
                                            is PaidReactionSenderChoice.Anonymous ->
                                                reactor.copy(
                                                    senderId = 0L,
                                                    isChatSender = false,
                                                    senderName = "Anonymous",
                                                    isAnonymous = true,
                                                )
                                            is PaidReactionSenderChoice.Regular ->
                                                reactor.copy(
                                                    isChatSender = false,
                                                    senderName = if (reactor.isAnonymous) "" else reactor.senderName,
                                                    isAnonymous = false,
                                                )
                                            is PaidReactionSenderChoice.Chat ->
                                                reactor.copy(
                                                    senderId = type.chatId,
                                                    isChatSender = true,
                                                    senderName = type.title,
                                                    isAnonymous = false,
                                                )
                                        }
                                    }
                                }
                            item.withSecondaryMetadata { meta -> meta.copy(paidReactors = updatedReactors) }
                        } else {
                            item
                        }
                    }
            )
        }
    }

    companion object {
        private const val PAID_REACTION_TIMEOUT_MS = 10_000L
    }
}
