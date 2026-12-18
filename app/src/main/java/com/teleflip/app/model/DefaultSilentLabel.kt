package com.teleflip.app.model

/**
 * Display label for a chat whose notifications are
 * disabled by default. TDLib carries the flag on
 * `TdApi.Chat` (`defaultDisableNotification`) and
 * keeps it live with
 * `UpdateChatDefaultDisableNotification`; it was
 * dropped everywhere, so nothing in the list said
 * the chat starts silent. Display only.
 */
object DefaultSilentLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(off: Boolean): String? = if (off) " · silent by default" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(off: Boolean): String? = if (off) "notifications off by default" else null
}
