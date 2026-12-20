package com.teleflip.app.model

/**
 * Display label for who started a secret chat
 * (slice 412). TdApi.SecretChat.isOutbound was
 * dropped everywhere: only the pending/closed
 * state was folded in (slice 352), so a secret
 * chat Joe started and one the other side
 * started looked exactly alike behind the same
 * lock icon. Stored as a tri-state code so the
 * unknown case (no UpdateSecretChat seen yet, or
 * not a secret chat at all) renders nothing
 * instead of guessing a direction. Display
 * only; rendering it never marks anything read.
 */
object SecretChatOriginLabel {
    const val UNKNOWN = 0
    const val STARTED_BY_YOU = 1
    const val STARTED_BY_THEM = 2

    /** Code for a TDLib secret chat's isOutbound flag. */
    fun originOf(isOutbound: Boolean): Int = if (isOutbound) STARTED_BY_YOU else STARTED_BY_THEM

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(secretChatOrigin: Int): String? =
        when (secretChatOrigin) {
            STARTED_BY_YOU -> " \u00b7 secret chat started by you"
            STARTED_BY_THEM -> " \u00b7 secret chat started by them"
            else -> null
        }

    /** Spoken form for accessibility, or null when unknown. */
    fun contentDescription(secretChatOrigin: Int): String? =
        when (secretChatOrigin) {
            STARTED_BY_YOU -> "secret chat started by you"
            STARTED_BY_THEM -> "secret chat started by them"
            else -> null
        }
}
