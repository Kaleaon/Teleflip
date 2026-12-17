package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineMessageLabelTest {
    @Test
    fun handSentRendersNothing() {
        assertNull(OfflineMessageLabel.metaSuffix(false))
        assertNull(OfflineMessageLabel.contentDescription(false))
    }

    @Test
    fun autoSentIsNamed() {
        assertEquals(
            " · auto-sent",
            OfflineMessageLabel.metaSuffix(true),
        )
        assertEquals(
            "auto-sent while the sender was offline",
            OfflineMessageLabel.contentDescription(true),
        )
    }
}
