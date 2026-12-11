package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GiveawayLaunchPolicyTest {
    private val premium =
        GiveawayBoostPolicy.Prepaid(
            id = 42L,
            winnerCount = 3,
            monthCount = 3,
            boostCount = 12,
        )

    @Test
    fun selectionDateAddsWholeDays() {
        assertEquals(
            1_700_000_000 + 86_400,
            GiveawayLaunchPolicy.selectionDate(1_700_000_000L, 1),
        )
        assertEquals(
            1_700_000_000 + 7 * 86_400,
            GiveawayLaunchPolicy.selectionDate(1_700_000_000L, 7),
        )
    }

    @Test
    fun selectionDateRejectsUnofferedDurations() {
        // Anything not on the D-pad menu falls back to 1 day,
        // never a date in the past or an unbounded run.
        assertEquals(
            1_700_000_000 + 86_400,
            GiveawayLaunchPolicy.selectionDate(1_700_000_000L, 0),
        )
        assertEquals(
            1_700_000_000 + 86_400,
            GiveawayLaunchPolicy.selectionDate(1_700_000_000L, 365),
        )
    }

    @Test
    fun launchLabelNamesWinnersAndPrize() {
        assertEquals(
            "🎁 Launch giveaway: 3 winners × 3 months of Premium...",
            GiveawayLaunchPolicy.launchLabel(premium),
        )
        assertEquals(
            "🎁 Launch giveaway: 1 winner × 500 Stars...",
            GiveawayLaunchPolicy.launchLabel(
                GiveawayBoostPolicy.Prepaid(
                    id = 7L,
                    winnerCount = 1,
                    starCount = 500,
                ),
            ),
        )
    }

    @Test
    fun durationAndConfirmLabelsArePlainWords() {
        assertEquals(
            "Winners picked in 1 day",
            GiveawayLaunchPolicy.durationLabel(1),
        )
        assertEquals(
            "Winners picked in 3 days",
            GiveawayLaunchPolicy.durationLabel(3),
        )
        val confirm = GiveawayLaunchPolicy.confirmLabel(premium, 3)
        assertTrue(confirm.contains("3 winners × 3 months of Premium"))
        assertTrue(confirm.contains("winners picked in 3 days"))
        assertTrue(confirm.contains("all members eligible"))
        assertTrue(confirm.contains("nothing new is bought"))
    }
}
