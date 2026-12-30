// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Slice 1016 regression: slice 1014 admitted an async dialog only
 * while no dialog was showing, which dropped legitimate result /
 * refresh dialogs shown over a still-open parent (CI #3226/#3227,
 * 70 unit tests). The guard is keyed by dialog identity instead:
 * same key = single instance, different key = stacks over parent.
 */
class DialogStackGuardTest {
    @Test
    fun sameKeyResolvesToTheShowingInstance() {
        val guard = DialogStackGuard()
        val first = Any()
        guard.register("connected-websites", first)
        assertEquals(first, guard.dialogForKey("connected-websites") { true })
        // A nested dialog under a different key is not blocked by it.
        assertNull(guard.dialogForKey("feature-menu:Seen by (2)") { true })
    }

    @Test
    fun reregisteringAKeyReplacesTheInstance() {
        val guard = DialogStackGuard()
        val stale = Any()
        val fresh = Any()
        guard.register("privacy-archive", stale)
        guard.register("privacy-archive", fresh)
        assertEquals(fresh, guard.dialogForKey("privacy-archive") { true })
    }

    @Test
    fun unregisterClearsTheKey() {
        val guard = DialogStackGuard()
        val dialog = Any()
        guard.register("notifications-sounds", dialog)
        guard.unregister(dialog)
        assertNull(guard.dialogForKey("notifications-sounds") { true })
        assertFalse(guard.isAnyShowing())
    }

    @Test
    fun staleEntriesArePrunedOnRead() {
        // A dialog that left via cancel()/teardown never
        // unregistered; reading with a liveness check drops the
        // stale entry and keeps the live one.
        val guard = DialogStackGuard()
        val cancelled = Any()
        val live = Any()
        guard.register("cancelled", cancelled)
        guard.register("live", live)
        assertNull(guard.dialogForKey("cancelled") { it === live })
        assertEquals(live, guard.dialogForKey("live") { it === live })
        assertTrue(guard.isAnyShowing { it === live })
        assertFalse(guard.isAnyShowing { false })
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
        assertNull(guard.dialogForKey("anything") { true })
    }
}
