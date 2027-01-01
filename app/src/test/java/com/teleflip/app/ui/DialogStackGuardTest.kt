// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.ref.WeakReference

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

    @Test
    fun keyedDialogIsEligibleForGarbageCollectionAndPrunedByDialogForKey() {
        val guard = DialogStackGuard()
        val ref = registerEphemeralDialog(guard, "auto-save-downloads")

        awaitGarbageCollection(ref)

        assertNull("Keyed dialog should be eligible for garbage collection", ref.get())
        assertNull(guard.dialogForKey("auto-save-downloads") { true })
        assertEquals(0, guard.keyedEntryCount())
    }

    @Test
    fun clearedKeyedReferenceIsPrunedByIsAnyShowing() {
        val guard = DialogStackGuard()
        val ref = registerEphemeralDialog(guard, "change-phone-code")

        awaitGarbageCollection(ref)

        assertNull("Keyed dialog should be eligible for garbage collection", ref.get())
        assertFalse(guard.isAnyShowing { true })
        assertEquals(0, guard.keyedEntryCount())
    }

    @Test
    fun clearedKeyedReferenceIsPrunedByUnregisterWhileLiveRemains() {
        val guard = DialogStackGuard()
        val staleRef = registerEphemeralDialog(guard, "stale-key")
        val live = Any()
        val other = Any()
        guard.register("live-key", live)
        guard.register("other-key", other)

        awaitGarbageCollection(staleRef)

        assertNull("Stale keyed dialog should be eligible for garbage collection", staleRef.get())
        guard.unregister(other)

        assertEquals(1, guard.keyedEntryCount())
        assertSame(live, guard.dialogForKey("live-key") { true })
    }

    private fun registerEphemeralDialog(
        guard: DialogStackGuard,
        key: String,
    ): WeakReference<Any> {
        val dialog = Any()
        guard.register(key, dialog)
        return WeakReference(dialog)
    }

    @Suppress("ExplicitGarbageCollectionCall")
    private fun awaitGarbageCollection(ref: WeakReference<*>) {
        repeat(50) {
            if (ref.get() == null) return
            System.gc()
            Thread.sleep(10)
        }
    }
}
