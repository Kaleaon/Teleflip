package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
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
    private val chats: StateFlow<List<ChatModel>>,
    private val mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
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
            onResult(null, TelegramCallbackErrors.notInitialized("SecretChatFlow"))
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

    fun getSecretChatKeyHash(
        secretChatId: Int,
        onResult: (ByteArray?, String?) -> Unit,
    ) {
        val preflightError =
            when {
                tdClient() == null -> TelegramCallbackErrors.notInitialized("SecretChatFlow")
                secretChatId == 0 -> "Secret chat is not available"
                else -> null
            }
        if (preflightError != null) {
            onResult(null, preflightError)
            return
        }
        scope.launch {
            try {
                val secretChat = sendQuery(TdApi.GetSecretChat(secretChatId)) as? TdApi.SecretChat
                val (keyHash, error) = resolveKeyHashResult(secretChat)
                withContext(Dispatchers.Main) { onResult(keyHash, error) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(null, e.message ?: "Could not load encryption key") }
            }
        }
    }

    private fun resolveKeyHashResult(secretChat: TdApi.SecretChat?): Pair<ByteArray?, String?> =
        when (secretChat?.state) {
            is TdApi.SecretChatStateReady -> {
                val hash = secretChat.keyHash
                if (hash != null && hash.isNotEmpty()) {
                    hash.copyOf() to null
                } else {
                    null to "Encryption key is not available yet"
                }
            }
            is TdApi.SecretChatStatePending ->
                null to "Encryption key is not ready until the contact accepts the secret chat"
            is TdApi.SecretChatStateClosed ->
                null to "This secret chat is closed"
            else ->
                null to "Could not load encryption key"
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
        mutateChat(chatId) { it.copy(selfDestructTimerSec = autoDeleteTime) }
    }
}
