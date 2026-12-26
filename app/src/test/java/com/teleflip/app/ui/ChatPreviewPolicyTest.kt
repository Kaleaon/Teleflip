// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import com.teleflip.app.Screen
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JUnit tests for [ChatPreviewPolicy] and read-receipt gating during
 * chat preview (keeping `currentScreen == Screen.CHAT_LIST`).
 */
class ChatPreviewPolicyTest {
    @Test
    fun batchLimitIsCappedAt25ForLowMemoryDevices() {
        assertEquals(25, ChatPreviewPolicy.BATCH_LIMIT)
        assertEquals(1, ChatPreviewPolicy.MAX_OLDER_BATCHES)
    }

    @Test
    fun previewOnChatListNeverSatisfiesChatReadGate() {
        val currentScreen = Screen.CHAT_LIST
        assertFalse(
            "Preview on Screen.CHAT_LIST must never satisfy ChatReadGate when resumed",
            ChatReadGate.shouldMarkAsRead(
                isConversationScreen = currentScreen == Screen.CONVERSATION,
                isActivityResumed = true,
            ),
        )
        assertFalse(
            "Preview on Screen.CHAT_LIST must never satisfy ChatReadGate when backgrounded",
            ChatReadGate.shouldMarkAsRead(
                isConversationScreen = currentScreen == Screen.CONVERSATION,
                isActivityResumed = false,
            ),
        )
    }

    @Test
    fun headerAndStatusSubtitleReflectUnreadState() {
        assertEquals("Preview: Family Group", ChatPreviewPolicy.headerTitle("Family Group"))
        assertEquals(
            "Read-only · 4 unread preserved",
            ChatPreviewPolicy.statusSubtitle(unreadCount = 4, isMarkedUnread = false),
        )
        assertEquals(
            "Read-only · Unread mark preserved",
            ChatPreviewPolicy.statusSubtitle(unreadCount = 0, isMarkedUnread = true),
        )
        assertEquals(
            "Read-only · Unread state preserved",
            ChatPreviewPolicy.statusSubtitle(unreadCount = 0, isMarkedUnread = false),
        )
    }

    @Test
    fun leftSoftkeyAdaptsToUnreadState() {
        assertEquals("Mark Read", ChatPreviewPolicy.leftSoftkeyLabel(unreadCount = 3, isMarkedUnread = false))
        assertEquals("Mark Read", ChatPreviewPolicy.leftSoftkeyLabel(unreadCount = 0, isMarkedUnread = true))
        assertEquals("Mark Unread", ChatPreviewPolicy.leftSoftkeyLabel(unreadCount = 0, isMarkedUnread = false))
    }

    @Test
    fun formatContentSummaryHandlesTextMediaAndNullGracefully() {
        val text = TdApi.MessageText(TdApi.FormattedText("Running 10 minutes late!", emptyArray()), null, null)
        assertEquals("Running 10 minutes late!", ChatPreviewPolicy.formatContentSummary(text))

        val photoWithCaption =
            TdApi.MessagePhoto().apply {
                caption = TdApi.FormattedText("Dinner table ready", emptyArray())
            }
        assertEquals("Photo · Dinner table ready", ChatPreviewPolicy.formatContentSummary(photoWithCaption))

        val photoNoCaption = TdApi.MessagePhoto().apply { caption = TdApi.FormattedText("", emptyArray()) }
        assertEquals("Photo", ChatPreviewPolicy.formatContentSummary(photoNoCaption))

        val voice =
            TdApi.MessageVoiceNote().apply {
                voiceNote = TdApi.VoiceNote().apply { duration = 15 }
                caption = TdApi.FormattedText("", emptyArray())
            }
        assertEquals("Voice note · 0:15", ChatPreviewPolicy.formatContentSummary(voice))

        val doc =
            TdApi.MessageDocument().apply {
                document = TdApi.Document().apply { fileName = "schedule.pdf" }
                caption = TdApi.FormattedText("", emptyArray())
            }
        assertEquals("File · schedule.pdf", ChatPreviewPolicy.formatContentSummary(doc))

        assertEquals("Message", ChatPreviewPolicy.formatContentSummary(null))
    }

    @Test
    fun canLoadOlderBatchAllowsExactlyOneOlderFetch() {
        assertTrue(
            ChatPreviewPolicy.canLoadOlderBatch(
                olderBatchesLoaded = 0,
                isLoading = false,
                hasMoreHistory = true,
                oldestMessageId = 100L,
            ),
        )
        assertFalse(
            ChatPreviewPolicy.canLoadOlderBatch(
                olderBatchesLoaded = 1,
                isLoading = false,
                hasMoreHistory = true,
                oldestMessageId = 100L,
            ),
        )
        assertFalse(
            ChatPreviewPolicy.canLoadOlderBatch(
                olderBatchesLoaded = 0,
                isLoading = true,
                hasMoreHistory = true,
                oldestMessageId = 100L,
            ),
        )
        assertFalse(
            ChatPreviewPolicy.canLoadOlderBatch(
                olderBatchesLoaded = 0,
                isLoading = false,
                hasMoreHistory = true,
                oldestMessageId = 0L,
            ),
        )
    }

    @Test
    fun prependOlderBatchDeduplicatesAndPreservesChronologicalOrder() {
        val existing =
            listOf(
                ChatPreviewItem(20L, "Mom", "Second", "6:14 PM"),
                ChatPreviewItem(30L, "Sarah", "Newest", "6:18 PM"),
            )
        val older =
            listOf(
                ChatPreviewItem(10L, "Alex", "Oldest", "6:10 PM"),
                ChatPreviewItem(20L, "Mom", "Second", "6:14 PM"),
            )
        val (merged, added) = ChatPreviewPolicy.prependOlderBatch(existing, older)
        assertEquals(1, added)
        assertEquals(listOf(10L, 20L, 30L), merged.map { it.messageId })
    }
}
