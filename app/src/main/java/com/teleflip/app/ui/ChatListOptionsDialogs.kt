package com.teleflip.app.ui

import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.export.ExportFormat
import com.teleflip.app.model.AccountListLabels
import com.teleflip.app.model.ChatListTarget
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.storage.AccountSlots
import com.teleflip.app.telegram.TelegramManager

/** Navigation host seams for [ChatListOptionsDialogs]. */
@Suppress("ComplexInterface")
interface ChatListNavHost {
    fun focusedOrTopChat(): ChatModel?

    fun openConversation(
        chat: ChatModel,
        targetMessageId: Long? = null,
    )

    fun showAccounts() {}

    fun showSettings()

    fun showChatFoldersManager(openerView: View?)

    fun folderOpenerView(): View?

    fun openBrowser()

    fun showImageBrowser()

    fun showMcpTest()

    fun showLogoutConfirmation()
}

/** Per-chat action host seams for [ChatListOptionsDialogs]. */
interface ChatListChatHost {
    fun archiveOrUnarchive(chat: ChatModel)

    fun showDeleteChat(chat: ChatModel)

    fun activeChatListTarget(): ChatListTarget

    fun isAllFoldersAggregateTab(): Boolean = false

    fun unreadChatsInActiveTab(): List<ChatModel> = emptyList()

    fun activeTabName(): String = "All"
}

