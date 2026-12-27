package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ForumTopicCreatePolicy
import com.teleflip.app.model.ForumTopicGatePolicy
import com.teleflip.app.model.ForumTopicManagePolicy
import com.teleflip.app.model.ForumTopicModel
import com.teleflip.app.model.ForumTopicNavPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.storage.ForumTopicMemory
import com.teleflip.app.telegram.TelegramManager

/**
 * Host seam for [ForumTopicDialogs]: opening a conversation (all
 * topics, one topic, or a freshly created topic) stays in
 * `MainActivity`.
 */
interface ForumTopicHost {
    fun openConversation(
        chat: ChatModel,
        forceConversation: Boolean = false,
    )
}

/**
 * Forum-topic menus: the topic list (all-topics row, per-topic
 * rows, pin submenu entry, General hide/show, create row), the
 * create-topic name/colour flow, and the pin/unpin submenu.
 *
 * CODE-01 slice 5 (standards gap list §5): extracted verbatim from
 * `MainActivity`. Opening a conversation arrives through
 * [ForumTopicHost]; toasts go through [notify]. Behaviour
 * unchanged: the same menus, the same `TelegramManager` calls,
 * the same remembered-topic handling.
 */
class ForumTopicDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val host: ForumTopicHost,
) {
    fun showForumTopicsMenu(chat: ChatModel) {
        commitInputEngines()
        AsyncOptionsMenu.show(
            activity = activity,
            config =
                AsyncMenuConfig(
                    title = "🧵 Forum Topics (${chat.title})",
                    loadingLabel = "⏳ Loading forum topics...",
                    loadingSubtitle = "Fetching topic threads from Telegram...",
                ),
        ) { complete ->
            telegramManager.loadForumTopics(chat.id) { rawTopics ->
                val topics = ForumTopicNavPolicy.sortTopics(rawTopics)
                val options = mutableListOf<MenuOption>()
                options.add(
                    MenuOption(options.size + 1, ForumTopicNavPolicy.allTopicsLabel(chat.activeTopicId)) {
                        // All-topics clears the remembered topic, so the
                        // next open shows this list again (slice 4).
                        ForumTopicMemory.forget(activity, chat.id)
                        telegramManager.selectForumTopic(chat.id, ForumTopicNavPolicy.ALL_TOPICS_ID, "")
                        host.openConversation(
                            chat.copy(
                                isForum = true,
                                activeTopicId = ForumTopicNavPolicy.ALL_TOPICS_ID,
                                activeTopicName = "",
                            ),
                            forceConversation = true,
                        )
                    },
                )
                // One row per topic (slice 4): pin/unpin used to sit
                // between every pair of topics, doubling the D-pad
                // travel; it now lives in its own submenu below.
                // A hidden General topic is not an openable row
                // (slice 5b); its show/hide row sits below instead.
                val visibleTopics = ForumTopicGatePolicy.visibleTopics(topics)
                if (visibleTopics.isEmpty()) {
                    options.add(AsyncOptionsMenuController.nonInteractiveRow(options.size + 1, "✓ No topics yet"))
                } else {
                    visibleTopics.forEach { topic ->
                        options.add(
                            MenuOption(
                                options.size + 1,
                                ForumTopicNavPolicy.topicLabel(topic, chat.activeTopicId),
                            ) {
                                ForumTopicMemory.remember(activity, chat.id, topic.topicId, topic.name)
                                telegramManager.selectForumTopic(chat.id, topic.topicId, topic.name)
                                val updatedChat =
                                    chat.copy(
                                        isForum = true,
                                        activeTopicId = topic.topicId,
                                        activeTopicName = if (topic.topicId == 0L) "" else topic.name,
                                    )
                                host.openConversation(updatedChat)
                            },
                        )
                    }
                    options.add(
                        MenuOption(options.size + 1, ForumTopicManagePolicy.MANAGE_MENU_LABEL) {
                            showManageTopicsPicker(chat, visibleTopics)
                        },
                    )
                }
                ForumTopicGatePolicy.generalTopic(topics)?.let { general ->
                    options.add(
                        MenuOption(
                            options.size + 1,
                            ForumTopicGatePolicy.generalHideToggleLabel(general),
                        ) {
                            telegramManager.setGeneralTopicHidden(
                                chat.id,
                                hidden = !general.isHidden,
                            ) { nowHidden, errorMsg ->
                                if (errorMsg != null) {
                                    notify(errorMsg, true)
                                } else {
                                    notify(ForumTopicGatePolicy.generalHiddenToast(nowHidden), false)
                                    showForumTopicsMenu(chat)
                                }
                            }
                        },
                    )
                }
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_forum_topic_dialogs_create_new_topic_thread)) {
                        promptNewForumTopicName(chat)
                    },
                )
                complete(AsyncMenuResult.Loaded(options))
            }
        }
    }

    /**
     * Create-topic flow (slice 5): type a name on the keypad,
     * pick an icon colour, then create. The old row silently
     * used the compose draft or invented "Discussion #N".
     */
    private fun promptNewForumTopicName(
        chat: ChatModel,
        initial: String = "",
    ) {
        KeypadTextDialog(
            activity,
            "Name for the new topic",
            initial = initial,
            submitLabel = "Next",
            onCancel = { showForumTopicsMenu(chat) },
        ) { typed ->
            val error = ForumTopicCreatePolicy.nameError(typed)
            if (error != null) {
                notify(error, true)
                promptNewForumTopicName(chat, initial = typed)
            } else {
                showForumTopicColourMenu(chat, ForumTopicCreatePolicy.normalizeName(typed))
            }
        }.show()
    }

    private fun showForumTopicColourMenu(
        chat: ChatModel,
        name: String,
    ) {
        val options =
            ForumTopicCreatePolicy.iconColours.mapIndexed { idx, choice ->
                MenuOption(idx + 1, choice.label) {
                    notify(ForumTopicCreatePolicy.creatingLabel(name), false)
                    telegramManager.createForumTopic(chat.id, name, iconColour = choice.colour) { created, error ->
                        if (created == null) {
                            notify(error ?: "Could not create topic", true)
                            return@createForumTopic
                        }
                        notify("Created topic: ${created.name}", false)
                        ForumTopicMemory.remember(activity, chat.id, created.topicId, created.name)
                        val updatedChat = chat.copy(isForum = true, activeTopicId = created.topicId, activeTopicName = created.name)
                        host.openConversation(updatedChat)
                    }
                }
            }
        OptionsMenuDialog(
            context = activity,
            title = ForumTopicCreatePolicy.colourMenuTitle(name),
            options = options,
            onCancel = { promptNewForumTopicName(chat, initial = name) },
        ).show()
    }

    /** Manage Topics submenu: pick a visible topic to open its Topic Actions menu. */
    private fun showManageTopicsPicker(
        chat: ChatModel,
        topics: List<ForumTopicModel>,
    ) {
        val options =
            topics.mapIndexed { idx, topic ->
                MenuOption(idx + 1, ForumTopicNavPolicy.topicLabel(topic, chat.activeTopicId)) {
                    showTopicActionsMenu(chat, topic, topics)
                }
            }
        OptionsMenuDialog(
            context = activity,
            title = ForumTopicManagePolicy.MANAGE_PICKER_TITLE,
            options = options,
            onCancel = { showForumTopicsMenu(chat) },
        ).show()
    }

    /** Topic Actions menu: rename, close/reopen, pin/unpin, poll-vote clear, delete as permitted. */
    private fun showTopicActionsMenu(
        chat: ChatModel,
        topic: ForumTopicModel,
        topics: List<ForumTopicModel>,
    ) {
        val rights = telegramManager.forumTopicRights(chat.id)
        val actions = ForumTopicManagePolicy.eligibleActions(topic, rights)
        if (actions.isEmpty()) {
            notify(ForumTopicManagePolicy.NO_ACTIONS_TOAST, true)
            showForumTopicsMenu(chat)
            return
        }
        val options =
            actions.mapIndexed { idx, action ->
                MenuOption(
                    id = idx + 1,
                    title = ForumTopicManagePolicy.actionLabel(action, topic),
                    action = { handleTopicAction(chat, topic, action, topics) },
                    isDestructive = action == ForumTopicManagePolicy.TopicAction.DELETE,
                )
            }
        OptionsMenuDialog(
            context = activity,
            title = ForumTopicManagePolicy.topicActionsTitle(topic).resolve(activity),
            options = options,
            onCancel = { showManageTopicsPicker(chat, topics) },
        ).show()
    }

    private fun handleTopicAction(
        chat: ChatModel,
        topic: ForumTopicModel,
        action: ForumTopicManagePolicy.TopicAction,
        topics: List<ForumTopicModel>,
    ) {
        when (action) {
            ForumTopicManagePolicy.TopicAction.RENAME -> promptRenameForumTopic(chat, topic, topic.name, topics)
            ForumTopicManagePolicy.TopicAction.TOGGLE_CLOSED -> toggleTopicClosed(chat, topic)
            ForumTopicManagePolicy.TopicAction.TOGGLE_PIN -> toggleTopicPin(chat, topic)
            ForumTopicManagePolicy.TopicAction.MARK_MENTIONS_READ,
            ForumTopicManagePolicy.TopicAction.MARK_REACTIONS_READ,
            ForumTopicManagePolicy.TopicAction.MARK_POLL_VOTES_READ,
            -> markTopicUnreadRead(chat, topic, action)
            ForumTopicManagePolicy.TopicAction.DELETE -> confirmDeleteForumTopic(chat, topic)
        }
    }

    private fun promptRenameForumTopic(
        chat: ChatModel,
        topic: ForumTopicModel,
        prefill: String,
        topics: List<ForumTopicModel>,
    ) {
        KeypadTextDialog(
            activity,
            ForumTopicManagePolicy.renameDialogTitle(topic),
            initial = prefill,
            submitLabel = "Save",
            onCancel = { showTopicActionsMenu(chat, topic, topics) },
        ) { typed ->
            val error = ForumTopicCreatePolicy.nameError(typed)
            if (error != null) {
                notify(error, true)
                promptRenameForumTopic(chat, topic, typed, topics)
            } else {
                val normalized = ForumTopicCreatePolicy.normalizeName(typed)
                telegramManager.renameForumTopic(chat.id, topic.topicId, normalized) { savedName, errorMsg ->
                    if (savedName == null || errorMsg != null) {
                        notify(errorMsg ?: "Could not rename topic", true)
                    } else {
                        if (ForumTopicMemory.remembered(activity, chat.id)?.topicId == topic.topicId) {
                            ForumTopicMemory.remember(activity, chat.id, topic.topicId, savedName)
                        }
                        notify(
                            ForumTopicManagePolicy.actionToast(ForumTopicManagePolicy.TopicAction.RENAME, savedName),
                            false,
                        )
                        val updatedChat =
                            if (chat.activeTopicId == topic.topicId) {
                                chat.copy(activeTopicName = savedName)
                            } else {
                                chat
                            }
                        showForumTopicsMenu(updatedChat)
                    }
                }
            }
        }.show()
    }

    private fun toggleTopicClosed(
        chat: ChatModel,
        topic: ForumTopicModel,
    ) {
        telegramManager.toggleForumTopicClosed(chat.id, topic.topicId, topic.isClosed) { isNowClosed, errorMsg ->
            if (errorMsg != null) {
                notify(errorMsg, true)
            } else {
                notify(
                    ForumTopicManagePolicy.actionToast(
                        ForumTopicManagePolicy.TopicAction.TOGGLE_CLOSED,
                        topic.name,
                        isNowClosed,
                    ),
                    false,
                )
                showForumTopicsMenu(chat)
            }
        }
    }

    private fun toggleTopicPin(
        chat: ChatModel,
        topic: ForumTopicModel,
    ) {
        telegramManager.toggleForumTopicPin(chat.id, topic.topicId, topic.isPinned) { isNowPinned, errorMsg ->
            if (errorMsg != null) {
                notify(errorMsg, true)
            } else {
                notify(
                    ForumTopicManagePolicy.actionToast(
                        ForumTopicManagePolicy.TopicAction.TOGGLE_PIN,
                        topic.name,
                        isNowPinned,
                    ),
                    false,
                )
                showForumTopicsMenu(chat)
            }
        }
    }

    // Slices 567-569: explicit pick only; the
    // rows exist solely while the topic carries
    // unread poll votes / mentions / reactions
    // (see eligibleActions).
    private fun markTopicUnreadRead(
        chat: ChatModel,
        topic: ForumTopicModel,
        action: ForumTopicManagePolicy.TopicAction,
    ) {
        val clear: (Long, Long, (Boolean) -> Unit) -> Unit =
            when (action) {
                ForumTopicManagePolicy.TopicAction.MARK_MENTIONS_READ ->
                    telegramManager::readAllForumTopicMentions
                ForumTopicManagePolicy.TopicAction.MARK_REACTIONS_READ ->
                    telegramManager::readAllForumTopicReactions
                else -> telegramManager::readAllForumTopicPollVotes
            }
        val failure =
            when (action) {
                ForumTopicManagePolicy.TopicAction.MARK_MENTIONS_READ -> "Could not mark mentions read"
                ForumTopicManagePolicy.TopicAction.MARK_REACTIONS_READ -> "Could not mark reactions read"
                else -> "Could not mark poll votes read"
            }
        clear(chat.id, topic.topicId) { ok ->
            if (ok) {
                notify(ForumTopicManagePolicy.actionToast(action, topic.name), false)
            } else {
                notify(failure, true)
            }
            showForumTopicsMenu(chat)
        }
    }

    private fun confirmDeleteForumTopic(
        chat: ChatModel,
        topic: ForumTopicModel,
    ) {
        val copy = ForumTopicManagePolicy.deletePromptCopy(topic.name)
        val spec =
            DeletionPromptSpec(
                title = copy.title,
                message = copy.message,
                confirmLabel = copy.confirmLabel,
                cancelLabel = "Cancel",
                scopes =
                    listOf(
                        DeletionScopeOption(
                            label = copy.scopeLabel,
                            description = copy.scopeDescription,
                            revoke = true,
                        ),
                    ),
                defaultScopeIndex = 0,
            )
        DestructiveActionDialog(
            context = activity,
            spec = spec,
            onConfirm = {
                telegramManager.deleteForumTopic(chat.id, topic.topicId) { deleted, errorMsg ->
                    if (!deleted || errorMsg != null) {
                        notify(errorMsg ?: "Could not delete topic", true)
                    } else {
                        val rememberedId = ForumTopicMemory.remembered(activity, chat.id)?.topicId
                        val cleanup =
                            ForumTopicManagePolicy.cleanupAfterDelete(
                                activeTopicId = chat.activeTopicId,
                                rememberedTopicId = rememberedId,
                                deletedTopicId = topic.topicId,
                            )
                        if (cleanup.forgetRemembered) {
                            ForumTopicMemory.forget(activity, chat.id)
                        }
                        notify(
                            ForumTopicManagePolicy.actionToast(
                                ForumTopicManagePolicy.TopicAction.DELETE,
                                topic.name,
                            ),
                            false,
                        )
                        val updatedChat =
                            if (cleanup.nextActiveTopicId == ForumTopicNavPolicy.ALL_TOPICS_ID) {
                                chat.copy(activeTopicId = ForumTopicNavPolicy.ALL_TOPICS_ID, activeTopicName = "")
                            } else {
                                chat
                            }
                        showForumTopicsMenu(updatedChat)
                    }
                }
            },
        ).show()
    }
}
