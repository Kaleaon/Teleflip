package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GiveawayBoostPolicyTest {
    @Test
    fun prizeLabelCoversPremiumStarsAndUnknown() {
        assertEquals("1 month of Premium", GiveawayBoostPolicy.prizeLabel(1, 0))
        assertEquals(
            "3 months of Premium",
            GiveawayBoostPolicy.prizeLabel(3, 0),
        )
        assertEquals("1 Star", GiveawayBoostPolicy.prizeLabel(0, 1))
        assertEquals("500 Stars", GiveawayBoostPolicy.prizeLabel(0, 500))
        assertEquals("a prize", GiveawayBoostPolicy.prizeLabel(0, 0))
    }

    @Test
    fun giveawayLabelNamesWinnersPrizeAndPickDate() {
        // 2026-12-20T00:00:00Z
        val label =
            GiveawayBoostPolicy.giveawayLabel(
                GiveawayBoostPolicy.Giveaway(
                    winnerCount = 10,
                    monthCount = 3,
                    winnersSelectionDate = 1797724800,
                ),
            )
        assertEquals(
            "🎁 [Giveaway: 10 winners × 3 months of Premium" +
                " — winners picked 2026-12-20]",
            label,
        )
    }

    @Test
    fun giveawayLabelCarriesDescriptionAndNewMembersOnly() {
        val label =
            GiveawayBoostPolicy.giveawayLabel(
                GiveawayBoostPolicy.Giveaway(
                    winnerCount = 1,
                    starCount = 1000,
                    prizeDescription = "Holiday draw",
                    onlyNewMembers = true,
                ),
            )
        assertEquals(
            "🎁 [Giveaway: 1 winner × 1000 Stars" +
                " (Holiday draw, new members only)]",
            label,
        )
    }

    @Test
    fun giveawayLabelNamesPublicWinnersChatsAndCountries() {
        assertEquals(
            "🎁 [Giveaway: 2 winners × 1 month of Premium" +
                " (public winners, also in 1 other chat," +
                " countries: US, CA)]",
            GiveawayBoostPolicy.giveawayLabel(
                GiveawayBoostPolicy.Giveaway(
                    winnerCount = 2,
                    monthCount = 1,
                    hasPublicWinners = true,
                    additionalChatCount = 1,
                    countryCodes = "US,CA",
                ),
            ),
        )
        assertEquals(
            "🏆 [Giveaway winners: 3 winners × 500 Stars" +
                " (also in 4 other chats)]",
            GiveawayBoostPolicy.winnersLabel(
                GiveawayBoostPolicy.Winners(
                    winnerCount = 3,
                    starCount = 500,
                    additionalChatCount = 4,
                ),
            ),
        )
    }

    @Test
    fun winnersLabelCoversUnclaimedAndRefund() {
        assertEquals(
            "🏆 [Giveaway winners: 5 winners × 1 month of Premium" +
                ", 2 unclaimed]",
            GiveawayBoostPolicy.winnersLabel(
                GiveawayBoostPolicy.Winners(
                    winnerCount = 5,
                    monthCount = 1,
                    unclaimedPrizeCount = 2,
                ),
            ),
        )
        assertEquals(
            "🎁 [Giveaway refunded]",
            GiveawayBoostPolicy.winnersLabel(
                GiveawayBoostPolicy.Winners(winnerCount = 5, wasRefunded = true),
            ),
        )
        assertEquals(
            "🏆 [Giveaway winners: 1 winner × 500 Stars" +
                " — winners picked 2025-01-01" +
                " (Holiday draw, new members only)]",
            GiveawayBoostPolicy.winnersLabel(
                GiveawayBoostPolicy.Winners(
                    winnerCount = 1,
                    starCount = 500,
                    prizeDescription = "Holiday draw",
                    onlyNewMembers = true,
                    actualWinnersSelectionDate = 1735689600,
                ),
            ),
        )
    }

    @Test
    fun completedAndStarsLabels() {
        assertEquals(
            "🎁 [Stars giveaway finished: 1 winner, 1 unclaimed]",
            GiveawayBoostPolicy.completedLabel(1, true, 1),
        )
        assertEquals(
            "⭐ [Won 250 Stars in a giveaway — unclaimed]",
            GiveawayBoostPolicy.starsLabel(250, true, true),
        )
        assertEquals(
            "⭐ [Gifted 50 Stars]",
            GiveawayBoostPolicy.starsLabel(50, false),
        )
    }

    @Test
    fun giftCodeLabelNeverCarriesTheCode() {
        val label =
            GiveawayBoostPolicy.giftCodeLabel(
                monthCount = 6,
                dayCount = 0,
                isFromGiveaway = true,
                isUnclaimed = true,
            )
        assertEquals(
            "🎁 [Premium gift code from a giveaway: 6 months — unclaimed]",
            label,
        )
        assertEquals(
            "💎 [Gifted Premium: 14 days]",
            GiveawayBoostPolicy.giftedPremiumLabel(0, 14),
        )
    }

    @Test
    fun boostLabelPluralizes() {
        assertEquals("🚀 [Boosted this chat]", GiveawayBoostPolicy.boostLabel(1))
        assertEquals(
            "🚀 [Boosted this chat ×4]",
            GiveawayBoostPolicy.boostLabel(4),
        )
    }

    @Test
    fun boostStatusLinesShowProgressAndPrepaid() {
        val lines =
            GiveawayBoostPolicy.boostStatusLines(
                GiveawayBoostPolicy.BoostStatus(
                    level = 2,
                    boostCount = 7,
                    nextLevelBoostCount = 10,
                    appliedSlotCount = 1,
                    premiumMemberCount = 40,
                    premiumMemberPercentage = 12.34,
                    boostUrl = "https://t.me/boost/example",
                    prepaidGiveaways =
                        listOf(
                            GiveawayBoostPolicy.Prepaid(
                                winnerCount = 3,
                                monthCount = 3,
                                boostCount = 12,
                            ),
                        ),
                ),
            )
        assertEquals("🚀 Boost level 2", lines[0])
        assertEquals("Boosts: 7 of 10 for level 3 (3 to go)", lines[1])
        assertTrue(lines.contains("Your boosts here: 1"))
        assertTrue(lines.contains("Premium members: 40 (12.3%)"))
        assertTrue(
            lines.contains(
                "🎁 Prepaid giveaway: 3 winners × 3 months of Premium" +
                    " (12 boosts)",
            ),
        )
        assertEquals("Boost link: https://t.me/boost/example", lines.last())
    }

    @Test
    fun boostStatusLinesHandleTopLevelAndEmpty() {
        val lines =
            GiveawayBoostPolicy.boostStatusLines(
                GiveawayBoostPolicy.BoostStatus(level = 10, boostCount = 99),
            )
        assertEquals(
            listOf("🚀 Boost level 10", "Boosts: 99 (top level)"),
            lines,
        )
    }
}
