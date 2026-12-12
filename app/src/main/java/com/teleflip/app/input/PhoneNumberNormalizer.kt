package com.teleflip.app.input

import org.telegram.PhoneFormat.PhoneFormat

sealed class PhoneNormalizationResult {
    data class Valid(val e164: String) : PhoneNormalizationResult()

    data class Invalid(val reason: String) : PhoneNormalizationResult()
}

object PhoneNumberNormalizer {
    private const val MIN_SUBSCRIBER_DIGITS = 4
    private const val MIN_TOTAL_DIGITS = 5

    fun normalize(
        rawInput: String,
        defaultCallingCode: String? = null,
        knownCallingCodes: Set<String> = emptySet(),
        trunkPrefixesForCode: (String) -> List<String> = ::lookupPhoneFormatTrunkPrefixes,
    ): PhoneNormalizationResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return PhoneNormalizationResult.Invalid("Please enter a phone number")
        }

        val hasLeadingPlus = trimmed.startsWith("+")
        val digits = trimmed.filter { it.isDigit() }
        if (digits.isEmpty()) {
            return PhoneNormalizationResult.Invalid("Please enter a valid phone number")
        }

        val cleanDefaultCode = defaultCallingCode?.filter { it.isDigit() }?.takeIf { it.isNotEmpty() }

        return if (hasLeadingPlus) {
            normalizeInternationalDigits(digits, cleanDefaultCode, knownCallingCodes, trunkPrefixesForCode)
        } else if (cleanDefaultCode != null) {
            normalizeLocalDigits(digits, cleanDefaultCode, trunkPrefixesForCode)
        } else {
            normalizeInternationalDigits(digits, null, knownCallingCodes, trunkPrefixesForCode)
        }
    }

    private fun normalizeInternationalDigits(
        digits: String,
        defaultCallingCode: String?,
        knownCallingCodes: Set<String>,
        trunkPrefixesForCode: (String) -> List<String>,
    ): PhoneNormalizationResult {
        val callingCode = resolveCallingCode(digits, defaultCallingCode, knownCallingCodes)
        if (callingCode != null) {
            val rawSubscriber = digits.removePrefix(callingCode)
            val subscriber = stripTrunkPrefix(rawSubscriber, trunkPrefixesForCode(callingCode))
            if (subscriber.isEmpty()) {
                return PhoneNormalizationResult.Invalid("Please enter your phone number after +$callingCode")
            }
            if (subscriber.length < MIN_SUBSCRIBER_DIGITS) {
                return PhoneNormalizationResult.Invalid("Phone number is too short")
            }
            return PhoneNormalizationResult.Valid("+$callingCode$subscriber")
        }

        if (digits.length < MIN_TOTAL_DIGITS) {
            return PhoneNormalizationResult.Invalid("Please enter a complete phone number with country code")
        }
        return PhoneNormalizationResult.Valid("+$digits")
    }

    private fun normalizeLocalDigits(
        digits: String,
        callingCode: String,
        trunkPrefixesForCode: (String) -> List<String>,
    ): PhoneNormalizationResult {
        val subscriber = stripTrunkPrefix(digits, trunkPrefixesForCode(callingCode))
        if (subscriber.isEmpty()) {
            return PhoneNormalizationResult.Invalid("Please enter your phone number after +$callingCode")
        }
        if (subscriber.length < MIN_SUBSCRIBER_DIGITS) {
            return PhoneNormalizationResult.Invalid("Phone number is too short")
        }
        return PhoneNormalizationResult.Valid("+$callingCode$subscriber")
    }

    private fun resolveCallingCode(
        digits: String,
        defaultCallingCode: String?,
        knownCallingCodes: Set<String>,
    ): String? {
        val longestKnown =
            knownCallingCodes
                .asSequence()
                .filter { it.isNotEmpty() && digits.startsWith(it) }
                .maxByOrNull { it.length }
        if (longestKnown != null) return longestKnown

        if (defaultCallingCode != null && digits.startsWith(defaultCallingCode)) {
            return defaultCallingCode
        }

        return lookupPhoneFormatCallingCode(digits)
    }

    private fun stripTrunkPrefix(
        subscriberDigits: String,
        trunkPrefixes: List<String>,
    ): String {
        if (subscriberDigits.isEmpty() || trunkPrefixes.isEmpty()) return subscriberDigits
        val matchedPrefix =
            trunkPrefixes
                .asSequence()
                .filter { it.isNotEmpty() && subscriberDigits.startsWith(it) }
                .maxByOrNull { it.length }
        return if (matchedPrefix != null) {
            subscriberDigits.removePrefix(matchedPrefix)
        } else {
            subscriberDigits
        }
    }

    fun lookupPhoneFormatTrunkPrefixes(callingCode: String): List<String> {
        return try {
            val formatter = PhoneFormat.getInstance()
            if (formatter.callingCodeOffsets == null) return emptyList()
            formatter.callingCodeInfo(callingCode)?.trunkPrefixes?.toList() ?: emptyList()
        } catch (ignored: Throwable) {
            emptyList()
        }
    }

    private fun lookupPhoneFormatCallingCode(digits: String): String? {
        return try {
            val formatter = PhoneFormat.getInstance()
            if (formatter.callingCodeOffsets == null) return null
            formatter.findCallingCodeInfo(digits)?.callingCode?.takeIf { it.isNotEmpty() }
        } catch (ignored: Throwable) {
            null
        }
    }

    fun formatForDisplay(phone: String): String {
        if (phone.isBlank()) return phone
        return try {
            val formatter = PhoneFormat.getInstance()
            if (formatter.callingCodeOffsets == null) return phone
            formatter.format(phone)
        } catch (ignored: Throwable) {
            phone
        }
    }
}
