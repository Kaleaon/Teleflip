package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatActionBarLabelTest {
    @Test
    fun metaSuffixNamesEachBarKind() {
        assertEquals(" · report spam", ChatActionBarLabel.metaSuffix(1).resolveForTest())
        assertEquals(" · add contact", ChatActionBarLabel.metaSuffix(2).resolveForTest())
        assertEquals(
            " · share phone number",
            ChatActionBarLabel.metaSuffix(3).resolveForTest(),
        )
        assertEquals(" · report or block", ChatActionBarLabel.metaSuffix(4).resolveForTest())
        assertEquals(" · invite members", ChatActionBarLabel.metaSuffix(5).resolveForTest())
        assertEquals(" · join request", ChatActionBarLabel.metaSuffix(6).resolveForTest())
        assertEquals(" · bot invite", ChatActionBarLabel.metaSuffix(7).resolveForTest())
    }

    @Test
    fun noBarRendersNothing() {
        assertNull(ChatActionBarLabel.metaSuffix(0).resolveForTest())
        assertNull(ChatActionBarLabel.contentDescription(0).resolveForTest())
        assertNull(ChatActionBarLabel.metaSuffix(99).resolveForTest())
        assertNull(ChatActionBarLabel.contentDescription(-1).resolveForTest())
    }

    @Test
    fun contentDescriptionSpeaksEachBarKind() {
        assertEquals(
            "action bar: report spam",
            ChatActionBarLabel.contentDescription(1).resolveForTest(),
        )
        assertEquals(
            "action bar: report, add or block",
            ChatActionBarLabel.contentDescription(4).resolveForTest(),
        )
        assertEquals(
            "action bar: bot invite",
            ChatActionBarLabel.contentDescription(7).resolveForTest(),
        )
    }
}
