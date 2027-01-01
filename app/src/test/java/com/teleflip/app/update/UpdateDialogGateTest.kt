// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Slice 1013 regression: the update dialog stacked repeatedly on
 * Joe's Schok (Dec 30 2026 photo) because no show path checked for
 * an already-showing dialog. The gate must admit exactly one.
 */
class UpdateDialogGateTest {
    @Test
    fun firstAcquireSucceedsAndSecondIsRefusedWhileShowing() {
        val gate = UpdateDialogGate()
        assertFalse(gate.isShowing())
        assertTrue(gate.tryAcquire())
        assertTrue(gate.isShowing())
        assertFalse(gate.tryAcquire())
        assertFalse(gate.tryAcquire())
    }

    @Test
    fun releaseAfterDismissAllowsTheNextDialog() {
        val gate = UpdateDialogGate()
        assertTrue(gate.tryAcquire())
        gate.release()
        assertFalse(gate.isShowing())
        assertTrue(gate.tryAcquire())
    }

    @Test
    fun releaseIsIdempotent() {
        val gate = UpdateDialogGate()
        gate.release()
        assertTrue(gate.tryAcquire())
        gate.release()
        gate.release()
        assertTrue(gate.tryAcquire())
    }
}
