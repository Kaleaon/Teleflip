package com.teleflip.app

import com.teleflip.app.telegram.PhoneNumberFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TelephonyGettersTest {
    @Test
    fun testCleanAndFormatPhoneNumber_validInputs() {
        assertEquals("+15551234567", PhoneNumberFormat.cleanAndFormat("15551234567"))
        assertEquals("+15551234567", PhoneNumberFormat.cleanAndFormat("+1 555 123 4567"))
        assertEquals("+15551234567", PhoneNumberFormat.cleanAndFormat("+1 (555) 123-4567"))
        assertEquals("+447911123456", PhoneNumberFormat.cleanAndFormat("+44 7911 123456"))
    }

    @Test
    fun testCleanAndFormatPhoneNumber_invalidAndBlankInputs() {
        assertNull(PhoneNumberFormat.cleanAndFormat(null))
        assertNull(PhoneNumberFormat.cleanAndFormat(""))
        assertNull(PhoneNumberFormat.cleanAndFormat("   "))
        assertNull(PhoneNumberFormat.cleanAndFormat("abcdef"))
        assertNull(PhoneNumberFormat.cleanAndFormat("---"))
    }
}
