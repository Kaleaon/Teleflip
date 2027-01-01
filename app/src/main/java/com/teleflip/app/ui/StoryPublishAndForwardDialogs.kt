// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ContactModel
import com.teleflip.app.model.UiText
import com.teleflip.app.model.UserErrorFormatter
import com.teleflip.app.telegram.StorySummary
import com.teleflip.app.telegram.TelegramManager
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Seams for pre-post options, selected-users picker, story forwarding, and posted stories browsing. */
internal class StoryFeatureHost(
    val activity: AppCompatActivity,
    val telegramManager: TelegramManager,
    val notify: (String, Boolean) -> Unit,
    val showChatPickerDialog: (ChatPickerConfig) -> Unit,
    val openStoryListEntry: (Long, String, List<StorySummary.AlbumStoryChoice>, Int) -> Unit,
    val deleteStoryCacheFile: (String) -> Unit,
)

private data class StoryUserChoice(
    val userId: Long,
    val displayName: String,
    val subtitle: String = "",
)

/**
 * Numbered D-pad Post Story Options menu matching the approved Stitch layout:
 * Post story now, Expires in (6h / 12h / 24h / 48h), Who can see (including
 * Selected users), Pin to profile, and Protect content.
 */
internal fun showPostStoryOptionsMenu(
    host: StoryFeatureHost,
    filePath: String,
    kind: StorySummary.StoryKind,
    caption: String,
    initialOptions: StorySummary.PostOptions = StorySummary.PostOptions(),
) {
    var current = initialOptions
    var dialogRef: OptionsMenuDialog? = null

    fun submitPost() {
        if (current.privacy == StorySummary.PostPrivacy.SELECTED_USERS && current.selectedUserIds.isEmpty()) {
            host.notify("Select at least one person", true)
            return
        }
        dialogRef?.dismiss()
        host.notify("Posting story…", false)
        host.telegramManager.postStory(filePath, kind, caption, current) { posted, error ->
            if (posted) {
                host.notify("Story posted", false)
            } else {
                host.deleteStoryCacheFile(filePath)
                host.notify(UserErrorFormatter.formatCallbackError(error, "Could not post story."), true)
            }
        }
    }

    fun buildRows(): List<MenuOption> {
        val audienceSummary = formatAudienceValue(current)
        val audienceSubtitle = formatSelectedUsersSubtitle(host.telegramManager, current)
        return listOf(
            MenuOption(
                id = 1,
                title = UiText.resource(R.string.menu_story_publish_post_now),
                centerSoftkeyLabel = "Select",
                action = { submitPost() },
            ),
            MenuOption(
                id = 2,
                title = UiText.resource(R.string.menu_story_publish_expires_in, current.periodLabel()),
                subtitle = "Cycle: 6h / 12h / 24h / 48h",
                centerSoftkeyLabel = "Toggle",
                action = {
                    current = current.nextPeriod()
                    dialogRef?.updateOptions(buildRows(), preserveFocus = true)
                },
            ),
            MenuOption(
                id = 3,
                title = UiText.resource(R.string.menu_story_publish_who_can_see, audienceSummary),
                subtitle = audienceSubtitle,
                centerSoftkeyLabel = "Select",
                action = {
                    dialogRef?.dismiss()
                    showPostAudiencePicker(
                        host = host,
                        current = current,
                        onChosen = { updated ->
                            showPostStoryOptionsMenu(host, filePath, kind, caption, updated)
                        },
                        onCancel = {
                            showPostStoryOptionsMenu(host, filePath, kind, caption, current)
                        },
                    )
                },
            ),
            MenuOption(
                id = 4,
                title = UiText.resource(R.string.menu_story_publish_pin_to_profile, if (current.isPostedToChatPage) "On" else "Off"),
                centerSoftkeyLabel = "Toggle",
                action = {
                    current = current.copy(isPostedToChatPage = !current.isPostedToChatPage)
                    dialogRef?.updateOptions(buildRows(), preserveFocus = true)
                },
            ),
            MenuOption(
                id = 5,
                title = UiText.resource(R.string.menu_story_publish_protect_content, if (current.protectContent) "On" else "Off"),
                subtitle = "Blocks screenshots and forwarding",
                centerSoftkeyLabel = "Toggle",
                action = {
                    current = current.copy(protectContent = !current.protectContent)
                    dialogRef?.updateOptions(buildRows(), preserveFocus = true)
                },
            ),
        )
    }

    val kindLabel = if (kind == StorySummary.StoryKind.VIDEO) "Video story" else "Photo story"
    val banner = if (caption.isNotBlank()) "$kindLabel · Caption added" else kindLabel
    dialogRef =
        OptionsMenuDialog(
            context = host.activity,
            title = "Post Story Options",
            options = buildRows(),
            onCancel = { host.deleteStoryCacheFile(filePath) },
            dismissOnSelect = false,
            centerSoftkeyLabel = "Toggle",
            leftLabel = "Post",
            onLeft = { submitPost() },
        ).apply {
            subtitleBanner = banner
            secondaryHint = "Press 1-5 or D-pad to toggle"
            hintActionLabel = "Toggle"
        }
    dialogRef.show()
}

