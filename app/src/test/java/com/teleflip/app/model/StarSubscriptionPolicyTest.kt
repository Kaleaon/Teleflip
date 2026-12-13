package com.teleflip.app.model

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class StarSubscriptionPolicyTest {
    @Test
    fun formatPricingHandlesMonthlySingularAndCustomPeriods() {
        assertEquals("50 Stars / month", StarSubscriptionPolicy.formatPricing(50, 2_592_000))
        assertEquals("1 Star / month", StarSubscriptionPolicy.formatPricing(1, 2_592_000))
        assertEquals("20 Stars / 7 days", StarSubscriptionPolicy.formatPricing(20, 7 * 86_400))
        assertEquals("50★/mo", StarSubscriptionPolicy.formatPricing(50, 2_592_000, compact = true))
    }

    @Test
    fun invitePreviewBodyIncludesMembersDescriptionAndPrice() {
        val body = StarSubscriptionPolicy.invitePreviewBody(420, "Exclusive updates", "100 Stars / month")
        assertEquals("420 members\nExclusive updates\n100 Stars / month", body)

        val noDesc = StarSubscriptionPolicy.invitePreviewBody(1, "   ", "Active subscription • Rejoin for free")
        assertEquals("1 member\nActive subscription • Rejoin for free", noDesc)
    }

    @Test
    fun statusAndRenewalCapabilitiesMatchSubscriptionState() {
        val nowMs = 1_700_000_000_000L
        val futureSec = 1_702_592_000
        val pastSec = 1_699_000_000

        val active =
            TdApi.StarSubscription(
                "sub_active",
                100L,
                futureSec,
                false,
                false,
                TdApi.StarSubscriptionPricing(2_592_000, 50),
                TdApi.StarSubscriptionTypeChannel(false, ""),
            )
        assertEquals(StarSubscriptionPolicy.Status.ACTIVE, StarSubscriptionPolicy.statusOf(active, nowMs))
        assertTrue(StarSubscriptionPolicy.canCancelRenewal(active, nowMs))
        assertFalse(StarSubscriptionPolicy.canResumeRenewal(active, nowMs))
        assertFalse(StarSubscriptionPolicy.canRejoinChannel(active))

        val expiring =
            TdApi.StarSubscription(
                "sub_expiring",
                101L,
                futureSec,
                false,
                true,
                TdApi.StarSubscriptionPricing(2_592_000, 75),
                TdApi.StarSubscriptionTypeChannel(true, "https://t.me/+rejoin"),
            )
        assertEquals(StarSubscriptionPolicy.Status.EXPIRING, StarSubscriptionPolicy.statusOf(expiring, nowMs))
        assertTrue(StarSubscriptionPolicy.canCancelRenewal(expiring, nowMs))
        assertTrue(StarSubscriptionPolicy.canRejoinChannel(expiring))

        val canceled =
            TdApi.StarSubscription(
                "sub_canceled",
                102L,
                futureSec,
                true,
                false,
                TdApi.StarSubscriptionPricing(2_592_000, 30),
                TdApi.StarSubscriptionTypeChannel(false, ""),
            )
        assertEquals(StarSubscriptionPolicy.Status.CANCELED, StarSubscriptionPolicy.statusOf(canceled, nowMs))
        assertFalse(StarSubscriptionPolicy.canCancelRenewal(canceled, nowMs))
        assertTrue(StarSubscriptionPolicy.canResumeRenewal(canceled, nowMs))

        val expired =
            TdApi.StarSubscription(
                "sub_expired",
                103L,
                pastSec,
                true,
                false,
                TdApi.StarSubscriptionPricing(2_592_000, 30),
                TdApi.StarSubscriptionTypeChannel(false, ""),
            )
        assertEquals(StarSubscriptionPolicy.Status.EXPIRED, StarSubscriptionPolicy.statusOf(expired, nowMs))
        assertFalse(StarSubscriptionPolicy.canCancelRenewal(expired, nowMs))
        assertFalse(StarSubscriptionPolicy.canResumeRenewal(expired, nowMs))

        val row = StarSubscriptionPolicy.subscriptionRowLabel("VIP News", active, nowMs, Locale.US)
        assertTrue(row.contains("VIP News"))
        assertTrue(row.contains("Active"))
        assertTrue(row.contains("50★/mo"))
        assertTrue(row.contains("Renews"))
    }

    @Test
    fun plainCheckoutErrorTranslatesLowBalance() {
        assertTrue(StarSubscriptionPolicy.plainCheckoutError("BALANCE_TOO_LOW").contains("Insufficient Telegram Stars"))
        assertTrue(StarSubscriptionPolicy.plainCheckoutError("INSUFFICIENT_STARS").contains("Insufficient Telegram Stars"))
        assertTrue(StarSubscriptionPolicy.plainCheckoutError("not enough stars").contains("Insufficient Telegram Stars"))
        assertEquals("NETWORK_ERROR", StarSubscriptionPolicy.plainCheckoutError("NETWORK_ERROR"))
        assertTrue(StarSubscriptionPolicy.plainCheckoutError(null).contains("Payment was not completed"))
    }
}
