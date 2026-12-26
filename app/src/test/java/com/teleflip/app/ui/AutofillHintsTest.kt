// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.content.ContextWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.autofill.AutofillManager
import android.webkit.HttpAuthHandler
import android.widget.Button
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.browser.BrowserHttpAuthController
import com.teleflip.app.model.ChatModel
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class AutofillHintsTest {
    private fun createActivity(): AppCompatActivity {
        ApplicationProvider.getApplicationContext<Application>().setTheme(R.style.Theme_TeleFlip)
        return Robolectric.buildActivity(AppCompatActivity::class.java).setup().get().apply {
            setTheme(R.style.Theme_TeleFlip)
        }
    }

    private fun latestKeypadDialog(): KeypadTextDialog {
        ShadowLooper.idleMainLooper()
        return ShadowDialog.getLatestDialog() as KeypadTextDialog
    }

    private fun submitLatestKeypadDialog(value: String) {
        val dialog = latestKeypadDialog()
        val liv = dialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input)
        liv.editText.setText(value)
        dialog.findViewById<Button>(R.id.btn_keypad_text_submit).performClick()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun autofillPurposeMapsToStandardAndroidHintTokens() {
        assertEquals(View.AUTOFILL_HINT_PHONE, AutofillPurpose.PHONE.hint)
        assertEquals(View.AUTOFILL_HINT_EMAIL_ADDRESS, AutofillPurpose.EMAIL_ADDRESS.hint)
        assertEquals(View.AUTOFILL_HINT_USERNAME, AutofillPurpose.USERNAME.hint)
        assertEquals(View.AUTOFILL_HINT_PASSWORD, AutofillPurpose.PASSWORD.hint)
        assertEquals("newPassword", AutofillPurpose.NEW_PASSWORD.hint)
        assertEquals("personGivenName", AutofillPurpose.GIVEN_NAME.hint)
        assertEquals("personFamilyName", AutofillPurpose.FAMILY_NAME.hint)
        assertEquals("smsOTPCode", AutofillPurpose.SMS_OTP.hint)
        assertEquals("emailOTPCode", AutofillPurpose.EMAIL_OTP.hint)

        assertNull(AutofillPurpose.fromAttrValue(0))
        AutofillPurpose.entries.forEach { purpose ->
            assertEquals(purpose, AutofillPurpose.fromAttrValue(purpose.attrValue))
        }
    }

    @Test
    fun labeledInputViewSetsSwitchesAndClearsAutofillPurpose() {
        val activity = createActivity()
        val liv = LabeledInputView(activity)

        assertNull(liv.editText.autofillHints)

        liv.setAutofillPurpose(AutofillPurpose.PHONE)
        assertArrayEquals(arrayOf(View.AUTOFILL_HINT_PHONE), liv.editText.autofillHints)
        assertEquals(View.IMPORTANT_FOR_AUTOFILL_YES, liv.editText.importantForAutofill)

        liv.setAutofillPurpose(AutofillPurpose.PASSWORD)
        assertArrayEquals(arrayOf(View.AUTOFILL_HINT_PASSWORD), liv.editText.autofillHints)
        assertEquals(View.IMPORTANT_FOR_AUTOFILL_YES, liv.editText.importantForAutofill)

        liv.setAutofillPurpose(null)
        assertNull(liv.editText.autofillHints)
        assertEquals(View.IMPORTANT_FOR_AUTOFILL_AUTO, liv.editText.importantForAutofill)
    }

    @Test
    fun labeledInputViewNotifiesAutofillManagerWhenAttachedHintChanges() {
        val activity = createActivity()
        val mockAutofillManager = mock(AutofillManager::class.java)
        `when`(mockAutofillManager.isEnabled).thenReturn(true)

        val wrappedContext =
            object : ContextWrapper(activity) {
                override fun getSystemService(name: String): Any? =
                    if (name == getSystemServiceName(AutofillManager::class.java)) {
                        mockAutofillManager
                    } else {
                        super.getSystemService(name)
                    }
            }
        val liv = LabeledInputView(wrappedContext)
        val container = FrameLayout(activity)
        activity.setContentView(container)

        // Setting before attach should not notify AutofillManager.
        liv.setAutofillPurpose(AutofillPurpose.PHONE)
        verify(mockAutofillManager, never()).cancel()

        container.addView(liv)
        liv.requestFocus()
        liv.setAutofillPurpose(AutofillPurpose.PASSWORD)

        verify(mockAutofillManager).cancel()
        verify(mockAutofillManager).notifyViewEntered(liv.editText)
    }

    @Test
    fun keypadTextDialogAppliesOptionalAutofillPurpose() {
        val activity = createActivity()

        val defaultDialog = KeypadTextDialog(activity, title = "Note") {}
        defaultDialog.show()
        val defaultInput = defaultDialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input)
        assertNull(defaultInput.editText.autofillHints)
        defaultDialog.dismiss()

        val passwordDialog =
            KeypadTextDialog(
                activity,
                title = "Password",
                secret = true,
                autofillPurpose = AutofillPurpose.PASSWORD,
            ) {}
        passwordDialog.show()
        val passwordInput = passwordDialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input)
        assertArrayEquals(arrayOf(View.AUTOFILL_HINT_PASSWORD), passwordInput.editText.autofillHints)
        assertEquals(View.IMPORTANT_FOR_AUTOFILL_YES, passwordInput.editText.importantForAutofill)
        passwordDialog.dismiss()
    }

    @Test
    fun staticXmlLayoutsExposeExpectedHintsAndOmitNonPersonalFields() {
        val activity = createActivity()
        val inflater = LayoutInflater.from(activity)

        val loginView = inflater.inflate(R.layout.view_login, null)
        val regFirst = loginView.findViewById<LabeledInputView>(R.id.liv_register_first_name)
        val regLast = loginView.findViewById<LabeledInputView>(R.id.liv_register_last_name)
        assertArrayEquals(arrayOf("personGivenName"), regFirst.editText.autofillHints)
        assertArrayEquals(arrayOf("personFamilyName"), regLast.editText.autofillHints)

        val profileView = inflater.inflate(R.layout.dialog_edit_profile, null)
        assertArrayEquals(
            arrayOf("personGivenName"),
            profileView.findViewById<LabeledInputView>(R.id.liv_edit_profile_first_name).editText.autofillHints,
        )
        assertArrayEquals(
            arrayOf("personFamilyName"),
            profileView.findViewById<LabeledInputView>(R.id.liv_edit_profile_last_name).editText.autofillHints,
        )
        assertArrayEquals(
            arrayOf(View.AUTOFILL_HINT_USERNAME),
            profileView.findViewById<LabeledInputView>(R.id.liv_edit_profile_username).editText.autofillHints,
        )
        assertNull(
            profileView.findViewById<LabeledInputView>(R.id.liv_edit_profile_bio).editText.autofillHints,
        )

        val proxyView = inflater.inflate(R.layout.dialog_proxy_settings, null)
        assertArrayEquals(
            arrayOf(View.AUTOFILL_HINT_USERNAME),
            proxyView.findViewById<LabeledInputView>(R.id.liv_proxy_username).editText.autofillHints,
        )
        assertArrayEquals(
            arrayOf(View.AUTOFILL_HINT_PASSWORD),
            proxyView.findViewById<LabeledInputView>(R.id.liv_proxy_password).editText.autofillHints,
        )

        val mcpView = inflater.inflate(R.layout.dialog_mcp_settings, null)
        assertArrayEquals(
            arrayOf(View.AUTOFILL_HINT_PASSWORD),
            mcpView.findViewById<LabeledInputView>(R.id.liv_mcp_token).editText.autofillHints,
        )

        // F107 guardrails: non-personal forms must not declare user autofill hints.
        val addContactView = inflater.inflate(R.layout.dialog_add_contact, null)
        assertNull(addContactView.findViewById<LabeledInputView>(R.id.liv_contact_first_name).editText.autofillHints)
        assertNull(addContactView.findViewById<LabeledInputView>(R.id.liv_contact_last_name).editText.autofillHints)
        assertNull(addContactView.findViewById<LabeledInputView>(R.id.liv_contact_phone).editText.autofillHints)

        val newChatView = inflater.inflate(R.layout.dialog_new_chat, null)
        assertNull(newChatView.findViewById<LabeledInputView>(R.id.liv_new_chat_input).editText.autofillHints)
    }

    @Test
    fun loginStateTransitionsUpdateAutofillHintsAcrossAllAuthSteps() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        PasscodeManager.disablePasscode(context)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        fun renderAndAssert(
            state: AuthState,
            expectedHint: String?,
        ) {
            activity.telegramManager.setAuthStateForTesting(state)
            ShadowLooper.idleMainLooper()
            val liv = activity.findViewById<LabeledInputView>(R.id.liv_login_input)
            if (expectedHint == null) {
                assertNull(liv.editText.autofillHints)
            } else {
                assertArrayEquals(arrayOf(expectedHint), liv.editText.autofillHints)
                assertEquals(View.IMPORTANT_FOR_AUTOFILL_YES, liv.editText.importantForAutofill)
            }
        }

        renderAndAssert(AuthState.WaitPhoneNumber(), View.AUTOFILL_HINT_PHONE)
        renderAndAssert(AuthState.WaitCode(isAlphanumeric = false), "smsOTPCode")
        renderAndAssert(AuthState.WaitCode(isAlphanumeric = true), "smsOTPCode")
        renderAndAssert(AuthState.WaitEmailAddress(), View.AUTOFILL_HINT_EMAIL_ADDRESS)
        renderAndAssert(AuthState.WaitEmailCode(), "emailOTPCode")
        renderAndAssert(AuthState.WaitPassword(), View.AUTOFILL_HINT_PASSWORD)
        renderAndAssert(AuthState.WaitPasswordRecoveryCode(), "emailOTPCode")
        renderAndAssert(AuthState.WaitOtherDeviceConfirmation("tg://login?token=abc"), null)
        renderAndAssert(AuthState.Error("Temporary error"), null)

        activity.telegramManager.setAuthStateForTesting(AuthState.WaitRegistration())
        ShadowLooper.idleMainLooper()
        val livFirst = activity.findViewById<LabeledInputView>(R.id.liv_register_first_name)
        val livLast = activity.findViewById<LabeledInputView>(R.id.liv_register_last_name)
        assertArrayEquals(arrayOf("personGivenName"), livFirst.editText.autofillHints)
        assertArrayEquals(arrayOf("personFamilyName"), livLast.editText.autofillHints)
        assertNull(activity.findViewById<LabeledInputView>(R.id.liv_login_input).editText.autofillHints)

        controller.pause().stop().destroy()
    }

    @Test
    fun twoStepMenusAssignHintsAndKeepPasswordHintUnset() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        `when`(manager.keypadTimeoutMs).thenReturn(500L)
        val features =
            TelegramFeatures { req, done ->
                when (req) {
                    is TdApi.SetPassword -> done(TdApi.PasswordState(true, "hint", true, false, null, "", 0))
                    is TdApi.CheckRecoveryEmailAddressCode ->
                        done(TdApi.PasswordState(true, "hint", true, false, null, "", 0))
                    is TdApi.RequestPasswordRecovery ->
                        done(TdApi.EmailAddressAuthenticationCodeInfo("a***@example.com", 6))
                    else -> done(TdApi.Ok())
                }
            }
        var latestOptions: List<MenuOption> = emptyList()
        val menus =
            TwoStepMenus(
                activity = activity,
                manager = manager,
                api = { features },
                menu = { _, options -> latestOptions = options },
                confirm = { _, _, onConfirm -> onConfirm() },
                notify = { _, _ -> },
            )

        // Initial password setup: new password -> repeat password -> password hint (null) -> recovery email.
        menus.showMenu(TdApi.PasswordState(false, "", false, false, null, "", 0))
        latestOptions.first { it.title == "Set password" }.action()
        assertArrayEquals(
            arrayOf("newPassword"),
            latestKeypadDialog().findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.autofillHints,
        )
        submitLatestKeypadDialog("secret123")

        assertArrayEquals(
            arrayOf("newPassword"),
            latestKeypadDialog().findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.autofillHints,
        )
        submitLatestKeypadDialog("secret123")

        // Password hint must remain free of autofill hints (F107).
        assertNull(
            latestKeypadDialog().findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.autofillHints,
        )
        submitLatestKeypadDialog("my hint")

        assertArrayEquals(
            arrayOf(View.AUTOFILL_HINT_EMAIL_ADDRESS),
            latestKeypadDialog().findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.autofillHints,
        )
        submitLatestKeypadDialog("user@example.com")

        // Change password starts with current password (PASSWORD).
        menus.showMenu(TdApi.PasswordState(true, "my hint", true, false, null, "", 0))
        latestOptions.first { it.title == "Change password" }.action()
        assertArrayEquals(
            arrayOf(View.AUTOFILL_HINT_PASSWORD),
            latestKeypadDialog().findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.autofillHints,
        )
        latestKeypadDialog().dismiss()

        // Pending recovery email verification code uses EMAIL_OTP.
        val pendingState =
            TdApi.PasswordState(
                true,
                "my hint",
                false,
                false,
                TdApi.EmailAddressAuthenticationCodeInfo("a***@example.com", 6),
                "",
                0,
            )
        menus.showMenu(pendingState)
        latestOptions.first { it.title == "Enter verification code" }.action()
        assertArrayEquals(
            arrayOf("emailOTPCode"),
            latestKeypadDialog().findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.autofillHints,
        )
        latestKeypadDialog().dismiss()

        // Forgot password recovery code uses EMAIL_OTP.
        menus.showMenu(TdApi.PasswordState(true, "my hint", true, false, null, "", 0))
        latestOptions.first { it.title == "Forgot password" }.action()
        assertArrayEquals(
            arrayOf("emailOTPCode"),
            latestKeypadDialog().findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.autofillHints,
        )
        latestKeypadDialog().dismiss()
    }

    @Test
    fun contactsProfileChangePhonePromptsExposePhoneAndSmsOtpHints() {
        val activity = createActivity()
        val manager = mock(TelegramManager::class.java)
        `when`(manager.authState).thenReturn(MutableStateFlow<AuthState>(AuthState.Ready))
        `when`(manager.currentUser).thenReturn(MutableStateFlow(null))
        `when`(manager.keypadTimeoutMs).thenReturn(500L)
        doAnswer { inv ->
            val cb = inv.getArgument<(Boolean, String?) -> Unit>(1)
            cb(true, null)
            Unit
        }.`when`(manager).startChangePhoneNumber(anyNonNull(), anyNonNull())

        val dialogs =
            ContactsProfileDialogs(
                activity = activity,
                telegramManager = manager,
                notify = { _, _ -> },
                commitInputEngines = {},
                host =
                    object : ContactsProfileHost {
                        override fun openConversation(chat: ChatModel) = Unit

                        override fun launchProfilePhotoPicker(): Boolean = false

                        override fun refreshSettingsScreenIfShowing() = Unit
                    },
            )

        dialogs.showChangePhoneFlow()
        ShadowLooper.idleMainLooper()
        (ShadowDialog.getLatestDialog() as PromptDialog)
            .findViewById<Button>(R.id.btn_prompt_positive)
            .performClick()
        ShadowLooper.idleMainLooper()

        assertArrayEquals(
            arrayOf(View.AUTOFILL_HINT_PHONE),
            latestKeypadDialog().findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.autofillHints,
        )
        submitLatestKeypadDialog("15551234567")

        (ShadowDialog.getLatestDialog() as PromptDialog)
            .findViewById<Button>(R.id.btn_prompt_positive)
            .performClick()
        ShadowLooper.idleMainLooper()

        assertArrayEquals(
            arrayOf("smsOTPCode"),
            latestKeypadDialog().findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.autofillHints,
        )
        latestKeypadDialog().dismiss()
    }

    @Test
    fun browserHttpAuthControllerAssignsUsernameAndPasswordHints() {
        val activity = createActivity()
        val controller = BrowserHttpAuthController(activity)
        val handler = mock(HttpAuthHandler::class.java)

        controller.onReceivedHttpAuthRequest(handler, "router.local", "Admin")
        assertArrayEquals(
            arrayOf(View.AUTOFILL_HINT_USERNAME),
            latestKeypadDialog().findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.autofillHints,
        )
        submitLatestKeypadDialog("admin")

        assertArrayEquals(
            arrayOf(View.AUTOFILL_HINT_PASSWORD),
            latestKeypadDialog().findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText.autofillHints,
        )
        submitLatestKeypadDialog("s3cr3t")
        verify(handler).proceed("admin", "s3cr3t")
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyNonNull(): T {
        any<T>()
        return null as T
    }
}
