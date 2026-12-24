package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Test

class CallKeyPolicyTest {
    @Test
    fun shortPressReleasedIsTap() {
        // Joe, Dec 24 2026: tap Call toggles voice input, hold
        // starts the Telegram voice call. A quick press-and-release
        // must read as the tap, never as a call.
        val downAt = 1_000_000L
        assertEquals(
            CallKeyPolicy.Press.TAP,
            CallKeyPolicy.onRelease(downAt, downAt + 120L, holdFired = false),
        )
        assertEquals(
            CallKeyPolicy.Press.TAP,
            CallKeyPolicy.onRelease(
                downAt,
                downAt + CallKeyPolicy.HOLD_THRESHOLD_MS - 1L,
                holdFired = false,
            ),
        )
    }

    @Test
    fun pressHeldToThresholdIsHoldOnRepeatOrRelease() {
        val downAt = 1_000_000L
        val heldUntil = downAt + CallKeyPolicy.HOLD_THRESHOLD_MS
        // Phones that repeat the key: the hold fires mid-press.
        assertEquals(
            CallKeyPolicy.Press.NONE,
            CallKeyPolicy.onRepeat(downAt, heldUntil - 1L, holdFired = false),
        )
        assertEquals(
            CallKeyPolicy.Press.HOLD,
            CallKeyPolicy.onRepeat(downAt, heldUntil, holdFired = false),
        )
        // Phones that never repeat this key: the same hold fires
        // on release instead of being lost.
        assertEquals(
            CallKeyPolicy.Press.HOLD,
            CallKeyPolicy.onRelease(downAt, heldUntil + 900L, holdFired = false),
        )
    }

    @Test
    fun firedHoldNeverFiresAgain() {
        val downAt = 1_000_000L
        val later = downAt + CallKeyPolicy.HOLD_THRESHOLD_MS + 900L
        assertEquals(
            CallKeyPolicy.Press.NONE,
            CallKeyPolicy.onRepeat(downAt, later, holdFired = true),
        )
        assertEquals(
            CallKeyPolicy.Press.NONE,
            CallKeyPolicy.onRelease(downAt, later, holdFired = true),
        )
    }

    @Test
    fun releaseWithoutRecordedPressIsNotTap() {
        assertEquals(
            CallKeyPolicy.Press.NONE,
            CallKeyPolicy.onRelease(0L, 1_000_000L, holdFired = false),
        )
        assertEquals(
            CallKeyPolicy.Press.NONE,
            CallKeyPolicy.onRepeat(0L, 1_000_000L, holdFired = false),
        )
    }

    @Test
    fun clockMovedBackMidPressReadsAsTap() {
        val downAt = 1_000_000L
        assertEquals(
            CallKeyPolicy.Press.TAP,
            CallKeyPolicy.onRelease(downAt, downAt - 5_000L, holdFired = false),
        )
    }
}
