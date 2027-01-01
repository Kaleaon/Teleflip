package com.teleflip.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.browser.BrowserActivity
import com.teleflip.app.browser.ExternalLinkLauncher
import com.teleflip.app.browser.LinkDestination
import com.teleflip.app.browser.LinkRouter
import com.teleflip.app.browser.NativeAppHandoffCoordinator
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MiniAppPolicy
import com.teleflip.app.model.StickerItem
import com.teleflip.app.model.UiText
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.TdApi
import java.text.DateFormat
import java.util.Date

class TelegramFeatureMenus(
    private val activity: AppCompatActivity,
    private val manager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val openChat: (ChatModel) -> Unit,
    private val openMessage: (ChatModel, Long) -> Unit,
    private val shareLocation: (Long) -> Unit,
    private val openBrowserUrl: (String) -> Unit,
    private val openMiniAppUrl: (MiniAppPolicy.LaunchSession) -> Unit = { openBrowserUrl(it.url) },
    private val starsTopUpRecovery: StarsTopUpRecoveryCoordinator? = null,
) {
    private val api get() = manager.features

    var onSwitchInline: (ChatModel?, String) -> Unit = { _, _ -> }
    var currentChatProvider: () -> ChatModel? = { null }
    var customEmojiInserterProvider: () -> ((StickerItem) -> Unit)? = { null }
    var hashtagSearchLauncher: ((ChatModel?, String) -> Unit)? = null
    var forwardSaveDialogsProvider: (() -> ForwardSaveDialogs)? = null
    var shareMessagesHandler: ((List<MessageModel>, () -> Unit) -> Unit)? = null

    // Mini Apps (B11): confirm + resolve + open, own holder.
    val miniApps by lazy { MiniAppDialogs(activity, { api }, ::confirm, notify, openMiniAppUrl) }

    // Advanced bot buttons (C10): login URL + request pickers, own holder.
    val botButtons by lazy {
        BotButtonMenus(activity, manager, ::menu, ::confirm, notify, ::browse) { chat, prefill ->
            onSwitchInline(chat, prefill)
        }
    }

    // Bot invoices & Stars checkout: confirmation menus, unsupported checkout summaries, receipts.
    val payments by lazy { InvoicePaymentMenus(activity, manager, ::menu, notify, starsTopUpRecovery) }

    // Star channel subscriptions: paid invite checkout + Settings renewal management.
    val starSubscriptions by lazy { StarSubscriptionMenus(activity, manager, { api }, ::confirm, notify, openChat, starsTopUpRecovery) }

    // Telegram Premium gift codes: on-demand preview, copy link, and confirmed redemption.
    val giftCodes by lazy { GiftCodeDialogs(activity, manager, { api }, ::menu, ::confirm, ::copy, notify) }

    // Channel/supergroup boosts: on-demand status, slot selection, copy link, and boost links.
    val boosts by lazy { BoostDialogs(activity, manager, { api }, ::menu, ::confirm, ::copy, notify, openChat) }

    // Shareable chat folder links: on-demand preview, chat selection, and add/update confirmation.
    val folderInvites by lazy { FolderInviteDialogs(activity, manager, { api }, ::menu, notify) }

    // Seen by / Read Info: on-demand group viewers and private chat read dates.
    val readInfo by lazy { MessageReadInfoMenus(activity, manager, { api }, ::menu, notify) }

    // Star Gifts: chat inspection, paginated received gifts browser, and sending flow.
    val starGifts by lazy { StarGiftDialogs(activity, manager, { api }, ::menu, notify, starsTopUpRecovery) }

    // Two-step verification: unified password, hint, recovery email, and pending code flows.
    val twoStepMenus by lazy { TwoStepMenus(activity, manager, { api }, ::menu, ::confirm, notify) }

    // Privacy settings & account auto-delete TTL coordinator.
    val privacyMenus by lazy { PrivacyMenus(activity, manager, { api }, ::menu, ::confirm, notify) }

    // Sticker and custom emoji pack preview & install/uninstall flows.
    val stickerPacks by lazy {
        StickerPackDialogs(
            activity = activity,
            manager = manager,
            notify = notify,
            currentChat = { currentChatProvider() },
            insertCustomEmojiProvider = { customEmojiInserterProvider() },
        )
    }

    // Unified message-entity picker & dispatch (@mention, #hashtag, /botcommand, phone, email, url).
    private val entityMenus by lazy {
        MessageEntityMenus(
            activity = activity,
            manager = manager,
            menu = ::menu,
            confirm = ::confirm,
            notify = notify,
            browse = ::browse,
            openChat = openChat,
            openMessage = openMessage,
            currentChatProvider = { currentChatProvider() },
            hashtagSearchLauncher = { hashtagSearchLauncher },
        )
    }

    // Multi-message modal picker and Left Softkey batch Actions submenu.
    private val fallbackShareLauncher by lazy {
        MessageShareLauncher(
            activity = activity,
            notify = notify,
            withDownloadedMedia = { msg, onReady, _ -> onReady(msg) },
        )
    }

    private val messageSelectionDialogs by lazy {
        MessageSelectionDialogs(
            activity = activity,
            manager = manager,
            apiProvider = { api },
            menu = ::menu,
            confirm = ::confirm,
            notify = notify,
            forwardDialogsProvider = {
                forwardSaveDialogsProvider?.invoke()
                    ?: createFallbackForwardSaveDialogs(activity, manager, notify) { currentChatProvider()?.title.orEmpty() }
            },
            shareMessages = { selected, onLaunched ->
                val handler = shareMessagesHandler
                if (handler != null) {
                    handler(selected, onLaunched)
                } else {
                    fallbackShareLauncher.shareMessages(selected, onLaunched)
                }
            },
        )
    }

    private fun <T> display(
        result: Result<T>,
        action: (T) -> Unit,
    ) {
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            result.fold(onSuccess = action, onFailure = { notify(it.message ?: "Telegram operation failed", true) })
        }
    }

    private fun menu(
        title: String,
        options: List<MenuOption>,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        // Slice 1016: keyed by title — a repeat async menu replaces
        // its earlier copy instead of stacking, while a nested menu
        // with a different title stacks over its parent.
        if (options.isEmpty()) {
            notify("No items available", false)
        } else {
            OptionsMenuDialog(activity, title, options).showSingleInstance("feature-menu:$title")
        }
    }

    private fun input(
        title: String,
        initial: String = "",
        secret: Boolean = false,
        numeric: Boolean = false,
        submitLabel: String = "OK",
        action: (String) -> Unit,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        KeypadTextDialog(
            activity,
            title,
            initial,
            secret,
            manager.keypadTimeoutMs,
            submitLabel = submitLabel,
            numeric = numeric,
            onSubmit = action,
        ).showIfKeyNotShowing("feature-input:$title")
    }

    private fun confirm(
        title: String,
        description: String,
        action: () -> Unit,
    ) {
        menu(
            "$title\n$description",
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_telegram_feature_menus_cancel)) {
                },
                MenuOption(2, UiText.resource(R.string.menu_telegram_feature_menus_confirm), action),
            ),
        )
    }

    private fun copy(value: String) {
        activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Telegram", value))
        notify("Copied", false)
    }

    private fun browse(url: String) {
        val normalizedUrl = LinkRouter.normalizeUrl(url)
        if (normalizedUrl == null) {
            notify("Unsupported link type", true)
            return
        }
        val mode = BrowserStorage.getLinkRoutingMode(activity)
        when (LinkRouter.route(normalizedUrl, BrowserActivity.isWebViewAvailable(), mode)) {
            LinkDestination.InAppBrowser -> openBrowserUrl(normalizedUrl)
            LinkDestination.NativeAppOrInAppBrowser -> {
                if (!NativeAppHandoffCoordinator.tryOpenInNativeApp(activity, normalizedUrl)) {
                    openBrowserUrl(normalizedUrl)
                }
            }
            LinkDestination.ExternalBrowser -> openExternally(normalizedUrl)
            LinkDestination.TelegramInternal -> openTelegramInternal(normalizedUrl)
            LinkDestination.Unsupported -> notify("Unsupported link type", true)
        }
    }

    private fun openExternally(url: String) {
        if (ExternalLinkLauncher.openInExternalApp(activity, url, BrowserStorage.getLinkRoutingMode(activity))) {
            return
        }
        if (!NativeAppHandoffCoordinator.openExternally(activity, url)) {
            notify("No application can open this link", true)
        }
    }

    private fun openTelegramInternal(url: String) {
        // Schemeless t.me / telegram.me links ("t.me/username", as posted
        // in messages and as typed into "Open a Telegram link") carry no
        // scheme, so Uri.parse finds no host and the old code fell through
        // to the external browser, which cannot open a schemeless URL
        // either. Normalize first via LinkRouter.normalizeUrl so every
        // downstream parser and Uri.parse receives an explicit scheme.
        val normalizedUrl = LinkRouter.normalizeUrl(url) ?: url
        if (listOf(giftCodes::tryOpenLink, boosts::tryOpenLink, folderInvites::tryOpenLink, stickerPacks::tryOpenLink).any { it(normalizedUrl) }) return
        MiniAppPolicy.parseAppLink(normalizedUrl)?.let {
            miniApps.openLink(it)
            return
        }
        val uri = Uri.parse(normalizedUrl)
        if (uri.host?.lowercase() in setOf("t.me", "telegram.me", "www.t.me", "www.telegram.me")) {
            val path = uri.pathSegments
            val first = path.firstOrNull().orEmpty()
            if (first.startsWith("+") || first == "joinchat") {
                inviteLink(normalizedUrl)
                return
            }
            if (path.size >= 2 && path.last().toLongOrNull() != null) {
                openLinkedMessage(normalizedUrl)
                return
            }
            if (path.size == 1 && path[0].matches(Regex("[A-Za-z0-9_]+"))) {
                openTelegramChat(path[0])
                return
            }
        }
        // tg://resolve?domain= links: the form Telegram itself uses
        // for "open this channel/user". The t.me host block above does
        // not match them (host is "resolve"), so handle them here
        // instead of falling through to the system, which has no
        // Telegram to hand them to on Joe's phone.
        if (uri.scheme?.lowercase() == "tg" && uri.host?.lowercase() == "resolve") {
            val domain = uri.getQueryParameter("domain")
            if (!domain.isNullOrBlank()) {
                openTelegramChat(domain)
                return
            }
        }
        // tg:// links other than resolve, and t.me paths no branch
        // above recognised: hand to the system (Telegram resolves
        // tg:// intents) — today's fall-through.
        openExternally(normalizedUrl)
    }

    /** A t.me/<chat>/<message-id> link: open that message in its chat. */
    private fun openLinkedMessage(url: String) {
        api.linkedMessage(url) {
            display(it) { info ->
                val message = info.message
                if (message == null) notify("The linked message is unavailable", true) else api.chat(info.chatId) { display(it) { chat -> openMessage(manager.featureChat(chat), message.id) } }
            }
        }
    }

    /** A t.me/<username> or tg://resolve?domain= link: open that chat. */
    private fun openTelegramChat(domain: String) {
        manager.resolveAndCreateChat("@$domain") { chat, error ->
            if (chat != null) openChat(chat) else notify(error ?: "Could not open Telegram chat", true)
        }
    }

    fun scheduled(chat: ChatModel) {
        api.scheduled(chat.id) { result ->
            display(result) { messages ->
                if (messages.isEmpty()) {
                    notify("No scheduled messages", false)
                    return@display
                }
                menu(
                    "Scheduled messages",
                    messages.mapIndexed { index, message ->
                        val whenText =
                            (message.schedulingState as? TdApi.MessageSchedulingStateSendAtDate)?.sendDate?.let {
                                DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it.toLong() * 1000))
                            } ?: "When online"
                        val text = scheduledMessageSummary(message)
                        MenuOption(
                            index + 1,
                            UiText.resource(
                                R.string.menu_telegram_feature_menus_option,
                                whenText,
                                text.take(60),
                            ),
                        ) { scheduledActions(chat, message) }
                    },
                )
            }
        }
    }

    private fun scheduledActions(
        chat: ChatModel,
        message: TdApi.Message,
    ) {
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_telegram_feature_menus_send_now)) {
                confirm("Send now?", "This message will be sent immediately") {
                    api.reschedule(chat.id, message.id, null) {
                        display(it) {
                            notify("Message released for sending", false)
                            scheduled(chat)
                        }
                    }
                }
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_telegram_feature_menus_change_time)) {
                showSharedScheduleTimePickerMenu(
                    activity = activity,
                    chat = chat,
                    notify = notify,
                    timeoutMs = manager.keypadTimeoutMs,
                ) { state ->
                    api.reschedule(chat.id, message.id, state) {
                        display(it) {
                            notify("Schedule time updated", false)
                            scheduled(chat)
                        }
                    }
                }
            },
        )
        val content = message.content
        if (content is TdApi.MessageText) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_telegram_feature_menus_edit_text)) {
                    input("Edit text", content.text?.text.orEmpty()) { updatedText ->
                        if (updatedText.trim().isEmpty()) {
                            notify("Message text cannot be empty", true)
                            return@input
                        }
                        manager.editMessageText(chat.id, message.id, updatedText) { ok ->
                            if (ok) {
                                notify("Scheduled message updated", false)
                                scheduled(chat)
                            } else {
                                notify("Could not update scheduled message", true)
                            }
                        }
                    }
                },
            )
        } else if (isCaptionableScheduledContent(content)) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_telegram_feature_menus_edit_caption)) {
                    input("Edit caption", scheduledContentCaption(content).orEmpty()) { updatedCaption ->
                        api.editCaption(chat.id, message.id, updatedCaption) {
                            display(it) {
                                notify("Caption updated", false)
                                scheduled(chat)
                            }
                        }
                    }
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_telegram_feature_menus_delete_scheduled_message)) {
                confirm("Delete scheduled message?", "It will not be sent") {
                    manager.deleteSelectedMessages(chat.id, longArrayOf(message.id), false) { display(it) { scheduled(chat) } }
                }
            },
        )
        menu("Scheduled message", options)
    }

    fun contactPicker(chatId: Long) {
        manager.loadContacts { contacts ->
            activity.runOnUiThread {
                menu(
                    "Share a contact",
                    contacts.filter { it.phoneNumber.isNotBlank() }.mapIndexed { i, contact ->
                        MenuOption(i + 1, UiText.resource(R.string.menu_telegram_feature_menus_option_2, contact.firstName, contact.lastName)) {
                            confirm("Share this contact?", "${contact.firstName} ${contact.lastName}\n${contact.phoneNumber}") {
                                api.sendContact(
                                    chatId,
                                    TdApi.Contact(contact.phoneNumber, contact.firstName, contact.lastName, "", contact.userId),
                                ) { display(it) { notify("Contact queued for sending", false) } }
                            }
                        }
                    },
                )
            }
        }
    }

    fun contact(message: MessageModel) {
        api.message(message.chatId, message.id) { result ->
            display(result) { actual ->
                val contact = (actual.content as? TdApi.MessageContact)?.contact ?: return@display
                menu(
                    "${contact.firstName} ${contact.lastName}\n${contact.phoneNumber}",
                    listOf(
                        MenuOption(1, UiText.resource(R.string.menu_telegram_feature_menus_copy_phone_number)) { copy(contact.phoneNumber) },
                        MenuOption(2, UiText.resource(R.string.menu_telegram_feature_menus_add_to_telegram_contacts)) {
                            confirm("Add contact?", "${contact.firstName} ${contact.lastName}") {
                                manager.addContact(
                                    contact.phoneNumber,
                                    contact.firstName,
                                    contact.lastName,
                                ) { success, error -> notify(if (success) "Contact added" else error ?: "Could not add contact", !success) }
                            }
                        },
                        MenuOption(3, UiText.resource(R.string.menu_telegram_feature_menus_open_telegram_chat)) {
                            if (contact.userId != 0L) {
                                api.privateChat(contact.userId) { display(it) { chat -> openChat(manager.featureChat(chat)) } }
                            } else {
                                manager.resolveAndCreateChat(contact.phoneNumber) { chat, error -> if (chat != null) openChat(chat) else notify(error ?: "Could not open chat", true) }
                            }
                        },
                    ),
                )
            }
        }
    }

    /**
     * Entry for MainActivity deep links: a t.me / tg://resolve URI the
     * system delivered via ACTION_VIEW. Same pipeline as a tapped
     * message link (LinkRouter -> openTelegramInternal).
     */
    fun openTelegramLink(url: String) {
        browse(url)
    }

    fun invite() {
        input("Open a Telegram link") { link -> browse(link.trim()) }
    }

    private fun inviteLink(link: String) {
        api.checkInvite(link) { result ->
            display(result) { info ->
                if (info.chatId != 0L || info.subscriptionInfo != null) {
                    starSubscriptions.handleInvite(link, info)
                    return@display
                }
                confirm(if (info.createsJoinRequest) "Request to join?" else "Join chat?", "${info.title}\n${info.memberCount} members\n${info.description.orEmpty().take(120)}") {
                    api.joinInvite(link) { joined ->
                        if (joined.exceptionOrNull()?.message?.contains("INVITE_REQUEST_SENT") == true) {
                            activity.runOnUiThread { notify("Join request sent", false) }
                        } else {
                            display(joined) { openChat(manager.featureChat(it)) }
                        }
                    }
                }
            }
        }
    }

    fun join(chat: ChatModel) {
        confirm("Join ${chat.title}?", "You will join this group/channel and start receiving its messages") {
            api.joinChat(chat.id) { result ->
                activity.runOnUiThread {
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    result.fold(
                        onSuccess = {
                            notify("Joined ${chat.title}", false)
                            manager.loadChats()
                        },
                        onFailure = { error ->
                            val msg = error.message.orEmpty()
                            val text =
                                if (msg.contains("already", ignoreCase = true)) "Already a member of ${chat.title}" else msg.ifBlank { "Could not join chat" }
                            notify(text, true)
                        },
                    )
                }
            }
        }
    }

    fun leave(chat: ChatModel) {
        confirm("Leave ${chat.title}?", "You will stop receiving new messages from this chat") {
            api.leave(chat.id) {
                display(it) {
                    notify("Left chat", false)
                    manager.loadChats()
                }
            }
        }
    }

    fun unread(chat: ChatModel) {
        manager.markChatUnread(chat.id, !chat.isMarkedUnread) { display(it) { notify(if (chat.isMarkedUnread) "Unread mark cleared" else "Marked unread", false) } }
    }

    fun commands(chat: ChatModel) {
        api.botCommands(chat.id) {
            display(it) { commands ->
                if (commands.isEmpty()) {
                    notify("This chat has no published bot commands", false)
                } else {
                    menu(
                        "Bot commands",
                        commands.mapIndexed {
                                i,
                                cmd,
                            ->
                            MenuOption(
                                i + 1,
                                UiText.resource(
                                    R.string.menu_telegram_feature_menus_option,
                                    cmd.text,
                                    cmd.description,
                                ),
                            ) { manager.sendMessage(chat.id, cmd.text) }
                        },
                    )
                }
            }
        }
    }

    fun buttons(message: MessageModel) {
        api.buttonRows(message.chatId, message.id) {
            display(it) { rows ->
                var nextId = 0
                val grid =
                    rows.map { row ->
                        row.map { button ->
                            MenuOption(++nextId, botButtons.label(button)) {
                                when (val type = button.inlineType) {
                                    is TdApi.InlineKeyboardButtonTypeCallback ->
                                        api.callback(message.chatId, message.id, type.data) {
                                            display(it) { answer ->
                                                if (!answer.text.isNullOrBlank()) menu("Bot response", listOf(MenuOption(1, answer.text) {}))
                                                if (!answer.url.isNullOrBlank()) confirm("Open bot link?", answer.url) { browse(answer.url) }
                                            }
                                        }
                                    is TdApi.InlineKeyboardButtonTypeCallbackWithPassword ->
                                        input("Two-step password for this bot action", secret = true) { password ->
                                            api.passwordCallback(message.chatId, message.id, password, type.data) {
                                                display(it) { answer ->
                                                    if (!answer.text.isNullOrBlank()) menu("Bot response", listOf(MenuOption(1, answer.text) {}))
                                                    if (!answer.url.isNullOrBlank()) confirm("Open bot link?", answer.url) { browse(answer.url) }
                                                }
                                            }
                                        }
                                    is TdApi.InlineKeyboardButtonTypeUser -> api.privateChat(type.userId) { display(it) { chat -> openChat(manager.featureChat(chat)) } }
                                    is TdApi.InlineKeyboardButtonTypeLoginUrl -> botButtons.loginUrl(message, type)
                                    is TdApi.InlineKeyboardButtonTypeUrl -> confirm("Open link?", type.url) { browse(type.url) }
                                    is TdApi.InlineKeyboardButtonTypeCopyText -> copy(type.text)
                                    is TdApi.InlineKeyboardButtonTypeWebApp -> miniApps.open(message, button, type.url, MiniAppPolicy.Source.INLINE)
                                    is TdApi.InlineKeyboardButtonTypeBuy -> payments.openInvoice(message)
                                    is TdApi.InlineKeyboardButtonTypeSwitchInline -> botButtons.switchInline(button, type)
                                    else ->
                                        when (val keyboardType = button.keyboardType) {
                                            is TdApi.KeyboardButtonTypeText -> manager.sendMessage(message.chatId, button.label)
                                            is TdApi.KeyboardButtonTypeRequestPhoneNumber ->
                                                confirm("Share your phone number?", "The bot will receive your Telegram contact card") {
                                                    manager.loadCurrentUser { profile ->
                                                        if (profile == null) {
                                                            notify(
                                                                "Could not load your contact",
                                                                true,
                                                            )
                                                        } else {
                                                            api.sendContact(message.chatId, TdApi.Contact(profile.phoneNumber, profile.firstName, profile.lastName, "", profile.userId)) {
                                                                display(it) { notify("Contact queued for sending", false) }
                                                            }
                                                        }
                                                    }
                                                }
                                            is TdApi.KeyboardButtonTypeRequestLocation ->
                                                confirm(
                                                    "Share your current location?",
                                                    "The bot will receive your GPS coordinates",
                                                ) { shareLocation(message.chatId) }
                                            is TdApi.KeyboardButtonTypeRequestUsers -> botButtons.requestUsers(message, keyboardType)
                                            is TdApi.KeyboardButtonTypeRequestChat -> botButtons.requestChat(message, keyboardType)
                                            is TdApi.KeyboardButtonTypeRequestPoll -> botButtons.requestPoll(message, keyboardType)
                                            is TdApi.KeyboardButtonTypeWebApp -> miniApps.open(message, button, keyboardType.url, MiniAppPolicy.Source.KEYBOARD)
                                            else -> notify("This button requires an interaction not yet supported by TeleFlip", true)
                                        }
                                }
                            }
                        }
                    }
                if (grid.all { it.isEmpty() }) {
                    notify("No items available", false)
                } else if (!activity.isFinishing && !activity.isDestroyed) {
                    BotControlsDialog(activity, "Bot buttons", grid).show()
                }
            }
        }
    }

    fun caption(message: MessageModel) {
        api.properties(message.chatId, message.id) {
            display(it) { properties ->
                if (!properties.canBeEdited) {
                    notify("This caption can no longer be edited", true)
                    return@display
                }
                input("Edit caption", message.mediaCaption) { text -> api.editCaption(message.chatId, message.id, text) { display(it) { notify("Caption updated", false) } } }
            }
        }
    }

    fun link(message: MessageModel) {
        api.messageLink(message.chatId, message.id) { display(it) { value -> copy(value) } }
    }

    fun translate(message: MessageModel) {
        input("Translate to language code (en, es, fr…)", manager.translationTargetLanguage) { language ->
            api.translate(message.chatId, message.id, language.trim()) {
                display(it) { text ->
                    input("Translation • LSK copies text", text.text, submitLabel = "Copy") { copy(it) }
                }
            }
        }
    }

    fun links(message: MessageModel) = entityMenus.show(message)

    fun entities(message: MessageModel) = entityMenus.show(message)

    fun reveal(message: MessageModel) {
        input("Message with spoilers revealed", message.text, submitLabel = "Copy") { copy(it) }
    }

    fun save(message: MessageModel) {
        manager.openSavedMessages { chat, error ->
            if (chat == null) {
                notify(
                    error ?: "Could not open Saved Messages",
                    true,
                )
            } else {
                manager.forwardMessage(
                    message.chatId,
                    chat.id,
                    message.id,
                ) { success -> notify(if (success) "Forwarding to Saved Messages" else "This message could not be forwarded", !success) }
            }
        }
    }

    fun delete(message: MessageModel) {
        api.properties(message.chatId, message.id) {
            display(it) { props ->
                val options = mutableListOf<MenuOption>()
                if (props.canBeDeletedOnlyForSelf) {
                    options.add(
                        MenuOption(
                            1,
                            UiText.resource(R.string.menu_telegram_feature_menus_delete_for_me),
                        ) { deleteConfirmed(message, false) },
                    )
                }
                if (props.canBeDeletedForAllUsers) {
                    options.add(
                        MenuOption(
                            2,
                            UiText.resource(R.string.menu_telegram_feature_menus_delete_for_everyone),
                        ) { deleteConfirmed(message, true) },
                    )
                }
                menu("Delete message", options)
            }
        }
    }

    private fun deleteConfirmed(
        message: MessageModel,
        everyone: Boolean,
    ) {
        confirm("Delete message?", if (everyone) "For everyone in this chat" else "Only from your history") {
            manager.deleteSelectedMessages(message.chatId, longArrayOf(message.id), everyone) { display(it) { notify("Message deleted", false) } }
        }
    }

    fun formatting(onInsertTag: (prefix: String, suffix: String) -> Unit) {
        val tags =
            listOf(
                Triple("Bold (*text*)", "*", "*"),
                Triple("Italic (_text_)", "_", "_"),
                Triple("Monospace (`code`)", "`", "`"),
                Triple("Spoiler (||text||)", "||", "||"),
                Triple("Underline (__text__)", "__", "__"),
                Triple("Strikethrough (~text~)", "~", "~"),
                Triple("Link ([text](url))", "[", "](https://)"),
            )
        menu(
            "Insert formatting",
            tags.mapIndexed { i, (label, prefix, suffix) ->
                MenuOption(i + 1, label) {
                    onInsertTag(prefix, suffix)
                }
            },
        )
    }

    private fun messageText(message: TdApi.Message): String =
        when (val content = message.content) {
            is TdApi.MessageText -> content.text.text
            is TdApi.MessagePhoto -> content.caption.text.ifBlank { "Photo" }
            is TdApi.MessageVideo -> content.caption.text.ifBlank { "Video" }
            else -> "Media message"
        }

    fun replies(message: MessageModel) {
        api.thread(message.chatId, message.id) { display(it) { info -> threadPage(info, 0) } }
    }

    private fun threadPage(
        info: TdApi.MessageThreadInfo,
        fromId: Long,
    ) {
        api.threadHistory(info, fromId) {
            display(it) { messages ->
                val options =
                    mutableListOf(
                        MenuOption(1, UiText.resource(R.string.menu_telegram_feature_menus_write_a_reply)) {
                            threadReply(
                                info,
                                info.messageThreadId,
                            )
                        },
                    )
                messages.sortedBy { it.id }.forEach { message ->
                    options.add(
                        MenuOption(options.size + 1, messageText(message).take(80)) {
                            menu(
                                messageText(message),
                                listOf(
                                    MenuOption(1, UiText.resource(R.string.menu_telegram_feature_menus_reply_to_this_message)) {
                                        threadReply(
                                            info,
                                            message.id,
                                        )
                                    },
                                    MenuOption(
                                        2,
                                        UiText.resource(R.string.menu_telegram_feature_menus_open_message_in_chat),
                                    ) { api.chat(info.chatId) { display(it) { chat -> openMessage(manager.featureChat(chat), message.id) } } },
                                ),
                            )
                        },
                    )
                }
                val oldest = messages.minOfOrNull { it.id }
                if (messages.size >= 49 && oldest != null && oldest != fromId) {
                    options.add(
                        MenuOption(options.size + 1, UiText.resource(R.string.menu_telegram_feature_menus_earlier_replies)) {
                            threadPage(info, oldest)
                        },
                    )
                }
                menu("Replies / comments", options)
            }
        }
    }

    private fun threadReply(
        info: TdApi.MessageThreadInfo,
        replyId: Long,
    ) {
        input("Reply to discussion") { text ->
            api.replyToThread(info, replyId, text) {
                display(it) {
                    notify("Reply queued for sending", false)
                    threadPage(info, 0)
                }
            }
        }
    }

    fun selectMessages(
        chat: ChatModel,
        initialSelectedIds: Set<Long> = emptySet(),
    ) = messageSelectionDialogs.show(chat, initialSelectedIds)

    fun privacy() = privacyMenus.open()

    fun twoStep() = twoStepMenus.open()
}

