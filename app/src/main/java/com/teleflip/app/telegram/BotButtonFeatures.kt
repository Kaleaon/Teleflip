package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi

/**
 * Advanced bot buttons (parity queue C10): login-URL resolution
 * and request-users / request-chat sharing, in their own holder
 * so TelegramFeatures stays under detekt's TooManyFunctions
 * threshold — the MiniAppDialogs split, server side.
 */
class BotButtonFeatures(private val send: (TdApi.Function<*>, (TdApi.Object) -> Unit) -> Unit) {
    private inline fun <reified T : TdApi.Object> query(
        request: TdApi.Function<*>,
        crossinline done: (Result<T>) -> Unit,
    ) {
        send(request) { result ->
            done(
                when (result) {
                    is TdApi.Error -> Result.failure(IllegalStateException(result.message))
                    is T -> Result.success(result)
                    else -> Result.failure(IllegalStateException("Telegram returned an unexpected response"))
                },
            )
        }
    }

    /**
     * Login URL buttons (parity queue C10): what pressing one
     * would do — open straight away, or ask first with the site
     * domain, the vouching bot and any write-access request.
     * [buttonId] is the `id` inside the login-url button type.
     */
    fun loginUrlInfo(
        chatId: Long,
        messageId: Long,
        buttonId: Long,
        done: (Result<TdApi.LoginUrlInfo>) -> Unit,
    ) = query(TdApi.GetLoginUrlInfo(chatId, messageId, buttonId), done)

    /**
     * The signed login URL itself, after the user confirmed.
     * [allowWriteAccess] is only ever true when the confirmation
     * said the bot may message the user afterwards. A blank or
     * non-https answer is a failure, never a guess.
     */
    fun loginUrl(
        chatId: Long,
        messageId: Long,
        buttonId: Long,
        allowWriteAccess: Boolean,
        done: (Result<String>) -> Unit,
    ) {
        query<TdApi.HttpUrl>(TdApi.GetLoginUrl(chatId, messageId, buttonId, allowWriteAccess)) { result ->
            done(
                result.mapCatching { httpUrl ->
                    val url = httpUrl.url?.trim().orEmpty()
                    require(url.startsWith("https://")) { "The bot returned an unsafe login link" }
                    url
                },
            )
        }
    }

    /** Display name for a user (the bot in a login confirm). */
    fun userName(
        userId: Long,
        done: (Result<String>) -> Unit,
    ) {
        query<TdApi.User>(TdApi.GetUser(userId)) { result ->
            done(
                result.map { user ->
                    val name = listOf(user.firstName, user.lastName).joinToString(" ").trim()
                    val username = user.usernames?.activeUsernames?.firstOrNull()
                    when {
                        name.isNotEmpty() && !username.isNullOrBlank() -> "$name (@$username)"
                        name.isNotEmpty() -> name
                        !username.isNullOrBlank() -> "@$username"
                        else -> "The bot"
                    }
                },
            )
        }
    }

    /**
     * Request-users buttons (C10): hand the picked users to the
     * bot that sent the keyboard. The button is identified by
     * its carrying message plus the request's own button id.
     */
    fun shareUsersWithBot(
        chatId: Long,
        messageId: Long,
        buttonId: Int,
        userIds: List<Long>,
        done: (Result<TdApi.Ok>) -> Unit,
    ) {
        val ids = userIds.distinct().filter { it != 0L }
        if (ids.isEmpty()) {
            done(Result.failure(IllegalArgumentException("Pick at least one person first")))
            return
        }
        query(
            TdApi.ShareUsersWithBot(
                TdApi.KeyboardButtonSourceMessage(chatId, messageId),
                buttonId,
                ids.toLongArray(),
                false,
            ),
            done,
        )
    }

    /** Request-chat buttons (C10): hand the picked chat to the bot. */
    fun shareChatWithBot(
        chatId: Long,
        messageId: Long,
        buttonId: Int,
        sharedChatId: Long,
        done: (Result<TdApi.Ok>) -> Unit,
    ) {
        if (sharedChatId == 0L) {
            done(Result.failure(IllegalArgumentException("Pick a chat first")))
            return
        }
        query(
            TdApi.ShareChatWithBot(
                TdApi.KeyboardButtonSourceMessage(chatId, messageId),
                buttonId,
                sharedChatId,
                false,
            ),
            done,
        )
    }
}
