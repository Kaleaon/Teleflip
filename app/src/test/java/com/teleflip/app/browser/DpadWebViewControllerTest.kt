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

    @Test
    fun testToggleNativeFocusModeTogglesWithoutLinks() {
        val controller = DpadWebViewController()
        controller.onPageLoaded(0)
        assertEquals(BrowserMode.NATIVE_FOCUS, controller.toggleNativeFocusMode())
        assertEquals(BrowserMode.NATIVE_FOCUS, controller.mode)
        assertEquals(BrowserMode.SCROLL, controller.toggleNativeFocusMode())
        assertEquals(BrowserMode.SCROLL, controller.mode)
    }

    @Test
    fun testOnPageLoadedZeroPreservesNativeFocusMode() {
        val controller = DpadWebViewController()
        controller.toggleNativeFocusMode()
        assertEquals(BrowserMode.NATIVE_FOCUS, controller.mode)
        controller.onPageLoaded(0)
        assertEquals(BrowserMode.NATIVE_FOCUS, controller.mode)
        assertEquals(-1, controller.currentIndex)
    }

    @Test
    fun testForceScrollModeResetsNativeFocusMode() {
        val controller = DpadWebViewController()
        controller.toggleNativeFocusMode()
        assertEquals(BrowserMode.NATIVE_FOCUS, controller.mode)
        controller.forceScrollMode()
        assertEquals(BrowserMode.SCROLL, controller.mode)
        assertEquals(-1, controller.currentIndex)
    }

    private fun gridRects(): List<LinkRect> {
        // 3x3 grid, DOM order row-major, 10x10 links on a 20px pitch.
        return listOf(
            LinkRect(0, 0, 10, 10),
            LinkRect(20, 0, 30, 10),
            LinkRect(40, 0, 50, 10),
            LinkRect(0, 20, 10, 30),
            LinkRect(20, 20, 30, 30),
            LinkRect(40, 20, 50, 30),
            LinkRect(0, 40, 10, 50),
            LinkRect(20, 40, 30, 50),
            LinkRect(40, 40, 50, 50),
        )
    }

    private fun centerController(): DpadWebViewController {
        val controller = DpadWebViewController()
        controller.onPageLoaded(9)
        controller.jumpToLink(5)
        return controller
    }

    @Test
    fun testLinkRectCenters() {
        val rect = LinkRect(0, 0, 10, 20)
        assertEquals(5, rect.centerX)
        assertEquals(10, rect.centerY)
    }

    @Test
    fun testStepSpatialMovesToNearestLinkInEachDirection() {
        assertEquals(1, centerController().stepSpatial(gridRects(), SpatialDirection.UP))
        assertEquals(7, centerController().stepSpatial(gridRects(), SpatialDirection.DOWN))
        assertEquals(3, centerController().stepSpatial(gridRects(), SpatialDirection.LEFT))
        assertEquals(5, centerController().stepSpatial(gridRects(), SpatialDirection.RIGHT))
    }

    @Test
    fun testStepSpatialUpdatesCurrentIndex() {
        val controller = centerController()
        assertEquals(1, controller.stepSpatial(gridRects(), SpatialDirection.UP))
        assertEquals(1, controller.currentIndex)
        assertEquals(4, controller.stepSpatial(gridRects(), SpatialDirection.DOWN))
        assertEquals(4, controller.currentIndex)
    }

    @Test
    fun testStepSpatialStaysPutAtEdges() {
        val topLeft = DpadWebViewController()
        topLeft.onPageLoaded(9)
        topLeft.jumpToLink(1)
        assertEquals(0, topLeft.stepSpatial(gridRects(), SpatialDirection.UP))
        assertEquals(0, topLeft.stepSpatial(gridRects(), SpatialDirection.LEFT))
        val bottomRight = DpadWebViewController()
        bottomRight.onPageLoaded(9)
        bottomRight.jumpToLink(9)
        assertEquals(8, bottomRight.stepSpatial(gridRects(), SpatialDirection.DOWN))
        assertEquals(8, bottomRight.stepSpatial(gridRects(), SpatialDirection.RIGHT))
    }

    @Test
    fun testStepSpatialPrefersAlignedOverNear() {
        // Aligned far above (score 40) beats near but far to the side (score 45).
        val controller = DpadWebViewController()
        controller.onPageLoaded(3)
        val rects =
            listOf(
                LinkRect(40, 40, 60, 60),
                LinkRect(40, 0, 60, 20),
                LinkRect(80, 35, 100, 55),
            )
        assertEquals(1, controller.stepSpatial(rects, SpatialDirection.UP))
    }

    @Test
    fun testStepSpatialTieBreakGoesToLowerIndex() {
        // Both candidates score 60; the lower DOM index wins.
        val controller = DpadWebViewController()
        controller.onPageLoaded(3)
        val rects =
            listOf(
                LinkRect(40, 40, 60, 60),
                LinkRect(20, 0, 40, 20),
                LinkRect(60, 0, 80, 20),
            )
        assertEquals(1, controller.stepSpatial(rects, SpatialDirection.UP))
    }

    @Test
    fun testSelectIndexUpdatesWithinRangeAndRejectsOutOfRange() {
        val controller = DpadWebViewController()
        controller.onPageLoaded(3)
        assertEquals(0, controller.currentIndex)
        org.junit.Assert.assertTrue(controller.selectIndex(2))
        assertEquals(2, controller.currentIndex)
        org.junit.Assert.assertFalse(controller.selectIndex(-1))
        org.junit.Assert.assertFalse(controller.selectIndex(3))
        assertEquals(2, controller.currentIndex)
    }

    @Test
    fun testStepSpatialGuardsReturnMinusOne() {
        val controller = DpadWebViewController()
        controller.onPageLoaded(3)
        assertEquals(-1, controller.stepSpatial(emptyList(), SpatialDirection.UP))
        assertEquals(-1, controller.stepSpatial(gridRects(), SpatialDirection.UP))
        assertEquals(0, controller.currentIndex)
        val fresh = DpadWebViewController()
        assertEquals(
            -1,
            fresh.stepSpatial(
                listOf(LinkRect(0, 0, 10, 10), LinkRect(20, 0, 30, 10)),
                SpatialDirection.DOWN,
            ),
        )
        assertEquals(-1, fresh.currentIndex)
    }

    @Test
    fun testOnDomReindexedPreservesValidIndexClampsShrinkAndDropsEmptyLinkJump() {
        val controller = DpadWebViewController()
        controller.onPageLoaded(5)
        controller.toggleMode()
        controller.jumpToLink(4) // index 3
        assertEquals(BrowserMode.LINK_JUMP, controller.mode)
        assertEquals(3, controller.currentIndex)

        // Growing element count preserves currentIndex
        assertEquals(3, controller.onDomReindexed(8))
        assertEquals(8, controller.linkCount)
        assertEquals(3, controller.currentIndex)
        assertEquals(BrowserMode.LINK_JUMP, controller.mode)

        // Shrinking element count clamps currentIndex to linkCount - 1
        assertEquals(1, controller.onDomReindexed(2))
        assertEquals(2, controller.linkCount)
        assertEquals(1, controller.currentIndex)
        assertEquals(BrowserMode.LINK_JUMP, controller.mode)

        // Zero elements drops LINK_JUMP back to SCROLL
        assertEquals(-1, controller.onDomReindexed(0))
        assertEquals(0, controller.linkCount)
        assertEquals(BrowserMode.SCROLL, controller.mode)

        // New elements appearing later initialize index to 0 while remaining in SCROLL
        assertEquals(0, controller.onDomReindexed(3))
        assertEquals(3, controller.linkCount)
        assertEquals(BrowserMode.SCROLL, controller.mode)
    }

    @Test
    fun testOnDomReindexedAdoptsPreservedIndexOnShiftAndClampsWhenDisappeared() {
        val controller = DpadWebViewController()
        controller.onPageLoaded(4)
        controller.toggleMode()
        controller.jumpToLink(2) // index 1
        assertEquals(1, controller.currentIndex)

        // Prepending 2 elements shifts the focused element from index 1 to index 3
        assertEquals(3, controller.onDomReindexed(count = 6, preservedIndex = 3))
        assertEquals(6, controller.linkCount)
        assertEquals(3, controller.currentIndex)
        assertEquals(BrowserMode.LINK_JUMP, controller.mode)

        // Removing earlier elements shifts the focused element from index 3 to index 0
        assertEquals(0, controller.onDomReindexed(count = 4, preservedIndex = 0))
        assertEquals(4, controller.linkCount)
        assertEquals(0, controller.currentIndex)

        // Focused element disappears (preservedIndex = -1) while list shrinks below currentIndex
        controller.jumpToLink(4) // index 3
        assertEquals(1, controller.onDomReindexed(count = 2, preservedIndex = -1))
        assertEquals(2, controller.linkCount)
        assertEquals(1, controller.currentIndex)

        // Out-of-range preservedIndex falls back to clamping currentIndex
        assertEquals(1, controller.onDomReindexed(count = 2, preservedIndex = 5))
        assertEquals(1, controller.currentIndex)

        // Zero elements drops LINK_JUMP even if a stale preservedIndex is supplied
        assertEquals(-1, controller.onDomReindexed(count = 0, preservedIndex = 0))
        assertEquals(BrowserMode.SCROLL, controller.mode)
        assertEquals(-1, controller.currentIndex)
    }
}
