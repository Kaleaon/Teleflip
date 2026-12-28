package com.teleflip.app.model

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InviteLinkExpiredMembersLabelTest {
    @Test
    fun lapsedMembersShowCountSuffixAndSpokenHint() {
        val link =
            TdApi.ChatInviteLink().apply {
                inviteLink = "https://t.me/+example"
                expiredMemberCount = 3
            }
        assertEquals(3, InviteLinkExpiredMembersLabel.countOf(link))
        assertEquals(" · 3 expired invite members", InviteLinkExpiredMembersLabel.metaSuffix(3).resolveForTest())
        assertEquals("1 expired invite member", InviteLinkExpiredMembersLabel.contentDescription(1).resolveForTest())
    }

    @Test
    fun absentRevokedOrNoneLapsedRendersNothing() {
        assertEquals(0, InviteLinkExpiredMembersLabel.countOf(null))
        assertEquals(
            0,
            InviteLinkExpiredMembersLabel.countOf(
                TdApi.ChatInviteLink().apply { inviteLink = "https://t.me/+example" },
            ),
        )
        assertEquals(
            0,
            InviteLinkExpiredMembersLabel.countOf(
                TdApi.ChatInviteLink().apply {
                    inviteLink = "https://t.me/+example"
                    expiredMemberCount = 3
                    isRevoked = true
                },
            ),
        )
        assertNull(InviteLinkExpiredMembersLabel.metaSuffix(0).resolveForTest())
        assertNull(InviteLinkExpiredMembersLabel.contentDescription(-1).resolveForTest())
    }
}
