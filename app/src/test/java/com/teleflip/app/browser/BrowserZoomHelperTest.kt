package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserZoomHelperTest {
    @Test
    fun testStepInWalksTheLadder() {
        assertEquals(125, BrowserZoomHelper.stepIn(100))
        assertEquals(150, BrowserZoomHelper.stepIn(125))
        assertEquals(200, BrowserZoomHelper.stepIn(150))
        assertEquals(300, BrowserZoomHelper.stepIn(200))
    }

    @Test
    fun testStepOutWalksTheLadderDown() {
        assertEquals(200, BrowserZoomHelper.stepOut(300))
        assertEquals(150, BrowserZoomHelper.stepOut(200))
        assertEquals(125, BrowserZoomHelper.stepOut(150))
        assertEquals(100, BrowserZoomHelper.stepOut(125))
    }

    @Test
    fun testStepsStayPutAtTheEnds() {
        assertEquals(300, BrowserZoomHelper.stepIn(300))
        assertEquals(100, BrowserZoomHelper.stepOut(100))
    }

    @Test
    fun testSanitizeMapsToStepAtOrBelow() {
        assertEquals(100, BrowserZoomHelper.sanitize(110))
        assertEquals(150, BrowserZoomHelper.sanitize(160))
        assertEquals(200, BrowserZoomHelper.sanitize(250))
    }

    @Test
    fun testSanitizeClampsOutOfRange() {
        assertEquals(300, BrowserZoomHelper.sanitize(999))
        assertEquals(100, BrowserZoomHelper.sanitize(0))
        assertEquals(100, BrowserZoomHelper.sanitize(-5))
    }
}
