package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AddContactDialogTest {
    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
    }

    @Test
    fun testSoftkeysUpdateForEditTextAndButtonFocus() {
        val dialog = AddContactDialog(context) { _, _, _ -> }
        dialog.show()

        val etFirst = dialog.findViewById<LabeledInputView>(R.id.liv_contact_first_name).editText
        val btnSave = dialog.findViewById<Button>(R.id.btn_contact_save)
        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)

        etFirst.requestFocus()
        assertEquals("Clear", tvLeft.text.toString())
        assertEquals("Save", tvCenter.text.toString())
        assertEquals("Cancel", tvRight.text.toString())

        btnSave.requestFocus()
        assertEquals("", tvLeft.text.toString())
        assertEquals("Select", tvCenter.text.toString())
        assertEquals("Cancel", tvRight.text.toString())

        dialog.dismiss()
    }

    @Test
    fun testDpadFocusTraversalLinksAcrossAllControls() {
        val dialog = AddContactDialog(context) { _, _, _ -> }
        dialog.show()

        val etFirst = dialog.findViewById<LabeledInputView>(R.id.liv_contact_first_name).editText
        val etLast = dialog.findViewById<LabeledInputView>(R.id.liv_contact_last_name).editText
        val etPhone = dialog.findViewById<LabeledInputView>(R.id.liv_contact_phone).editText
        val btnSave = dialog.findViewById<Button>(R.id.btn_contact_save)
        val btnCancel = dialog.findViewById<Button>(R.id.btn_contact_cancel)

        assertEquals(R.id.btn_contact_cancel, etFirst.nextFocusUpId)
        assertEquals(R.id.liv_contact_last_name, etFirst.nextFocusDownId)
        assertEquals(R.id.liv_contact_first_name, etLast.nextFocusUpId)
        assertEquals(R.id.liv_contact_phone, etLast.nextFocusDownId)
        assertEquals(R.id.liv_contact_last_name, etPhone.nextFocusUpId)
        assertEquals(R.id.btn_contact_save, etPhone.nextFocusDownId)
        assertEquals(R.id.liv_contact_phone, btnSave.nextFocusUpId)
        assertEquals(R.id.btn_contact_cancel, btnSave.nextFocusDownId)
        assertEquals(R.id.btn_contact_save, btnCancel.nextFocusUpId)
        assertEquals(R.id.liv_contact_first_name, btnCancel.nextFocusDownId)

        dialog.dismiss()
    }

    @Test
    fun testMultiTapInputAndModeIndicator() {
        val accessibilityManager = context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)
        val shadowAm = org.robolectric.Shadows.shadowOf(accessibilityManager)
        shadowAm.setEnabled(true)

        val dialog = AddContactDialog(context) { _, _, _ -> }
        dialog.show()

        val livFirst = dialog.findViewById<LabeledInputView>(R.id.liv_contact_first_name)
        val livLast = dialog.findViewById<LabeledInputView>(R.id.liv_contact_last_name)
        val livPhone = dialog.findViewById<LabeledInputView>(R.id.liv_contact_phone)
        val btnSave = dialog.findViewById<Button>(R.id.btn_contact_save)
        val etFirst = livFirst.editText
        val etPhone = livPhone.editText

        val modeUpdates =
            shadowAm.sentAccessibilityEvents
                .filter { it.eventType == android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED }
                .mapNotNull { it.contentDescription?.toString() }
                .filter { it.startsWith("Input mode ") }
        assertTrue(
            "Opening AddContactDialog should emit at most one mode live-region update, got $modeUpdates",
            modeUpdates.size <= 1,
        )
        assertEquals(View.ACCESSIBILITY_LIVE_REGION_POLITE, livFirst.modeView.accessibilityLiveRegion)
        assertEquals("Input mode Abc", livFirst.modeView.contentDescription?.toString())
        assertEquals(null, livLast.modeView.contentDescription)
        assertEquals(null, livPhone.modeView.contentDescription)

        // Initially focused first-name field shows its own badge; other fields remain hidden
        assertEquals(View.VISIBLE, livFirst.modeView.visibility)
        assertEquals("[#] Abc", livFirst.modeView.text.toString())
        assertEquals(View.GONE, livLast.modeView.visibility)
        assertEquals(View.GONE, livPhone.modeView.visibility)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertEquals("A", etFirst.text.toString())
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertEquals("B", etFirst.text.toString())

        // Toggle mode with # updates only the focused field's badge
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_POUND)))
        assertEquals("[#] abc", livFirst.modeView.text.toString())
        assertEquals(View.GONE, livLast.modeView.visibility)

        // Phone field stays locked to NUMERIC mode and hides all mode badges
        etPhone.requestFocus()
        assertEquals(View.GONE, livFirst.modeView.visibility)
        assertEquals(View.GONE, livLast.modeView.visibility)
        assertEquals(View.GONE, livPhone.modeView.visibility)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_POUND)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_5)))
        assertEquals("5", etPhone.text.toString())

        // Focusing a text field restores its mode badge; moving to a button hides it
        etFirst.requestFocus()
        assertEquals(View.VISIBLE, livFirst.modeView.visibility)
        assertEquals("[#] abc", livFirst.modeView.text.toString())
        btnSave.requestFocus()
        assertEquals(View.GONE, livFirst.modeView.visibility)

        dialog.dismiss()
    }

    @Test
    fun testSoftLeftClearsFocusedFieldAndSoftRightDismisses() {
        val dialog = AddContactDialog(context) { _, _, _ -> }
        dialog.show()

        val etFirst = dialog.findViewById<LabeledInputView>(R.id.liv_contact_first_name).editText
        etFirst.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertEquals("A", etFirst.text.toString())

        // Left softkey clears focused field and commits pending input
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)))
        assertEquals("", etFirst.text.toString())
        assertFalse(dialog.hasPendingKeypadInput())

        // Right softkey commits and dismisses dialog
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_3)))
        assertTrue(dialog.hasPendingKeypadInput())
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)))
        assertFalse(dialog.hasPendingKeypadInput())
        assertFalse(dialog.isShowing)
    }

    @Test
    fun testEmptyRequiredFieldsShowErrorWithoutDismissing() {
        var saved = false
        val dialog = AddContactDialog(context) { _, _, _ -> saved = true }
        dialog.show()

        val etFirst = dialog.findViewById<LabeledInputView>(R.id.liv_contact_first_name).editText
        val etPhone = dialog.findViewById<LabeledInputView>(R.id.liv_contact_phone).editText
        val btnSave = dialog.findViewById<Button>(R.id.btn_contact_save)
        val tvError = dialog.findViewById<TextView>(R.id.tv_add_contact_error)

        // Both empty
        btnSave.performClick()
        assertEquals(View.VISIBLE, tvError.visibility)
        assertTrue(dialog.isShowing)
        assertFalse(saved)

        // First name present, phone empty
        etFirst.setText("Alice")
        btnSave.performClick()
        assertEquals(View.VISIBLE, tvError.visibility)
        assertTrue(dialog.isShowing)
        assertFalse(saved)

        // Phone present, first name empty
        etFirst.setText("")
        etPhone.setText("+15551234567")
        btnSave.performClick()
        assertEquals(View.VISIBLE, tvError.visibility)
        assertTrue(dialog.isShowing)
        assertFalse(saved)

        dialog.dismiss()
    }

    @Test
    fun testSubmitCommitsPendingKeypadInputAndInvokesCallback() {
        var savedFirst = ""
        var savedLast = ""
        var savedPhone = ""
        val dialog =
            AddContactDialog(context) { first, last, phone ->
                savedFirst = first
                savedLast = last
                savedPhone = phone
            }
        dialog.show()

        val etFirst = dialog.findViewById<LabeledInputView>(R.id.liv_contact_first_name).editText
        val etLast = dialog.findViewById<LabeledInputView>(R.id.liv_contact_last_name).editText
        val etPhone = dialog.findViewById<LabeledInputView>(R.id.liv_contact_phone).editText

        etPhone.setText(" +15551234567 ")
        etLast.setText("  Smith ")
        etFirst.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.hasPendingKeypadInput())

        // Submit via center softkey while a multi-tap char is still pending
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))

        assertFalse(dialog.hasPendingKeypadInput())
        assertFalse(dialog.isShowing)
        assertEquals("A", savedFirst)
        assertEquals("Smith", savedLast)
        assertEquals("+15551234567", savedPhone)
    }

    @Test
    fun testSubmitAllowsBlankOptionalLastName() {
        var savedFirst = ""
        var savedLast = "non-empty"
        var savedPhone = ""
        val dialog =
            AddContactDialog(context) { first, last, phone ->
                savedFirst = first
                savedLast = last
                savedPhone = phone
            }
        dialog.show()

        dialog.findViewById<LabeledInputView>(R.id.liv_contact_first_name).editText.setText("Bob")
        dialog.findViewById<LabeledInputView>(R.id.liv_contact_phone).editText.setText("+15559876543")
        dialog.findViewById<Button>(R.id.btn_contact_save).performClick()

        assertFalse(dialog.isShowing)
        assertEquals("Bob", savedFirst)
        assertEquals("", savedLast)
        assertEquals("+15559876543", savedPhone)
    }

    @Test
    fun testAddFromProfilePrefillsAndAllowsBlankPhone() {
        var savedFirst = ""
        var savedLast = ""
        var savedPhone = "unset"
        val dialog =
            AddContactDialog(
                context = context,
                mode = ContactDialogMode.ADD_FROM_PROFILE,
                initialFirstName = "Alice",
                initialLastName = "Wonder",
                initialPhoneNumber = "",
            ) { first, last, phone ->
                savedFirst = first
                savedLast = last
                savedPhone = phone
            }
        dialog.show()

        val tvTitle = dialog.findViewById<TextView>(R.id.tv_add_contact_title)
        val livFirst = dialog.findViewById<LabeledInputView>(R.id.liv_contact_first_name)
        val livLast = dialog.findViewById<LabeledInputView>(R.id.liv_contact_last_name)
        val livPhone = dialog.findViewById<LabeledInputView>(R.id.liv_contact_phone)
        val btnSave = dialog.findViewById<Button>(R.id.btn_contact_save)

        assertEquals(ContactDialogMode.ADD_FROM_PROFILE.title, tvTitle.text.toString())
        assertEquals(ContactDialogMode.ADD_FROM_PROFILE.saveLabel, btnSave.text.toString())
        assertEquals(ContactDialogMode.ADD_FROM_PROFILE.phoneLabel, livPhone.labelText.toString())
        assertEquals("Alice", livFirst.text)
        assertEquals("Wonder", livLast.text)
        assertEquals("", livPhone.text)

        btnSave.performClick()

        assertFalse(dialog.isShowing)
        assertEquals("Alice", savedFirst)
        assertEquals("Wonder", savedLast)
        assertEquals("", savedPhone)
    }

    @Test
    fun testEditContactModeRejectsBlankFirstNameAndAllowsBlankPhone() {
        var savedFirst = ""
        var savedLast = ""
        var savedPhone = "unset"
        val dialog =
            AddContactDialog(
                context = context,
                mode = ContactDialogMode.EDIT_CONTACT,
                initialFirstName = "Jane",
                initialLastName = "Doe",
                initialPhoneNumber = "",
            ) { first, last, phone ->
                savedFirst = first
                savedLast = last
                savedPhone = phone
            }
        dialog.show()

        val tvTitle = dialog.findViewById<TextView>(R.id.tv_add_contact_title)
        val etFirst = dialog.findViewById<LabeledInputView>(R.id.liv_contact_first_name).editText
        val btnSave = dialog.findViewById<Button>(R.id.btn_contact_save)
        val tvError = dialog.findViewById<TextView>(R.id.tv_add_contact_error)

        assertEquals(ContactDialogMode.EDIT_CONTACT.title, tvTitle.text.toString())
        assertEquals(ContactDialogMode.EDIT_CONTACT.saveLabel, btnSave.text.toString())

        // Blank first name is rejected even when phone is optional
        etFirst.setText("   ")
        btnSave.performClick()
        assertEquals(View.VISIBLE, tvError.visibility)
        assertEquals("First name is required", tvError.text.toString())
        assertTrue(dialog.isShowing)

        // Setting first name with blank phone succeeds
        etFirst.setText("Janet")
        btnSave.performClick()
        assertFalse(dialog.isShowing)
        assertEquals("Janet", savedFirst)
        assertEquals("Doe", savedLast)
        assertEquals("", savedPhone)
    }

    @Test
    fun testValidateContactInputRules() {
        assertEquals("First name and phone number required", AddContactDialog.validateContactInput("", "", requirePhone = true))
        assertEquals("First name is required", AddContactDialog.validateContactInput("", "+15551234567", requirePhone = true))
        assertEquals("Phone number is required", AddContactDialog.validateContactInput("Alice", "", requirePhone = true))
        assertEquals(null, AddContactDialog.validateContactInput("Alice", "+15551234567", requirePhone = true))

        assertEquals("First name is required", AddContactDialog.validateContactInput("", "", requirePhone = false))
        assertEquals(null, AddContactDialog.validateContactInput("Alice", "", requirePhone = false))
        assertEquals(null, AddContactDialog.validateContactInput("Alice", "+15551234567", requirePhone = false))
    }

    @Test
    fun testPhoneFieldZeroMultiTapCyclesToPlusAndCommitsBeforeNextDigit() {
        val dialog = AddContactDialog(context) { _, _, _ -> }
        dialog.show()

        val etPhone = dialog.findViewById<LabeledInputView>(R.id.liv_contact_phone).editText
        etPhone.requestFocus()

        // First press of 0 inserts '0' as pending multi-tap input
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0)))
        assertEquals("0", etPhone.text.toString())
        assertTrue(dialog.hasPendingKeypadInput())

        // Second press of 0 within timeout cycles '0' to '+'
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0)))
        assertEquals("+", etPhone.text.toString())
        assertTrue(dialog.hasPendingKeypadInput())

        // Pressing another digit commits '+' and appends the digit
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_1)))
        assertEquals("+1", etPhone.text.toString())
        assertFalse(dialog.hasPendingKeypadInput())

        // Pressing 0 once followed by another digit commits '0' before the next digit
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0)))
        assertEquals("+10", etPhone.text.toString())
        assertTrue(dialog.hasPendingKeypadInput())

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_5)))
        assertEquals("+105", etPhone.text.toString())
        assertFalse(dialog.hasPendingKeypadInput())

        dialog.dismiss()
    }

    @Test
    fun testSubmitViaDpadCenterCommitsPendingPhonePlusBeforeOnSave() {
        var savedFirst = ""
        var savedLast = ""
        var savedPhone = ""
        val dialog =
            AddContactDialog(context) { first, last, phone ->
                savedFirst = first
                savedLast = last
                savedPhone = phone
            }
        dialog.show()

        val etFirst = dialog.findViewById<LabeledInputView>(R.id.liv_contact_first_name).editText
        val etPhone = dialog.findViewById<LabeledInputView>(R.id.liv_contact_phone).editText
        etFirst.setText("Alice")

        etPhone.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0)))
        assertEquals("+", etPhone.text.toString())
        assertTrue(dialog.hasPendingKeypadInput())

        // Submit via center softkey while '+' is still pending
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))

        assertFalse(dialog.hasPendingKeypadInput())
        assertFalse(dialog.isShowing)
        assertEquals("Alice", savedFirst)
        assertEquals("", savedLast)
        assertEquals("+", savedPhone)
    }
}
