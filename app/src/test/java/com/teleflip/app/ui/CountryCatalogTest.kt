package com.teleflip.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CountryCatalogTest {
    private fun loadCountriesAssetText(): String {
        val direct = File("src/main/assets/countries.txt")
        val file = if (direct.exists()) direct else File("app/src/main/assets/countries.txt")
        return file.readText()
    }

    @Test
    fun testParseBundledCountriesAssetHandlesUnmaskedAndSharedCodes() {
        val entries = CountryCatalog.parse(loadCountriesAssetText())
        assertEquals(237, entries.size)

        // Rows without phone masks (e.g., Lebanon, Germany, Marshall Islands)
        val lebanon = CountryCatalog.findByIso(entries, "LB")
        assertNotNull(lebanon)
        assertEquals("961", lebanon?.callingCode)
        assertEquals("Lebanon", lebanon?.name)
        assertNull(lebanon?.phoneMask)

        val germany = CountryCatalog.findByIso(entries, "DE")
        assertNotNull(germany)
        assertEquals("49", germany?.callingCode)
        assertNull(germany?.phoneMask)

        // Shared calling codes +1 and +7
        val us = CountryCatalog.findByCallingCode(entries, "+1")
        assertEquals("US", us?.isoCode)
        val canada = CountryCatalog.findByCallingCode(entries, "1", preferredIso = "CA")
        assertEquals("CA", canada?.isoCode)

        val russia = CountryCatalog.findByCallingCode(entries, "7")
        assertEquals("RU", russia?.isoCode)
        val kazakhstan = CountryCatalog.findByCallingCode(entries, "+7", preferredIso = "KZ")
        assertEquals("KZ", kazakhstan?.isoCode)
    }

    @Test
    fun testSearchByNameIsoAndCallingCode() {
        val entries = CountryCatalog.parse(loadCountriesAssetText())

        val byName = CountryCatalog.search(entries, "United Kingdom")
        assertTrue(byName.isNotEmpty())
        assertEquals("GB", byName.first().isoCode)

        val byIso = CountryCatalog.search(entries, "jp")
        assertTrue(byIso.any { it.isoCode == "JP" })
        assertEquals("JP", byIso.first().isoCode)

        val byCodeWithPlus = CountryCatalog.search(entries, "+44")
        assertTrue(byCodeWithPlus.any { it.isoCode == "GB" && it.callingCode == "44" })

        val byCodeDigits = CountryCatalog.search(entries, "1876")
        assertEquals("JM", byCodeDigits.first().isoCode)
    }

    @Test
    fun testMatchPrefixPreservesSharedCountryAndPrefersLongestMatch() {
        val entries = CountryCatalog.parse(loadCountriesAssetText())
        val canada = CountryCatalog.findByIso(entries, "CA")!!

        // Typing +1 416... keeps Canada selected when Canada is preferred
        val stillCanada = CountryCatalog.matchPrefix(entries, "+1 416 555 1234", preferredCountry = canada)
        assertEquals("CA", stillCanada?.isoCode)

        // Typing +1876... switches to Jamaica (longer calling code match)
        val jamaica = CountryCatalog.matchPrefix(entries, "+1876 555 1234", preferredCountry = canada)
        assertEquals("JM", jamaica?.isoCode)

        // Typing +44... switches to UK
        val uk = CountryCatalog.matchPrefix(entries, "+44 7911 123456", preferredCountry = canada)
        assertEquals("GB", uk?.isoCode)

        // Without leading +, no prefix match
        assertNull(CountryCatalog.matchPrefix(entries, "447911123456", preferredCountry = canada))
    }

    @Test
    fun testResolveDefaultCountryPriority() {
        val entries = CountryCatalog.parse(loadCountriesAssetText())

        // SIM ISO wins over PhoneFormat and Locale
        val fromSim =
            CountryCatalog.resolveDefaultCountry(
                entries = entries,
                simCountryIso = "gb",
                phoneFormatDefaultCountry = "de",
                localeCountry = "US",
            )
        assertEquals("GB", fromSim?.isoCode)

        // PhoneFormat default wins when SIM ISO is blank
        val fromPhoneFormat =
            CountryCatalog.resolveDefaultCountry(
                entries = entries,
                simCountryIso = "",
                phoneFormatDefaultCountry = "de",
                localeCountry = "US",
            )
        assertEquals("DE", fromPhoneFormat?.isoCode)

        // Fallback to US when all unknown
        val fallback =
            CountryCatalog.resolveDefaultCountry(
                entries = entries,
                simCountryIso = null,
                phoneFormatDefaultCountry = "zz",
                localeCountry = "xx",
            )
        assertEquals("US", fallback?.isoCode)
    }

    @Test
    fun testReplaceCallingCodePrefixPreservesSubscriberDigits() {
        val entries = CountryCatalog.parse(loadCountriesAssetText())
        val us = CountryCatalog.findByIso(entries, "US")!!
        val uk = CountryCatalog.findByIso(entries, "GB")!!

        assertEquals("+44", CountryCatalog.replaceCallingCodePrefix("+1", us, uk, entries))
        assertEquals("+445551234567", CountryCatalog.replaceCallingCodePrefix("+1 555 123 4567", us, uk, entries))
        assertEquals("+447911123456", CountryCatalog.replaceCallingCodePrefix("7911 123456", us, uk, entries))
    }
}
