package com.teleflip.app.model

/**
 * Display label for messages Telegram can summarize. TDLib
 * carries this in `Message.summaryLanguageCode`: the IETF
 * language tag of the message language in which it can be
 * summarized, empty when no summary is available. It was
 * dropped everywhere, so a summarizable long message looked
 * like any other. Display only — requesting the summary
 * (TDLib summarizeMessage) is not wired here.
 */
object MessageSummaryLabel {
    /**
     * Meta-line suffix appended after the time, e.g.
     * " · summary available (en)" — or null when no
     * summary is available for the message.
     */
    fun metaSuffix(summaryLanguageCode: String): String? {
        val code = summaryLanguageCode.trim()
        if (code.isEmpty()) return null
        return " · summary available ($code)"
    }

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(summaryLanguageCode: String): String? {
        val code = summaryLanguageCode.trim()
        if (code.isEmpty()) return null
        return "summary available in $code"
    }
}
