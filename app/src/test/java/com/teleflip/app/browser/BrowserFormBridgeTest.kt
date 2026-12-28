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
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowWebView
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
@Config(shadows = [RecordingShadowWebView::class])
class BrowserFormBridgeTest {
    @Before
    fun setUp() {
        ShadowDialog.reset()
        RecordingShadowWebView.reset()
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
        val setValueJs = RecordingShadowWebView.evaluatedScripts.lastOrNull { it.startsWith("window.__teleflip.setValue(") }.orEmpty()
        assertTrue("Expected setValue JS call, got: $setValueJs", setValueJs.startsWith("window.__teleflip.setValue(2, "))
        assertTrue("Expected quoted newline in JS, got: $setValueJs", setValueJs.contains("\\n"))
        assertTrue("Expected escaped quote in JS, got: $setValueJs", setValueJs.contains("\\\"query\\\""))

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
        assertEquals(InputMode.LOWER, passwordDialog.engine!!.currentMode)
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
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.setValue(1, \"+1-5\")"))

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
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.setValue(2, \"-12.5\")"))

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
        assertFalse(
            "Cancel via Back must not call setValue",
            RecordingShadowWebView.evaluatedScripts.any { it.contains("setValue") },
        )

        // Now test cancel via Right Softkey (KEYCODE_SOFT_RIGHT)
        RecordingShadowWebView.evaluatedScripts.clear()
        formController.handleInspectionResult(index = 5, rawJson = json)
        val dialogRsk = ShadowDialog.getLatestDialog() as KeypadTextDialog
        dialogInput(dialogRsk).setText("discarded2")
        dialogRsk.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.idleMainLooper()

        assertFalse(dialogRsk.isShowing)
        assertEquals(0, activity.dialogFocusFlow.activeDialogCount)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.softkey_bar).visibility)
        assertFalse(
            "Cancel via RSK must not call setValue",
            RecordingShadowWebView.evaluatedScripts.any { it.contains("setValue") },
        )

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
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.selectOption(6, 3)"))

        // Cancelling OptionsMenuDialog with Back must not call selectOption and must restore focus
        formController.handleInspectionResult(index = 6, rawJson = selectJson)
        val cancelDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        cancelDialog.onBackPressedDispatcher.onBackPressed()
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
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.setValue(7, \"Line 1\\nLine 2\")"))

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

        val scripts = RecordingShadowWebView.evaluatedScripts
        assertTrue(
            "Expected linkStepper.clickCurrentLink() to inspect index 2, got: $scripts",
            scripts.any { it.contains("window.__teleflip.inspect(2)") },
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
            RecordingShadowWebView.evaluatedScripts.clear()
            formController.handleInspectionResult(index = i, rawJson = payload)
            assertNull("Action element must not open a dialog", ShadowDialog.getLatestDialog())
            assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.click($i)"))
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

            assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.setValue($index, \"a\")"))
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
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.setValue(8, \"A\\nD\\nG\")"))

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

    @Test
    fun html5Inputs_showFormatHintsAndNormalizeSubmittedValues() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = getWebView(activity)
        val formController = BrowserFormController(activity, webView) {}

        formController.handleInspectionResult(
            index = 1,
            rawJson = """{"kind":"text","inputType":"color","label":"Accent","value":"","targetToken":"t1"}""",
        )
        val colorDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        assertEquals("#RRGGBB", dialogInput(colorDialog).hint.toString())
        dialogInput(colorDialog).setText("FF8800")
        colorDialog.findViewById<TextView>(R.id.btn_keypad_text_submit).performClick()
        ShadowLooper.idleMainLooper()
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.setValue(\"t1\", \"#ff8800\")"))
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("clearTarget(\"t1\")") })

        RecordingShadowWebView.evaluatedScripts.clear()
        formController.handleInspectionResult(
            index = 2,
            rawJson = """{"kind":"text","inputType":"range","label":"Volume","value":"50","min":"0","max":"100","step":"5","targetToken":"t2"}""",
        )
        val rangeDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        assertEquals("0–100 (step 5)", dialogInput(rangeDialog).hint.toString())
        dialogInput(rangeDialog).setText("150")
        rangeDialog.findViewById<TextView>(R.id.btn_keypad_text_submit).performClick()
        ShadowLooper.idleMainLooper()
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.setValue(\"t2\", \"100\")"))

        RecordingShadowWebView.evaluatedScripts.clear()
        formController.handleInspectionResult(
            index = 3,
            rawJson = """{"kind":"text","inputType":"datetime-local","label":"Starts","value":"","targetToken":"t3"}""",
        )
        val dtDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        assertEquals("YYYY-MM-DDTHH:MM", dialogInput(dtDialog).hint.toString())
        dialogInput(dtDialog).setText("2026-12-18 09:30")
        dtDialog.findViewById<TextView>(R.id.btn_keypad_text_submit).performClick()
        ShadowLooper.idleMainLooper()
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.setValue(\"t3\", \"2026-12-18T09:30\")"))

        activityController.destroy()
    }

    @Test
    fun multiSelect_togglesInPlaceSubmitsOnDoneAndDiscardsOnCancel() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = getWebView(activity)
        val formController = BrowserFormController(activity, webView) {}

        val multiJson =
            """
            {
              "kind": "select",
              "inputType": "",
              "label": "Topics",
              "multiple": true,
              "targetToken": "t4",
              "options": [
                {"index": 0, "label": "News", "selected": true},
                {"index": 1, "label": "Tech", "selected": false},
                {"index": 3, "label": "Sports", "selected": false}
              ]
            }
            """.trimIndent()

        formController.handleInspectionResult(index = 4, rawJson = multiJson)
        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(dialog.isShowing)
        assertEquals("Done", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("pauseObserver") })

        // Toggle option 3 (DOM index 3) on without dismissing
        dialog.onKeyDown(KeyEvent.KEYCODE_3, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        assertTrue("Multi-select must stay open after toggling", dialog.isShowing)

        // Commit via LSK ("Done")
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.idleMainLooper()
        assertFalse(dialog.isShowing)
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.setSelectedOptions(\"t4\", [0, 3])"))
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("clearTarget(\"t4\")") })
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("resumeObserver") })

        // Deselect all and commit empty selection
        RecordingShadowWebView.evaluatedScripts.clear()
        formController.handleInspectionResult(index = 4, rawJson = multiJson)
        val clearDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        clearDialog.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        clearDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        ShadowLooper.idleMainLooper()
        assertTrue(RecordingShadowWebView.evaluatedScripts.contains("window.__teleflip.setSelectedOptions(\"t4\", [])"))

        // Cancel via RSK must not call setSelectedOptions but must clearTarget and resumeObserver
        RecordingShadowWebView.evaluatedScripts.clear()
        formController.handleInspectionResult(index = 4, rawJson = multiJson)
        val cancelDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        cancelDialog.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        cancelDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        ShadowLooper.idleMainLooper()
        assertFalse(cancelDialog.isShowing)
        assertFalse(RecordingShadowWebView.evaluatedScripts.any { it.contains("setSelectedOptions") })
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("clearTarget(\"t4\")") })
        assertTrue(RecordingShadowWebView.evaluatedScripts.any { it.contains("resumeObserver") })

        activityController.destroy()
    }

    @Test
    fun linkStepper_defersPostClickDomRefreshUntilFormDialogDismisses() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = getWebView(activity)
        webView.settings.javaScriptEnabled = true

        val dpadController = DpadWebViewController().apply { onPageLoaded(3) }
        dpadController.toggleMode()
        val formController = BrowserFormController(activity, webView) {}
        val stepper =
            BrowserLinkStepper(
                controller = dpadController,
                webView = webView,
                announcePosition = {},
                formController = formController,
                postClickRefreshDelayMs = 150L,
            )

        RecordingShadowWebView.nextInspectJson =
            """{"kind":"text","inputType":"date","label":"Birthday","value":"","targetToken":"t5"}"""
        RecordingShadowWebView.nextCollectCount = 4
        RecordingShadowWebView.evaluatedScripts.clear()

        stepper.clickCurrentLink()
        val dialog = ShadowDialog.getLatestDialog() as? KeypadTextDialog
        assertNotNull("Expected KeypadTextDialog to open", dialog)

        // Advance well past 150ms while dialog is still open -> reindex() must NOT run
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertFalse(
            "DOM reindex() must not run while form dialog is open",
            RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.reindex()") },
        )

        // Dismiss dialog -> reindex() runs after postClickRefreshDelayMs
        assertTrue(
            "Dialog pauseObserver should preserve active targetToken",
            RecordingShadowWebView.evaluatedScripts.any { it.contains("pauseObserver(\"t5\")") },
        )
        dialog!!.dismiss()
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
        assertTrue(
            "DOM reindex() should run after form dialog dismisses",
            RecordingShadowWebView.evaluatedScripts.any { it.contains("window.__teleflip.reindex()") },
        )
        assertEquals(4, dpadController.linkCount)

        activityController.destroy()
    }

    @Test
    fun handleInspectionResult_clearsPinnedTargetWhenHostUnavailable() {
        val activityController = Robolectric.buildActivity(BrowserActivity::class.java).setup()
        val activity = activityController.get()
        val webView = getWebView(activity)
        val formController = BrowserFormController(activity, webView) {}

        activity.finish()
        RecordingShadowWebView.evaluatedScripts.clear()
        formController.handleInspectionResult(
            index = 1,
            rawJson = """{"kind":"text","inputType":"text","label":"Search","value":"","targetToken":"t9"}""",
        )

        assertNull("Unavailable host must not open a dialog", ShadowDialog.getLatestDialog())
        assertTrue(
            "Unavailable host must clear pinned targetToken before returning early",
            RecordingShadowWebView.evaluatedScripts.any { it.contains("clearTarget(\"t9\")") },
        )

        activityController.destroy()
    }

    private fun dialogInput(dialog: KeypadTextDialog): EditText = dialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText

    private fun getWebView(activity: BrowserActivity): WebView {
        val container = activity.findViewById<FrameLayout>(R.id.browser_webview_container)
        return container.getChildAt(0) as WebView
    }
}
