// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatType
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Plain-JUnit tests for the tab-cycle rules (Joe-reported 1.0.8 bug (i)).
 * Pins the index math so a future edit cannot silently re-break left/right
 * tab switching; the snap-back itself was the tab focus listeners in
 * MainActivity, not this mapping — these tests prove the mapping is exact.
 */
class TabCycleTest {
    @Test
    fun indexForAllStates() {
        assertEquals(TabCycle.INDEX_ALL, TabCycle.indexFor(null, archivedMode = false, foldersMode = false))
        assertEquals(TabCycle.INDEX_UNREAD, TabCycle.indexFor(null, archivedMode = false, foldersMode = false, unreadMode = true))
        assertEquals(TabCycle.INDEX_DIRECT, TabCycle.indexFor(ChatType.DIRECT, archivedMode = false, foldersMode = false))
        assertEquals(TabCycle.INDEX_GROUP, TabCycle.indexFor(ChatType.GROUP, archivedMode = false, foldersMode = false))
        assertEquals(TabCycle.INDEX_CHANNEL, TabCycle.indexFor(ChatType.CHANNEL, archivedMode = false, foldersMode = false))
        assertEquals(TabCycle.INDEX_BOT, TabCycle.indexFor(ChatType.BOT, archivedMode = false, foldersMode = false))
        assertEquals(TabCycle.INDEX_FOLDERS, TabCycle.indexFor(null, archivedMode = false, foldersMode = true))
        assertEquals(TabCycle.INDEX_ARCHIVED, TabCycle.indexFor(null, archivedMode = true, foldersMode = false))
    }

    @Test
    fun indexForModePrecedence() {
        // Archived beats folders beats unread beats the chat-type filter, as in cycleTabs.
        assertEquals(TabCycle.INDEX_ARCHIVED, TabCycle.indexFor(ChatType.GROUP, archivedMode = true, foldersMode = true, unreadMode = true))
        assertEquals(TabCycle.INDEX_FOLDERS, TabCycle.indexFor(ChatType.GROUP, archivedMode = false, foldersMode = true, unreadMode = true))
        assertEquals(TabCycle.INDEX_UNREAD, TabCycle.indexFor(ChatType.GROUP, archivedMode = false, foldersMode = false, unreadMode = true))
    }

    @Test
    fun selectionForAllIndices() {
        assertEquals(TabCycle.TabSelection(null), TabCycle.selectionForIndex(TabCycle.INDEX_ALL))
        assertEquals(TabCycle.TabSelection(null, unreadMode = true), TabCycle.selectionForIndex(TabCycle.INDEX_UNREAD))
        assertEquals(TabCycle.TabSelection(ChatType.DIRECT), TabCycle.selectionForIndex(TabCycle.INDEX_DIRECT))
        assertEquals(TabCycle.TabSelection(ChatType.GROUP), TabCycle.selectionForIndex(TabCycle.INDEX_GROUP))
        assertEquals(TabCycle.TabSelection(ChatType.CHANNEL), TabCycle.selectionForIndex(TabCycle.INDEX_CHANNEL))
        assertEquals(TabCycle.TabSelection(ChatType.BOT), TabCycle.selectionForIndex(TabCycle.INDEX_BOT))
        assertEquals(TabCycle.TabSelection(null, foldersMode = true), TabCycle.selectionForIndex(TabCycle.INDEX_FOLDERS))
        assertEquals(TabCycle.TabSelection(null, archivedMode = true), TabCycle.selectionForIndex(TabCycle.INDEX_ARCHIVED))
    }

    @Test
    fun selectionForOutOfRangeIndexFallsBackToAll() {
        assertEquals(TabCycle.TabSelection(null), TabCycle.selectionForIndex(-1))
        assertEquals(TabCycle.TabSelection(null), TabCycle.selectionForIndex(TabCycle.TAB_COUNT))
    }

    @Test
    fun indexAndSelectionRoundTrip() {
        for (index in 0 until TabCycle.TAB_COUNT) {
            val selection = TabCycle.selectionForIndex(index)
            assertEquals(index, TabCycle.indexFor(selection.filter, selection.archivedMode, selection.foldersMode, selection.unreadMode))
        }
    }

    @Test
    fun nextIndexWrapsBothDirections() {
        assertEquals(TabCycle.INDEX_UNREAD, TabCycle.nextIndex(TabCycle.INDEX_ALL, 1))
        assertEquals(TabCycle.INDEX_DIRECT, TabCycle.nextIndex(TabCycle.INDEX_UNREAD, 1))
        assertEquals(TabCycle.INDEX_ARCHIVED, TabCycle.nextIndex(TabCycle.INDEX_ALL, -1))
        assertEquals(TabCycle.INDEX_ALL, TabCycle.nextIndex(TabCycle.INDEX_ARCHIVED, 1))
        assertEquals(TabCycle.INDEX_FOLDERS, TabCycle.nextIndex(TabCycle.INDEX_ARCHIVED, -1))
    }

    @Test
    fun fullCycleRightReturnsToStart() {
        var index = TabCycle.INDEX_ALL
        repeat(TabCycle.TAB_COUNT) { index = TabCycle.nextIndex(index, 1) }
        assertEquals(TabCycle.INDEX_ALL, index)
    }

    @Test
    fun fullCycleLeftReturnsToStart() {
        var index = TabCycle.INDEX_ALL
        repeat(TabCycle.TAB_COUNT) { index = TabCycle.nextIndex(index, -1) }
        assertEquals(TabCycle.INDEX_ALL, index)
    }

