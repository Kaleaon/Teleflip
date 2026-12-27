package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UserRatingLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(UserRatingLabel.metaSuffix(0, false, 0).resolveForTest())
        assertNull(UserRatingLabel.contentDescription(0, false, 0).resolveForTest())
        assertNull(UserRatingLabel.metaSuffix(-1, false, -1).resolveForTest())
        assertNull(UserRatingLabel.contentDescription(-1, false, -1).resolveForTest())
        assertNull(UserRatingLabel.metaSuffix(0, true, 0).resolveForTest())
        assertNull(UserRatingLabel.contentDescription(0, true, 0).resolveForTest())
        // Pending equal to current, or none, stays silent.
        assertEquals(" · rating level 3", UserRatingLabel.metaSuffix(3, false, 3).resolveForTest())
        assertEquals("Telegram rating level 3", UserRatingLabel.contentDescription(3, false, 0).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · rating level 3",
            UserRatingLabel.metaSuffix(3, false, 0).resolveForTest(),
        )
        assertEquals(
            "Telegram rating level 3",
            UserRatingLabel.contentDescription(3, false, 0).resolveForTest(),
        )
        assertEquals(
            " · rating level 3 (maximum)",
            UserRatingLabel.metaSuffix(3, true, 3).resolveForTest(),
        )
        assertEquals(
            "Telegram rating level 3, maximum level reached",
            UserRatingLabel.contentDescription(3, true, 0).resolveForTest(),
        )
        assertEquals(
            " · rating level 3, level 4 pending",
            UserRatingLabel.metaSuffix(3, false, 4).resolveForTest(),
        )
        assertEquals(
            "Telegram rating level 3, level 4 pending",
            UserRatingLabel.contentDescription(3, false, 4).resolveForTest(),
        )
        assertEquals(
            " · rating level 3 (maximum), level 2 pending",
            UserRatingLabel.metaSuffix(3, true, 2).resolveForTest(),
        )
        assertEquals(
            "Telegram rating level 3, maximum level reached, level 2 pending",
            UserRatingLabel.contentDescription(3, true, 2).resolveForTest(),
        )
        assertEquals(
            " · rating level 4 pending",
            UserRatingLabel.metaSuffix(0, false, 4).resolveForTest(),
        )
        assertEquals(
            "Telegram rating level 4 pending",
            UserRatingLabel.contentDescription(0, false, 4).resolveForTest(),
        )
        // 1799107200 = Jan 5, 2027 UTC; date shows only
        // beside a pending level, never on its own.
        assertEquals(
            " · rating level 3, level 4 pending from Jan 5, 2027",
            UserRatingLabel.metaSuffix(3, false, 4, 1799107200).resolveForTest(),
        )
        assertEquals(
            "Telegram rating level 3, level 4 pending from January 5, 2027",
            UserRatingLabel.contentDescription(3, false, 4, 1799107200).resolveForTest(),
        )
        assertEquals(
            " · rating level 4 pending from Jan 5, 2027",
            UserRatingLabel.metaSuffix(0, false, 4, 1799107200).resolveForTest(),
        )
        assertEquals(
            " · rating level 3",
            UserRatingLabel.metaSuffix(3, false, 3, 1799107200).resolveForTest(),
        )
        assertEquals(
            " · rating level 3, level 4 pending",
            UserRatingLabel.metaSuffix(3, false, 4, 0).resolveForTest(),
        )
        assertEquals(
            " · rating level 3, level 4 pending",
            UserRatingLabel.metaSuffix(3, false, 4, -1).resolveForTest(),
        )
    }

    @Test
    fun progressPercentDerivesAndRendersPositiveOnly() {
        assertEquals(42, UserRatingLabel.progressPercentOf(142L, 100L, 200L, false))
        assertEquals(0, UserRatingLabel.progressPercentOf(100L, 100L, 200L, false))
        assertEquals(0, UserRatingLabel.progressPercentOf(90L, 100L, 200L, false))
        assertEquals(0, UserRatingLabel.progressPercentOf(200L, 100L, 200L, true))
        assertEquals(0, UserRatingLabel.progressPercentOf(150L, 200L, 200L, false))
        assertEquals(99, UserRatingLabel.progressPercentOf(500L, 100L, 200L, false))
        assertEquals(
            " · rating level 3, 42% to next level",
            UserRatingLabel.metaSuffix(3, false, 0, 0, 42).resolveForTest(),
        )
        assertEquals(
            "Telegram rating level 3, 42% to next level, level 4 pending",
            UserRatingLabel.contentDescription(3, false, 4, 0, 42).resolveForTest(),
        )
        // Maximum, unrated, or out-of-range progress stays silent.
        assertEquals(
            " · rating level 3 (maximum)",
            UserRatingLabel.metaSuffix(3, true, 0, 0, 42).resolveForTest(),
        )
        assertEquals(
            " · rating level 4 pending",
            UserRatingLabel.metaSuffix(0, false, 4, 0, 42).resolveForTest(),
        )
        assertEquals(" · rating level 3", UserRatingLabel.metaSuffix(3, false, 0, 0, 100).resolveForTest())
        assertEquals(" · rating level 3", UserRatingLabel.metaSuffix(3, false, 0, 0, -1).resolveForTest())
    }
}
