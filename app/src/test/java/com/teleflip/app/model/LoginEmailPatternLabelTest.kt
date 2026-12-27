package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LoginEmailPatternLabelTest {
    @Test
    fun loginEmailPatternShowsHeaderLine() {
        assertEquals(
            "Login email: j***@example.com",
            LoginEmailPatternLabel.headerLine(" j***@example.com ").resolveForTest(),
        )
    }

    @Test
    fun blankLoginEmailPatternRendersNothing() {
        assertNull(LoginEmailPatternLabel.headerLine(null).resolveForTest())
        assertNull(LoginEmailPatternLabel.headerLine("").resolveForTest())
        assertNull(LoginEmailPatternLabel.headerLine("   ").resolveForTest())
    }
}
