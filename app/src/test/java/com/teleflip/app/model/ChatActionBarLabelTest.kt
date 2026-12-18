package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatActionBarLabelTest {
    @Test
    fun metaSuffixNamesEachBarKind() {
        assertEquals(" · report spam", ChatActionBarLabel.metaSuffix(1))
        assertEquals(" · add contact", ChatActionBarLabel.metaSuffix(2))
        assertEquals(
            " · share phone number",
            ChatActionBarLabel.metaSuffix(3),
        )
        assertEquals(" · report or block", ChatActionBarLabel.metaSuffix(4))
        assertEquals(" · invite members", ChatActionBarLabel.metaSuffix(5))
        assertEquals(" · join request", ChatActionBarLabel.metaSuffix(6))
        assertEquals(" · bot invite", ChatActionBarLabel.metaSuffix(7))
    }

    @Test
    fun noBarRendersNothing() {
        assertNull(ChatActionBarLabel.metaSuffix(0))
        assertNull(ChatActionBarLabel.contentDescription(0))
        assertNull(ChatActionBarLabel.metaSuffix(99))
        assertNull(ChatActionBarLabel.contentDescription(-1))
    }

    @Test
    fun contentDescriptionSpeaksEachBarKind() {
        assertEquals(
            "action bar: report spam",
            ChatActionBarLabel.contentDescription(1),
        )
        assertEquals(
            "action bar: report, add or block",
            ChatActionBarLabel.contentDescription(4),
        )
        assertEquals(
            "action bar: bot invite",
            ChatActionBarLabel.contentDescription(7),
        )
    }
}
