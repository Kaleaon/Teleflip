// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatType

/**
 * Pure tab-cycle rules for the chat-list filter tabs (Joe-reported 1.0.8
 * bug (i): left/right D-pad switching snapped back to All).
 *
 * The eight tabs, in strip order: All, Unread, Personal (DIRECT), Groups (GROUP),
 * Channels (CHANNEL), Bots (BOT), Folders, Archived.
 *
 * Kept dependency-free so the mapping is covered by plain JUnit. The
 * snap-back was NOT a mapping error — the index math below is exact, and
 * the tests pin it. The defect was in MainActivity: every tab's
 * OnFocusChangeListener re-applied that tab's filter whenever the tab
 * gained focus, including focus the framework restores after a DiffUtil
 * list swap detaches the focused chat item — which is exactly what
 * cycling the filter from the list does. The restored focus landed on a
 * tab (in practice All, first in the strip) and its listener undid the
 * cycle. MainActivity therefore applies a filter only on explicit
 * actions now (click, cycleTabs); tab focus gain changes nothing.
 */
object TabCycle {
    const val TAB_COUNT = 8
    const val INDEX_ALL = 0
    const val INDEX_UNREAD = 1
    const val INDEX_DIRECT = 2
    const val INDEX_GROUP = 3
    const val INDEX_CHANNEL = 4
    const val INDEX_BOT = 5
    const val INDEX_FOLDERS = 6
    const val INDEX_ARCHIVED = 7

    /**
     * What a tab index selects, in [applyChatFilterAndDebounce] terms:
     * the chat-type filter plus the archived/folders/unread modes.
     */
    data class TabSelection(
        val filter: ChatType?,
        val archivedMode: Boolean = false,
        val foldersMode: Boolean = false,
        val folderId: Int? = null,
        val folderTitle: String? = null,
        val unreadMode: Boolean = false,
    )

    fun tabCount(folders: List<ChatFolderModel>): Int = if (folders.isEmpty()) TAB_COUNT else INDEX_FOLDERS + folders.size + 1

    fun indexFor(
        filter: ChatType?,
        archivedMode: Boolean,
        foldersMode: Boolean,
        unreadMode: Boolean = false,
    ): Int =
        when {
            archivedMode -> INDEX_ARCHIVED
            foldersMode -> INDEX_FOLDERS
            unreadMode -> INDEX_UNREAD
            filter == ChatType.BOT -> INDEX_BOT
            filter == ChatType.CHANNEL -> INDEX_CHANNEL
            filter == ChatType.GROUP -> INDEX_GROUP
            filter == ChatType.DIRECT -> INDEX_DIRECT
            else -> INDEX_ALL
        }

    fun indexFor(
        filter: ChatType?,
        archivedMode: Boolean,
        foldersMode: Boolean,
        activeFolderId: Int?,
        folders: List<ChatFolderModel>,
        unreadMode: Boolean = false,
    ): Int =
        if (folders.isEmpty()) {
            indexFor(filter, archivedMode, foldersMode, unreadMode)
        } else {
            when {
                archivedMode -> INDEX_FOLDERS + folders.size
                foldersMode -> resolveFolderIndex(activeFolderId, folders)
                unreadMode -> INDEX_UNREAD
                filter == ChatType.BOT -> INDEX_BOT
                filter == ChatType.CHANNEL -> INDEX_CHANNEL
                filter == ChatType.GROUP -> INDEX_GROUP
                filter == ChatType.DIRECT -> INDEX_DIRECT
                else -> INDEX_ALL
            }
        }

    private fun resolveFolderIndex(
        activeFolderId: Int?,
        folders: List<ChatFolderModel>,
    ): Int {
        if (activeFolderId == null) return INDEX_FOLDERS
        val folderIdx = folders.indexOfFirst { it.id == activeFolderId }
        return if (folderIdx >= 0) INDEX_FOLDERS + folderIdx else INDEX_ALL
    }

    fun selectionForIndex(index: Int): TabSelection =
        when (index) {
            INDEX_UNREAD -> TabSelection(null, unreadMode = true)
            INDEX_DIRECT -> TabSelection(ChatType.DIRECT)
            INDEX_GROUP -> TabSelection(ChatType.GROUP)
            INDEX_CHANNEL -> TabSelection(ChatType.CHANNEL)
            INDEX_BOT -> TabSelection(ChatType.BOT)
            INDEX_FOLDERS -> TabSelection(null, foldersMode = true)
            INDEX_ARCHIVED -> TabSelection(null, archivedMode = true)
            else -> TabSelection(null)
        }

    fun selectionForIndex(
        index: Int,
        folders: List<ChatFolderModel>,
    ): TabSelection =
        if (folders.isEmpty()) {
            selectionForIndex(index)
        } else {
            when {
                index == INDEX_UNREAD -> TabSelection(null, unreadMode = true)
                index == INDEX_DIRECT -> TabSelection(ChatType.DIRECT)
                index == INDEX_GROUP -> TabSelection(ChatType.GROUP)
                index == INDEX_CHANNEL -> TabSelection(ChatType.CHANNEL)
                index == INDEX_BOT -> TabSelection(ChatType.BOT)
                index in INDEX_FOLDERS until (INDEX_FOLDERS + folders.size) -> {
                    val folder = folders[index - INDEX_FOLDERS]
                    TabSelection(
                        filter = null,
                        foldersMode = true,
                        folderId = folder.id,
                        folderTitle = folder.title,
                    )
                }
                index == INDEX_FOLDERS + folders.size -> TabSelection(null, archivedMode = true)
                else -> TabSelection(null)
            }
        }

    fun nextIndex(
        currentIndex: Int,
        direction: Int,
    ): Int = (currentIndex + direction + TAB_COUNT).mod(TAB_COUNT)

    fun nextIndex(
        currentIndex: Int,
        direction: Int,
        folders: List<ChatFolderModel>,
    ): Int {
        val count = tabCount(folders)
        return (currentIndex + direction).mod(count)
    }
}
