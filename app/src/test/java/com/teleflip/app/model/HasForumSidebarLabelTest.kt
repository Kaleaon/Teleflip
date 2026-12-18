package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HasForumSidebarLabelTest {
    @Test
    fun sidebarForumShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 forum sidebar",
            HasForumSidebarLabel.metaSuffix(true),
        )
        assertEquals(
            "forum sidebar shown",
            HasForumSidebarLabel.contentDescription(true),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(HasForumSidebarLabel.metaSuffix(false))
        assertNull(HasForumSidebarLabel.contentDescription(false))
    }
}