private fun showPostAudiencePicker(
    host: StoryFeatureHost,
    current: StorySummary.PostOptions,
    onChosen: (StorySummary.PostOptions) -> Unit,
    onCancel: () -> Unit,
) {
    val options =
        StorySummary.PostPrivacy.values().mapIndexed { idx, privacy ->
            val label = (if (current.privacy == privacy) "✓ " else "") + privacy.label
            MenuOption(idx + 1, label) {
                if (privacy == StorySummary.PostPrivacy.SELECTED_USERS) {
                    showStorySelectedUsersPicker(
                        host = host,
                        initialSelectedIds = current.selectedUserIds,
                        onSelected = { chosenIds ->
                            onChosen(current.copy(privacy = privacy, selectedUserIds = chosenIds))
                        },
                        onCancel = onCancel,
                    )
                } else {
                    onChosen(current.copy(privacy = privacy))
                }
            }
        }
    OptionsMenuDialog(host.activity, "Who can see this story?", options, onCancel = onCancel).show()
}

/** D-pad multi-select user picker for [StorySummary.PostPrivacy.SELECTED_USERS]. */
internal fun showStorySelectedUsersPicker(
    host: StoryFeatureHost,
    initialSelectedIds: List<Long>,
    onSelected: (List<Long>) -> Unit,
    onCancel: (() -> Unit)? = null,
) {
    val candidates = collectStoryUserChoices(host.telegramManager)
    if (candidates.isNotEmpty()) {
        renderStorySelectedUsersPicker(host, candidates, initialSelectedIds, onSelected, onCancel)
        return
    }
    host.notify("Loading contacts...", false)
    host.telegramManager.loadContacts { loaded ->
        host.activity.runOnUiThread {
            if (host.activity.isFinishing || host.activity.isDestroyed) return@runOnUiThread
            val refreshed = collectStoryUserChoices(host.telegramManager, loaded)
            if (refreshed.isEmpty()) {
                host.notify("No contacts available to select", true)
                onCancel?.invoke()
            } else {
                renderStorySelectedUsersPicker(host, refreshed, initialSelectedIds, onSelected, onCancel)
            }
        }
    }
}

private fun renderStorySelectedUsersPicker(
    host: StoryFeatureHost,
    candidates: List<StoryUserChoice>,
    initialSelectedIds: List<Long>,
    onSelected: (List<Long>) -> Unit,
    onCancel: (() -> Unit)?,
) {
    val selected = LinkedHashSet<Long>(initialSelectedIds)
    var dialogRef: OptionsMenuDialog? = null

    fun confirm() {
        if (selected.isEmpty()) {
            host.notify("Select at least one person", true)
            return
        }
        dialogRef?.dismiss()
        onSelected(selected.toList())
    }

    fun buildRows(): List<MenuOption> {
        val rows = mutableListOf<MenuOption>()
        rows.add(
            MenuOption(
                id = 1,
                title = UiText.resource(R.string.menu_story_publish_confirm_selection, selected.size),
                centerSoftkeyLabel = "Select",
                action = { confirm() },
            ),
        )
        candidates.forEach { user ->
            val checked = user.userId in selected
            rows.add(
                MenuOption(
                    id = rows.size + 1,
                    title = UiText.resource(R.string.menu_story_publish_user_checkbox, if (checked) "[✓]" else "[ ]", user.displayName),
                    subtitle = user.subtitle,
                    centerSoftkeyLabel = "Toggle",
                    action = {
                        if (checked) selected.remove(user.userId) else selected.add(user.userId)
                        dialogRef?.updateOptions(buildRows(), preserveFocus = true)
                    },
                ),
            )
        }
        return rows
    }

    dialogRef =
        OptionsMenuDialog(
            context = host.activity,
            title = "👤 Selected users",
            options = buildRows(),
            onCancel = onCancel,
            dismissOnSelect = false,
            centerSoftkeyLabel = "Toggle",
            leftLabel = "Done",
            onLeft = { confirm() },
        )
    dialogRef.show()
}

