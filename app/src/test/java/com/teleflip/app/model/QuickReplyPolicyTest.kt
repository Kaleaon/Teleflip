package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QuickReplyPolicyTest {
    @Test
    fun encodeAndDecode_roundTripsSpecialCharsNewlinesQuotesAndEmoji() {
        val phrases =
            listOf(
                "OK! 👍",
                "She said \"on my way\\soon\"",
                "Line 1\nLine 2\tTabbed",
                "Running 10 min late",
            )
        val encoded = QuickReplyPolicy.encode(phrases)
        val decoded = QuickReplyPolicy.decode(encoded)
        assertEquals(phrases, decoded)
    }

    @Test
    fun decode_returnsNullForNullOrMalformedInput() {
        assertNull(QuickReplyPolicy.decode(null))
        assertNull(QuickReplyPolicy.decode(""))
        assertNull(QuickReplyPolicy.decode("not json"))
        assertNull(QuickReplyPolicy.decode("[\"unterminated"))
        assertNull(QuickReplyPolicy.decode("[\"a\", 123]"))
    }

    @Test
    fun decode_preservesExplicitEmptyList() {
        assertEquals(emptyList<String>(), QuickReplyPolicy.decode("[]"))
    }

    @Test
    fun add_rejectsBlankAndEnforces27ItemCap() {
        assertNull(QuickReplyPolicy.add(emptyList(), ""))
        assertNull(QuickReplyPolicy.add(emptyList(), "   \n\t  "))

        val added = QuickReplyPolicy.add(listOf("One"), "  Two  ")
        assertEquals(listOf("One", "Two"), added)

        val full = (1..QuickReplyPolicy.MAX_QUICK_REPLIES).map { "Phrase $it" }
        assertNull(QuickReplyPolicy.add(full, "Overflow"))
    }

    @Test
    fun editDeleteAndReorder_updateListCorrectly() {
        val base = listOf("First", "Second", "Third")

        assertEquals(listOf("First", "Updated", "Third"), QuickReplyPolicy.edit(base, 1, "  Updated  "))
        assertNull(QuickReplyPolicy.edit(base, 1, "   "))
        assertNull(QuickReplyPolicy.edit(base, 5, "Out of bounds"))

        assertEquals(listOf("First", "Third"), QuickReplyPolicy.delete(base, 1))
        assertEquals(listOf("Second", "First", "Third"), QuickReplyPolicy.move(base, 1, -1))
        assertEquals(base, QuickReplyPolicy.move(base, 0, -1))
        assertEquals(listOf("First", "Third", "Second"), QuickReplyPolicy.move(base, 1, 1))
        assertEquals(base, QuickReplyPolicy.move(base, 2, 1))
    }

    @Test
    fun prefKeyForSlot_isolatesAccountSlots() {
        assertEquals("pref_quick_replies_acct1", QuickReplyPolicy.prefKeyForSlot(1))
        assertEquals("pref_quick_replies_acct2", QuickReplyPolicy.prefKeyForSlot(2))
        assertEquals("pref_quick_replies_acct3", QuickReplyPolicy.prefKeyForSlot(3))
        assertEquals("pref_quick_replies_acct1", QuickReplyPolicy.prefKeyForSlot(99))
    }

    @Test
    fun formatReplyBanner_handlesPlainMessageAndQuote() {
        val msg =
            MessageModel(
                id = 10L,
                chatId = 1L,
                senderName = "Alex",
                text = "Are you free at 6?",
                time = "17:00",
                isOutbound = false,
            )
        assertEquals("↩ Replying to Alex: Are you free at 6?", QuickReplyPolicy.formatReplyBanner(msg, null))
        assertEquals(
            "↩ Quote Alex: \"free at 6\"",
            QuickReplyPolicy.formatReplyBanner(msg, QuoteChunk(text = "free at 6", position = 8)),
        )
    }
}
