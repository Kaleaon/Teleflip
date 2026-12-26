package com.teleflip.app.telegram

import com.teleflip.app.calls.CallLabels
import com.teleflip.app.calls.CallLogEntry
import com.teleflip.app.calls.CallLogPage
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * The call-history log: searchCallMessages pages TDLib
 * SearchCallMessages results and mapCallLogMessage turns each
 * MessageCall into a CallLogEntry (peer name/avatar from the
 * chat + user caches, outcome via CallLabels). Extracted
 * verbatim from TelegramManager (CODE-01 slice 129);
 * TelegramManager keeps the public stub delegating here
 * (CallsScreen and TelegramCallHistoryTest call it). State
 * stays owned by TelegramManager and arrives by reference;
 * tdClient arrives as a provider, getDirectChatUserId and
 * formatTime as lambdas.
 */
class CallLogFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val userCache: BoundedCache<Long, TdApi.User>,
    private val getDirectChatUserId: (Long) -> Long?,
    private val formatTime: (Long) -> String,
) {
    fun searchCallMessages(
        offset: String = "",
        limit: Int = 30,
        onlyMissed: Boolean = false,
        onResult: (CallLogPage?, String?) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            scope.launch(Dispatchers.Main) {
                onResult(null, "Not connected to Telegram")
            }
            return
        }
        client.send(TdApi.SearchCallMessages(offset, limit, onlyMissed)) { result ->
            when (result) {
                is TdApi.FoundMessages -> {
                    val entries = result.messages?.mapNotNull { mapCallLogMessage(it) }.orEmpty()
                    val page =
                        CallLogPage(
                            entries = entries,
                            nextOffset = result.nextOffset.orEmpty(),
                            totalCount = result.totalCount,
                        )
                    scope.launch(Dispatchers.Main) { onResult(page, null) }
                }
                is TdApi.Error -> {
                    scope.launch(Dispatchers.Main) { onResult(null, result.message) }
                }
                else -> {
                    scope.launch(Dispatchers.Main) { onResult(null, "Unexpected call history response") }
                }
            }
        }
    }

    fun deleteCallMessage(
        chatId: Long,
        messageId: Long,
        revoke: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            scope.launch(Dispatchers.Main) {
                onResult(false, "Not connected to Telegram")
            }
            return
        }
        client.send(TdApi.DeleteMessages(chatId, longArrayOf(messageId), revoke)) { result ->
            when (result) {
                is TdApi.Ok -> scope.launch(Dispatchers.Main) { onResult(true, null) }
                is TdApi.Error -> scope.launch(Dispatchers.Main) { onResult(false, result.message) }
                else -> scope.launch(Dispatchers.Main) { onResult(false, "Unexpected delete call response") }
            }
        }
    }

    fun deleteAllCallMessages(
        revoke: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            scope.launch(Dispatchers.Main) {
                onResult(false, "Not connected to Telegram")
            }
            return
        }
        client.send(TdApi.DeleteAllCallMessages(revoke)) { result ->
            when (result) {
                is TdApi.Ok -> scope.launch(Dispatchers.Main) { onResult(true, null) }
                is TdApi.Error -> scope.launch(Dispatchers.Main) { onResult(false, result.message) }
                else -> scope.launch(Dispatchers.Main) { onResult(false, "Unexpected clear call history response") }
            }
        }
    }

    private fun mapCallLogMessage(msg: TdApi.Message): CallLogEntry? {
        val call = msg.content as? TdApi.MessageCall ?: return null
        val chat = chatMap[msg.chatId]
        val userId = getDirectChatUserId(msg.chatId) ?: msg.chatId
        val user = userCache[userId]
        val peerName =
            chat?.title?.takeIf { it.isNotBlank() }
                ?: user?.let { u ->
                    if (!u.lastName.isNullOrBlank()) "${u.firstName} ${u.lastName}" else u.firstName
                }?.takeIf { it.isNotBlank() }
                ?: "Chat #${msg.chatId}"
        val avatarLetters =
            chat?.avatarLetters?.takeIf { it.isNotBlank() }
                ?: peerName.split(" ").mapNotNull { it.firstOrNull()?.uppercaseChar() }.take(2).joinToString("").ifBlank { "TG" }
        val outcome = CallLabels.outcomeFor(msg.isOutgoing, call.discardReason, call.duration)
        val dateMillis = msg.date.toLong() * 1000L
        return CallLogEntry(
            messageId = msg.id,
            chatId = msg.chatId,
            userId = userId,
            peerName = peerName,
            avatarLetters = avatarLetters,
            avatarFilePath = chat?.avatarPath,
            isOutgoing = msg.isOutgoing,
            isVideo = call.isVideo,
            outcome = outcome,
            durationSec = call.duration,
            dateSec = msg.date,
            timeLabel = formatTime(dateMillis),
        )
    }
}
