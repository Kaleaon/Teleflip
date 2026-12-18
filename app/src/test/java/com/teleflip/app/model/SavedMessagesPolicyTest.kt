// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedMessagesPolicyTest {
    @Test
    fun upsertTopicOrdersDescendingAndRemovesZeroOrder() {
        val t1 =
            SavedMessagesTopicModel(
                topicId = 1L,
                kind = SavedMessagesTopicKind.MY_NOTES,
                title = "My Notes",
                order = 200L,
                isPinned = true,
            )
        val t2 =
            SavedMessagesTopicModel(
                topicId = 2L,
                kind = SavedMessagesTopicKind.SAVED_FROM_CHAT,
                title = "Design Team",
                order = 500L,
                isPinned = false,
            )
        val t3 =
            SavedMessagesTopicModel(
                topicId = 3L,
                kind = SavedMessagesTopicKind.SAVED_FROM_CHAT,
                title = "Receipts",
                order = 350L,
            )

        var list = SavedMessagesPolicy.upsertTopic(emptyList(), t1)
        list = SavedMessagesPolicy.upsertTopic(list, t2)
        list = SavedMessagesPolicy.upsertTopic(list, t3)
        assertEquals(listOf(2L, 3L, 1L), list.map { it.topicId })

        val removed = SavedMessagesPolicy.upsertTopic(list, t3.copy(order = 0L))
        assertEquals(listOf(2L, 1L), removed.map { it.topicId })
    }

    @Test
    fun subtitleAndBannerReflectActiveTopicTagAndQuery() {
        assertEquals("All Saved Messages", SavedMessagesPolicy.conversationSubtitle(SavedMessagesFilter()))
        assertNull(SavedMessagesPolicy.filterBannerText(SavedMessagesFilter()))

        val topicOnly = SavedMessagesFilter(topicId = 10L, topicTitle = "My Notes")
        assertEquals("My Notes", SavedMessagesPolicy.conversationSubtitle(topicOnly))
        assertNull(SavedMessagesPolicy.filterBannerText(topicOnly))

        val topicAndTag =
            SavedMessagesFilter(
                topicId = 10L,
                topicTitle = "Design Team",
                tagKey = "⭐",
                tagEmoji = "⭐",
                tagLabel = "Important",
                query = "spec",
            )
        assertEquals("Design Team · ⭐ Important", SavedMessagesPolicy.conversationSubtitle(topicAndTag))
        assertEquals("🏷 Filter: ⭐ Important · \"spec\" · OK: Switch", SavedMessagesPolicy.filterBannerText(topicAndTag))
    }

    @Test
    fun hubTopicAndTagFormatting() {
        val pinnedNotes =
            SavedMessagesTopicModel(
                topicId = 1L,
                kind = SavedMessagesTopicKind.MY_NOTES,
                title = "My Notes",
                isPinned = true,
                lastMessagePreview = "Remember keys",
                lastMessageTime = "10:15",
            )
        assertEquals("📌 My Notes", SavedMessagesPolicy.hubTopicTitle(pinnedNotes))
        assertEquals("Remember keys · 10:15", SavedMessagesPolicy.hubTopicSubtitle(pinnedNotes))

        val tag = SavedMessagesTagModel(reactionKey = "🔥", emoji = "🔥", label = "Urgent", count = 4)
        assertEquals("✓ 🔥 Urgent (4)", SavedMessagesPolicy.tagRowLabel(tag, isSelected = true))
        assertEquals("🔥 Urgent (4)", SavedMessagesPolicy.tagRowLabel(tag, isSelected = false))
    }

    @Test
    fun premiumErrorDetectionMatchesTdLibStrings() {
        assertTrue(SavedMessagesPolicy.isPremiumRequiredError("PREMIUM_ACCOUNT_REQUIRED"))
        assertTrue(SavedMessagesPolicy.isPremiumRequiredError("Telegram Premium is required for tags"))
        assertFalse(SavedMessagesPolicy.isPremiumRequiredError("NETWORK_ERROR"))
    }

    @Test
    fun recallPolicyRoundTripsAllAndTopicAndResolvesBackAction() {
        val allEncoded = SavedMessagesRecallPolicy.encode(SavedMessagesRecallPolicy.RememberedMode(SavedMessagesRecallPolicy.Mode.ALL))
        assertEquals(SavedMessagesRecallPolicy.RememberedMode(SavedMessagesRecallPolicy.Mode.ALL), SavedMessagesRecallPolicy.decode(allEncoded))

        val topicMode = SavedMessagesRecallPolicy.RememberedMode(SavedMessagesRecallPolicy.Mode.TOPIC, 77L, "Receipts")
        assertEquals(topicMode, SavedMessagesRecallPolicy.decode(SavedMessagesRecallPolicy.encode(topicMode)))
        assertNull(SavedMessagesRecallPolicy.decode(""))

        assertEquals(
            SavedMessagesRecallPolicy.BackAction.CLEAR_FILTER,
            SavedMessagesRecallPolicy.backAction(isSavedMessages = true, hasActiveTagOrQueryFilter = true),
        )
        assertEquals(
            SavedMessagesRecallPolicy.BackAction.RETURN_TO_HUB,
            SavedMessagesRecallPolicy.backAction(isSavedMessages = true, hasActiveTagOrQueryFilter = false),
        )
        assertEquals(
            SavedMessagesRecallPolicy.BackAction.EXIT_TO_CHAT_LIST,
            SavedMessagesRecallPolicy.backAction(isSavedMessages = false, hasActiveTagOrQueryFilter = true),
        )
    }
}
