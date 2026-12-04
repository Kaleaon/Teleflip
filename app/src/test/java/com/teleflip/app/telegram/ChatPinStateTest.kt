// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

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

    @Test
    fun mergePinnedSeedUnionsSortedWithoutDroppingLocal() {
        assertEquals(listOf(801L, 802L, 803L), mergePinnedSeed(listOf(801L), listOf(802L, 803L)))
        assertEquals(listOf(801L, 802L), mergePinnedSeed(listOf(801L, 802L), listOf(801L)))
        assertEquals(listOf(801L), mergePinnedSeed(listOf(801L), emptyList()))
        assertEquals(listOf(802L, 803L), mergePinnedSeed(emptyList(), listOf(803L, 802L)))
    }
}
