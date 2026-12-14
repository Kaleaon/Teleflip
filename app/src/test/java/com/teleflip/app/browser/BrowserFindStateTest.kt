package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserFindStateTest {
    @Test
    fun testDisplayOrdinalIsOneBased() {
        assertEquals(1, BrowserFindState.displayOrdinal(0, 5))
        assertEquals(3, BrowserFindState.displayOrdinal(2, 5))
        assertEquals(5, BrowserFindState.displayOrdinal(4, 5))
    }

    @Test
    fun testDisplayOrdinalZeroWhenNoMatches() {
        assertEquals(0, BrowserFindState.displayOrdinal(0, 0))
        assertEquals(0, BrowserFindState.displayOrdinal(-1, 0))
    }

    @Test
    fun testDisplayOrdinalClampsRecountGlitches() {
        assertEquals(1, BrowserFindState.displayOrdinal(-1, 5))
        assertEquals(5, BrowserFindState.displayOrdinal(9, 5))
    }
}
