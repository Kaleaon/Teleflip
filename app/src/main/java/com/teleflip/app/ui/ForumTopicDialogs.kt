package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ForumTopicCreatePolicy
import com.teleflip.app.model.ForumTopicGatePolicy
import com.teleflip.app.model.ForumTopicModel
import com.teleflip.app.model.ForumTopicNavPolicy
import com.teleflip.app.model.ForumTopicRecallPolicy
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
            if (visibleTopics.isNotEmpty()) {
                options.add(
                    MenuOption(options.size + 1, ForumTopicRecallPolicy.pinMenuLabel()) {
                        showForumTopicPinMenu(chat, visibleTopics)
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
                MenuOption(options.size + 1, "➕ Create New Topic Thread") {
                    promptNewForumTopicName(chat)
                },
            )
            OptionsMenuDialog(activity, "🧵 Forum Topics (${chat.title})", options).show()
        }
    }

    /**
     * Create-topic flow (slice 5): type a name on the keypad,
     * pick an icon colour, then create. The old row silently
     * used the compose draft or invented "Discussion #N".
     */
    private fun promptNewForumTopicName(chat: ChatModel) {
        KeypadTextDialog(
            activity,
            "Name for the new topic",
            submitLabel = "Next",
        ) { typed ->
            val error = ForumTopicCreatePolicy.nameError(typed)
            if (error != null) {
                notify(error, true)
                promptNewForumTopicName(chat)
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
        OptionsMenuDialog(activity, ForumTopicCreatePolicy.colourMenuTitle(name), options).show()
    }

    /** Pin/unpin submenu: one row per topic, then back to the list. */
    private fun showForumTopicPinMenu(
        chat: ChatModel,
        topics: List<ForumTopicModel>,
    ) {
        val options = mutableListOf<MenuOption>()
        topics.forEach { topic ->
            options.add(
                MenuOption(options.size + 1, ForumTopicRecallPolicy.pinToggleLabel(topic)) {
                    telegramManager.toggleForumTopicPin(chat.id, topic.topicId, topic.isPinned) { isNowPinned, errorMsg ->
                        if (errorMsg != null) {
                            notify(errorMsg, false)
                        } else {
                            val actionStr = if (isNowPinned) "Pinned" else "Unpinned"
                            notify("$actionStr topic: ${topic.name}", false)
                            showForumTopicsMenu(chat)
                        }
                    }
                },
            )
        }
        OptionsMenuDialog(activity, ForumTopicRecallPolicy.pinMenuLabel(), options).show()
    }
}
