package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Secret chats and the message auto-delete (self-destruct) timer,
 * extracted verbatim from TelegramManager (CODE-01 slice 93).
 * TelegramManager keeps delegating stubs; scope, the TDLib client
 * lookup, the chat list, the pending/chat maps (passed by
 * reference so their synchronized blocks keep guarding the same
 * objects), the suspending query runner, created-chat caching,
 * and operation-error reporting arrive as seams so behaviour is
 * unchanged.
 */
class SecretChatFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val chats: MutableStateFlow<List<ChatModel>>,
    private val pendingChats: MutableMap<Long, ChatModel>,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val cacheCreatedChat: (TdApi.Chat) -> ChatModel,
    private val reportOperationError: (String) -> Unit,
) {
    fun startSecretChat(
        targetQueryOrName: String,
        userId: Long = 0L,
        onResult: (ChatModel?, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(null, "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val resolvedId =
                    if (userId != 0L) {
                        userId
                    } else {
                        val chat = sendQuery(TdApi.SearchPublicChat(targetQueryOrName.trim().removePrefix("@"))) as TdApi.Chat
                        (chat.type as? TdApi.ChatTypePrivate)?.userId ?: error("Select a Telegram user")
                    }
                val chat = sendQuery(TdApi.CreateNewSecretChat(resolvedId)) as TdApi.Chat
                val model = cacheCreatedChat(chat)
                withContext(Dispatchers.Main) { onResult(model, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(null, e.message ?: "Could not start secret chat") }
            }
        }
    }

    fun setSelfDestructTimer(
        chatId: Long,
        seconds: Int,
        onResult: ((Boolean, String?, Int) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                val validSeconds = seconds.coerceAtLeast(0)
                val targetChat = chats.value.find { it.id == chatId }
                if (targetChat != null && (targetChat.chatType == ChatType.GROUP || targetChat.chatType == ChatType.CHANNEL)) {
                    val me = sendQuery(TdApi.GetMe()) as? TdApi.User
                    if (me != null) {
                        val member = sendQuery(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id))) as? TdApi.ChatMember
                        val status = member?.status
                        val isAdminOrCreator = status is TdApi.ChatMemberStatusCreator || status is TdApi.ChatMemberStatusAdministrator
                        if (!isAdminOrCreator) {
                            val errStr = "Only administrators can change auto-delete timer in groups or channels"
                            reportOperationError(errStr)
                            withContext(Dispatchers.Main) { onResult?.invoke(false, errStr, 0) }
                            return@launch
                        }
                    }
                }
                sendQuery(TdApi.SetChatMessageAutoDeleteTime(chatId, validSeconds))
                handleChatMessageAutoDeleteTimeUpdated(chatId, validSeconds)
                withContext(Dispatchers.Main) { onResult?.invoke(true, null, validSeconds) }
            } catch (e: Exception) {
                val errMsg = e.message ?: "Could not update message timer"
                reportOperationError(errMsg)
                withContext(Dispatchers.Main) { onResult?.invoke(false, errMsg, 0) }
            }
        }
    }

    fun setSelfDestructTimer(
        chatId: Long,
        seconds: Int,
        onResult: ((Int) -> Unit)?,
    ) {
        setSelfDestructTimer(chatId, seconds) { success, _, appliedSec ->
            if (success) {
                onResult?.invoke(appliedSec)
            }
        }
    }

    fun handleChatMessageAutoDeleteTimeUpdated(
        chatId: Long,
        autoDeleteTime: Int,
    ) {
        synchronized(pendingChats) {
            pendingChats[chatId]?.let {
                pendingChats[chatId] = it.copy(selfDestructTimerSec = autoDeleteTime)
            }
        }
        synchronized(chatMap) {
            val existing = chatMap[chatId]
            if (existing != null) {
                chatMap[chatId] = existing.copy(selfDestructTimerSec = autoDeleteTime)
            }
        }
        chats.update { chats ->
            chats.map { if (it.id == chatId) it.copy(selfDestructTimerSec = autoDeleteTime) else it }
        }
    }
}
