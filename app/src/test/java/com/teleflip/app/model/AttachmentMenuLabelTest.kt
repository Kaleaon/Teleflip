package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AttachmentMenuLabelTest {
    @Test
    fun attachmentMenuBotShowsSuffixAndSpokenHint() {
        assertEquals(
            " · attachment menu",
            AttachmentMenuLabel.metaSuffix(addedToAttachmentMenu = true),
        )
        assertEquals(
            "added to attachment menu",
            AttachmentMenuLabel.contentDescription(addedToAttachmentMenu = true),
        )
    }

    @Test
    fun ordinaryUserStaysSilent() {
        assertNull(AttachmentMenuLabel.metaSuffix(addedToAttachmentMenu = false))
        assertNull(AttachmentMenuLabel.contentDescription(addedToAttachmentMenu = false))
    }
}
