// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.webkit.WebResourceRequest
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.ui.BrowserImageMcpLaunchers
import com.teleflip.app.ui.FontSizeApplier
import com.teleflip.app.ui.FontSizePolicy
import com.teleflip.app.ui.NightModePolicy
import com.teleflip.app.ui.ThemeApplier
import com.teleflip.app.ui.ThemePalettes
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowWebView
import java.io.File

@RunWith(AndroidJUnit4::class)
class BrowserIntentHandoffTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        val pkg = PackageInfo().apply { packageName = "com.android.webview" }
        ShadowWebView.setCurrentWebViewPackage(pkg)
        BrowserStorage.clearCache()
        context.getSharedPreferences("teleflip_browser_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(ThemeApplier.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        BrowserStorage.clearCache()
        context.getSharedPreferences("teleflip_browser_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        context.getSharedPreferences(ThemeApplier.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        BrowserProcessTerminator.resetForTest()
    }

    @Test
    fun testBuildBrowserIntentAttachesThemeFontSizeAndSdSelectionWithoutDownloadDirExtra() {
        ThemeApplier.storePalette(context, ThemePalettes.LCARS_TNG.id)
        FontSizeApplier.storeOption(context, FontSizePolicy.LARGE.id)
        BrowserStorage.setLinkRoutingMode(context, LinkRoutingMode.NATIVE_APPS_FIRST)
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("pref_storage_location", "sd_card")
            .commit()

        val intent = BrowserImageMcpLaunchers.buildBrowserIntent(context, url = "https://example.com", miniApp = true)

        assertEquals("https://example.com", intent.getStringExtra(BrowserActivity.EXTRA_URL))
        assertTrue(intent.getBooleanExtra(BrowserActivity.EXTRA_MINI_APP, false))
        assertEquals(ThemePalettes.LCARS_TNG.id, intent.getStringExtra(BrowserActivity.EXTRA_THEME_PALETTE_ID))
        assertEquals(FontSizePolicy.LARGE.id, intent.getStringExtra(BrowserActivity.EXTRA_FONT_SIZE_OPTION_ID))
        assertTrue(intent.getBooleanExtra(BrowserActivity.EXTRA_SD_DOWNLOADS_SELECTED, false))
        assertEquals(LinkRoutingMode.NATIVE_APPS_FIRST.id, intent.getStringExtra(BrowserActivity.EXTRA_LINK_ROUTING_MODE))
        assertFalse(intent.hasExtra("com.teleflip.app.browser.EXTRA_DOWNLOAD_DIR_PATH"))
    }

    @Test
    fun testBrowserActivityUsesIntentExtrasOverStaleSharedPreferences() {
        // Simulate stale prefs in the :browser process (Normal font size, Dark theme, In-app browser).
        ThemeApplier.storePalette(context, ThemePalettes.TELEFLIP_DARK.id)
        FontSizeApplier.storeOption(context, FontSizePolicy.NORMAL.id)
        BrowserStorage.setLinkRoutingMode(context, LinkRoutingMode.IN_APP_BROWSER)

        val customDownloadDir = File(context.cacheDir, "handoff_downloads").apply { mkdirs() }
        val intent =
            BrowserImageMcpLaunchers.buildBrowserIntent(context, url = "https://example.com").apply {
                putExtra(BrowserActivity.EXTRA_THEME_PALETTE_ID, ThemePalettes.TELEFLIP_LIGHT.id)
                putExtra(BrowserActivity.EXTRA_FONT_SIZE_OPTION_ID, FontSizePolicy.EXTRA_LARGE.id)
                putExtra(BrowserActivity.EXTRA_LINK_ROUTING_MODE, LinkRoutingMode.NATIVE_APPS_FIRST.id)
                putExtra("com.teleflip.app.browser.EXTRA_DOWNLOAD_DIR_PATH", customDownloadDir.absolutePath)
            }

        val controller = Robolectric.buildActivity(BrowserActivity::class.java, intent).setup()
        val activity = controller.get()

        assertEquals(
            FontSizePolicy.EXTRA_LARGE.scale,
            activity.resources.configuration.fontScale,
            0.001f,
        )
        assertEquals(LinkRoutingMode.NATIVE_APPS_FIRST, activity.resolveLinkRoutingMode())
        assertEquals(StorageManager.getDownloadDirectory(context).absolutePath, activity.resolveDownloadDirectory().absolutePath)
        assertTrue(activity.resolveDownloadDirectory().absolutePath != customDownloadDir.absolutePath)

        controller.pause().stop().destroy()
        customDownloadDir.deleteRecursively()
    }

    @Test
    fun testBuildBrowserIntentUsesEffectivePaletteWhenNightModeForcesDark() {
        ThemeApplier.storePalette(context, ThemePalettes.TELEFLIP_LIGHT.id)
        ThemeApplier.storeNightMode(context, NightModePolicy.ON.id)

        val intent = BrowserImageMcpLaunchers.buildBrowserIntent(context, url = "https://example.com")

        assertEquals(ThemePalettes.TELEFLIP_DARK.id, intent.getStringExtra(BrowserActivity.EXTRA_THEME_PALETTE_ID))
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.TIRAMISU])
    fun testNativeHandoffApi30PlusSetsBrowsableAndRequireNonBrowserFlag() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val url = "https://www.youtube.com/watch?v=dQw4w9WgXcQ"

        val launched = NativeAppHandoffCoordinator.tryOpenInNativeApp(activity, url)

        assertTrue(launched)
        val started = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(started)
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals(Uri.parse(url), started.data)
        assertTrue(started.hasCategory(Intent.CATEGORY_BROWSABLE))
        assertTrue(started.flags and Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER != 0)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.TIRAMISU])
    fun testNativeHandoffApi30PlusReturnsFalseOnActivityNotFound() {
        val throwingContext =
            object : ContextWrapper(context) {
                override fun startActivity(intent: Intent) {
                    throw ActivityNotFoundException("No non-browser app")
                }
            }

        val launched = NativeAppHandoffCoordinator.tryOpenInNativeApp(throwingContext, "https://example.com/news")

        assertFalse(launched)
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.O_MR1])
    fun testNativeHandoffApi26To29FiltersGenericBrowsersAndLaunchesNativeApp() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val shadowPm = Shadows.shadowOf(activity.packageManager)
        val url = "https://www.youtube.com/watch?v=abc"

        registerHandler(shadowPm, "com.android.chrome", "com.google.android.apps.chrome.IntentDispatcher", host = null)
        registerHandler(shadowPm, activity.packageName, "com.teleflip.app.MainActivity", host = "www.youtube.com")
        registerHandler(shadowPm, "com.google.android.youtube", "com.google.android.youtube.UrlActivity", host = "www.youtube.com")

        val launched = NativeAppHandoffCoordinator.tryOpenInNativeApp(activity, url)

        assertTrue(launched)
        val started = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(started)
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals(Uri.parse(url), started.data)
        assertTrue(started.hasCategory(Intent.CATEGORY_BROWSABLE))
        assertEquals(
            ComponentName("com.google.android.youtube", "com.google.android.youtube.UrlActivity"),
            started.component,
        )
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.O_MR1])
    fun testNativeHandoffApi26To29ReturnsFalseWhenOnlyGenericBrowsersMatch() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val shadowPm = Shadows.shadowOf(activity.packageManager)

        registerHandler(shadowPm, "com.android.chrome", "com.google.android.apps.chrome.IntentDispatcher", host = null)
        registerHandler(shadowPm, "com.android.browser", "com.android.browser.BrowserActivity", host = null)

        val launched = NativeAppHandoffCoordinator.tryOpenInNativeApp(activity, "https://news.example.com/article")

        assertFalse(launched)
        assertNull(Shadows.shadowOf(activity).nextStartedActivity)
    }

    @Test
    fun testOpenExternallyAttachesBrowsableCategoryAndHandlesMissingHandler() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        openExternally(activity, "https://example.com/fallback")

        val started = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(started)
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertTrue(started.hasCategory(Intent.CATEGORY_BROWSABLE))
        assertEquals(Uri.parse("https://example.com/fallback"), started.data)

        val throwingContext =
            object : ContextWrapper(context) {
                override fun startActivity(intent: Intent) {
                    throw ActivityNotFoundException("No handler")
                }
            }
        assertFalse(NativeAppHandoffCoordinator.openExternally(throwingContext, "https://example.com/missing"))
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.O_MR1])
    fun testBrowserActivityShouldOverrideUrlLoadingHandsOffOrFallsBackAndBlocksDangerousSchemes() {
        val shadowPm = Shadows.shadowOf(context.packageManager)
        registerHandler(shadowPm, "com.android.chrome", "com.google.android.apps.chrome.IntentDispatcher", host = null)
        registerHandler(shadowPm, "com.reddit.frontpage", "com.reddit.frontpage.MainActivity", host = "www.reddit.com")

        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = activity.webView
        val client = Shadows.shadowOf(webView).webViewClient
        assertNotNull(client)

        // 1. Native app installed -> hands off to Reddit, does not load in WebView.
        val redditUrl = "https://www.reddit.com/r/android"
        assertTrue(client.shouldOverrideUrlLoading(webView, mockRequest(redditUrl)))
        val redditIntent = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(redditIntent)
        assertTrue(redditIntent.hasCategory(Intent.CATEGORY_BROWSABLE))
        assertEquals("com.reddit.frontpage", redditIntent.component?.packageName)

        // 2. Ordinary page with only generic browser -> falls back to WebView.
        val articleUrl = "https://news.example.com/story"
        assertTrue(client.shouldOverrideUrlLoading(webView, mockRequest(articleUrl)))
        assertNull(Shadows.shadowOf(activity).nextStartedActivity)
        assertEquals(articleUrl, Shadows.shadowOf(webView).lastLoadedUrl)

        // 3. External scheme (tel:) -> ACTION_VIEW with CATEGORY_BROWSABLE.
        assertTrue(client.shouldOverrideUrlLoading(webView, mockRequest("tel:+13095550100")))
        val telIntent = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(telIntent)
        assertEquals(Intent.ACTION_VIEW, telIntent.action)
        assertTrue(telIntent.hasCategory(Intent.CATEGORY_BROWSABLE))

        // 4. A browsable intent: URI hands off to its app (zxing scanner),
        // matching BrowserUrlPolicy OPEN_INTENT_URI and the handler's
        // allowed data schemes; it is not a blocked scheme.
        assertTrue(client.shouldOverrideUrlLoading(webView, mockRequest("intent://scan/#Intent;scheme=zxing;end")))
        val zxingIntent = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(zxingIntent)
        assertTrue(zxingIntent.hasCategory(Intent.CATEGORY_BROWSABLE))
        assertEquals("zxing", zxingIntent.data?.scheme)
        assertEquals("scan", zxingIntent.data?.host)

        // 5. Dangerous schemes stay blocked.
        for (blocked in listOf("file:///etc/hosts", "javascript:alert(1)", "data:text/html,hi")) {
            assertTrue(client.shouldOverrideUrlLoading(webView, mockRequest(blocked)))
            assertNull(Shadows.shadowOf(activity).nextStartedActivity)
        }

        controller.pause().stop().destroy()
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.O_MR1])
    fun testBrowserNewWindowControllerHandsOffNativeAppAndFallsBackToWebView() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val shadowPm = Shadows.shadowOf(activity.packageManager)
        registerHandler(shadowPm, "com.android.chrome", "com.google.android.apps.chrome.IntentDispatcher", host = null)
        registerHandler(shadowPm, "com.google.android.youtube", "com.google.android.youtube.UrlActivity", host = "www.youtube.com")

        val mainWebView = WebView(activity)
        val announcements = mutableListOf<String>()
        val controller = BrowserNewWindowController(mainWebView, activity, announcements::add)

        // Target=_blank to YouTube -> hands off to YouTube native app.
        val ytTransport = mainWebView.WebViewTransport()
        val ytMsg = Message.obtain(Handler(Looper.getMainLooper())).apply { obj = ytTransport }
        assertTrue(controller.onCreateWindow(ytMsg))
        val ytCapture = requireNotNull(ytTransport.webView)
        Shadows.shadowOf(ytCapture).webViewClient.shouldOverrideUrlLoading(ytCapture, mockRequest("https://www.youtube.com/watch?v=xyz"))

        val ytIntent = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(ytIntent)
        assertTrue(ytIntent.hasCategory(Intent.CATEGORY_BROWSABLE))
        assertEquals("com.google.android.youtube", ytIntent.component?.packageName)
        assertNull(Shadows.shadowOf(mainWebView).lastLoadedUrl)

        // Target=_blank to ordinary web page -> falls back to loading in mainWebView.
        val webTransport = mainWebView.WebViewTransport()
        val webMsg = Message.obtain(Handler(Looper.getMainLooper())).apply { obj = webTransport }
        assertTrue(controller.onCreateWindow(webMsg))
        val webCapture = requireNotNull(webTransport.webView)
        val pageUrl = "https://example.org/docs"
        Shadows.shadowOf(webCapture).webViewClient.shouldOverrideUrlLoading(webCapture, mockRequest(pageUrl))

        assertNull(Shadows.shadowOf(activity).nextStartedActivity)
        assertEquals(pageUrl, Shadows.shadowOf(mainWebView).lastLoadedUrl)
        assertTrue(announcements.isNotEmpty())
        controller.destroy()
    }

    @Test
    fun testMiniAppOpenLinkAttachesBrowsableCategoryAndBlocksUnsafeSchemes() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val webView = WebView(activity)
        val bridge =
            MiniAppBridgeController(
                activity = activity,
                webView = webView,
                miniAppSession = true,
                onSoftkeysChanged = {},
                urlProvider = { "https://miniapp.example/" },
            )

        assertTrue(bridge.handlePostEventOnUiThread("web_app_open_link", """{"url":"https://www.youtube.com/watch?v=abc"}"""))
        val started = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(started)
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertTrue(started.hasCategory(Intent.CATEGORY_BROWSABLE))
        assertEquals(Uri.parse("https://www.youtube.com/watch?v=abc"), started.data)

        // Unsafe scheme is blocked without launching any activity.
        assertFalse(bridge.handlePostEventOnUiThread("web_app_open_link", """{"url":"javascript:alert(1)"}"""))
        assertNull(Shadows.shadowOf(activity).nextStartedActivity)
    }

    private fun mockRequest(url: String): WebResourceRequest =
        mock(WebResourceRequest::class.java).apply {
            `when`(this.url).thenReturn(Uri.parse(url))
            `when`(isForMainFrame).thenReturn(true)
        }

    private fun registerHandler(
        shadowPm: org.robolectric.shadows.ShadowPackageManager,
        packageName: String,
        activityName: String,
        host: String?,
    ) {
        val component = ComponentName(packageName, activityName)
        val activityInfo =
            ActivityInfo().apply {
                this.packageName = packageName
                this.name = activityName
                this.exported = true
            }
        val filter =
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addCategory(Intent.CATEGORY_BROWSABLE)
                addDataScheme("http")
                addDataScheme("https")
                if (host != null) {
                    addDataAuthority(host, null)
                }
            }
        shadowPm.addOrUpdateActivity(activityInfo)
        shadowPm.addIntentFilterForActivity(component, filter)
    }
}
