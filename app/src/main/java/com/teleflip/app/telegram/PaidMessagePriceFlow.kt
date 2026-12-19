package com.teleflip.app.telegram

import android.util.Log
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MemoryTrimPolicy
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
    private val nowMs: () -> Long = { System.currentTimeMillis() },
    private val refreshTtlMs: Long = DEFAULT_REFRESH_TTL_MS,
) {
    private val _outgoingPaidMessageStarCounts = MutableStateFlow<Map<Long, Long>>(emptyMap())
    val outgoingPaidMessageStarCounts: StateFlow<Map<Long, Long>> = _outgoingPaidMessageStarCounts.asStateFlow()

    private val lastRefreshedAtMs = BoundedCache<Long, Long>(MAX_REFRESH_TIMESTAMP_ENTRIES)
    private val inFlightLock = Any()
    private val inFlightWaiters = mutableMapOf<Long, MutableList<(Long) -> Unit>>()

    fun getOutgoingPaidMessageStarCount(chatId: Long): Long = _outgoingPaidMessageStarCounts.value[chatId] ?: chatMap[chatId]?.paidMessageStarCount ?: 0L

    fun updateOutgoingPaidMessageStarCount(
        chatId: Long,
        starCount: Long,
    ) {
        if (chatId == 0L) return
        val clamped = starCount.coerceAtLeast(0L)
        lastRefreshedAtMs[chatId] = nowMs()
        if (clamped == 0L) {
            if (_outgoingPaidMessageStarCounts.value.containsKey(chatId)) {
                _outgoingPaidMessageStarCounts.update { current ->
                    if (current.containsKey(chatId)) current - chatId else current
                }
            }
        } else if (_outgoingPaidMessageStarCounts.value[chatId] != clamped) {
            _outgoingPaidMessageStarCounts.update { current ->
                if (current[chatId] != clamped) current + (chatId to clamped) else current
            }
        }
        mutateChat(chatId) {
            if (it.paidMessageStarCount != clamped) it.copy(paidMessageStarCount = clamped) else it
        }
    }

    fun refreshOutgoingPaidMessageStarCount(
        chatId: Long,
        forceRefresh: Boolean = false,
        onResult: ((Long) -> Unit)? = null,
    ) {
        if (chatId == 0L) {
            onResult?.invoke(0L)
            return
        }
        if (!forceRefresh && tryServeFreshOrDeduplicate(chatId, onResult)) return
        scope.launch {
            var freshPrice = getOutgoingPaidMessageStarCount(chatId)
            val callbacks =
                try {
                    freshPrice =
                        try {
                            fetchOutgoingPrice(chatId)
                        } catch (e: Exception) {
                            Log.w(tag, "Failed to refresh paid message price for chat $chatId: ${e.message}")
                            getOutgoingPaidMessageStarCount(chatId)
                        }
                    completeInFlightCallbacks(chatId, forceRefresh, onResult)
                } finally {
                    if (!forceRefresh) {
                        synchronized(inFlightLock) { inFlightWaiters.remove(chatId) }
                    }
                }
            deliverCallbacks(callbacks, freshPrice)
        }
    }

    private fun isFresh(chatId: Long): Boolean {
        val lastRefreshed = lastRefreshedAtMs[chatId] ?: return false
        val age = nowMs() - lastRefreshed
        return age in 0 until refreshTtlMs
    }

    private fun tryServeFreshOrDeduplicate(
        chatId: Long,
        onResult: ((Long) -> Unit)?,
    ): Boolean {
        if (isFresh(chatId)) {
            onResult?.invoke(getOutgoingPaidMessageStarCount(chatId))
            return true
        }
        return synchronized(inFlightLock) {
            val existing = inFlightWaiters[chatId]
            if (existing != null) {
                if (onResult != null) existing.add(onResult)
                true
            } else {
                val waiters = mutableListOf<(Long) -> Unit>()
                if (onResult != null) waiters.add(onResult)
                inFlightWaiters[chatId] = waiters
                false
            }
        }
    }

    private fun completeInFlightCallbacks(
        chatId: Long,
        forceRefresh: Boolean,
        onResult: ((Long) -> Unit)?,
    ): List<(Long) -> Unit> =
        if (forceRefresh) {
            listOfNotNull(onResult)
        } else {
            synchronized(inFlightLock) { inFlightWaiters.remove(chatId).orEmpty() }
        }

    private suspend fun deliverCallbacks(
        callbacks: List<(Long) -> Unit>,
        price: Long,
    ) {
        if (callbacks.isEmpty()) return
        try {
            withContext(Dispatchers.Main) {
                callbacks.forEach { it(price) }
            }
        } catch (e: Throwable) {
            callbacks.forEach { it(price) }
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

    fun onTrimMemory(level: Int) {
        if (MemoryTrimPolicy.shouldClearLookupCaches(level)) {
            clear()
        }
    }

    fun clear() {
        _outgoingPaidMessageStarCounts.value = emptyMap()
        lastRefreshedAtMs.clear()
    }

    companion object {
        internal const val DEFAULT_REFRESH_TTL_MS = 5L * 60L * 1000L
        internal const val MAX_REFRESH_TIMESTAMP_ENTRIES = 256
    }
}
