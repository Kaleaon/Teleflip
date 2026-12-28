// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.drinkless.tdlib.TdApi

/**
 * Pure domain policy for Telegram chat folders: TDLib conversion,
 * server-authoritative membership and per-folder pinned ordering,
 * offline rule fallback, validation, and compact summaries for the
 * keypad folder manager dialog.
 */
@Suppress("TooManyFunctions")
object ChatFolderPolicy {
    const val MAX_FOLDER_TITLE_LENGTH = 12

    fun fromTdApi(
        folderId: Int,
        folder: TdApi.ChatFolder,
        fallbackTitle: String = "",
    ): ChatFolderModel {
        val title = folder.name?.text?.text?.trim().orEmpty().ifBlank { fallbackTitle }
        return ChatFolderModel(
            id = folderId,
            title = title,
            includedChatIds = folder.includedChatIds?.toSet() ?: emptySet(),
            excludedChatIds = folder.excludedChatIds?.toSet() ?: emptySet(),
            pinnedChatIds = folder.pinnedChatIds?.toList() ?: emptyList(),
            rules =
                ChatFolderRules(
                    includeContacts = folder.includeContacts,
                    includeNonContacts = folder.includeNonContacts,
                    includeGroups = folder.includeGroups,
                    includeChannels = folder.includeChannels,
                    includeBots = folder.includeBots,
                    excludeMuted = folder.excludeMuted,
                    excludeRead = folder.excludeRead,
                    excludeArchived = folder.excludeArchived,
                ),
            colorId = folder.colorId,
            iconName = folder.icon?.name.orEmpty(),
            isShareable = folder.isShareable,
        )
    }

    fun toTdApi(model: ChatFolderModel): TdApi.ChatFolder {
        val cleanTitle = model.title.trim()
        val pinned = model.pinnedChatIds.distinct()
        val included = (model.includedChatIds - model.excludedChatIds).toLongArray()
        val excluded = model.excludedChatIds.toLongArray()
        return TdApi.ChatFolder().apply {
            name = TdApi.ChatFolderName(TdApi.FormattedText(cleanTitle, emptyArray()), false)
            icon = if (model.iconName.isNotBlank()) TdApi.ChatFolderIcon(model.iconName) else null
            colorId = model.colorId
            isShareable = model.isShareable
            pinnedChatIds = pinned.toLongArray()
            includedChatIds = included
            excludedChatIds = excluded
            excludeMuted = model.rules.excludeMuted
            excludeRead = model.rules.excludeRead
            excludeArchived = model.rules.excludeArchived
            includeContacts = model.rules.includeContacts
            includeNonContacts = model.rules.includeNonContacts
            includeBots = model.rules.includeBots
            includeGroups = model.rules.includeGroups
            includeChannels = model.rules.includeChannels
        }
    }

    /**
     * Validates a folder before sending CreateChatFolder / EditChatFolder.
     * Returns null when valid, or a user-facing error message.
     */
    fun validateForSave(model: ChatFolderModel): String? {
        val cleanTitle = model.title.trim()
        if (cleanTitle.isEmpty()) {
            return "Enter a folder name"
        }
        if (cleanTitle.length > MAX_FOLDER_TITLE_LENGTH) {
            return "Folder name must be $MAX_FOLDER_TITLE_LENGTH characters or fewer"
        }
        val hasInclusion =
            model.rules.hasAnyCategoryInclusion() ||
                model.includedChatIds.isNotEmpty() ||
                model.pinnedChatIds.isNotEmpty()
        if (!hasInclusion) {
            return "Select at least one chat type or included chat"
        }
        return null
    }

    /**
     * Returns true when [chat] belongs to [folder].
     *
     * Precedence:
     * 1. Authoritative TDLib `ChatListFolder` position (`chat.folderPositions[folder.id]`).
     * 2. Authoritative server-returned folder chat list (`serverFolderChatIds`).
     * 3. Client-side rule evaluation (for offline cache / pre-sync state).
     */
    fun isChatInFolder(
        chat: ChatModel,
        folder: ChatFolderModel,
        serverFolderChatIds: List<Long> = emptyList(),
    ): Boolean =
        isChatInFolder(
            chat = chat,
            folder = folder,
            serverFolderChatIds = serverFolderChatIds.toSet(),
            pinnedChatIds = folder.pinnedChatIds.toSet(),
        )