private fun collectStoryUserChoices(
    telegramManager: TelegramManager,
    loadedContacts: List<ContactModel>? = null,
): List<StoryUserChoice> {
    val selfId = runCatching { telegramManager.currentUser.value?.userId }.getOrNull() ?: 0L
    val byId = LinkedHashMap<Long, StoryUserChoice>()
    val contacts = loadedContacts ?: runCatching { telegramManager.contacts.value }.getOrNull().orEmpty()
    addContactUserChoices(byId, contacts, selfId)
    val chats = runCatching { telegramManager.chats.value }.getOrNull().orEmpty()
    addDirectChatUserChoices(byId, telegramManager, chats, selfId)
    return byId.values.sortedBy { it.displayName.lowercase() }
}

private fun addContactUserChoices(
    byId: MutableMap<Long, StoryUserChoice>,
    contacts: List<ContactModel>,
    selfId: Long,
) {
    contacts.forEach { contact ->
        if (contact.userId <= 0L || contact.userId == selfId) return@forEach
        val fullName = "${contact.firstName} ${contact.lastName}".trim()
        val name = fullName.ifBlank { contact.username.ifBlank { "User ${contact.userId}" } }
        val handle = contact.username.trim().takeIf { it.isNotEmpty() }?.let { "@${it.removePrefix("@")}" }
        byId[contact.userId] = StoryUserChoice(contact.userId, name, handle ?: contact.phoneNumber.trim())
    }
}

private fun addDirectChatUserChoices(
    byId: MutableMap<Long, StoryUserChoice>,
    telegramManager: TelegramManager,
    chats: List<ChatModel>,
    selfId: Long,
) {
    chats.forEach { chat ->
        if (chat.chatType != ChatType.DIRECT || chat.isSecretChat || chat.isSavedMessages) return@forEach
        val userId = runCatching { telegramManager.getDirectChatUserId(chat.id) }.getOrNull() ?: chat.id
        if (userId > 0L && userId != selfId && userId !in byId) {
            byId[userId] = StoryUserChoice(userId, chat.title.ifBlank { "User $userId" })
        }
    }
}

/** Post-publish story privacy menu with Selected users support. */
internal fun showStoryPrivacyEditDialog(
    host: StoryFeatureHost,
    storyId: Int,
    detail: StorySummary.StoryDetail,
    onDetailUpdated: (StorySummary.StoryDetail) -> Unit,
) {
    val options =
        StorySummary.PostPrivacy.values().mapIndexed { idx, privacy ->
            val label = (if (detail.privacy == privacy) "✓ " else "") + privacy.label
            MenuOption(idx + 1, label) {
                if (privacy == StorySummary.PostPrivacy.SELECTED_USERS) {
                    showStorySelectedUsersPicker(
                        host = host,
                        initialSelectedIds = detail.privacySelectedUserIds,
                        onSelected = { chosenIds ->
                            applyStoryPrivacyEdit(host, storyId, detail, privacy, emptyList(), chosenIds, onDetailUpdated)
                        },
                    )
                } else {
                    val except = if (privacy == StorySummary.PostPrivacy.CLOSE_FRIENDS) emptyList() else detail.privacyExceptUserIds
                    applyStoryPrivacyEdit(host, storyId, detail, privacy, except, emptyList(), onDetailUpdated)
                }
            }
        }
    OptionsMenuDialog(host.activity, "Who can see this story?", options).show()
}

