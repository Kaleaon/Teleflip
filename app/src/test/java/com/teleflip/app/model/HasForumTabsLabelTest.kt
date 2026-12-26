package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HasForumTabsLabelTest {
    @Test
    fun forumTabsShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 forum tabs",
            HasForumTabsLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "forum tabs",
            HasForumTabsLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(HasForumTabsLabel.metaSuffix(false).resolveForTest())
        assertNull(HasForumTabsLabel.contentDescription(false).resolveForTest())
    }
}
