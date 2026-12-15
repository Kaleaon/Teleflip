package com.teleflip.app.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserImagesModeTest {
    @Test
    fun testImagesOnLoadsAutomaticallyAndDoesNotBlock() {
        assertTrue(BrowserImagesMode.loadsImagesAutomaticallyFor(enabled = true))
        assertFalse(BrowserImagesMode.blockNetworkImageFor(enabled = true))
    }

    @Test
    fun testImagesOffStopsAutomaticAndBlocksNetwork() {
        assertFalse(BrowserImagesMode.loadsImagesAutomaticallyFor(enabled = false))
        assertTrue(BrowserImagesMode.blockNetworkImageFor(enabled = false))
    }
}
