package com.teleflip.app.telegram

import android.util.Log
import com.teleflip.app.model.BatchChatFetchPolicy
import com.teleflip.app.model.ChatModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.TdApi
import java.util.concurrent.atomic.AtomicInteger

/**
 * Batch chat fetching (dispatchChatBatches / fetchChatInBatch),
 * extracted verbatim from TelegramManager (CODE-01 slice 109).
 * TelegramManager keeps a delegating stub with the original
 * signature and chatBatchSize default; the coroutine scope,
 * shared chat map and query/chat callbacks arrive as seams so
 * behaviour is unchanged. The dead-chat id set moves with the
 * cluster; account switching clears it through the accessor at
 * the end of the class.
 */
class ChatBatchFlow(
    private val scope: CoroutineScope,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val addOrUpdateChat: (TdApi.Chat) -> Unit,
    private val tag: String,
) {
    // Chat ids TDLib answered "Chat not found" for in a batch fetch:
    // pagination keeps re-asking for the loaded prefix, and without
    // this every page re-spends GetChat slots (and used to file a
    // bug report) on ids that will never load. Capped via
    // BatchChatFetchPolicy.MAX_DEAD_CHAT_IDS.
    private val deadChatIds = java.util.Collections.synchronizedSet(HashSet<Long>())

    fun dispatchChatBatches(
        chatIds: LongArray,
        batchSize: Int,
        skipKnown: Boolean = false,
    ) {
        if (chatIds.isEmpty()) return
        val effectiveBatchSize = batchSize.coerceAtLeast(1)
        val semaphore = Semaphore(effectiveBatchSize)
        // Failure accounting for ONE coalesced summary (triage #1+#2):
        // timeouts and stale ids used to file a bug report per chat.
        val timeouts = AtomicInteger(0)
        val chatNotFound = AtomicInteger(0)
        val unexpected = AtomicInteger(0)
        val firstUnexpected = java.util.concurrent.atomic.AtomicReference<String?>(null)
        scope.launch {
            val jobs =
                chatIds.asList().mapNotNull { id ->
                    // Pagination re-asks for the whole loaded prefix every
                    // page: re-fetching chats already in the map wastes the
                    // GetChat slots the tail needs on a slow phone, so the
                    // Chats handler skips them (their updates still arrive
                    // via updateNewChat / updateChatPosition). Ids TDLib
                    // already called not-found are skipped the same way.
                    if (deadChatIds.contains(id)) return@mapNotNull null
                    if (skipKnown && synchronized(chatMap) { chatMap.containsKey(id) }) {
                        return@mapNotNull null
                    }
                    launch {
                        semaphore.withPermit {
                            fetchChatInBatch(id, timeouts, chatNotFound, unexpected, firstUnexpected)
                        }
                    }
                }
            jobs.joinAll()
            val summary =
                BatchChatFetchPolicy.summaryReport(
                    timeouts.get(),
                    chatNotFound.get(),
                    unexpected.get(),
                    firstUnexpected.get(),
                )
            if (summary != null) {
                com.teleflip.app.report.AdbReporter.reportError(tag, summary)
            } else if (timeouts.get() > 0 || chatNotFound.get() > 0) {
                Log.w(
                    tag,
                    "Batch chat fetch: ${timeouts.get()} timeout(s), " +
                        "${chatNotFound.get()} chat-not-found (local only)",
                )
            }
        }
    }

    private suspend fun fetchChatInBatch(
        id: Long,
        timeouts: AtomicInteger,
        chatNotFound: AtomicInteger,
        unexpected: AtomicInteger,
        firstUnexpected: java.util.concurrent.atomic.AtomicReference<String?>,
    ) {
        try {
            val result =
                withTimeoutOrNull(10000L) {
                    sendQuery(TdApi.GetChat(id))
                }
            if (result is TdApi.Chat) {
                addOrUpdateChat(result)
            } else if (result == null) {
                timeouts.incrementAndGet()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            when (BatchChatFetchPolicy.classifyError(e.message)) {
                BatchChatFetchPolicy.Failure.CHAT_NOT_FOUND -> {
                    chatNotFound.incrementAndGet()
                    synchronized(deadChatIds) {
                        if (BatchChatFetchPolicy.shouldRememberDead(deadChatIds.size)) {
                            deadChatIds.add(id)
                        }
                    }
                }
                BatchChatFetchPolicy.Failure.EXPECTED,
                BatchChatFetchPolicy.Failure.TIMEOUT,
                -> Unit
                BatchChatFetchPolicy.Failure.UNEXPECTED -> {
                    unexpected.incrementAndGet()
                    firstUnexpected.compareAndSet(null, e.message)
                }
            }
        }
    }

    /** Account switch: forget the previous account's dead chat ids. */
    fun clearDeadChatIds() {
        deadChatIds.clear()
    }
}
