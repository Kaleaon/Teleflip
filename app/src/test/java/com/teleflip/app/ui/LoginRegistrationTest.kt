package com.teleflip.app.ui

import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class LoginRegistrationTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PasscodeManager.disablePasscode(context)
    }

    private fun setAuthState(
        activity: MainActivity,
        state: AuthState,
    ) {
        activity.telegramManager.setAuthStateForTesting(state)
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun testWaitRegistrationRevealsNameFieldsAndTermsOfService() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        setAuthState(
            activity,
            AuthState.WaitRegistration(
                termsOfServiceText = "Welcome to Telegram Terms.",
                minUserAge = 16,
                showTermsPopup = false,
            ),
        )

        val livLoginInput = activity.findViewById<LabeledInputView>(R.id.liv_login_input)
        val regContainer = activity.findViewById<View>(R.id.layout_registration_container)
        val livFirstName = activity.findViewById<LabeledInputView>(R.id.liv_register_first_name)
        val livLastName = activity.findViewById<LabeledInputView>(R.id.liv_register_last_name)
        val tvTerms = activity.findViewById<TextView>(R.id.tv_register_terms)
        val btnSubmit = activity.findViewById<Button>(R.id.btn_login_submit)

        assertEquals(View.GONE, livLoginInput.visibility)
        assertEquals(View.VISIBLE, regContainer.visibility)
        assertNotNull(livFirstName)
        assertNotNull(livLastName)
        assertEquals(View.VISIBLE, tvTerms.visibility)
        assertTrue(tvTerms.text.toString().contains("Welcome to Telegram Terms."))
        assertTrue(tvTerms.text.toString().contains("16"))
        assertEquals("Register", btnSubmit.text.toString())
        assertTrue("First name field should receive initial focus", livFirstName.editText.hasFocus())
    }

    @Test
    fun testPhysicalKeypadTypesIntoFirstAndLastNameFieldsAndFocusChainTraversesControls() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        setAuthState(activity, AuthState.WaitRegistration())

        val livFirstName = activity.findViewById<LabeledInputView>(R.id.liv_register_first_name)
        val livLastName = activity.findViewById<LabeledInputView>(R.id.liv_register_last_name)
        val btnSubmit = activity.findViewById<Button>(R.id.btn_login_submit)

        // Verify focus chain between first name, last name, and submit button
        assertEquals(livLastName.editText.id, livFirstName.editText.nextFocusDownId)
        assertEquals(livFirstName.editText.id, livLastName.editText.nextFocusUpId)
        assertEquals(R.id.btn_login_submit, livLastName.editText.nextFocusDownId)
        assertEquals(livLastName.editText.id, btnSubmit.nextFocusUpId)

        // Type via physical keypad in first name field (KEYCODE_2 -> 'A' in CAP_FIRST mode)
        livFirstName.editText.requestFocus()
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        assertEquals("A", livFirstName.text)

        // Move focus to last name field and type via physical keypad (KEYCODE_3 -> 'D' in CAP_FIRST mode)
        livLastName.editText.requestFocus()
        assertTrue(livLastName.editText.hasFocus())
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        assertEquals("D", livLastName.text)
    }

    @Test
    fun testEmptyFirstNameShowsValidationWarningAndBlocksSubmission() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        setAuthState(activity, AuthState.WaitRegistration())

        val livFirstName = activity.findViewById<LabeledInputView>(R.id.liv_register_first_name)
        val tvStatus = activity.findViewById<TextView>(R.id.tv_login_status)
        val btnSubmit = activity.findViewById<Button>(R.id.btn_login_submit)

        livFirstName.text = "   "
        btnSubmit.performClick()
        ShadowLooper.idleMainLooper()

        assertFalse("Should not start auth query when first name is empty", activity.telegramManager.isAuthQueryInProgress)
        assertTrue("First name field should show error", livFirstName.errorText?.contains("first name", ignoreCase = true) == true)
        assertTrue("Status banner should announce warning", tvStatus.text.toString().contains("first name", ignoreCase = true))
    }

    @Test
    fun testShowTermsPopupDisplaysAcceptanceDialogBeforeRegistering() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.window.callback?.onWindowFocusChanged(true)

        setAuthState(
            activity,
            AuthState.WaitRegistration(
                termsOfServiceText = "Please accept these terms.",
                minUserAge = 16,
                showTermsPopup = true,
            ),
        )

        val livFirstName = activity.findViewById<LabeledInputView>(R.id.liv_register_first_name)
        val btnSubmit = activity.findViewById<Button>(R.id.btn_login_submit)

        livFirstName.text = "Alice"
        btnSubmit.performClick()
        ShadowLooper.idleMainLooper()

        val dialog = ShadowAlertDialog.getLatestDialog() as? PromptDialog
        assertNotNull("Terms of Service confirmation PromptDialog should be shown", dialog)
        assertTrue("Dialog should be showing", dialog!!.isShowing)
        assertEquals("Accept & Register", dialog.findViewById<Button>(R.id.btn_prompt_positive).text.toString())
        assertEquals("Cancel", dialog.findViewById<Button>(R.id.btn_prompt_negative).text.toString())
        assertEquals("Accept & Register", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("Cancel", dialog.findViewById<TextView>(R.id.tv_softkey_right).text.toString())
    }
}
