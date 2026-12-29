package com.teleflip.app.telegram

import com.teleflip.app.model.MiniAppPolicy
import org.drinkless.tdlib.TdApi

/** A prepared local media item for a mixed photo/video album send. */
data class AlbumMediaItem(
    val path: String,
    val isVideo: Boolean = false,
)

/** Server-backed actions; callers choose how results are presented on the keypad UI. */
class TelegramFeatures(
    private val send: (TdApi.Function<*>, (TdApi.Object) -> Unit) -> Unit,
    private val parseFormattedText: (String) -> TdApi.FormattedText,
) {
    constructor(send: (TdApi.Function<*>, (TdApi.Object) -> Unit) -> Unit) :
        this(send, { TdApi.FormattedText(it, emptyArray()) })

    internal inline fun <reified T : TdApi.Object> query(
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

    fun scheduled(
        chatId: Long,
        done: (Result<List<TdApi.Message>>) -> Unit,
    ) {
        query<TdApi.Messages>(TdApi.GetChatScheduledMessages(chatId)) {
            done(
                it.map {
                        messages ->
                    messages.messages.filterNotNull().sortedBy { m -> (m.schedulingState as? TdApi.MessageSchedulingStateSendAtDate)?.sendDate ?: Int.MAX_VALUE }
                },
            )
        }
    }

    fun reschedule(
        chatId: Long,
        messageId: Long,
        state: TdApi.MessageSchedulingState?,
        done: (Result<TdApi.Ok>) -> Unit,
    ) {
        if (state is TdApi.MessageSchedulingStateSendAtDate && state.sendDate.toLong() <= System.currentTimeMillis() / 1000) {
            done(Result.failure(IllegalArgumentException("Choose a future send time")))
            return
        }
        query(TdApi.EditMessageSchedulingState(chatId, messageId, state), done)
    }

    fun delete(
        chatId: Long,
        ids: LongArray,
        forEveryone: Boolean,
        done: (Result<TdApi.Ok>) -> Unit,
    ) {
        if (ids.isEmpty()) {
            done(Result.failure(IllegalArgumentException("No messages selected")))
            return
        }
        query(TdApi.DeleteMessages(chatId, ids.distinct().toLongArray(), forEveryone), done)
    }

    fun properties(
        chatId: Long,
        messageId: Long,
        done: (Result<TdApi.MessageProperties>) -> Unit,
    ) = query(TdApi.GetMessageProperties(chatId, messageId), done)

    fun message(
        chatId: Long,
        messageId: Long,
        done: (Result<TdApi.Message>) -> Unit,
    ) = query(TdApi.GetMessage(chatId, messageId), done)

    fun editCaption(
        chatId: Long,
        messageId: Long,
        text: String,
        done: (Result<TdApi.Message>) -> Unit,
    ) = query(
        TdApi.EditMessageCaption(chatId, messageId, null, parseFormattedText(text), false),
        done,
    )

    fun messageLink(
        chatId: Long,
        messageId: Long,
        done: (Result<String>) -> Unit,
    ) {
        query<TdApi.MessageLink>(TdApi.GetMessageLink(chatId, messageId, 0, 0, "", false, false)) { done(it.map { link -> link.link }) }
    }

    fun translate(
        chatId: Long,
        messageId: Long,
        language: String,
        done: (Result<TdApi.FormattedText>) -> Unit,
    ) {
        if (!language.matches(Regex("[A-Za-z]{2,3}(-[A-Za-z]{2,4})?"))) {
            done(Result.failure(IllegalArgumentException("Use a language code such as en, es or fr")))
            return
        }
        query(TdApi.TranslateMessageText(chatId, messageId, language, ""), done)
    }

    fun sendContact(
        chatId: Long,
        contact: TdApi.Contact,
        done: (Result<TdApi.Message>) -> Unit,
    ) {
        if (contact.phoneNumber.isNullOrBlank()) {
            done(Result.failure(IllegalArgumentException("This contact has no shared phone number")))
            return
        }
        query(
            TdApi.SendMessage().apply {
                this.chatId = chatId
                inputMessageContent = TdApi.InputMessageContact(contact)
            },
            done,
        )
    }

    fun sendFormatted(
        chatId: Long,
        text: String,
        type: TdApi.TextEntityType,
        replyToId: Long,
        done: (Result<TdApi.Message>) -> Unit,
    ) {
        if (text.isBlank()) {
            done(Result.failure(IllegalArgumentException("Write a message first")))
            return
        }
        query(
            TdApi.SendMessage().apply {
                this.chatId = chatId
                inputMessageContent = TdApi.InputMessageText(TdApi.FormattedText(text, arrayOf(TdApi.TextEntity(0, text.length, type))), null, true)
                if (replyToId != 0L) replyTo = TdApi.InputMessageReplyToMessage().apply { messageId = replyToId }
            },
            done,
        )
    }

    fun checkInvite(
        link: String,
        done: (Result<TdApi.ChatInviteLinkInfo>) -> Unit,
    ) = query(TdApi.CheckChatInviteLink(link.trim()), done)

    fun joinInvite(
        link: String,
        done: (Result<TdApi.Chat>) -> Unit,
    ) = query(TdApi.JoinChatByInviteLink(link.trim()), done)

    fun joinChat(
        chatId: Long,
        done: (Result<TdApi.ChatJoinResult>) -> Unit,
    ) = query(TdApi.JoinChat(chatId), done)

    fun leave(
        chatId: Long,
        done: (Result<TdApi.Ok>) -> Unit,
    ) = query(TdApi.LeaveChat(chatId), done)

    fun markUnread(
        chatId: Long,
        unread: Boolean,
        done: (Result<TdApi.Ok>) -> Unit,
    ) = query(TdApi.ToggleChatIsMarkedAsUnread(chatId, unread), done)

    data class Command(val text: String, val description: String)

    fun botCommands(
        chatId: Long,
        done: (Result<List<Command>>) -> Unit,
    ) {
        query<TdApi.Chat>(TdApi.GetChat(chatId)) { chat ->
            chat.fold(onFailure = { done(Result.failure(it)) }, onSuccess = { value ->
                when (val type = value.type) {
                    is TdApi.ChatTypePrivate ->
                        query<TdApi.UserFullInfo>(TdApi.GetUserFullInfo(type.userId)) {
                            done(
                                it.map {
                                        info ->
                                    info.botInfo?.commands.orEmpty().map { cmd -> Command("/${cmd.command}", cmd.description) }
                                },
                            )
                        }
                    is TdApi.ChatTypeSupergroup ->
                        query<TdApi.SupergroupFullInfo>(
                            TdApi.GetSupergroupFullInfo(type.supergroupId),
                        ) { result -> groupCommands(result.map { it.botCommands.orEmpty().toList() }, done) }
                    is TdApi.ChatTypeBasicGroup ->
                        query<TdApi.BasicGroupFullInfo>(
                            TdApi.GetBasicGroupFullInfo(type.basicGroupId),
                        ) { result -> groupCommands(result.map { it.botCommands.orEmpty().toList() }, done) }
                    else -> done(Result.success(emptyList()))
                }
            })
        }
    }

    private fun groupCommands(
        result: Result<List<TdApi.BotCommands>>,
        done: (Result<List<Command>>) -> Unit,
    ) {
        result.fold(onFailure = { done(Result.failure(it)) }, onSuccess = { groups ->
            if (groups.isEmpty()) {
                done(Result.success(emptyList()))
                return@fold
            }
            val output = java.util.Collections.synchronizedList(mutableListOf<Command>())
            val remaining = java.util.concurrent.atomic.AtomicInteger(groups.size)
            val error = java.util.concurrent.atomic.AtomicReference<Throwable?>()
            groups.forEach { group ->
                query<TdApi.User>(TdApi.GetUser(group.botUserId)) { user ->
                    user.fold(onFailure = { error.compareAndSet(null, it) }, onSuccess = { bot ->
                        val username = bot.usernames?.activeUsernames?.firstOrNull()
                        if (!username.isNullOrBlank()) output.addAll(group.commands.orEmpty().map { Command("/${it.command}@$username", it.description) })
                    })
                    if (remaining.decrementAndGet() == 0) {
                        val failure = error.get()
                        if (failure != null) done(Result.failure(failure)) else done(Result.success(output.sortedBy { it.text }))
                    }
                }
            }
        })
    }

    data class BotButton(
        val label: String,
        val inlineType: TdApi.InlineKeyboardButtonType? = null,
        val keyboardType: TdApi.KeyboardButtonType? = null,
        // Sender of the carrying message: the bot whose Mini App a
        // web-app button opens (0 when the sender is a chat).
        val botUserId: Long = 0L,
    )

    fun buttons(
        chatId: Long,
        messageId: Long,
        done: (Result<List<BotButton>>) -> Unit,
    ) {
        buttonRows(chatId, messageId) { result -> done(result.map { rows -> rows.flatten() }) }
    }

    /**
     * Bot controls grid (Joe, Dec 15 2026): the same buttons
     * with the bot's keyboard rows preserved, so the controls
     * surface can be walked Left/Right along a row and
     * Up/Down between rows instead of one flattened list.
     */
    fun buttonRows(
        chatId: Long,
        messageId: Long,
        done: (Result<List<List<BotButton>>>) -> Unit,
    ) {
        message(chatId, messageId) { result ->
            done(
                result.map { msg ->
                    val botUserId = (msg.senderId as? TdApi.MessageSenderUser)?.userId ?: 0L
                    when (val markup = msg.replyMarkup) {
                        is TdApi.ReplyMarkupInlineKeyboard ->
                            markup.rows.orEmpty().map { row -> row.orEmpty().map { b -> BotButton(b.text, inlineType = b.type, botUserId = botUserId) } }
                        is TdApi.ReplyMarkupShowKeyboard ->
                            markup.rows.orEmpty().map { row -> row.orEmpty().map { b -> BotButton(b.text, keyboardType = b.type, botUserId = botUserId) } }
                        else -> emptyList()
                    }
                },
            )
        }
    }

    /**
     * Mini Apps (B11): resolve a bot web-app button to its signed
     * https URL. Inline buttons go through OpenWebApp (TDLib
     * registers the launch), reply-keyboard buttons through
     * GetWebAppUrl. The caller opens the URL in the browser; a
     * non-https or blank answer is a failure, never a guess.
     */
    fun openWebApp(
        chatId: Long,
        botUserId: Long,
        url: String,
        source: MiniAppPolicy.Source,
        buttonText: String = "",
        done: (Result<MiniAppPolicy.LaunchSession>) -> Unit,
    ) {
        if (botUserId == 0L) {
            done(Result.failure(IllegalStateException("This Mini App's bot could not be identified")))
            return
        }
        when (source) {
            MiniAppPolicy.Source.INLINE ->
                query<TdApi.WebAppInfo>(TdApi.OpenWebApp(chatId, botUserId, url, null, null, miniAppParameters())) {
                    resolvedMiniApp(
                        it.map { info ->
                            RawMiniAppResolution(
                                url = info.url?.url,
                                chatId = chatId,
                                botUserId = botUserId,
                                launchId = info.launchId,
                                buttonText = buttonText,
                                source = MiniAppPolicy.LaunchSource.INLINE,
                            )
                        },
                        done,
                    )
                }
            MiniAppPolicy.Source.KEYBOARD ->
                query<TdApi.WebAppUrl>(TdApi.GetWebAppUrl(botUserId, url, miniAppParameters())) {
                    resolvedMiniApp(
                        it.map { webAppUrl ->
                            RawMiniAppResolution(
                                url = webAppUrl.url,
                                chatId = chatId,
                                botUserId = botUserId,
                                launchId = 0L,
                                buttonText = buttonText,
                                source = MiniAppPolicy.LaunchSource.KEYBOARD,
                            )
                        },
                        done,
                    )
                }
        }
    }

    /**
     * Mini Apps slice 2: a bot's main Mini App from its chat.
     * The chat must be a private bot chat whose bot actually has
     * a main web app (UserTypeBot.hasMainWebApp); anything else
     * is an honest failure, not a blank browser.
     */
    fun openMainWebApp(
        chatId: Long,
        done: (Result<MiniAppPolicy.LaunchSession>) -> Unit,
    ) {
        query<TdApi.Chat>(TdApi.GetChat(chatId)) { chat ->
            chat.fold(onFailure = { done(Result.failure(it)) }, onSuccess = { value ->
                val userId = (value.type as? TdApi.ChatTypePrivate)?.userId
                if (userId == null) {
                    done(Result.failure(IllegalStateException("Mini Apps open from a bot chat")))
                    return@fold
                }
                query<TdApi.User>(TdApi.GetUser(userId)) { user ->
                    user.fold(onFailure = { done(Result.failure(it)) }, onSuccess = { bot ->
                        val type = bot.type as? TdApi.UserTypeBot
                        if (type?.hasMainWebApp != true) {
                            done(Result.failure(IllegalStateException("This bot has no main Mini App")))
                        } else {
                            query<TdApi.MainWebApp>(
                                TdApi.GetMainWebApp(chatId, userId, "", miniAppParameters()),
                            ) {
                                resolvedMiniApp(
                                    it.map { main ->
                                        RawMiniAppResolution(
                                            url = main.url?.url,
                                            chatId = chatId,
                                            botUserId = userId,
                                            launchId = 0L,
                                            buttonText = "",
                                            source = MiniAppPolicy.LaunchSource.MAIN,
                                        )
                                    },
                                    done,
                                )
                            }
                        }
                    })
                }
            })
        }
    }

    /**
     * Mini Apps slice 2: a t.me/<bot>/<app> link. Resolves the
     * bot by username, then GetWebAppLinkUrl. Write access is
     * never granted silently (allowWriteAccess=false).
     */
    fun openWebAppLink(
        link: MiniAppPolicy.AppLink,
        done: (Result<MiniAppPolicy.LaunchSession>) -> Unit,
    ) {
        query<TdApi.Chat>(TdApi.SearchPublicChat(link.botUsername)) { chat ->
            chat.fold(onFailure = { done(Result.failure(it)) }, onSuccess = { value ->
                val userId = (value.type as? TdApi.ChatTypePrivate)?.userId
                if (userId == null) {
                    done(Result.failure(IllegalStateException("@${link.botUsername} is not a bot")))
                    return@fold
                }
                query<TdApi.WebAppUrl>(
                    TdApi.GetWebAppLinkUrl(
                        value.id,
                        userId,
                        link.shortName,
                        link.startParameter,
                        false,
                        miniAppParameters(),
                    ),
                ) {
                    resolvedMiniApp(
                        it.map { webAppUrl ->
                            RawMiniAppResolution(
                                url = webAppUrl.url,
                                chatId = value.id,
                                botUserId = userId,
                                launchId = 0L,
                                buttonText = "",
                                source = MiniAppPolicy.LaunchSource.LINK,
                            )
                        },
                        done,
                    )
                }
            })
        }
    }

    fun callback(
        chatId: Long,
        messageId: Long,
        data: ByteArray,
        done: (Result<TdApi.CallbackQueryAnswer>) -> Unit,
    ) = query(
        TdApi.GetCallbackQueryAnswer(chatId, messageId, TdApi.CallbackQueryPayloadData(data)),
        done,
    )

    enum class Audience { EVERYONE, CONTACTS, NOBODY }

    fun privateChat(
        userId: Long,
        done: (Result<TdApi.Chat>) -> Unit,
    ) = query(TdApi.CreatePrivateChat(userId, false), done)

    fun chat(
        chatId: Long,
        done: (Result<TdApi.Chat>) -> Unit,
    ) = query(TdApi.GetChat(chatId), done)

    fun linkedMessage(
        url: String,
        done: (Result<TdApi.MessageLinkInfo>) -> Unit,
    ) = query(TdApi.GetMessageLinkInfo(url), done)

    fun thread(
        chatId: Long,
        messageId: Long,
        done: (Result<TdApi.MessageThreadInfo>) -> Unit,
    ) = query(TdApi.GetMessageThread(chatId, messageId), done)

    fun threadHistory(
        info: TdApi.MessageThreadInfo,
        fromId: Long,
        done: (Result<List<TdApi.Message>>) -> Unit,
    ) {
        query<TdApi.Messages>(TdApi.GetMessageThreadHistory(info.chatId, info.messageThreadId, fromId, 0, 50)) { result ->
            done(
                result.map {
                    it.messages.filterNotNull().filter {
                            m ->
                        m.id != fromId
                    }
                },
            )
        }
    }

    fun replyToThread(
        info: TdApi.MessageThreadInfo,
        replyId: Long,
        text: String,
        done: (Result<TdApi.Message>) -> Unit,
    ) {
        if (text.isBlank()) {
            done(Result.failure(IllegalArgumentException("Write a reply first")))
            return
        }
        query(
            TdApi.SendMessage().apply {
                chatId = info.chatId
                topicId = TdApi.MessageTopicThread(info.messageThreadId)
                replyTo = TdApi.InputMessageReplyToMessage().apply { messageId = replyId }
                inputMessageContent = TdApi.InputMessageText(parseFormattedText(text), null, true)
            },
            done,
        )
    }

    fun forward(
        fromChatId: Long,
        destinationId: Long,
        ids: LongArray,
        sendCopy: Boolean = false,
        removeCaption: Boolean = false,
        done: (Result<TdApi.Messages>) -> Unit,
    ) {
        if (ids.isEmpty() || ids.size > 100) {
            done(Result.failure(IllegalArgumentException("Select 1–100 messages")))
            return
        }
        query(
            TdApi.ForwardMessages(
                destinationId,
                null,
                fromChatId,
                ids.distinct().sorted().toLongArray(),
                null,
                sendCopy,
                removeCaption,
            ),
            done,
        )
    }

    @Suppress("LongParameterList")
    fun sendAlbum(
        chatId: Long,
        paths: List<String>,
        caption: String,
        replyId: Long,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        paidMessageStarCount: Long = 0L,
        done: (Result<TdApi.Messages>) -> Unit,
    ) = sendAlbum(
        chatId = chatId,
        items = paths.map { AlbumMediaItem(path = it, isVideo = false) },
        caption = caption,
        replyId = replyId,
        disableNotification = disableNotification,
        schedulingState = schedulingState,
        paidMessageStarCount = paidMessageStarCount,
        hasSpoiler = false,
        showCaptionAboveMedia = false,
        done = done,
    )

    @Suppress("LongParameterList")
    @JvmName("sendMediaAlbum")
    fun sendAlbum(
        chatId: Long,
        items: List<AlbumMediaItem>,
        caption: String,
        replyId: Long,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        paidMessageStarCount: Long = 0L,
        hasSpoiler: Boolean = false,
        showCaptionAboveMedia: Boolean = false,
        sendWithoutCompression: Boolean = false,
        done: (Result<TdApi.Messages>) -> Unit,
    ) {
        if (items.size !in 2..10 || items.any { !java.io.File(it.path).isFile || java.io.File(it.path).length() == 0L }) {
            done(Result.failure(IllegalArgumentException("Choose 2–10 readable photos or videos")))
            return
        }
        val effectiveSchedulingState =
            if (schedulingState is TdApi.MessageSchedulingStateSendAtDate) {
                val nowSec = (System.currentTimeMillis() / 1000).toInt()
                if (schedulingState.sendDate <= nowSec) null else schedulingState
            } else {
                schedulingState
            }
        val sendOptions =
            TdApi.MessageSendOptions().apply {
                this.disableNotification = disableNotification
                this.schedulingState = effectiveSchedulingState
                this.paidMessageStarCount = paidMessageStarCount.coerceAtLeast(0L)
            }
        val content =
            items.mapIndexed { i, item ->
                val itemCaption = if (i == 0) parseFormattedText(caption) else TdApi.FormattedText("", emptyArray())
                buildAlbumItemContent(
                    item = item,
                    caption = itemCaption,
                    hasSpoiler = hasSpoiler,
                    showCaptionAboveMedia = i == 0 && showCaptionAboveMedia,
                    sendWithoutCompression = sendWithoutCompression,
                )
            }.toTypedArray<TdApi.InputMessageContent>()
        query(
            TdApi.SendMessageAlbum().apply {
                this.chatId = chatId
                inputMessageContents = content
                options = sendOptions
                if (replyId != 0L) replyTo = TdApi.InputMessageReplyToMessage().apply { messageId = replyId }
            },
            done,
        )
    }

    private fun buildAlbumItemContent(
        item: AlbumMediaItem,
        caption: TdApi.FormattedText,
        hasSpoiler: Boolean,
        showCaptionAboveMedia: Boolean,
        sendWithoutCompression: Boolean = false,
    ): TdApi.InputMessageContent =
        when {
            sendWithoutCompression ->
                TdApi.InputMessageDocument().apply {
                    document =
                        TdApi.InputDocument().apply {
                            document = TdApi.InputFileLocal(item.path)
                            disableContentTypeDetection = true
                        }
                    this.caption = caption
                }
            item.isVideo ->
                TdApi.InputMessageVideo().apply {
                    video = TdApi.InputVideo().apply { video = TdApi.InputFileLocal(item.path) }
                    this.caption = caption
                    this.hasSpoiler = hasSpoiler
                    this.showCaptionAboveMedia = showCaptionAboveMedia
                }
            else ->
                TdApi.InputMessagePhoto().apply {
                    photo = TdApi.InputPhoto().apply { photo = TdApi.InputFileLocal(item.path) }
                    this.caption = caption
                    this.hasSpoiler = hasSpoiler
                    this.showCaptionAboveMedia = showCaptionAboveMedia
                }
        }

    fun passwordCallback(
        chatId: Long,
        messageId: Long,
        password: String,
        data: ByteArray,
        done: (Result<TdApi.CallbackQueryAnswer>) -> Unit,
    ) = query(
        TdApi.GetCallbackQueryAnswer(chatId, messageId, TdApi.CallbackQueryPayloadDataWithPassword(password, data)),
        done,
    )

    fun recoveryEmail(
        password: String,
        email: String,
        done: (Result<TdApi.PasswordState>) -> Unit,
    ) = query(TdApi.SetRecoveryEmailAddress(password, email), done)

    fun verifyRecoveryEmail(
        code: String,
        done: (Result<TdApi.PasswordState>) -> Unit,
    ) = query(TdApi.CheckRecoveryEmailAddressCode(code), done)

    fun passwordState(done: (Result<TdApi.PasswordState>) -> Unit) = query(TdApi.GetPasswordState(), done)

    fun setPassword(
        old: String,
        password: String,
        hint: String,
        done: (Result<TdApi.PasswordState>) -> Unit,
    ) = query(TdApi.SetPassword(old, password, hint, false, ""), done)
}

// Mini Apps helpers live at file level: TelegramFeatures is at
// detekt's TooManyFunctions threshold.
private fun miniAppParameters() =
    TdApi.WebAppOpenParameters(
        TdApi.ThemeParameters(
            0xFFFFFFFF.toInt(),
            0xFFF1F1F1.toInt(),
            0xFFFFFFFF.toInt(),
            0xFFFFFFFF.toInt(),
            0xFFFFFFFF.toInt(),
            0xFFE6E6E6.toInt(),
            0xFF000000.toInt(),
            0xFF2481CC.toInt(),
            0xFF6D6D72.toInt(),
            0xFF707579.toInt(),
            0xFFFF3B30.toInt(),
            0xFF8E8E93.toInt(),
            0xFF2481CC.toInt(),
            0xFF2481CC.toInt(),
            0xFFFFFFFF.toInt(),
        ),
        "TeleFlip",
        TdApi.WebAppOpenModeFullSize(),
    )

private data class RawMiniAppResolution(
    val url: String?,
    val chatId: Long,
    val botUserId: Long,
    val launchId: Long,
    val buttonText: String,
    val source: MiniAppPolicy.LaunchSource,
)

private fun resolvedMiniApp(
    result: Result<RawMiniAppResolution>,
    done: (Result<MiniAppPolicy.LaunchSession>) -> Unit,
) {
    done(
        result.fold(
            onSuccess = { raw ->
                MiniAppPolicy.openableUrl(raw.url)?.let { safeUrl ->
                    Result.success(
                        MiniAppPolicy.LaunchSession(
                            url = safeUrl,
                            chatId = raw.chatId,
                            botUserId = raw.botUserId,
                            launchId = raw.launchId,
                            buttonText = raw.buttonText,
                            source = raw.source,
                        ),
                    )
                } ?: Result.failure(IllegalStateException("Telegram returned an unusable Mini App address"))
            },
            onFailure = { Result.failure(it) },
        ),
    )
}
