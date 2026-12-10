package com.teleflip.app.model

/**
 * Failure policy for best-effort presence refreshes (bug-report triage
 * Dec 10 2026, group #4). [com.teleflip.app.telegram.TelegramManager]
 * refreshUserStatus launched a GetUser query with no guard and no
 * catch: when it raced client teardown/restart, sendQuery's
 * "TDLib client is null" IllegalStateException escaped the coroutine
 * and filed an ERROR bug report (x3 from one phone). A status refresh
 * is cosmetic — the cached status stays on screen and the next chat
 * open retries — so it must fail soft: never attempt without a
 * client, and never report a failure.
 */
object StatusRefreshPolicy {
    enum class Failure {
        CLIENT_UNAVAILABLE,
        QUERY_FAILED,
    }

    /** Only attempt the query when a TDLib client exists. */
    fun shouldAttempt(clientPresent: Boolean): Boolean = clientPresent

    fun classifyError(message: String?): Failure =
        if (message.orEmpty().contains("client is null", ignoreCase = true)) {
            Failure.CLIENT_UNAVAILABLE
        } else {
            Failure.QUERY_FAILED
        }

    /** Presence refresh failures are local-log material, never reports. */
    fun shouldReport(failure: Failure): Boolean = false
}
