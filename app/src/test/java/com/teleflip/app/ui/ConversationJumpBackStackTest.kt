package com.teleflip.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationJumpBackStackTest {
    @Test
    fun pushPopAndSelfTargetSkip() {
        val stack = ConversationJumpBackStack()
        val chatId = 100L

        assertFalse(stack.hasEntries(chatId))
        assertFalse(stack.push(chatId, anchorMessageId = null, targetMessageId = 10L))
        assertFalse(stack.push(chatId, anchorMessageId = 0L, targetMessageId = 10L))
        assertFalse(stack.push(chatId, anchorMessageId = 10L, targetMessageId = 10L))

        assertTrue(stack.push(chatId, anchorMessageId = 50L, targetMessageId = 10L))
        assertFalse("Duplicate consecutive anchor should be skipped", stack.push(chatId, anchorMessageId = 50L, targetMessageId = 20L))
        assertTrue(stack.push(chatId, anchorMessageId = 20L, targetMessageId = 5L))
        assertTrue(stack.hasEntries(chatId))
        assertEquals(2, stack.size(chatId))

        assertEquals(20L, stack.pop(chatId))
        assertEquals(50L, stack.pop(chatId))
        assertNull(stack.pop(chatId))
        assertFalse(stack.hasEntries(chatId))
    }

    @Test
    fun enforcesMaxEntriesCapAndDropsOldest() {
        val stack = ConversationJumpBackStack(maxEntriesPerChat = 20)
        val chatId = 42L

        for (i in 1L..25L) {
            assertTrue(stack.push(chatId, anchorMessageId = i, targetMessageId = 999L))
        }

        assertEquals(20, stack.size(chatId))
        val popped = mutableListOf<Long>()
        while (true) {
            val next = stack.pop(chatId) ?: break
            popped.add(next)
        }
        assertEquals((25L downTo 6L).toList(), popped)
    }

    @Test
    fun rollbackAndPerChatIsolation() {
        val stack = ConversationJumpBackStack()
        assertTrue(stack.push(1L, anchorMessageId = 100L, targetMessageId = 10L))
        assertTrue(stack.push(2L, anchorMessageId = 200L, targetMessageId = 20L))

        assertTrue(stack.rollback(1L, 100L))
        assertFalse(stack.hasEntries(1L))
        assertTrue(stack.hasEntries(2L))

        stack.clearChat(2L)
        assertFalse(stack.hasEntries(2L))
    }
}
