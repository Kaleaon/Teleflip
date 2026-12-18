package com.teleflip.app.browser

import android.content.Context
import android.content.pm.PackageInfo
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.input.InputMode
import com.teleflip.app.ui.KeypadTextDialog
import com.teleflip.app.ui.LabeledInputView
import com.teleflip.app.ui.OptionsMenuDialog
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowWebView

@RunWith(AndroidJUnit4::class)
class BrowserFormBridgeTest {
    @Before
    fun setUp() {
        ShadowDialog.reset()
        val pkg = PackageInfo().apply { packageName = "com.android.webview" }
        ShadowWebView.setCurrentWebViewPackage(pkg)
    }

    @Test
    fun textInput_opensKeypadTextDialog_submitsValueAndRestoresFocus() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = getWebView(activity)
        val formController = BrowserFormController(activity, webView) {}

        val json = """{"kind":"text","inputType":"text","label":"Search","value":"hello"}"""
        formController.handleInspectionResult(index = 2, rawJson = json)

        val dialog = ShadowDialog.getLatestDialog() as? KeypadTextDialog
        assertNotNull("Expected KeypadTextDialog to open", dialog)
        assertTrue(dialog!!.isShowing)

        val editText = dialogInput(dialog)
        assertEquals("hello", editText.text.toString())

        editText.setText("updated \"query\"\nnext")
        dialog.findViewById<TextView>(R.id.btn_keypad_text_submit).performClick()
        ShadowLooper.idleMainLooper()

