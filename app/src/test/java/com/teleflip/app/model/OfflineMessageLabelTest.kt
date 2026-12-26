package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OfflineMessageLabelTest {
    @Test
    fun handSentRendersNothing() {
        assertNull(OfflineMessageLabel.metaSuffix(false).resolveForTest())
        assertNull(OfflineMessageLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun autoSentIsNamed() {
        assertEquals(
            " · auto-sent",
            OfflineMessageLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "auto-sent while the sender was offline",
            OfflineMessageLabel.contentDescription(true).resolveForTest(),
        )
    }
}
