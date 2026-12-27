package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.BotButtonPolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.InlineBotPolicy
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MiniAppPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.TdApi

/**
 * Advanced bot buttons (parity queue C10): login-URL confirm,
 * request-users / request-chat D-pad pickers and request-poll
 * creation, in their own holder so TelegramFeatureMenus stays
 * under detekt's TooManyFunctions threshold — the
 * MiniAppDialogs split. D-pad + soft-key only, like every menu.
 */
class BotButtonMenus(
    private val activity: AppCompatActivity,
    private val manager: TelegramManager,
    private val menu: (String, List<MenuOption>) -> Unit,
    private val confirm: (String, String, () -> Unit) -> Unit,
    private val notify: (String, Boolean) -> Unit,
    private val browse: (String) -> Unit,
    private val onSwitchInline: (ChatModel?, String) -> Unit = { _, _ -> },
) {
    private fun <T> display(
        result: Result<T>,
        action: (T) -> Unit,
    ) {
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            result.fold(onSuccess = action, onFailure = { notify(it.message ?: "Telegram operation failed", true) })
        }
    }

    fun label(button: TelegramFeatures.BotButton): String =
        when {
            button.inlineType is TdApi.InlineKeyboardButtonTypeWebApp ||
                button.keyboardType is TdApi.KeyboardButtonTypeWebApp -> MiniAppPolicy.buttonLabel(button.label)
            button.inlineType is TdApi.InlineKeyboardButtonTypeLoginUrl ->
                BotButtonPolicy.buttonLabel(button.label, BotButtonPolicy.Kind.LOGIN_URL)
            button.keyboardType is TdApi.KeyboardButtonTypeRequestUsers ->
                BotButtonPolicy.buttonLabel(button.label, BotButtonPolicy.Kind.REQUEST_USERS)
            button.keyboardType is TdApi.KeyboardButtonTypeRequestChat ->
                BotButtonPolicy.buttonLabel(button.label, BotButtonPolicy.Kind.REQUEST_CHAT)
            button.keyboardType is TdApi.KeyboardButtonTypeRequestPoll ->
                BotButtonPolicy.buttonLabel(button.label, BotButtonPolicy.Kind.REQUEST_POLL)
            button.inlineType is TdApi.InlineKeyboardButtonTypeBuy ->
                button.label.ifBlank { "Pay" }
            button.inlineType is TdApi.InlineKeyboardButtonTypeSwitchInline ->
                BotButtonPolicy.buttonLabel(button.label, BotButtonPolicy.Kind.SWITCH_INLINE)
            else -> button.label
        }

    /**
     * Login URL (C10): ask TDLib what the press means first.
     * Open-straight-away still gets the usual link confirm;
     * request-confirmation names the site, the bot and any
     * write access before the signed URL is fetched.
     */
    fun loginUrl(
        message: MessageModel,
        type: TdApi.InlineKeyboardButtonTypeLoginUrl,
    ) {
        manager.botButtons.loginUrlInfo(message.chatId, message.id, type.id) { result ->
            display(result) { info ->
                when (info) {
                    is TdApi.LoginUrlInfoOpen ->
                        confirm("Open login link?", info.url) { browse(info.url) }
                    is TdApi.LoginUrlInfoRequestConfirmation ->
                        manager.botButtons.userName(info.botUserId) { nameResult ->
                            display(nameResult) { botName ->
                                confirm(
                                    "Log in with Telegram?",
                                    BotButtonPolicy.loginConfirmText(
                                        domain = info.domain ?: BotButtonPolicy.domainOf(info.url.orEmpty()),
                                        botName = botName,
                                        requestWriteAccess = info.requestWriteAccess,
                                    ),
                                ) {
                                    manager.botButtons.loginUrl(message.chatId, message.id, type.id, info.requestWriteAccess) { urlResult ->
                                        display(urlResult) { url -> browse(url) }
                                    }
                                }
                            }
                        }
                    else -> notify("This login link could not be read", true)
                }
            }
        }
    }

    private data class ShareCandidate(val userId: Long, val name: String, val isBot: Boolean?, val isPremium: Boolean?)

    /**
     * Request-users (C10): D-pad multi-pick over private/bot
     * chats (a private chat's id is the user id) plus contacts
     * with no chat, filtered by the bot's restrictions, then a
     * confirm naming what the bot receives before sharing.
     */
    fun requestUsers(
        message: MessageModel,
        type: TdApi.KeyboardButtonTypeRequestUsers,
    ) {
        val request =
            BotButtonPolicy.UserRequest(
                restrictUserIsBot = type.restrictUserIsBot,
                userIsBot = type.userIsBot,
                restrictUserIsPremium = type.restrictUserIsPremium,
                userIsPremium = type.userIsPremium,
                maxQuantity = type.maxQuantity,
                requestName = type.requestName,
                requestUsername = type.requestUsername,
                requestPhoto = type.requestPhoto,
            )
        val fromChats =
            manager.chats.value
                .filter { (it.chatType == ChatType.DIRECT || it.chatType == ChatType.BOT) && !it.isSecretChat }
                .map { ShareCandidate(it.id, it.title, isBot = it.chatType == ChatType.BOT, isPremium = it.isPremium) }
        val chatIds = fromChats.map { it.userId }.toSet()
        val fromContacts =
            manager.contacts.value
                .filter { it.userId !in chatIds }
                .map {
                    ShareCandidate(
                        it.userId,
                        listOf(it.firstName, it.lastName).joinToString(" ").trim().ifEmpty { it.username },
                        isBot = null,
                        isPremium = null,
                    )
                }
        val candidates =
            (fromChats + fromContacts)
                .filter { BotButtonPolicy.userMatches(request, it.isBot, it.isPremium) }
                .sortedBy { it.name.lowercase() }
        if (candidates.isEmpty()) {
            notify("Nobody here matches what this bot asked for", true)
            return
        }
        pickUsers(message, type, request, candidates, emptySet())
    }

    private fun pickUsers(
        message: MessageModel,
        type: TdApi.KeyboardButtonTypeRequestUsers,
        request: BotButtonPolicy.UserRequest,
        candidates: List<ShareCandidate>,
        selected: Set<Long>,
    ) {
        val max = request.maxQuantity.coerceIn(1, BotButtonPolicy.MAX_SHARED_USERS)
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(1, UiText.resource(R.string.menu_bot_button_menus_share_of_up_to, selected.size, max)) {
                val error = BotButtonPolicy.userShareError(selected.size, request)
                if (error != null) {
                    notify(error, true)
                    pickUsers(message, type, request, candidates, selected)
                } else {
                    val names = candidates.filter { it.userId in selected }.joinToString(", ") { it.name }
                    confirm("Share with this bot?", "${BotButtonPolicy.userRequestText(request)}\nSharing: $names") {
                        manager.botButtons.shareUsersWithBot(message.chatId, message.id, type.id, selected.toList()) { result ->
                            display(result) { notify("Shared with the bot", false) }
                        }
                    }
                }
            },
        )
        candidates.forEachIndexed { i, candidate ->
            val mark = if (candidate.userId in selected) "☑" else "☐"
            options.add(
                MenuOption(i + 2, UiText.resource(R.string.menu_bot_button_menus_option, mark, candidate.name)) {
                    val next =
                        when {
                            candidate.userId in selected -> selected - candidate.userId
                            selected.size >= max -> {
                                notify("This bot accepts at most $max at a time", true)
                                selected
                            }
                            else -> selected + candidate.userId
                        }
                    pickUsers(message, type, request, candidates, next)
                },
            )
        }
        menu(BotButtonPolicy.userRequestText(request), options)
    }

    /**
     * Request-chat (C10): D-pad pick over groups/channels the
     * bot's restrictions allow locally, confirm, then share.
     * Restrictions TeleFlip cannot check locally (username,
     * created-by-you, bot-is-member) are named in the confirm
     * and left to TDLib, whose error shows plainly.
     */
    fun requestChat(
        message: MessageModel,
        type: TdApi.KeyboardButtonTypeRequestChat,
    ) {
        val request =
            BotButtonPolicy.ChatRequest(
                chatIsChannel = type.chatIsChannel,
                restrictChatIsForum = type.restrictChatIsForum,
                chatIsForum = type.chatIsForum,
                restrictChatHasUsername = type.restrictChatHasUsername,
                chatHasUsername = type.chatHasUsername,
                chatIsCreated = type.chatIsCreated,
                botIsMember = type.botIsMember,
                requestTitle = type.requestTitle,
                requestUsername = type.requestUsername,
                requestPhoto = type.requestPhoto,
            )
        val candidates =
            manager.chats.value
                .filter {
                    BotButtonPolicy.chatMatches(
                        request,
                        isChannel = it.chatType == ChatType.CHANNEL,
                        isGroup = it.chatType == ChatType.GROUP,
                        isForum = it.isForum,
                    )
                }
                .sortedBy { it.title.lowercase() }
        if (candidates.isEmpty()) {
            notify(
                if (type.chatIsChannel) "No channels here match what this bot asked for" else "No groups here match what this bot asked for",
                true,
            )
            return
        }
        menu(
            BotButtonPolicy.chatRequestText(request),
            candidates.mapIndexed { i, chat ->
                MenuOption(i + 1, chat.title) {
                    confirm("Share with this bot?", "${BotButtonPolicy.chatRequestText(request)}\nSharing: ${chat.title}") {
                        manager.botButtons.shareChatWithBot(message.chatId, message.id, type.id, chat.id) { result ->
                            display(result) { notify("Shared with the bot", false) }
                        }
                    }
                }
            },
        )
    }

    /** Request-poll (C10): poll creation with the type forced. */
    fun requestPoll(
        message: MessageModel,
        type: TdApi.KeyboardButtonTypeRequestPoll,
    ) {
        val forced = BotButtonPolicy.forcedQuiz(type.forceRegular, type.forceQuiz)
        val body =
            when (forced) {
                true -> "This bot asks for a quiz poll. The type is fixed to quiz."
                false -> "This bot asks for a regular poll. The type is fixed to regular."
                null -> "This bot asks you to create a poll."
            }
        confirm("Create a poll for this bot?", body) {
            PollDialog(
                context = activity,
                timeoutMs = manager.keypadTimeoutMs,
                forcedQuiz = forced,
                onCreatePoll = { question, pollOptions, isAnonymous, isQuiz, correctIndex, explanation, allowsMultipleAnswers, allowAddingOptions ->
                    manager.sendPoll(
                        chatId = message.chatId,
                        question = question,
                        options = pollOptions,
                        isAnonymous = isAnonymous,
                        isQuiz = isQuiz,
                        correctOptionIndex = correctIndex,
                        explanation = explanation,
                        allowsMultipleAnswers = allowsMultipleAnswers,
                        allowAddingOptions = allowAddingOptions,
                    )
                    notify(if (isQuiz) "Quiz published!" else "Poll published!", false)
                },
            ).show()
        }
    }

    /**
     * Switch-inline button: resolve the carrying bot's `@username`, then either
     * prefill `@bot query` in the active chat or open a D-pad chat picker first
     * when the button targets another chat.
     */
    fun switchInline(
        button: TelegramFeatures.BotButton,
        type: TdApi.InlineKeyboardButtonTypeSwitchInline,
    ) {
        manager.inlineBots.resolveBotUsername(button.botUserId) { result ->
            display(result) { username ->
                val prefill = InlineBotPolicy.formatSwitchInlineDraft(username, type.query.orEmpty())
                when (val target = type.targetChat) {
                    is TdApi.TargetChatChosen -> pickSwitchInlineChat(username, prefill, target.types)
                    else -> onSwitchInline(null, prefill)
                }
            }
        }
    }

    private fun pickSwitchInlineChat(
        username: String,
        prefill: String,
        types: TdApi.TargetChatTypes?,
    ) {
        val allowUser = types?.allowUserChats ?: true
        val allowBot = types?.allowBotChats ?: true
        val allowGroup = types?.allowGroupChats ?: true
        val allowChannel = types?.allowChannelChats ?: true
        val candidates =
            manager.chats.value
                .filter { chat ->
                    InlineBotPolicy.switchInlineTargetMatches(
                        allowUserChats = allowUser,
                        allowBotChats = allowBot,
                        allowGroupChats = allowGroup,
                        allowChannelChats = allowChannel,
                        chatType = chat.chatType,
                        isSecretChat = chat.isSecretChat,
                    )
                }
                .sortedBy { it.title.lowercase() }
        if (candidates.isEmpty()) {
            notify("No matching chats available for @$username", true)
            return
        }
        menu(
            "Choose chat for @$username",
            candidates.mapIndexed { idx, chat ->
                MenuOption(idx + 1, chat.title) { onSwitchInline(chat, prefill) }
            },
        )
    }
}
