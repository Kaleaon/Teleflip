package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuthorSignatureLabelTest {
    @Test
    fun blankSignatureRendersNothing() {
        assertNull(AuthorSignatureLabel.metaSuffix("", "Some Channel"))
        assertNull(AuthorSignatureLabel.metaSuffix("   ", "Some Channel"))
        assertNull(AuthorSignatureLabel.contentDescription("", "Some Channel"))
    }

    @Test
    fun signatureRendersInMetaLineAndSpokenForm() {
        assertEquals(
            " · Jane Admin",
            AuthorSignatureLabel.metaSuffix("Jane Admin", "Some Channel"),
        )
        assertEquals(
            "signed by Jane Admin",
            AuthorSignatureLabel.contentDescription("Jane Admin", "Some Channel"),
        )
    }

    @Test
    fun signatureIsTrimmed() {
        assertEquals(
            " · Jane Admin",
            AuthorSignatureLabel.metaSuffix("  Jane Admin  ", "Some Channel"),
        )
    }

    @Test
    fun signatureRepeatingSenderNameIsSuppressed() {
        assertNull(AuthorSignatureLabel.metaSuffix("Some Channel", "Some Channel"))
        assertNull(AuthorSignatureLabel.metaSuffix("some channel", "Some Channel"))
        assertNull(
            AuthorSignatureLabel.contentDescription("Some Channel", " Some Channel "),
        )
    }
}
