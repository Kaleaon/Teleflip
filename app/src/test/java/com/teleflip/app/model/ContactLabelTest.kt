package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContactLabelTest {
    @Test
    fun oneWayContactShowsSuffixAndSpokenHint() {
        assertEquals(" · contact", ContactLabel.metaSuffix(isContact = true, isMutualContact = false).resolveForTest())
        assertEquals("contact", ContactLabel.contentDescription(isContact = true, isMutualContact = false).resolveForTest())
    }

    @Test
    fun mutualContactSuppressesPlainMarker() {
        assertNull(ContactLabel.metaSuffix(isContact = true, isMutualContact = true).resolveForTest())
        assertNull(ContactLabel.contentDescription(isContact = true, isMutualContact = true).resolveForTest())
    }

    @Test
    fun nonContactStaysSilent() {
        assertNull(ContactLabel.metaSuffix(isContact = false, isMutualContact = false).resolveForTest())
        assertNull(ContactLabel.contentDescription(isContact = false, isMutualContact = false).resolveForTest())
        assertNull(ContactLabel.metaSuffix(isContact = false, isMutualContact = true).resolveForTest())
        assertNull(ContactLabel.contentDescription(isContact = false, isMutualContact = true).resolveForTest())
    }
}
