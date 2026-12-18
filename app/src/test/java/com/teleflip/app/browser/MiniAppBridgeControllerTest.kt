package com.teleflip.app.browser

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.view.KeyEvent
import android.view.View
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.MiniAppPolicy
import com.teleflip.app.ui.LabeledInputView
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog
import com.teleflip.app.ui.PromptDialog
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
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowWebView

@RunWith(AndroidJUnit4::class)
@Config(shadows = [RecordingShadowWebView::class])
class MiniAppBridgeControllerTest {
    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        ShadowDialog.reset()
        RecordingShadowWebView.reset()
        val pkg = PackageInfo().apply { packageName = "com.android.webview" }
        ShadowWebView.setCurrentWebViewPackage(pkg)
    }

    @Test
    fun testMiniAppSessionHidesAddressBarAttachesProxyAndOmitsEditAddress() {
        val intent =
            Intent(context, BrowserActivity::class.java).apply {
                putExtra(BrowserActivity.EXTRA_URL, "https://miniapp.example/#tgWebAppData=signed")
                putExtra(BrowserActivity.EXTRA_MINI_APP, true)
            }
        val controller = Robolectric.buildActivity(BrowserActivity::class.java, intent).setup()
        val activity = controller.get()
        val addressBar = activity.findViewById<LabeledInputView>(R.id.browser_address_bar)
        val webView = getWebView(activity)

        assertEquals(View.GONE, addressBar.visibility)
        assertNotNull(shadowOf(webView).getJavascriptInterface(MiniAppBridge.JS_INTERFACE_NAME))

        // Browser menu omits "Edit address" in Mini App sessions
        activity.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        ShadowLooper.idleMainLooper()
        val menu = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(menu)
        val options = extractMenuOptions(menu!!)
        assertFalse(options.any { it.title.contains("Edit address") })
        menu.dismiss()

        controller.pause().stop().destroy()
    }

    @Test
    fun testRegularBrowserSessionShowsAddressBarAndDoesNotAttachProxy() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val addressBar = activity.findViewById<LabeledInputView>(R.id.browser_address_bar)
        val webView = getWebView(activity)

        assertEquals(View.VISIBLE, addressBar.visibility)
        assertNull(shadowOf(webView).getJavascriptInterface(MiniAppBridge.JS_INTERFACE_NAME))

        controller.pause().stop().destroy()
    }

    @Test
    fun testBridgeRejectsNonHttpsOrigin() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = getWebView(activity)
        var currentUrl: String? = "http://insecure.example/"
        var softkeyUpdates = 0
        val bridge =
            MiniAppBridgeController(
                activity = activity,
                webView = webView,
                miniAppSession = true,
                onSoftkeysChanged = { softkeyUpdates++ },
                urlProvider = { currentUrl },
            )

        assertFalse(bridge.handlePostEventOnUiThread("web_app_setup_main_button", """{"is_visible":true,"text":"Pay"}"""))
        assertEquals(0, softkeyUpdates)
        assertFalse(bridge.mainButtonState.isVisible)

        currentUrl = "https://secure.example/"
        assertTrue(bridge.handlePostEventOnUiThread("web_app_setup_main_button", """{"is_visible":true,"text":"Pay"}"""))
        assertEquals(1, softkeyUpdates)
        assertTrue(bridge.mainButtonState.isVisible)

        controller.pause().stop().destroy()
    }

    @Test
    fun testMainButtonBindsToSoftkeyAndMenuAndDispatchesEvent() {
        val intent =
            Intent(context, BrowserActivity::class.java).apply {
                putExtra(BrowserActivity.EXTRA_URL, "https://shop.example/")
                putExtra(BrowserActivity.EXTRA_MINI_APP, true)
            }
        val controller = Robolectric.buildActivity(BrowserActivity::class.java, intent).setup()
        val activity = controller.get()
        val webView = getWebView(activity)
        webView.loadUrl("https://shop.example/")
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        assertTrue(
            activity.miniAppBridge.handlePostEventOnUiThread(
                "web_app_setup_main_button",
                """{"is_visible":true,"is_active":true,"text":"Checkout"}""",
            ),
        )
        assertEquals("Checkout", tvCenter.text.toString())

        // Pressing Center key dispatches main_button_pressed
        RecordingShadowWebView.evaluatedScripts.clear()
        assertTrue(activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertTrue(
            RecordingShadowWebView.evaluatedScripts.any {
                it.contains("window.Telegram.WebView.receiveEvent(\"main_button_pressed\",{})")
            },
        )

        // Browser menu also exposes MainButton action
        activity.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        ShadowLooper.idleMainLooper()
        val menu = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(menu)
        val options = extractMenuOptions(menu!!)
        val mainOption = options.firstOrNull { it.title.contains("Checkout") }
        assertNotNull(mainOption)
        RecordingShadowWebView.evaluatedScripts.clear()
        mainOption!!.action()
        assertTrue(
            RecordingShadowWebView.evaluatedScripts.any {
                it.contains("window.Telegram.WebView.receiveEvent(\"main_button_pressed\",{})")
            },
        )
        menu.dismiss()

        controller.pause().stop().destroy()
    }

    @Test
    fun testBackButtonInterceptsHandleBackWithoutClosingActivity() {
        val intent =
            Intent(context, BrowserActivity::class.java).apply {
                putExtra(BrowserActivity.EXTRA_URL, "https://shop.example/")
                putExtra(BrowserActivity.EXTRA_MINI_APP, true)
            }
        val controller = Robolectric.buildActivity(BrowserActivity::class.java, intent).setup()
        val activity = controller.get()
        val webView = getWebView(activity)
        webView.loadUrl("https://shop.example/")

        // Enable BackButton
        assertTrue(activity.miniAppBridge.handlePostEventOnUiThread("web_app_setup_back_button", """{"is_visible":true}"""))
        RecordingShadowWebView.evaluatedScripts.clear()

        // Press RSK (Back) -> dispatches back_button_pressed and does not finish activity
        activity.findViewById<TextView>(R.id.tv_softkey_right).performClick()
        assertFalse(activity.isFinishing)
        assertTrue(
            RecordingShadowWebView.evaluatedScripts.any {
                it.contains("window.Telegram.WebView.receiveEvent(\"back_button_pressed\",{})")
            },
        )

        // Disable BackButton -> RSK falls back to finishing activity
        assertTrue(activity.miniAppBridge.handlePostEventOnUiThread("web_app_setup_back_button", """{"is_visible":false}"""))
        activity.findViewById<TextView>(R.id.tv_softkey_right).performClick()
        assertTrue(activity.isFinishing)

        controller.pause().stop().destroy()
    }

    @Test
    fun testPopupThemeViewportCloseAndUnsupportedDataSend() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = getWebView(activity)
        var closed = false
        val unsupported = mutableListOf<String>()
        val bridge =
            MiniAppBridgeController(
                activity = activity,
                webView = webView,
                miniAppSession = true,
                onSoftkeysChanged = {},
                onClose = { closed = true },
                urlProvider = { "https://miniapp.example/" },
                onUnsupportedEvent = unsupported::add,
            )

        // Theme and viewport
        RecordingShadowWebView.evaluatedScripts.clear()
        assertTrue(bridge.handlePostEventOnUiThread("web_app_request_theme", "{}"))
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("\"theme_changed\"") })

        RecordingShadowWebView.evaluatedScripts.clear()
        assertTrue(bridge.handlePostEventOnUiThread("web_app_request_viewport", "{}"))
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("\"viewport_changed\"") })

        // Popup -> positive button click dispatches popup_closed with button_id
        RecordingShadowWebView.evaluatedScripts.clear()
        assertTrue(
            bridge.handlePostEventOnUiThread(
                "web_app_open_popup",
                """{"title":"Order","message":"Place order?","buttons":[{"id":"yes","type":"default","text":"Yes"},{"id":"no","type":"cancel"}]}""",
            ),
        )
        ShadowLooper.idleMainLooper()
        val popup = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull(popup)
        popup!!.findViewById<View>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()
        assertTrue(
            RecordingShadowWebView.evaluatedScripts.any {
                it.contains("\"popup_closed\"") && it.contains("\"button_id\":\"yes\"")
            },
        )

        // Unsupported cross-process TDLib event returns false and notifies
        assertFalse(bridge.handlePostEventOnUiThread("web_app_data_send", """{"data":"hello"}"""))
        assertEquals(listOf("web_app_data_send"), unsupported)

        // Close
        assertTrue(bridge.handlePostEventOnUiThread("web_app_close", "{}"))
        assertTrue(closed)

        controller.pause().stop().destroy()
    }

    @Test
    fun testIpcDataSendCloseOnceTgLinkInvoiceAndClosingBehavior() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = getWebView(activity)

        var bound = 0
        var unbound = 0
        val sentData = mutableListOf<Triple<Long, String, String>>()
        val closedLaunches = mutableListOf<Long>()
        val openedTgLinks = mutableListOf<String>()
        var invoiceCallback: ((String, String) -> Unit)? = null
        var closedCount = 0

        val fakeIpc =
            object : MiniAppBridgeIpc {
                override fun bind() {
                    bound++
                }

                override fun unbind() {
                    unbound++
                }

                override fun sendWebAppData(
                    botUserId: Long,
                    buttonText: String,
                    data: String,
                    onResult: (Boolean, String?) -> Unit,
                ) {
                    sentData.add(Triple(botUserId, buttonText, data))
                    onResult(true, null)
                }

                override fun closeWebApp(launchId: Long) {
                    closedLaunches.add(launchId)
                }

                override fun openTelegramLink(url: String) {
                    openedTgLinks.add(url)
                }

                override fun openInvoice(
                    slug: String,
                    onClosed: (slug: String, status: String) -> Unit,
                ) {
                    invoiceCallback = onClosed
                }
            }

        val session =
            MiniAppPolicy.LaunchSession(
                url = "https://miniapp.example/",
                chatId = 10L,
                botUserId = 99L,
                launchId = 777L,
                buttonText = "Submit Form",
                source = MiniAppPolicy.LaunchSource.KEYBOARD,
            )

        val bridge =
            MiniAppBridgeController(
                activity = activity,
                webView = webView,
                miniAppSession = true,
                onSoftkeysChanged = {},
                onClose = { closedCount++ },
                urlProvider = { "https://miniapp.example/" },
                ipcSession = MiniAppIpcSession(session, fakeIpc),
            )

        assertEquals(1, bound)

        // Open Telegram link routes over IPC
        assertTrue(bridge.handlePostEventOnUiThread("web_app_open_tg_link", """{"path_full":"/teleflip_bot"}"""))
        assertEquals(listOf("https://t.me/teleflip_bot"), openedTgLinks)

        // Open invoice routes over IPC and delivers invoice_closed back to WebView
        RecordingShadowWebView.evaluatedScripts.clear()
        assertTrue(bridge.handlePostEventOnUiThread("web_app_open_invoice", """{"slug":"stars_10"}"""))
        assertNotNull(invoiceCallback)
        invoiceCallback!!.invoke("stars_10", MiniAppBridge.INVOICE_STATUS_PAID)
        ShadowLooper.idleMainLooper()
        assertTrue(
            RecordingShadowWebView.evaluatedScripts.any {
                it.contains("\"invoice_closed\"") && it.contains("\"slug\":\"stars_10\"") && it.contains("\"status\":\"paid\"")
            },
        )

        // Haptic feedback and closing confirmation
        assertTrue(bridge.handlePostEventOnUiThread("web_app_trigger_haptic_feedback", """{"type":"selection_change"}"""))
        assertTrue(bridge.handlePostEventOnUiThread("web_app_setup_closing_behavior", """{"need_confirmation":true}"""))
        assertTrue(bridge.closingConfirmationNeeded)
        bridge.requestUserClose()
        ShadowLooper.idleMainLooper()
        val confirmDialog = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull(confirmDialog)
        confirmDialog!!.dismiss()
        assertEquals(0, closedCount)

        // sendData relays payload via IPC, calls CloseWebApp once, and closes activity
        assertTrue(bridge.handlePostEventOnUiThread("web_app_data_send", """{"data":"hello=world"}"""))
        ShadowLooper.idleMainLooper()
        assertEquals(listOf(Triple(99L, "Submit Form", "hello=world")), sentData)
        assertEquals(1, closedCount)
        assertEquals(listOf(777L), closedLaunches)

        // Subsequent close & detach(closingActivity = true) do NOT send CloseWebApp a second time, and unbind cleanly
        assertTrue(bridge.handlePostEventOnUiThread("web_app_close", "{}"))
        bridge.detach(closingActivity = true)
        assertEquals(listOf(777L), closedLaunches)
        assertEquals(1, unbound)

        controller.pause().stop().destroy()
    }

    @Test
    fun testConcurrentPopupAndCloseConfirmationDoNotStackAndClearOnDismiss() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = getWebView(activity)
        val bridge =
            MiniAppBridgeController(
                activity = activity,
                webView = webView,
                miniAppSession = true,
                onSoftkeysChanged = {},
                onClose = {},
                urlProvider = { "https://miniapp.example/" },
            )

        assertTrue(bridge.handlePostEventOnUiThread("web_app_setup_closing_behavior", """{"need_confirmation":true}"""))

        // First popup opens
        assertTrue(
            bridge.handlePostEventOnUiThread(
                "web_app_open_popup",
                """{"title":"First","message":"Hello","buttons":[{"id":"ok","type":"default","text":"OK"}]}""",
            ),
        )
        ShadowLooper.idleMainLooper()
        val firstPopup = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull(firstPopup)
        assertTrue(firstPopup!!.isShowing)
        assertEquals(1, ShadowDialog.getShownDialogs().size)

        // Second concurrent popup and requestUserClose() do not stack a second window
        assertFalse(
            bridge.handlePostEventOnUiThread(
                "web_app_open_popup",
                """{"title":"Second","message":"Spam","buttons":[{"id":"ok","type":"default","text":"OK"}]}""",
            ),
        )
        bridge.requestUserClose()
        ShadowLooper.idleMainLooper()
        assertEquals(1, ShadowDialog.getShownDialogs().size)
        assertEquals(firstPopup, ShadowDialog.getLatestDialog())

        // Dismissing the first popup clears tracking so requestUserClose() can show
        firstPopup.findViewById<View>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()
        assertFalse(firstPopup.isShowing)

        bridge.requestUserClose()
        ShadowLooper.idleMainLooper()
        val closeDialog = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull(closeDialog)
        assertTrue(closeDialog!!.isShowing)
        assertEquals(2, ShadowDialog.getShownDialogs().size)

        // Popup while close confirmation is visible is rejected
        assertFalse(
            bridge.handlePostEventOnUiThread(
                "web_app_open_popup",
                """{"title":"Blocked","message":"Wait","buttons":[{"id":"ok","type":"default","text":"OK"}]}""",
            ),
        )
        assertEquals(2, ShadowDialog.getShownDialogs().size)

        closeDialog.dismiss()
        ShadowLooper.idleMainLooper()
        controller.pause().stop().destroy()
    }

    @Test
    fun testDetachDismissesOpenPromptDialog() {
        val controller = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = controller.get()
        val webView = getWebView(activity)
        val bridge =
            MiniAppBridgeController(
                activity = activity,
                webView = webView,
                miniAppSession = true,
                onSoftkeysChanged = {},
                onClose = {},
                urlProvider = { "https://miniapp.example/" },
            )

        assertTrue(
            bridge.handlePostEventOnUiThread(
                "web_app_open_popup",
                """{"title":"Alert","message":"Open during rebuild","buttons":[{"id":"ok","type":"default","text":"OK"}]}""",
            ),
        )
        ShadowLooper.idleMainLooper()
        val popup = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull(popup)
        assertTrue(popup!!.isShowing)

        bridge.detach()
        ShadowLooper.idleMainLooper()
        assertFalse(popup.isShowing)

        controller.pause().stop().destroy()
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
}
