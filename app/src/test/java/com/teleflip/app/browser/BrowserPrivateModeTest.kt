package com.teleflip.app.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserPrivateModeTest {
    @Test
    fun testNormalBrowsingRecordsHistoryAndUsesCache() {
        assertTrue(BrowserPrivateMode.shouldRecordHistory(privateMode = false, miniAppSession = false))
        assertTrue(BrowserPrivateMode.cacheEnabledFor(privateMode = false))
    }

    @Test
    fun testPrivateModeSkipsHistoryAndCache() {
        assertFalse(BrowserPrivateMode.shouldRecordHistory(privateMode = true, miniAppSession = false))
        assertFalse(BrowserPrivateMode.cacheEnabledFor(privateMode = true))
    }

    @Test
    fun testMiniAppSessionNeverRecordsHistory() {
        assertFalse(BrowserPrivateMode.shouldRecordHistory(privateMode = false, miniAppSession = true))
        assertFalse(BrowserPrivateMode.shouldRecordHistory(privateMode = true, miniAppSession = true))
    }
}
