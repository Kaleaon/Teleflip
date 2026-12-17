// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.charset.StandardCharsets

class AppProcessTest {
    @Test
    fun testIsBrowserProcessName() {
        assertTrue(AppProcess.isBrowserProcessName("com.teleflip.app:browser"))
        assertTrue(AppProcess.isBrowserProcessName("com.teleflip.app.debug:browser"))
        assertFalse(AppProcess.isBrowserProcessName("com.teleflip.app"))
        assertFalse(AppProcess.isBrowserProcessName("com.teleflip.app:browser2"))
        assertFalse(AppProcess.isBrowserProcessName("com.teleflip.app:other"))
        assertFalse(AppProcess.isBrowserProcessName(""))
        assertFalse(AppProcess.isBrowserProcessName(null))
    }

    @Test
    fun testParseCmdlineProcessName() {
        val raw = "com.teleflip.app:browser\u0000--extra\u0000".toByteArray(StandardCharsets.UTF_8)
        assertEquals("com.teleflip.app:browser", AppProcess.parseCmdlineProcessName(raw))
        assertEquals(
            "com.teleflip.app",
            AppProcess.parseCmdlineProcessName("com.teleflip.app".toByteArray(StandardCharsets.UTF_8)),
        )
        assertNull(AppProcess.parseCmdlineProcessName(ByteArray(0)))
        assertNull(AppProcess.parseCmdlineProcessName("\u0000\u0000".toByteArray(StandardCharsets.UTF_8)))
    }

    @Test
    fun testResolveProcessNameApi28UsesApi28Provider() {
        var cmdlineCalled = false
        val name =
            AppProcess.resolveProcessName(
                sdkInt = 28,
                api28Provider = { "com.teleflip.app:browser" },
                cmdlineReader = {
                    cmdlineCalled = true
                    "com.teleflip.app".toByteArray(StandardCharsets.UTF_8)
                },
            )
        assertEquals("com.teleflip.app:browser", name)
        assertFalse("API 28+ should not read /proc/self/cmdline when Application.getProcessName() succeeds", cmdlineCalled)
        assertTrue(
            AppProcess.isBrowserProcess(
                sdkInt = 28,
                api28Provider = { "com.teleflip.app:browser" },
                cmdlineReader = { null },
            ),
        )
    }

    @Test
    fun testResolveProcessNameApi26And27FallsBackToCmdlineWithoutCallingApi28() {
        var api28Called = false
        val cmdline = "com.teleflip.app:browser\u0000".toByteArray(StandardCharsets.UTF_8)
        for (sdk in listOf(26, 27)) {
            val isBrowser =
                AppProcess.isBrowserProcess(
                    sdkInt = sdk,
                    api28Provider = {
                        api28Called = true
                        "com.teleflip.app"
                    },
                    cmdlineReader = { cmdline },
                )
            assertTrue("API $sdk should detect :browser from /proc/self/cmdline", isBrowser)
            assertFalse("API $sdk must never call Application.getProcessName()", api28Called)
        }
    }

    @Test
    fun testConfigureBrowserProcessWebViewSetsSuffixOnApi28PlusOnly() {
        var appliedSuffix: String? = null
        TeleFlipApp.configureBrowserProcessWebView(sdkInt = 27) { appliedSuffix = it }
        assertNull("API 27 must not call WebView.setDataDirectorySuffix", appliedSuffix)

        TeleFlipApp.configureBrowserProcessWebView(sdkInt = 28) { appliedSuffix = it }
        assertEquals(AppProcess.BROWSER_WEBVIEW_DATA_SUFFIX, appliedSuffix)
    }

    @Test
    fun testConfigureBrowserProcessWebViewSwallowsErrors() {
        TeleFlipApp.configureBrowserProcessWebView(sdkInt = 30) {
            throw IllegalStateException("WebView already initialized")
        }
    }

    @Test
    fun testManifestDeclaresBrowserProcess() {
        val manifest =
            listOf(
                File("app/src/main/AndroidManifest.xml"),
                File("../app/src/main/AndroidManifest.xml"),
            ).first { it.exists() }.readText()
        val activityIdx = manifest.indexOf("android:name=\".browser.BrowserActivity\"")
        assertTrue("Manifest must declare .browser.BrowserActivity", activityIdx >= 0)
        val snippet = manifest.substring(activityIdx, (activityIdx + 250).coerceAtMost(manifest.length))
        assertTrue("BrowserActivity must declare android:process=\":browser\"", snippet.contains("android:process=\":browser\""))
    }

    @Test
    fun testTeleFlipAppBrowserProcessWarmsBrowserStorageAsync() {
        val appSource =
            listOf(
                File("app/src/main/java/com/teleflip/app/TeleFlipApp.kt"),
                File("../app/src/main/java/com/teleflip/app/TeleFlipApp.kt"),
            ).first { it.exists() }.readText()
        val branchIdx = appSource.indexOf("if (browserProcess)")
        assertTrue("TeleFlipApp must branch on browserProcess", branchIdx >= 0)
        val returnIdx = appSource.indexOf("return", branchIdx)
        assertTrue("browserProcess branch must return early", returnIdx > branchIdx)
        val branchBody = appSource.substring(branchIdx, returnIdx)
        assertTrue(
            "browserProcess startup must warm BrowserStorage asynchronously",
            branchBody.contains("BrowserStorage.warmCacheAsync(this)"),
        )
    }
}
