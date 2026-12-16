package com.teleflip.app.browser

import android.content.Context
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.storage.BrowserStorage
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class BrowserAdBlockControllerTest {
    private lateinit var context: Context
    private lateinit var webView: WebView

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        BrowserStorage.clearCache()
        context.getSharedPreferences("teleflip_browser_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        BrowserStorage.clearCache()
        webView = WebView(context)
    }

    @Test
    fun testMainFrameUpdatesPageHostAndNeverBlocks() {
        val controller = BrowserAdBlockController(webView, context, announce = {})
        assertNull(controller.adBlockResponse(host = "doubleclick.net", isForMainFrame = true))
        // Same-site subresource on doubleclick.net must be allowed.
        assertNull(controller.adBlockResponse(host = "stats.doubleclick.net", isForMainFrame = false))
        // Navigating to example.com makes doubleclick.net third-party and blocked.
        assertNull(controller.adBlockResponse(host = "example.com", isForMainFrame = true))
        assertNotNull(controller.adBlockResponse(host = "stats.doubleclick.net", isForMainFrame = false))
    }

    @Test
    fun testOnPageUrlChangedRefreshesHostForInlineLoads() {
        val controller = BrowserAdBlockController(webView, context, announce = {})
        controller.onPageUrlChanged("https://doubleclick.net/home")
        assertNull(controller.adBlockResponse(host = "stats.doubleclick.net", isForMainFrame = false))
        controller.onPageUrlChanged("about:blank")
        assertNotNull(controller.adBlockResponse(host = "stats.doubleclick.net", isForMainFrame = false))
    }

    @Test
    fun testNullOrEmptyHostReturnsNull() {
        val controller = BrowserAdBlockController(webView, context, announce = {})
        assertNull(controller.adBlockResponse(host = null, isForMainFrame = false))
        assertNull(controller.adBlockResponse(host = "", isForMainFrame = false))
    }

    @Test
    fun testMiniAppSessionDisablesAdBlock() {
        val controller = BrowserAdBlockController(webView, context, announce = {}, allowAdBlock = false)
        assertNull(controller.adBlockResponse(host = "doubleclick.net", isForMainFrame = false))
    }
}
