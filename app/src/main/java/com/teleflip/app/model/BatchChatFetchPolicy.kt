package com.teleflip.app.model

/**
 * Failure classification for batch GetChat fetches (bug-report triage
 * Dec 10 2026, groups #1+#2). Every timed-out or stale chat in a
 * batch used to file its own ERROR bug report — 131 timeout reports
 * and 14 "Chat not found" reports from one phone in three days, the
 * reporting itself adding queue/memory pressure on a 48 MiB heap.
 * Timeouts and expected TDLib errors are local-log material; only
 * unexpected failures earn a report, and then one coalesced summary
 * per batch dispatch, never one per chat.
 */
object BatchChatFetchPolicy {
    enum class Failure {
        TIMEOUT,
        CHAT_NOT_FOUND,
        EXPECTED,
        UNEXPECTED,
    }

    // Dead (chat-not-found) ids are remembered so pagination stops
    // re-spending GetChat slots on them; the set is capped so a
    // pathological account cannot grow it without bound.
    const val MAX_DEAD_CHAT_IDS = 2000

    fun classifyError(message: String?): Failure {
        val text = message.orEmpty()
        return when {
            text.contains("chat not found", ignoreCase = true) ->
                Failure.CHAT_NOT_FOUND
            text.contains("have no write access", ignoreCase = true) ||
                text.contains("can't access the chat", ignoreCase = true) ||
                text.contains("need administrator rights", ignoreCase = true) ->
                Failure.EXPECTED
            else -> Failure.UNEXPECTED
        }
    }

    /** Only unexpected failures are bug-report material. */
    fun shouldReport(failure: Failure): Boolean = failure == Failure.UNEXPECTED

    fun shouldRememberDead(currentDeadCount: Int): Boolean = currentDeadCount < MAX_DEAD_CHAT_IDS

    /**
     * One summary line for a finished batch dispatch, or null when
     * nothing unexpected happened (timeouts / stale ids alone never
     * file a report).
     */
    fun summaryReport(
        timeouts: Int,
        chatNotFound: Int,
        unexpected: Int,
        firstUnexpectedMessage: String?,
    ): String? {
        if (unexpected <= 0) return null
        return "Batch chat fetch: $unexpected unexpected failure(s) " +
            "($timeouts timeout(s), $chatNotFound chat-not-found); " +
            "first: ${firstUnexpectedMessage.orEmpty()}"
    }
}
