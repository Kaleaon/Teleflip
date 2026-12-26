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

        // In SCROLL mode, onPause pauses and onResume must NOT resume the DOM observer
        assertEquals(BrowserMode.SCROLL, activity.controller.mode)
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
        activityController.pause()
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("pauseObserver") })

        RecordingShadowWebView.evaluatedScripts.clear()
        activityController.resume()
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("resumeObserver") })

        activityController.pause().stop().destroy()
    }

    @Test
    fun testToggleLinkModeGatesObserverOnCollectAndPausesOnExit() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        focusWebViewContainer(activity)

        // Zero links: stays in SCROLL and does not start observer
        RecordingShadowWebView.nextCollectCount = 0
        RecordingShadowWebView.evaluatedScripts.clear()
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.SCROLL, activity.controller.mode)
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.collect()"))
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.startObserver()") })

        // Links present: enters LINK_JUMP and starts observer after collect()
        RecordingShadowWebView.nextCollectCount = 3
        RecordingShadowWebView.evaluatedScripts.clear()
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.LINK_JUMP, activity.controller.mode)
        val collectIdx = RecordingShadowWebView.evaluatedScripts.indexOf("window.__teleflip.collect()")
        val startIdx = RecordingShadowWebView.evaluatedScripts.indexOfFirst { it.contains("window.__teleflip.startObserver()") }
        assertTrue("Expected collect() before startObserver()", collectIdx >= 0 && startIdx > collectIdx)

        // Exiting LINK_JUMP invokes pauseObserver()
        RecordingShadowWebView.evaluatedScripts.clear()
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.SCROLL, activity.controller.mode)
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.pauseObserver()") })

        activityController.pause().stop().destroy()
    }

    @Test
    fun testOnPageFinishedStartsObserverOnlyWhenCollectFindsLinks() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = focusWebViewContainer(activity)

        // Enter LINK_JUMP first
        RecordingShadowWebView.nextCollectCount = 2
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.LINK_JUMP, activity.controller.mode)

        // Page finishes with 0 links: drops to SCROLL and does not start observer
        RecordingShadowWebView.nextCollectCount = 0
        RecordingShadowWebView.evaluatedScripts.clear()
        webView.webViewClient.onPageFinished(webView, "https://example.test/empty")
        assertEquals(BrowserMode.SCROLL, activity.controller.mode)
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.startObserver()") })

        // Re-enter LINK_JUMP and finish a page with 4 links: starts observer after collect()
        RecordingShadowWebView.nextCollectCount = 4
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        RecordingShadowWebView.evaluatedScripts.clear()
        webView.webViewClient.onPageFinished(webView, "https://example.test/links")
        assertEquals(BrowserMode.LINK_JUMP, activity.controller.mode)
        val collectIdx = RecordingShadowWebView.evaluatedScripts.indexOf("window.__teleflip.collect()")
        val startIdx = RecordingShadowWebView.evaluatedScripts.indexOfFirst { it.contains("window.__teleflip.startObserver()") }
        assertTrue("Expected collect() before startObserver()", collectIdx >= 0 && startIdx > collectIdx)

        activityController.pause().stop().destroy()
    }

    @Test
    fun testToggleReaderModePausesObserverBeforeMutatingDom() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        focusWebViewContainer(activity)

        RecordingShadowWebView.nextCollectCount = 3
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.LINK_JUMP, activity.controller.mode)

        RecordingShadowWebView.evaluatedScripts.clear()
        activity.toggleReaderMode()
        assertTrue(activity.readerMode)
        assertEquals(BrowserMode.SCROLL, activity.controller.mode)
        val pauseIdx = RecordingShadowWebView.evaluatedScripts.indexOfFirst { it.contains("pauseObserver") }
        val readerIdx = RecordingShadowWebView.evaluatedScripts.indexOfFirst { it.contains("document.body.innerHTML") }
        assertTrue("Expected pauseObserver() before READER_SCRIPT", pauseIdx >= 0 && readerIdx > pauseIdx)

        activityController.pause().stop().destroy()
    }

    @Test
    fun testFocusAddressBarPausesObserverAndFocusWebViewResumesOnlyInLinkJump() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        focusWebViewContainer(activity)

        // In SCROLL mode, DPAD_UP at top focuses address bar and pauses observer
        RecordingShadowWebView.evaluatedScripts.clear()
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(activity.addressBar.editText.hasFocus())
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("pauseObserver") })

        // Returning to WebView in SCROLL mode does NOT resume observer
        focusWebViewContainer(activity)
        RecordingShadowWebView.evaluatedScripts.clear()
        activity.focusWebView()
        assertFalse(activity.addressBar.editText.hasFocus())
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("resumeObserver") })

        // Enter LINK_JUMP mode, then focusWebView() resumes observer when address bar is unfocused
        RecordingShadowWebView.nextCollectCount = 3
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.LINK_JUMP, activity.controller.mode)

        RecordingShadowWebView.evaluatedScripts.clear()
        activity.focusWebView()
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("resumeObserver") })

        activityController.pause().stop().destroy()
    }

    @Test
    fun testApplyReactiveDomCountGuardsScrollModeAndPausesOnZeroLinks() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = focusWebViewContainer(activity)

        // In SCROLL mode, applyReactiveDomCount returns early without mutating controller or highlighting
        var softkeysUpdated = 0
        RecordingShadowWebView.evaluatedScripts.clear()
        applyReactiveDomCount(
            activity = activity,
            controller = activity.controller,
            webView = webView,
            observerIgnored = false,
            count = 5,
            onSoftkeysChanged = { softkeysUpdated++ },
        )
        assertEquals(BrowserMode.SCROLL, activity.controller.mode)
        assertEquals(0, activity.controller.linkCount)
        assertEquals(0, softkeysUpdated)
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("highlight") })

        // In LINK_JUMP mode, a zero-link update drops to SCROLL and pauses the observer
        RecordingShadowWebView.nextCollectCount = 3
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.LINK_JUMP, activity.controller.mode)

        RecordingShadowWebView.evaluatedScripts.clear()
        applyReactiveDomCount(
            activity = activity,
            controller = activity.controller,
            webView = webView,
            observerIgnored = false,
            count = 0,
            onSoftkeysChanged = { softkeysUpdated++ },
        )
        assertEquals(BrowserMode.SCROLL, activity.controller.mode)
        assertEquals(1, softkeysUpdated)
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("pauseObserver") })
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.highlight(-1, false)"))

        activityController.pause().stop().destroy()
    }

    @Test
    fun testLightModeTogglePausesObserverFromLinkJump() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        focusWebViewContainer(activity)

        RecordingShadowWebView.nextCollectCount = 3
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.LINK_JUMP, activity.controller.mode)

        // Press 7 (in SCROLL mode) triggers lightModeController.toggle() -> onModeReset -> pauseObserver
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.SCROLL, activity.controller.mode)
        RecordingShadowWebView.evaluatedScripts.clear()
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_7)))
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("pauseObserver") })

        activityController.pause().stop().destroy()
    }

    @Test
    fun testShouldObserveBrowserDomRequiresAllSixConditions() {
        assertTrue(
            shouldObserveBrowserDom(
                javaScriptEnabled = true,
                lightModeOn = false,
                readerModeOn = false,
                mode = BrowserMode.LINK_JUMP,
                activityResumed = true,
                addressBarHasFocus = false,
            ),
        )
        assertFalse(shouldObserveBrowserDom(false, false, false, BrowserMode.LINK_JUMP, true, false))
        assertFalse(shouldObserveBrowserDom(true, true, false, BrowserMode.LINK_JUMP, true, false))
        assertFalse(shouldObserveBrowserDom(true, false, true, BrowserMode.LINK_JUMP, true, false))
        assertFalse(shouldObserveBrowserDom(true, false, false, BrowserMode.SCROLL, true, false))
        assertFalse(shouldObserveBrowserDom(true, false, false, BrowserMode.NATIVE_FOCUS, true, false))
        assertFalse(shouldObserveBrowserDom(true, false, false, BrowserMode.LINK_JUMP, false, false))
        assertFalse(shouldObserveBrowserDom(true, false, false, BrowserMode.LINK_JUMP, true, true))
    }

    @Test
    fun testLinkStepperAnnouncesModeEntrySteppingAndPostClickToggleStateChange() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = getWebView(activity)
        webView.settings.javaScriptEnabled = true

        val dpadController = DpadWebViewController()
        dpadController.onPageLoaded(3)
        dpadController.toggleMode()

        val announcements = mutableListOf<String>()
        val announcer = BrowserLinkAnnouncer(activity) { announcements.add(it) }
        val stepper =
            BrowserLinkStepper(
                controller = dpadController,
                webView = webView,
                announcePosition = {},
                formController = null,
                postClickRefreshDelayMs = 100L,
                announcer = announcer,
            )

        // Mode entry emits one uninterrupted announcement combining "Link mode" and control metadata
        RecordingShadowWebView.nextHighlightMetadataJson =
            """{"index":0,"name":"Dark mode","role":"switch","states":["unchecked"]}"""
        stepper.highlightInitialLink()
        assertEquals(listOf("Link mode, Dark mode, switch, off, 1 of 3"), announcements)

        // Spatial step announces target control metadata
        RecordingShadowWebView.nextStepSpatialResult =
            """{"index":1,"name":"Accept terms","role":"checkbox","states":["unchecked"]}"""
        stepper.stepSpatialLink(SpatialDirection.DOWN)
        assertEquals("Accept terms, checkbox, not checked, 2 of 3", announcements.last())

        // Number key jump announces control metadata
        RecordingShadowWebView.nextHighlightMetadataJson =
            """{"index":2,"name":"More details","role":"button","states":["collapsed"]}"""
        stepper.jumpToLink(3)
        assertEquals("More details, button, collapsed, 3 of 3", announcements.last())

        // Clicking disclosure re-describes after refreshAfterClick and announces updated state
        RecordingShadowWebView.nextCollectCount = 3
        RecordingShadowWebView.nextPreservedIndex = 2
        RecordingShadowWebView.nextDescribeJson =
            """{"index":2,"name":"More details","role":"button","states":["expanded"]}"""
        stepper.clickCurrentLink()
        ShadowLooper.idleMainLooper(150, TimeUnit.MILLISECONDS)

        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.describe(2)") })
        assertEquals("More details, expanded", announcements.last())

        activityController.pause().stop().destroy()
    }

    @Test
    fun testApplyReactiveDomCountSkipsHighlightWhenPreservedIndexUnchanged() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = focusWebViewContainer(activity)

        RecordingShadowWebView.nextCollectCount = 3
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.LINK_JUMP, activity.controller.mode)

        // Preserved index in range keeps existing highlight without calling highlight()
        RecordingShadowWebView.evaluatedScripts.clear()
        applyReactiveDomCount(
            activity = activity,
            controller = activity.controller,
            webView = webView,
            observerIgnored = false,
            count = 5,
            preservedIndex = 2,
            onSoftkeysChanged = {},
        )
        assertEquals(2, activity.controller.currentIndex)
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("highlight") })

        // Lost preserved element (-1) still highlights clamped/fallback index
        RecordingShadowWebView.evaluatedScripts.clear()
        applyReactiveDomCount(
            activity = activity,
            controller = activity.controller,
            webView = webView,
            observerIgnored = false,
            count = 4,
            preservedIndex = -1,
            onSoftkeysChanged = {},
        )
        assertEquals(2, activity.controller.currentIndex)
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.highlight(2, false)"))

        activityController.pause().stop().destroy()
    }

    @Test
    fun testLinkStepperCancelsPreviousRefreshAndSkipsDuplicateReindexAfterObserverUpdate() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = getWebView(activity)
        webView.settings.javaScriptEnabled = true

        val dpadController = DpadWebViewController().apply { onPageLoaded(3) }
        dpadController.toggleMode()

        val announcements = mutableListOf<String>()
        val announcer = BrowserLinkAnnouncer(activity) { announcements.add(it) }
        var reindexedCalls = 0
        val stepper =
            BrowserLinkStepper(
                controller = dpadController,
                webView = webView,
                announcePosition = {},
                formController = null,
                onReindexed = { reindexedCalls++ },
                postClickRefreshDelayMs = 150L,
                announcer = announcer,
            )

        RecordingShadowWebView.nextHighlightMetadataJson =
            """{"index":0,"name":"Details","role":"button","states":["collapsed"]}"""
        stepper.highlightInitialLink()

        // Rapid double click cancels the first pending refresh runnable so only one reindex runs
        RecordingShadowWebView.nextCollectCount = 3
        RecordingShadowWebView.nextPreservedIndex = 0
        RecordingShadowWebView.evaluatedScripts.clear()
        stepper.clickCurrentLink()
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        stepper.clickCurrentLink()
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
        val reindexCountAfterDoubleClick =
            RecordingShadowWebView.evaluatedScripts.count { it.contains("window.__teleflip.reindex()") }
        assertEquals(1, reindexCountAfterDoubleClick)
        assertEquals(1, reindexedCalls)

        // When observer already reported a fresh reindex after click, skip duplicate reindex() but still describe()
        RecordingShadowWebView.evaluatedScripts.clear()
        RecordingShadowWebView.nextDescribeJson =
            """{"index":0,"name":"Details","role":"button","states":["expanded"]}"""
        stepper.clickCurrentLink()
        dpadController.onDomReindexed(count = 4, preservedIndex = 0)
        stepper.onObserverReindexed(count = 4, preservedIndex = 0)
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)

        assertFalse(
            "Expected duplicate reindex() to be skipped after observer update",
            RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.reindex()") },
        )
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.describe(0)") })
        assertEquals("Details, expanded", announcements.last())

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
