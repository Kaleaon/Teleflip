package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DpadWebViewControllerTest {
    @Test
    fun testStartsInScrollModeWithNoLinks() {
        val controller = DpadWebViewController()
        assertEquals(BrowserMode.SCROLL, controller.mode)
        assertEquals(0, controller.linkCount)
        assertEquals(-1, controller.currentIndex)
    }

    @Test
    fun testToggleRefusesLinkJumpWithNoLinks() {
        val controller = DpadWebViewController()
        controller.onPageLoaded(0)
        assertEquals(BrowserMode.SCROLL, controller.toggleMode())
    }

    @Test
    fun testToggleEntersLinkJumpAndReturnsOnSecondToggle() {
        val controller = DpadWebViewController()
        controller.onPageLoaded(5)
        assertEquals(BrowserMode.LINK_JUMP, controller.toggleMode())
        assertEquals(0, controller.currentIndex)
        assertEquals(BrowserMode.SCROLL, controller.toggleMode())
    }

    @Test
    fun testNextAndPreviousWrapAround() {
        val controller = DpadWebViewController()
        controller.onPageLoaded(3)
        assertEquals(1, controller.nextLink())
        assertEquals(2, controller.nextLink())
        assertEquals(0, controller.nextLink())
        assertEquals(2, controller.previousLink())
        assertEquals(1, controller.previousLink())
        assertEquals(0, controller.previousLink())
        assertEquals(2, controller.previousLink())
    }

    @Test
    fun testSteppingWithNoLinksReturnsMinusOne() {
        val controller = DpadWebViewController()
        controller.onPageLoaded(0)
        assertEquals(-1, controller.nextLink())
        assertEquals(-1, controller.previousLink())
    }

    @Test
    fun testJumpToLinkIsOneBasedAndRejectsOutOfRange() {
        val controller = DpadWebViewController()
        controller.onPageLoaded(9)
        assertEquals(2, controller.jumpToLink(3))
        assertEquals(8, controller.jumpToLink(9))
        assertNull(controller.jumpToLink(10))
        assertNull(controller.jumpToLink(0))
        assertEquals(8, controller.currentIndex)
    }

    @Test
    fun testLoadingPageWithNoLinksDropsLinkJumpMode() {
        val controller = DpadWebViewController()
        controller.onPageLoaded(4)
        controller.toggleMode()
        assertEquals(BrowserMode.LINK_JUMP, controller.mode)
        controller.onPageLoaded(0)
        assertEquals(BrowserMode.SCROLL, controller.mode)
        assertEquals(-1, controller.currentIndex)
    }

    @Test
    fun testForceScrollModeClearsHighlightIndex() {
        val controller = DpadWebViewController()
        controller.onPageLoaded(4)
        controller.toggleMode()
        controller.nextLink()
        controller.forceScrollMode()
        assertEquals(BrowserMode.SCROLL, controller.mode)
        assertEquals(-1, controller.currentIndex)
    }
}
