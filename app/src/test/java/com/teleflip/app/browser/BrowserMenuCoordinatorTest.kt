package com.teleflip.app.browser

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.webkit.ConsoleMessage
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowWebView

@Implements(WebView::class)
class NavigableShadowWebView : ShadowWebView() {
    @Implementation
    override fun canGoBack(): Boolean = canGoBackOverride ?: super.canGoBack()

    @Implementation
    override fun canGoForward(): Boolean = canGoForwardOverride ?: super.canGoForward()

    companion object {
        var canGoBackOverride: Boolean? = null
        var canGoForwardOverride: Boolean? = null

        fun reset() {
            canGoBackOverride = null
            canGoForwardOverride = null
        }
    }
}

@RunWith(AndroidJUnit4::class)
@Config(shadows = [NavigableShadowWebView::class])
class BrowserMenuCoordinatorTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        ShadowDialog.reset()
        NavigableShadowWebView.reset()
        val pkg = PackageInfo().apply { packageName = "com.android.webview" }
        ShadowWebView.setCurrentWebViewPackage(pkg)
    }

    @Test
    fun testRootMenuPlacesCoreActionsOnPageOneAndFitsWithinTwoPages() {
        val intent =
            Intent(context, BrowserActivity::class.java).apply {
                putExtra(BrowserActivity.EXTRA_URL, "https://example.test/article")
            }
        val controller = Robolectric.buildActivity(BrowserActivity::class.java, intent).setup()
        val activity = controller.get()
        val webView = getWebView(activity)

        // Activate Back, Forward, and Stop loading simultaneously (worst-case page 1 count).
        NavigableShadowWebView.canGoBackOverride = true
        NavigableShadowWebView.canGoForwardOverride = true
        webView.webViewClient.onPageStarted(webView, "https://example.test/article", null)

        val menu = openRootMenu(activity)
        val options = extractMenuOptions(menu)

        assertEquals(19, options.size)

        // Page 1 (indices 0..8): core navigation, external handoff, and daily actions in exact order.
        val titles = options.map { it.title }
        assertTrue(titles[0].contains("Stop loading"))
        assertTrue(titles[1].contains("Back"))
        assertTrue(titles[2].contains("Forward"))
        assertTrue(titles[3].contains("Reload"))
        assertTrue(titles[4].contains("Open in other app"))
        assertTrue(titles[5].contains("Bookmarks"))
        assertTrue(titles[6].contains("History"))
        assertTrue(titles[7].contains("Add bookmark") || titles[7].contains("Remove bookmark"))
        assertTrue(titles[8].contains("Close"))

        // Open in other app, Bookmarks, History, and Close all stay on page 1 (indices < 9).
        assertTrue(titles.indexOfFirst { it.contains("Open in other app") } in 0..8)
        assertTrue(titles.indexOfFirst { it.contains("Bookmarks") } in 0..8)
        assertTrue(titles.indexOfFirst { it.contains("History") } in 0..8)
        assertTrue(titles.indexOfFirst { it.contains("Close") } in 0..8)

        // Secondary tools and five category submenus follow in order.
        assertTrue(titles[9].contains("Edit address"))
        assertTrue(titles[10].contains("Find in page"))
        assertTrue(titles[11].contains("Reader mode"))
        assertTrue(titles[12].contains("Toggle link mode"))
        assertTrue(titles[13].contains("Light mode"))
        assertTrue(titles[14].contains("Page & share"))
        assertTrue(titles[15].contains("Display & zoom"))
        assertTrue(titles[16].contains("Privacy & data"))
        assertTrue(titles[17].contains("Fonts & layout"))
        assertTrue(titles[18].contains("Scrollbars"))

        menu.dismiss()
        controller.pause().stop().destroy()
    }

    @Test
    fun testCategorySubmenusContainAllExpectedItemsAndFitWithinTwoPages() {
        val intent =
            Intent(context, BrowserActivity::class.java).apply {
                putExtra(BrowserActivity.EXTRA_URL, "https://example.test/page")
            }
        val controller = Robolectric.buildActivity(BrowserActivity::class.java, intent).setup()
        val activity = controller.get()
        val webView = getWebView(activity)

        // Without console errors: Page & share has 9 items (Open in other app promoted to root Page 1).
        val pageShareNoErrors = openSubmenuFromRoot(activity, "Page & share")
        val pageShareNoErrorOptions = extractMenuOptions(pageShareNoErrors)
        assertEquals(9, pageShareNoErrorOptions.size)
        assertFalse(pageShareNoErrorOptions.any { it.title.contains("Open in other app") })
        pageShareNoErrors.dismiss()

        // Record a JS error: Page & share now includes Page errors (10 items).
        webView.webChromeClient?.onConsoleMessage(
            ConsoleMessage("Boom", "https://example.test/app.js", 12, ConsoleMessage.MessageLevel.ERROR),
        )
        val pageShareWithErrors = openSubmenuFromRoot(activity, "Page & share")
        val pageShareOptions = extractMenuOptions(pageShareWithErrors)
        assertEquals(10, pageShareOptions.size)
        assertTrue(pageShareOptions.any { it.title.contains("Page errors") })
        pageShareWithErrors.dismiss()

        val displayMenu = openSubmenuFromRoot(activity, "Display & zoom")
        val displayOptions = extractMenuOptions(displayMenu)
        assertEquals(9, displayOptions.size)
        assertTrue(displayOptions[0].title.contains("Zoom in"))
        assertTrue(displayOptions[1].title.contains("Zoom out"))
        assertTrue(displayOptions[2].title.contains("Reset zoom"))
        displayMenu.dismiss()

        val privacyMenu = openSubmenuFromRoot(activity, "Privacy & data")
        val privacyOptions = extractMenuOptions(privacyMenu)
        assertEquals(14, privacyOptions.size)
        assertTrue(privacyOptions[0].title.contains("Search:"))
        privacyMenu.dismiss()

        val fontsMenu = openSubmenuFromRoot(activity, "Fonts & layout")
        val fontsOptions = extractMenuOptions(fontsMenu)
        assertEquals(14, fontsOptions.size)
        fontsMenu.dismiss()

        val scrollbarsMenu = openSubmenuFromRoot(activity, "Scrollbars")
        val scrollbarsOptions = extractMenuOptions(scrollbarsMenu)
        assertEquals(8, scrollbarsOptions.size)
        scrollbarsMenu.dismiss()

        // Every submenu fits within 2 pages (<= 14 items).
        val allSizes =
            listOf(
                pageShareOptions.size,
                displayOptions.size,
                privacyOptions.size,
                fontsOptions.size,
                scrollbarsOptions.size,
            )
        assertTrue(allSizes.all { it <= 14 })
        // 10 (Page & share) + 9 (Display & zoom) + 14 (Privacy & data) + 14 (Fonts & layout) + 8 (Scrollbars) = 55
        // = 51 mode-controller entries (with page errors, excluding root stop loading & open external) + 3 zoom + 1 search engine.
        assertEquals(55, allSizes.sum())

        controller.pause().stop().destroy()
    }

    @Test
    fun testSubmenuRskAndBackReopenRootBrowserMenu() {
        val intent =
            Intent(context, BrowserActivity::class.java).apply {
                putExtra(BrowserActivity.EXTRA_URL, "https://example.test/page")
            }
        val controller = Robolectric.buildActivity(BrowserActivity::class.java, intent).setup()
        val activity = controller.get()

        val submenus = listOf("Page & share", "Display & zoom", "Privacy & data", "Fonts & layout", "Scrollbars")
        for (submenuLabel in submenus) {
            // RSK returns to root browser menu.
            val submenuForRsk = openSubmenuFromRoot(activity, submenuLabel)
            submenuForRsk.findViewById<TextView>(R.id.tv_softkey_right)?.performClick()
            ShadowLooper.idleMainLooper()
            assertFalse("Submenu $submenuLabel should dismiss on RSK", submenuForRsk.isShowing)
            val reopenedByRsk = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
            assertNotNull("Root menu should reopen on RSK from $submenuLabel", reopenedByRsk)
            assertEquals(context.getString(R.string.browser_menu_title), extractMenuTitle(reopenedByRsk!!))
            assertTrue(reopenedByRsk.isShowing)
            reopenedByRsk.dismiss()

            // Back returns to root browser menu.
            val submenuForBack = openSubmenuFromRoot(activity, submenuLabel)
            submenuForBack.onBackPressedDispatcher.onBackPressed()
            ShadowLooper.idleMainLooper()
            assertFalse("Submenu $submenuLabel should dismiss on Back", submenuForBack.isShowing)
            val reopenedByBack = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
            assertNotNull("Root menu should reopen on Back from $submenuLabel", reopenedByBack)
            assertEquals(context.getString(R.string.browser_menu_title), extractMenuTitle(reopenedByBack!!))
            assertTrue(reopenedByBack.isShowing)
            reopenedByBack.dismiss()
        }

        controller.pause().stop().destroy()
    }

    @Test
    fun testMiniAppMenuOmitsLightModeAndModeSubmenusWhileKeepingZoomStopAndErrors() {
        val intent =
            Intent(context, BrowserActivity::class.java).apply {
                putExtra(BrowserActivity.EXTRA_URL, "https://miniapp.example/")
                putExtra(BrowserActivity.EXTRA_MINI_APP, true)
            }
        val controller = Robolectric.buildActivity(BrowserActivity::class.java, intent).setup()
        val activity = controller.get()
        val webView = getWebView(activity)

        webView.webViewClient.onPageStarted(webView, "https://miniapp.example/", null)
        webView.webChromeClient?.onConsoleMessage(
            ConsoleMessage("MiniApp error", "https://miniapp.example/app.js", 5, ConsoleMessage.MessageLevel.ERROR),
        )

        val menu = openRootMenu(activity)
        val titles = extractMenuOptions(menu).map { it.title }

        assertTrue("Mini App menu must fit within 2 pages (<= 18 items), got ${titles.size}", titles.size <= 18)
        assertFalse(titles.any { it.contains("Light mode") })
        assertFalse(titles.any { it.contains("Edit address") })
        assertFalse(titles.any { it.contains("Page & share") })
        assertFalse(titles.any { it.contains("Display & zoom") })
        assertFalse(titles.any { it.contains("Privacy & data") })
        assertFalse(titles.any { it.contains("Fonts & layout") })
        assertFalse(titles.any { it.contains("Scrollbars") })

        assertTrue(titles.any { it.contains("Stop loading") })
        assertTrue(titles.any { it.contains("Reload") })
        assertTrue(titles.indexOfFirst { it.contains("Open in other app") } in 0..8)
        assertTrue(titles.any { it.contains("Bookmarks") })
        assertTrue(titles.any { it.contains("History") })
        assertTrue(titles.any { it.contains("Close") })
        assertTrue(titles.any { it.contains("Zoom in") })
        assertTrue(titles.any { it.contains("Zoom out") })
        assertTrue(titles.any { it.contains("Reset zoom") })
        assertTrue(titles.any { it.contains("Page errors") })

        menu.dismiss()
        controller.pause().stop().destroy()
    }

    private fun openRootMenu(activity: BrowserActivity): OptionsMenuDialog {
        activity.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Expected root OptionsMenuDialog to open", dialog)
        return dialog!!
    }

    private fun openSubmenuFromRoot(
        activity: BrowserActivity,
        submenuLabel: String,
    ): OptionsMenuDialog {
        val root = openRootMenu(activity)
        val option = extractMenuOptions(root).firstOrNull { it.title.contains(submenuLabel) }
        assertNotNull("Expected submenu option '$submenuLabel' in root menu", option)
        root.dismiss()
        option!!.action()
        ShadowLooper.idleMainLooper()
        val submenu = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Expected submenu dialog '$submenuLabel' to open", submenu)
        assertEquals(submenuLabel, extractMenuTitle(submenu!!))
        return submenu
    }

    private fun getWebView(activity: BrowserActivity): WebView {
        val container = activity.findViewById<FrameLayout>(R.id.browser_webview_container)
        return container.getChildAt(0) as WebView
    }

    @Suppress("UNCHECKED_CAST")
    private fun extractMenuOptions(menu: OptionsMenuDialog): List<MenuOption> {
        val field = OptionsMenuDialog::class.java.getDeclaredField("options").apply { isAccessible = true }
        return field.get(menu) as List<MenuOption>
    }

    private fun extractMenuTitle(menu: OptionsMenuDialog): String {
        val field = OptionsMenuDialog::class.java.getDeclaredField("title").apply { isAccessible = true }
        return field.get(menu) as String
    }
}
