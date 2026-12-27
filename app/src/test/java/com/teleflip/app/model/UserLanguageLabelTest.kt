package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UserLanguageLabelTest {
    @Test
    fun reportedLanguageShowsSuffixAndSpokenHint() {
        assertEquals("en", UserLanguageLabel.normalize("en"))
        assertEquals("pt-br", UserLanguageLabel.normalize(" PT-BR "))
        assertEquals(" \u00b7 en", UserLanguageLabel.metaSuffix("en").resolveForTest())
        assertEquals(
            "language en",
            UserLanguageLabel.contentDescription("en").resolveForTest(),
        )
    }

    @Test
    fun unknownLanguageRendersNothing() {
        assertEquals("", UserLanguageLabel.normalize(null))
        assertEquals("", UserLanguageLabel.normalize(""))
        assertEquals("", UserLanguageLabel.normalize("bad tag"))
        assertEquals("", UserLanguageLabel.normalize("en_US"))
        assertNull(UserLanguageLabel.metaSuffix("").resolveForTest())
        assertNull(UserLanguageLabel.contentDescription("  ").resolveForTest())
    }
}
