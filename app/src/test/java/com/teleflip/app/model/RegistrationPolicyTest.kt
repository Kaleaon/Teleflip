package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegistrationPolicyTest {
    @Test
    fun validate_rejectsBlankFirstName() {
        val result = RegistrationPolicy.validate("   ", "Doe")
        assertTrue(result is RegistrationPolicy.ValidationResult.Invalid)
        val invalid = result as RegistrationPolicy.ValidationResult.Invalid
        assertTrue(invalid.isFirstNameError)
        assertTrue(invalid.message.contains("first name", ignoreCase = true))
    }

    @Test
    fun validate_acceptsFirstNameWithoutLastName() {
        val result = RegistrationPolicy.validate("  Alice  ", "")
        assertTrue(result is RegistrationPolicy.ValidationResult.Valid)
        val valid = result as RegistrationPolicy.ValidationResult.Valid
        assertEquals("Alice", valid.firstName)
        assertEquals("", valid.lastName)
    }

    @Test
    fun validate_acceptsMaxLengthNames() {
        val maxName = "a".repeat(RegistrationPolicy.MAX_NAME_LENGTH)
        val result = RegistrationPolicy.validate(maxName, maxName)
        assertTrue(result is RegistrationPolicy.ValidationResult.Valid)
        val valid = result as RegistrationPolicy.ValidationResult.Valid
        assertEquals(RegistrationPolicy.MAX_NAME_LENGTH, valid.firstName.length)
        assertEquals(RegistrationPolicy.MAX_NAME_LENGTH, valid.lastName.length)
    }

    @Test
    fun validate_rejectsFirstNameOverMaxLength() {
        val tooLong = "a".repeat(RegistrationPolicy.MAX_NAME_LENGTH + 1)
        val result = RegistrationPolicy.validate(tooLong, "")
        assertTrue(result is RegistrationPolicy.ValidationResult.Invalid)
        val invalid = result as RegistrationPolicy.ValidationResult.Invalid
        assertTrue(invalid.isFirstNameError)
    }

    @Test
    fun validate_rejectsLastNameOverMaxLength() {
        val tooLong = "b".repeat(RegistrationPolicy.MAX_NAME_LENGTH + 1)
        val result = RegistrationPolicy.validate("Alice", tooLong)
        assertTrue(result is RegistrationPolicy.ValidationResult.Invalid)
        val invalid = result as RegistrationPolicy.ValidationResult.Invalid
        assertFalse(invalid.isFirstNameError)
    }

    @Test
    fun formatTermsNotice_returnsEmptyWhenNoTermsOrAge() {
        assertEquals("", RegistrationPolicy.formatTermsNotice("   ", 0))
    }

    @Test
    fun formatTermsNotice_includesTermsAgeAndAcceptancePrompt() {
        val notice = RegistrationPolicy.formatTermsNotice("By using Telegram you agree.", 16)
        assertTrue(notice.contains("By using Telegram you agree."))
        assertTrue(notice.contains("16"))
        assertTrue(notice.contains("Terms of Service"))
    }
}
