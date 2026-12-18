package com.teleflip.app.telegram

import android.util.Log
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi

/**
 * Tracks per-chat outgoing Telegram Star prices from TDLib `UserFullInfo`,
 * `SupergroupFullInfo`, and `MessagePaidMessagePriceChanged` updates.
 */
class PaidMessagePriceFlow(
    private val scope: CoroutineScope,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val supergroupToChatIdMap: BoundedCache<Long, Long>,
    private val mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    private val tag: String,
) {
    private val _outgoingPaidMessageStarCounts = MutableStateFlow<Map<Long, Long>>(emptyMap())
    val outgoingPaidMessageStarCounts: StateFlow<Map<Long, Long>> = _outgoingPaidMessageStarCounts.asStateFlow()

    fun getOutgoingPaidMessageStarCount(chatId: Long): Long = _outgoingPaidMessageStarCounts.value[chatId] ?: chatMap[chatId]?.paidMessageStarCount ?: 0L

    fun updateOutgoingPaidMessageStarCount(
        chatId: Long,
        starCount: Long,
    ) {
        if (chatId == 0L) return
        val clamped = starCount.coerceAtLeast(0L)
        if (_outgoingPaidMessageStarCounts.value[chatId] != clamped) {
            _outgoingPaidMessageStarCounts.update { current -> current + (chatId to clamped) }
        }
        mutateChat(chatId) {
            if (it.paidMessageStarCount != clamped) it.copy(paidMessageStarCount = clamped) else it
        }
    }

    fun refreshOutgoingPaidMessageStarCount(
        chatId: Long,
        onResult: ((Long) -> Unit)? = null,
    ) {
        if (chatId == 0L) {
            onResult?.invoke(0L)
            return
        }
        scope.launch {
            val freshPrice =
                try {
                    fetchOutgoingPrice(chatId)
                } catch (e: Exception) {
                    Log.w(tag, "Failed to refresh paid message price for chat $chatId: ${e.message}")
                    getOutgoingPaidMessageStarCount(chatId)
                }
            if (onResult != null) {
                try {
                    withContext(Dispatchers.Main) { onResult(freshPrice) }
                } catch (e: Throwable) {
                    onResult(freshPrice)
                }
            }
        }
    }

    private suspend fun fetchOutgoingPrice(chatId: Long): Long {
        val chat =
            withTimeoutOrNull(3000L) {
                sendQuery(TdApi.GetChat(chatId))
            } as? TdApi.Chat
        val fetched =
            when (val type = chat?.type) {
                is TdApi.ChatTypePrivate -> {
                    val fullInfo =
                        withTimeoutOrNull(3000L) {
                            sendQuery(TdApi.GetUserFullInfo(type.userId))
                        } as? TdApi.UserFullInfo
                    fullInfo?.outgoingPaidMessageStarCount
                }
                is TdApi.ChatTypeSupergroup -> {
                    supergroupToChatIdMap[type.supergroupId] = chatId
                    val fullInfo =
                        withTimeoutOrNull(3000L) {
                            sendQuery(TdApi.GetSupergroupFullInfo(type.supergroupId))
                        } as? TdApi.SupergroupFullInfo
                    fullInfo?.outgoingPaidMessageStarCount
                }
                else -> null
            }
        return if (fetched != null) {
            val clamped = fetched.coerceAtLeast(0L)
            updateOutgoingPaidMessageStarCount(chatId, clamped)
            clamped
        } else {
            getOutgoingPaidMessageStarCount(chatId)
        }
    }

    fun clear() {
        _outgoingPaidMessageStarCounts.value = emptyMap()
    }
}
