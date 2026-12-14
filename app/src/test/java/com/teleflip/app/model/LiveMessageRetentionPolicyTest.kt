package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveMessageRetentionPolicyTest {
    @Test
    fun `inactive chat trims to newest tail limit`() {
        val items = (1L..120L).toList()
        val trimmed =
            LiveMessageRetentionPolicy.trimMessages(
                messages = items,
                isActiveChat = false,
                anchor = LiveMessageRetentionPolicy.TrimAnchor.NEWEST_TAIL,
            )

        assertEquals(LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT, trimmed.size)
        assertEquals(71L, trimmed.first())
        assertEquals(120L, trimmed.last())
    }

    @Test
    fun `active chat trims to newest tail when anchored on tail`() {
        val items = (1L..320L).toList()
        val trimmed =
            LiveMessageRetentionPolicy.trimMessages(
                messages = items,
                isActiveChat = true,
                anchor = LiveMessageRetentionPolicy.TrimAnchor.NEWEST_TAIL,
            )

        assertEquals(LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT, trimmed.size)
        assertEquals(71L, trimmed.first())
        assertEquals(320L, trimmed.last())
    }

    @Test
    fun `active chat trims from newest end when anchored on oldest head for upward pagination`() {
        val items = (1L..320L).toList()
        val trimmed =
            LiveMessageRetentionPolicy.trimMessages(
                messages = items,
                isActiveChat = true,
                anchor = LiveMessageRetentionPolicy.TrimAnchor.OLDEST_HEAD,
            )

        assertEquals(LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT, trimmed.size)
        assertEquals(1L, trimmed.first())
        assertEquals(250L, trimmed.last())
    }

    @Test
    fun `anchorForMergedPage chooses oldest head for active upward pagination and newest tail otherwise`() {
        assertEquals(
            LiveMessageRetentionPolicy.TrimAnchor.OLDEST_HEAD,
            LiveMessageRetentionPolicy.anchorForMergedPage(
                existingOldestId = 100L,
                fetchedOldestId = 50L,
                existingNewestId = 350L,
                fetchedNewestId = 99L,
                isActiveChat = true,
            ),
        )
        // Jump-to-message/date at the very first message of a chat (same oldest head, older newest end)
        assertEquals(
            LiveMessageRetentionPolicy.TrimAnchor.OLDEST_HEAD,
            LiveMessageRetentionPolicy.anchorForMergedPage(
                existingOldestId = 10L,
                fetchedOldestId = 10L,
                existingNewestId = 350L,
                fetchedNewestId = 40L,
                isActiveChat = true,
            ),
        )
        // Bottom refresh for active chat keeps newest tail
        assertEquals(
            LiveMessageRetentionPolicy.TrimAnchor.NEWEST_TAIL,
            LiveMessageRetentionPolicy.anchorForMergedPage(
                existingOldestId = 100L,
                fetchedOldestId = 320L,
                existingNewestId = 350L,
                fetchedNewestId = 370L,
                isActiveChat = true,
            ),
        )
        // Inactive chat always keeps newest tail
        assertEquals(
            LiveMessageRetentionPolicy.TrimAnchor.NEWEST_TAIL,
            LiveMessageRetentionPolicy.anchorForMergedPage(
                existingOldestId = 100L,
                fetchedOldestId = 50L,
                existingNewestId = 350L,
                fetchedNewestId = 99L,
                isActiveChat = false,
            ),
        )
    }

    @Test
    fun `enforceChatLimit evicts least recently used chats and pins open chat`() {
        val map = (1L..20L).associateWith { listOf(it) }
        // Chat 1 is oldest in recency, chat 20 is newest; pin chat 1 as openChatId
        val recentOrder = (1L..20L).toList()

        val bounded =
            LiveMessageRetentionPolicy.enforceChatLimit(
                messagesByChat = map,
                recentChatOrder = recentOrder,
                pinnedChatId = 1L,
                maxResidentChats = LiveMessageRetentionPolicy.MAX_RESIDENT_CHATS,
            )

        assertEquals(LiveMessageRetentionPolicy.MAX_RESIDENT_CHATS, bounded.size)
        assertTrue("Pinned open chat 1 must never be evicted", bounded.containsKey(1L))
        // Next oldest chats (2..6) should be evicted
        for (evictedId in 2L..6L) {
            assertFalse("LRU chat $evictedId should be evicted", bounded.containsKey(evictedId))
        }
        // Most recent chats (7..20) should remain
        for (keptId in 7L..20L) {
            assertTrue("Recent chat $keptId should remain", bounded.containsKey(keptId))
        }
    }

    @Test
    fun `onTrimMemory thresholds drop inactive chats at RUNNING_LOW and trim open chat at CRITICAL and UI_HIDDEN`() {
        assertFalse(LiveMessageRetentionPolicy.shouldDropInactiveChatsOnTrim(5))
        assertTrue(LiveMessageRetentionPolicy.shouldDropInactiveChatsOnTrim(10))
        assertTrue(LiveMessageRetentionPolicy.shouldDropInactiveChatsOnTrim(15))
        assertTrue(LiveMessageRetentionPolicy.shouldDropInactiveChatsOnTrim(20))
        assertTrue(LiveMessageRetentionPolicy.shouldDropInactiveChatsOnTrim(80))

        assertFalse(LiveMessageRetentionPolicy.shouldTrimOpenChatOnTrim(5))
        assertFalse(LiveMessageRetentionPolicy.shouldTrimOpenChatOnTrim(10))
        assertTrue(LiveMessageRetentionPolicy.shouldTrimOpenChatOnTrim(15))
        assertTrue(LiveMessageRetentionPolicy.shouldTrimOpenChatOnTrim(20))
        assertTrue(LiveMessageRetentionPolicy.shouldTrimOpenChatOnTrim(80))

        val openMessages = (1L..180L).toList()
        val closedMessages = (1L..40L).toList()
        val state = mapOf(100L to openMessages, 200L to closedMessages, 300L to closedMessages)

        // Level 5 (RUNNING_MODERATE): no-op
        assertEquals(state, LiveMessageRetentionPolicy.applyTrimMemory(state, openChatId = 100L, level = 5))

        // Level 10 (RUNNING_LOW): drop non-open chats, preserve open chat full window
        val low = LiveMessageRetentionPolicy.applyTrimMemory(state, openChatId = 100L, level = 10)
        assertEquals(setOf(100L), low.keys)
        assertEquals(180, low.getValue(100L).size)

        // Level 15 (RUNNING_CRITICAL): drop non-open chats and trim open chat to inactive tail
        val critical = LiveMessageRetentionPolicy.applyTrimMemory(state, openChatId = 100L, level = 15)
        assertEquals(setOf(100L), critical.keys)
        assertEquals(LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT, critical.getValue(100L).size)
        assertEquals(180L, critical.getValue(100L).last())

        // Level 20 (UI_HIDDEN): drop non-open chats and trim open chat to inactive tail
        val uiHidden = LiveMessageRetentionPolicy.applyTrimMemory(state, openChatId = 100L, level = 20)
        assertEquals(setOf(100L), uiHidden.keys)
        assertEquals(LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT, uiHidden.getValue(100L).size)

        // When no chat is open (openChatId = 0L), level 10 drops everything
        val noOpen = LiveMessageRetentionPolicy.applyTrimMemory(state, openChatId = 0L, level = 10)
        assertTrue(noOpen.isEmpty())
    }

    @Test
    fun `fingerprintOf detects message additions and content edits`() {
        val m1 = MessageModel(1L, 10L, "Alice", "Hello", "10:00", false, MessageStatus.READ)
        val m2 = MessageModel(2L, 10L, "Bob", "World", "10:01", true, MessageStatus.SENT)
        val fp1 = LiveMessageRetentionPolicy.fingerprintOf(listOf(m1, m2))
        val fpSame = LiveMessageRetentionPolicy.fingerprintOf(listOf(m1, m2))
        val fpEdited = LiveMessageRetentionPolicy.fingerprintOf(listOf(m1, m2.copy(text = "Edited")))
        val fpStatusChanged = LiveMessageRetentionPolicy.fingerprintOf(listOf(m1, m2.copy(status = MessageStatus.READ)))

        assertEquals(fp1, fpSame)
        assertEquals(2, fp1.count)
        assertEquals(1L, fp1.firstId)
        assertEquals(2L, fp1.lastId)
        assertNotEquals(fp1, fpEdited)
        assertNotEquals(fp1, fpStatusChanged)
    }
}
