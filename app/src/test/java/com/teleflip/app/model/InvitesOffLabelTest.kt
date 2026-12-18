package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InvitesOffLabelTest {
    @Test
    fun invitesOffAddsSuffixAndSpokenNote() {
        assertEquals(
            " · no invites",
            InvitesOffLabel.metaSuffix(true),
        )
        assertEquals(
            "you cannot invite users to this group",
            InvitesOffLabel.contentDescription(true),
        )
    }

    @Test
    fun invitesAllowedRendersNothing() {
        assertNull(InvitesOffLabel.metaSuffix(false))
        assertNull(InvitesOffLabel.contentDescription(false))
    }
}
