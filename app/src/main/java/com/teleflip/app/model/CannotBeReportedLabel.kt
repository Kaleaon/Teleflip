package com.teleflip.app.model

/**
 * Display label for a chat that
 * cannot be reported (slice 392).
 * TdApi.Chat.canBeReported was
 * dropped everywhere: populate
 * only extracted a few flags, so a
 * chat Telegram does not allow
 * reporting looked exactly like
 * one that can be reported. Stored
 * inverted as cannotBeReported, so
 * reportable or unknown renders
 * nothing and no chat is falsely
 * marked. Display only; rendering
 * it never marks anything read or
 * files a report.
 */
object CannotBeReportedLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(cannotBeReported: Boolean): String? = if (cannotBeReported) " · cannot be reported" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(cannotBeReported: Boolean): String? = if (cannotBeReported) "cannot be reported" else null
}
