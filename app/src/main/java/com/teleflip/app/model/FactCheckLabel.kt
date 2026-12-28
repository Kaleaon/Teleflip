package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a fact-check note attached to a message.
 * TDLib carries it in `Message.factCheck` (note text plus the
 * country it applies to); it was dropped everywhere, so a
 * fact-checked post looked like any other message and the note
 * was unreadable. No note renders nothing. Display only.
 */
object FactCheckLabel {
    /**
     * Block appended under the message body, e.g.
     * "🔎 Fact check (US): <note>" — or null if no note.
     */
    fun bodyBlock(
        factCheckText: String,
        countryCode: String,
    ): UiText? {
        val note = flatten(factCheckText) ?: return null
        val country = countryCode.trim().uppercase()
        return if (country.isEmpty()) {
            UiText.resource(R.string.label_fact_check_fact_check, note)
        } else {
            UiText.resource(R.string.label_fact_check_fact_check_2, country, note)
        }
    }

    /** Spoken form for accessibility, or null if no note. */
    fun contentDescription(
        factCheckText: String,
        countryCode: String,
    ): UiText? {
        val note = flatten(factCheckText) ?: return null
        val country = countryCode.trim().uppercase()
        return if (country.isEmpty()) {
            UiText.resource(R.string.label_fact_check_fact_check_3, note)
        } else {
            UiText.resource(R.string.label_fact_check_fact_check_for, country, note)
        }
    }

    private fun flatten(text: String): String? {
        val flat = text.replace(Regex("\\s+"), " ").trim()
        return flat.ifEmpty { null }
    }
}
