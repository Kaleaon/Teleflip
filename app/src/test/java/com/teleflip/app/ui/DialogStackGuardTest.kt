// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Slice 1014 regression: Settings async loads (Connected Websites,
 * Two-Step, privacy pickers) stacked a dialog per repeat tap, and
 * async return callbacks stacked over dialogs opened meanwhile.
 * An async show is admitted only while no dialog is showing.
 */
class DialogStackGuardTest {
    @Test
    fun asyncShowAdmittedOnlyWhileNothingShowing() {
        val guard = DialogStackGuard()
        val dialog = Any()
        assertTrue(guard.canShowFromAsyncCallback())
        guard.register(dialog)
        assertTrue(guard.isAnyShowing())
        assertFalse(guard.canShowFromAsyncCallback())
    }

    @Test
    fun dismissReopensTheAsyncSlot() {
        val guard = DialogStackGuard()
        val first = Any()
        val second = Any()
        guard.register(first)
        guard.register(second)
        guard.unregister(first)
        assertFalse(guard.canShowFromAsyncCallback())
        guard.unregister(second)
        assertTrue(guard.canShowFromAsyncCallback())
    }

    @Test
    fun staleEntriesArePrunedOnRead() {
        // Slice 1015 regression (CI #3226): a dialog that left via
        // cancel()/teardown never unregistered, wedging the guard
        // shut for every later async show. Reading with a liveness
        // check drops the stale entry and keeps the live one.
        val guard = DialogStackGuard()
        val cancelled = Any()
        val live = Any()
        guard.register(cancelled)
        guard.register(live)
        assertTrue(guard.isAnyShowing { it === live })
        assertFalse(guard.isAnyShowing { false })
        assertTrue(guard.canShowFromAsyncCallback())
    }

    @Test
    fun registerAndUnregisterAreIdempotent() {
        val guard = DialogStackGuard()
        val dialog = Any()
        guard.unregister(dialog)
        guard.register(dialog)
        guard.register(dialog)
        guard.unregister(dialog)
        assertFalse(guard.isAnyShowing())
        guard.unregister(dialog)
        assertTrue(guard.canShowFromAsyncCallback())
    }
}