        assertFalse(dialog.isShowing)
        assertEquals(0, activity.dialogFocusFlow.activeDialogCount)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.softkey_bar).visibility)
        val lastJs = shadowOf(webView).lastEvaluatedJavascript
        assertTrue("Expected setValue JS call, got: $lastJs", lastJs.startsWith("window.__teleflip.setValue(2, "))
        assertTrue("Expected quoted newline in JS, got: $lastJs", lastJs.contains("\\n"))
        assertTrue("Expected escaped quote in JS, got: $lastJs", lastJs.contains("\\\"query\\\""))

        activityController.destroy()
    }

    @Test
    fun passwordAndNumberInputs_configureKeypadTextDialogModes() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = getWebView(activity)
        val formController = BrowserFormController(activity, webView) {}

        formController.handleInspectionResult(
            index = 3,
            rawJson = """{"kind":"text","inputType":"password","label":"Password","value":"sec"}""",
        )
        val passwordDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        val passwordEdit = dialogInput(passwordDialog)
        assertTrue(
            (passwordEdit.inputType and InputType.TYPE_TEXT_VARIATION_PASSWORD) ==
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
        )
        passwordDialog.dismiss()

        formController.handleInspectionResult(
            index = 4,
            rawJson = """{"kind":"text","inputType":"number","label":"Quantity","value":"7"}""",
        )
        val numberDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        val numberEdit = dialogInput(numberDialog)
        assertEquals(
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED,
            numberEdit.inputType,
        )
        assertTrue(numberDialog.engine!!.isSymbolPickerEnabled)
        assertFalse(numberDialog.engine!!.isPhonePlusEnabled)
        numberDialog.dismiss()

        formController.handleInspectionResult(
            index = 5,
            rawJson = """{"kind":"text","inputType":"tel","label":"Phone","value":""}""",
        )
        val phoneDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        val phoneEdit = dialogInput(phoneDialog)
        assertEquals(InputType.TYPE_CLASS_PHONE, phoneEdit.inputType)
        assertTrue(phoneDialog.engine!!.isSymbolPickerEnabled)
        assertTrue(phoneDialog.engine!!.isPhonePlusEnabled)
        phoneDialog.dismiss()

        activityController.destroy()
    }

    @Test
    fun telAndNumberInputs_supportPhonePlusAndSymbolPicker() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = getWebView(activity)
        val formController = BrowserFormController(activity, webView) {}

        // <input type="tel">: 0 multi-tap cycles to '+', and '*' opens SymbolsDialog for '-'
        formController.handleInspectionResult(
            index = 1,
            rawJson = """{"kind":"text","inputType":"tel","label":"Phone","value":""}""",
        )
        val phoneDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        phoneDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0))
        phoneDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0))
        phoneDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0))
        phoneDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0))
        phoneDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        phoneDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_1))
        phoneDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR))
        phoneDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_STAR))
        val phoneSymbols = ShadowDialog.getLatestDialog() as? SymbolsDialog
        assertNotNull("Expected SymbolsDialog for tel input", phoneSymbols)
        phoneSymbols!!.onKeyDown(KeyEvent.KEYCODE_POUND, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND))
        phoneSymbols.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)) // '-'
        phoneDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5))
        phoneDialog.findViewById<TextView>(R.id.btn_keypad_text_submit).performClick()
        ShadowLooper.idleMainLooper()
        assertEquals("window.__teleflip.setValue(1, \"+1-5\")", shadowOf(webView).lastEvaluatedJavascript)

        // <input type="number">: '*' opens SymbolsDialog for '-' and '.'
        formController.handleInspectionResult(
            index = 2,
            rawJson = """{"kind":"text","inputType":"number","label":"Amount","value":""}""",
        )
        val numberDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        numberDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR))
        numberDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_STAR))
        val minusSymbols = ShadowDialog.getLatestDialog() as? SymbolsDialog
        assertNotNull("Expected SymbolsDialog for number input", minusSymbols)
        minusSymbols!!.onKeyDown(KeyEvent.KEYCODE_POUND, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND))
        minusSymbols.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)) // '-'
        numberDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        numberDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        numberDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR))
        numberDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_STAR))
        val dotSymbols = ShadowDialog.getLatestDialog() as? SymbolsDialog
        assertNotNull("Expected SymbolsDialog for decimal point", dotSymbols)
        dotSymbols!!.onKeyDown(KeyEvent.KEYCODE_POUND, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND))
        dotSymbols.onKeyDown(KeyEvent.KEYCODE_POUND, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND))
        dotSymbols.onKeyDown(KeyEvent.KEYCODE_4, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4)) // '.'
        numberDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5))
        numberDialog.findViewById<TextView>(R.id.btn_keypad_text_submit).performClick()
        ShadowLooper.idleMainLooper()
        assertEquals("window.__teleflip.setValue(2, \"-12.5\")", shadowOf(webView).lastEvaluatedJavascript)

        activityController.destroy()
    }

    @Test
    fun cancelKeypadTextDialog_withBackAndRsk_doesNotWriteDomAndRestoresFocus() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = getWebView(activity)
        val formController = BrowserFormController(activity, webView) {}

        val json = """{"kind":"textarea","inputType":"","label":"Comment","value":"keep me"}"""
        formController.handleInspectionResult(index = 5, rawJson = json)

        val dialogBack = ShadowDialog.getLatestDialog() as KeypadTextDialog
        dialogInput(dialogBack).setText("discarded")
        dialogBack.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        ShadowLooper.idleMainLooper()

        assertFalse(dialogBack.isShowing)
        assertEquals(0, activity.dialogFocusFlow.activeDialogCount)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.softkey_bar).visibility)
        val jsAfterBack = shadowOf(webView).lastEvaluatedJavascript.orEmpty()
        assertFalse("Cancel via Back must not call setValue", jsAfterBack.contains("setValue"))

        // Now test cancel via Right Softkey (KEYCODE_SOFT_RIGHT)
        formController.handleInspectionResult(index = 5, rawJson = json)
        val dialogRsk = ShadowDialog.getLatestDialog() as KeypadTextDialog
        dialogInput(dialogRsk).setText("discarded2")
        dialogRsk.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.idleMainLooper()

        assertFalse(dialogRsk.isShowing)
        assertEquals(0, activity.dialogFocusFlow.activeDialogCount)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.softkey_bar).visibility)
        val jsAfterRsk = shadowOf(webView).lastEvaluatedJavascript.orEmpty()
        assertFalse("Cancel via RSK must not call setValue", jsAfterRsk.contains("setValue"))

        activityController.destroy()
    }

    @Test
    fun selectElement_opensOptionsMenuDialog_andUpdatesSelectedOption() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = getWebView(activity)
        val formController = BrowserFormController(activity, webView) {}

        val selectJson =
            """
            {
              "kind": "select",
              "inputType": "",
              "label": "Color",
              "value": "green",
              "selectedIndex": 1,
              "options": [
                {"index": 0, "label": "Red", "selected": false},
                {"index": 1, "label": "Green", "selected": true},
                {"index": 3, "label": "Blue", "selected": false}
              ]
            }
            """.trimIndent()
        formController.handleInspectionResult(index = 6, rawJson = selectJson)

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Expected OptionsMenuDialog to open", dialog)
        assertTrue(dialog!!.isShowing)

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        assertEquals(3, rv.adapter?.itemCount)

        // Press key 3 -> selects "Blue" whose original DOM option index is 3 (skipping disabled index 2)
        dialog.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        ShadowLooper.idleMainLooper()

        assertFalse(dialog.isShowing)
        assertEquals(0, activity.dialogFocusFlow.activeDialogCount)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.softkey_bar).visibility)
        assertEquals(
            "window.__teleflip.selectOption(6, 3)",
            shadowOf(webView).lastEvaluatedJavascript,
        )

        // Cancelling OptionsMenuDialog with Back must not call selectOption and must restore focus
        formController.handleInspectionResult(index = 6, rawJson = selectJson)
        val cancelDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        cancelDialog.onBackPressed()
        ShadowLooper.idleMainLooper()
        assertFalse(cancelDialog.isShowing)
        assertEquals(0, activity.dialogFocusFlow.activeDialogCount)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.softkey_bar).visibility)

        activityController.destroy()
    }

    @Test
    fun contentEditable_opensMultilineKeypadDialogAndSubmits() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = getWebView(activity)
        val formController = BrowserFormController(activity, webView) {}

        val json = """{"kind":"contenteditable","inputType":"","label":"Editable note","value":"Initial"}"""
        formController.handleInspectionResult(index = 7, rawJson = json)

        val dialog = ShadowDialog.getLatestDialog() as? KeypadTextDialog
        assertNotNull("Expected KeypadTextDialog for contenteditable", dialog)
        val editText = dialogInput(dialog!!)
        assertEquals("Initial", editText.text.toString())
        assertTrue((editText.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0)

        editText.setText("Line 1\nLine 2")
        dialog.findViewById<TextView>(R.id.btn_keypad_text_submit).performClick()
        ShadowLooper.idleMainLooper()

        assertEquals(0, activity.dialogFocusFlow.activeDialogCount)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.softkey_bar).visibility)
        assertEquals(
            "window.__teleflip.setValue(7, \"Line 1\\nLine 2\")",
            shadowOf(webView).lastEvaluatedJavascript,
        )

        activityController.destroy()
    }

    @Test
    fun linkStepper_routesActivationThroughBrowserFormControllerInspect() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = getWebView(activity)
        val dpadController = DpadWebViewController().apply { onPageLoaded(5) }
        val formController = BrowserFormController(activity, webView) {}
        val stepper = BrowserLinkStepper(dpadController, webView, {}, formController)

        stepper.jumpToLink(3)
        stepper.clickCurrentLink()

        val lastJs = shadowOf(webView).lastEvaluatedJavascript
        assertTrue(
            "Expected linkStepper.clickCurrentLink() to inspect index 2, got: $lastJs",
            lastJs.contains("window.__teleflip.inspect(2)"),
        )

        activityController.destroy()
    }

    @Test
    fun actionElements_clickDirectlyWithNoDialog() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = getWebView(activity)
        val formController = BrowserFormController(activity, webView) {}

        val payloads =
            listOf(
                """{"kind":"action","inputType":"","label":"Link","value":""}""",
                """{"kind":"text","inputType":"checkbox","label":"Accept","value":""}""",
                """{"kind":"text","inputType":"radio","label":"Choice","value":""}""",
                """{"kind":"text","inputType":"submit","label":"Send","value":""}""",
            )
        for ((i, payload) in payloads.withIndex()) {
            ShadowDialog.reset()
            formController.handleInspectionResult(index = i, rawJson = payload)
            assertNull("Action element must not open a dialog", ShadowDialog.getLatestDialog())
            assertEquals("window.__teleflip.click($i)", shadowOf(webView).lastEvaluatedJavascript)
        }

        activityController.destroy()
    }

    @Test
    fun emailAndUrlInputs_startInLowercaseModeAndTypeLowercase() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = getWebView(activity)
        val formController = BrowserFormController(activity, webView) {}

        for ((index, type) in listOf("email", "url").withIndex()) {
            formController.handleInspectionResult(
                index = index,
                rawJson = """{"kind":"text","inputType":"$type","label":"Field","value":""}""",
            )
            val dialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
            assertEquals("Expected LOWER mode for $type", InputMode.LOWER, dialog.engine!!.currentMode)

            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2))
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
            ShadowLooper.idleMainLooper()

            assertEquals("window.__teleflip.setValue($index, \"a\")", shadowOf(webView).lastEvaluatedJavascript)
        }

        activityController.destroy()
    }

    @Test
    fun textarea_insertsNewlinesOnCenterAndEnterAndSubmitsViaLeftSoftkey() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = getWebView(activity)
        val formController = BrowserFormController(activity, webView) {}

        formController.handleInspectionResult(
            index = 8,
            rawJson = """{"kind":"textarea","inputType":"","label":"Comment","value":""}""",
        )
        val dialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        assertEquals("Newline", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(dialog.isShowing)

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_3))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
        assertTrue(dialog.isShowing)

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_4))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.idleMainLooper()

        assertFalse(dialog.isShowing)
        assertEquals("window.__teleflip.setValue(8, \"A\\nD\\nG\")", shadowOf(webView).lastEvaluatedJavascript)

        activityController.destroy()
    }

    @Test
    fun formAndFindDialogs_honorSavedKeypadTimeoutPreferences() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = getWebView(activity)
        val prefs = activity.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
        val formController = BrowserFormController(activity, webView) {}
        val findController = BrowserFindController(webView, activity, {}, {})

        for (timeout in listOf(300L, 900L)) {
            prefs.edit().putLong("keypad_timeout_ms", timeout).commit()

            formController.handleInspectionResult(
                index = 1,
                rawJson = """{"kind":"text","inputType":"text","label":"Search","value":""}""",
            )
            val formDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
            assertEquals(timeout, formDialog.engine!!.timeoutMs)
            formDialog.dismiss()

            findController.prompt()
            val findDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
            assertEquals(timeout, findDialog.engine!!.timeoutMs)
            findDialog.dismiss()
        }

        activityController.destroy()
    }

    private fun dialogInput(dialog: KeypadTextDialog): EditText = dialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText

    private fun getWebView(activity: BrowserActivity): WebView {
        val container = activity.findViewById<FrameLayout>(R.id.browser_webview_container)
        return container.getChildAt(0) as WebView
    }
}
