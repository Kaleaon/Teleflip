package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.export.ExportFormat
import com.teleflip.app.model.AccountListLabels
import com.teleflip.app.model.ChatListTarget
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.UiText
import com.teleflip.app.model.UserErrorFormatter
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.storage.AccountSlots
import com.teleflip.app.telegram.TelegramManager

/** Navigation host seams for [ChatListOptionsDialogs]. */
interface ChatListNavHost {
    fun focusedOrTopChat(): ChatModel?

    fun openConversation(
        chat: ChatModel,
        targetMessageId: Long? = null,
    )

    fun showAccounts() {}

    fun showSettings()

    fun openBrowser()

    fun showImageBrowser()

    fun lockAppNow() {}
}

/** Per-chat action host seams for [ChatListOptionsDialogs]. */
interface ChatListChatHost {
    fun archiveOrUnarchive(chat: ChatModel)

    fun showDeleteChat(chat: ChatModel)

    fun activeChatListTarget(): ChatListTarget

    fun isAllFoldersAggregateTab(): Boolean = false

    fun unreadChatsInActiveTab(): List<ChatModel> = emptyList()

    fun activeTabName(): String = "All"

    fun enterSelectionMode(initialChat: ChatModel? = null) {}

    fun exitSelectionMode() {}

    fun archiveOrUnarchiveChats(chats: List<ChatModel>) {}
}

/** The two host seams, grouped (detekt interface thresholds). */
class ChatListOptionsHosts(
    val nav: ChatListNavHost,
    val chat: ChatListChatHost,
    val showCalls: (Boolean) -> Unit = {},
    val showChatDetails: (ChatModel) -> Unit = {},
)

/** Existing dialog holders the chat-list menus delegate to. */
class ChatListMenuHolders(
    val featureMenus: TelegramFeatureMenus,
    val storiesDialogs: StoriesDialogs,
    val reportStatsDialogs: ReportStatsDialogs,
    val contactsProfileDialogs: ContactsProfileDialogs,
    val chatMuteBlockedUsersDialogs: ChatMuteBlockedUsersDialogs,
    val chatFolderAppearanceDialogs: ChatFolderAppearanceDialogs,
)

/**
 * The chat-list LSK options menu (general + focused-chat rows),
 * the new-chat dialog, global search and chat-history export.
 *
 * CODE-01 slice 16 (standards gap list §5): extracted verbatim
 * from `MainActivity`; toasts go through [notify], navigation
 * and per-chat actions through [hosts], and the stories /
 * report / contacts / mute / folder-appearance menus through
 * their existing dialog holders. Behaviour unchanged: the same
 * options in the same order, D-pad rows with RSK back.
 */
class ChatListOptionsDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val holders: ChatListMenuHolders,
    private val hosts: ChatListOptionsHosts,
) {
    private val batchActionsDialogs by lazy {
        ChatListBatchActionsDialogs(
            activity = activity,
            telegramManager = telegramManager,
            notify = notify,
            commitInputEngines = commitInputEngines,
            activeChatListTarget = { hosts.chat.activeChatListTarget() },
            archiveOrUnarchiveChats = { chats -> hosts.chat.archiveOrUnarchiveChats(chats) },
            exitSelectionMode = { hosts.chat.exitSelectionMode() },
        )
    }

    fun showBatchChatActionsMenu(selectedChats: List<ChatModel>) {
        batchActionsDialogs.showBatchActionsMenu(selectedChats)
    }

    private fun requireNonBlankNewChatInput(
        raw: String,
        errorMessage: String,
        onValid: (String) -> Unit,
    ) {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) {
            notify(errorMessage, true)
        } else {
            onValid(trimmed)
        }
    }

    fun showNewChatDialog() {
        commitInputEngines()
        NewChatDialog(
            context = activity,
            timeoutMs = telegramManager.keypadTimeoutMs,
            onStartChatByQuery = { query ->
                requireNonBlankNewChatInput(query, "Please enter a @username or +phone") { trimmed ->
                    telegramManager.resolveAndCreateChat(trimmed) { chat, err ->
                        if (chat != null) {
                            hosts.nav.openConversation(chat)
                        } else {
                            notify(UserErrorFormatter.formatCallbackError(err, "Could not open chat"), true)
                        }
                    }
                }
            },
            onOpenSavedMessages = {
                telegramManager.openSavedMessages { savedChat, error ->
                    if (savedChat != null) {
                        hosts.nav.openConversation(savedChat)
                    } else {
                        notify(UserErrorFormatter.formatCallbackError(error, "Could not open Saved Messages"), true)
                    }
                }
            },
            onCreateGroup = { title ->
                requireNonBlankNewChatInput(title, "Please enter a group title") { trimmed ->
                    telegramManager.createGroupOrChannel(trimmed, isChannel = false) { groupChat, err ->
                        if (groupChat != null) {
                            notify("Created group: ${groupChat.title}", false)
                            hosts.nav.openConversation(groupChat)
                        } else {
                            notify(UserErrorFormatter.formatCallbackError(err, "Could not create group"), true)
                        }
                    }
                }
            },
            onCreateChannel = { title ->
                requireNonBlankNewChatInput(title, "Please enter a channel title") { trimmed ->
                    telegramManager.createGroupOrChannel(trimmed, isChannel = true) { channelChat, err ->
                        if (channelChat != null) {
                            notify("Created channel: ${channelChat.title}", false)
                            hosts.nav.openConversation(channelChat)
                        } else {
                            notify(UserErrorFormatter.formatCallbackError(err, "Could not create channel"), true)
                        }
                    }
                }
            },
            onStartSecretChat = { query ->
                requireNonBlankNewChatInput(query, "Please enter a @username or +phone") { trimmed ->
                    telegramManager.startSecretChat(trimmed) { secretChat, err ->
                        if (secretChat != null) {
                            notify("🔒 Secret Chat started with ${secretChat.title}", false)
                            hosts.nav.openConversation(secretChat)
                        } else {
                            notify(UserErrorFormatter.formatCallbackError(err, "Could not start Secret Chat"), true)
                        }
                    }
                }
            },
        ).show()
    }

    fun showChatListOptionsMenu() {
        commitInputEngines()
        val focusedChat = hosts.nav.focusedOrTopChat()
        val options = mutableListOf<MenuOption>()

        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_new_chat_group_channel)) {
                showNewChatDialog()
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_search_chats_contacts_messages)) {
                showSearchDialog()
            },
        )
        if (focusedChat != null) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_this_chat, focusedChat.title)) {
                    showFocusedChatOptionsMenu(focusedChat)
                },
            )
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_select_chats)) {
                    hosts.chat.enterSelectionMode(null)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_saved_messages)) {
                telegramManager.openSavedMessages { savedChat, error ->
                    if (savedChat != null) {
                        hosts.nav.openConversation(savedChat)
                    } else {
                        notify(UserErrorFormatter.formatCallbackError(error, "Could not open Saved Messages"), true)
                    }
                }
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_telegram_contacts)) {
                holders.contactsProfileDialogs.showContactsMenu()
            },
        )
        val missedCalls = telegramManager.missedCallCount.value
        options.add(
            MenuOption(
                options.size + 1,
                if (missedCalls > 0) "📞 Calls ($missedCalls missed)" else "📞 Calls",
            ) {
                hosts.showCalls(false)
            },
        )
        val unseenStories = telegramManager.storyPosters.value.sumOf { it.unseenCount }
        options.add(
            MenuOption(
                options.size + 1,
                if (unseenStories > 0) "📖 Stories ($unseenStories new)" else "📖 Stories",
            ) {
                holders.storiesDialogs.showStoriesList()
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_settings_shortcut_0)) {
                hosts.nav.showSettings()
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_more_tools)) {
                showMoreToolsMenu()
            },
        )
        if (PasscodeManager.isEnabled(activity)) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_lock_app)) {
                    hosts.nav.lockAppNow()
                },
            )
        }
        OptionsMenuDialog(activity, "Chat Options", options).show()
    }

    fun showChatPreviewDialog(chat: ChatModel) {
        commitInputEngines()
        ChatPreviewDialog(
            context = activity,
            telegramManager = telegramManager,
            chat = chat,
            onOpenChat = { target -> hosts.nav.openConversation(target) },
            onMarkRead = { target ->
                telegramManager.markChatAsRead(target.id)
                notify("Marked ${target.title} as read", false)
            },
            onToggleUnread = { target -> holders.featureMenus.unread(target) },
        ).show()
    }

    private fun showFocusedChatOptionsMenu(focusedChat: ChatModel) {
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_preview_chat)) {
                showChatPreviewDialog(focusedChat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_chat_details)) {
                hosts.showChatDetails(focusedChat)
            },
        )
        val pinLabel = if (focusedChat.isPinned) "📌 Unpin ${focusedChat.title}" else "📌 Pin ${focusedChat.title}"
        val chatListTarget = hosts.chat.activeChatListTarget()
        options.add(
            MenuOption(options.size + 1, pinLabel) {
                telegramManager.toggleChatPin(focusedChat.id, focusedChat.isPinned, chatListTarget) { isNowPinned ->
                    notify(if (isNowPinned) "Pinned ${focusedChat.title}" else "Unpinned ${focusedChat.title}", false)
                }
            },
        )
        if (
            PinnedChatsReorderPolicy.shouldShowReorderOption(
                target = chatListTarget,
                isAllFoldersAggregateTab = hosts.chat.isAllFoldersAggregateTab(),
                allChats = telegramManager.chats.value,
                chatFolders = telegramManager.chatFolders.value,
                folderChatIds = telegramManager.folderChatIds.value,
            )
        ) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_reorder_pinned_chats)) {
                    PinnedChatsReorderDialog(
                        context = activity,
                        telegramManager = telegramManager,
                        chatListTarget = chatListTarget,
                    ).show()
                },
            )
        }
        val muteLabel = if (focusedChat.isMuted) "🔔 Unmute ${focusedChat.title}" else "🔇 Mute Notifications..."
        options.add(
            MenuOption(options.size + 1, muteLabel) {
                holders.chatMuteBlockedUsersDialogs.showChatMuteDialog(focusedChat.id, focusedChat.isMuted, focusedChat.title)
            },
        )
        options.add(buildUnifiedReadUnreadOption(options.size + 1, focusedChat))
        if (focusedChat.unreadPollVoteCount > 0) {
            options.add(
                MenuOption(
                    options.size + 1,
                    UiText.resource(R.string.menu_chat_list_options_dialogs_mark_poll_votes_read, focusedChat.unreadPollVoteCount),
                ) {
                    telegramManager.readAllChatPollVotes(focusedChat.id)
                    notify("Marked poll votes in ${focusedChat.title} as read", false)
                },
            )
        }
        val archiveLabel = if (focusedChat.isArchived) "📤 Unarchive ${focusedChat.title}" else "📦 Archive ${focusedChat.title}"
        options.add(
            MenuOption(options.size + 1, archiveLabel) {
                hosts.chat.archiveOrUnarchive(focusedChat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_assign_to_folder, focusedChat.title)) {
                holders.chatFolderAppearanceDialogs.showAssignChatFolderMenu(focusedChat)
            },
        )
        options.add(
            MenuOption(options.size + 1, ChatDeletionPolicy.deleteMenuLabel(focusedChat)) {
                hosts.chat.showDeleteChat(focusedChat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_select_multiple_chats)) {
                hosts.chat.enterSelectionMode(focusedChat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_more_chat_settings)) {
                showMoreChatSettingsMenu(focusedChat)
            },
        )
        OptionsMenuDialog(
            context = activity,
            title = "This Chat: ${focusedChat.title}",
            options = options,
            onCancel = { showChatListOptionsMenu() },
        ).show()
    }

    private fun buildUnifiedReadUnreadOption(
        id: Int,
        focusedChat: ChatModel,
    ): MenuOption =
        when {
            focusedChat.unreadCount > 0 ->
                MenuOption(id, UiText.resource(R.string.menu_chat_list_options_dialogs_mark_read, focusedChat.title)) {
                    telegramManager.markChatAsRead(focusedChat.id)
                    notify("Marked ${focusedChat.title} as read", false)
                }
            focusedChat.isMarkedUnread ->
                MenuOption(id, UiText.resource(R.string.menu_chat_list_options_dialogs_clear_unread_mark)) {
                    holders.featureMenus.unread(focusedChat)
                }
            else ->
                MenuOption(id, UiText.resource(R.string.menu_chat_list_options_dialogs_mark_as_unread)) {
                    holders.featureMenus.unread(focusedChat)
                }
        }

    private fun showMoreChatSettingsMenu(focusedChat: ChatModel) {
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_chat_list_options_dialogs_chat_wallpaper)) {
                    holders.chatFolderAppearanceDialogs.showWallpaperPicker(focusedChat)
                },
                MenuOption(2, UiText.resource(R.string.menu_chat_list_options_dialogs_chat_theme)) {
                    holders.chatFolderAppearanceDialogs.showChatThemePicker(focusedChat)
                },
                MenuOption(3, UiText.resource(R.string.menu_chat_list_options_dialogs_export_chat_history)) {
                    showChatExportFormatDialog(focusedChat.id, focusedChat.title)
                },
            )
        OptionsMenuDialog(
            context = activity,
            title = "More Chat Settings",
            options = options,
            onCancel = { showFocusedChatOptionsMenu(focusedChat) },
        ).show()
    }

    private fun showMoreToolsMenu() {
        val options = mutableListOf<MenuOption>()
        val unreadChats = hosts.chat.unreadChatsInActiveTab()
        if (unreadChats.isNotEmpty()) {
            val tabName = hosts.chat.activeTabName()
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_mark_all_read, unreadChats.size)) {
                    showMarkAllReadConfirmation(tabName, unreadChats)
                },
            )
        }
        val activeSlot = AccountSlots.activeSlot(activity)
        val accountsLabel =
            AccountListLabels.settingsLabel(
                activeSlot = activeSlot,
                occupied = AccountSlots.occupiedSlots(activity),
                savedLabel = AccountSlots.label(activity, activeSlot),
            )
        options.add(
            MenuOption(options.size + 1, accountsLabel) {
                hosts.nav.showAccounts()
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_open_telegram_link_join_chat)) {
                holders.featureMenus.invite()
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_browser)) {
                hosts.nav.openBrowser()
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_pictures)) {
                hosts.nav.showImageBrowser()
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_premium_stars_gifts)) {
                holders.reportStatsDialogs.showPremiumStarsMenu()
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_refresh_chats)) {
                telegramManager.loadChats()
                notify("Refreshing chats...", false)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_chat_list_options_dialogs_reconnect)) {
                telegramManager.retryConnection()
                notify("Reconnecting...", false)
            },
        )
        OptionsMenuDialog(
            context = activity,
            title = "More Tools",
            options = options,
            onCancel = { showChatListOptionsMenu() },
        ).show()
    }

    private fun showMarkAllReadConfirmation(
        tabName: String,
        unreadChats: List<ChatModel>,
    ) {
        val chatIds = unreadChats.map { it.id }
        val spec = UnreadJumpPolicy.buildMarkAllReadSpec(tabName, chatIds.size)
        DestructiveActionDialog(
            context = activity,
            spec = spec,
            onConfirm = {
                val count = telegramManager.markChatsAsRead(chatIds)
                val chatWord = if (count == 1) "chat" else "chats"
                notify("Marked $count $chatWord as read", false)
            },
        ).show()
    }

    fun showChatExportFormatDialog(
        chatId: Long,
        chatTitle: String,
    ) {
        commitInputEngines()
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_chat_list_options_dialogs_json_format_json)) {
                    startChatExport(chatId, chatTitle, ExportFormat.JSON)
                },
                MenuOption(2, UiText.resource(R.string.menu_chat_list_options_dialogs_html_format_html)) {
                    startChatExport(chatId, chatTitle, ExportFormat.HTML)
                },
                MenuOption(3, UiText.resource(R.string.menu_chat_list_options_dialogs_both_formats_json_html)) {
                    startChatExport(chatId, chatTitle, ExportFormat.BOTH)
                },
            )
        OptionsMenuDialog(activity, "Select Export Format", options).show()
    }

    private fun startChatExport(
        chatId: Long,
        chatTitle: String,
        format: ExportFormat,
    ) {
        ChatExportProgressDialog(
            context = activity,
            scope = activity.lifecycleScope,
            telegramManager = telegramManager,
            chatId = chatId,
            chatTitle = chatTitle,
            format = format,
            onCompleteCallback = { result ->
                result.onSuccess { files ->
                    val names = files.joinToString(", ") { it.name }
                    val dirPath = files.firstOrNull()?.parentDisplayPath ?: ""
                    notify("Export completed! Saved $names to $dirPath", false)
                }.onFailure { err ->
                    if (err is java.util.concurrent.CancellationException) {
                        notify("Chat export cancelled", false)
                    } else {
                        notify(UserErrorFormatter.formatCallbackError(err, "Chat export failed"), true)
                    }
                }
            },
        ).show()
    }

    fun showSearchDialog() {
        SearchDialog(
            context = activity,
            telegramManager = telegramManager,
            onChatSelected = { chat ->
                hosts.nav.openConversation(chat)
            },
            onMessageSelected = { chatId, messageId ->
                val chat =
                    telegramManager.chats.value.find { it.id == chatId }
                        ?: ChatModel(
                            id = chatId,
                            title = "Chat #$chatId",
                            lastMessage = "",
                            time = "",
                            unreadCount = 0,
                            chatType = ChatType.DIRECT,
                            avatarLetters = "TG",
                        )
                hosts.nav.openConversation(chat, targetMessageId = messageId)
            },
        ).show()
    }
}
