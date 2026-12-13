package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ReportChatPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Chat archive toggling, chat reporting, group/channel creation,
 * and local title application, extracted verbatim from
 * TelegramManager (CODE-01 slice 97). TelegramManager keeps
 * delegating stubs; the scope, TDLib client provider, chat and
 * pending-chat maps (by reference, so synchronized blocks guard
 * the same objects), chat state flow, query sender, chat-cache
 * updater, time formatter, and operation-error reporting arrive
 * as seams so behaviour is unchanged.
 */
@Suppress("LongParameterList")
class ChatAdminFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val pendingChats: MutableMap<Long, ChatModel>,
    private val chats: MutableStateFlow<List<ChatModel>>,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val addOrUpdateChat: (TdApi.Chat) -> Unit,
    private val formatTime: (Long) -> String,
    private val reportOperationError: (String) -> Unit,
) {
    fun toggleChatArchived(
        chatId: Long,
        currentArchived: Boolean,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val newValue = !currentArchived
        synchronized(chatMap) {
            val existing = chatMap[chatId]
            if (existing != null) {
                chatMap[chatId] = existing.copy(isArchived = newValue, isPinned = if (newValue) false else existing.isPinned)
            }
        }
        chats.value = synchronized(chatMap) { chatMap.values.toList() }

        val client = tdClient()
        if (client == null) {
            onResult?.invoke(newValue)
            return
        }

        val request = TdApi.AddChatToList(chatId, if (newValue) TdApi.ChatListArchive() else TdApi.ChatListMain())
        client.send(request) { result ->
            if (result is TdApi.Error) {
                reportOperationError(result.message)
                synchronized(chatMap) {
                    val existing = chatMap[chatId]
                    if (existing != null) {
                        chatMap[chatId] = existing.copy(isArchived = currentArchived)
                    }
                }
                chats.value = synchronized(chatMap) { chatMap.values.toList() }
            }
            scope.launch(Dispatchers.Main) { onResult?.invoke(if (result is TdApi.Ok) newValue else currentArchived) }
        }
    }

    /**
     * C5: one step of Telegram's report flow for this chat.
     * Submit with an empty [optionId] to start; Telegram answers
     * with the next step (choose an option, enter text, attach
     * messages, or done) and the UI walks it. Secret chats and
     * Saved Messages are refused plainly before the TDLib call.
     */
    fun reportChat(
        chatId: Long,
        optionId: ByteArray,
        messageIds: LongArray,
        text: String,
        onResult: (ReportChatPolicy.Step?, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(null, "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
                val me = sendQuery(TdApi.GetMe()) as TdApi.User
                ReportChatPolicy.refusalReason(
                    isSecretChat = chat.type is TdApi.ChatTypeSecret,
                    isSelfChat =
                        (chat.type as? TdApi.ChatTypePrivate)?.userId == me.id,
                )?.let { error(it) }
                val result =
                    sendQuery(
                        TdApi.ReportChat(chatId, optionId, messageIds, text),
                    ) as TdApi.ReportChatResult
                val step =
                    when (result) {
                        is TdApi.ReportChatResultOk ->
                            ReportChatPolicy.Step.Done
                        is TdApi.ReportChatResultOptionRequired ->
                            ReportChatPolicy.Step.ChooseOption(
                                title = result.title.orEmpty(),
                                options =
                                    result.options.map { option ->
                                        ReportChatPolicy.OptionInfo(
                                            id = option.id,
                                            text = option.text.orEmpty(),
                                        )
                                    },
                            )
                        is TdApi.ReportChatResultTextRequired ->
                            ReportChatPolicy.Step.EnterText(
                                optionId = result.optionId,
                                isOptional = result.isOptional,
                            )
                        is TdApi.ReportChatResultMessagesRequired ->
                            ReportChatPolicy.Step.MessagesRequired
                        else -> error("Unexpected report step from Telegram")
                    }
                withContext(Dispatchers.Main) { onResult(step, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(null, e.message ?: "Could not report this chat")
                }
            }
        }
    }

    fun applyChatTitle(
        chatId: Long,
        title: String,
    ) {
        synchronized(pendingChats) {
            pendingChats[chatId]?.let { pendingChats[chatId] = it.copy(title = title) }
        }
        synchronized(chatMap) {
            chatMap[chatId]?.let { chatMap[chatId] = it.copy(title = title) }
        }
        chats.value = synchronized(chatMap) { chatMap.values.toList() }
    }

    fun createGroupOrChannel(
        title: String,
        isChannel: Boolean,
        onResult: (ChatModel?, String?) -> Unit,
    ) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) {
            onResult(null, "Please enter a title for the ${if (isChannel) "channel" else "group"}")
            return
        }

        val letters =
            trimmed.split(" ")
                .filter { it.isNotBlank() }
                .take(2)
                .map { it.first().uppercaseChar() }
                .joinToString("")
                .ifEmpty { if (isChannel) "CH" else "GR" }

        val client = tdClient()
        if (client == null) {
            onResult(null, "TDLib is not initialized")
            return
        }

        scope.launch {
            try {
                val req =
                    TdApi.CreateNewSupergroupChat().apply {
                        this.title = trimmed
                        this.isChannel = isChannel
                        this.description = ""
                    }
                val chatObj = withTimeoutOrNull(5000L) { sendQuery(req) } as? TdApi.Chat
                if (chatObj != null) {
                    addOrUpdateChat(chatObj)
                    val model =
                        ChatModel(
                            id = chatObj.id,
                            title = chatObj.title.ifBlank { trimmed },
                            lastMessage = if (isChannel) "Channel created" else "Group created",
                            time = formatTime(System.currentTimeMillis()),
                            unreadCount = 0,
                            chatType = if (isChannel) ChatType.CHANNEL else ChatType.GROUP,
                            avatarLetters = letters,
                        )
                    withContext(Dispatchers.Main) { onResult(model, null) }
                } else {
                    withContext(Dispatchers.Main) { onResult(null, "Failed to create ${if (isChannel) "channel" else "group"}") }
                }
            } catch (e: Exception) {
                try {
                    withContext(Dispatchers.Main) { onResult(null, e.message) }
                } catch (ex: Throwable) {
                    onResult(null, e.message)
                }
            }
        }
    }
}
