// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

/**
 * Re-offer decision + dialog text for queued bug reports (queue item 6:
 * automatic bug reporting) — the MANUAL mail-composer fallback.
 *
 * The launch offer this object used to drive is retired (spec step 3):
 * queued reports now flush automatically to the endpoint, and the
 * mail composer is reachable only from the Settings entry, oldest
 * first, one composer open per send. A dismissed offer is not
 * re-offered for [OFFER_COOLDOWN_MS], so a "Later" tap is respected;
 * a sent report is dropped by the caller ([ReportQueue.remove]) and
 * the next-oldest is offered at the next manual send. This object
 * stays as the manual-fallback helper (WIRING §9 rollback: endpoint
 * blanked → queue only → mail still available manually). Pure JVM:
 * no `android.*` imports, so it runs in plain JUnit.
 */
object ReportMailOffer {
    /** SharedPreferences key holding the last offer time (epoch ms). */
    const val PREF_LAST_OFFERED_MS: String = "pref_report_mail_last_offered_ms"

    /** A dismissed offer is not re-offered inside this window. */
    const val OFFER_COOLDOWN_MS: Long = 24L * 60L * 60L * 1000L

    /**
     * Offer when reports are queued and no offer fired inside the
     * cooldown. A clock set backwards never offers (the stored time
     * is in the future), and a never-offered queue always offers.
     */
    fun shouldOffer(
        pendingCount: Int,
        lastOfferedMs: Long,
        nowMs: Long,
    ): Boolean {
        if (pendingCount <= 0) return false
        if (lastOfferedMs <= 0L) return true
        if (nowMs < lastOfferedMs) return false
        return nowMs - lastOfferedMs >= OFFER_COOLDOWN_MS
    }

    /** Oldest queued report — the one the next offer sends. */
    fun nextToSend(pending: List<BugReport>): BugReport? = pending.firstOrNull()

    /**
     * Dialog body for the re-offer: how many are waiting plus the
     * oldest report's kind and component, so Joe can tell at a glance
     * whether it is the crash he just saw. Empty when nothing is queued.
     */
    fun offerText(pending: List<BugReport>): String {
        val oldest = pending.firstOrNull() ?: return ""
        val countWord =
            if (pending.size == 1) {
                "1 unsent bug report"
            } else {
                "${pending.size} unsent bug reports"
            }
        val verb = if (pending.size == 1) "is" else "are"
        return "$countWord $verb waiting to be sent by email.\n" +
            "Oldest: ${oldest.kind} in ${oldest.component}.\n" +
            "Send it now? The mail composer opens with everything filled in — you tap Send."
    }
}
