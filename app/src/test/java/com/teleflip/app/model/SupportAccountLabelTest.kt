package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SupportAccountLabelTest {
    @Test
    fun supportAccountShowsSuffixAndSpokenHint() {
        assertEquals(" · support account", SupportAccountLabel.metaSuffix(true))
        assertEquals("support account", SupportAccountLabel.contentDescription(true))
    }

    @Test
    fun ordinaryUserStaysSilent() {
        assertNull(SupportAccountLabel.metaSuffix(false))
        assertNull(SupportAccountLabel.contentDescription(false))
    }
}
