// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForumTopicCreatePolicyTest {
    @Test
    fun `blank names are refused in plain words`() {
        assertEquals(
            "Give the topic a name first.",
            ForumTopicCreatePolicy.nameError("   "),
        )
    }

    @Test
    fun `names over the telegram cap are refused`() {
        val long = "x".repeat(ForumTopicCreatePolicy.MAX_NAME_LENGTH + 1)
        assertTrue(ForumTopicCreatePolicy.nameError(long)!!.contains("128"))
        assertNull(
            ForumTopicCreatePolicy.nameError(
                "x".repeat(ForumTopicCreatePolicy.MAX_NAME_LENGTH),
            ),
        )
    }

    @Test
    fun `normalize trims ends and keeps inner spacing`() {
        assertEquals("Big  News", ForumTopicCreatePolicy.normalizeName("  Big  News "))
        assertNull(ForumTopicCreatePolicy.nameError("  Big News "))
    }

    @Test
    fun `icon colours are the six standard choices`() {
        assertEquals(6, ForumTopicCreatePolicy.iconColours.size)
        assertEquals(0x6FB9F0, ForumTopicCreatePolicy.iconColours.first().colour)
        assertEquals(
            ForumTopicCreatePolicy.iconColours.size,
            ForumTopicCreatePolicy.iconColours.map { it.colour }.toSet().size,
        )
    }

    @Test
    fun `icon emoji follows colour and custom emoji presence`() {
        assertEquals("🔵", ForumTopicCreatePolicy.iconEmojiFor(0x6FB9F0, 0L))
        assertEquals("🔴", ForumTopicCreatePolicy.iconEmojiFor(0xFB6F5F, 0L))
        assertEquals("✨", ForumTopicCreatePolicy.iconEmojiFor(0x6FB9F0, 42L))
        assertEquals("💬", ForumTopicCreatePolicy.iconEmojiFor(0, 0L))
        assertEquals("💬", ForumTopicCreatePolicy.iconEmojiFor(0x123456, 0L))
    }

    @Test
    fun `menu and toast labels name the topic`() {
        assertTrue(ForumTopicCreatePolicy.colourMenuTitle(" News ").contains("News"))
        assertEquals(
            "Creating topic: News…",
            ForumTopicCreatePolicy.creatingLabel(" News "),
        )
    }
}
