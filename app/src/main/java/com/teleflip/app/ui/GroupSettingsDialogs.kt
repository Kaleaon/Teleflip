package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.DirectMessagesLabels
import com.teleflip.app.model.GroupSettingsLabels
import com.teleflip.app.model.GroupSettingsPolicy
import com.teleflip.app.model.PaidMessageSettingsPolicy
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
    fun showGroupSettingsMenu(chat: ChatModel) {
        commitInputEngines()
        reloadSettingsMenu(chat)
    }

    fun showDirectMessagesSettings(chat: ChatModel) {
        commitInputEngines()
        telegramManager.loadGroupSettings(chat.id) { settings, error ->
            if (isActivityGone()) return@loadGroupSettings
            when {
                settings == null -> notify(error ?: "Could not load Direct Messages settings", true)
                !settings.capabilities.canManageDirectMessages ->
                    notify("You do not have permission to manage Direct Messages", true)
                else -> showDirectMessagesMenu(chat, settings)
            }
        }
    }

    private fun reloadSettingsMenu(chat: ChatModel) {
        telegramManager.loadGroupSettings(chat.id) { settings, error ->
            if (isActivityGone()) return@loadGroupSettings
            when {
                settings == null -> notify(error ?: "Could not load group settings", true)
                !settings.capabilities.hasAnySetting ->
                    notify("You do not have permission to change these settings", true)
                else -> showSettingsOptions(chat, settings)
            }
        }
    }

    private fun showSettingsOptions(
        chat: ChatModel,
        settings: GroupSettingsPolicy.Settings,
    ) {
        val options = mutableListOf<MenuOption>()
        addCommonOptions(options, chat, settings)
        addGroupAndChannelOptions(options, chat, settings)
        if (settings.capabilities.canManageReactions) {
            options.add(
                MenuOption(
                    options.size + 1,
                    GroupSettingsLabels.allowedReactionsRowLabel(settings.reactions.mode),
                ) {
                    showAllowedReactionsMenu(chat, settings)
                },
            )
        }
        OptionsMenuDialog(
            activity,
            GroupSettingsLabels.submenuTitle(settings.title, settings.isChannel),
            options,
        ).show()
    }

    private fun addCommonOptions(
        options: MutableList<MenuOption>,
        chat: ChatModel,
        settings: GroupSettingsPolicy.Settings,
    ) {
        val caps = settings.capabilities
        if (caps.canEditUsername) {
            options.add(
                MenuOption(
                    options.size + 1,
                    GroupSettingsLabels.usernameRowLabel(settings.username),
                ) {
                    showUsernameDialog(chat, settings)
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
                            errorMessage = err ?: "Could not update content protection",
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
    ) {
        val caps = settings.capabilities
        if (caps.canToggleHistory) {
            val nextVisible = !settings.flags.isAllHistoryAvailable
            options.add(
                MenuOption(
                    options.size + 1,
                    GroupSettingsLabels.historyVisibilityRowLabel(settings.flags.isAllHistoryAvailable),
                ) {
                    telegramManager.toggleGroupHistoryVisibility(chat.id, nextVisible) { ok, err ->
                        handleToggleResult(
                            chat = chat,
                            ok = ok,
                            successMessage = GroupSettingsLabels.historyVisibilityRowLabel(nextVisible),
                            errorMessage = err ?: "Could not update chat history visibility",
                        )
                    }
                },
            )
        }
        if (caps.canToggleSignMessages) {
            val nextSign = !settings.flags.signMessages
            options.add(
                MenuOption(
                    options.size + 1,
                    GroupSettingsLabels.signMessagesRowLabel(settings.flags.signMessages),
                ) {
                    telegramManager.toggleChannelSignMessages(chat.id, nextSign) { ok, err ->
                        handleToggleResult(
                            chat = chat,
                            ok = ok,
                            successMessage = GroupSettingsLabels.signMessagesRowLabel(nextSign),
                            errorMessage = err ?: "Could not update post signatures",
                        )
                    }
                },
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
                    showDiscussionGroupMenu(chat, settings)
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
                    showDirectMessagesMenu(chat, settings)
                },
            )
        }
        if (caps.canToggleTopics) {
            val nextForum = !settings.flags.isForum
            options.add(
                MenuOption(
                    options.size + 1,
                    GroupSettingsLabels.topicsModeRowLabel(settings.flags.isForum),
                ) {
                    telegramManager.toggleGroupTopicsMode(chat.id, nextForum) { ok, err ->
                        handleToggleResult(
                            chat = chat,
                            ok = ok,
                            successMessage = GroupSettingsLabels.topicsModeRowLabel(nextForum),
                            errorMessage = err ?: "Could not update Topics mode",
                        )
                    }
                },
            )
        }
    }

    private fun showUsernameDialog(
        chat: ChatModel,
        settings: GroupSettingsPolicy.Settings,
    ) {
        KeypadTextDialog(
            context = activity,
            title = "Public username (empty clears)",
            initial = settings.username,
            hint = "5-32 letters, numbers, or _",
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
                    reloadSettingsMenu(chat)
                } else {
                    notify(err ?: "Could not update username", true)
                }
            }
        }.show()
    }

    private fun showDiscussionGroupMenu(
        chat: ChatModel,
        settings: GroupSettingsPolicy.Settings,
    ) {
        telegramManager.loadSuitableDiscussionChats(chat.id) { candidates, error ->
            if (isActivityGone()) return@loadSuitableDiscussionChats
            if (error != null) {
                notify(error, true)
                return@loadSuitableDiscussionChats
            }
            val options = mutableListOf<MenuOption>()
            if (settings.linkedChat.isLinked) {
                val linkedName = settings.linkedChat.title ?: "current group"
                options.add(
                    MenuOption(options.size + 1, "Unlink $linkedName", isDestructive = true) {
                        applyDiscussionGroup(chat, 0L, "Discussion group unlinked")
                    },
                )
            }
            candidates.forEach { candidate ->
                val prefix = if (candidate.chatId == settings.linkedChat.chatId) "✅ " else ""
                options.add(
                    MenuOption(options.size + 1, "$prefix${candidate.title}") {
                        applyDiscussionGroup(chat, candidate.chatId, "Linked to ${candidate.title}")
                    },
                )
            }
            if (options.isEmpty()) {
                notify("No eligible supergroups available to link", true)
                return@loadSuitableDiscussionChats
            }
            OptionsMenuDialog(
                activity,
                "Discussion Group: ${settings.title}",
                options,
            ).show()
        }
    }

    private fun applyDiscussionGroup(
        chat: ChatModel,
        discussionChatId: Long,
        successMessage: String,
    ) {
        telegramManager.setChannelDiscussionGroup(chat.id, discussionChatId) { ok, err ->
            handleToggleResult(
                chat = chat,
                ok = ok,
                successMessage = successMessage,
                errorMessage = err ?: "Could not update discussion group",
            )
        }
    }

    private fun showDirectMessagesMenu(
        chat: ChatModel,
        settings: GroupSettingsPolicy.Settings,
    ) {
        val dm = settings.directMessages
        val options = mutableListOf<MenuOption>()
        if (dm.isEnabled) {
            options.add(
                MenuOption(
                    id = options.size + 1,
                    title = "Turn Off Direct Messages",
                    isDestructive = true,
                ) {
                    applyDirectMessages(chat, isEnabled = false, starCount = 0L)
                },
            )
        }
        PaidMessageSettingsPolicy.PRESETS.forEach { preset ->
            options.add(
                MenuOption(
                    id = options.size + 1,
                    title = DirectMessagesLabels.presetOptionLabel(preset, dm.isEnabled, dm.paidMessageStarCount),
                ) {
                    applyDirectMessages(chat, isEnabled = true, starCount = preset)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, "Custom Stars Amount...") {
                showCustomDirectMessagesStarsDialog(chat, settings)
            },
        )
        OptionsMenuDialog(
            context = activity,
            title = "Direct Messages: ${settings.title}",
            options = options,
            onCancel = { reloadSettingsMenu(chat) },
        ).apply {
            subtitleBanner = DirectMessagesLabels.pricingBanner(dm.isEnabled, dm.paidMessageStarCount)
        }.show()
    }

    private fun showCustomDirectMessagesStarsDialog(
        chat: ChatModel,
        settings: GroupSettingsPolicy.Settings,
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
            hint = "0 for free, up to ${PaidMessageSettingsPolicy.MAX_STAR_COUNT}",
            submitLabel = "Save",
            onCancel = { showDirectMessagesMenu(chat, settings) },
        ) { raw ->
            val parsed = PaidMessageSettingsPolicy.parseCustomStarCount(raw)
            if (parsed == null) {
                notify("Enter a whole number from 0 to ${PaidMessageSettingsPolicy.MAX_STAR_COUNT}", true)
                showCustomDirectMessagesStarsDialog(chat, settings, initial = raw)
            } else {
                applyDirectMessages(chat, isEnabled = true, starCount = parsed)
            }
        }.show()
    }

    private fun applyDirectMessages(
        chat: ChatModel,
        isEnabled: Boolean,
        starCount: Long,
    ) {
        telegramManager.setChannelDirectMessagesGroup(chat.id, isEnabled, starCount) { ok, err ->
            handleToggleResult(
                chat = chat,
                ok = ok,
                successMessage = DirectMessagesLabels.settingsRowLabel(isEnabled, starCount),
                errorMessage = err ?: "Could not update Direct Messages",
            )
        }
    }

    private fun showAllowedReactionsMenu(
        chat: ChatModel,
        settings: GroupSettingsPolicy.Settings,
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
                    applyReactionMode(chat, GroupSettingsPolicy.ReactionMode.ALL, emptyList())
                },
                MenuOption(
                    2,
                    GroupSettingsLabels.reactionModeMenuLabel(
                        GroupSettingsPolicy.ReactionMode.LIMITED,
                        currentMode,
                    ),
                ) {
                    showSelectedReactionsPicker(chat, settings)
                },
                MenuOption(
                    3,
                    GroupSettingsLabels.reactionModeMenuLabel(
                        GroupSettingsPolicy.ReactionMode.OFF,
                        currentMode,
                    ),
                ) {
                    applyReactionMode(chat, GroupSettingsPolicy.ReactionMode.OFF, emptyList())
                },
            )
        OptionsMenuDialog(activity, "Allowed Reactions: ${settings.title}", options).show()
    }

    private fun showSelectedReactionsPicker(
        chat: ChatModel,
        settings: GroupSettingsPolicy.Settings,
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
            applyReactionMode(chat, GroupSettingsPolicy.ReactionMode.LIMITED, ordered)
        }

        fun buildOptions(): List<MenuOption> {
            val rows = mutableListOf<MenuOption>()
            rows.add(
                MenuOption(1, "Save Selected (${selected.size})") {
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
    ) {
        telegramManager.setChatAvailableReactions(chat.id, mode, selectedEmojis) { ok, err ->
            handleToggleResult(
                chat = chat,
                ok = ok,
                successMessage = GroupSettingsLabels.allowedReactionsRowLabel(mode),
                errorMessage = err ?: "Could not update allowed reactions",
            )
        }
    }

    private fun handleToggleResult(
        chat: ChatModel,
        ok: Boolean,
        successMessage: String,
        errorMessage: String,
    ) {
        if (isActivityGone()) return
        if (ok) {
            notify(successMessage, false)
            reloadSettingsMenu(chat)
        } else {
            notify(errorMessage, true)
        }
    }

    private fun isActivityGone(): Boolean = activity.isFinishing || activity.isDestroyed
}