    @Test
    fun emptyFolderListMatchesFixedEightTabs() {
        val empty = emptyList<ChatFolderModel>()
        assertEquals(8, TabCycle.TAB_COUNT)
        assertEquals(TabCycle.TAB_COUNT, TabCycle.tabCount(empty))
        for (index in 0 until TabCycle.TAB_COUNT) {
            val fixedSelection = TabCycle.selectionForIndex(index)
            val folderSelection = TabCycle.selectionForIndex(index, empty)
            assertEquals(fixedSelection, folderSelection)
            assertEquals(
                index,
                TabCycle.indexFor(
                    folderSelection.filter,
                    folderSelection.archivedMode,
                    folderSelection.foldersMode,
                    folderSelection.folderId,
                    empty,
                    folderSelection.unreadMode,
                ),
            )
            assertEquals(TabCycle.nextIndex(index, 1), TabCycle.nextIndex(index, 1, empty))
            assertEquals(TabCycle.nextIndex(index, -1), TabCycle.nextIndex(index, -1, empty))
        }
    }

    @Test
    fun multiFolderCyclingReplacesStaticFoldersSlot() {
        val folders =
            listOf(
                ChatFolderModel(id = 10, title = "Work"),
                ChatFolderModel(id = 20, title = "Family"),
                ChatFolderModel(id = 30, title = "News"),
            )
        assertEquals(10, TabCycle.tabCount(folders))

        assertEquals(TabCycle.TabSelection(null, unreadMode = true), TabCycle.selectionForIndex(1, folders))
        assertEquals(TabCycle.TabSelection(ChatType.BOT), TabCycle.selectionForIndex(5, folders))
        assertEquals(
            TabCycle.TabSelection(null, foldersMode = true, folderId = 10, folderTitle = "Work"),
            TabCycle.selectionForIndex(6, folders),
        )
        assertEquals(
            TabCycle.TabSelection(null, foldersMode = true, folderId = 20, folderTitle = "Family"),
            TabCycle.selectionForIndex(7, folders),
        )
        assertEquals(
            TabCycle.TabSelection(null, foldersMode = true, folderId = 30, folderTitle = "News"),
            TabCycle.selectionForIndex(8, folders),
        )
        assertEquals(TabCycle.TabSelection(null, archivedMode = true), TabCycle.selectionForIndex(9, folders))
        assertEquals(TabCycle.TabSelection(null), TabCycle.selectionForIndex(10, folders))
        assertEquals(TabCycle.TabSelection(null), TabCycle.selectionForIndex(-1, folders))
    }

    @Test
    fun multiFolderLeftAndRightWrapAround() {
        val folders =
            listOf(
                ChatFolderModel(id = 10, title = "Work"),
                ChatFolderModel(id = 20, title = "Family"),
            )
        val count = TabCycle.tabCount(folders)
        assertEquals(9, count)

        // Wrap left from All -> Archived (index 8) -> Family (7) -> Work (6) -> Bots (5)
        val fromAllLeft = TabCycle.nextIndex(TabCycle.INDEX_ALL, -1, folders)
        assertEquals(8, fromAllLeft)
        assertEquals(7, TabCycle.nextIndex(fromAllLeft, -1, folders))
        assertEquals(6, TabCycle.nextIndex(7, -1, folders))
        assertEquals(TabCycle.INDEX_BOT, TabCycle.nextIndex(6, -1, folders))

        // Wrap right from Archived (index 8) -> All (0)
        assertEquals(TabCycle.INDEX_ALL, TabCycle.nextIndex(8, 1, folders))

        // Full cycle right and left return to start
        var rightIndex = TabCycle.INDEX_ALL
        repeat(count) { rightIndex = TabCycle.nextIndex(rightIndex, 1, folders) }
        assertEquals(TabCycle.INDEX_ALL, rightIndex)

        var leftIndex = TabCycle.INDEX_ALL
        repeat(count) { leftIndex = TabCycle.nextIndex(leftIndex, -1, folders) }
        assertEquals(TabCycle.INDEX_ALL, leftIndex)
    }

    @Test
    fun activeFolderIdRoundTripsAcrossAllIndices() {
        val folders =
            listOf(
                ChatFolderModel(id = 101, title = "Work"),
                ChatFolderModel(id = 202, title = "Personal"),
            )
        val count = TabCycle.tabCount(folders)
        for (index in 0 until count) {
            val selection = TabCycle.selectionForIndex(index, folders)
            val resolved =
                TabCycle.indexFor(
                    selection.filter,
                    selection.archivedMode,
                    selection.foldersMode,
                    selection.folderId,
                    folders,
                    selection.unreadMode,
                )
            assertEquals(index, resolved)
        }
    }

    @Test
    fun deletedFolderFallsBackToAllAndNullFolderIdUsesFirstFolderSlot() {
        val folders =
            listOf(
                ChatFolderModel(id = 10, title = "Work"),
                ChatFolderModel(id = 20, title = "Family"),
            )
        // Deleted folder ID while in folders mode falls back cleanly to All
        assertEquals(
            TabCycle.INDEX_ALL,
            TabCycle.indexFor(
                filter = null,
                archivedMode = false,
                foldersMode = true,
                activeFolderId = 999,
                folders = folders,
            ),
        )
        // "All Folder Chats" (activeFolderId == null) with custom folders resolves to first folder slot
        assertEquals(
            TabCycle.INDEX_FOLDERS,
            TabCycle.indexFor(
                filter = null,
                archivedMode = false,
                foldersMode = true,
                activeFolderId = null,
                folders = folders,
            ),
        )
    }
}
