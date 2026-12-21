package com.teleflip.app.model

import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrimaryInviteLinkLabelTest {
    @Test
    fun presentLinkShowsSuffixAndSpokenHint() {
        val link = TdApi.ChatInviteLink().apply { inviteLink = "https://t.me/+example" }
        assertTrue(PrimaryInviteLinkLabel.present(link))
        assertEquals(
            " · invite link",
            PrimaryInviteLinkLabel.metaSuffix(true),
        )
        assertEquals(
            "has invite link",
            PrimaryInviteLinkLabel.contentDescription(true),
        )
    }

    @Test
    fun absentBlankOrRevokedRendersNothing() {
        assertFalse(PrimaryInviteLinkLabel.present(null))
        assertFalse(PrimaryInviteLinkLabel.present(TdApi.ChatInviteLink()))
        assertFalse(
            PrimaryInviteLinkLabel.present(
                TdApi.ChatInviteLink().apply {
                    inviteLink = "https://t.me/+example"
                    isRevoked = true
                },
            ),
        )
        assertNull(PrimaryInviteLinkLabel.metaSuffix(false))
        assertNull(PrimaryInviteLinkLabel.contentDescription(false))
    }
}
