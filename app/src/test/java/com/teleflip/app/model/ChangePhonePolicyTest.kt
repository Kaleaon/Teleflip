package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangePhonePolicyTest {
    @Test
    fun `normalize adds plus and strips separators`() {
        assertEquals("+13095551234", ChangePhonePolicy.normalize("13095551234"))
        assertEquals("+13095551234", ChangePhonePolicy.normalize("+1 (309) 555-1234"))
        assertEquals("+442071234567", ChangePhonePolicy.normalize("0044 20 7123 4567"))
    }

    @Test
    fun `normalize rejects letters and blanks`() {
        assertEquals("", ChangePhonePolicy.normalize(""))
        assertEquals("", ChangePhonePolicy.normalize("   "))
        assertEquals("", ChangePhonePolicy.normalize("309-CALL-NOW"))
        assertEquals("", ChangePhonePolicy.normalize("+"))
    }

    @Test
    fun `new number must be long enough and not the current one`() {
        assertNotNull(ChangePhonePolicy.newNumberError("12345", ""))
        assertNotNull(ChangePhonePolicy.newNumberError("1234567890123456", ""))
        assertNotNull(
            ChangePhonePolicy.newNumberError("13095551234", "+13095551234"),
        )
        assertNull(ChangePhonePolicy.newNumberError("13095559999", "+13095551234"))
        assertNull(ChangePhonePolicy.newNumberError("13095551234", ""))
    }

    @Test
    fun `labels only ever show the last four digits`() {
        assertEquals("•••1234", ChangePhonePolicy.maskedLabel("+13095551234"))
        assertEquals("•••", ChangePhonePolicy.maskedLabel("12"))
        val label = ChangePhonePolicy.settingsLabel("+13095551234")
        assertTrue(label.contains("•••1234"))
        assertTrue(!label.contains("309555"))
        assertEquals(
            "📞 Change Phone Number",
            ChangePhonePolicy.settingsLabel(""),
        )
    }

    @Test
    fun `confirm names the new number masked and what moves`() {
        val message = ChangePhonePolicy.confirmMessage("+13095559999")
        assertTrue(message.contains("•••9999"))
        assertTrue(!message.contains("309555"))
        assertTrue(message.contains("NEW number"))
        assertTrue(message.contains("old number no longer works"))
    }

    @Test
    fun `code must be digits of a plausible length`() {
        assertNull(ChangePhonePolicy.codeError("12345"))
        assertNotNull(ChangePhonePolicy.codeError(""))
        assertNotNull(ChangePhonePolicy.codeError("12a45"))
        assertNotNull(ChangePhonePolicy.codeError("123"))
        assertNotNull(ChangePhonePolicy.codeError("123456789"))
    }

    @Test
    fun `tdlib errors map to plain words, wrapped or raw`() {
        assertTrue(
            ChangePhonePolicy.plainError("PHONE_NUMBER_INVALID")
                .contains("not a valid phone number"),
        )
        assertTrue(
            ChangePhonePolicy.plainError("TDLib Error [400]: PHONE_CODE_INVALID")
                .contains("code is not right"),
        )
        assertTrue(
            ChangePhonePolicy.plainError("PHONE_NUMBER_OCCUPIED")
                .contains("already has a Telegram account"),
        )
        assertTrue(
            ChangePhonePolicy.plainError("FLOOD_WAIT_3600")
                .contains("wait"),
        )
        assertTrue(
            ChangePhonePolicy.plainError(null).contains("could not change"),
        )
    }

    @Test
    fun `success message is masked`() {
        val message = ChangePhonePolicy.successMessage("+13095559999")
        assertTrue(message.contains("•••9999"))
        assertTrue(!message.contains("309555"))
    }
}
