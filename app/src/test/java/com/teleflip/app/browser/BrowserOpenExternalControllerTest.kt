// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Build
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.MenuOption
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowWebView

@RunWith(AndroidJUnit4::class)
class BrowserOpenExternalControllerTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        val pkg = PackageInfo().apply { packageName = "com.android.webview" }
        ShadowWebView.setCurrentWebViewPackage(pkg)
        BrowserStorage.clearCache()
        context.getSharedPreferences("teleflip_browser_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        BrowserStorage.clearCache()
        context.getSharedPreferences("teleflip_browser_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        BrowserProcessTerminator.resetForTest()
    }

    @Test
    fun testOpenCurrentPageLaunchesDefaultViewIntentWithoutForcingChooser() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val webView = mock(WebView::class.java)
        `when`(webView.url).thenReturn("https://example.com/article")
        val announcements = mutableListOf<String>()

        val controller = BrowserOpenExternalController(webView, activity, announcements::add)
        controller.openCurrentPage()

        val started = shadowOf(activity).nextStartedActivity
        assertNotNull("Expected ACTION_VIEW intent to launch", started)
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals(Uri.parse("https://example.com/article"), started.data)
        assertTrue(started.categories.contains(Intent.CATEGORY_BROWSABLE))
        assertTrue("No error announcement expected", announcements.isEmpty())
    }

    @Test
    fun testOpenCurrentPageHonorsForceChooserWhenRequested() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val webView = mock(WebView::class.java)
        `when`(webView.url).thenReturn("https://example.com/article")
        val announcements = mutableListOf<String>()

        val controller = BrowserOpenExternalController(webView, activity, announcements::add)
        controller.openCurrentPage(forceChooser = true)

        val started = shadowOf(activity).nextStartedActivity
        assertNotNull("Expected chooser intent to launch", started)
        assertEquals(Intent.ACTION_CHOOSER, started.action)
        assertEquals("Open example.com in", started.getStringExtra(Intent.EXTRA_TITLE))
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.R])
    fun testOpenCurrentPageUsesRequireNonBrowserFlagWhenNativeAppsFirstActiveOnApi30Plus() {
        val launchIntent =
            Intent().apply {
                putExtra(BrowserActivity.EXTRA_LINK_ROUTING_MODE, LinkRoutingMode.NATIVE_APPS_FIRST.id)
            }
        val activity = Robolectric.buildActivity(Activity::class.java, launchIntent).create().get()
        val webView = mock(WebView::class.java)
        `when`(webView.url).thenReturn("https://youtube.com/watch?v=123")
        val announcements = mutableListOf<String>()

        val controller = BrowserOpenExternalController(webView, activity, announcements::add)
        controller.openCurrentPage()

        val started = shadowOf(activity).nextStartedActivity
        assertNotNull("Expected native app intent to launch", started)
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals(Uri.parse("https://youtube.com/watch?v=123"), started.data)
        assertTrue(
            "Expected FLAG_ACTIVITY_REQUIRE_NON_BROWSER flag",
            (started.flags and Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER) != 0,
        )
        assertTrue(announcements.isEmpty())
    }

    @Test
    fun testAddMenuEntryOmitsNonWebPagesAndIncludesValidHttpPages() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val webView = mock(WebView::class.java)
        val controller = BrowserOpenExternalController(webView, activity, {})

        `when`(webView.url).thenReturn("about:blank")
        val blankOptions = mutableListOf<MenuOption>()
        controller.addMenuEntry(blankOptions)
        assertTrue(blankOptions.isEmpty())

        `when`(webView.url).thenReturn("javascript:alert(1)")
        val jsOptions = mutableListOf<MenuOption>()
        controller.addMenuEntry(jsOptions)
        assertTrue(jsOptions.isEmpty())

        `when`(webView.url).thenReturn("https://miniapp.example/game")
        val validOptions = mutableListOf<MenuOption>()
        controller.addMenuEntry(validOptions)
        assertEquals(1, validOptions.size)
        assertTrue(validOptions[0].title.contains("Open in other app"))
    }

    @Test
    fun testOpenCurrentPageAnnouncesClearErrorWhenNoAppCanHandleOrUrlNotWeb() {
        val throwingContext =
            object : ContextWrapper(context) {
                override fun startActivity(intent: Intent?) {
                    throw ActivityNotFoundException("No handler")
                }
            }
        val webView = mock(WebView::class.java)
        val announcements = mutableListOf<String>()
        val controller = BrowserOpenExternalController(webView, throwingContext, announcements::add)

        `when`(webView.url).thenReturn("file:///sdcard/secret.html")
        controller.openCurrentPage()
        assertEquals(listOf("This page cannot be opened in another app"), announcements)

        announcements.clear()
        `when`(webView.url).thenReturn("https://example.com/page")
        controller.openCurrentPage()
        assertEquals(listOf("No other app can open this page"), announcements)
        assertFalse(ExternalLinkLauncher.openInExternalApp(throwingContext, "javascript:alert(1)", LinkRoutingMode.EXTERNAL_BROWSER))
        assertNull(BrowserOpenExternal.openableUrl("intent://foo"))
    }
}
