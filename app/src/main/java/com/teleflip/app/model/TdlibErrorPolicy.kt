package com.teleflip.app.model

/**
 * Classification for the generic TdApi.Error branch in TelegramManager
 * (bug-report triage Dec 10 2026, 18:39 CST). That branch filed an
 * ERROR bug report for every server error, so expected user-facing
 * 400s — "Need administrator rights in the channel chat" (x3, first
 * on 1.1.5), "Have no write access to the chat" — arrived as bug
 * reports, while the user saw no popup explaining the failure.
 * Expected errors are local-log + user popup only; unexpected errors
 * keep reporting. The batch GetChat path has its own classifier
 * (BatchChatFetchPolicy); this one covers everything else that lands
 * on the shared result handler.
 */
object TdlibErrorPolicy {
    enum class Kind {
        EXPECTED_USER,
        UNEXPECTED,
    }

    // Permission / stale-target / rate-limit answers the server gives
    // for ordinary user actions. Matched on message text because
    // TDLib surfaces these as plain 400/403/420 errors with no
    // machine-readable sub-code.
    private val expectedPhrases =
        listOf(
            "need administrator rights",
            "have no write access",
            // Dec 13 2026, 1.1.8 on the Schok: x8 in two minutes
            // opening/sending in chats with no access (interleaved
            // with the already-expected write-access and
            // CHANNEL_PRIVATE popups).
            "can't access the chat",
            "channel_private",
            "chat not found",
            "message not found",
            "user not found",
            "flood_wait",
            "slowmode_wait",
        )

    fun classify(
        code: Int,
        message: String?,
    ): Kind {
        val text = message.orEmpty()
        val expectedCode = code == 400 || code == 403 || code == 420
        val expectedText = expectedPhrases.any { text.contains(it, ignoreCase = true) }
        return if (expectedCode && expectedText) Kind.EXPECTED_USER else Kind.UNEXPECTED
    }

    /** Only unexpected errors are bug-report material. */
    fun shouldReport(kind: Kind): Boolean = kind == Kind.UNEXPECTED
}
