package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HasForumSidebarLabelTest {
    @Test
    fun sidebarForumShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 forum sidebar",
            HasForumSidebarLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "forum sidebar shown",
            HasForumSidebarLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(HasForumSidebarLabel.metaSuffix(false).resolveForTest())
        assertNull(HasForumSidebarLabel.contentDescription(false).resolveForTest())
    }
}
