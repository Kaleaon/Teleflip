package com.teleflip.app.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneNumberNormalizerTest {
    private val knownCodes = setOf("1", "7", "39", "44", "49", "247", "1876")

    private fun fakeTrunkPrefixes(code: String): List<String> =
        when (code) {
            "44", "49" -> listOf("0")
            "7" -> listOf("8")
            "1" -> listOf("1")
            "39" -> emptyList()
            else -> emptyList()
        }

    @Test
    fun testNormalizeInternationalAndStripTrunkPrefix() {
        val ukWithTrunk =
            PhoneNumberNormalizer.normalize(
                rawInput = "+44 07911 123456",
                defaultCallingCode = "44",
                knownCallingCodes = knownCodes,
                trunkPrefixesForCode = ::fakeTrunkPrefixes,
            )
        assertEquals(PhoneNormalizationResult.Valid("+447911123456"), ukWithTrunk)

        val ruWithTrunk =
            PhoneNumberNormalizer.normalize(
                rawInput = "+7 8916 123 45 67",
                defaultCallingCode = "7",
                knownCallingCodes = knownCodes,
                trunkPrefixesForCode = ::fakeTrunkPrefixes,
            )
        assertEquals(PhoneNormalizationResult.Valid("+79161234567"), ruWithTrunk)

        // Italy has no trunk prefix to strip (leading 0 is kept)
        val italy =
            PhoneNumberNormalizer.normalize(
                rawInput = "+39 06 1234 5678",
                defaultCallingCode = "39",
                knownCallingCodes = knownCodes,
                trunkPrefixesForCode = ::fakeTrunkPrefixes,
            )
        assertEquals(PhoneNormalizationResult.Valid("+390612345678"), italy)
    }

    @Test
    fun testNormalizeLocalNumberAppliesSelectedCallingCodeAndStripsTrunkPrefix() {
        val ukLocal =
            PhoneNumberNormalizer.normalize(
                rawInput = "07911 123456",
                defaultCallingCode = "44",
                knownCallingCodes = knownCodes,
                trunkPrefixesForCode = ::fakeTrunkPrefixes,
            )
        assertEquals(PhoneNormalizationResult.Valid("+447911123456"), ukLocal)

        val usLocal =
            PhoneNumberNormalizer.normalize(
                rawInput = "555 123 4567",
                defaultCallingCode = "1",
                knownCallingCodes = knownCodes,
                trunkPrefixesForCode = ::fakeTrunkPrefixes,
            )
        assertEquals(PhoneNormalizationResult.Valid("+15551234567"), usLocal)
    }

    @Test
    fun testRejectsEmptyCallingCodeOnlyAndIncompleteNumbers() {
        val empty = PhoneNumberNormalizer.normalize("", "1", knownCodes, ::fakeTrunkPrefixes)
        assertTrue(empty is PhoneNormalizationResult.Invalid)

        val plusOnly = PhoneNumberNormalizer.normalize("+", "1", knownCodes, ::fakeTrunkPrefixes)
        assertTrue(plusOnly is PhoneNormalizationResult.Invalid)

        val usCodeOnly = PhoneNumberNormalizer.normalize("+1", "1", knownCodes, ::fakeTrunkPrefixes)
        assertTrue(usCodeOnly is PhoneNormalizationResult.Invalid)

        val ukCodeAndTrunkOnly = PhoneNumberNormalizer.normalize("+44 0", "44", knownCodes, ::fakeTrunkPrefixes)
        assertTrue(ukCodeAndTrunkOnly is PhoneNormalizationResult.Invalid)

        val jamaicaCodeOnly = PhoneNumberNormalizer.normalize("+1876", "1876", knownCodes, ::fakeTrunkPrefixes)
        assertTrue(jamaicaCodeOnly is PhoneNormalizationResult.Invalid)

        val tooShort = PhoneNumberNormalizer.normalize("+1 55", "1", knownCodes, ::fakeTrunkPrefixes)
        assertTrue(tooShort is PhoneNormalizationResult.Invalid)
    }
}
