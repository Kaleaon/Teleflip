package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PollCountryCodesLabelTest {
    @Test
    fun openPollRendersNothing() {
        assertEquals("", PollCountryCodesLabel.encode(null))
        assertEquals("", PollCountryCodesLabel.encode(emptyArray()))
        assertNull(PollCountryCodesLabel.badgeSuffix("").resolveForTest())
        assertNull(PollCountryCodesLabel.contentDescription("").resolveForTest())
    }

    @Test
    fun allowedCountriesAreNamed() {
        val encoded = PollCountryCodesLabel.encode(arrayOf("us", " CA ", "us", ""))
        assertEquals("US,CA", encoded)
        assertEquals(" \u00b7 Voters: US, CA", PollCountryCodesLabel.badgeSuffix(encoded).resolveForTest())
        assertEquals("voters: us, ca", PollCountryCodesLabel.contentDescription(encoded).resolveForTest())
    }

    @Test
    fun longCountryListIsCappedForTheBadge() {
        assertEquals(
            " \u00b7 Voters: US, CA, MX +2",
            PollCountryCodesLabel.badgeSuffix("US,CA,MX,GB,FR").resolveForTest(),
        )
    }
}
