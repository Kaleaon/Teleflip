package com.teleflip.app.browser

import android.content.Context
import android.content.pm.PackageInfo
import android.view.KeyEvent
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.storage.BrowserStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun testInteractiveSelectorIncludesAllRequiredAriaWidgetRolesAndRequiresHrefOnAnchors() {
        assertTrue(
            "INTERACTIVE_SELECTOR should require a[href]",
            BrowserFocusIndexer.INTERACTIVE_SELECTOR.startsWith("a[href],"),
        )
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
        assertTrue(BrowserFocusIndexer.INSTALL_SCRIPT.contains("reindex: reindex"))
        assertTrue(BrowserFocusIndexer.INSTALL_SCRIPT.contains("startObserver: startObserver"))
        assertTrue(BrowserFocusIndexer.INSTALL_SCRIPT.contains("pauseObserver: pauseObserver"))
        assertTrue(BrowserFocusIndexer.INSTALL_SCRIPT.contains("resumeObserver: resumeObserver"))
        assertTrue(BrowserFocusIndexer.INSTALL_SCRIPT.contains(BrowserFocusIndexer.DOM_BRIDGE_NAME))
        assertTrue(
            BrowserFocusIndexer.INSTALL_SCRIPT.contains(
                "attributeFilter: ['hidden', 'disabled', 'aria-disabled', 'aria-hidden', 'role', 'tabindex', 'href']",
            ),
        )
        assertFalse(BrowserFocusIndexer.INSTALL_SCRIPT.contains("'class'"))
    }

    @Test
    fun testLinkStepperClickTriggersPostClickReindexWithoutScrollingAndUpdatesController() {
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

        // Clicking opens a modal that prepends 3 interactive controls, shifting focused index 0 -> 3
        RecordingShadowWebView.nextCollectCount = 5
        RecordingShadowWebView.nextPreservedIndex = 3
        RecordingShadowWebView.evaluatedScripts.clear()
        stepper.clickCurrentLink()

        // Immediate JS call is click(0)
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.click(0)"))

        // After delay, post-click reindex runs, preserves focus index, and highlights without scrolling
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
        assertEquals(5, dpadController.linkCount)
        assertEquals(3, dpadController.currentIndex)
        assertEquals(5, reindexedCount)
        assertEquals(BrowserMode.LINK_JUMP, dpadController.mode)
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.reindex()") })
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.highlight(3, false)"))

        activityController.pause().stop().destroy()
    }

    @Test
    fun testDomObserverLifecycleScopedToLinkJumpMode() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        focusWebViewContainer(activity)

        // In SCROLL mode, onResume() must NOT resume the DOM observer
        RecordingShadowWebView.evaluatedScripts.clear()
        activityController.pause()
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.pauseObserver()") })

        RecordingShadowWebView.evaluatedScripts.clear()
        activityController.resume()
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.resumeObserver()") })

        // Toggling * with 0 links keeps SCROLL mode and does NOT start the DOM observer
        RecordingShadowWebView.nextCollectCount = 0
        RecordingShadowWebView.evaluatedScripts.clear()
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR))
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.startObserver()") })

        // Toggling * with links enters LINK_JUMP and starts the DOM observer
        RecordingShadowWebView.nextCollectCount = 3
        RecordingShadowWebView.evaluatedScripts.clear()
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR))
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.startObserver()") })

        // While in LINK_JUMP, onPause pauses and onResume resumes the DOM observer
        RecordingShadowWebView.evaluatedScripts.clear()
        activityController.pause()
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.pauseObserver()") })

        RecordingShadowWebView.evaluatedScripts.clear()
        activityController.resume()
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.resumeObserver()") })

        // Toggling * again exits LINK_JUMP back to SCROLL and pauses the DOM observer
        RecordingShadowWebView.evaluatedScripts.clear()
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR))
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.pauseObserver()") })

        // Subsequent onResume() in SCROLL mode must NOT resume the DOM observer
        RecordingShadowWebView.evaluatedScripts.clear()
        activityController.pause()
        RecordingShadowWebView.evaluatedScripts.clear()
        activityController.resume()
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.resumeObserver()") })

        activityController.pause().stop().destroy()
    }

    @Test
    fun testZeroLinkReactiveReindexAndReaderModePauseObserver() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        focusWebViewContainer(activity)

        // Enter LINK_JUMP with 2 links
        RecordingShadowWebView.nextCollectCount = 2
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR))

        // Simulate reactive DOM mutation reporting 0 links via the bridge
        val bridgeField = BrowserActivity::class.java.getDeclaredField("domObserverBridge")
        bridgeField.isAccessible = true
        val bridge = bridgeField.get(activity) as BrowserDomObserverBridge
        val jsBridgeField = BrowserDomObserverBridge::class.java.getDeclaredField("jsBridge")
        jsBridgeField.isAccessible = true
        val jsBridge = jsBridgeField.get(bridge)!!
        val onDomChanged = jsBridge.javaClass.getMethod("onDomChanged", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)

        RecordingShadowWebView.evaluatedScripts.clear()
        onDomChanged.invoke(jsBridge, 0, -1)
        ShadowLooper.idleMainLooper()

        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("pauseObserver") })
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.highlight(-1, false)"))

        // Enter reader mode (key 5 in SCROLL mode) -> observer must pause and stay paused on resume
        RecordingShadowWebView.evaluatedScripts.clear()
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5))
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("pauseObserver") })

        RecordingShadowWebView.evaluatedScripts.clear()
        activityController.resume()
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("resumeObserver") })

        activityController.pause().stop().destroy()
    }

    private fun focusWebViewContainer(activity: BrowserActivity): WebView {
        val container = activity.findViewById<FrameLayout>(R.id.browser_webview_container)
        container.isFocusable = true
        container.isFocusableInTouchMode = true
        container.requestFocus()
        return container.getChildAt(0) as WebView
    }

    private fun getWebView(activity: BrowserActivity): WebView {
        val container = activity.findViewById<FrameLayout>(R.id.browser_webview_container)
        return container.getChildAt(0) as WebView
    }
}
