package com.teleflip.app.telegram

import android.util.Log
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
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
        // No GetChat here: refresh runs on every openChat, and a
        // GetChat round-trip per open both wastes the flip phone's
        // radio and races the notification gate's own GetChat
        // lookup (ChatNotificationDismissalTest: an open chat must
        // never trigger a GetChat). A private/bot chat id is the
        // user id in TDLib, so direct chats refresh straight from
        // GetUserFullInfo. Group/channel prices arrive via
        // UpdateSupergroupFullInfo and
        // MessagePaidMessagePriceChanged, already wired. A chat
        // not yet in the map with a positive id is still a
        // private chat (group/supergroup ids are negative), so
        // it refreshes the same way instead of keeping a stale
        // cached price after ALLOW_PAYMENT_REQUIRED.
        val chatType = synchronized(chatMap) { chatMap[chatId]?.chatType }
        val isDirectChat =
            chatType == ChatType.DIRECT ||
                chatType == ChatType.BOT ||
                (chatType == null && chatId > 0L)
        val fetched =
            if (isDirectChat) {
                val fullInfo =
                    withTimeoutOrNull(3000L) {
                        sendQuery(TdApi.GetUserFullInfo(chatId))
                    } as? TdApi.UserFullInfo
                fullInfo?.outgoingPaidMessageStarCount
            } else {
                null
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
