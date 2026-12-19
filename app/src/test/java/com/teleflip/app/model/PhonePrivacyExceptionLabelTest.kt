package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhonePrivacyExceptionLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(PhonePrivacyExceptionLabel.metaSuffix(false))
        assertNull(PhonePrivacyExceptionLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · phone privacy exception needed",
            PhonePrivacyExceptionLabel.metaSuffix(true),
        )
        assertEquals(
            "a phone number privacy exception is needed",
            PhonePrivacyExceptionLabel.contentDescription(true),
        )
    }
}
