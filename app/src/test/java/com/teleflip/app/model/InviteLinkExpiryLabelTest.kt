package com.teleflip.app.model

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InviteLinkExpiryLabelTest {
    @Test
    fun expiringLinkShowsCountdownSuffixAndSpokenHint() {
        val link =
            TdApi.ChatInviteLink().apply {
                inviteLink = "https://t.me/+example"
                expirationDate = 2000000000
            }
        assertEquals(2000000000, InviteLinkExpiryLabel.expiryOf(link))
        assertEquals(
            " · invite link expires in 3 days",
            InviteLinkExpiryLabel.metaSuffix(2000000000, 2000000000L - 3L * 86400L).resolveForTest(),
        )
        assertEquals(
            "invite link expires in 1 hour",
            InviteLinkExpiryLabel.contentDescription(2000000000, 2000000000L - 3600L).resolveForTest(),
        )
    }

    @Test
    fun permanentAbsentRevokedOrPastRendersNothing() {
        assertEquals(0, InviteLinkExpiryLabel.expiryOf(null))
        assertEquals(
            0,
            InviteLinkExpiryLabel.expiryOf(
                TdApi.ChatInviteLink().apply { inviteLink = "https://t.me/+example" },
            ),
        )
        assertEquals(
            0,
            InviteLinkExpiryLabel.expiryOf(
                TdApi.ChatInviteLink().apply {
                    inviteLink = "https://t.me/+example"
                    expirationDate = 2000000000
                    isRevoked = true
                },
            ),
        )
        assertNull(InviteLinkExpiryLabel.metaSuffix(0, 1000L).resolveForTest())
        assertNull(InviteLinkExpiryLabel.metaSuffix(2000000000, 2000000000L).resolveForTest())
        assertNull(InviteLinkExpiryLabel.contentDescription(2000000000, 2000000001L).resolveForTest())
    }
}
