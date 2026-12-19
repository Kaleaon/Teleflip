package com.teleflip.app.model

/**
 * Display label for a secret chat that is not
 * ready (slice 352). TdApi.SecretChat.state was
 * dropped everywhere: UpdateSecretChat was never
 * dispatched, so a pending secret chat (the other
 * side has not accepted yet, messages cannot be
 * exchanged) and a closed one looked exactly like
 * a working secret chat behind the same lock icon.
 * Warning-only -- ready and unknown (0) are the
 * ordinary cases and render nothing. Display
 * only; rendering it never marks anything read.
 */
object SecretChatStateLabel {
    const val UNKNOWN_OR_READY = 0
    const val PENDING = 1
    const val CLOSED = 2

    /** Code for a TDLib secret-chat state. */
    fun stateOf(
        isPending: Boolean,
        isClosed: Boolean,
    ): Int =
        when {
            isClosed -> CLOSED
            isPending -> PENDING
            else -> UNKNOWN_OR_READY
        }

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(secretChatState: Int): String? =
        when (secretChatState) {
            PENDING -> " \u00b7 secret chat pending"
            CLOSED -> " \u00b7 secret chat closed"
            else -> null
        }

    /** Spoken form for accessibility, or null when ready. */
    fun contentDescription(secretChatState: Int): String? =
        when (secretChatState) {
            PENDING -> "secret chat pending, not accepted yet"
            CLOSED -> "secret chat closed"
            else -> null
        }
}
