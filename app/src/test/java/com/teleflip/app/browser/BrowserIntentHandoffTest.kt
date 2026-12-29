// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.Context
import android.content.pm.PackageInfo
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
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
}
