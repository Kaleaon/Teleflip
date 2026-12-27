package com.teleflip.app.browser

import android.content.Intent
import android.content.pm.PackageInfo
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.webkit.ValueCallback
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.storage.BrowserStorage
import com.teleflip.app.ui.KeypadTextDialog
import com.teleflip.app.ui.LabeledInputView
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
import org.robolectric.shadows.ShadowToast
import org.robolectric.shadows.ShadowWebView

@Implements(WebView::class)
class RecordingShadowWebView : ShadowWebView() {
    @Implementation
    override fun evaluateJavascript(
        script: String,
        callback: ValueCallback<String>?,
    ) {
        super.evaluateJavascript(script, callback)
        evaluatedScripts.add(script)
        if (callback == null) return
        if (deferCallbacks) {
            pendingCallbacks.add(script to callback)
            return
        }
        deliverScriptCallback(script, callback)
    }

    @Implementation
    override fun reload() {
        reloadCount++
        super.reload()
    }

    @Implementation
    fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        nextInputType?.let { outAttrs.inputType = it }
        return nextInputConnection
    }

    companion object {
        val evaluatedScripts = mutableListOf<String>()
        val pendingCallbacks = mutableListOf<Pair<String, ValueCallback<String>>>()
        var deferCallbacks = false
        var nextCollectCount = 0
        var nextPreservedIndex = -1
        var nextInspectJson: String? = null
        var nextStepSpatialResult: String? = null
        var nextHighlightMetadataJson: String? = null
        var nextDescribeJson: String? = null
        var reloadCount = 0
        var nextInputConnection: InputConnection? = null
        var nextInputType: Int? = null

        fun reset() {
            evaluatedScripts.clear()
            pendingCallbacks.clear()
            deferCallbacks = false
            nextCollectCount = 0
            nextPreservedIndex = -1
            nextInspectJson = null
            nextStepSpatialResult = null
            nextHighlightMetadataJson = null
            nextDescribeJson = null
            reloadCount = 0
            nextInputConnection = null
            nextInputType = null
        }

        fun deliverScriptCallback(
            script: String,
            callback: ValueCallback<String>,
        ) {
            when {
                script == "window.__teleflip.collect()" -> callback.onReceiveValue(nextCollectCount.toString())
                script.contains("window.__teleflip.reindex()") ->
                    callback.onReceiveValue("""{"count":$nextCollectCount,"preservedIndex":$nextPreservedIndex}""")
                script.contains("window.__teleflip.inspect(") -> callback.onReceiveValue(nextInspectJson)
                script.contains("window.__teleflip.stepSpatial(") -> callback.onReceiveValue(nextStepSpatialResult)
                script.startsWith("window.__teleflip.highlight(") -> callback.onReceiveValue(nextHighlightMetadataJson)
                script.contains("window.__teleflip.describe(") -> callback.onReceiveValue(nextDescribeJson)
            }
        }
    }
}

@RunWith(AndroidJUnit4::class)
@Config(shadows = [RecordingShadowWebView::class])
class BrowserActivityLightModeTest {
    @Before
    fun setUp() {
        ShadowDialog.reset()
        ShadowToast.reset()
        RecordingShadowWebView.reset()
        val pkg = PackageInfo().apply { packageName = "com.android.webview" }
        ShadowWebView.setCurrentWebViewPackage(pkg)
        BrowserStorage.setJavaScriptEnabled(ApplicationProvider.getApplicationContext(), false)
    }

    @Test
    fun testStarTogglesNativeFocusAndSoftkeyLabelInLightMode() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = focusWebViewContainer(activity)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        assertFalse(webView.settings.javaScriptEnabled)
        assertEquals("", tvCenter.text.toString())

        // Press * -> enters NATIVE_FOCUS mode and shows "Open" on Center softkey
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals("Open", tvCenter.text.toString())

        // Page finish in light mode keeps NATIVE_FOCUS active and "Open" on Center softkey
        webView.webViewClient.onPageFinished(webView, "https://example.test/next")
        assertEquals("Open", tvCenter.text.toString())

        // Press * again -> returns to SCROLL mode and clears Center softkey
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals("", tvCenter.text.toString())

