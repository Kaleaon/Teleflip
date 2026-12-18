package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContactLabelTest {
    @Test
    fun oneWayContactShowsSuffixAndSpokenHint() {
        assertEquals(" · contact", ContactLabel.metaSuffix(isContact = true, isMutualContact = false))
        assertEquals("contact", ContactLabel.contentDescription(isContact = true, isMutualContact = false))
    }

    @Test
    fun mutualContactSuppressesPlainMarker() {
        assertNull(ContactLabel.metaSuffix(isContact = true, isMutualContact = true))
        assertNull(ContactLabel.contentDescription(isContact = true, isMutualContact = true))
    }

    @Test
    fun nonContactStaysSilent() {
        assertNull(ContactLabel.metaSuffix(isContact = false, isMutualContact = false))
        assertNull(ContactLabel.contentDescription(isContact = false, isMutualContact = false))
        assertNull(ContactLabel.metaSuffix(isContact = false, isMutualContact = true))
        assertNull(ContactLabel.contentDescription(isContact = false, isMutualContact = true))
    }
}
