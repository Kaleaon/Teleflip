package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnreadReactionsLabelTest {
    @Test
    fun noUnreadReactionsRendersNothing() {
        assertNull(UnreadReactionsLabel.metaSuffix(0))
        assertNull(UnreadReactionsLabel.contentDescription(0))
        assertNull(UnreadReactionsLabel.metaSuffix(-1))
        assertNull(UnreadReactionsLabel.contentDescription(-1))
    }

    @Test
    fun oneUnreadReactionRendersSingularForms() {
        assertEquals(
            " · 1 new reaction",
            UnreadReactionsLabel.metaSuffix(1),
        )
        assertEquals(
            "1 unread reaction",
            UnreadReactionsLabel.contentDescription(1),
        )
    }

    @Test
    fun manyUnreadReactionsRenderPluralForms() {
        assertEquals(
            " · 3 new reactions",
            UnreadReactionsLabel.metaSuffix(3),
        )
        assertEquals(
            "3 unread reactions",
            UnreadReactionsLabel.contentDescription(3),
        )
    }
}
