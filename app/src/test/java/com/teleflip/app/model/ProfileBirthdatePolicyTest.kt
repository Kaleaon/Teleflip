// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileBirthdatePolicyTest {
    @Test
    fun parseBlankReturnsValidNull() {
        val result = ProfileBirthdatePolicy.parse("   ")
        assertTrue(result is ProfileBirthdatePolicy.ParseResult.Valid)
        assertNull((result as ProfileBirthdatePolicy.ParseResult.Valid).birthdate)
    }

    @Test
    fun parseValidFullDateAndMonthDay() {
        val full = ProfileBirthdatePolicy.parse("1992-12-10")
        assertEquals(
            ProfileBirthdatePolicy.ParseResult.Valid(ProfileBirthdate(day = 10, month = 12, year = 1992)),
            full,
        )

        val noYear = ProfileBirthdatePolicy.parse("02-29")
        assertEquals(
            ProfileBirthdatePolicy.ParseResult.Valid(ProfileBirthdate(day = 29, month = 2, year = 0)),
            noYear,
        )

        val leapYear = ProfileBirthdatePolicy.parse("2024-02-29")
        assertEquals(
            ProfileBirthdatePolicy.ParseResult.Valid(ProfileBirthdate(day = 29, month = 2, year = 2024)),
            leapYear,
        )
    }

    @Test
    fun parseRejectsInvalidFormatAndCalendarBounds() {
        assertTrue(ProfileBirthdatePolicy.parse("1992/12/10") is ProfileBirthdatePolicy.ParseResult.Invalid)
        assertTrue(ProfileBirthdatePolicy.parse("not-a-date") is ProfileBirthdatePolicy.ParseResult.Invalid)
        assertTrue(ProfileBirthdatePolicy.parse("1992-13-01") is ProfileBirthdatePolicy.ParseResult.Invalid)
        assertTrue(ProfileBirthdatePolicy.parse("1992-00-10") is ProfileBirthdatePolicy.ParseResult.Invalid)
        assertTrue(ProfileBirthdatePolicy.parse("2023-02-29") is ProfileBirthdatePolicy.ParseResult.Invalid)
        assertTrue(ProfileBirthdatePolicy.parse("04-31") is ProfileBirthdatePolicy.ParseResult.Invalid)
        assertTrue(ProfileBirthdatePolicy.parse("1899-01-01") is ProfileBirthdatePolicy.ParseResult.Invalid)
        assertTrue(ProfileBirthdatePolicy.parse("2101-01-01") is ProfileBirthdatePolicy.ParseResult.Invalid)
    }

    @Test
    fun formatAndFromProfileHandleWithAndWithoutYear() {
        assertEquals("1992-12-10", ProfileBirthdatePolicy.format(day = 10, month = 12, year = 1992))
        assertEquals("06-01", ProfileBirthdatePolicy.format(day = 1, month = 6, year = null))
        assertEquals("06-01", ProfileBirthdatePolicy.format(day = 1, month = 6, year = 0))
        assertEquals("", ProfileBirthdatePolicy.format(day = null, month = 6, year = 1992))

        val profileWithYear =
            UserProfileModel(
                userId = 1L,
                firstName = "Ada",
                lastName = "Lovelace",
                phoneNumber = "+1555",
                birthdateDay = 10,
                birthdateMonth = 12,
                birthdateYear = 1992,
            )
        assertEquals(ProfileBirthdate(day = 10, month = 12, year = 1992), ProfileBirthdatePolicy.fromProfile(profileWithYear))

        val profileNoYear = profileWithYear.copy(birthdateYear = null)
        assertEquals(ProfileBirthdate(day = 10, month = 12, year = 0), ProfileBirthdatePolicy.fromProfile(profileNoYear))
        assertNull(ProfileBirthdatePolicy.fromProfile(profileWithYear.copy(birthdateDay = null, birthdateMonth = null)))
    }
}
