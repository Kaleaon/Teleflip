package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Opening a chat by resolution rather than from the list (Saved
 * Messages, Telegram Support, and @username / phone / t.me link
 * resolution), extracted verbatim from TelegramManager (CODE-01
 * slice 92). TelegramManager keeps delegating stubs; scope, the
 * TDLib client lookup, auth state, the chat list, the suspending
 * query runner, and created-chat caching arrive as seams so
 * behaviour is unchanged.
 */
class ChatResolveFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val authState: StateFlow<AuthState>,
    private val chats: StateFlow<List<ChatModel>>,
    private val sendQuery: suspend (TdApi.Function<*>) -> TdApi.Object,
    private val cacheCreatedChat: (TdApi.Chat) -> ChatModel,
    private val onSavedMessagesResolved: (Long) -> Unit = {},
) {
    fun openSavedMessages(onResult: (ChatModel?, String?) -> Unit) {
        if (tdClient() == null) {
            onResult(null, TelegramCallbackErrors.notInitialized("ChatResolveFlow"))
            return
        }
        scope.launch {
            try {
                val me = sendQuery(TdApi.GetMe()) as TdApi.User
                val chat = sendQuery(TdApi.CreatePrivateChat(me.id, false)) as TdApi.Chat
                onSavedMessagesResolved(chat.id)
                val model = cacheCreatedChat(chat).copy(title = "Saved Messages", isSavedMessages = true)
                withContext(Dispatchers.Main) { onResult(model, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(null, e.message ?: "Could not open Saved Messages") }
            }
        }
    }

    fun openSupportChat(
        timeoutMs: Long = 10_000L,
        onResult: (ChatModel?, String?) -> Unit,
    ) {
        if (tdClient() == null) {
            onResult(null, TelegramCallbackErrors.notInitialized("ChatResolveFlow"))
            return
        }
        if (authState.value !is AuthState.Ready) {
            onResult(null, "Please log in first to contact Telegram Support.")
            return
        }
        scope.launch {
            try {
                val supportUserObj =
                    withTimeoutOrNull(timeoutMs) {
                        sendQuery(TdApi.GetSupportUser())
                    }
                val supportUser = supportUserObj as? TdApi.User
                if (supportUser == null) {
                    val error =
                        if (supportUserObj == null) {
                            "Support request timed out. Please check your connection."
                        } else {
                            "Could not resolve Telegram Support user."
                        }
                    withContext(Dispatchers.Main) { onResult(null, error) }
                    return@launch
                }

                val chatObj =
                    withTimeoutOrNull(timeoutMs) {
                        sendQuery(TdApi.CreatePrivateChat(supportUser.id, false))
                    }
                val chat = chatObj as? TdApi.Chat
                if (chat == null) {
                    val error =
                        if (chatObj == null) {
                            "Support chat request timed out. Please check your connection."
                        } else {
                            "Could not open Telegram Support chat."
                        }
                    withContext(Dispatchers.Main) { onResult(null, error) }
                    return@launch
                }

                val cached = cacheCreatedChat(chat)
                val fallbackTitle =
                    "${supportUser.firstName} ${supportUser.lastName}".trim().ifBlank { "Telegram Support" }
                val model =
                    if (chat.title.isBlank()) {
                        cached.copy(title = fallbackTitle)
                    } else {
                        cached
                    }
                withContext(Dispatchers.Main) { onResult(model, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(null, e.message ?: "Could not open Telegram Support")
                }
            }
        }
    }

    /**
     * Resolve a chat by its TDLib chat id: returns the cached model
     * immediately when present, otherwise fetches it via [TdApi.GetChat]
     * without auto-joining private channels or bypassing access controls.
     */
    fun resolveChatById(
        chatId: Long,
        onResult: (ChatModel?, String?) -> Unit,
    ) {
        if (chatId == 0L) {
            onResult(null, "Original chat is unavailable")
            return
        }
        val cached = chats.value.find { it.id == chatId }
        if (cached != null) {
            onResult(cached, null)
            return
        }
        if (tdClient() == null) {
            onResult(null, TelegramCallbackErrors.notInitialized("ChatResolveFlow"))
            return
        }
        scope.launch {
            try {
                val result = sendQuery(TdApi.GetChat(chatId))
                val chat = result as? TdApi.Chat
                if (chat == null) {
                    val errorMessage =
                        (result as? TdApi.Error)?.message?.takeIf { it.isNotBlank() }
                            ?: "Original chat is inaccessible"
                    withContext(Dispatchers.Main) {
                        onResult(null, errorMessage)
                    }
                    return@launch
                }
                val model = cacheCreatedChat(chat)
                withContext(Dispatchers.Main) { onResult(model, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(null, e.message ?: "Original chat is inaccessible")
                }
            }
        }
    }

    /**
     * Open (creating if needed) the 1:1 chat with a known user id —
     * the member-list / message-options "Message <person>" path.
     * Resolution by display name cannot work (SearchPublicChat
     * wants a public username), so callers that already hold the
     * user id come straight here.
     */
    fun openDirectChat(
        userId: Long,
        onResult: (ChatModel?, String?) -> Unit,
    ) {
        if (userId == 0L) {
            onResult(null, "Could not open a direct chat: unknown user")
            return
        }
        if (tdClient() == null) {
            onResult(null, TelegramCallbackErrors.notInitialized("ChatResolveFlow"))
            return
        }
        scope.launch {
            try {
                val chat = sendQuery(TdApi.CreatePrivateChat(userId, false)) as? TdApi.Chat
                if (chat == null) {
                    withContext(Dispatchers.Main) {
                        onResult(null, "Could not open a direct chat with that person")
                    }
                    return@launch
                }
                val model = cacheCreatedChat(chat)
                withContext(Dispatchers.Main) { onResult(model, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(null, e.message ?: "Could not open a direct chat with that person")
                }
            }
        }
    }

    fun resolveAndCreateChat(
        query: String,
        onResult: (ChatModel?, String?) -> Unit,
    ) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            onResult(null, "Please enter a @username or phone number")
            return
        }

        val cleanUsername = trimmed.removePrefix("@").removePrefix("https://t.me/").trim()
        val matchedExisting =
            chats.value.find {
                it.title.equals(trimmed, ignoreCase = true) ||
                    it.title.equals(cleanUsername, ignoreCase = true)
            }
        if (matchedExisting != null && tdClient() == null) {
            onResult(matchedExisting, null)
            return
        }

        val client = tdClient()
        if (client == null) {
            onResult(null, TelegramCallbackErrors.notInitialized("ChatResolveFlow"))
            return
        }

        scope.launch {
            try {
                val isPhone = trimmed.startsWith("+") || trimmed.all { it.isDigit() || it == ' ' || it == '-' }
                // A timed-out SearchPublicChat sets this: withTimeoutOrNull
                // returns null only on timeout (sendQuery throws on a
                // TDLib error), so the failure message below can tell a
                // slow connection apart from "not found".
                var resolveTimedOut = false
                val chatObj: TdApi.Chat? =
                    if (isPhone) {
                        val contact =
                            TdApi.ImportedContact().apply {
                                phoneNumber = trimmed
                                firstName = trimmed
                            }
                        val imported =
                            withTimeoutOrNull(5000L) {
                                sendQuery(TdApi.ImportContacts(arrayOf(contact)))
                            } as? TdApi.ImportedContacts
                        val userId = imported?.userIds?.firstOrNull() ?: 0L
                        if (userId != 0L) {
                            withTimeoutOrNull(5000L) {
                                sendQuery(TdApi.CreatePrivateChat(userId, false))
                            } as? TdApi.Chat
                        } else {
                            null
                        }
                    } else {
                        // t.me deep links (Joe, Dec 2): one 5 s attempt
                        // failed silently on slow connections, so the
                        // link looked dead. Two 10 s attempts before
                        // giving up.
                        var found: TdApi.Chat? = null
                        repeat(2) {
                            if (found != null) return@repeat
                            val attempt =
                                withTimeoutOrNull(10000L) {
                                    sendQuery(TdApi.SearchPublicChat(cleanUsername))
                                }
                            if (attempt == null) {
                                resolveTimedOut = true
                            } else {
                                found = attempt as? TdApi.Chat
                            }
                        }
                        found
                    }

                if (chatObj != null) {
                    // cacheCreatedChat returns the model addOrUpdateChat
                    // built, with the chat's real type (channel / group /
                    // DM). The old hand-built model hardcoded DIRECT, so a
                    // resolved channel opened as a DM: wrong subtitle, no
                    // channel handling, presence lookup for a user that
                    // does not exist.
                    val createdModel = cacheCreatedChat(chatObj)
                    withContext(Dispatchers.Main) { onResult(createdModel, null) }
                } else {
                    withContext(Dispatchers.Main) {
                        val error =
                            if (matchedExisting != null) {
                                null
                            } else if (resolveTimedOut) {
                                "Could not reach Telegram to open $trimmed — check your connection and try again"
                            } else {
                                "User or chat not found: $trimmed"
                            }
                        onResult(matchedExisting, error)
                    }
                }
            } catch (e: Exception) {
                try {
                    withContext(Dispatchers.Main) {
                        onResult(matchedExisting, e.message ?: "Failed to resolve chat")
                    }
                } catch (ex: Throwable) {
                    onResult(matchedExisting, e.message ?: "Failed to resolve chat")
                }
            }
        }
    }
}
