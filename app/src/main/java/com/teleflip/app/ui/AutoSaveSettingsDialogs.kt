// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.UiText
import com.teleflip.app.storage.AutoSaveGalleryPolicy
import com.teleflip.app.storage.AutoSaveScope
import com.teleflip.app.storage.AutoSaveScopeRule
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.storage.formatVideoLimitClause
import com.teleflip.app.telegram.TelegramManager

/**
 * Nested D-pad / keypad gallery auto-save configuration flow using [OptionsMenuDialog].
 *
 * Matches the approved Stitch Save to Downloads design:
 * - Top-level menu: sync status banner, Sync left softkey, 5 numbered rows
 *   (Private Chats, Groups, Channels, Exceptions with count pill, Reset to Defaults),
 *   and avatar/thumbnail exclusion hint.
 * - Scope editor: Photos toggle, Videos toggle, Max Video Size cap selector.
 * - Exceptions manager: Add Chat Exception, edit existing chat exceptions, Clear All Exceptions.
 */
class AutoSaveSettingsDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val requestPublicDownloadsPermission: () -> Unit,
) {
    fun showSaveToDownloadsDialog(onChanged: () -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (!telegramManager.isAutoSaveSynced()) {
            telegramManager.fetchAutoSaveSettings { ok ->
                if (ok) onChanged()
            }
        }
        val config = StorageManager.getAutoSaveGalleryConfig(activity)
        val exceptionCount = config.exceptions.size
        val options =
            listOf(
                MenuOption(
                    id = 1,
                    title = UiText.resource(R.string.menu_auto_save_private_chats),
                    subtitle = config.privateChats.formatSummary(),
                    trailingLabel = "›",
                ) {
                    showScopeDialog(AutoSaveScope.PRIVATE_CHATS, onChanged)
                },
                MenuOption(
                    id = 2,
                    title = UiText.resource(R.string.menu_auto_save_groups),
                    subtitle = config.groups.formatSummary(),
                    trailingLabel = "›",
                ) {
                    showScopeDialog(AutoSaveScope.GROUPS, onChanged)
                },
                MenuOption(
                    id = 3,
                    title = UiText.resource(R.string.menu_auto_save_channels),
                    subtitle = config.channels.formatSummary(),
                    trailingLabel = "›",
                ) {
                    showScopeDialog(AutoSaveScope.CHANNELS, onChanged)
                },
                MenuOption(
                    id = 4,
                    title = UiText.resource(R.string.menu_auto_save_exceptions),
                    subtitle = AutoSaveGalleryPolicy.formatExceptionsSubtitle(exceptionCount),
                    trailingLabel = if (exceptionCount > 0) exceptionCount.toString() else "",
                    trailingActive = exceptionCount > 0,
                ) {
                    showExceptionsDialog(onChanged)
                },
                MenuOption(
                    id = 5,
                    title = UiText.resource(R.string.menu_auto_save_reset_to_defaults),
                    subtitle = "Turn off all automatic saving",
                    requiresConfirmation = true,
                    confirmTitle = "Reset Save to Downloads?",
                    confirmMessage = "Turn off automatic saving for all scopes and clear all chat exceptions?",
                    confirmLabel = "Reset",
                ) {
                    val defaults =
                        StorageManager.updateAutoSaveGalleryConfig(activity) {
                            AutoSaveGalleryPolicy.defaultConfig()
                        }
                    telegramManager.pushAutoSaveConfig(defaults)
                    notify("Save to Downloads reset to defaults", false)
                    onChanged()
                    showSaveToDownloadsDialog(onChanged)
                },
            )
        lateinit var dialog: OptionsMenuDialog
        dialog =
            OptionsMenuDialog(
                context = activity,
                title = "Save to Downloads",
                options = options,
                leftLabel = "Sync",
                onLeft = {
                    // Slice 1014: dismiss before the async fetch, or
                    // the callback re-show stacks over this dialog.
                    dialog.dismiss()
                    telegramManager.fetchAutoSaveSettings { ok ->
                        val msg = if (ok) "Synced Save to Downloads with Telegram" else "Offline — changes saved locally"
                        notify(msg, !ok)
                        onChanged()
                        showSaveToDownloadsDialog(onChanged)
                    }
                },
            )
        dialog.subtitleBanner = syncStatusBanner()
        dialog.secondaryHint = "Avatars and thumbnails are never auto-saved."
        dialog.showSingleInstance("auto-save-downloads")
    }

    fun showScopeDialog(
        scope: AutoSaveScope,
        onChanged: () -> Unit,
    ) {
        val rule = StorageManager.getAutoSaveGalleryConfig(activity).ruleFor(scope)
        val options =
            listOf(
                MenuOption(
                    id = 1,
                    title = UiText.resource(R.string.menu_auto_save_photos),
                    subtitle = if (rule.autosavePhotos) "Save incoming photos to Downloads" else "Do not auto-save photos",
                    trailingLabel = if (rule.autosavePhotos) "ON" else "OFF",
                    trailingActive = rule.autosavePhotos,
                ) {
                    val nextRule = rule.copy(autosavePhotos = !rule.autosavePhotos)
                    saveScopeRule(scope, rule, nextRule, onChanged)
                    showScopeDialog(scope, onChanged)
                },
                MenuOption(
                    id = 2,
                    title = UiText.resource(R.string.menu_auto_save_videos),
                    subtitle =
                        if (rule.autosaveVideos) {
                            formatVideoLimitClause(rule.maxVideoFileSize)
                        } else {
                            "Do not auto-save videos"
                        },
                    trailingLabel = if (rule.autosaveVideos) "ON" else "OFF",
                    trailingActive = rule.autosaveVideos,
                ) {
                    val nextRule = rule.copy(autosaveVideos = !rule.autosaveVideos)
                    saveScopeRule(scope, rule, nextRule, onChanged)
                    showScopeDialog(scope, onChanged)
                },
                MenuOption(
                    id = 3,
                    title = UiText.resource(R.string.menu_auto_save_max_video_size),
                    subtitle =
                        if (rule.autosaveVideos) {
                            AutoSaveGalleryPolicy.formatVideoCap(rule.maxVideoFileSize)
                        } else {
                            "${AutoSaveGalleryPolicy.formatVideoCap(rule.maxVideoFileSize)} (when Videos is ON)"
                        },
                    trailingLabel = "›",
                ) {
                    showVideoCapDialog(
                        title = "${scope.label}: Max Video Size",
                        currentCapBytes = rule.maxVideoFileSize,
                        onSelect = { newCap ->
                            val nextRule = rule.copy(maxVideoFileSize = newCap)
                            saveScopeRule(scope, rule, nextRule, onChanged)
                            showScopeDialog(scope, onChanged)
                        },
                        onBack = { showScopeDialog(scope, onChanged) },
                    )
                },
            )
        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = scope.label,
                options = options,
                onCancel = { showSaveToDownloadsDialog(onChanged) },
            )
        dialog.subtitleBanner = rule.formatSummary()
        dialog.show()
    }

    private fun showExceptionsDialog(onChanged: () -> Unit) {
        val config = StorageManager.getAutoSaveGalleryConfig(activity)
        val options =
            buildList {
                add(
                    MenuOption(
                        id = 1,
                        title = UiText.resource(R.string.menu_auto_save_add_exception),
                        subtitle = "Override scope rules for a specific chat",
                        trailingLabel = "+",
                    ) {
                        showChatPickerDialog(onChanged)
                    },
                )
                config.exceptions.entries.forEachIndexed { idx, (chatId, rule) ->
                    val chatTitle = resolveChatTitle(chatId)
                    add(
                        MenuOption(
                            id = idx + 2,
                            title = UiText.resource(R.string.menu_auto_save_chat_item, chatTitle),
                            subtitle = rule.formatSummary(),
                            trailingLabel = "›",
                        ) {
                            showChatExceptionDialog(chatId, chatTitle, onChanged)
                        },
                    )
                }
                if (config.exceptions.isNotEmpty()) {
                    add(
                        MenuOption(
                            id = config.exceptions.size + 2,
                            title = UiText.resource(R.string.menu_auto_save_clear_exceptions),
                            isDestructive = true,
                            subtitle = "Remove all per-chat overrides",
                            requiresConfirmation = true,
                            confirmTitle = "Clear All Exceptions?",
                            confirmMessage = "Remove all ${config.exceptions.size} chat exceptions and revert them to scope defaults?",
                            confirmLabel = "Clear",
                        ) {
                            StorageManager.updateAutoSaveGalleryConfig(activity) { it.withoutAllExceptions() }
                            telegramManager.clearAutoSaveExceptions()
                            notify("Cleared all Save to Downloads exceptions", false)
                            onChanged()
                            showExceptionsDialog(onChanged)
                        },
                    )
                }
            }
        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = "Exceptions",
                options = options,
                onCancel = { showSaveToDownloadsDialog(onChanged) },
            )
        dialog.subtitleBanner = AutoSaveGalleryPolicy.formatExceptionsSubtitle(config.exceptions.size)
        dialog.show()
    }

    private fun showChatPickerDialog(onChanged: () -> Unit) {
        val config = StorageManager.getAutoSaveGalleryConfig(activity)
        val loadedChats = telegramManager.chats.value
        val candidates = loadedChats.filter { it.id !in config.exceptions }
        val options =
            if (candidates.isEmpty()) {
                listOf(
                    MenuOption(
                        id = 1,
                        title = UiText.resource(R.string.menu_auto_save_no_chats_available),
                        subtitle = "Open your chat list first, or edit an existing exception",
                        isInteractive = false,
                    ) {},
                )
            } else {
                candidates.mapIndexed { idx, chat ->
                    val scope = AutoSaveScope.fromChatType(chat.chatType)
                    MenuOption(
                        id = idx + 1,
                        title = UiText.resource(R.string.menu_auto_save_chat_item, chat.title),
                        subtitle = "${scope.label} • Default: ${config.ruleFor(scope).formatSummary()}",
                        trailingLabel = "›",
                    ) {
                        addOrEditChatException(chat, onChanged)
                    }
                }
            }
        OptionsMenuDialog(
            context = activity,
            title = "Select Chat for Exception",
            options = options,
            onCancel = { showExceptionsDialog(onChanged) },
        ).show()
    }

    private fun addOrEditChatException(
        chat: ChatModel,
        onChanged: () -> Unit,
    ) {
        val config = StorageManager.getAutoSaveGalleryConfig(activity)
        val existing = config.exceptions[chat.id]
        if (existing == null) {
            val baseRule = config.ruleFor(AutoSaveScope.fromChatType(chat.chatType))
            StorageManager.updateAutoSaveGalleryConfig(activity) { it.withException(chat.id, baseRule) }
            telegramManager.syncAutoSaveChatException(chat.id, baseRule)
            onChanged()
        }
        showChatExceptionDialog(chat.id, chat.title, onChanged)
    }

    private fun showChatExceptionDialog(
        chatId: Long,
        chatTitle: String,
        onChanged: () -> Unit,
    ) {
        val config = StorageManager.getAutoSaveGalleryConfig(activity)
        val rule = config.exceptions[chatId] ?: AutoSaveScopeRule()
        val options =
            listOf(
                MenuOption(
                    id = 1,
                    title = UiText.resource(R.string.menu_auto_save_photos),
                    subtitle = if (rule.autosavePhotos) "Save photos from this chat" else "Skip photos from this chat",
                    trailingLabel = if (rule.autosavePhotos) "ON" else "OFF",
                    trailingActive = rule.autosavePhotos,
                ) {
                    val nextRule = rule.copy(autosavePhotos = !rule.autosavePhotos)
                    saveChatException(chatId, rule, nextRule, onChanged)
                    showChatExceptionDialog(chatId, chatTitle, onChanged)
                },
                MenuOption(
                    id = 2,
                    title = UiText.resource(R.string.menu_auto_save_videos),
                    subtitle =
                        if (rule.autosaveVideos) {
                            formatVideoLimitClause(rule.maxVideoFileSize)
                        } else {
                            "Skip videos from this chat"
                        },
                    trailingLabel = if (rule.autosaveVideos) "ON" else "OFF",
                    trailingActive = rule.autosaveVideos,
                ) {
                    val nextRule = rule.copy(autosaveVideos = !rule.autosaveVideos)
                    saveChatException(chatId, rule, nextRule, onChanged)
                    showChatExceptionDialog(chatId, chatTitle, onChanged)
                },
                MenuOption(
                    id = 3,
                    title = UiText.resource(R.string.menu_auto_save_max_video_size),
                    subtitle = AutoSaveGalleryPolicy.formatVideoCap(rule.maxVideoFileSize),
                    trailingLabel = "›",
                ) {
                    showVideoCapDialog(
                        title = "$chatTitle: Max Video Size",
                        currentCapBytes = rule.maxVideoFileSize,
                        onSelect = { newCap ->
                            val nextRule = rule.copy(maxVideoFileSize = newCap)
                            saveChatException(chatId, rule, nextRule, onChanged)
                            showChatExceptionDialog(chatId, chatTitle, onChanged)
                        },
                        onBack = { showChatExceptionDialog(chatId, chatTitle, onChanged) },
                    )
                },
                MenuOption(
                    id = 4,
                    title = UiText.resource(R.string.menu_auto_save_remove_exception),
                    isDestructive = true,
                    subtitle = "Use default scope rule for this chat",
                ) {
                    StorageManager.updateAutoSaveGalleryConfig(activity) { it.withoutException(chatId) }
                    telegramManager.syncAutoSaveChatException(chatId, null)
                    notify("Removed exception for $chatTitle", false)
                    onChanged()
                    showExceptionsDialog(onChanged)
                },
            )
        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = chatTitle,
                options = options,
                onCancel = { showExceptionsDialog(onChanged) },
            )
        dialog.subtitleBanner = rule.formatSummary()
        dialog.show()
    }

    private fun showVideoCapDialog(
        title: String,
        currentCapBytes: Long,
        onSelect: (Long) -> Unit,
        onBack: () -> Unit,
    ) {
        val clamped = AutoSaveGalleryPolicy.clampVideoFileSize(currentCapBytes)
        val options =
            AutoSaveGalleryPolicy.VIDEO_CAP_OPTIONS.mapIndexed { idx, cap ->
                val selected = clamped == cap.maxBytes
                val check = if (selected) "✓ " else ""
                MenuOption(
                    id = idx + 1,
                    title = UiText.resource(R.string.menu_auto_save_cap_option, check, cap.label),
                    trailingLabel = if (selected) "ACTIVE" else "",
                    trailingActive = selected,
                ) {
                    onSelect(cap.maxBytes)
                }
            }
        OptionsMenuDialog(
            context = activity,
            title = title,
            options = options,
            onCancel = onBack,
        ).show()
    }

    private fun saveScopeRule(
        scope: AutoSaveScope,
        previous: AutoSaveScopeRule,
        updated: AutoSaveScopeRule,
        onChanged: () -> Unit,
    ) {
        StorageManager.updateAutoSaveGalleryConfig(activity) { it.withScopeRule(scope, updated) }
        telegramManager.syncAutoSaveScope(scope, updated)
        if (turnedAnyRuleOn(previous, updated)) {
            requestPublicDownloadsPermission()
        }
        onChanged()
    }

    private fun saveChatException(
        chatId: Long,
        previous: AutoSaveScopeRule,
        updated: AutoSaveScopeRule,
        onChanged: () -> Unit,
    ) {
        StorageManager.updateAutoSaveGalleryConfig(activity) { it.withException(chatId, updated) }
        telegramManager.syncAutoSaveChatException(chatId, updated)
        if (turnedAnyRuleOn(previous, updated)) {
            requestPublicDownloadsPermission()
        }
        onChanged()
    }

    private fun turnedAnyRuleOn(
        previous: AutoSaveScopeRule,
        updated: AutoSaveScopeRule,
    ): Boolean = (!previous.autosavePhotos && updated.autosavePhotos) || (!previous.autosaveVideos && updated.autosaveVideos)

    private fun syncStatusBanner(): String =
        when {
            telegramManager.isAutoSaveSynced() -> "● Synced with Telegram"
            StorageManager.hasPendingAutoSaveSync(activity) -> "○ Pending sync (Offline)"
            else -> "○ Local only"
        }

    private fun resolveChatTitle(chatId: Long): String =
        telegramManager.cachedChat(chatId)?.title?.takeIf { it.isNotBlank() }
            ?: telegramManager.chats.value.firstOrNull { it.id == chatId }?.title?.takeIf { it.isNotBlank() }
            ?: "Chat $chatId"
}
