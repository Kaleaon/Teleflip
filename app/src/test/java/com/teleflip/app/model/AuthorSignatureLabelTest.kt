package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AuthorSignatureLabelTest {
    @Test
    fun blankSignatureRendersNothing() {
        assertNull(AuthorSignatureLabel.metaSuffix("", "Some Channel").resolveForTest())
        assertNull(AuthorSignatureLabel.metaSuffix("   ", "Some Channel").resolveForTest())
        assertNull(AuthorSignatureLabel.contentDescription("", "Some Channel").resolveForTest())
    }

    @Test
    fun signatureRendersInMetaLineAndSpokenForm() {
        assertEquals(
            " · Jane Admin",
            AuthorSignatureLabel.metaSuffix("Jane Admin", "Some Channel").resolveForTest(),
        )
        assertEquals(
            "signed by Jane Admin",
            AuthorSignatureLabel.contentDescription("Jane Admin", "Some Channel").resolveForTest(),
        )
    }

    @Test
    fun signatureIsTrimmed() {
        assertEquals(
            " · Jane Admin",
            AuthorSignatureLabel.metaSuffix("  Jane Admin  ", "Some Channel").resolveForTest(),
        )
    }

    @Test
    fun signatureRepeatingSenderNameIsSuppressed() {
        assertNull(AuthorSignatureLabel.metaSuffix("Some Channel", "Some Channel").resolveForTest())
        assertNull(AuthorSignatureLabel.metaSuffix("some channel", "Some Channel").resolveForTest())
        assertNull(
            AuthorSignatureLabel.contentDescription("Some Channel", " Some Channel ").resolveForTest(),
        )
    }
}
