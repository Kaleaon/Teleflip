// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StarGiftPolicyTest {
    @Test
    fun messageGiftLabelFormatsEmojiStarsFlagsAndNote() {
        val label =
            StarGiftPolicy.messageGiftLabel(
                StarGiftPolicy.GiftMessageSummary(
                    emoji = "🎂",
                    starCount = 25L,
                    noteText = "Happy birthday!",
                    isSaved = true,
                    canBeUpgraded = true,
                ),
            )
        assertTrue(label.startsWith("🎂 [Star Gift: 25 Stars]"))
        assertTrue(label.contains("Saved"))
        assertTrue(label.contains("Upgradable"))
        assertTrue(label.endsWith("• Happy birthday!"))
    }

    @Test
    fun messageGiftLabelUsesFallbackEmojiAndHandlesUpgradedAndConvertedFlags() {
        val upgraded =
            StarGiftPolicy.messageGiftLabel(
                StarGiftPolicy.GiftMessageSummary(
                    isUpgraded = true,
                    uniqueNumber = 42,
                    isPrivate = true,
                ),
            )
        assertEquals("🎁 [Upgraded Star Gift #42] (Private)", upgraded)

        val converted =
            StarGiftPolicy.messageGiftLabel(
                StarGiftPolicy.GiftMessageSummary(
                    starCount = 1L,
                    wasConverted = true,
                ),
            )
        assertEquals("🎁 [Star Gift: 1 Star] (Converted)", converted)
    }

    @Test
    fun upgradedGiftLabelFormatsTitleNumberStatusAndNote() {
        val label =
            StarGiftPolicy.upgradedGiftLabel(
                StarGiftPolicy.UpgradedGiftMessageSummary(
                    title = "Plush Pepe",
                    emoji = "🐸",
                    uniqueNumber = 777,
                    noteText = "Rare drop",
                    isSaved = true,
                    wasTransferred = true,
                ),
            )
        assertEquals("🐸 [Plush Pepe #777] (Saved, Transferred) • Rare drop", label)
    }

    @Test
    fun giftSummaryHeaderMatchesCompactCardLayout() {
        val header =
            StarGiftPolicy.giftSummaryHeader(
                StarGiftPolicy.ReceivedGiftSummary(
                    receivedGiftId = "gift-1",
                    senderLabel = "Ann",
                    starCount = 25L,
                    isSaved = true,
                    isPinned = true,
                    // 2026-12-01 UTC
                    date = 1_796_083_200,
                    noteText = "Happy birthday!",
                ),
            )
        val lines = header.lines()
        assertEquals("From Ann", lines[0])
        assertEquals("25 Stars • Saved • Pinned • 2026-12-01", lines[1])
        assertEquals("Happy birthday!", lines[2])
    }

    @Test
    fun eligibilityGatesRegularUpgradedAndConvertedGifts() {
        val regular =
            StarGiftPolicy.eligibility(
                StarGiftPolicy.ReceivedGiftSummary(
                    receivedGiftId = "g1",
                    senderUserId = 101L,
                    starCount = 25L,
                    sellStarCount = 21L,
                    upgradeStarCount = 25L,
                    canBeUpgraded = true,
                ),
            )
        assertTrue(regular.canToggleSave)
        assertTrue(regular.canTogglePin)
        assertTrue(regular.canConvert)
        assertEquals(21L, regular.convertStarCount)
        assertTrue(regular.canUpgrade)
        assertEquals(25L, regular.upgradeStarCount)
        assertTrue(regular.canSendBack)

        val prepaidUpgrade =
            StarGiftPolicy.eligibility(
                StarGiftPolicy.ReceivedGiftSummary(
                    receivedGiftId = "g2",
                    starCount = 50L,
                    upgradeStarCount = 25L,
                    prepaidUpgradeStarCount = 25L,
                    canBeUpgraded = true,
                ),
            )
        assertTrue(prepaidUpgrade.canUpgrade)
        assertEquals(0L, prepaidUpgrade.upgradeStarCount)

        val upgraded =
            StarGiftPolicy.eligibility(
                StarGiftPolicy.ReceivedGiftSummary(
                    receivedGiftId = "g3",
                    isUpgraded = true,
                    uniqueNumber = 9,
                    sellStarCount = 21L,
                    canBeUpgraded = true,
                ),
            )
        assertTrue(upgraded.canToggleSave)
        assertTrue(upgraded.canTogglePin)
        assertFalse(upgraded.canConvert)
        assertFalse(upgraded.canUpgrade)

        val converted =
            StarGiftPolicy.eligibility(
                StarGiftPolicy.ReceivedGiftSummary(
                    receivedGiftId = "g4",
                    wasConverted = true,
                    sellStarCount = 21L,
                    canBeUpgraded = true,
                ),
            )
        assertFalse(converted.canToggleSave)
        assertFalse(converted.canTogglePin)
        assertFalse(converted.canConvert)
        assertFalse(converted.canUpgrade)

        val nonOwner =
            StarGiftPolicy.eligibility(
                StarGiftPolicy.ReceivedGiftSummary(
                    receivedGiftId = "g5",
                    sellStarCount = 21L,
                    canBeUpgraded = true,
                ),
                isOwner = false,
            )
        assertFalse(nonOwner.canToggleSave)
        assertFalse(nonOwner.canTogglePin)
        assertFalse(nonOwner.canConvert)
        assertFalse(nonOwner.canUpgrade)
    }

    @Test
    fun confirmMessagesIncludeExactStarAmounts() {
        val received =
            StarGiftPolicy.ReceivedGiftSummary(
                receivedGiftId = "g1",
                starCount = 25L,
                sellStarCount = 21L,
                upgradeStarCount = 25L,
                canBeUpgraded = true,
            )
        assertTrue(StarGiftPolicy.confirmConvertMessage(received).contains("21 Stars"))
        assertTrue(StarGiftPolicy.confirmUpgradeMessage(received).contains("25 Stars"))

        val sendMsg =
            StarGiftPolicy.confirmSendMessage(
                recipientName = "Ann",
                gift =
                    StarGiftPolicy.AvailableGiftSummary(
                        giftId = 7L,
                        emoji = "🌹",
                        title = "Rose",
                        starCount = 50L,
                    ),
                note = "Cheers!",
                isPrivate = true,
            )
        assertTrue(sendMsg.contains("50 Stars"))
        assertTrue(sendMsg.contains("Ann"))
        assertTrue(sendMsg.contains("Cheers!"))
        assertTrue(sendMsg.contains("Hide your name"))
    }

    @Test
    fun formatErrorMapsKnownTdlibErrorsAndPreservesUnknownVerbatim() {
        assertEquals(
            StarsPaymentErrorMatcher.INSUFFICIENT_STARS_MESSAGE,
            StarGiftPolicy.formatError("BALANCE_TOO_LOW"),
        )
        assertTrue(StarGiftPolicy.formatError("STARGIFT_ALREADY_CONVERTED").contains("already converted"))
        assertTrue(StarGiftPolicy.formatError("STARGIFT_ALREADY_UPGRADED").contains("already been upgraded"))
        assertTrue(StarGiftPolicy.formatError("STARGIFT_USAGE_LIMITED").contains("sold out"))
        assertTrue(StarGiftPolicy.formatError("USER_GIFT_UNAVAILABLE").contains("does not accept"))
        assertEquals("Could not complete Star Gift request.", StarGiftPolicy.formatError("CUSTOM_TDLIB_ERROR"))
    }
}
