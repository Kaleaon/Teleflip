package com.teleflip.app.model

import java.util.Locale

/**
 * Target language options, normalization, banner/footer formatting, and
 * error classification for whole-chat and per-message translation.
 */
object TranslationLanguagePolicy {
    data class LanguageOption(
        val code: String,
        val displayName: String,
    )

    val COMMON_LANGUAGES: List<LanguageOption> =
        listOf(
            LanguageOption("en", "English"),
            LanguageOption("es", "Spanish"),
            LanguageOption("fr", "French"),
            LanguageOption("de", "German"),
            LanguageOption("it", "Italian"),
            LanguageOption("pt", "Portuguese"),
            LanguageOption("ru", "Russian"),
            LanguageOption("uk", "Ukrainian"),
            LanguageOption("ar", "Arabic"),
            LanguageOption("zh", "Chinese"),
            LanguageOption("ja", "Japanese"),
            LanguageOption("ko", "Korean"),
            LanguageOption("hi", "Hindi"),
            LanguageOption("tr", "Turkish"),
            LanguageOption("pl", "Polish"),
            LanguageOption("nl", "Dutch"),
        )

    private val LANGUAGE_CODE_REGEX = Regex("[A-Za-z]{2,3}(-[A-Za-z]{2,4})?")

    fun isValidCode(raw: String?): Boolean = !raw.isNullOrBlank() && LANGUAGE_CODE_REGEX.matches(raw.trim())

    fun normalizeCode(
        raw: String?,
        fallback: String = defaultSystemLanguage(),
    ): String {
        val candidate = raw?.trim().orEmpty()
        if (isValidCode(candidate)) {
            return formatNormalizedCode(candidate)
        }
        val safeFallback = fallback.trim()
        return if (isValidCode(safeFallback)) formatNormalizedCode(safeFallback) else "en"
    }

    fun defaultSystemLanguage(): String {
        val lang = Locale.getDefault().language.orEmpty().trim()
        return if (isValidCode(lang)) formatNormalizedCode(lang) else "en"
    }

    private fun formatNormalizedCode(code: String): String {
        val parts = code.split("-")
        return if (parts.size == 2) {
            "${parts[0].lowercase(Locale.ROOT)}-${parts[1].uppercase(Locale.ROOT)}"
        } else {
            code.lowercase(Locale.ROOT)
        }
    }

    fun badgeCode(languageCode: String): String = normalizeCode(languageCode).uppercase(Locale.ROOT)

    fun displayLabel(languageCode: String): String {
        val normalized = normalizeCode(languageCode)
        val badge = badgeCode(normalized)
        val match = COMMON_LANGUAGES.firstOrNull { it.code.equals(normalized, ignoreCase = true) }
        return if (match != null) "${match.displayName} ($badge)" else badge
    }

    fun settingsButtonLabel(languageCode: String): String = "🌐 Translation Language: ${displayLabel(languageCode)}"

    fun bannerLabel(
        languageCode: String,
        isTranslated: Boolean,
    ): String {
        val badge = badgeCode(languageCode)
        return if (isTranslated) {
            "Translated to $badge · Show Original"
        } else {
            "Translate to $badge"
        }
    }

    fun messageFooterLabel(languageCode: String): String = "Translated · ${badgeCode(languageCode)}"

    /**
     * Classifies TDLib translation failures that mean whole-chat translation
     * cannot continue (e.g. Telegram Premium required or feature unavailable).
     */
    fun fatalTranslationErrorMessage(errorMessage: String?): String? {
        val msg = errorMessage?.trim().orEmpty()
        val lower = msg.lowercase(Locale.ROOT)
        return when {
            "premium" in lower -> "Telegram Premium is required for whole-chat translation"
            "translation" in lower && ("disabled" in lower || "unavailable" in lower || "not supported" in lower) ->
                "Translation is unavailable for this chat"
            "language" in lower && ("unsupported" in lower || "invalid" in lower || "unknown" in lower) ->
                "Target language is not supported for translation"
            "403" in lower || "forbidden" in lower ->
                "Translation is not available for this account or chat"
            else -> null
        }
    }
}
