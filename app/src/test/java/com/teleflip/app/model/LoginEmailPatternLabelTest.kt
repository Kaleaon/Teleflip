package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LoginEmailPatternLabelTest {
    @Test
    fun loginEmailPatternShowsHeaderLine() {
        assertEquals(
            "Login email: j***@example.com",
            LoginEmailPatternLabel.headerLine(" j***@example.com "),
        )
    }

    @Test
    fun blankLoginEmailPatternRendersNothing() {
        assertNull(LoginEmailPatternLabel.headerLine(null))
        assertNull(LoginEmailPatternLabel.headerLine(""))
        assertNull(LoginEmailPatternLabel.headerLine("   "))
    }
}
