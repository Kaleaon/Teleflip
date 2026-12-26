// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import com.teleflip.app.model.ChatType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForwardTargetCategoryTest {
    @Test
    fun categoriesMatchOnlyTheirOwnType() {
        assertTrue(ForwardTargetCategory.PERSONAL.matches(ChatType.DIRECT))
        assertFalse(ForwardTargetCategory.PERSONAL.matches(ChatType.BOT))
        assertTrue(ForwardTargetCategory.GROUPS.matches(ChatType.GROUP))
        assertFalse(ForwardTargetCategory.GROUPS.matches(ChatType.CHANNEL))
        assertTrue(ForwardTargetCategory.CHANNELS.matches(ChatType.CHANNEL))
        assertFalse(ForwardTargetCategory.CHANNELS.matches(ChatType.GROUP))
        assertTrue(ForwardTargetCategory.BOTS.matches(ChatType.BOT))
        assertFalse(ForwardTargetCategory.BOTS.matches(ChatType.DIRECT))
    }

    @Test
    fun allMatchesEveryType() {
        ChatType.values().forEach { type ->
            assertTrue(ForwardTargetCategory.ALL.matches(type))
        }
    }

    @Test
    fun availableOffersAllPlusOnlyPopulatedCategories() {
        val types = listOf(ChatType.DIRECT, ChatType.BOT, ChatType.BOT, ChatType.GROUP)
        assertEquals(
            listOf(
                ForwardTargetCategory.ALL,
                ForwardTargetCategory.PERSONAL,
                ForwardTargetCategory.GROUPS,
                ForwardTargetCategory.BOTS,
            ),
            ForwardTargetCategory.available(types),
        )
    }

    @Test
    fun availableIsEmptyWithoutTargets() {
        assertEquals(emptyList<ForwardTargetCategory>(), ForwardTargetCategory.available(emptyList()))
    }

    @Test
    fun countsAndMenuLabels() {
        val types = listOf(ChatType.DIRECT, ChatType.BOT, ChatType.BOT)
        assertEquals(3, ForwardTargetCategory.countIn(ForwardTargetCategory.ALL, types))
        assertEquals(2, ForwardTargetCategory.countIn(ForwardTargetCategory.BOTS, types))
        assertEquals(0, ForwardTargetCategory.countIn(ForwardTargetCategory.CHANNELS, types))
        assertEquals("Bots (2)", ForwardTargetCategory.BOTS.menuLabel(2))
        assertEquals("All chats (3)", ForwardTargetCategory.ALL.menuLabel(3))
    }

    @Test
    fun rowsNameTheTypeInPlainWords() {
        assertEquals("↪ Erin — Person", ForwardTargetCategory.rowLabel("Erin", ChatType.DIRECT))
        assertEquals(
            "↪ Erin — Person (secret chat)",
            ForwardTargetCategory.rowLabel("Erin", ChatType.DIRECT, isSecretChat = true),
        )
        assertEquals("↪ Family — Group", ForwardTargetCategory.rowLabel("Family", ChatType.GROUP))
        assertEquals("↪ Linkpoint — Channel", ForwardTargetCategory.rowLabel("Linkpoint", ChatType.CHANNEL))
        assertEquals("↪ Helper — Bot", ForwardTargetCategory.rowLabel("Helper", ChatType.BOT))
    }

    @Test
    fun tabLabelsUseCompactInlineCopy() {
        assertEquals("All", ForwardTargetCategory.ALL.tabLabel)
        assertEquals("Personal", ForwardTargetCategory.PERSONAL.tabLabel)
        assertEquals("Groups", ForwardTargetCategory.GROUPS.tabLabel)
        assertEquals("Channels", ForwardTargetCategory.CHANNELS.tabLabel)
        assertEquals("Bots", ForwardTargetCategory.BOTS.tabLabel)
    }
}