private fun applyStoryPrivacyEdit(
    host: StoryFeatureHost,
    storyId: Int,
    detail: StorySummary.StoryDetail,
    privacy: StorySummary.PostPrivacy,
    exceptUserIds: List<Long>,
    selectedUserIds: List<Long>,
    onDetailUpdated: (StorySummary.StoryDetail) -> Unit,
) {
    host.telegramManager.setStoryPrivacy(storyId, privacy, exceptUserIds, selectedUserIds) { ok, error ->
        if (ok) {
            onDetailUpdated(
                detail.copy(
                    privacy = privacy,
                    privacyExceptUserIds = exceptUserIds,
                    privacySelectedUserIds = selectedUserIds,
                    privacyLabel = privacy.viewerLabel(exceptUserIds.size, selectedUserIds.size),
                ),
            )
            val suffix = if (privacy == StorySummary.PostPrivacy.SELECTED_USERS) " (${selectedUserIds.size})" else ""
            host.notify("Story privacy: ${privacy.label}$suffix", false)
        } else {
            host.notify(UserErrorFormatter.formatCallbackError(error, "Could not change story privacy."), true)
        }
    }
}

private fun formatAudienceValue(options: StorySummary.PostOptions): String =
    when (options.privacy) {
        StorySummary.PostPrivacy.EVERYONE -> "Everyone"
        StorySummary.PostPrivacy.CONTACTS -> "My contacts"
        StorySummary.PostPrivacy.CLOSE_FRIENDS -> "Close friends"
        StorySummary.PostPrivacy.SELECTED_USERS ->
            if (options.selectedUserIds.isEmpty()) "Selected" else "Selected (${options.selectedUserIds.size})"
    }

private fun formatSelectedUsersSubtitle(
    telegramManager: TelegramManager,
    options: StorySummary.PostOptions,
): String {
    if (options.privacy != StorySummary.PostPrivacy.SELECTED_USERS) return ""
    if (options.selectedUserIds.isEmpty()) return "Choose who can view this story"
    val nameById = collectStoryUserChoices(telegramManager).associate { it.userId to it.displayName }
    val names = options.selectedUserIds.mapNotNull { id -> nameById[id]?.substringBefore(" ") }
    return if (names.isEmpty()) {
        "${options.selectedUserIds.size} selected"
    } else {
        names.take(3).joinToString(", ") + if (names.size > 3) " +${names.size - 3}" else ""
    }
}

/** Forward an eligible story to one or more chats via the shared [ChatPickerDialog]. */
internal fun showForwardStoryDialog(
    host: StoryFeatureHost,
    storyPosterChatId: Long,
    storyId: Int,
) {
    val targetChats = runCatching { host.telegramManager.chats.value }.getOrNull().orEmpty().filter { !it.isSecretChat }
    if (targetChats.isEmpty()) {
        host.notify("No chats available to forward to", false)
        return
    }
    host.showChatPickerDialog(
        ChatPickerConfig(
            title = "Forward Story To...",
            chats = targetChats,
            confirmLabel = "Next",
            excludeSecretChats = true,
            onChatsChosen = { selected ->
                ForwardComposeDialog(
                    context = host.activity,
                    config =
                        ForwardComposeConfig(
                            targetChats = selected,
                            payloadSummary = "Story",
                            showSenderToggle = false,
                            showCaptionToggle = false,
                            onSend = { result ->
                                fanOutForwardStory(host, storyPosterChatId, storyId, selected, result.comment)
                            },
                        ),
                ).show()
            },
        ),
    )
}

