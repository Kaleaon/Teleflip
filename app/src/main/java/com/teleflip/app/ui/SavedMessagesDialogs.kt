// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.SavedMessagesFilter
import com.teleflip.app.model.SavedMessagesPolicy
import com.teleflip.app.model.SavedMessagesTagModel
import com.teleflip.app.model.SavedMessagesTopicModel
import com.teleflip.app.model.UiText
import com.teleflip.app.storage.SavedMessagesMemory
import com.teleflip.app.telegram.ReactionMapper
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** Host seam for [SavedMessagesDialogs]: opening/refreshing Saved Messages stays in MainActivity. */
interface SavedMessagesHost {
    fun openConversation(
        chat: ChatModel,
        forceConversation: Boolean = false,
    )

    fun refreshActiveSavedMessagesUI(chat: ChatModel)
}

/**
 * Keypad-first Saved Messages hub, tag filter picker, tag label editor,
 * pin/unpin topic submenu, and active filter banner menu.
 */
class SavedMessagesDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val host: SavedMessagesHost,
) {
    fun showSavedMessagesHub(
        chat: ChatModel,
        statusNotice: String? = null,
    ) {
        commitInputEngines()
        val savedChat = chat.copy(title = "Saved Messages", isSavedMessages = true)
        var currentNotice = statusNotice
        val initialTopics = telegramManager.savedMessagesTopics.value
        val initialTags = telegramManager.savedMessagesTags.value[SavedMessagesPolicy.ALL_SAVED_TOPIC_ID].orEmpty()
        val initialCount = formatTopicCount(telegramManager.savedMessagesTopicCount.value, initialTopics.size)

        val dialog =
            SavedMessagesHubDialog(
                context = activity,
                items = buildHubRows(savedChat, initialTopics, initialTags),
                totalCountLabel = initialCount,
                statusMessage = currentNotice,
                onOptions = { showHubOptionsMenu(savedChat) },
            )

        val syncJob =
            activity.lifecycleScope.launch {
                combine(
                    telegramManager.savedMessagesTopics,
                    telegramManager.savedMessagesTags,
                    telegramManager.savedMessagesTopicCount,
                ) { topics, tagsMap, count ->
                    Triple(topics, tagsMap[SavedMessagesPolicy.ALL_SAVED_TOPIC_ID].orEmpty(), count)
                }
                    .distinctUntilChanged()
                    .conflate()
                    .collect { (topics, tags, count) ->
                        dialog.updateContent(
                            newItems = buildHubRows(savedChat, topics, tags),
                            newCountLabel = formatTopicCount(count, topics.size),
                            newStatus = currentNotice,
                        )
                        delay(HUB_SYNC_THROTTLE_MS)
                    }
            }
        dialog.setOnDismissListener { syncJob.cancel() }
        dialog.show()

        telegramManager.loadSavedMessagesTopics { _, error ->
            if (error != null && dialog.isShowing) {
                currentNotice = error
                dialog.updateContent(
                    newItems = buildHubRows(savedChat, telegramManager.savedMessagesTopics.value, telegramManager.savedMessagesTags.value[0L].orEmpty()),
                    newStatus = currentNotice,
                )
            }
        }
        telegramManager.loadSavedMessagesTags(SavedMessagesPolicy.ALL_SAVED_TOPIC_ID) { _, _ ->
            // Tags are optional for non-Premium accounts; topic hub stays usable.
        }
    }

    fun showTagFilterMenu(
        chat: ChatModel,
        topicId: Long = SavedMessagesPolicy.ALL_SAVED_TOPIC_ID,
        topicTitle: String = "",
    ) {
        commitInputEngines()
        val savedChat = chat.copy(title = "Saved Messages", isSavedMessages = true)
        telegramManager.loadSavedMessagesTags(topicId) { tags, error ->
            if (activity.isFinishing || activity.isDestroyed) return@loadSavedMessagesTags
            if (error != null && SavedMessagesPolicy.isPremiumRequiredError(error)) {
                notify(SavedMessagesPolicy.premiumRequiredMessage(), true)
                return@loadSavedMessagesTags
            }
            val activeFilter = telegramManager.activeSavedMessagesFilter.value
            val options = mutableListOf<MenuOption>()
            if (activeFilter.isTagOrQueryActive) {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_saved_messages_dialogs_clear_tag_search_filter)) {
                        clearTagOrQueryFilter(savedChat)
                    },
                )
            }
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_saved_messages_dialogs_search_saved_messages_by_text)) {
                    promptSearchQuery(savedChat, topicId, topicTitle, activeFilter.tagKey, activeFilter.tagEmoji, activeFilter.tagLabel)
                },
            )
            tags.forEach { tag ->
                val isSelected = activeFilter.tagKey == tag.reactionKey
                options.add(
                    MenuOption(options.size + 1, SavedMessagesPolicy.tagRowLabel(tag, isSelected)) {
                        applyTagFilter(savedChat, topicId, topicTitle, tag, query = "")
                    },
                )
            }
            if (tags.isNotEmpty()) {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_saved_messages_dialogs_rename_a_tag_label)) {
                        showRenameTagPicker(savedChat, tags, topicId, topicTitle)
                    },
                )
            } else if (error != null) {
                notify(error, true)
            } else {
                notify("No Saved Messages tags yet. Tag a message from Message Options.", false)
            }
            val title =
                if (topicId != 0L && topicTitle.isNotBlank()) {
                    "🏷 Tags in $topicTitle"
                } else {
                    "🏷 Filter Saved Messages by Tag"
                }
            OptionsMenuDialog(activity, title, options).show()
        }
    }

    fun showActiveFilterBannerMenu(chat: ChatModel) {
        commitInputEngines()
        val savedChat = chat.copy(title = "Saved Messages", isSavedMessages = true)
        val active = telegramManager.activeSavedMessagesFilter.value
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_saved_messages_dialogs_switch_tag_filter)) {
                    showTagFilterMenu(savedChat, active.topicId, active.topicTitle)
                },
                MenuOption(2, UiText.resource(R.string.menu_saved_messages_dialogs_search_text_with_current_filter)) {
                    promptSearchQuery(savedChat, active.topicId, active.topicTitle, active.tagKey, active.tagEmoji, active.tagLabel)
                },
                MenuOption(3, UiText.resource(R.string.menu_saved_messages_dialogs_clear_filter)) {
                    clearTagOrQueryFilter(savedChat)
                },
                MenuOption(4, UiText.resource(R.string.menu_saved_messages_dialogs_open_saved_messages_hub)) {
                    showSavedMessagesHub(savedChat)
                },
            )
        OptionsMenuDialog(activity, "Saved Messages Filter", options).show()
    }

    fun showSavedMessageTagLabelPicker(
        chat: ChatModel,
        msg: MessageModel,
    ) {
        commitInputEngines()
        val chosenKeys = msg.reactions.filter { it.isChosen && it.key != ReactionMapper.PAID_KEY }.map { it.key }
        if (chosenKeys.isEmpty()) {
            notify("Add a reaction tag to this message first, then set its label.", false)
            return
        }
        val knownTags =
            telegramManager.savedMessagesTags.value[SavedMessagesPolicy.ALL_SAVED_TOPIC_ID].orEmpty()
                .associateBy { it.reactionKey }
        val tagModels =
            chosenKeys.map { key ->
                knownTags[key] ?: SavedMessagesTagModel(
                    reactionKey = key,
                    emoji = ReactionMapper.displaySymbol(key) ?: key,
                )
            }
        if (tagModels.size == 1) {
            promptRenameTagLabel(chat, tagModels.first())
        } else {
            val options =
                tagModels.mapIndexed { idx, tag ->
                    MenuOption(idx + 1, SavedMessagesPolicy.tagRowLabel(tag)) {
                        promptRenameTagLabel(chat, tag)
                    }
                }
            OptionsMenuDialog(activity, "✏️ Choose Tag to Label", options).show()
        }
    }

    fun clearTagOrQueryFilter(chat: ChatModel) {
        val savedChat = chat.copy(title = "Saved Messages", isSavedMessages = true)
        val remaining = telegramManager.clearSavedMessagesTagAndQueryFilter()
        if (remaining.isTopicActive) {
            telegramManager.loadSavedMessagesTopicHistory(remaining.topicId)
        } else {
            telegramManager.loadMessages(savedChat.id)
        }
        host.refreshActiveSavedMessagesUI(savedChat)
    }

    private fun buildHubRows(
        chat: ChatModel,
        topics: List<SavedMessagesTopicModel>,
        tags: List<SavedMessagesTagModel>,
    ): List<SavedHubRow> {
        val rows = mutableListOf<SavedHubRow>()
        val allSubtitle =
            if (topics.isNotEmpty()) {
                "Chronological view · ${topics.size} topics"
            } else {
                "Chronological view"
            }
        rows.add(
            SavedHubRow(
                id = "all",
                title = "All Saved Messages",
                subtitle = allSubtitle,
                action = { openAllSavedMessages(chat) },
            ),
        )
        rows.add(
            SavedHubRow(
                id = "tags",
                title = "Filter by Tag",
                subtitle = SavedMessagesPolicy.tagPreviewSummary(tags),
                action = { showTagFilterMenu(chat) },
            ),
        )
        topics.forEach { topic ->
            rows.add(
                SavedHubRow(
                    id = "topic_${topic.topicId}",
                    title = SavedMessagesPolicy.hubTopicTitle(topic),
                    subtitle = SavedMessagesPolicy.hubTopicSubtitle(topic),
                    action = { openSavedMessagesTopic(chat, topic) },
                ),
            )
        }
        if (topics.isNotEmpty()) {
            rows.add(
                SavedHubRow(
                    id = "pin_submenu",
                    title = "Pin or Unpin Topic",
                    action = { showPinTopicMenu(chat, topics) },
                ),
            )
        }
        return rows
    }

    private fun showHubOptionsMenu(chat: ChatModel) {
        val topics = telegramManager.savedMessagesTopics.value
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_saved_messages_dialogs_refresh_topics_tags)) {
                showSavedMessagesHub(chat)
            },
        )
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_saved_messages_dialogs_filter_by_tag)) {
                showTagFilterMenu(chat)
            },
        )
        if (topics.isNotEmpty()) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_saved_messages_dialogs_pin_or_unpin_topic)) {
                    showPinTopicMenu(chat, topics)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_saved_messages_dialogs_open_all_saved_messages)) {
                openAllSavedMessages(chat)
            },
        )
        OptionsMenuDialog(activity, "Saved Messages Options", options).show()
    }

    private fun openAllSavedMessages(chat: ChatModel) {
        SavedMessagesMemory.rememberAll(activity)
        telegramManager.clearActiveSavedMessagesFilter()
        host.openConversation(chat, forceConversation = true)
    }

    private fun openSavedMessagesTopic(
        chat: ChatModel,
        topic: SavedMessagesTopicModel,
    ) {
        SavedMessagesMemory.rememberTopic(activity, topic.topicId, topic.title)
        telegramManager.setActiveSavedMessagesFilter(
            SavedMessagesFilter(
                topicId = topic.topicId,
                topicTitle = topic.title,
            ),
        )
        telegramManager.loadSavedMessagesTopicHistory(topic.topicId)
        host.openConversation(chat, forceConversation = true)
    }

    private fun applyTagFilter(
        chat: ChatModel,
        topicId: Long,
        topicTitle: String,
        tag: SavedMessagesTagModel,
        query: String,
    ) {
        val filter =
            SavedMessagesFilter(
                topicId = topicId,
                topicTitle = topicTitle,
                tagKey = tag.reactionKey,
                tagEmoji = tag.emoji,
                tagLabel = tag.label,
                query = query,
            )
        telegramManager.setActiveSavedMessagesFilter(filter)
        telegramManager.searchSavedMessages(
            topicId = topicId,
            tagKey = tag.reactionKey,
            query = query,
        ) { _, _, error ->
            if (error != null) {
                notify(error, true)
            }
        }
        host.openConversation(chat, forceConversation = true)
    }

    private fun promptSearchQuery(
        chat: ChatModel,
        topicId: Long,
        topicTitle: String,
        tagKey: String?,
        tagEmoji: String,
        tagLabel: String,
    ) {
        KeypadTextDialog(
            activity,
            "Search Saved Messages",
            submitLabel = "Search",
        ) { typed ->
            val trimmed = typed.trim()
            if (trimmed.isEmpty() && tagKey.isNullOrBlank()) {
                notify("Enter a search query or pick a tag", true)
            } else {
                val filter =
                    SavedMessagesFilter(
                        topicId = topicId,
                        topicTitle = topicTitle,
                        tagKey = tagKey,
                        tagEmoji = tagEmoji,
                        tagLabel = tagLabel,
                        query = trimmed,
                    )
                telegramManager.setActiveSavedMessagesFilter(filter)
                telegramManager.searchSavedMessages(
                    topicId = topicId,
                    tagKey = tagKey,
                    query = trimmed,
                ) { _, _, error ->
                    if (error != null) {
                        notify(error, true)
                    }
                }
                host.openConversation(chat, forceConversation = true)
            }
        }.show()
    }

    private fun showPinTopicMenu(
        chat: ChatModel,
        topics: List<SavedMessagesTopicModel>,
    ) {
        val options =
            topics.mapIndexed { idx, topic ->
                val label = if (topic.isPinned) "📌 Unpin '${topic.title}'" else "📌 Pin '${topic.title}'"
                MenuOption(idx + 1, label) {
                    telegramManager.toggleSavedMessagesTopicPin(topic.topicId, topic.isPinned) { isNowPinned, error ->
                        if (activity.isFinishing || activity.isDestroyed) return@toggleSavedMessagesTopicPin
                        if (error != null) {
                            notify(error, true)
                        } else {
                            val action = if (isNowPinned) "Pinned" else "Unpinned"
                            notify("$action '${topic.title}'", false)
                        }
                        showSavedMessagesHub(chat)
                    }
                }
            }
        OptionsMenuDialog(activity, "📌 Pin or Unpin Topic", options).show()
    }

    private fun showRenameTagPicker(
        chat: ChatModel,
        tags: List<SavedMessagesTagModel>,
        topicId: Long,
        topicTitle: String,
    ) {
        val options =
            tags.mapIndexed { idx, tag ->
                MenuOption(idx + 1, SavedMessagesPolicy.tagRowLabel(tag)) {
                    promptRenameTagLabel(chat, tag) {
                        showTagFilterMenu(chat, topicId, topicTitle)
                    }
                }
            }
        OptionsMenuDialog(activity, "✏️ Rename Tag Label", options).show()
    }

    private fun promptRenameTagLabel(
        chat: ChatModel,
        tag: SavedMessagesTagModel,
        onComplete: (() -> Unit)? = null,
    ) {
        KeypadTextDialog(
            activity,
            "Label for ${tag.emoji} (max ${SavedMessagesPolicy.MAX_TAG_LABEL_LENGTH} chars, blank clears)",
            initial = tag.label,
            submitLabel = "Save",
        ) { typed ->
            telegramManager.setSavedMessagesTagLabel(tag.reactionKey, typed) { ok, error ->
                if (!ok) {
                    notify(error ?: "Could not update tag label", true)
                } else {
                    val clean = typed.trim().take(SavedMessagesPolicy.MAX_TAG_LABEL_LENGTH)
                    val msg = if (clean.isBlank()) "Cleared label for ${tag.emoji}" else "Labeled ${tag.emoji} as \"$clean\""
                    notify(msg, false)
                    host.refreshActiveSavedMessagesUI(chat)
                }
                onComplete?.invoke()
            }
        }.show()
    }

    private fun formatTopicCount(
        reportedCount: Int,
        loadedSize: Int,
    ): String {
        val count = maxOf(reportedCount, loadedSize)
        return if (count > 0) "$count" else ""
    }

    companion object {
        private const val HUB_SYNC_THROTTLE_MS = 80L
    }
}
