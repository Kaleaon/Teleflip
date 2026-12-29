package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.browser.KeypadInputType
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.DirectMessagesLabels
import com.teleflip.app.model.GroupSettingsLabels
import com.teleflip.app.model.GroupSettingsPolicy
import com.teleflip.app.model.PaidMessageSettingsPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.model.UserErrorFormatter
import com.teleflip.app.telegram.TelegramManager

/**
 * Keypad-first Group / Channel Settings submenu and pickers,
 * kept separate from [GroupAdminDialogs] to stay well within
 * class-size budgets while reusing [OptionsMenuDialog] and
 * [KeypadTextDialog].
 */
class GroupSettingsDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
) {
    fun showGroupSettingsMenu(
        chat: ChatModel,
        onBack: (() -> Unit)? = null,
    ) {
        commitInputEngines()
        reloadSettingsMenu(chat, onBack)
    }

    fun showDirectMessagesSettings(
        chat: ChatModel,
        onBack: (() -> Unit)? = null,
    ) {
        commitInputEngines()
        telegramManager.loadGroupSettings(chat.id) { settings, error ->
            if (isActivityGone()) return@loadGroupSettings
            when {
                settings == null ->
                    notify(
                        UserErrorFormatter.formatCallbackError(error, "Could not load Direct Messages settings"),
                        true,
                    )
                !settings.capabilities.canManageDirectMessages ->
                    notify("You do not have permission to manage Direct Messages", true)
                else -> showDirectMessagesMenu(chat, settings, onBack)
            }
        }
    }

    private fun reloadSettingsMenu(
        chat: ChatModel,
        onBack: (() -> Unit)? = null,
        existingDialog: OptionsMenuDialog? = null,
    ) {
        telegramManager.loadGroupSettings(chat.id) { settings, error ->
            if (isActivityGone()) return@loadGroupSettings
            when {
                settings == null ->
                    notify(UserErrorFormatter.formatCallbackError(error, "Could not load group settings"), true)
                !settings.capabilities.hasAnySetting -> {
                    existingDialog?.dismiss()
                    notify("You do not have permission to change these settings", true)
                }
                else -> showSettingsOptions(chat, settings, onBack, existingDialog)
            }
        }
    }

    private fun showSettingsOptions(
        chat: ChatModel,
        settings: GroupSettingsPolicy.Settings,
        onBack: (() -> Unit)? = null,
        existingDialog: OptionsMenuDialog? = null,
    ) {
        if (isActivityGone()) return
        val title = GroupSettingsLabels.submenuTitle(settings.title, settings.isChannel)
        if (existingDialog != null && existingDialog.isShowing) {
            val refreshed = buildSettingsOptions(chat, settings, onBack) { existingDialog }
            existingDialog.updateOptions(refreshed, newTitle = title, preserveFocus = true)
            return
        }
        var dialogRef: OptionsMenuDialog? = null
        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = title,
                options = buildSettingsOptions(chat, settings, onBack) { dialogRef },
                onCancel = onBack,
                dismissOnSelect = false,
            )
        dialogRef = dialog
        dialog.show()
    }

    private fun buildSettingsOptions(
        chat: ChatModel,
        settings: GroupSettingsPolicy.Settings,
        onBack: (() -> Unit)?,
        dialogProvider: () -> OptionsMenuDialog?,
    ): List<MenuOption> {
        val options = mutableListOf<MenuOption>()
        addCommonOptions(options, chat, settings, onBack, dialogProvider)
        addGroupAndChannelOptions(options, chat, settings, onBack, dialogProvider)
        if (settings.capabilities.canManageReactions) {
            options.add(
                MenuOption(
                    options.size + 1,
                    GroupSettingsLabels.allowedReactionsRowLabel(settings.reactions.mode),
                ) {
                    dialogProvider()?.dismiss()
                    showAllowedReactionsMenu(chat, settings, onBack)
                },
            )
        }
        return options
    }

    private fun addCommonOptions(
        options: MutableList<MenuOption>,
        chat: ChatModel,
        settings: GroupSettingsPolicy.Settings,
        onBack: (() -> Unit)?,
        dialogProvider: () -> OptionsMenuDialog?,
    ) {
        val caps = settings.capabilities
        if (caps.canEditUsername) {
            options.add(
                MenuOption(
                    options.size + 1,
                    GroupSettingsLabels.usernameRowLabel(settings.username),
                ) {
                    dialogProvider()?.dismiss()
                    showUsernameDialog(chat, settings, onBack)
                },
            )
        }
        if (caps.canToggleProtectedContent) {
            val nextEnabled = !settings.flags.hasProtectedContent
            options.add(
                MenuOption(
                    options.size + 1,
                    GroupSettingsLabels.protectedContentRowLabel(settings.flags.hasProtectedContent),
                ) {
                    telegramManager.toggleGroupProtectedContent(chat.id, nextEnabled) { ok, err ->
                        handleToggleResult(
                            chat = chat,
                            ok = ok,
                            successMessage = GroupSettingsLabels.protectedContentRowLabel(nextEnabled),
                            rawError = err,
                            fallbackError = "Could not update content protection",
                            onBack = onBack,
                            targetDialog = dialogProvider(),
                        )
                    }
                },
            )
        }
    }

    private fun addGroupAndChannelOptions(
        options: MutableList<MenuOption>,
        chat: ChatModel,
        settings: GroupSettingsPolicy.Settings,
        onBack: (() -> Unit)?,
        dialogProvider: () -> OptionsMenuDialog?,
    ) {
        val caps = settings.capabilities
        val flags = settings.flags
        if (caps.canToggleHistory) {
            addBooleanToggleOption(
                options = options,
                chat = chat,
                currentValue = flags.isAllHistoryAvailable,
                labelOf = GroupSettingsLabels::historyVisibilityRowLabel,
                fallbackError = "Could not update chat history visibility",
                onBack = onBack,
                dialogProvider = dialogProvider,
                dispatch = telegramManager::toggleGroupHistoryVisibility,
            )
        }
        if (caps.canToggleSignMessages) {
            addBooleanToggleOption(
                options = options,
                chat = chat,
                currentValue = flags.signMessages,
                labelOf = GroupSettingsLabels::signMessagesRowLabel,
                fallbackError = "Could not update post signatures",
                onBack = onBack,
                dialogProvider = dialogProvider,
                dispatch = telegramManager::toggleChannelSignMessages,
            )
        }
        if (caps.canManageDiscussionGroup) {
            options.add(
                MenuOption(
                    options.size + 1,
                    GroupSettingsLabels.linkedDiscussionRowLabel(
                        settings.linkedChat.chatId,
                        settings.linkedChat.title,
                    ),
                ) {
                    dialogProvider()?.dismiss()
                    showDiscussionGroupMenu(chat, settings, onBack)
                },
            )
        }
        if (caps.canManageDirectMessages) {
            options.add(
                MenuOption(
                    options.size + 1,
                    DirectMessagesLabels.settingsRowLabel(
                        settings.directMessages.isEnabled,
                        settings.directMessages.paidMessageStarCount,
                    ),
                ) {
                    dialogProvider()?.dismiss()
                    showDirectMessagesMenu(chat, settings, onBack)
                },
            )
        }
        if (caps.canToggleTopics) {
            addBooleanToggleOption(
                options = options,
                chat = chat,
                currentValue = flags.isForum,
                labelOf = GroupSettingsLabels::topicsModeRowLabel,
                fallbackError = "Could not update Topics mode",
                onBack = onBack,
                dialogProvider = dialogProvider,
                dispatch = telegramManager::toggleGroupTopicsMode,
            )
        }
        if (caps.canToggleAggressiveAntiSpam) {
            addBooleanToggleOption(
                options = options,
                chat = chat,
                currentValue = flags.hasAggressiveAntiSpamEnabled,
                labelOf = GroupSettingsLabels::aggressiveAntiSpamRowLabel,
                fallbackError = "Could not update aggressive anti-spam",
                onBack = onBack,
                dialogProvider = dialogProvider,
                dispatch = telegramManager::toggleGroupAggressiveAntiSpam,
            )
        }
        if (caps.canHideMembers) {
            addBooleanToggleOption(
                options = options,
                chat = chat,
                currentValue = flags.hasHiddenMembers,
                labelOf = GroupSettingsLabels::hideMembersRowLabel,
                fallbackError = "Could not update hide members",
                onBack = onBack,
                dialogProvider = dialogProvider,
                dispatch = telegramManager::toggleGroupHideMembers,
            )
        }
    }

    @Suppress("LongParameterList")
    private fun addBooleanToggleOption(
        options: MutableList<MenuOption>,
        chat: ChatModel,
        currentValue: Boolean,
        labelOf: (Boolean) -> String,
        fallbackError: String,
        onBack: (() -> Unit)?,
        dialogProvider: () -> OptionsMenuDialog?,
        dispatch: (Long, Boolean, (Boolean, String?) -> Unit) -> Unit,
    ) {
        val nextValue = !currentValue
        options.add(
            MenuOption(options.size + 1, labelOf(currentValue)) {
                dispatch(chat.id, nextValue) { ok, err ->
                    handleToggleResult(
                        chat = chat,
                        ok = ok,
                        successMessage = labelOf(nextValue),
                        rawError = err,
                        fallbackError = fallbackError,
                        onBack = onBack,
                        targetDialog = dialogProvider(),
                    )
                }
            },
        )
    }

    private fun showUsernameDialog(
        chat: ChatModel,
        settings: GroupSettingsPolicy.Settings,
        onBack: (() -> Unit)?,
    ) {
        KeypadTextDialog(
            context = activity,
            title = "Public username (empty clears)",
            initial = settings.username,
            hint = "5-32 letters, numbers, or _",
            onCancel = { showSettingsOptions(chat, settings, onBack) },
        ) { raw ->
            telegramManager.updateGroupUsername(chat.id, raw) { ok, err ->
                if (isActivityGone()) return@updateGroupUsername
                if (ok) {
                    val cleaned = GroupSettingsPolicy.cleanUsername(raw).orEmpty()
                    val msg =
                        if (cleaned.isEmpty()) {
                            "Public username cleared"
                        } else {
                            "Public username set to @$cleaned"
                        }
                    notify(msg, false)
                    reloadSettingsMenu(chat, onBack)
                } else {
                    notify(UserErrorFormatter.formatCallbackError(err, "Could not update username"), true)
                }
            }
        }.show()
    }

    private fun showDiscussionGroupMenu(
        chat: ChatModel,
        settings: GroupSettingsPolicy.Settings,
        onBack: (() -> Unit)?,
    ) {
        telegramManager.loadSuitableDiscussionChats(chat.id) { candidates, error ->
            if (isActivityGone()) return@loadSuitableDiscussionChats
            if (error != null) {
                notify(UserErrorFormatter.formatCallbackError(error, "Could not load discussion groups"), true)
                return@loadSuitableDiscussionChats
            }
            val options = mutableListOf<MenuOption>()
            if (settings.linkedChat.isLinked) {
                val linkedName = settings.linkedChat.title ?: "current group"
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_group_settings_dialogs_unlink, linkedName), isDestructive = true) {
                        applyDiscussionGroup(chat, 0L, "Discussion group unlinked", onBack)
                    },
                )
            }
            candidates.forEach { candidate ->
                val prefix = if (candidate.chatId == settings.linkedChat.chatId) "✅ " else ""
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_group_settings_dialogs_option, prefix, candidate.title)) {
                        applyDiscussionGroup(chat, candidate.chatId, "Linked to ${candidate.title}", onBack)
                    },
                )
            }
            if (options.isEmpty()) {
                notify("No eligible supergroups available to link", true)
                return@loadSuitableDiscussionChats
            }
            OptionsMenuDialog(
                context = activity,
                title = "Discussion Group: ${settings.title}",
                options = options,
                onCancel = { showSettingsOptions(chat, settings, onBack) },
            ).show()
        }
    }

    private fun applyDiscussionGroup(
        chat: ChatModel,
        discussionChatId: Long,
        successMessage: String,
        onBack: (() -> Unit)?,
    ) {
        telegramManager.setChannelDiscussionGroup(chat.id, discussionChatId) { ok, err ->
            handleToggleResult(
                chat = chat,
                ok = ok,
                successMessage = successMessage,
                rawError = err,
                fallbackError = "Could not update discussion group",
                onBack = onBack,
            )
        }
    }

    private fun showDirectMessagesMenu(
        chat: ChatModel,
        settings: GroupSettingsPolicy.Settings,
        onBack: (() -> Unit)? = null,
    ) {
        val dm = settings.directMessages
        val options = mutableListOf<MenuOption>()
        if (dm.isEnabled) {
            options.add(
                MenuOption(
                    id = options.size + 1,
                    title = UiText.resource(R.string.menu_group_settings_dialogs_turn_off_direct_messages),
                    isDestructive = true,
                ) {
                    applyDirectMessages(chat, isEnabled = false, starCount = 0L, onBack = onBack)
                },
            )
        }
        PaidMessageSettingsPolicy.PRESETS.forEach { preset ->
            options.add(
                MenuOption(
                    id = options.size + 1,
                    title = DirectMessagesLabels.presetOptionLabel(preset, dm.isEnabled, dm.paidMessageStarCount),
                ) {
                    applyDirectMessages(chat, isEnabled = true, starCount = preset, onBack = onBack)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_group_settings_dialogs_custom_stars_amount)) {
                showCustomDirectMessagesStarsDialog(chat, settings, onBack)
            },
        )
        OptionsMenuDialog(
            context = activity,
            title = "Direct Messages: ${settings.title}",
            options = options,
            onCancel = { reloadSettingsMenu(chat, onBack) },
        ).apply {
            subtitleBanner = DirectMessagesLabels.pricingBanner(dm.isEnabled, dm.paidMessageStarCount)
        }.show()
    }

    private fun showCustomDirectMessagesStarsDialog(
        chat: ChatModel,
        settings: GroupSettingsPolicy.Settings,
        onBack: (() -> Unit)? = null,
        initial: String =
            settings.directMessages.paidMessageStarCount
                .takeIf { it > 0L }
                ?.toString()
                .orEmpty(),
    ) {
        KeypadTextDialog(
            context = activity,
            title = "Direct Messages Stars (0–${PaidMessageSettingsPolicy.MAX_STAR_COUNT})",
            initial = initial,
            numeric = true,
            numericProfile = KeypadInputType.INTEGER,
            hint = "0 for free, up to ${PaidMessageSettingsPolicy.MAX_STAR_COUNT}",
            submitLabel = "Save",
            onCancel = { showDirectMessagesMenu(chat, settings, onBack) },
        ) { raw ->
            val parsed = PaidMessageSettingsPolicy.parseCustomStarCount(raw)
            if (parsed == null) {
                notify("Enter a whole number from 0 to ${PaidMessageSettingsPolicy.MAX_STAR_COUNT}", true)
                showCustomDirectMessagesStarsDialog(chat, settings, onBack = onBack, initial = raw)
            } else {
                applyDirectMessages(chat, isEnabled = true, starCount = parsed, onBack = onBack)
            }
        }.show()
    }

    private fun applyDirectMessages(
        chat: ChatModel,
        isEnabled: Boolean,
        starCount: Long,
        onBack: (() -> Unit)? = null,
    ) {
        telegramManager.setChannelDirectMessagesGroup(chat.id, isEnabled, starCount) { ok, err ->
            handleToggleResult(
                chat = chat,
                ok = ok,
                successMessage = DirectMessagesLabels.settingsRowLabel(isEnabled, starCount),
                rawError = err,
                fallbackError = "Could not update Direct Messages",
                onBack = onBack,
            )
        }
    }

    private fun showAllowedReactionsMenu(
        chat: ChatModel,
        settings: GroupSettingsPolicy.Settings,
        onBack: (() -> Unit)?,
    ) {
        val currentMode = settings.reactions.mode
        val options =
            listOf(
                MenuOption(
                    1,
                    GroupSettingsLabels.reactionModeMenuLabel(
                        GroupSettingsPolicy.ReactionMode.ALL,
                        currentMode,
                    ),
                ) {
                    applyReactionMode(chat, GroupSettingsPolicy.ReactionMode.ALL, emptyList(), onBack)
                },
                MenuOption(
                    2,
                    GroupSettingsLabels.reactionModeMenuLabel(
                        GroupSettingsPolicy.ReactionMode.LIMITED,
                        currentMode,
                    ),
                ) {
                    showSelectedReactionsPicker(chat, settings, onBack)
                },
                MenuOption(
                    3,
                    GroupSettingsLabels.reactionModeMenuLabel(
                        GroupSettingsPolicy.ReactionMode.OFF,
                        currentMode,
                    ),
                ) {
                    applyReactionMode(chat, GroupSettingsPolicy.ReactionMode.OFF, emptyList(), onBack)
                },
            )
        OptionsMenuDialog(
            context = activity,
            title = "Allowed Reactions: ${settings.title}",
            options = options,
            onCancel = { showSettingsOptions(chat, settings, onBack) },
        ).show()
    }

    private fun showSelectedReactionsPicker(
        chat: ChatModel,
        settings: GroupSettingsPolicy.Settings,
        onBack: (() -> Unit)?,
    ) {
        val selected =
            settings.reactions.selectedEmojis
                .ifEmpty { GroupSettingsPolicy.DEFAULT_LIMITED_EMOJIS }
                .toMutableSet()
        val emojiPool = (GroupSettingsPolicy.STANDARD_REACTION_EMOJIS + selected).distinct()
        var dialogRef: OptionsMenuDialog? = null

        fun saveSelection() {
            if (selected.isEmpty()) {
                notify("Select at least one reaction, or choose Off", true)
                return
            }
            dialogRef?.dismiss()
            val ordered = emojiPool.filter { it in selected }
            applyReactionMode(chat, GroupSettingsPolicy.ReactionMode.LIMITED, ordered, onBack)
        }

        fun buildOptions(): List<MenuOption> {
            val rows = mutableListOf<MenuOption>()
            rows.add(
                MenuOption(1, UiText.resource(R.string.menu_group_settings_dialogs_save_selected, selected.size)) {
                    saveSelection()
                },
            )
            emojiPool.forEachIndexed { idx, emoji ->
                rows.add(
                    MenuOption(
                        idx + 2,
                        settings.reactions.emojiToggleLabel(emoji, emoji in selected),
                    ) {
                        if (!selected.add(emoji)) {
                            selected.remove(emoji)
                        }
                        dialogRef?.updateOptions(buildOptions(), preserveFocus = true)
                    },
                )
            }
            return rows
        }

        val dialog =
            OptionsMenuDialog(
                context = activity,
                title = "Select Reactions: ${settings.title}",
                options = buildOptions(),
                onCancel = { showAllowedReactionsMenu(chat, settings, onBack) },
                dismissOnSelect = false,
                leftLabel = "Save",
                onLeft = { saveSelection() },
            )
        dialogRef = dialog
        dialog.show()
    }

    private fun applyReactionMode(
        chat: ChatModel,
        mode: GroupSettingsPolicy.ReactionMode,
        selectedEmojis: List<String>,
        onBack: (() -> Unit)?,
    ) {
        telegramManager.setChatAvailableReactions(chat.id, mode, selectedEmojis) { ok, err ->
            handleToggleResult(
                chat = chat,
                ok = ok,
                successMessage = GroupSettingsLabels.allowedReactionsRowLabel(mode),
                rawError = err,
                fallbackError = "Could not update allowed reactions",
                onBack = onBack,
            )
        }
    }

    @Suppress("LongParameterList")
    private fun handleToggleResult(
        chat: ChatModel,
        ok: Boolean,
        successMessage: String,
        rawError: String?,
        fallbackError: String,
        onBack: (() -> Unit)? = null,
        targetDialog: OptionsMenuDialog? = null,
    ) {
        if (isActivityGone()) return
        if (ok) {
            notify(successMessage, false)
            reloadSettingsMenu(chat, onBack, existingDialog = targetDialog)
        } else {
            notify(UserErrorFormatter.formatCallbackError(rawError, fallbackError), true)
        }
    }

    private fun isActivityGone(): Boolean = activity.isFinishing || activity.isDestroyed
}
