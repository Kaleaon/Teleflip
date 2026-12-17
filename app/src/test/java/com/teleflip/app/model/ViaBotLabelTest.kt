package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViaBotLabelTest {
    @Test
    fun noBotRendersNothing() {
        assertNull(ViaBotLabel.metaSuffix(""))
        assertNull(ViaBotLabel.contentDescription("  \n "))
        assertNull(ViaBotLabel.metaSuffix("@"))
    }

    @Test
    fun botRendersInMetaAndSpokenForm() {
        assertEquals(" · via @gif", ViaBotLabel.metaSuffix("gif"))
        assertEquals("via bot @gif", ViaBotLabel.contentDescription("gif"))
    }

    @Test
    fun leadingAtAndWhitespaceCleaned() {
        assertEquals(" · via @pic", ViaBotLabel.metaSuffix(" @pic "))
        assertEquals("via bot @pic", ViaBotLabel.contentDescription("@pic"))
    }
}
