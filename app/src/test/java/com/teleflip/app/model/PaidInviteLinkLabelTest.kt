package com.teleflip.app.model

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PaidInviteLinkLabelTest {
    @Test
    fun paidLinkShowsSuffixAndSpokenHint() {
        val link =
            TdApi.ChatInviteLink().apply {
                inviteLink = "https://t.me/+example"
                subscriptionPricing = TdApi.StarSubscriptionPricing()
            }
        assertTrue(PaidInviteLinkLabel.isPaid(link))
        assertEquals(
            " \u00b7 paid invite link",
            PaidInviteLinkLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "has paid invite link",
            PaidInviteLinkLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun freeAbsentOrRevokedRendersNothing() {
        assertFalse(PaidInviteLinkLabel.isPaid(null))
        assertFalse(
            PaidInviteLinkLabel.isPaid(
                TdApi.ChatInviteLink().apply { inviteLink = "https://t.me/+example" },
            ),
        )
        assertFalse(
            PaidInviteLinkLabel.isPaid(
                TdApi.ChatInviteLink().apply {
                    inviteLink = "https://t.me/+example"
                    subscriptionPricing = TdApi.StarSubscriptionPricing()
                    isRevoked = true
                },
            ),
        )
        assertNull(PaidInviteLinkLabel.metaSuffix(false).resolveForTest())
        assertNull(PaidInviteLinkLabel.contentDescription(false).resolveForTest())
    }
}
