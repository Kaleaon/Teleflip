package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotActiveUsersLabelTest {
    @Test
    fun usedBotShowsCountSuffixAndSpokenHint() {
        assertEquals(" · 1 active user", BotActiveUsersLabel.metaSuffix(1).resolveForTest())
        assertEquals("1 active user", BotActiveUsersLabel.contentDescription(1).resolveForTest())
        assertEquals(" · 1234 active users", BotActiveUsersLabel.metaSuffix(1234).resolveForTest())
        assertEquals("1234 active users", BotActiveUsersLabel.contentDescription(1234).resolveForTest())
    }

    @Test
    fun unknownOrUnusedBotRendersNothing() {
        assertNull(BotActiveUsersLabel.metaSuffix(0).resolveForTest())
        assertNull(BotActiveUsersLabel.contentDescription(0).resolveForTest())
        assertNull(BotActiveUsersLabel.metaSuffix(-5).resolveForTest())
        assertEquals(0, BotActiveUsersLabel.normalize(null))
        assertEquals(0, BotActiveUsersLabel.normalize(-5))
        assertEquals(7, BotActiveUsersLabel.normalize(7))
    }
}
