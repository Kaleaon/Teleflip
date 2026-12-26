package com.teleflip.app.ui

import com.teleflip.app.model.ChatListTarget
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType

/** Computed smart labels and toggle directions for the batch Actions menu. */
data class BatchActionState(
    val shouldPin: Boolean,
    val pinLabel: String,
    val shouldMute: Boolean,
    val muteLabel: String,
    val shouldMarkRead: Boolean,
    val readUnreadLabel: String,
    val shouldArchive: Boolean,
    val archiveLabel: String,
    val folderLabel: String,
    val deleteLabel: String,
)

/**
 * Pure policy helpers for inline chat-list multi-selection: smart toggle
 * labels (Pin/Unpin, Mute/Unmute, Read/Unread, Archive/Unarchive),
 * batch delete confirmation specs, selection pruning, accessibility
 * announcements, and batch result summaries.
 */
object ChatListSelectionPolicy {
    const val DEFAULT_HINT_TEXT = "# Next unread  ·  Options: Mark all read"
    const val SELECTION_HINT_TEXT = "1–9 / OK: Toggle · LSK: Actions · RSK: Cancel"
    const val DEFAULT_APP_TITLE = "TeleFlip"

    fun headerTitle(selectedCount: Int): String = "$selectedCount selected"

    fun toggleAnnouncement(
        chatTitle: String,
        isNowSelected: Boolean,
        totalSelected: Int,
    ): String {
        val verb = if (isNowSelected) "Selected" else "Deselected"
        return "$verb $chatTitle, $totalSelected selected"
    }

    fun pruneSelection(
        selectedIds: Set<Long>,
        visibleChats: List<ChatModel>,
    ): LinkedHashSet<Long> {
        if (selectedIds.isEmpty()) return linkedSetOf()
        val visibleIds = visibleChats.mapTo(HashSet(visibleChats.size)) { it.id }
        val pruned = linkedSetOf<Long>()
        for (id in selectedIds) {
            if (id in visibleIds) {
                pruned.add(id)
            }
        }
        return pruned
    }

    fun isPinnedInTarget(
        chat: ChatModel,
        target: ChatListTarget,
    ): Boolean =
        when (target) {
            is ChatListTarget.Main, is ChatListTarget.Archive -> chat.isPinned
            is ChatListTarget.Folder -> chat.folderPositions[target.folderId]?.isPinned == true
        }

    fun shouldArchive(selectedChats: List<ChatModel>): Boolean = selectedChats.any { !it.isArchived }

    fun batchActionState(
        selectedChats: List<ChatModel>,
        target: ChatListTarget,
    ): BatchActionState {
        val count = selectedChats.size
        val pin = selectedChats.any { !isPinnedInTarget(it, target) }
        val mute = selectedChats.any { !it.isMuted }
        val markRead = selectedChats.any { UnreadJumpPolicy.isUnread(it) }
        val archive = shouldArchive(selectedChats)
        return BatchActionState(
            shouldPin = pin,
            pinLabel = if (pin) "📌 Pin ($count)" else "📌 Unpin ($count)",
            shouldMute = mute,
            muteLabel = if (mute) "🔇 Mute ($count)" else "🔔 Unmute ($count)",
            shouldMarkRead = markRead,
            readUnreadLabel = if (markRead) "✓✓ Mark Read ($count)" else "● Mark Unread ($count)",
            shouldArchive = archive,
            archiveLabel = if (archive) "📦 Archive ($count)" else "📤 Unarchive ($count)",
            folderLabel = "📁 Assign to Folder ($count)...",
            deleteLabel = "🗑️ Delete / Leave ($count)...",
        )
    }

    fun buildBatchDeleteSpec(selectedChats: List<ChatModel>): DeletionPromptSpec {
        val total = selectedChats.size
        val summary = formatChatTypeSummary(selectedChats)
        val hasGroupOrChannel =
            selectedChats.any { it.chatType == ChatType.GROUP || it.chatType == ChatType.CHANNEL }
        val verbTitle = if (hasGroupOrChannel) "Delete / Leave" else "Delete"
        val chatWord = if (total == 1) "chat" else "chats"
        val breakdown = if (summary.isNotBlank()) " ($summary)" else ""
        return DeletionPromptSpec(
            title = "$verbTitle $total $chatWord?",
            message =
                "$verbTitle $total selected $chatWord$breakdown? " +
                    "Direct and secret chats will be deleted; groups and channels will be left.",
            confirmLabel = "$verbTitle ($total)",
            cancelLabel = "Cancel",
            scopes =
                listOf(
                    DeletionScopeOption(
                        label = "$verbTitle only for me",
                        description = "Removes selected chats from your list and leaves selected groups/channels.",
                        revoke = false,
                        deleteForAllMembers = false,
                    ),
                ),
            defaultScopeIndex = 0,
        )
    }

    fun formatChatTypeSummary(chats: List<ChatModel>): String {
        val secretCount = chats.count { it.isSecretChat }
        val directCount = chats.count { !it.isSecretChat && (it.chatType == ChatType.DIRECT || it.chatType == ChatType.BOT) }
        val groupCount = chats.count { !it.isSecretChat && it.chatType == ChatType.GROUP }
        val channelCount = chats.count { !it.isSecretChat && it.chatType == ChatType.CHANNEL }
        val parts = mutableListOf<String>()
        if (directCount > 0) parts.add("$directCount ${if (directCount == 1) "direct chat" else "direct chats"}")
        if (groupCount > 0) parts.add("$groupCount ${if (groupCount == 1) "group" else "groups"}")
        if (channelCount > 0) parts.add("$channelCount ${if (channelCount == 1) "channel" else "channels"}")
        if (secretCount > 0) parts.add("$secretCount ${if (secretCount == 1) "secret chat" else "secret chats"}")
        return parts.joinToString(", ")
    }

    fun formatBatchResult(
        pastTenseVerb: String,
        presentVerb: String,
        succeeded: Int,
        failed: Int,
        firstError: String? = null,
    ): String {
        val total = succeeded + failed
        val chatWord = if (succeeded == 1) "chat" else "chats"
        val reasonSuffix = firstError?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        return when {
            failed <= 0 -> "$pastTenseVerb $succeeded $chatWord"
            succeeded <= 0 -> "Could not $presentVerb ${if (total == 1) "chat" else "chats"}$reasonSuffix"
            else -> "$pastTenseVerb $succeeded of $total chats$reasonSuffix"
        }
    }
}
