package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ContactCardLabelTest {
    @Test
    fun plainContactKeepsNameAndPhoneOnly() {
        assertEquals(
            "Contact: Ada Lovelace\n+1 555 0100",
            ContactCardLabel.format(
                firstName = "Ada",
                lastName = "Lovelace",
                phoneNumber = "+1 555 0100",
                hasVcard = false,
            ).resolveForTest(),
        )
    }

    @Test
    fun vcardContactShowsMarkerLine() {
        assertEquals(
            "Contact: Ada Lovelace\n+1 555 0100\n[vCard attached]",
            ContactCardLabel.format(
                firstName = "Ada",
                lastName = "Lovelace",
                phoneNumber = "+1 555 0100",
                hasVcard = true,
            ).resolveForTest(),
        )
    }

    @Test
    fun blankPartsAreOmittedNotInvented() {
        assertEquals(
            "Contact: Ada\n[vCard attached]",
            ContactCardLabel.format(
                firstName = "Ada",
                lastName = "",
                phoneNumber = "",
                hasVcard = true,
            ).resolveForTest(),
        )
        assertEquals(
            "Contact:",
            ContactCardLabel.format(
                firstName = "",
                lastName = "",
                phoneNumber = "",
                hasVcard = false,
            ).resolveForTest(),
        )
    }
}
