package com.teleflip.app.browser

import android.content.Context
import android.content.pm.PackageInfo
import android.graphics.Rect
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.ui.KeypadTextDialog
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog
import com.teleflip.app.ui.PromptAction
import com.teleflip.app.ui.PromptDialog
import com.teleflip.app.ui.PromptSpec
import com.teleflip.app.ui.SymbolsDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowWebView

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class BrowserDialogFocusTest {
    /**
     * Robolectric's ShadowWebView stubs WebView.requestFocus() to return false.
     * This subclass restores normal View focus tracking for WebView focus tests.
     */
    private class FocusableBrowserWebView(context: Context) : BrowserWebView(context) {
        private var simulatedFocus = false

        override fun isFocused(): Boolean = simulatedFocus

        override fun hasFocus(): Boolean = simulatedFocus

        override fun findFocus(): View? = if (simulatedFocus) this else super.findFocus()

        override fun requestFocus(
            direction: Int,
            previouslyFocusedRect: Rect?,
        ): Boolean {
            simulatedFocus = true
            parent?.requestChildFocus(this, this)
            return true
        }

        override fun clearFocus() {
            simulatedFocus = false
            super.clearFocus()
        }
    }

    @Before
    fun setUp() {
        val pkg = PackageInfo().apply { packageName = "com.android.webview" }
        ShadowWebView.setCurrentWebViewPackage(pkg)
    }

    @Test
    fun symbolsDialogFromAddressBar_hidesSoftkeysAndRestoresFocusWithAccessibilityEvent() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val softkeyBar = activity.findViewById<View>(R.id.softkey_bar)
        val addressEdit = activity.addressBar.editText

        addressEdit.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(addressEdit.hasFocus())

        val events = mutableListOf<Int>()
        addressEdit.accessibilityDelegate =
            object : View.AccessibilityDelegate() {
                override fun sendAccessibilityEvent(
                    host: View,
                    eventType: Int,
                ) {
                    events.add(eventType)
                    super.sendAccessibilityEvent(host, eventType)
                }
            }

        val dialog = SymbolsDialog(activity) {}
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.GONE, softkeyBar.visibility)
        assertEquals(1, activity.dialogFocusFlow.activeDialogCount)
        assertEquals(addressEdit, activity.dialogFocusFlow.savedFocusView)

        events.clear()
        dialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.VISIBLE, softkeyBar.visibility)
        assertEquals(0, activity.dialogFocusFlow.activeDialogCount)
        assertNull(activity.dialogFocusFlow.savedFocusView)
        assertTrue("Address bar EditText should regain focus after SymbolsDialog dismiss", addressEdit.hasFocus())
        assertTrue(
            "Expected AccessibilityEvent.TYPE_VIEW_FOCUSED on addressBar.editText, got: $events",
            events.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED),
        )

        controller.destroy()
    }

    @Test
    fun keypadTextDialogFromPage_hidesSoftkeysAndRestoresWebViewFocusWithAccessibilityEvent() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val softkeyBar = activity.findViewById<View>(R.id.softkey_bar)
        val webView =
            FocusableBrowserWebView(activity).apply {
                layoutParams =
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                isFocusable = true
                isFocusableInTouchMode = true
            }
        activity.webViewContainer.removeAllViews()
        activity.webViewContainer.addView(webView)
        activity.webView = webView

        activity.addressBar.editText.clearFocus()
        webView.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(webView.hasFocus())

        val events = mutableListOf<Int>()
        webView.accessibilityDelegate =
            object : View.AccessibilityDelegate() {
                override fun sendAccessibilityEvent(
                    host: View,
                    eventType: Int,
                ) {
                    events.add(eventType)
                    super.sendAccessibilityEvent(host, eventType)
                }
            }

        val dialog = KeypadTextDialog(activity, title = "Search", onSubmit = {})
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.GONE, softkeyBar.visibility)
        assertEquals(1, activity.dialogFocusFlow.activeDialogCount)

        webView.clearFocus()
        events.clear()
        dialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.VISIBLE, softkeyBar.visibility)
        assertEquals(0, activity.dialogFocusFlow.activeDialogCount)
        assertNull(activity.dialogFocusFlow.savedFocusView)
        assertTrue("WebView should regain focus after KeypadTextDialog dismiss", webView.hasFocus())
        assertTrue(
            "Expected AccessibilityEvent.TYPE_VIEW_FOCUSED on webView, got: $events",
            events.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED),
        )

        controller.destroy()
    }

    @Test
    fun nestedBrowserDialogs_keepSoftkeysHiddenAndPreserveSavedFocusUntilOuterCloses() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val softkeyBar = activity.findViewById<View>(R.id.softkey_bar)
        val addressEdit = activity.addressBar.editText

        addressEdit.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(addressEdit.hasFocus())

        val events = mutableListOf<Int>()
        addressEdit.accessibilityDelegate =
            object : View.AccessibilityDelegate() {
                override fun sendAccessibilityEvent(
                    host: View,
                    eventType: Int,
                ) {
                    events.add(eventType)
                    super.sendAccessibilityEvent(host, eventType)
                }
            }

        val outerMenu =
            OptionsMenuDialog(
                activity,
                title = "Browser Menu",
                options = listOf(MenuOption(1, "Confirm") {}),
            )
        outerMenu.show()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.GONE, softkeyBar.visibility)
        assertEquals(1, activity.dialogFocusFlow.activeDialogCount)
        assertEquals(addressEdit, activity.dialogFocusFlow.savedFocusView)

        val nestedPrompt =
            PromptDialog(
                activity,
                PromptSpec(
                    title = "Confirm",
                    message = "Proceed?",
                    positive = PromptAction("OK"),
                    negative = PromptAction("Cancel"),
                ),
            )
        nestedPrompt.show()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.GONE, softkeyBar.visibility)
        assertEquals(2, activity.dialogFocusFlow.activeDialogCount)
        assertEquals(addressEdit, activity.dialogFocusFlow.savedFocusView)

        events.clear()
        nestedPrompt.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(
            "Softkey bar must stay hidden while outer dialog is still open",
            View.GONE,
            softkeyBar.visibility,
        )
        assertEquals(1, activity.dialogFocusFlow.activeDialogCount)
        assertEquals(
            "Original savedFocusView must be preserved while outer dialog is still open",
            addressEdit,
            activity.dialogFocusFlow.savedFocusView,
        )

        outerMenu.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.VISIBLE, softkeyBar.visibility)
        assertEquals(0, activity.dialogFocusFlow.activeDialogCount)
        assertNull(activity.dialogFocusFlow.savedFocusView)
        assertTrue("Original focus should be restored when outer dialog closes", addressEdit.hasFocus())
        assertTrue(
            "Expected AccessibilityEvent.TYPE_VIEW_FOCUSED when outer dialog closes, got: $events",
            events.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED),
        )

        controller.destroy()
    }

    @Test
    fun chainedBrowserOptionsMenu_centerKeyAndNumberShortcut_cancelStaleRestoreAndPreserveFocus() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val softkeyBar = activity.findViewById<View>(R.id.softkey_bar)
        val addressEdit = activity.addressBar.editText

        addressEdit.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(addressEdit.hasFocus())

        val events = mutableListOf<Int>()
        addressEdit.accessibilityDelegate =
            object : View.AccessibilityDelegate() {
                override fun sendAccessibilityEvent(
                    host: View,
                    eventType: Int,
                ) {
                    events.add(eventType)
                    super.sendAccessibilityEvent(host, eventType)
                }
            }

        // 1. Center-key chaining: OptionsMenuDialog -> PromptDialog
        var confirmDialog: PromptDialog? = null
        val centerMenu =
            OptionsMenuDialog(
                activity,
                title = "Browser Menu",
                options =
                    listOf(
                        MenuOption(1, "Clear History") {
                            confirmDialog =
                                PromptDialog(
                                    activity,
                                    PromptSpec(
                                        title = "Clear History",
                                        message = "Clear browsing history?",
                                        positive = PromptAction("Clear"),
                                        negative = PromptAction("Cancel"),
                                    ),
                                ).also { it.show() }
                        },
                    ),
            )
        centerMenu.show()
        shadowOf(Looper.getMainLooper()).idle()

        addressEdit.clearFocus()
        events.clear()
        assertTrue(centerMenu.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        centerMenu.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(centerMenu.isShowing)
        assertNotNull(confirmDialog)
        assertTrue(confirmDialog!!.isShowing)
        assertEquals(View.GONE, softkeyBar.visibility)
        assertEquals(1, activity.dialogFocusFlow.activeDialogCount)
        assertEquals(addressEdit, activity.dialogFocusFlow.savedFocusView)
        assertFalse(
            "No stale TYPE_VIEW_FOCUSED should be emitted during center-key dialog handoff, got: $events",
            events.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED),
        )

        confirmDialog!!.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.VISIBLE, softkeyBar.visibility)
        assertEquals(0, activity.dialogFocusFlow.activeDialogCount)
        assertNull(activity.dialogFocusFlow.savedFocusView)
        assertTrue(addressEdit.hasFocus())
        assertTrue(events.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED))

        // 2. 1-9 shortcut chaining: OptionsMenuDialog -> KeypadTextDialog
        var inputDialog: KeypadTextDialog? = null
        val shortcutMenu =
            OptionsMenuDialog(
                activity,
                title = "Browser Menu",
                options =
                    listOf(
                        MenuOption(1, "Find in Page") {
                            inputDialog =
                                KeypadTextDialog(
                                    activity,
                                    title = "Find in Page",
                                    onSubmit = {},
                                ).also { it.show() }
                        },
                    ),
            )
        shortcutMenu.show()
        shadowOf(Looper.getMainLooper()).idle()

        addressEdit.clearFocus()
        events.clear()
        assertTrue(shortcutMenu.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1)))
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(shortcutMenu.isShowing)
        assertNotNull(inputDialog)
        assertTrue(inputDialog!!.isShowing)
        assertEquals(View.GONE, softkeyBar.visibility)
        assertEquals(1, activity.dialogFocusFlow.activeDialogCount)
        assertEquals(addressEdit, activity.dialogFocusFlow.savedFocusView)
        assertFalse(
            "No stale TYPE_VIEW_FOCUSED should be emitted during 1-9 shortcut dialog handoff, got: $events",
            events.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED),
        )

        inputDialog!!.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.VISIBLE, softkeyBar.visibility)
        assertEquals(0, activity.dialogFocusFlow.activeDialogCount)
        assertNull(activity.dialogFocusFlow.savedFocusView)
        assertTrue(addressEdit.hasFocus())
        assertTrue(events.contains(AccessibilityEvent.TYPE_VIEW_FOCUSED))

        controller.destroy()
    }
}
