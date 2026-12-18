package com.teleflip.app.telegram

import com.teleflip.app.model.SessionModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrLoginLinkValidatorTest {
    @Test
    fun normalizeAcceptsValidTgLoginLinksAndPreservesTokenCase() {
        assertEquals(
            "tg://login?token=AbC123-_XyZ",
            QrLoginLinkValidator.normalize("tg://login?token=AbC123-_XyZ"),
        )
        assertEquals(
            "tg://login?token=AbC123-_XyZ",
            QrLoginLinkValidator.normalize("  TG://LOGIN?token=AbC123-_XyZ  "),
        )
        assertTrue(QrLoginLinkValidator.isValid("tg://login?token=validToken"))
    }

    @Test
    fun normalizeRejectsInvalidLinks() {
        assertNull(QrLoginLinkValidator.normalize(null))
        assertNull(QrLoginLinkValidator.normalize(""))
        assertNull(QrLoginLinkValidator.normalize("   "))
        assertNull(QrLoginLinkValidator.normalize("tg://login"))
        assertNull(QrLoginLinkValidator.normalize("tg://login?token="))
        assertNull(QrLoginLinkValidator.normalize("tg://login?token=   "))
        assertNull(QrLoginLinkValidator.normalize("tg://login?token=abc def"))
        assertNull(QrLoginLinkValidator.normalize("tg://proxy?server=1.2.3.4&port=1080"))
        assertNull(QrLoginLinkValidator.normalize("https://t.me/login?token=abc"))
        assertNull(QrLoginLinkValidator.normalize("https://example.com"))
        assertFalse(QrLoginLinkValidator.isValid("not-a-link"))
    }

    @Test
    fun ttlRangeValidationEnforcesTdlibBounds() {
        assertFalse(QrLoginLinkValidator.isValidTtlDays(0))
        assertFalse(QrLoginLinkValidator.isValidTtlDays(-7))
        assertTrue(QrLoginLinkValidator.isValidTtlDays(1))
        assertTrue(QrLoginLinkValidator.isValidTtlDays(30))
        assertTrue(QrLoginLinkValidator.isValidTtlDays(366))
        assertFalse(QrLoginLinkValidator.isValidTtlDays(367))
    }

    @Test
    fun formatTtlDaysFormatsPresetsAndCustomValues() {
        assertEquals("1 week", QrLoginLinkValidator.formatTtlDays(7))
        assertEquals("1 month", QrLoginLinkValidator.formatTtlDays(30))
        assertEquals("3 months", QrLoginLinkValidator.formatTtlDays(90))
        assertEquals("6 months", QrLoginLinkValidator.formatTtlDays(180))
        assertEquals("1 year", QrLoginLinkValidator.formatTtlDays(365))
        assertEquals("1 year", QrLoginLinkValidator.formatTtlDays(366))
        assertEquals("1 day", QrLoginLinkValidator.formatTtlDays(1))
        assertEquals("45 days", QrLoginLinkValidator.formatTtlDays(45))
        assertEquals("Default", QrLoginLinkValidator.formatTtlDays(0))
    }

    @Test
    fun formatLinkedDeviceSummaryIncludesLocationWhenPresent() {
        val withLocation =
            SessionModel(
                id = 1L,
                isCurrent = false,
                deviceModel = "Telegram Desktop",
                platform = "Linux",
                systemVersion = "6.8",
                appName = "Telegram Desktop",
                appVersion = "5.0",
                ip = "1.2.3.4",
                country = "San Francisco, United States",
                activeDate = "Today",
            )
        assertEquals(
            "Telegram Desktop (San Francisco, United States)",
            QrLoginLinkValidator.formatLinkedDeviceSummary(withLocation),
        )
        assertEquals(
            "Telegram Desktop",
            QrLoginLinkValidator.formatLinkedDeviceSummary(withLocation.copy(country = "")),
        )
    }
}