    /**
     * Indexed overload of [isChatInFolder] accepting prebuilt [Set] lookups for
     * [serverFolderChatIds] and [pinnedChatIds] so batch callers avoid repeated
     * linear list scans while keeping identical three-tier precedence.
     */
    fun isChatInFolder(
        chat: ChatModel,
        folder: ChatFolderModel,
        serverFolderChatIds: Set<Long>,
        pinnedChatIds: Set<Long>,
    ): Boolean {
        val hasServerMatch =
            (chat.folderPositions[folder.id]?.order ?: 0L) > 0L ||
                chat.id in serverFolderChatIds ||
                chat.id in pinnedChatIds ||
                chat.id in folder.includedChatIds
        if (hasServerMatch) return true
        if (chat.id in folder.excludedChatIds) return false
        return if (folder.rules.hasAnyCategoryInclusion()) {
            folder.rules.matches(chat)
        } else {
            chat.folderName.equals(folder.title, ignoreCase = true) && !chat.isArchived
        }
    }

    /**
     * Filters and orders [allChats] for [folder] using TDLib's per-folder
     * pinned flag and list order. Maps each row's `isPinned` to its
     * folder-specific pin status so the list UI displays per-folder pins.
     */
    fun filterAndSortForFolder(
        allChats: List<ChatModel>,
        folder: ChatFolderModel,
        serverFolderChatIds: List<Long> = emptyList(),
    ): List<ChatModel> {
        val serverIndexById = indexIds(serverFolderChatIds)
        val pinnedIndexById = indexIds(folder.pinnedChatIds)
        val serverIdSet = serverIndexById.keys
        val pinnedIdSet = pinnedIndexById.keys

        fun pinnedInFolder(chat: ChatModel): Boolean {
            val pos = chat.folderPositions[folder.id]
            return if (pos != null) pos.isPinned else chat.id in pinnedIdSet
        }

        val matching = allChats.filter { isChatInFolder(it, folder, serverIdSet, pinnedIdSet) }
        val sorted =
            matching.sortedWith(
                compareByDescending<ChatModel> { pinnedInFolder(it) }
                    .thenByDescending { it.folderPositions[folder.id]?.order ?: 0L }
                    .thenBy { pinnedIndexById[it.id] ?: Int.MAX_VALUE }
                    .thenBy { serverIndexById[it.id] ?: Int.MAX_VALUE }
                    .thenByDescending { it.order }
                    .thenByDescending { it.lastMessageDate }
                    .thenByDescending { it.lastMessageId },
            )

        return sorted.map { chat ->
            chat.copy(isPinned = pinnedInFolder(chat))
        }
    }

    /**
     * Batch filter for the Folders overview tab. Returns every chat in [allChats]
     * that has a non-blank local [ChatModel.folderName] or belongs to at least one
     * folder in [folders], indexing server, pinned, and included IDs once per call.
     */
    fun filterForFoldersOverview(
        allChats: List<ChatModel>,
        folders: List<ChatFolderModel>,
        folderChatIdsByFolderId: Map<Int, List<Long>> = emptyMap(),
    ): List<ChatModel> {
        if (allChats.isEmpty()) return emptyList()
        var estimatedDirectIds = 0
        for (folder in folders) {
            estimatedDirectIds += (folderChatIdsByFolderId[folder.id]?.size ?: 0)
            estimatedDirectIds += folder.pinnedChatIds.size + folder.includedChatIds.size
        }
        val directMemberChatIds = HashSet<Long>((estimatedDirectIds * 4) / 3 + 1)
        for (folder in folders) {
            folderChatIdsByFolderId[folder.id]?.let { directMemberChatIds.addAll(it) }
            directMemberChatIds.addAll(folder.pinnedChatIds)
            directMemberChatIds.addAll(folder.includedChatIds)
        }
        return allChats.filter { chat ->
            chat.folderName.isNotBlank() ||
                chat.id in directMemberChatIds ||
                folders.any { folder ->
                    isChatInFolder(
                        chat = chat,
                        folder = folder,
                        serverFolderChatIds = emptySet(),
                        pinnedChatIds = emptySet(),
                    )
                }
        }
    }

