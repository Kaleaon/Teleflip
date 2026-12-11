package com.teleflip.app.ui

import android.content.Context
import java.util.Locale

data class CountryEntry(
    val callingCode: String,
    val isoCode: String,
    val name: String,
    val phoneMask: String? = null,
) {
    val formattedCallingCode: String
        get() = "+$callingCode"

    val buttonLabel: String
        get() = "Country: $name (+$callingCode)"

    val exampleHint: String
        get() =
            if (!phoneMask.isNullOrBlank()) {
                "+$callingCode $phoneMask"
            } else {
                "+$callingCode ..."
            }
}

object CountryCatalog {
    private val sharedCodePreferredIso =
        mapOf(
            "1" to "US",
            "7" to "RU",
        )

    @Volatile
    private var cachedEntries: List<CountryEntry>? = null

    fun parse(rawText: String): List<CountryEntry> {
        if (rawText.isBlank()) return emptyList()
        val entries = mutableListOf<CountryEntry>()
        for (line in rawText.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val parts = trimmed.split(';')
            if (parts.size < 3) continue
            val callingCode = parts[0].trim().filter { it.isDigit() }
            val isoCode = parts[1].trim().uppercase(Locale.US)
            val name = parts[2].trim()
            val mask = parts.getOrNull(3)?.trim()?.takeIf { it.isNotEmpty() }
            if (callingCode.isEmpty() || isoCode.isEmpty() || name.isEmpty()) continue
            entries.add(
                CountryEntry(
                    callingCode = callingCode,
                    isoCode = isoCode,
                    name = name,
                    phoneMask = mask,
                ),
            )
        }
        return entries.sortedBy { it.name.lowercase(Locale.US) }
    }

    fun loadFromAssets(context: Context): List<CountryEntry> {
        cachedEntries?.let { return it }
        val loaded =
            try {
                context.assets.open("countries.txt").bufferedReader().use { reader ->
                    parse(reader.readText())
                }
            } catch (ignored: Exception) {
                emptyList()
            }
        if (loaded.isNotEmpty()) {
            cachedEntries = loaded
        }
        return loaded
    }

    fun findByIso(
        entries: List<CountryEntry>,
        isoCode: String?,
    ): CountryEntry? {
        val normalized = isoCode?.trim()?.uppercase(Locale.US).orEmpty()
        if (normalized.isEmpty()) return null
        return entries.firstOrNull { it.isoCode.equals(normalized, ignoreCase = true) }
    }

    fun findByCallingCode(
        entries: List<CountryEntry>,
        callingCode: String?,
        preferredIso: String? = null,
    ): CountryEntry? {
        val digits = callingCode?.filter { it.isDigit() }.orEmpty()
        if (digits.isEmpty()) return null
        val matches = entries.filter { it.callingCode == digits }
        if (matches.isEmpty()) return null
        return pickPreferred(matches, digits, preferredIso)
    }

    fun matchPrefix(
        entries: List<CountryEntry>,
        phoneInput: String,
        preferredCountry: CountryEntry? = null,
    ): CountryEntry? {
        val trimmed = phoneInput.trim()
        if (!trimmed.startsWith("+")) return null
        val digits = trimmed.substring(1).filter { it.isDigit() }
        if (digits.isEmpty()) return null

        val matching = entries.filter { digits.startsWith(it.callingCode) }
        if (matching.isEmpty()) return null
        val longestLen = matching.maxOf { it.callingCode.length }
        val bestMatches = matching.filter { it.callingCode.length == longestLen }

        if (preferredCountry != null && bestMatches.any { it.isoCode == preferredCountry.isoCode && it.callingCode == preferredCountry.callingCode }) {
            return preferredCountry
        }
        return pickPreferred(bestMatches, bestMatches.first().callingCode, preferredCountry?.isoCode)
    }

    fun resolveDefaultCountry(
        entries: List<CountryEntry>,
        simCountryIso: String? = null,
        phoneFormatDefaultCountry: String? = null,
        localeCountry: String? = Locale.getDefault().country,
    ): CountryEntry? {
        if (entries.isEmpty()) return null
        return findByIso(entries, simCountryIso)
            ?: findByIso(entries, phoneFormatDefaultCountry)
            ?: findByIso(entries, localeCountry)
            ?: findByIso(entries, "US")
            ?: entries.first()
    }

    fun search(
        entries: List<CountryEntry>,
        query: String,
    ): List<CountryEntry> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return entries

        val lower = trimmed.lowercase(Locale.US)
        val digitsQuery = trimmed.removePrefix("+").filter { it.isDigit() }
        val hasDigits = digitsQuery.isNotEmpty() && trimmed.all { it.isDigit() || it == '+' || it == ' ' }

        val prefixMatches = mutableListOf<CountryEntry>()
        val otherMatches = mutableListOf<CountryEntry>()

        for (entry in entries) {
            when (matchRank(entry, lower, digitsQuery, hasDigits)) {
                0 -> prefixMatches.add(entry)
                1 -> otherMatches.add(entry)
            }
        }
        return prefixMatches + otherMatches
    }

    private fun matchRank(
        entry: CountryEntry,
        lowerQuery: String,
        digitsQuery: String,
        hasDigits: Boolean,
    ): Int {
        val nameLower = entry.name.lowercase(Locale.US)
        val isoLower = entry.isoCode.lowercase(Locale.US)
        val isPrefix =
            nameLower.startsWith(lowerQuery) ||
                isoLower == lowerQuery ||
                (hasDigits && entry.callingCode.startsWith(digitsQuery))
        if (isPrefix) return 0
        val isSubstring =
            nameLower.contains(lowerQuery) ||
                isoLower.startsWith(lowerQuery) ||
                (hasDigits && entry.callingCode.contains(digitsQuery))
        return if (isSubstring) 1 else -1
    }

    fun replaceCallingCodePrefix(
        currentInput: String,
        previousCountry: CountryEntry?,
        newCountry: CountryEntry,
        entries: List<CountryEntry> = emptyList(),
    ): String {
        val trimmed = currentInput.trim()
        if (trimmed.isEmpty()) {
            return newCountry.formattedCallingCode
        }
        val subscriberDigits =
            if (trimmed.startsWith("+")) {
                val allDigits = trimmed.substring(1).filter { it.isDigit() }
                val matched = matchPrefix(entries, trimmed, previousCountry) ?: previousCountry
                val prefixToStrip =
                    if (matched != null && allDigits.startsWith(matched.callingCode)) {
                        matched.callingCode
                    } else {
                        ""
                    }
                allDigits.removePrefix(prefixToStrip)
            } else {
                trimmed.filter { it.isDigit() }
            }
        return if (subscriberDigits.isEmpty()) {
            newCountry.formattedCallingCode
        } else {
            "${newCountry.formattedCallingCode}$subscriberDigits"
        }
    }

    private fun pickPreferred(
        matches: List<CountryEntry>,
        callingCode: String,
        preferredIso: String?,
    ): CountryEntry {
        if (!preferredIso.isNullOrBlank()) {
            matches.firstOrNull { it.isoCode.equals(preferredIso, ignoreCase = true) }?.let { return it }
        }
        val defaultIso = sharedCodePreferredIso[callingCode]
        if (defaultIso != null) {
            matches.firstOrNull { it.isoCode.equals(defaultIso, ignoreCase = true) }?.let { return it }
        }
        return matches.first()
    }
}