/** The two host seams, grouped (detekt interface thresholds). */
class ChatListOptionsHosts(
    val nav: ChatListNavHost,
    val chat: ChatListChatHost,
    val showCalls: (Boolean) -> Unit = {},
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
                            notify(err ?: "Could not open chat", true)
                        }
                    }
                }
            },
            onOpenSavedMessages = {
                telegramManager.openSavedMessages { savedChat, error ->
                    if (savedChat != null) hosts.nav.openConversation(savedChat) else notify(error ?: "Could not open Saved Messages", true)
                }
            },
            onCreateGroup = { title ->
                requireNonBlankNewChatInput(title, "Please enter a group title") { trimmed ->
                    telegramManager.createGroupOrChannel(trimmed, isChannel = false) { groupChat, err ->
                        if (groupChat != null) {
                            notify("Created group: ${groupChat.title}", false)
                            hosts.nav.openConversation(groupChat)
                        } else {
                            notify(err ?: "Could not create group", true)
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
                            notify(err ?: "Could not create channel", true)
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
                            notify(err ?: "Could not start Secret Chat", true)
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

        val unreadChats = hosts.chat.unreadChatsInActiveTab()
        if (unreadChats.isNotEmpty()) {
            val tabName = hosts.chat.activeTabName()
            options.add(
                MenuOption(options.size + 1, "✓✓ Mark all read (${unreadChats.size})") {
                    showMarkAllReadConfirmation(tabName, unreadChats)
                },
            )
        }

        addGeneralChatListOptions(options)
        if (focusedChat != null) {
            addFocusedChatOptions(options, focusedChat)
        }

        options.add(MenuOption(options.size + 1, "Open Telegram link / Join chat") { holders.featureMenus.invite() })
        if (focusedChat != null) {
            val unreadLabel = if (focusedChat.isMarkedUnread) "Clear unread mark" else "Mark as unread"
            options.add(MenuOption(options.size + 1, unreadLabel) { holders.featureMenus.unread(focusedChat) })
        }
        options.add(
            MenuOption(options.size + 1, "🔄 Refresh Chats") {
                telegramManager.loadChats()
                notify("Refreshing chats...", false)
            },
        )
        options.add(
            MenuOption(options.size + 1, "🔄 Reconnect") {
                telegramManager.retryConnection()
                notify("Reconnecting...", false)
            },
        )
        options.add(
            MenuOption(options.size + 1, "🌐 Proxy Settings") {
                ProxySettingsDialog(
                    context = activity,
                    telegramManager = telegramManager,
                    timeoutMs = telegramManager.keypadTimeoutMs,
                ).show()
            },
        )
        options.add(
            MenuOption(options.size + 1, "🩺 Diagnostics & Error Log") {
                DiagnosticsDialog(activity).show()
            },
        )
        options.add(
            MenuOption(options.size + 1, "🚪 Log Out") {
                hosts.nav.showLogoutConfirmation()
            },
        )
        OptionsMenuDialog(activity, "Chat Options", options).show()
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

    private fun addGeneralChatListOptions(options: MutableList<MenuOption>) {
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
            MenuOption(options.size + 1, "⚙️ Settings (shortcut: 0)") {
                hosts.nav.showSettings()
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
        options.add(
            MenuOption(options.size + 1, "📁 Chat Folders") {
                val openerView = hosts.nav.folderOpenerView()
                hosts.nav.showChatFoldersManager(openerView)
            },
        )
        options.add(
            MenuOption(options.size + 1, "🌐 Browser") {
                hosts.nav.openBrowser()
            },
        )
        options.add(
            MenuOption(options.size + 1, "🖼 Pictures") {
                hosts.nav.showImageBrowser()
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
            MenuOption(options.size + 1, "🎤 MCP Speech Test") {
                hosts.nav.showMcpTest()
            },
        )
        options.add(
            MenuOption(options.size + 1, "🔍 Search (Chats, Contacts, Messages)") {
                showSearchDialog()
            },
        )
        options.add(
            MenuOption(options.size + 1, "➕ New Chat / Group / Channel") {
                showNewChatDialog()
            },
        )
        options.add(
            MenuOption(options.size + 1, "⭐ Saved Messages") {
                telegramManager.openSavedMessages { savedChat, error ->
                    if (savedChat != null) hosts.nav.openConversation(savedChat) else notify(error ?: "Could not open Saved Messages", true)
                }
            },
        )
        options.add(
            MenuOption(options.size + 1, "💎 Premium, Stars & Gifts") {
                holders.reportStatsDialogs.showPremiumStarsMenu()
            },
        )
        options.add(
            MenuOption(options.size + 1, "👥 Telegram Contacts") {
                holders.contactsProfileDialogs.showContactsMenu()
            },
        )
    }

    private fun addFocusedChatOptions(
        options: MutableList<MenuOption>,
        focusedChat: ChatModel,
    ) {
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
                MenuOption(options.size + 1, "📌 Reorder pinned chats") {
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
        val archiveLabel = if (focusedChat.isArchived) "📤 Unarchive ${focusedChat.title}" else "📦 Archive ${focusedChat.title}"
        options.add(
            MenuOption(options.size + 1, archiveLabel) {
                hosts.chat.archiveOrUnarchive(focusedChat)
            },
        )
        options.add(
            MenuOption(options.size + 1, ChatDeletionPolicy.deleteMenuLabel(focusedChat)) {
                hosts.chat.showDeleteChat(focusedChat)
            },
        )
        options.add(
            MenuOption(options.size + 1, "📁 Assign ${focusedChat.title} to Folder...") {
                holders.chatFolderAppearanceDialogs.showAssignChatFolderMenu(focusedChat)
            },
        )
        if (focusedChat.unreadCount > 0) {
            options.add(
                MenuOption(options.size + 1, "✓✓ Mark ${focusedChat.title} Read") {
                    telegramManager.markChatAsRead(focusedChat.id)
                    notify("Marked ${focusedChat.title} as read", false)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, "🖼 Chat Wallpaper...") {
                holders.chatFolderAppearanceDialogs.showWallpaperPicker(focusedChat)
            },
        )
        options.add(
            MenuOption(options.size + 1, "💬 Chat Theme...") {
                holders.chatFolderAppearanceDialogs.showChatThemePicker(focusedChat)
            },
        )
        options.add(
            MenuOption(options.size + 1, "📥 Export Chat History") {
                showChatExportFormatDialog(focusedChat.id, focusedChat.title)
            },
        )
    }

    fun showChatExportFormatDialog(
        chatId: Long,
        chatTitle: String,
    ) {
        commitInputEngines()
        val options =
            listOf(
                MenuOption(1, "📄 JSON Format (.json)") {
                    startChatExport(chatId, chatTitle, ExportFormat.JSON)
                },
                MenuOption(2, "🌐 HTML Format (.html)") {
                    startChatExport(chatId, chatTitle, ExportFormat.HTML)
                },
                MenuOption(3, "📦 Both Formats (JSON & HTML)") {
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
                        notify(err.message ?: "Chat export failed", true)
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
