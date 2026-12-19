// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure pin-state rules ([ChatPinState]): the decisions that keep pins
 * alive across restarts and syncs (Joe-reported 1.0.7 bug, Dec 3 2026).
 * Dependency-free, run by run-selfupdate-test.sh.
 */
class ChatPinStateTest {
    @Test
    fun resolveSnapshotPinnedLiveModelWins() {
        assertTrue(resolveSnapshotPinned(true, false))
        assertFalse(resolveSnapshotPinned(false, true))
    }

    @Test
    fun resolveSnapshotPinnedNewChatTakesSnapshot() {
        assertTrue(resolveSnapshotPinned(null, true))
        assertFalse(resolveSnapshotPinned(null, false))
        assertFalse(resolveSnapshotPinned(null, null))
    }

    @Test
    fun resolveSnapshotOrderLiveModelWins() {
        assertEquals(7L, resolveSnapshotOrder(7L, 5L))
        assertEquals(5L, resolveSnapshotOrder(null, 5L))
        assertEquals(0L, resolveSnapshotOrder(null, null))
    }

    @Test
    fun resolveLastMessagePinnedMissingMainPositionKeepsLiveValue() {
        assertTrue(resolveLastMessagePinned(true, null))
        assertFalse(resolveLastMessagePinned(false, null))
        assertTrue(resolveLastMessagePinned(false, true))
        assertFalse(resolveLastMessagePinned(true, false))
    }

    @Test
    fun resolveLastMessageOrderMissingMainPositionKeepsLiveValue() {
        assertEquals(7L, resolveLastMessageOrder(7L, null))
        assertEquals(3L, resolveLastMessageOrder(7L, 3L))
    }

    @Test
    fun applyMessagePinAddsRemovesAndKeepsOrder() {
        assertEquals(listOf(801L), applyMessagePin(emptyList(), 801L, true))
        assertEquals(listOf(801L), applyMessagePin(listOf(801L), 801L, true))
        assertEquals(listOf(801L, 802L), applyMessagePin(listOf(801L), 802L, true))
        assertEquals(listOf(802L), applyMessagePin(listOf(801L, 802L), 801L, false))
        assertEquals(listOf(801L), applyMessagePin(listOf(801L), 999L, false))
    }

    private fun chat(
        id: Long,
        isPinned: Boolean = false,
        order: Long = 0L,
        lastMessageDate: Long = 0L,
    ) = ChatModel(
        id = id,
        title = "Chat $id",
        lastMessage = "",
        time = "",
        unreadCount = 0,
        chatType = ChatType.GROUP,
        avatarLetters = "C",
        isPinned = isPinned,
        order = order,
        lastMessageDate = lastMessageDate,
    )

    @Test
    fun sortChatsPinnedFirstPinnedGroupStaysOnTop() {
        // Joe-reported Dec 19 2026: a pinned group with an old last
        // message must stay above unpinned chats with newer ones,
        // and pinned chats order among themselves by list order.
        val sorted =
            sortChatsPinnedFirst(
                listOf(
                    chat(1L, lastMessageDate = 900L),
                    chat(2L, isPinned = true, order = 10L, lastMessageDate = 100L),
                    chat(3L, isPinned = true, order = 20L, lastMessageDate = 50L),
                    chat(4L, order = 500L, lastMessageDate = 800L),
                ),
            )
        assertEquals(listOf(3L, 2L, 4L, 1L), sorted.map { it.id })
    }

    @Test
    fun sortChatsPinnedFirstIsTotalOrderForUnsyncedChats() {
        // Chats whose order has not synced yet (all order 0, same
        // last-message date) must not reshuffle with input order:
        // chat id descending is the final tie-break either way.
        val forward = sortChatsPinnedFirst(listOf(chat(5L), chat(9L), chat(7L)))
        val reversed = sortChatsPinnedFirst(listOf(chat(7L), chat(9L), chat(5L)))
        assertEquals(listOf(9L, 7L, 5L), forward.map { it.id })
        assertEquals(forward.map { it.id }, reversed.map { it.id })
    }

    @Test
    fun mergePinnedSeedUnionsSortedWithoutDroppingLocal() {
        assertEquals(listOf(801L, 802L, 803L), mergePinnedSeed(listOf(801L), listOf(802L, 803L)))
        assertEquals(listOf(801L, 802L), mergePinnedSeed(listOf(801L, 802L), listOf(801L)))
        assertEquals(listOf(801L), mergePinnedSeed(listOf(801L), emptyList()))
        assertEquals(listOf(802L, 803L), mergePinnedSeed(emptyList(), listOf(803L, 802L)))
    }
}
