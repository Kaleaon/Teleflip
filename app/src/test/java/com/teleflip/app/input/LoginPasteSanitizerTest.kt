package com.teleflip.app.input

import org.junit.Assert.assertEquals
import org.junit.Test

class LoginPasteSanitizerTest {
    @Test
    fun codeStripsSpaces() {
        assertEquals("12345", LoginPasteSanitizer.sanitize("12 345", digitsOnly = true, allowLeadingPlus = false))
    }

    @Test
    fun codeDropsNonDigits() {
        assertEquals("12345", LoginPasteSanitizer.sanitize("code: 12345", digitsOnly = true, allowLeadingPlus = false))
    }

    @Test
    fun phoneKeepsLeadingPlusAndDropsSeparators() {
        assertEquals(
            "+15551234567",
            LoginPasteSanitizer.sanitize("+1 (555) 123-4567", digitsOnly = true, allowLeadingPlus = true),
        )
    }

    @Test
    fun phoneWithoutPlusStaysDigits() {
        assertEquals("15551234567", LoginPasteSanitizer.sanitize("1 555 123 4567", digitsOnly = true, allowLeadingPlus = true))
    }

    @Test
    fun passwordGoesInUntouched() {
        assertEquals("p@ss w0rd!", LoginPasteSanitizer.sanitize("p@ss w0rd!", digitsOnly = false, allowLeadingPlus = false))
    }

    @Test
    fun blankStaysBlank() {
        assertEquals("", LoginPasteSanitizer.sanitize("   ", digitsOnly = true, allowLeadingPlus = false))
    }

    @Test
    fun noDigitsYieldsEmpty() {
        assertEquals("", LoginPasteSanitizer.sanitize("no digits here", digitsOnly = true, allowLeadingPlus = false))
    }
}