private fun fanOutForwardStory(
    host: StoryFeatureHost,
    storyPosterChatId: Long,
    storyId: Int,
    targetChats: List<ChatModel>,
    comment: String = "",
) {
    if (targetChats.isEmpty()) return
    val trimmedComment = ForwardComposeDialog.normalizeComment(comment)
    val remaining = AtomicInteger(targetChats.size)
    val succeeded = AtomicInteger(0)
    val failed = AtomicInteger(0)
    val commentFailed = AtomicInteger(0)
    val lastError = AtomicReference<String?>(null)
    targetChats.forEach { targetChat ->
        val dispatchForward = {
            host.telegramManager.forwardStory(targetChat.id, storyPosterChatId, storyId) { ok, error ->
                if (ok) {
                    succeeded.incrementAndGet()
                } else {
                    failed.incrementAndGet()
                    if (!error.isNullOrBlank()) lastError.set(error)
                }
                if (remaining.decrementAndGet() == 0) {
                    host.activity.runOnUiThread {
                        if (host.activity.isFinishing || host.activity.isDestroyed) return@runOnUiThread
                        val (label, isError) =
                            formatStoryForwardSummary(
                                targetChats = targetChats,
                                succeeded = succeeded.get(),
                                failed = failed.get(),
                                lastError = lastError.get(),
                                commentFailed = commentFailed.get(),
                            )
                        host.notify(label, isError)
                    }
                }
            }
        }
        if (trimmedComment.isNotEmpty()) {
            host.telegramManager.sendForwardComment(targetChat.id, trimmedComment) { commentOk, _ ->
                if (!commentOk) commentFailed.incrementAndGet()
                dispatchForward()
            }
        } else {
            dispatchForward()
        }
    }
}

internal fun formatStoryForwardSummary(
    targetChats: List<ChatModel>,
    succeeded: Int,
    failed: Int,
    lastError: String?,
    commentFailed: Int = 0,
): Pair<String, Boolean> {
    val (baseLabel, baseIsError) =
        when {
            targetChats.size == 1 && failed == 0 ->
                "Story forwarded to ${targetChats.first().title}" to false
            targetChats.size == 1 ->
                UserErrorFormatter.formatCallbackError(lastError, "Could not forward story.") to true
            failed == 0 ->
                "Story forwarded to $succeeded chats" to false
            succeeded == 0 ->
                UserErrorFormatter.formatCallbackError(lastError, "Could not forward story to $failed chats.") to true
            else ->
                "Story forwarded to $succeeded chats, $failed failed" to true
        }
    return appendForwardCommentFailureNote(baseLabel, baseIsError, targetChats.size, failed, commentFailed)
}

/** Paged profile posted-stories browser backed by [TdApi.GetChatPostedToChatPageStories]. */
internal fun showPostedStoriesPage(
    host: StoryFeatureHost,
    chatId: Long,
    chatTitle: String,
    loaded: List<StorySummary.AlbumStoryChoice> = emptyList(),
) {
    host.notify(if (loaded.isEmpty()) "Loading posted stories..." else "Loading more posted stories...", false)
    host.telegramManager.fetchPostedStories(chatId, loaded.lastOrNull()?.storyId ?: 0) { page, total, error ->
        if (host.activity.isFinishing || host.activity.isDestroyed) return@fetchPostedStories
        if (error != null) {
            return@fetchPostedStories host.notify(
                UserErrorFormatter.formatCallbackError(error, "Could not load posted stories."),
                true,
            )
        }
        val seen = loaded.map { it.storyId }.toSet()
        val entries = loaded + page.filter { it.storyId !in seen }
        if (entries.isEmpty()) return@fetchPostedStories host.notify("No posted stories", false)
        val now = (System.currentTimeMillis() / 1000).toInt()
        val shownTotal = maxOf(total, entries.size)
        val options =
            entries.mapIndexed { idx, entry ->
                MenuOption(idx + 1, entry.label(idx, shownTotal, now)) {
                    host.openStoryListEntry(chatId, chatTitle, entries, idx)
                }
            }.toMutableList()
        if (total > entries.size && entries.size > loaded.size) {
            options +=
                MenuOption(options.size + 1, UiText.resource(R.string.menu_stories_dialogs_load_more_stories_of, entries.size, total)) {
                    showPostedStoriesPage(host, chatId, chatTitle, entries)
                }
        }
        val header =
            if (total > entries.size) {
                "📖 $chatTitle — Posted Stories (${entries.size} of $total)"
            } else {
                "📖 $chatTitle — Posted Stories ($shownTotal)"
            }
        OptionsMenuDialog(host.activity, header, options).show()
    }
}
