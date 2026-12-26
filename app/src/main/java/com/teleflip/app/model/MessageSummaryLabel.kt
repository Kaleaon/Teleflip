package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(summaryLanguageCode: String): UiText? {
        val code = summaryLanguageCode.trim()
        if (code.isEmpty()) return null
        return UiText.resource(R.string.label_message_summary_summary_available, code)
    }

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(summaryLanguageCode: String): UiText? {
        val code = summaryLanguageCode.trim()
        if (code.isEmpty()) return null
        return UiText.resource(R.string.label_message_summary_summary_available_in, code)
    }
}
