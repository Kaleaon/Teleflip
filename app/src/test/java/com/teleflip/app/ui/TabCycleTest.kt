// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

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
        assertEquals(TabCycle.INDEX_DIRECT, TabCycle.indexFor(ChatType.DIRECT, archivedMode = false, foldersMode = false))
        assertEquals(TabCycle.INDEX_GROUP, TabCycle.indexFor(ChatType.GROUP, archivedMode = false, foldersMode = false))
        assertEquals(TabCycle.INDEX_CHANNEL, TabCycle.indexFor(ChatType.CHANNEL, archivedMode = false, foldersMode = false))
        assertEquals(TabCycle.INDEX_BOT, TabCycle.indexFor(ChatType.BOT, archivedMode = false, foldersMode = false))
        assertEquals(TabCycle.INDEX_FOLDERS, TabCycle.indexFor(null, archivedMode = false, foldersMode = true))
        assertEquals(TabCycle.INDEX_ARCHIVED, TabCycle.indexFor(null, archivedMode = true, foldersMode = false))
    }

    @Test
    fun indexForModePrecedence() {
        // Archived beats folders beats the chat-type filter, as in cycleTabs.
        assertEquals(TabCycle.INDEX_ARCHIVED, TabCycle.indexFor(ChatType.GROUP, archivedMode = true, foldersMode = true))
        assertEquals(TabCycle.INDEX_FOLDERS, TabCycle.indexFor(ChatType.GROUP, archivedMode = false, foldersMode = true))
    }

    @Test
    fun selectionForAllIndices() {
        assertEquals(TabCycle.TabSelection(null), TabCycle.selectionForIndex(TabCycle.INDEX_ALL))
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
            assertEquals(index, TabCycle.indexFor(selection.filter, selection.archivedMode, selection.foldersMode))
        }
    }

    @Test
    fun nextIndexWrapsBothDirections() {
        assertEquals(TabCycle.INDEX_DIRECT, TabCycle.nextIndex(TabCycle.INDEX_ALL, 1))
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
}