    private fun indexIds(ids: List<Long>): Map<Long, Int> {
        if (ids.isEmpty()) return emptyMap()
        val indexById = HashMap<Long, Int>((ids.size * 4) / 3 + 1)
        for (i in ids.indices) {
            indexById[ids[i]] = i
        }
        return indexById
    }

    /** Compact single-line summary for the folder manager list row. */
    fun summarizeRules(folder: ChatFolderModel): UiText {
        val includes = summarizeIncludes(folder)
        val excludes = summarizeExcludes(folder)
        val incText = if (includes.isEmpty()) "No filters" else includes.joinToString(", ")
        val base = if (excludes.isEmpty()) incText else "$incText • Excl: ${excludes.joinToString(", ")}"
        val suffix = ChatFolderInviteLinksLabel.summarySuffix(folder.hasMyInviteLinks)
        return if (suffix == null) UiText.of(base) else UiText.joined(listOf(UiText.of(base), suffix), UiText.of(""))
    }

    private fun summarizeIncludes(folder: ChatFolderModel): List<String> =
        buildList {
            if (folder.rules.includeContacts) add("Contacts")
            if (folder.rules.includeNonContacts) add("Non-Contacts")
            if (folder.rules.includeGroups) add("Groups")
            if (folder.rules.includeChannels) add("Channels")
            if (folder.rules.includeBots) add("Bots")
            if (folder.includedChatIds.isNotEmpty()) {
                add("${folder.includedChatIds.size} chat${if (folder.includedChatIds.size == 1) "" else "s"}")
            }
        }

    private fun summarizeExcludes(folder: ChatFolderModel): List<String> =
        buildList {
            if (folder.rules.excludeMuted) add("muted")
            if (folder.rules.excludeRead) add("read")
            if (folder.rules.excludeArchived) add("archived")
            if (folder.excludedChatIds.isNotEmpty()) {
                add("${folder.excludedChatIds.size} hidden")
            }
        }

    fun mergeFolderPositions(
        existing: Map<Int, ChatFolderPosition>,
        positions: Array<TdApi.ChatPosition>?,
    ): Map<Int, ChatFolderPosition> {
        if (positions == null || positions.isEmpty()) return existing
        var updated: MutableMap<Int, ChatFolderPosition>? = null
        for (pos in positions) {
            val list = pos.list as? TdApi.ChatListFolder ?: continue
            if (updated == null) updated = existing.toMutableMap()
            if (pos.order == 0L) {
                updated.remove(list.chatFolderId)
            } else {
                updated[list.chatFolderId] = ChatFolderPosition(order = pos.order, isPinned = pos.isPinned)
            }
        }
        return updated ?: existing
    }

    fun applySingleFolderPosition(
        existing: Map<Int, ChatFolderPosition>,
        folderId: Int,
        order: Long,
        isPinned: Boolean,
    ): Map<Int, ChatFolderPosition> {
        val updated = existing.toMutableMap()
        if (order == 0L) {
            updated.remove(folderId)
        } else {
            updated[folderId] = ChatFolderPosition(order = order, isPinned = isPinned)
        }
        return updated
    }

    fun encodeFolderPositions(positions: Map<Int, ChatFolderPosition>): List<String> =
        positions.entries
            .sortedBy { it.key }
            .map { (folderId, pos) -> "$folderId:${pos.order}:${if (pos.isPinned) 1 else 0}" }

    fun decodeFolderPositions(encoded: List<String>): Map<Int, ChatFolderPosition> {
        if (encoded.isEmpty()) return emptyMap()
        val result = mutableMapOf<Int, ChatFolderPosition>()
        for (entry in encoded) {
            val parts = entry.split(':')
            if (parts.size != 3) continue
            val folderId = parts[0].toIntOrNull() ?: continue
            val order = parts[1].toLongOrNull() ?: continue
            val isPinned = parts[2] == "1"
            if (order > 0L) {
                result[folderId] = ChatFolderPosition(order = order, isPinned = isPinned)
            }
        }
        return result
    }
}
