package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveLocationSharePolicyTest {
    @Test
    fun offeredDurationsMatchOtherClients() {
        assertEquals(listOf(900, 3600, 28800), LiveLocationSharePolicy.DURATIONS_SECONDS)
        assertTrue(LiveLocationSharePolicy.isOfferedDuration(3600))
        assertFalse(LiveLocationSharePolicy.isOfferedDuration(0))
        assertFalse(LiveLocationSharePolicy.isOfferedDuration(1234))
    }

    @Test
    fun menuLabelsArePlainWords() {
        assertEquals(
            "Share live location for 15 minutes",
            LiveLocationSharePolicy.menuLabel(900).resolveForTest(),
        )
        assertEquals(
            "Share live location for 1 hour",
            LiveLocationSharePolicy.menuLabel(3600).resolveForTest(),
        )
        assertEquals(
            "Share live location for 8 hours",
            LiveLocationSharePolicy.menuLabel(28800).resolveForTest(),
        )
    }

    @Test
    fun refreshWaitsForTheInterval() {
        val start = 1_000_000L
        val expires = start + 900_000L
        assertFalse(LiveLocationSharePolicy.shouldRefresh(start, expires, start + 59_000L))
        assertTrue(LiveLocationSharePolicy.shouldRefresh(start, expires, start + 60_000L))
    }

    @Test
    fun refreshNeverRevivesAnExpiredShare() {
        val start = 1_000_000L
        val expires = start + 900_000L
        assertFalse(LiveLocationSharePolicy.shouldRefresh(start, expires, expires))
        assertFalse(LiveLocationSharePolicy.shouldRefresh(start, expires, expires + 60_000L))
    }
}
