package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HasForumTabsLabelTest {
    @Test
    fun forumTabsShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 forum tabs",
            HasForumTabsLabel.metaSuffix(true),
        )
        assertEquals(
            "forum tabs",
            HasForumTabsLabel.contentDescription(true),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(HasForumTabsLabel.metaSuffix(false))
        assertNull(HasForumTabsLabel.contentDescription(false))
    }
}