        controller.destroy()
    }

    @Test
    fun testDpadPassesThroughInNativeFocusModeInsteadOfScrolling() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = focusWebViewContainer(activity)

        // In SCROLL mode, DPAD_DOWN is consumed and scrolls the WebView
        val scrollBefore = webView.scrollY
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(webView.scrollY > scrollBefore)

        // Enter NATIVE_FOCUS mode via *
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        val scrollInNativeFocus = webView.scrollY

        // D-pad directional keys are not consumed for scrolling in NATIVE_FOCUS mode
        assertFalse(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertFalse(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertFalse(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        assertFalse(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertEquals(scrollInNativeFocus, webView.scrollY)

        controller.destroy()
    }

    @Test
    fun testOpenSoftkeyHandlesCenterKeyAndTouchTapWithoutRecursion() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        focusWebViewContainer(activity)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        // Enter NATIVE_FOCUS mode
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals("Open", tvCenter.text.toString())

        // Physical Center key is consumed by SoftkeyManager without recursing
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))

        // Touch tap on "Open" softkey invokes the same Center handler
        assertTrue(tvCenter.performClick())

        controller.destroy()
    }

    @Test
    fun testActivateLinkDispatchesCenterKeyDownAndUpToWebView() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val dispatched = mutableListOf<Pair<Int, Int>>()
        val recordingWebView =
            object : WebView(context) {
                override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                    dispatched.add(event.action to event.keyCode)
                    return true
                }
            }
        val lightModeController = BrowserLightModeController(recordingWebView, context, {})

        var jsClicks = 0
        lightModeController.activateLink(BrowserMode.NATIVE_FOCUS) { jsClicks++ }
        assertEquals(
            listOf(
                KeyEvent.ACTION_DOWN to KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.ACTION_UP to KeyEvent.KEYCODE_DPAD_CENTER,
            ),
            dispatched,
        )
        assertEquals(0, jsClicks)

        // LINK_JUMP mode delegates to the JS link clicker without dispatching DPAD_CENTER
        dispatched.clear()
        lightModeController.activateLink(BrowserMode.LINK_JUMP) { jsClicks++ }
        assertTrue(dispatched.isEmpty())
        assertEquals(1, jsClicks)
    }

    @Test
    fun testTogglingLightModeOffResetsNativeFocusToScroll() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = focusWebViewContainer(activity)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        // Enter NATIVE_FOCUS mode in light mode
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals("Open", tvCenter.text.toString())

        // Press 7 -> leaves light mode, re-enables JS, and resets NATIVE_FOCUS back to SCROLL
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_7)))
        assertTrue(webView.settings.javaScriptEnabled)
        assertEquals("", tvCenter.text.toString())

        // DPAD_DOWN is consumed for scrolling again in SCROLL mode
        val scrollBefore = webView.scrollY
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(webView.scrollY > scrollBefore)

        controller.destroy()
    }

    @Test
    fun testNativeTextInputReleasesKeypadKeysInNativeFocusAndResumesOnClear() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = focusWebViewContainer(activity) as BrowserWebView
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        // Enter NATIVE_FOCUS mode in light mode
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.NATIVE_FOCUS, activity.controller.mode)
        assertEquals("Open", tvCenter.text.toString())

        // Focus an HTML text control via onCreateInputConnection
        RecordingShadowWebView.nextInputConnection = BaseInputConnection(webView, false)
        RecordingShadowWebView.nextInputType = InputType.TYPE_CLASS_TEXT
        assertNotNull(webView.onCreateInputConnection(EditorInfo()))
        assertTrue(webView.isNativeTextInputActive)

        // Keys 1-9, 0, and # pass through to WebView without triggering shortcuts
        val scrollBefore = webView.scrollY
        val zoomBefore = webView.settings.textZoom
        val keypadKeys =
            listOf(
                KeyEvent.KEYCODE_1,
                KeyEvent.KEYCODE_2,
                KeyEvent.KEYCODE_3,
                KeyEvent.KEYCODE_4,
                KeyEvent.KEYCODE_5,
                KeyEvent.KEYCODE_6,
                KeyEvent.KEYCODE_7,
                KeyEvent.KEYCODE_8,
                KeyEvent.KEYCODE_9,
                KeyEvent.KEYCODE_0,
                KeyEvent.KEYCODE_POUND,
            )
        for (keyCode in keypadKeys) {
            assertFalse("Expected DOWN $keyCode to pass through", activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode)))
            assertFalse("Expected UP $keyCode to pass through", activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode)))
        }
        assertEquals(BrowserMode.NATIVE_FOCUS, activity.controller.mode)
        assertEquals("Open", tvCenter.text.toString())
        assertFalse(webView.settings.javaScriptEnabled)
        assertEquals(scrollBefore, webView.scrollY)
        assertEquals(zoomBefore, webView.settings.textZoom)

        // KEYCODE_STAR types into the HTML field while editing (not captured);
        // Back blurs the input, then KEYCODE_STAR exits NATIVE_FOCUS mode
        assertFalse(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.NATIVE_FOCUS, activity.controller.mode)
        assertTrue(webView.isNativeTextInputActive)
        activity.onBackPressedDispatcher.onBackPressed()
        assertFalse(webView.isNativeTextInputActive)
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.SCROLL, activity.controller.mode)
        assertEquals("", tvCenter.text.toString())
        assertFalse(webView.isNativeTextInputActive)

        // Re-enter NATIVE_FOCUS and native text input; TYPE_NULL clears native text input
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        webView.onCreateInputConnection(EditorInfo())
        assertTrue(webView.isNativeTextInputActive)
        RecordingShadowWebView.nextInputType = InputType.TYPE_NULL
        webView.onCreateInputConnection(EditorInfo())
        assertFalse(webView.isNativeTextInputActive)
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.SCROLL, activity.controller.mode)
        assertEquals("", tvCenter.text.toString())

        // Re-enter NATIVE_FOCUS and native text input, then clear via null InputConnection
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        RecordingShadowWebView.nextInputConnection = BaseInputConnection(webView, false)
        RecordingShadowWebView.nextInputType = InputType.TYPE_CLASS_TEXT
        webView.onCreateInputConnection(EditorInfo())
        assertTrue(webView.isNativeTextInputActive)

        RecordingShadowWebView.nextInputConnection = null
        webView.onCreateInputConnection(EditorInfo())
        assertFalse(webView.isNativeTextInputActive)

        // Key 7 shortcut resumes and toggles light mode off
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_7)))
        assertTrue(webView.settings.javaScriptEnabled)

        controller.destroy()
    }

    @Test
    fun testNativeTextInputResetsOnPageFinishLoadPageAndMenuToggle() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = focusWebViewContainer(activity) as BrowserWebView
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        // Enter NATIVE_FOCUS and activate text input
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        RecordingShadowWebView.nextInputConnection = BaseInputConnection(webView, false)
        RecordingShadowWebView.nextInputType = InputType.TYPE_CLASS_TEXT
        webView.onCreateInputConnection(EditorInfo())
        assertTrue(webView.isNativeTextInputActive)

        // onPageFinished clears native text input so shortcuts resume
        webView.webViewClient.onPageFinished(webView, "https://example.test/submitted")
        assertFalse(webView.isNativeTextInputActive)
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.SCROLL, activity.controller.mode)

        // Re-enter NATIVE_FOCUS and text input, then loadPage clears native text input
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        webView.onCreateInputConnection(EditorInfo())
        assertTrue(webView.isNativeTextInputActive)
        activity.loadPage("https://example.test/next")
        assertFalse(webView.isNativeTextInputActive)
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1)))

        // Re-activate text input in NATIVE_FOCUS, then exit via Menu -> Toggle link mode
        webView.onCreateInputConnection(EditorInfo())
        assertTrue(webView.isNativeTextInputActive)
        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)
        tvLeft.performClick()
        ShadowLooper.idleMainLooper()
        val menu = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(menu)
        val optionsField = OptionsMenuDialog::class.java.getDeclaredField("options").apply { isAccessible = true }

        @Suppress("UNCHECKED_CAST")
        val menuOptions = optionsField.get(menu) as List<MenuOption>
        val toggleOption = menuOptions.first { it.title.contains("Toggle link mode") }
        toggleOption.action()
        menu!!.dismiss()

        assertEquals(BrowserMode.SCROLL, activity.controller.mode)
        assertEquals("", tvCenter.text.toString())
        assertFalse(webView.isNativeTextInputActive)
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.NATIVE_FOCUS, activity.controller.mode)

        controller.destroy()
    }

    @Test
    fun testNativeTextInputDoesNotReleaseShortcutsOutsideNativeFocus() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = focusWebViewContainer(activity) as BrowserWebView

        assertEquals(BrowserMode.SCROLL, activity.controller.mode)
        RecordingShadowWebView.nextInputConnection = BaseInputConnection(webView, false)
        RecordingShadowWebView.nextInputType = InputType.TYPE_CLASS_TEXT
        webView.onCreateInputConnection(EditorInfo())
        assertTrue(webView.isNativeTextInputActive)

        // In SCROLL mode number keys remain browser-owned, but * still types
        // into the active HTML field; once input clears, * toggles link mode
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1)))
        assertFalse(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.SCROLL, activity.controller.mode)
        webView.clearNativeTextInput()
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.NATIVE_FOCUS, activity.controller.mode)

        controller.destroy()
    }

    @Test
    fun testMiniAppKeepsJsEnabledInstallsIndexerEntersLinkJumpAndOpensFormDialogsWhenLightModeSaved() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val intent =
            Intent(context, BrowserActivity::class.java).apply {
                putExtra(BrowserActivity.EXTRA_URL, "https://miniapp.example/")
                putExtra(BrowserActivity.EXTRA_MINI_APP, true)
            }
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java, intent).setup()
        val activity = activityController.get()
        val webView = focusWebViewContainer(activity)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        assertTrue(webView.settings.javaScriptEnabled)
        assertFalse(BrowserStorage.isJavaScriptEnabled(context))

        // Scroll-mode page load skips indexer install/collect (lazy indexing on *)
        RecordingShadowWebView.nextCollectCount = 2
        webView.webViewClient.onPageFinished(webView, "https://miniapp.example/")
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip =") })
        assertFalse(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.collect()"))

        // Press * -> installs indexer, collects, enters LINK_JUMP (highlights index 0) rather than NATIVE_FOCUS
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip =") })
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.collect()"))
        assertEquals("Open", tvCenter.text.toString())
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.highlight(0)"))

        // Activate highlighted form input -> opens KeypadTextDialog via BrowserFormController
        RecordingShadowWebView.nextInspectJson = """{"kind":"text","inputType":"text","label":"Name","value":"Alice"}"""
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog() as? KeypadTextDialog
        assertNotNull("Expected BrowserFormController to open KeypadTextDialog in Mini App", dialog)
        dialog?.dismiss()

        activityController.destroy()
    }

    @Test
    fun testMiniAppGuardsKey7AndOmitsLightModeFromMenu() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val intent =
            Intent(context, BrowserActivity::class.java).apply {
                putExtra(BrowserActivity.EXTRA_URL, "https://miniapp.example/")
                putExtra(BrowserActivity.EXTRA_MINI_APP, true)
            }
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java, intent).setup()
        val activity = activityController.get()
        val webView = focusWebViewContainer(activity)

        // Direct unit check on BrowserLightModeController announcement
        val announcements = mutableListOf<String>()
        val directController = BrowserLightModeController(webView, context, announcements::add, forceJavaScript = true)
        directController.toggle()
        assertEquals(listOf(context.getString(R.string.browser_mini_app_requires_javascript)), announcements)

        // Key 7 in Mini App does not reload WebView, keeps JS on, and does not alter BrowserStorage
        RecordingShadowWebView.reloadCount = 0
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_7)))
        assertEquals(0, RecordingShadowWebView.reloadCount)
        assertTrue(webView.settings.javaScriptEnabled)
        assertFalse(BrowserStorage.isJavaScriptEnabled(context))

        // Browser menu omits Light mode entry in Mini App
        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)
        tvLeft.performClick()
        ShadowLooper.idleMainLooper()
        val menu = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(menu)
        val optionsField = OptionsMenuDialog::class.java.getDeclaredField("options").apply { isAccessible = true }

        @Suppress("UNCHECKED_CAST")
        val menuOptions = optionsField.get(menu) as List<MenuOption>
        assertFalse("Mini App menu must omit Light mode", menuOptions.any { it.title.contains("Light mode") })
        menu!!.dismiss()

        activityController.destroy()
    }

    @Test
    fun testStarReindexesDynamicElementsOnEnterAndExitsSynchronously() {
        BrowserStorage.setJavaScriptEnabled(ApplicationProvider.getApplicationContext(), true)
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = focusWebViewContainer(activity)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        // Initial page load finds 0 links (SPA shell before dynamic render)
        RecordingShadowWebView.nextCollectCount = 0
        webView.webViewClient.onPageFinished(webView, "https://spa.example/")
        RecordingShadowWebView.evaluatedScripts.clear()

        // Dynamic JS renders 3 buttons after onPageFinished; pressing * re-indexes and highlights index 0
        RecordingShadowWebView.nextCollectCount = 3
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip =") })
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.collect()"))
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.highlight(0)"))
        assertEquals("Open", tvCenter.text.toString())

        // Second * exits LINK_JUMP synchronously without calling collect()
        RecordingShadowWebView.evaluatedScripts.clear()
        RecordingShadowWebView.deferCallbacks = true
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertFalse(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.collect()"))
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.highlight(-1)"))
        assertEquals("", tvCenter.text.toString())

        activityController.destroy()
    }

    @Test
    fun testStaleCollectCallbacksIgnoredAfterAddressBarFocusOrFinish() {
        BrowserStorage.setJavaScriptEnabled(ApplicationProvider.getApplicationContext(), true)
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        focusWebViewContainer(activity)
        val addressBar = activity.findViewById<LabeledInputView>(R.id.browser_address_bar)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        // Start a deferred collect, then move focus to address bar before callback arrives
        RecordingShadowWebView.deferCallbacks = true
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(1, RecordingShadowWebView.pendingCallbacks.size)
        val firstCallback = RecordingShadowWebView.pendingCallbacks.removeAt(0).second
        addressBar.requestFocus()
        firstCallback.onReceiveValue("4")
        assertEquals("Go", tvCenter.text.toString())

        // Return to WebView, start collect, then finish activity before callback arrives
        focusWebViewContainer(activity)
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        val secondCallback = RecordingShadowWebView.pendingCallbacks.removeAt(0).second
        activity.finish()
        secondCallback.onReceiveValue("4")
        assertEquals("", tvCenter.text.toString())

        activityController.destroy()
    }

    @Test
    fun testKey5JumpsToLink5InLinkJumpModeAndTogglesReaderModeInScrollMode() {
        BrowserStorage.setJavaScriptEnabled(ApplicationProvider.getApplicationContext(), true)
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        focusWebViewContainer(activity)

        // Enter LINK_JUMP mode with 6 links
        RecordingShadowWebView.nextCollectCount = 6
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        RecordingShadowWebView.evaluatedScripts.clear()

        // Press 5 in LINK_JUMP mode -> highlights link index 4 (1-based link 5) and does NOT enable Reader Mode
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)))
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.highlight(4)"))
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("document.body.innerHTML") })

        // Exit LINK_JUMP back to SCROLL mode, then press 5 -> enables Reader Mode
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        RecordingShadowWebView.evaluatedScripts.clear()
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)))
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("document.body.innerHTML") })

        activityController.destroy()
    }

    @Test
    fun testEnterPassesThroughToWebViewDuringNativeTextInputInsteadOfSynthesizingDpadCenter() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val container = activity.findViewById<FrameLayout>(R.id.browser_webview_container)
        val dispatchedToWebView = mutableListOf<Pair<Int, Int>>()
        val recordingWebView =
            object : BrowserWebView(activity) {
                override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                    dispatchedToWebView.add(event.action to event.keyCode)
                    return super.dispatchKeyEvent(event)
                }
            }
        container.removeAllViews()
        container.addView(recordingWebView)
        activity.webView = recordingWebView
        focusWebViewContainer(activity)

        // Enter NATIVE_FOCUS mode and activate an HTML text input
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        assertEquals(BrowserMode.NATIVE_FOCUS, activity.controller.mode)
        RecordingShadowWebView.nextInputConnection = BaseInputConnection(recordingWebView, false)
        RecordingShadowWebView.nextInputType = InputType.TYPE_CLASS_TEXT
        recordingWebView.onCreateInputConnection(EditorInfo())
        assertTrue(recordingWebView.isNativeTextInputActive)

        // Pressing KEYCODE_ENTER bypasses SoftkeyManager and does NOT synthesize DPAD_CENTER
        dispatchedToWebView.clear()
        assertFalse(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)))
        assertFalse(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)))
        assertFalse(
            "KEYCODE_ENTER during text entry must not synthesize KEYCODE_DPAD_CENTER",
            dispatchedToWebView.any { it.second == KeyEvent.KEYCODE_DPAD_CENTER },
        )

        // Once text input is cleared, KEYCODE_ENTER activates the focused link via SoftkeyManager
        recordingWebView.clearNativeTextInput()
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)))

        controller.destroy()
    }

    @Test
    fun testBackBlursActiveNativeTextInputWithoutNavigatingAwayOrFinishing() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = focusWebViewContainer(activity) as BrowserWebView
        val addressBar = activity.findViewById<LabeledInputView>(R.id.browser_address_bar)

        // Enter NATIVE_FOCUS mode and activate an HTML text input
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        RecordingShadowWebView.nextInputConnection = BaseInputConnection(webView, false)
        RecordingShadowWebView.nextInputType = InputType.TYPE_CLASS_TEXT
        webView.onCreateInputConnection(EditorInfo())
        assertTrue(webView.isNativeTextInputActive)

        // First Back blurs input and clears isNativeTextInputActive without leaving the page
        activity.onBackPressedDispatcher.onBackPressed()
        assertFalse(webView.isNativeTextInputActive)
        assertFalse(activity.isFinishing)
        assertFalse(addressBar.editText.hasFocus())

        // Second Back navigates away / finishes normally
        activity.onBackPressedDispatcher.onBackPressed()
        assertTrue(activity.isFinishing)

        controller.destroy()
    }

    @Test
    fun testBrowserAnnouncementsShowVisibleStatusFeedback() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        focusWebViewContainer(activity)
        val accessibilityManager = activity.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
        val shadowAm = org.robolectric.Shadows.shadowOf(accessibilityManager)
        shadowAm.setEnabled(true)

        fun assertLiveRegionAnnounced(expected: String) {
            val announcer =
                com.teleflip.app.accessibility.AccessibilityAnnouncer.findAnnouncerView(activity.window.decorView)
            assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, announcer?.accessibilityLiveRegion)
            assertEquals(expected, announcer?.text?.toString())
            val hasContentChanged =
                shadowAm.sentAccessibilityEvents.any {
                    it.eventType == android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                }
            assertTrue("Expected TYPE_WINDOW_CONTENT_CHANGED event for '$expected'", hasContentChanged)
        }

        // Light mode link toggle via * shows visible status message and live-region announcement
        val linkModeText = activity.getString(R.string.browser_link_mode)
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        ShadowLooper.idleMainLooper()
        assertEquals(linkModeText, latestVisibleStatusMessage(activity))
        assertLiveRegionAnnounced(linkModeText)

        // Return to SCROLL mode via *
        val scrollModeText = activity.getString(R.string.browser_scroll_mode)
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR)))
        ShadowLooper.idleMainLooper()
        assertEquals(scrollModeText, latestVisibleStatusMessage(activity))
        assertLiveRegionAnnounced(scrollModeText)

        // Reader mode refusal in light mode via 5 shows visible status message and live-region announcement
        val needsJsText = activity.getString(R.string.browser_needs_javascript)
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)))
        ShadowLooper.idleMainLooper()
        assertEquals(needsJsText, latestVisibleStatusMessage(activity))
        assertLiveRegionAnnounced(needsJsText)

        // Zoom in via 3 shows visible status message and live-region announcement
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3)))
        ShadowLooper.idleMainLooper()
        val zoomText = latestVisibleStatusMessage(activity)
        assertTrue("Expected zoom status message, got: $zoomText", zoomText.contains("%"))
        assertLiveRegionAnnounced(zoomText)

        // Find controller clear shows visible status message and live-region announcement
        val findField = BrowserActivity::class.java.getDeclaredField("findController").apply { isAccessible = true }
        val findController = findField.get(activity) as BrowserFindController
        val findClearedText = activity.getString(R.string.browser_find_cleared)
        findController.find("teleflip")
        findController.clear()
        ShadowLooper.idleMainLooper()
        assertEquals(findClearedText, latestVisibleStatusMessage(activity))
        assertLiveRegionAnnounced(findClearedText)

        controller.destroy()
    }

    private fun latestVisibleStatusMessage(activity: BrowserActivity): String {
        val snackbarText =
            activity.findViewById<TextView>(com.google.android.material.R.id.snackbar_text)?.text?.toString()
        return snackbarText ?: ShadowToast.getTextOfLatestToast().orEmpty()
    }

    private fun focusWebViewContainer(activity: BrowserActivity): WebView {
        // Move focus away from addressBar (ShadowWebView stubs WebView.requestFocus in Robolectric)
        val container = activity.findViewById<FrameLayout>(R.id.browser_webview_container)
        container.isFocusable = true
        container.isFocusableInTouchMode = true
        container.requestFocus()
        return container.getChildAt(0) as WebView
    }
}
