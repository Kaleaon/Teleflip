package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmojiStatusExpiryLabelTest {
    @Test
    fun unknownOrPastExpiryRendersNothing() {
        assertNull(EmojiStatusExpiryLabel.metaSuffix(0, NOW).resolveForTest())
        assertNull(EmojiStatusExpiryLabel.contentDescription(0, NOW).resolveForTest())
        assertNull(EmojiStatusExpiryLabel.metaSuffix((NOW - 60L).toInt(), NOW).resolveForTest())
        assertNull(EmojiStatusExpiryLabel.metaSuffix(NOW.toInt(), NOW).resolveForTest())
    }

    @Test
    fun futureExpiryCountsDownInLargestUnit() {
        assertEquals(
            " · emoji status ends in 30 minutes",
            EmojiStatusExpiryLabel.metaSuffix((NOW + 1800L).toInt(), NOW).resolveForTest(),
        )
        assertEquals(
            "emoji status ends in 1 hour",
            EmojiStatusExpiryLabel.contentDescription((NOW + 3600L).toInt(), NOW).resolveForTest(),
        )
        assertEquals(
            " · emoji status ends in 3 days",
            EmojiStatusExpiryLabel.metaSuffix((NOW + 3L * 86400L).toInt(), NOW).resolveForTest(),
        )
    }

    private companion object {
        const val NOW = 1800000000L
    }
}
