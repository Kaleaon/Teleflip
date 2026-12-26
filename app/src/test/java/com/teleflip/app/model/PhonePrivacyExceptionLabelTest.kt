package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhonePrivacyExceptionLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(PhonePrivacyExceptionLabel.metaSuffix(false).resolveForTest())
        assertNull(PhonePrivacyExceptionLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · phone privacy exception needed",
            PhonePrivacyExceptionLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "a phone number privacy exception is needed",
            PhonePrivacyExceptionLabel.contentDescription(true).resolveForTest(),
        )
    }
}
