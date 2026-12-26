package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SupportAccountLabelTest {
    @Test
    fun supportAccountShowsSuffixAndSpokenHint() {
        assertEquals(" · support account", SupportAccountLabel.metaSuffix(true).resolveForTest())
        assertEquals("support account", SupportAccountLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun ordinaryUserStaysSilent() {
        assertNull(SupportAccountLabel.metaSuffix(false).resolveForTest())
        assertNull(SupportAccountLabel.contentDescription(false).resolveForTest())
    }
}
