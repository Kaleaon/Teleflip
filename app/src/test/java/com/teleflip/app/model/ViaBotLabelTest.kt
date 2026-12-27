package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViaBotLabelTest {
    @Test
    fun noBotRendersNothing() {
        assertNull(ViaBotLabel.metaSuffix("").resolveForTest())
        assertNull(ViaBotLabel.contentDescription("  \n ").resolveForTest())
        assertNull(ViaBotLabel.metaSuffix("@").resolveForTest())
    }

    @Test
    fun botRendersInMetaAndSpokenForm() {
        assertEquals(" · via @gif", ViaBotLabel.metaSuffix("gif").resolveForTest())
        assertEquals("via bot @gif", ViaBotLabel.contentDescription("gif").resolveForTest())
    }

    @Test
    fun leadingAtAndWhitespaceCleaned() {
        assertEquals(" · via @pic", ViaBotLabel.metaSuffix(" @pic ").resolveForTest())
        assertEquals("via bot @pic", ViaBotLabel.contentDescription("@pic").resolveForTest())
    }
}
