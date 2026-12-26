package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AttachmentMenuLabelTest {
    @Test
    fun attachmentMenuBotShowsSuffixAndSpokenHint() {
        assertEquals(
            " · attachment menu",
            AttachmentMenuLabel.metaSuffix(addedToAttachmentMenu = true).resolveForTest(),
        )
        assertEquals(
            "added to attachment menu",
            AttachmentMenuLabel.contentDescription(addedToAttachmentMenu = true).resolveForTest(),
        )
    }

    @Test
    fun ordinaryUserStaysSilent() {
        assertNull(AttachmentMenuLabel.metaSuffix(addedToAttachmentMenu = false).resolveForTest())
        assertNull(AttachmentMenuLabel.contentDescription(addedToAttachmentMenu = false).resolveForTest())
    }
}
