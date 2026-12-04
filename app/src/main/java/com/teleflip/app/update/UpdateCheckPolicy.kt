// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.update

/*
 * Daily-check outcome policy (1.0.7, Phase 1.0.7 spec §2 step 3 / §4).
 *
 * Pure Kotlin: no Android imports, so this file is plain-JUnit
 * testable off-Gradle. It maps a check result to what the daily
 * worker should do with it — the only decision the worker makes
 * that is not a side effect (saving / clearing the pending record
 * lives in [UpdateCheckWorker.doWork]).
 */

/** What the daily check worker should do with a check result. */
enum class UpdateCheckOutcome {
    /** The check finished — or failed in a way a retry will not fix. */
    SUCCESS,

    /** The check failed transiently (no connection): try again on backoff. */
    RETRY,
}

/** Pure mapping from an [UpdateState] to the worker outcome. */
object UpdateCheckPolicy {
    /**
     * A network failure is the only retryable outcome: the phone was
     * briefly offline and the next attempt may succeed. Every other
     * state finishes the run — up to date, update found, and an
     * unreadable update list (a malformed file will not fix itself
     * on retry; the next daily run checks again).
     */
    fun outcomeFor(state: UpdateState): UpdateCheckOutcome =
        if (state is UpdateState.Error && state.reason == UpdateManager.NO_CONNECTION_ERROR) {
            UpdateCheckOutcome.RETRY
        } else {
            UpdateCheckOutcome.SUCCESS
        }
}
