package com.teleflip.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FocusSearchGuardTest {
    @Test
    fun `successful dispatch passes through`() {
        assertTrue(FocusSearchGuard.dispatch(61) { true })
        assertFalse(FocusSearchGuard.dispatch(61) { false })
    }

    @Test
    fun `focus search failure is swallowed and key consumed`() {
        val handled =
            FocusSearchGuard.dispatch(61) {
                throw IllegalStateException(
                    "focus search returned a view that wasn't able to take focus!",
                )
            }
        assertTrue(handled)
    }

    @Test
    fun `other illegal state still propagates`() {
        try {
            FocusSearchGuard.dispatch(61) { throw IllegalStateException("real bug") }
            fail("expected IllegalStateException")
        } catch (e: IllegalStateException) {
            assertEquals("real bug", e.message)
        }
    }

    @Test
    fun `null message is not a focus search failure`() {
        assertFalse(FocusSearchGuard.isFocusSearchFailure(IllegalStateException()))
    }
}
