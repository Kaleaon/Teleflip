// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.update

/*
 * Single-instance gate for the self-update dialog (slice 1013).
 *
 * Pure Kotlin: no Android imports, so this file is plain-JUnit
 * testable off-Gradle. Joe's Dec 30 2026 photo showed the update
 * dialog stacked repeatedly down the Schok screen, each copy with
 * its own Download / Later softkeys: neither show path (the launch
 * prompt, the Settings manual check) checked whether a dialog was
 * already showing, so every extra trigger added another window.
 * The flow now acquires this gate before showing and releases it
 * when the dialog dismisses, so at most one update dialog exists
 * at a time no matter which path fires or how often.
 */
class UpdateDialogGate {
    private var showing = false

    /** True while an update dialog holds the gate. */
    fun isShowing(): Boolean = showing

    /**
     * Claims the one dialog slot. Returns true when the caller may
     * show its dialog; false when one is already showing and the
     * caller must do nothing (no second window, no refire).
     */
    fun tryAcquire(): Boolean {
        if (showing) return false
        showing = true
        return true
    }

    /** Frees the slot when the dialog dismisses; safe to repeat. */
    fun release() {
        showing = false
    }
}
