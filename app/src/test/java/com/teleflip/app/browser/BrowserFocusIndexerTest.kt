package com.teleflip.app.browser

import android.content.Context
import android.content.pm.PackageInfo
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.storage.BrowserStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowWebView
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@Config(shadows = [RecordingShadowWebView::class])
class BrowserFocusIndexerTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        RecordingShadowWebView.reset()
        val pkg = PackageInfo().apply { packageName = "com.android.webview" }
        ShadowWebView.setCurrentWebViewPackage(pkg)
        BrowserStorage.setJavaScriptEnabled(context, true)
    }

    @Test
    fun testInteractiveSelectorIncludesAllRequiredAriaWidgetRoles() {
        val expectedRoles =
            listOf(
                """[role="button"]""",
                """[role="tab"]""",
                """[role="checkbox"]""",
                """[role="radio"]""",
                """[role="switch"]""",
                """[role="menuitem"]""",
                """[role="option"]""",
                """[role="link"]""",
                """[role="combobox"]""",
                """[role="slider"]""",
            )
        for (roleSelector in expectedRoles) {
            assertTrue(
                "INTERACTIVE_SELECTOR missing $roleSelector",
                BrowserFocusIndexer.INTERACTIVE_SELECTOR.contains(roleSelector),
            )
            assertTrue(
                "INSTALL_SCRIPT missing $roleSelector",
                BrowserFocusIndexer.INSTALL_SCRIPT.contains(roleSelector),
            )
        }
    }

    @Test
    fun testInstallScriptContainsDebouncedMutationObserverAndLifecycleHooks() {
        assertTrue(BrowserFocusIndexer.MUTATION_DEBOUNCE_MS >= 150)
        assertTrue(BrowserFocusIndexer.INSTALL_SCRIPT.contains("new MutationObserver"))
        assertTrue(BrowserFocusIndexer.INSTALL_SCRIPT.contains("startObserver: startObserver"))
        assertTrue(BrowserFocusIndexer.INSTALL_SCRIPT.contains("pauseObserver: pauseObserver"))
        assertTrue(BrowserFocusIndexer.INSTALL_SCRIPT.contains("resumeObserver: resumeObserver"))
        assertTrue(BrowserFocusIndexer.INSTALL_SCRIPT.contains(BrowserFocusIndexer.DOM_BRIDGE_NAME))
    }

    @Test
    fun testLinkStepperClickTriggersPostClickRefreshAndUpdatesController() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = getWebView(activity)
        webView.settings.javaScriptEnabled = true

        val dpadController = DpadWebViewController()
        dpadController.onPageLoaded(2)
        dpadController.toggleMode()
        assertEquals(BrowserMode.LINK_JUMP, dpadController.mode)

        var reindexedCount = -1
        val stepper =
            BrowserLinkStepper(
                controller = dpadController,
                webView = webView,
                announcePosition = {},
                formController = null,
                onReindexed = { reindexedCount = it },
                postClickRefreshDelayMs = 150L,
            )

        // Clicking opens a modal that inserts 5 interactive controls
        RecordingShadowWebView.nextCollectCount = 5
        RecordingShadowWebView.evaluatedScripts.clear()
        stepper.clickCurrentLink()

        // Immediate JS call is click(0)
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.click(0)"))

        // After delay, post-click collect runs and updates DpadWebViewController without toggling *
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
        assertEquals(5, dpadController.linkCount)
        assertEquals(5, reindexedCount)
        assertEquals(BrowserMode.LINK_JUMP, dpadController.mode)
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.collect()"))

        activityController.pause().stop().destroy()
    }

    @Test
    fun testActivityPauseAndResumeToggleDomMutationObserver() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        RecordingShadowWebView.evaluatedScripts.clear()

        activityController.pause()
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("pauseObserver") })

        RecordingShadowWebView.evaluatedScripts.clear()
        activityController.resume()
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("resumeObserver") })

        activityController.pause().stop().destroy()
    }

    private fun getWebView(activity: BrowserActivity): WebView {
        val container = activity.findViewById<FrameLayout>(R.id.browser_webview_container)
        return container.getChildAt(0) as WebView
    }
}