internal fun scheduledMessageSummary(message: TdApi.Message): String =
    when (val content = message.content) {
        is TdApi.MessageText -> content.text?.text.orEmpty().ifBlank { "Message" }
        is TdApi.MessagePhoto -> content.caption?.text.orEmpty().ifBlank { "Photo" }
        is TdApi.MessageVideo -> content.caption?.text.orEmpty().ifBlank { "Video" }
        is TdApi.MessageDocument -> content.caption?.text.orEmpty().ifBlank { "Document" }
        is TdApi.MessageAnimation -> content.caption?.text.orEmpty().ifBlank { "GIF" }
        is TdApi.MessageAudio -> content.caption?.text.orEmpty().ifBlank { "Audio" }
        is TdApi.MessageVoiceNote -> content.caption?.text.orEmpty().ifBlank { "Voice note" }
        is TdApi.MessagePaidMedia -> content.caption?.text.orEmpty().ifBlank { "Media message" }
        else -> "Media message"
    }

internal fun isCaptionableScheduledContent(content: TdApi.MessageContent?): Boolean =
    content is TdApi.MessagePhoto ||
        content is TdApi.MessageVideo ||
        content is TdApi.MessageDocument ||
        content is TdApi.MessageAnimation ||
        content is TdApi.MessageAudio ||
        content is TdApi.MessageVoiceNote ||
        content is TdApi.MessagePaidMedia

internal fun scheduledContentCaption(content: TdApi.MessageContent?): String? =
    when (content) {
        is TdApi.MessagePhoto -> content.caption?.text
        is TdApi.MessageVideo -> content.caption?.text
        is TdApi.MessageDocument -> content.caption?.text
        is TdApi.MessageAnimation -> content.caption?.text
        is TdApi.MessageAudio -> content.caption?.text
        is TdApi.MessageVoiceNote -> content.caption?.text
        is TdApi.MessagePaidMedia -> content.caption?.text
        else -> null
    }
