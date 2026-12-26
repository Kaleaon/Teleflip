package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.browser.KeypadInputType
import com.teleflip.app.input.InputMode
import com.teleflip.app.model.MessageFormatting
import com.teleflip.app.model.MessageModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 27], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class KeypadFeatureUiTest {
    private fun context() = ApplicationProvider.getApplicationContext<Application>().apply { setTheme(R.style.Theme_TeleFlip) }

    private fun key(code: Int) = KeyEvent(KeyEvent.ACTION_DOWN, code)

    @Test fun menuPagesExposeEveryActionUsingLocalNumberKeys() {
        var selected = -1
        val dialog = OptionsMenuDialog(context(), "Options", (0..20).map { index -> MenuOption(index, "Action $index") { selected = index } })
        dialog.show()
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(1, dialog.currentPage)
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_2))
        assertEquals(10, selected)
        assertFalse(dialog.isShowing)
    }

    @Test fun lastPageDoesNotInvokeAbsentNumberAndWrapsBack() {
        var selected = -1
        val dialog = OptionsMenuDialog(context(), "Options", (0..10).map { index -> MenuOption(index, "Action $index") { selected = index } }, initialPage = 1)
        dialog.show()
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_9))
        assertEquals(-1, selected)
        assertTrue(dialog.isShowing)
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(0, dialog.currentPage)
        dialog.dismiss()
    }

    @Test fun heldNumberDoesNotActivateMenuAction() {
        var selected = false
        val dialog = OptionsMenuDialog(context(), "Options", listOf(MenuOption(1, "Delete") { selected = true }))
        dialog.show()
        dialog.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1, 1))
        assertFalse(selected)
        assertTrue(dialog.isShowing)
        dialog.dismiss()
    }

    @Test fun numericEntryUsesDigitsAndCenterSubmits() {
        var submitted: String? = null
        val dialog = KeypadTextDialog(context(), "Minutes", numeric = true) { submitted = it }
        dialog.show()
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_2))
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_5))
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals("25", submitted)
        assertFalse(dialog.isShowing)
    }

    @Test fun dispatchedNumberKeysUseMultitapAndDoNotReachAndroidTextInput() {
        var submitted: String? = null
        val dialog = KeypadTextDialog(context(), "Message") { submitted = it }
        dialog.show()
        repeat(2) {
            dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_2))
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2))
        }
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals("B", submitted)
    }

    @Test fun backCancelsWithoutSubmitting() {
        var submitted = false
        val dialog = KeypadTextDialog(context(), "Caption", initial = "Keep") { submitted = true }
        dialog.show()
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_BACK))
        assertFalse(submitted)
        assertFalse(dialog.isShowing)
    }

    @Test fun keypadTextDialogPopulatesSoftkeysAndCopyLabel() {
        val dialog = KeypadTextDialog(context(), "Translation", initial = "Hola", submitLabel = "Copy") {}
        dialog.show()

        assertNotNull(dialog.softkeyManager)
        val btnSubmit = dialog.findViewById<Button>(R.id.btn_keypad_text_submit)
        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)

        assertEquals("Copy", btnSubmit.text.toString())
        assertEquals("Copy", tvLeft.text.toString())
        assertEquals("Copy", tvCenter.text.toString())
        assertEquals("Cancel", tvRight.text.toString())
        assertEquals("Copy softkey", tvLeft.contentDescription.toString())
        assertEquals("Copy softkey", tvCenter.contentDescription.toString())
        assertEquals("Cancel softkey", tvRight.contentDescription.toString())
        dialog.dismiss()
    }

    @Test fun focusingCancelClearsLeftSoftkeyAndBlocksLeftSubmit() {
        var submittedCount = 0
        val dialog = KeypadTextDialog(context(), "Caption", initial = "Draft", submitLabel = "Save") { submittedCount++ }
        dialog.show()

        val btnCancel = dialog.findViewById<Button>(R.id.btn_keypad_text_cancel)
        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)

        assertTrue(btnCancel.requestFocus())
        assertEquals("", tvLeft.text.toString())
        assertEquals("", tvLeft.contentDescription.toString())
        assertEquals("Cancel", tvCenter.text.toString())

        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_SOFT_LEFT))
        assertEquals(0, submittedCount)
        assertTrue(dialog.isShowing)

        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(0, submittedCount)
        assertFalse(dialog.isShowing)
    }

    @Test fun softLeftCommitsPendingMultitapAndSubmitsOnce() {
        val submissions = mutableListOf<String>()
        val dialog = KeypadTextDialog(context(), "Reply") { submissions.add(it) }
        dialog.show()

        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_2))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2))
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_2))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2))
        // Repeated LSK event should be ignored
        dialog.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT, 1))
        assertTrue(submissions.isEmpty())
        assertTrue(dialog.isShowing)

        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_SOFT_LEFT))
        assertEquals(listOf("B"), submissions)
        assertFalse(dialog.isShowing)
    }

    @Test fun numericPromptHidesModeAndHintsAndDisablesSymbolPicker() {
        var submitted: String? = null
        val dialog = KeypadTextDialog(context(), "Schedule delay", numeric = true) { submitted = it }
        dialog.show()

        val livInput = dialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input)
        val tvHint = dialog.findViewById<TextView>(R.id.tv_keypad_text_hint)
        val engine = dialog.engine

        assertNotNull(engine)
        assertFalse(engine!!.isSymbolPickerEnabled)
        assertFalse(engine.isModeSwitchingEnabled)
        assertEquals(View.GONE, livInput.modeView.visibility)
        assertEquals(View.GONE, tvHint.visibility)

        val dialogsBefore = ShadowDialog.getShownDialogs().size
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_STAR))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_STAR))
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_POUND))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_POUND))
        assertEquals(dialogsBefore, ShadowDialog.getShownDialogs().size)

        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_4))
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_2))
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_SOFT_LEFT))
        assertEquals("42", submitted)
    }

    @Test fun phoneProfileEnablesPhonePlusAndSymbolPickerWithoutModeSwitching() {
        var submitted: String? = null
        val dialog =
            KeypadTextDialog(
                context(),
                "Phone",
                numeric = true,
                numericProfile = KeypadInputType.PHONE,
            ) { submitted = it }
        dialog.show()

        val livInput = dialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input)
        val engine = dialog.engine!!
        assertEquals(InputType.TYPE_CLASS_PHONE, livInput.editText.inputType)
        assertFalse(engine.isModeSwitchingEnabled)
        assertTrue(engine.isSymbolPickerEnabled)
        assertTrue(engine.isPhonePlusEnabled)

        // Double-tap 0 -> '+', then 1, then '*' opens SymbolsDialog
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_0))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0))
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_0))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0))
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_1))
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_STAR))
        val symbols = ShadowDialog.getLatestDialog() as? SymbolsDialog
        assertNotNull("Expected SymbolsDialog in PHONE profile", symbols)
        symbols!!.onKeyDown(KeyEvent.KEYCODE_POUND, key(KeyEvent.KEYCODE_POUND))
        symbols.onKeyDown(KeyEvent.KEYCODE_2, key(KeyEvent.KEYCODE_2)) // '-'
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_5))
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals("+1-5", submitted)
    }

    @Test fun decimalProfileEnablesSignedDecimalAndSymbolPickerWithoutPhonePlus() {
        var submitted: String? = null
        val dialog =
            KeypadTextDialog(
                context(),
                "Amount",
                numeric = true,
                numericProfile = KeypadInputType.DECIMAL,
            ) { submitted = it }
        dialog.show()

        val livInput = dialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input)
        val engine = dialog.engine!!
        assertEquals(
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED,
            livInput.editText.inputType,
        )
        assertFalse(engine.isModeSwitchingEnabled)
        assertTrue(engine.isSymbolPickerEnabled)
        assertFalse(engine.isPhonePlusEnabled)

        // Double-tap 0 stays "00" (no phone plus), '*' opens SymbolsDialog for '.'
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_0))
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_0))
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_STAR))
        val symbols = ShadowDialog.getLatestDialog() as? SymbolsDialog
        assertNotNull("Expected SymbolsDialog in DECIMAL profile", symbols)
        symbols!!.onKeyDown(KeyEvent.KEYCODE_POUND, key(KeyEvent.KEYCODE_POUND))
        symbols.onKeyDown(KeyEvent.KEYCODE_POUND, key(KeyEvent.KEYCODE_POUND))
        symbols.onKeyDown(KeyEvent.KEYCODE_4, key(KeyEvent.KEYCODE_4)) // '.'
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_5))
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals("00.5", submitted)
    }

    @Test fun multilinePromptExpandsAndPinsSoftkeysOutsideScrollView() {
        val dialog = KeypadTextDialog(context(), "Note", initial = "Line 1\nLine 2") {}
        dialog.show()

        val scroll = dialog.findViewById<ScrollView>(R.id.scroll_keypad_text_body)
        val softkeyBar = dialog.findViewById<View>(R.id.softkey_bar)
        val livInput = dialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input)
        val btnSubmit = dialog.findViewById<Button>(R.id.btn_keypad_text_submit)
        val btnCancel = dialog.findViewById<Button>(R.id.btn_keypad_text_cancel)

        assertNotNull(scroll)
        assertNotNull(softkeyBar)
        assertEquals(null, scroll.findViewById<View>(R.id.softkey_bar))
        assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, livInput.editText.layoutParams.height)
        assertEquals(5, livInput.editText.maxLines)
        assertEquals(View.VISIBLE, livInput.modeView.visibility)

        assertEquals(btnSubmit.id, livInput.editText.nextFocusDownId)
        assertEquals(btnCancel.id, livInput.editText.nextFocusUpId)
        assertEquals(livInput.editText.id, btnSubmit.nextFocusUpId)
        assertEquals(btnCancel.id, btnSubmit.nextFocusDownId)
        assertEquals(btnSubmit.id, btnCancel.nextFocusUpId)
        assertEquals(livInput.editText.id, btnCancel.nextFocusDownId)
        dialog.dismiss()
    }

    @Test fun keypadTextDialogUsesSavedTimeoutPreference() {
        val ctx = context()
        val prefs = ctx.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)

        prefs.edit().putLong("keypad_timeout_ms", 300L).commit()
        val fastDialog = KeypadTextDialog(ctx, "Fast") {}
        fastDialog.show()
        assertEquals(300L, fastDialog.engine!!.timeoutMs)
        fastDialog.dismiss()

        prefs.edit().putLong("keypad_timeout_ms", 900L).commit()
        val slowDialog = KeypadTextDialog(ctx, "Slow") {}
        slowDialog.show()
        assertEquals(900L, slowDialog.engine!!.timeoutMs)
        slowDialog.dismiss()

        prefs.edit().putLong("keypad_timeout_ms", 750L).commit()
        val fallbackDialog = KeypadTextDialog(ctx, "Fallback") {}
        fallbackDialog.show()
        assertEquals(500L, fallbackDialog.engine!!.timeoutMs)
        fallbackDialog.dismiss()
    }

    @Test fun initialLowerModeStartsInLowercaseAndTypesLowercaseText() {
        var submitted: String? = null
        val dialog = KeypadTextDialog(context(), "Email", initialMode = InputMode.LOWER) { submitted = it }
        dialog.show()

        assertEquals(InputMode.LOWER, dialog.engine!!.currentMode)
        repeat(2) {
            dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_2))
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2))
        }
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals("b", submitted)
    }

    @Test fun secretPromptDefaultsToLowercaseWithPasswordMaskingAndAllowsModeCycling() {
        var submitted: String? = null
        val dialog = KeypadTextDialog(context(), "Password", secret = true) { submitted = it }
        dialog.show()

        val livInput = dialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input)
        assertEquals(InputMode.LOWER, dialog.engine!!.currentMode)
        assertEquals("[#] abc", livInput.modeView.text.toString())
        assertEquals(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            livInput.editText.inputType,
        )
        assertEquals(1, livInput.editText.maxLines)

        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_2))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2))
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_POUND))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_POUND))
        assertEquals(InputMode.UPPER, dialog.engine!!.currentMode)
        assertEquals("[#] ABC", livInput.modeView.text.toString())

        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_3))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_3))
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals("aD", submitted)
    }

    @Test fun secretPromptHonorsExplicitInitialModeOverride() {
        var submitted: String? = null
        val dialog =
            KeypadTextDialog(
                context(),
                "Password",
                secret = true,
                initialMode = InputMode.UPPER,
            ) { submitted = it }
        dialog.show()

        val livInput = dialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input)
        assertEquals(InputMode.UPPER, dialog.engine!!.currentMode)
        assertEquals("[#] ABC", livInput.modeView.text.toString())

        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_2))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2))
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals("A", submitted)
    }

    @Test fun multilineDialogInsertsNewlinesOnCenterAndEnterAndSubmitsOnLeftSoftkey() {
        var submitted: String? = null
        val dialog =
            KeypadTextDialog(
                context(),
                "Comment",
                submitLabel = "Save",
                multiline = true,
            ) { submitted = it }
        dialog.show()

        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val btnSubmit = dialog.findViewById<Button>(R.id.btn_keypad_text_submit)

        assertEquals("Save", tvLeft.text.toString())
        assertEquals("Newline", tvCenter.text.toString())

        // Pending multi-tap 'B' is committed before Center inserts newline
        repeat(2) {
            dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_2))
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2))
        }
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(dialog.isShowing)

        // Enter also commits pending char and inserts newline
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_3))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_3))
        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_ENTER))
        assertTrue(dialog.isShowing)

        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_4))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_4))

        // Moving focus to submit button restores Center label to submitLabel
        assertTrue(btnSubmit.requestFocus())
        assertEquals("Save", tvCenter.text.toString())

        // Moving focus back to input restores Center label to Newline; LSK submits
        val input = dialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText
        assertTrue(input.requestFocus())
        assertEquals("Newline", tvCenter.text.toString())

        dialog.dispatchKeyEvent(key(KeyEvent.KEYCODE_SOFT_LEFT))
        assertFalse(dialog.isShowing)
        assertEquals("B\nD\nG", submitted)
    }

    @Test fun spoilersStayMaskedWithUtf16OffsetsAndMalformedEntitiesAreIgnored() {
        val message =
            MessageModel(
                1,
                2,
                "Sender",
                "👋 secret",
                "",
                false,
                formatting = listOf(MessageFormatting(3, 6, "spoiler"), MessageFormatting(Int.MAX_VALUE, 8, "bold")),
            )
        assertEquals("👋 ██████", MessageTextFormatter.format(message).toString())
        assertEquals("👋 secret", MessageTextFormatter.format(message, revealSpoilers = true).toString())
    }
}
