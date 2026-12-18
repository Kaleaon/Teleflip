// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.fakes.RoboWebSettings
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowWebView

@RunWith(AndroidJUnit4::class)
@Config(shadows = [BrowserMemoryTrimTest.TrackingShadowWebView::class])
class BrowserMemoryTrimTest {
    @Implements(WebView::class)
    class TrackingShadowWebView : ShadowWebView() {
        var clearCacheCallCount: Int = 0
            private set
        var clearFormDataCallCount: Int = 0
            private set
        private val trackedSettings =
            object : RoboWebSettings() {
                private var preRaster = false

                override fun setOffscreenPreRaster(enabled: Boolean) {
                    preRaster = enabled
                }

                override fun getOffscreenPreRaster(): Boolean = preRaster
            }

        @Implementation
        override fun getSettings(): WebSettings = trackedSettings

        @Implementation
        override fun clearCache(includeDiskFiles: Boolean) {
            clearCacheCallCount++
            super.clearCache(includeDiskFiles)
        }

        @Implementation
        override fun clearFormData() {
            clearFormDataCallCount++
            super.clearFormData()
        }
    }

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        val pkg = PackageInfo().apply { packageName = "com.android.webview" }
        ShadowWebView.setCurrentWebViewPackage(pkg)
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        BrowserStorage.clearCache()
        BrowserProcessTerminator.isBrowserProcessProvider = { false }
    }

    @After
    fun tearDown() {
        BrowserProcessTerminator.resetForTest()
        BrowserStorage.clearCache()
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun testRunningLowTrimReleasesTier1BuffersAndKeepsFaviconAndSoftwareLayer() {
        BrowserStorage.setOffscreenPreRasterEnabled(context, true)
        BrowserStorage.setSoftwareRenderingEnabled(context, true)
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = activity.webView
        val shadow = Shadow.extract<TrackingShadowWebView>(webView)
        val chrome = requireNotNull(Shadows.shadowOf(webView).webChromeClient)
        val tvTitle = activity.findViewById<TextView>(R.id.tv_browser_title)

        // Seed Tier 1 and Tier 2 state: pending popup, page error, scaled favicon, pre-raster, software layer.
        val transport = webView.WebViewTransport()
        val popupMsg = Message.obtain(Handler(Looper.getMainLooper())).apply { obj = transport }
        assertTrue(chrome.onCreateWindow(webView, true, true, popupMsg))
        val pendingPopup = requireNotNull(transport.webView)
        chrome.onConsoleMessage(ConsoleMessage("Uncaught ReferenceError", "https://example.com/app.js", 12, ConsoleMessage.MessageLevel.ERROR))
        val platformIcon = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        chrome.onReceivedIcon(webView, platformIcon)
        val ownedFavicon = (tvTitle.compoundDrawablesRelative[0] as BitmapDrawable).bitmap
        assertNotSame(platformIcon, ownedFavicon)

        assertTrue(webView.settings.offscreenPreRaster)
        assertEquals(View.LAYER_TYPE_SOFTWARE, webView.layerType)
        val errorsBefore = mutableListOf<MenuOption>()
        activity.modeControllers.addMenuEntries(BrowserMenuGroup.PAGE_ERRORS, errorsBefore)
        assertEquals(1, errorsBefore.size)

        // Tier 1 trim: TRIM_MEMORY_RUNNING_LOW.
        activity.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)

        assertEquals(1, shadow.clearCacheCallCount)
        assertEquals(1, shadow.clearFormDataCallCount)
        assertTrue(Shadows.shadowOf(pendingPopup).wasDestroyCalled())
        val errorsAfter = mutableListOf<MenuOption>()
        activity.modeControllers.addMenuEntries(BrowserMenuGroup.PAGE_ERRORS, errorsAfter)
        assertTrue(errorsAfter.isEmpty())
        assertFalse(webView.settings.offscreenPreRaster)
        assertTrue(BrowserStorage.isOffscreenPreRasterEnabled(context))

        // Tier 2 state stays intact at TRIM_MEMORY_RUNNING_LOW.
        assertNotNull(tvTitle.compoundDrawablesRelative[0])
        assertFalse(ownedFavicon.isRecycled)
        assertFalse(platformIcon.isRecycled)
        assertEquals(View.LAYER_TYPE_SOFTWARE, webView.layerType)

        controller.pause().stop().destroy()
        assertTrue(ShadowDialog.getShownDialogs().none { it.isShowing })
    }

    @Test
    fun testRunningCriticalAndUiHiddenTrimAlsoReleaseFaviconAndSoftwareLayer() {
        assertTier2TrimReleasesFaviconAndSoftwareLayer(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        assertTier2TrimReleasesFaviconAndSoftwareLayer(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
    }

    @Test
    fun testOnResumeRestoresPersistedPreRasterAndSoftwareRenderingAfterTrim() {
        BrowserStorage.setOffscreenPreRasterEnabled(context, true)
        BrowserStorage.setSoftwareRenderingEnabled(context, true)
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = activity.webView

        assertTrue(webView.settings.offscreenPreRaster)
        assertEquals(View.LAYER_TYPE_SOFTWARE, webView.layerType)

        activity.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertFalse(webView.settings.offscreenPreRaster)
        assertEquals(View.LAYER_TYPE_NONE, webView.layerType)
        assertTrue(BrowserStorage.isOffscreenPreRasterEnabled(context))
        assertTrue(BrowserStorage.isSoftwareRenderingEnabled(context))

        controller.pause().resume()
        assertTrue(webView.settings.offscreenPreRaster)
        assertEquals(View.LAYER_TYPE_SOFTWARE, webView.layerType)

        controller.pause().stop().destroy()
        assertTrue(ShadowDialog.getShownDialogs().none { it.isShowing })
    }

    private fun assertTier2TrimReleasesFaviconAndSoftwareLayer(level: Int) {
        BrowserStorage.setOffscreenPreRasterEnabled(context, true)
        BrowserStorage.setSoftwareRenderingEnabled(context, true)
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = activity.webView
        val chrome = requireNotNull(Shadows.shadowOf(webView).webChromeClient)
        val tvTitle = activity.findViewById<TextView>(R.id.tv_browser_title)

        val platformIcon = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        chrome.onReceivedIcon(webView, platformIcon)
        val ownedFavicon = (tvTitle.compoundDrawablesRelative[0] as BitmapDrawable).bitmap
        assertNotSame(platformIcon, ownedFavicon)
        assertEquals(View.LAYER_TYPE_SOFTWARE, webView.layerType)

        activity.onTrimMemory(level)

        assertNull(tvTitle.compoundDrawablesRelative[0])
        assertTrue(ownedFavicon.isRecycled)
        assertFalse(platformIcon.isRecycled)
        assertEquals(View.LAYER_TYPE_NONE, webView.layerType)
        assertFalse(webView.settings.offscreenPreRaster)
        assertTrue(BrowserStorage.isSoftwareRenderingEnabled(context))
        assertTrue(BrowserStorage.isOffscreenPreRasterEnabled(context))

        controller.pause().stop().destroy()
        assertTrue(ShadowDialog.getShownDialogs().none { it.isShowing })
    }
}
