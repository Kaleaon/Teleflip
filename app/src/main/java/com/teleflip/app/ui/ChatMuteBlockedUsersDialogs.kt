package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ContactModel
import com.teleflip.app.model.UiText
import com.teleflip.app.model.UserErrorFormatter
import com.teleflip.app.notifications.NotificationToneCatalog
import com.teleflip.app.telegram.BadgeCounterPrefs
import com.teleflip.app.telegram.InAppNotificationPrefs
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
        val scopeOptions =
            NotificationScopeEntry.values().mapIndexed { index, entry ->
                val tdScope = entry.toTdScope()
                val muteLabel = if (telegramManager.isScopeMuted(tdScope)) "Muted" else "Unmuted"
                val previewLabel = if (telegramManager.isScopeShowPreview(tdScope)) "ON" else "OFF"
                MenuOption(index + 1, UiText.resource(R.string.menu_chat_mute_blocked_users_dialogs_previews, entry.label, muteLabel, previewLabel)) {
                    showScopeDetailMenu(entry)
                }
            }
        val badgePrefs = telegramManager.getBadgeCounterPrefs() ?: BadgeCounterPrefs()
        val inAppPrefs = telegramManager.getInAppNotificationPrefs() ?: InAppNotificationPrefs()
        val baseId = NotificationScopeEntry.values().size
        val options =
            scopeOptions +
                listOf(
                    MenuOption(
                        id = baseId + 1,
                        title =
                            UiText.resource(
                                R.string.menu_chat_mute_blocked_users_dialogs_badge_counter,
                                if (badgePrefs.showBadge) "ON" else "OFF",
                            ),
                    ) {
                        showBadgeCounterMenu()
                    },
                    MenuOption(
                        id = baseId + 2,
                        title =
                            UiText.resource(
                                R.string.menu_chat_mute_blocked_users_dialogs_in_app_notifications,
                                if (inAppPrefs.soundsEnabled) "ON" else "OFF",
                                if (inAppPrefs.vibrateEnabled) "ON" else "OFF",
                            ),
                    ) {
                        showInAppNotificationsMenu()
                    },
                    MenuOption(
                        id = baseId + 3,
                        title = UiText.resource(R.string.menu_chat_mute_blocked_users_dialogs_reset_all_notifications),
                        isDestructive = true,
                    ) {
                        confirmResetAllNotifications()
                    },
                )
        OptionsMenuDialog(activity, "Notifications & Sounds", options).showSingleInstance("notifications-sounds")
    }

    private fun buildBadgeCounterOptions(): List<MenuOption> {
        val prefs = telegramManager.getBadgeCounterPrefs() ?: BadgeCounterPrefs()
        return listOf(
            MenuOption(
                1,
                UiText.resource(R.string.menu_chat_mute_blocked_users_dialogs_show_badge, if (prefs.showBadge) "ON" else "OFF"),
            ) {
                telegramManager.setBadgeCounterPrefs(prefs.copy(showBadge = !prefs.showBadge))
                showBadgeCounterMenu()
            },
            MenuOption(
                2,
                UiText.resource(
                    R.string.menu_chat_mute_blocked_users_dialogs_include_muted_chats,
                    if (prefs.includeMutedChats) "ON" else "OFF",
                ),
            ) {
                telegramManager.setBadgeCounterPrefs(prefs.copy(includeMutedChats = !prefs.includeMutedChats))
                showBadgeCounterMenu()
            },
            MenuOption(
                3,
                UiText.resource(
                    R.string.menu_chat_mute_blocked_users_dialogs_count_unread_messages,
                    if (prefs.countUnreadMessages) "ON" else "OFF",
                ),
            ) {
                telegramManager.setBadgeCounterPrefs(prefs.copy(countUnreadMessages = !prefs.countUnreadMessages))
                showBadgeCounterMenu()
            },
        )
    }

    private fun showBadgeCounterMenu() {
        if (activity.isFinishing || activity.isDestroyed) return
        OptionsMenuDialog(
            context = activity,
            title = "Badge Counter",
            options = buildBadgeCounterOptions(),
            onCancel = { showNotificationScopesMenu() },
        ).show()
    }

    private fun buildInAppNotificationOptions(): List<MenuOption> {
        val prefs = telegramManager.getInAppNotificationPrefs() ?: InAppNotificationPrefs()
        return listOf(
            MenuOption(
                1,
                UiText.resource(R.string.menu_chat_mute_blocked_users_dialogs_in_app_sounds, if (prefs.soundsEnabled) "ON" else "OFF"),
            ) {
                telegramManager.setInAppNotificationPrefs(prefs.copy(soundsEnabled = !prefs.soundsEnabled))
                showInAppNotificationsMenu()
            },
            MenuOption(
                2,
                UiText.resource(R.string.menu_chat_mute_blocked_users_dialogs_in_app_vibrate, if (prefs.vibrateEnabled) "ON" else "OFF"),
            ) {
                telegramManager.setInAppNotificationPrefs(prefs.copy(vibrateEnabled = !prefs.vibrateEnabled))
                showInAppNotificationsMenu()
            },
            MenuOption(
                3,
                UiText.resource(R.string.menu_chat_mute_blocked_users_dialogs_in_app_preview, if (prefs.previewEnabled) "ON" else "OFF"),
            ) {
                telegramManager.setInAppNotificationPrefs(prefs.copy(previewEnabled = !prefs.previewEnabled))
                showInAppNotificationsMenu()
            },
        )
    }

    private fun showInAppNotificationsMenu() {
        if (activity.isFinishing || activity.isDestroyed) return
        OptionsMenuDialog(
            context = activity,
            title = "In-App Notifications",
            options = buildInAppNotificationOptions(),
            onCancel = { showNotificationScopesMenu() },
        ).show()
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
        val soundMuted = telegramManager.isScopeSoundMuted(tdScope)
        val soundUri = telegramManager.getScopeSoundUri(tdScope)
        val soundLabel = NotificationToneCatalog.resolveToneLabel(activity, soundUri, soundMuted)
        val vibrateEnabled = telegramManager.isScopeVibrateEnabled(tdScope)
        val showPreview = telegramManager.isScopeShowPreview(tdScope)
        val mentionsEnabled = !telegramManager.isScopeDisableMentions(tdScope)
        val pinnedEnabled = !telegramManager.isScopeDisablePinnedMessages(tdScope)
        return listOf(
            MenuOption(1, UiText.resource(R.string.menu_chat_mute_blocked_users_dialogs_mute, if (muted) "ON" else "OFF")) {
                toggleScopeSetting(entry, newMuted = !muted, newShowPreview = showPreview)
            },
            MenuOption(2, UiText.resource(R.string.menu_chat_mute_blocked_users_dialogs_sound, soundLabel)) {
                showScopeTonePicker(entry, soundUri, soundMuted, muted, showPreview)
            },
            MenuOption(3, UiText.resource(R.string.menu_chat_mute_blocked_users_dialogs_vibration, if (vibrateEnabled) "ON" else "OFF")) {
                telegramManager.setScopeVibrateEnabled(tdScope, !vibrateEnabled)
                showScopeDetailMenu(entry)
            },
            MenuOption(4, UiText.resource(R.string.menu_chat_mute_blocked_users_dialogs_message_previews, if (showPreview) "ON" else "OFF")) {
                toggleScopeSetting(entry, newMuted = muted, newShowPreview = !showPreview)
            },
            MenuOption(5, UiText.resource(R.string.menu_chat_mute_blocked_users_dialogs_mentions, if (mentionsEnabled) "ON" else "OFF")) {
                toggleScopeSetting(
                    entry = entry,
                    newMuted = muted,
                    newShowPreview = showPreview,
                    newDisableMentions = mentionsEnabled,
                )
            },
            MenuOption(6, UiText.resource(R.string.menu_chat_mute_blocked_users_dialogs_pinned_messages, if (pinnedEnabled) "ON" else "OFF")) {
                toggleScopeSetting(
                    entry = entry,
                    newMuted = muted,
                    newShowPreview = showPreview,
                    newDisablePinned = pinnedEnabled,
                )
            },
            MenuOption(7, UiText.resource(R.string.menu_chat_mute_blocked_users_dialogs_exceptions)) {
                showScopeExceptionsMenu(entry)
            },
        )
    }

    private fun showScopeTonePicker(
        entry: NotificationScopeEntry,
        currentSoundUri: String?,
        isCurrentlySilent: Boolean,
        muted: Boolean,
        showPreview: Boolean,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val tdScope = entry.toTdScope()
        NotificationTonePickerDialog(
            context = activity,
            title = "🔔 Sound: ${entry.label}",
            currentSoundUri = currentSoundUri,
            isCurrentlySilent = isCurrentlySilent,
            onToneSelected = { option ->
                telegramManager.setScopeSoundUri(tdScope, if (option.isSilent) null else option.uri)
                toggleScopeSetting(
                    entry = entry,
                    newMuted = muted,
                    newShowPreview = showPreview,
                    newSoundMuted = option.isSilent,
                )
            },
            onCancel = { showScopeDetailMenu(entry) },
        ).show()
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
                                    MenuOption(
                                        index + 1,
                                        UiText.resource(
                                            R.string.menu_chat_mute_blocked_users_dialogs_option,
                                            exception.title,
                                            status,
                                        ),
                                    ) {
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
        newDisablePinned: Boolean? = null,
        newDisableMentions: Boolean? = null,
        newSoundMuted: Boolean? = null,
    ) {
        val tdScope = entry.toTdScope()
        val muteFor = if (newMuted) TelegramManager.DEFAULT_MUTE_DURATION_SECONDS else 0
        var activeDialog: OptionsMenuDialog? = null
        telegramManager.setScopeNotificationSettings(
            scope = tdScope,
            muteFor = muteFor,
            showPreview = newShowPreview,
            disablePinnedMessageNotifications = newDisablePinned,
            disableMentionNotifications = newDisableMentions,
            isSoundMuted = newSoundMuted,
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
        showOutcomeMenuDialog(
            activity = activity,
            baseTitle = "🚫 Blocked Users",
            loadingLabel = "⏳ Loading blocked users...",
            staleNoun = "blocked users",
            load = { onResult -> telegramManager.loadBlockedUsersOutcome(onResult) },
            successTitle = { blockedList -> "🚫 Blocked Users (${blockedList.size})" },
            buildItems = { blockedList, startId -> buildBlockedUsersOptions(blockedList, startId) },
        )
    }

    private fun buildBlockedUsersOptions(
        blockedList: List<ContactModel>,
        startId: Int = 1,
    ): List<MenuOption> {
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(startId, UiText.resource(R.string.menu_chat_mute_blocked_users_dialogs_block_user_from_contacts)) {
                showBlockUserSelectionDialog()
            },
        )
        if (blockedList.isEmpty()) {
            options.add(AsyncOptionsMenuController.nonInteractiveRow(startId + 1, "✓ No blocked users"))
        } else {
            blockedList.forEachIndexed { index, contact ->
                val name = "${contact.firstName} ${contact.lastName}".trim().ifBlank { "User ${contact.userId}" }
                val handle = if (contact.username.isNotBlank()) " (@${contact.username})" else ""
                options.add(
                    MenuOption(
                        startId + 1 + index,
                        UiText.resource(R.string.menu_chat_mute_blocked_users_dialogs_unblock, name, handle),
                    ) {
                        confirmUnblockUser(contact.userId, name)
                    },
                )
            }
        }
        return options
    }

    fun confirmUnblockUser(
        userId: Long,
        name: String,
        onCompleted: (() -> Unit)? = null,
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
                                if (isSettingsScreen()) {
                                    showBlockedUsersDialog()
                                }
                                onCompleted?.invoke()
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
                        MenuOption(idx + 1, UiText.resource(R.string.menu_chat_mute_blocked_users_dialogs_block, name)) {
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
        onCompleted: (() -> Unit)? = null,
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
                                onCompleted?.invoke()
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
