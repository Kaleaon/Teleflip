package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaidMessagePolicyTest {
    @Test
    fun bannerTextFormatsSingularAndPlural() {
        assertEquals("⭐ Paid chat: 1 Star per message", PaidMessagePolicy.bannerText(1L))
        assertEquals("⭐ Paid chat: 50 Stars per message", PaidMessagePolicy.bannerText(50L))
    }

    @Test
    fun sendButtonLabelReflectsPaidPriceAndEditBypass() {
        assertEquals("Send", PaidMessagePolicy.sendButtonLabel(0L, isEditing = false))
        assertEquals("Send ⭐ 25", PaidMessagePolicy.sendButtonLabel(25L, isEditing = false))
        assertEquals("Send", PaidMessagePolicy.sendButtonLabel(25L, isEditing = true))
    }

    @Test
    fun shouldRequireConfirmationOnlyForPositivePriceWhenNotEditing() {
        assertFalse(PaidMessagePolicy.shouldRequireConfirmation(0L, isEditing = false))
        assertFalse(PaidMessagePolicy.shouldRequireConfirmation(-5L, isEditing = false))
        assertFalse(PaidMessagePolicy.shouldRequireConfirmation(50L, isEditing = true))
        assertTrue(PaidMessagePolicy.shouldRequireConfirmation(50L, isEditing = false))
    }

    @Test
    fun confirmMessageIncludesRecipientPriceAndAlbumCount() {
        val single = PaidMessagePolicy.confirmMessage("Alice", 50L, messageCount = 1, isPriceUpdate = false)
        assertTrue(single.contains("Alice"))
        assertTrue(single.contains("50 Telegram Stars"))

        val album = PaidMessagePolicy.confirmMessage("Alice", 10L, messageCount = 3, isPriceUpdate = false)
        assertTrue(album.contains("3 items"))
        assertTrue(album.contains("30 Telegram Stars"))
        assertTrue(album.contains("10 Stars each"))

        val updated = PaidMessagePolicy.confirmMessage("Alice", 75L, messageCount = 1, isPriceUpdate = true)
        assertTrue(updated.contains("now requires 75 Telegram Stars"))
        assertEquals("Updated Star Price", PaidMessagePolicy.confirmTitle(isPriceUpdate = true))
        assertEquals("Pay 30 Stars", PaidMessagePolicy.confirmButtonLabel(30L))
    }

    @Test
    fun paidMessageSettingsPolicyValidatesBoundsAndFormatsLabels() {
        assertTrue(PaidMessageSettingsPolicy.isValidStarCount(0L))
        assertTrue(PaidMessageSettingsPolicy.isValidStarCount(10_000L))
        assertFalse(PaidMessageSettingsPolicy.isValidStarCount(-1L))
        assertFalse(PaidMessageSettingsPolicy.isValidStarCount(10_001L))

        assertEquals(0L, PaidMessageSettingsPolicy.parseCustomStarCount("0"))
        assertEquals(250L, PaidMessageSettingsPolicy.parseCustomStarCount(" 250 "))
        assertNull(PaidMessageSettingsPolicy.parseCustomStarCount("abc"))
        assertNull(PaidMessageSettingsPolicy.parseCustomStarCount("20000"))

        assertEquals("Off", PaidMessageSettingsPolicy.label(0L))
        assertEquals("1 Star", PaidMessageSettingsPolicy.label(1L))
        assertEquals("50 Stars", PaidMessageSettingsPolicy.label(50L))
        assertEquals("⭐ Paid Messages (Off)...", PaidMessageSettingsPolicy.rowLabel(0L))
        assertEquals("⭐ Paid Messages (50 Stars)...", PaidMessageSettingsPolicy.rowLabel(50L))
        assertTrue(PaidMessageSettingsPolicy.menuLabel(50L, currentStarCount = 50L).startsWith("✅ "))
        assertTrue(PaidMessageSettingsPolicy.menuLabel(25L, currentStarCount = 50L).startsWith("⭐ "))

        assertTrue(
            PaidMessageSettingsPolicy.canSet(
                status = GroupInfoEditPolicy.SelfStatus.CREATOR,
                adminCanChangeInfo = false,
                isSupergroup = true,
                canEnablePaidMessages = true,
                currentStarCount = 0L,
            ),
        )
        assertTrue(
            PaidMessageSettingsPolicy.canSet(
                status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                adminCanChangeInfo = true,
                isSupergroup = true,
                canEnablePaidMessages = false,
                currentStarCount = 25L,
            ),
        )
        assertFalse(
            PaidMessageSettingsPolicy.canSet(
                status = GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
                adminCanChangeInfo = false,
                isSupergroup = true,
                canEnablePaidMessages = true,
                currentStarCount = 25L,
            ),
        )
        assertFalse(
            PaidMessageSettingsPolicy.canSet(
                status = GroupInfoEditPolicy.SelfStatus.CREATOR,
                adminCanChangeInfo = true,
                isSupergroup = false,
                canEnablePaidMessages = true,
                currentStarCount = 0L,
            ),
        )
    }

    @Test
    fun starsPaymentErrorMatcherDetectsAllowPaymentRequiredAndInsufficientStars() {
        assertTrue(StarsPaymentErrorMatcher.isAllowPaymentRequiredError("ALLOW_PAYMENT_REQUIRED"))
        assertTrue(StarsPaymentErrorMatcher.isAllowPaymentRequiredError("ALLOW_PAYMENT_REQUIRED_50"))
        assertTrue(StarsPaymentErrorMatcher.isAllowPaymentRequiredError("Allow payment required"))
        assertFalse(StarsPaymentErrorMatcher.isAllowPaymentRequiredError("BALANCE_TOO_LOW"))

        assertEquals(50L, StarsPaymentErrorMatcher.extractRequiredStars("ALLOW_PAYMENT_REQUIRED_50"))
        assertEquals(125L, StarsPaymentErrorMatcher.extractRequiredStars("error: allow_payment_required_125"))
        assertNull(StarsPaymentErrorMatcher.extractRequiredStars("ALLOW_PAYMENT_REQUIRED"))
        assertNull(StarsPaymentErrorMatcher.extractRequiredStars("BALANCE_TOO_LOW"))

        assertTrue(StarsPaymentErrorMatcher.isInsufficientStarsError("BALANCE_TOO_LOW"))
        assertTrue(StarsPaymentErrorMatcher.isInsufficientStarsError("STARS_BALANCE_TOO_LOW"))
        assertTrue(StarsPaymentErrorMatcher.isInsufficientStarsError("Not enough stars"))
        assertFalse(StarsPaymentErrorMatcher.isInsufficientStarsError("ALLOW_PAYMENT_REQUIRED_50"))
    }
}
