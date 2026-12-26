package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.UserErrorFormatter
import com.teleflip.app.telegram.NotificationExceptionChat
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.TdApi

private enum class NotificationScopeEntry(
    val label: String,
    val toTdScope: () -> TdApi.NotificationSettingsScope,
) {
    PRIVATE("Private Chats", { TdApi.NotificationSettingsScopePrivateChats() }),
    GROUP("Groups", { TdApi.NotificationSettingsScopeGroupChats() }),
    CHANNEL("Channels", { TdApi.NotificationSettingsScopeChannelChats() }),
}

/**
 * Chat mute + blocked-users dialogs.
 *
 * CODE-01 slice 2 (standards gap list §5): the second extraction out
 * of `MainActivity` — the chat notification mute dialog and the
 * blocked-users management dialogs, moved verbatim. `MainActivity`
 * keeps the input-engine commit and the current-screen check behind
 * the [commitInputEngines] / [isSettingsScreen] lambdas, and the
 * toast calls go through [notify]. Behaviour unchanged: the same
 * dialogs, the same `TelegramManager` calls, the same toasts; after a
 * successful block the blocked-users list re-opens only from the
 * Settings screen, as before.
 */
class ChatMuteBlockedUsersDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val isSettingsScreen: () -> Boolean,
) {
    fun showNotificationScopesMenu() {
        commitInputEngines()
        if (activity.isFinishing || activity.isDestroyed) return
        val options =
            NotificationScopeEntry.values().mapIndexed { index, entry ->
                val tdScope = entry.toTdScope()
                val muteLabel = if (telegramManager.isScopeMuted(tdScope)) "Muted" else "Unmuted"
                val previewLabel = if (telegramManager.isScopeShowPreview(tdScope)) "ON" else "OFF"
                MenuOption(index + 1, "${entry.label} ($muteLabel, Previews: $previewLabel)") {
                    showScopeDetailMenu(entry)
                }
            } +
                MenuOption(
                    id = NotificationScopeEntry.values().size + 1,
                    title = "Reset All Notifications",
                    isDestructive = true,
                ) {
                    confirmResetAllNotifications()
                }
        OptionsMenuDialog(activity, "Notifications & Sounds", options).show()
    }

    private fun confirmResetAllNotifications() {
        if (activity.isFinishing || activity.isDestroyed) return
        PromptDialog(
            activity,
            PromptSpec(
                title = "Reset All Notifications",
                message = "Reset all custom notification settings for all chats and scopes to their defaults?",
                positive =
                    PromptAction("Reset") {
                        telegramManager.resetAllNotificationSettings { success, err ->
                            if (activity.isFinishing || activity.isDestroyed) return@resetAllNotificationSettings
                            if (success) {
                                notify("Notification settings reset to defaults", false)
                            } else {
                                notify(
                                    UserErrorFormatter.formatCallbackError(err, "Failed to reset notification settings"),
                                    true,
                                )
                            }
                            showNotificationScopesMenu()
                        }
                    },
                negative = PromptAction("Cancel") { showNotificationScopesMenu() },
                destructive = true,
                onCancel = { showNotificationScopesMenu() },
            ),
        ).show()
    }

    private fun buildScopeDetailOptions(entry: NotificationScopeEntry): List<MenuOption> {
        val tdScope = entry.toTdScope()
        val muted = telegramManager.isScopeMuted(tdScope)
        val showPreview = telegramManager.isScopeShowPreview(tdScope)
        return listOf(
            MenuOption(1, "Mute: ${if (muted) "ON" else "OFF"}") {
                toggleScopeSetting(entry, newMuted = !muted, newShowPreview = showPreview)
            },
            MenuOption(2, "Message Previews: ${if (showPreview) "ON" else "OFF"}") {
                toggleScopeSetting(entry, newMuted = muted, newShowPreview = !showPreview)
            },
            MenuOption(3, "Exceptions") {
                showScopeExceptionsMenu(entry)
            },
        )
    }

    private fun showScopeExceptionsMenu(entry: NotificationScopeEntry) {
        AsyncOptionsMenu.show(
            activity = activity,
            config =
                AsyncMenuConfig(
                    title = "Exceptions: ${entry.label}",
                    loadingLabel = "⏳ Loading exceptions...",
                    loadingSubtitle = "Fetching notification exceptions...",
                    onCancel = { showScopeDetailMenu(entry) },
                ),
        ) { complete ->
            telegramManager.getChatNotificationSettingsExceptions(entry.toTdScope()) { exceptions, err ->
                val result =
                    when {
                        err != null ->
                            AsyncMenuResult.Error(
                                UserErrorFormatter.formatCallbackError(
                                    err,
                                    "Failed to load notification exceptions",
                                ),
                            )
                        exceptions.isEmpty() ->
                            AsyncMenuResult.Empty(
                                message = "✓ No notification exceptions for ${entry.label}",
                                title = "Exceptions: ${entry.label} (0)",
                            )
                        else -> {
                            val options =
                                exceptions.mapIndexed { index, exception ->
                                    val status = formatExceptionStatus(exception)
                                    MenuOption(index + 1, "${exception.title} ($status)") {
                                        showChatMuteDialog(
                                            chatId = exception.chatId,
                                            isCurrentlyMuted = exception.isMuted,
                                            chatTitle = exception.title,
                                        ) {
                                            if (!activity.isFinishing && !activity.isDestroyed) {
                                                showScopeExceptionsMenu(entry)
                                            }
                                        }
                                    }
                                }
                            AsyncMenuResult.Loaded(options, title = "Exceptions: ${entry.label} (${exceptions.size})")
                        }
                    }
                complete(result)
            }
        }
    }

    private fun formatExceptionStatus(exception: NotificationExceptionChat): String =
        when {
            exception.isMuted -> "Muted"
            exception.isSoundMuted -> "Sound Off"
            exception.hasCustomSound -> "Custom Tone"
            else -> "Unmuted"
        }

    private fun showScopeDetailMenu(entry: NotificationScopeEntry): OptionsMenuDialog? {
        if (activity.isFinishing || activity.isDestroyed) return null
        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = "Notifications: ${entry.label}",
                options = buildScopeDetailOptions(entry),
                onCancel = { showNotificationScopesMenu() },
            )
        dialog.show()
        return dialog
    }

    private fun toggleScopeSetting(
        entry: NotificationScopeEntry,
        newMuted: Boolean,
        newShowPreview: Boolean,
    ) {
        val tdScope = entry.toTdScope()
        val muteFor = if (newMuted) TelegramManager.DEFAULT_MUTE_DURATION_SECONDS else 0
        var activeDialog: OptionsMenuDialog? = null
        telegramManager.setScopeNotificationSettings(
            scope = tdScope,
            muteFor = muteFor,
            showPreview = newShowPreview,
        ) { success, err ->
            if (!success) {
                notify(UserErrorFormatter.formatCallbackError(err, "Failed to update notification settings"), true)
                val currentDialog = activeDialog
                if (currentDialog != null && currentDialog.isShowing) {
                    currentDialog.updateOptions(buildScopeDetailOptions(entry))
                }
            }
        }
        activeDialog = showScopeDetailMenu(entry)
    }

    fun showChatMuteDialog(
        chatId: Long,
        isCurrentlyMuted: Boolean,
        chatTitle: String,
        onMuteStateChanged: ((Boolean) -> Unit)? = null,
    ) {
        commitInputEngines()
        ChatNotificationSettingsDialog(
            context = activity,
            telegramManager = telegramManager,
            chatId = chatId,
            chatTitle = chatTitle,
            timeoutMs = telegramManager.keypadTimeoutMs,
            onSettingsChanged = { isMuted ->
                onMuteStateChanged?.invoke(isMuted)
            },
        ).show()
    }

    fun showBlockedUsersDialog() {
        commitInputEngines()
        AsyncOptionsMenu.show(
            activity = activity,
            config =
                AsyncMenuConfig(
                    title = "🚫 Blocked Users",
                    loadingLabel = "⏳ Loading blocked users...",
                    loadingSubtitle = "Fetching blocked users from Telegram...",
                ),
        ) { complete ->
            telegramManager.loadBlockedUsers { blockedList ->
                val options = mutableListOf<MenuOption>()
                options.add(
                    MenuOption(1, "🚫 Block User from Contacts...") {
                        showBlockUserSelectionDialog()
                    },
                )
                if (blockedList.isEmpty()) {
                    options.add(AsyncOptionsMenuController.nonInteractiveRow(2, "✓ No blocked users"))
                } else {
                    blockedList.forEachIndexed { index, contact ->
                        val name = "${contact.firstName} ${contact.lastName}".trim().ifBlank { "User ${contact.userId}" }
                        val handle = if (contact.username.isNotBlank()) " (@${contact.username})" else ""
                        options.add(
                            MenuOption(index + 2, "❌ Unblock $name$handle") {
                                confirmUnblockUser(contact.userId, name)
                            },
                        )
                    }
                }
                complete(AsyncMenuResult.Loaded(options, title = "🚫 Blocked Users (${blockedList.size})"))
            }
        }
    }

    private fun confirmUnblockUser(
        userId: Long,
        name: String,
    ) {
        PromptDialog(
            activity,
            PromptSpec(
                title = "Unblock User",
                message = "Are you sure you want to unblock $name?",
                positive =
                    PromptAction("Unblock") {
                        telegramManager.unblockUser(userId) { success, err ->
                            if (success) {
                                notify("Unblocked $name", false)
                                showBlockedUsersDialog()
                            } else {
                                notify(UserErrorFormatter.formatCallbackError(err, "Failed to unblock"), true)
                            }
                        }
                    },
                negative = PromptAction("Cancel"),
            ),
        ).show()
    }

    private fun showBlockUserSelectionDialog() {
        commitInputEngines()
        AsyncOptionsMenu.show(
            activity = activity,
            config =
                AsyncMenuConfig(
                    title = "Select Contact to Block",
                    loadingLabel = "⏳ Loading contacts...",
                    loadingSubtitle = "Fetching contacts from Telegram...",
                ),
        ) { complete ->
            telegramManager.loadContacts { contacts ->
                if (contacts.isEmpty()) {
                    complete(AsyncMenuResult.Empty("✓ No contacts found to block"))
                    return@loadContacts
                }
                val options =
                    contacts.mapIndexed { idx, contact ->
                        val name = "${contact.firstName} ${contact.lastName}".trim().ifBlank { contact.phoneNumber }
                        MenuOption(idx + 1, "🚫 Block $name") {
                            confirmBlockUser(contact.userId, name)
                        }
                    }
                complete(AsyncMenuResult.Loaded(options))
            }
        }
    }

    fun confirmBlockUser(
        userId: Long,
        name: String,
    ) {
        PromptDialog(
            activity,
            PromptSpec(
                title = "Block User",
                message = "Are you sure you want to block $name? They will not be able to send you messages or call you.",
                positive =
                    PromptAction("Block") {
                        telegramManager.blockUser(userId) { success, err ->
                            if (success) {
                                notify("Blocked $name", false)
                                if (isSettingsScreen()) {
                                    showBlockedUsersDialog()
                                }
                            } else {
                                notify(UserErrorFormatter.formatCallbackError(err, "Failed to block"), true)
                            }
                        }
                    },
                negative = PromptAction("Cancel"),
                destructive = true,
            ),
        ).show()
    }
}
