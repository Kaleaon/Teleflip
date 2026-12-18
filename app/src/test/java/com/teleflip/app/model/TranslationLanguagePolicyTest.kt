package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranslationLanguagePolicyTest {
    @Test
    fun validatesAndNormalizesLanguageCodes() {
        assertTrue(TranslationLanguagePolicy.isValidCode("en"))
        assertTrue(TranslationLanguagePolicy.isValidCode("zh-hans"))
        assertTrue(TranslationLanguagePolicy.isValidCode(" pt-BR "))
        assertFalse(TranslationLanguagePolicy.isValidCode(""))
        assertFalse(TranslationLanguagePolicy.isValidCode("123"))
        assertFalse(TranslationLanguagePolicy.isValidCode("english"))

        assertEquals("en", TranslationLanguagePolicy.normalizeCode("EN"))
        assertEquals("pt-BR", TranslationLanguagePolicy.normalizeCode("pt-br"))
        assertEquals("es", TranslationLanguagePolicy.normalizeCode("invalid", fallback = "ES"))
        assertEquals("en", TranslationLanguagePolicy.normalizeCode("invalid", fallback = "12345"))
    }

    @Test
    fun formatsBannerSettingsAndFooterLabels() {
        assertEquals("EN", TranslationLanguagePolicy.badgeCode("en"))
        assertEquals("English (EN)", TranslationLanguagePolicy.displayLabel("en"))
        assertEquals("SV", TranslationLanguagePolicy.displayLabel("sv"))
        assertEquals(
            "🌐 Translation Language: Spanish (ES)",
            TranslationLanguagePolicy.settingsButtonLabel("es"),
        )
        assertEquals(
            "Translate to FR",
            TranslationLanguagePolicy.bannerLabel("fr", isTranslated = false),
        )
        assertEquals(
            "Translated to FR · Show Original",
            TranslationLanguagePolicy.bannerLabel("fr", isTranslated = true),
        )
        assertEquals(
            "Translated · DE",
            TranslationLanguagePolicy.messageFooterLabel("de"),
        )
    }

    @Test
    fun classifiesFatalTranslationErrors() {
        assertNotNull(
            TranslationLanguagePolicy.fatalTranslationErrorMessage("PREMIUM_ACCOUNT_REQUIRED"),
        )
        assertNotNull(
            TranslationLanguagePolicy.fatalTranslationErrorMessage("Translation is disabled in this chat"),
        )
        assertNotNull(
            TranslationLanguagePolicy.fatalTranslationErrorMessage("Unsupported language code"),
        )
        assertNotNull(
            TranslationLanguagePolicy.fatalTranslationErrorMessage("403 Forbidden"),
        )
        assertNull(
            TranslationLanguagePolicy.fatalTranslationErrorMessage("Temporary network timeout"),
        )
    }
}
