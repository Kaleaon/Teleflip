// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.input.InputMode
import com.teleflip.app.model.resolveForTest
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class TwoStepMenusTest {
    private fun createActivity(): AppCompatActivity {
        ApplicationProvider.getApplicationContext<Application>().setTheme(R.style.Theme_TeleFlip)
        return Robolectric.buildActivity(AppCompatActivity::class.java).setup().get().apply {
            setTheme(R.style.Theme_TeleFlip)
        }
    }

    private fun createMenus(
        activity: AppCompatActivity,
        handler: (TdApi.Function<*>, (TdApi.Object) -> Unit) -> Unit,
        toasts: MutableList<Pair<String, Boolean>>,
    ): TelegramFeatureMenus {
        val features = TelegramFeatures(handler)
        val manager = mock(TelegramManager::class.java)
        `when`(manager.features).thenReturn(features)
        `when`(manager.keypadTimeoutMs).thenReturn(500L)
        return TelegramFeatureMenus(
            activity = activity,
            manager = manager,
            notify = { msg, err -> toasts.add(msg to err) },
            openChat = {},
            openMessage = { _, _ -> },
            shareLocation = {},
            openBrowserUrl = {},
        )
    }

    private fun latestOptionsDialog(): OptionsMenuDialog {
        ShadowLooper.idleMainLooper()
        return ShadowDialog.getLatestDialog() as OptionsMenuDialog
    }

    private fun submitKeypadInput(text: String) {
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        val liv = dialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input)
        liv.editText.setText(text)
        dialog.findViewById<Button>(R.id.btn_keypad_text_submit).performClick()
        ShadowLooper.idleMainLooper()
    }

    private fun pressKey(
        dialog: OptionsMenuDialog,
        keyCode: Int,
    ) {
        dialog.onKeyDown(keyCode, KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        ShadowLooper.idleMainLooper()
    }

    private fun optionShortcutsAndTitles(dialog: OptionsMenuDialog): List<Pair<String, String>> {
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val adapter = rv.adapter!!
        return (0 until adapter.itemCount).map { index ->
            val holder = adapter.createViewHolder(rv, adapter.getItemViewType(index))
            adapter.bindViewHolder(holder, index)
            val shortcut = holder.itemView.findViewById<TextView>(R.id.tv_option_shortcut).text.toString()
            val label = holder.itemView.findViewById<TextView>(R.id.tv_option_label).text.toString()
            shortcut to label
        }
    }

    @Test
    fun buildHeaderDisplaysStatusHintAndRecoveryEmailStates() {
        val offState = TdApi.PasswordState(false, "", false, false, null, "", 0)
        assertEquals(
            "Two-step verification: Off\nRecovery email: Not set",
            TwoStepMenus.buildHeader(offState).resolveForTest(),
        )

        val verifiedState = TdApi.PasswordState(true, "Blue flip phone", true, false, null, "", 0)
        assertEquals(
            "Two-step verification: On\nHint: Blue flip phone\nRecovery email: Verified",
            TwoStepMenus.buildHeader(verifiedState).resolveForTest(),
        )

        val pendingState =
            TdApi.PasswordState(
                true,
                "Blue flip phone",
                false,
                false,
                TdApi.EmailAddressAuthenticationCodeInfo("j***@example.com", 6),
                "",
                0,
            )
        assertEquals(
            "Two-step verification: On\nHint: Blue flip phone\nRecovery email: Pending (j***@example.com)",
            TwoStepMenus.buildHeader(pendingState).resolveForTest(),
        )

        val resetEpoch = 1_700_000_000
        val resetDate =
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                .format(java.util.Date(resetEpoch * 1000L))
        val resetState = TdApi.PasswordState(true, "Blue flip phone", true, false, null, "", resetEpoch)
        assertEquals(
            "Two-step verification: On\nHint: Blue flip phone\nRecovery email: Verified\n" +
                "Password reset pending: takes effect $resetDate",
            TwoStepMenus.buildHeader(resetState).resolveForTest(),
        )

        val passportState = TdApi.PasswordState(true, "Blue flip phone", true, true, null, "", 0)
        assertEquals(
            "Two-step verification: On\nHint: Blue flip phone\nRecovery email: Verified\n" +
                "Passport data: Saved",
            TwoStepMenus.buildHeader(passportState).resolveForTest(),
        )

        val loginEmailState =
            TdApi.PasswordState(true, "Blue flip phone", true, false, null, "j***@example.com", 0)
        assertEquals(
            "Two-step verification: On\nHint: Blue flip phone\nRecovery email: Verified\n" +
                "Login email: j***@example.com",
            TwoStepMenus.buildHeader(loginEmailState).resolveForTest(),
        )
    }

    @Test
    fun pendingEmailStateShowsConsecutiveOptionsAndSupportsEnterResendCancel() {
        val activity = createActivity()
        val requests = mutableListOf<TdApi.Function<*>>()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val pendingState =
            TdApi.PasswordState(
                true,
                "Blue flip phone",
                false,
                false,
                TdApi.EmailAddressAuthenticationCodeInfo("j***@example.com", 6),
                "",
                0,
            )
        val menus =
            createMenus(
                activity,
                handler = { req, done ->
                    requests += req
                    when (req) {
                        is TdApi.GetPasswordState -> done(pendingState)
                        is TdApi.CheckRecoveryEmailAddressCode -> done(TdApi.PasswordState(true, "Blue flip phone", true, false, null, "", 0))
                        is TdApi.ResendRecoveryEmailAddressCode -> done(pendingState)
                        is TdApi.CancelRecoveryEmailAddressVerification -> done(TdApi.PasswordState(true, "Blue flip phone", false, false, null, "", 0))
                        else -> done(TdApi.Error(400, "UNEXPECTED"))
                    }
                },
                toasts = toasts,
            )

        menus.twoStep()
        val dialog = latestOptionsDialog()
        val title = dialog.findViewById<TextView>(R.id.tv_menu_title).text.toString()
        assertEquals(
            "Two-step verification: On\nHint: Blue flip phone\nRecovery email: Pending (j***@example.com)",
            title,
        )
        assertEquals(
            listOf(
                "1." to "Enter verification code",
                "2." to "Resend email code",
                "3." to "Cancel pending email",
                "4." to "Change password",
                "5." to "Disable two-step verification",
            ),
            optionShortcutsAndTitles(dialog),
        )
        val optionIds = menus.twoStepMenus.buildOptions(pendingState).map { it.id }
        assertEquals(listOf(1, 2, 3, 4, 5), optionIds)

        // Press 2 to resend code -> sends ResendRecoveryEmailAddressCode and reopens menu
        pressKey(dialog, KeyEvent.KEYCODE_2)
        assertTrue(requests.last() is TdApi.ResendRecoveryEmailAddressCode)
        assertTrue(toasts.any { it.first == "Verification code resent" && !it.second })

        // Press 1 on reopened menu to enter verification code
        val reopened = latestOptionsDialog()
        pressKey(reopened, KeyEvent.KEYCODE_1)
        submitKeypadInput("654321")
        val checkReq = requests.last() as TdApi.CheckRecoveryEmailAddressCode
        assertEquals("654321", checkReq.code)
        assertTrue(toasts.any { it.first == "Recovery email verified" && !it.second })

        // Reopen and press 3 to cancel pending email (confirm option 2)
        menus.twoStep()
        pressKey(latestOptionsDialog(), KeyEvent.KEYCODE_3)
        pressKey(latestOptionsDialog(), KeyEvent.KEYCODE_2)
        assertTrue(requests.last() is TdApi.CancelRecoveryEmailAddressVerification)
    }

    @Test
    fun initialSetupWithRecoveryEmailSendsSetPasswordAndOpensVerificationMenu() {
        val activity = createActivity()
        val requests = mutableListOf<TdApi.Function<*>>()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val offState = TdApi.PasswordState(false, "", false, false, null, "", 0)
        val pendingAfterSetup =
            TdApi.PasswordState(
                true,
                "My hint",
                false,
                false,
                TdApi.EmailAddressAuthenticationCodeInfo("a***@example.com", 6),
                "",
                0,
            )
        val menus =
            createMenus(
                activity,
                handler = { req, done ->
                    requests += req
                    when (req) {
                        is TdApi.GetPasswordState -> done(offState)
                        is TdApi.SetPassword -> done(pendingAfterSetup)
                        else -> done(TdApi.Error(400, "UNEXPECTED"))
                    }
                },
                toasts = toasts,
            )

        menus.twoStep()
        val dialog = latestOptionsDialog()
        assertEquals(listOf("1." to "Set password"), optionShortcutsAndTitles(dialog))

        pressKey(dialog, KeyEvent.KEYCODE_1)
        submitKeypadInput("topsecret")
        submitKeypadInput("topsecret")
        submitKeypadInput("My hint")
        submitKeypadInput("alice@example.com")

        val setReq = requests.filterIsInstance<TdApi.SetPassword>().single()
        assertEquals("", setReq.oldPassword)
        assertEquals("topsecret", setReq.newPassword)
        assertEquals("My hint", setReq.newHint)
        assertTrue(setReq.setRecoveryEmailAddress)
        assertEquals("alice@example.com", setReq.newRecoveryEmailAddress)

        val verificationMenu = latestOptionsDialog()
        assertEquals(
            listOf(
                "1." to "Enter verification code",
                "2." to "Resend email code",
                "3." to "Cancel pending email",
                "4." to "Change password",
                "5." to "Disable two-step verification",
            ),
            optionShortcutsAndTitles(verificationMenu),
        )
    }

    @Test
    fun initialSetupSkippingRecoveryEmailShowsPromptDialogWarning() {
        val activity = createActivity()
        val requests = mutableListOf<TdApi.Function<*>>()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val offState = TdApi.PasswordState(false, "", false, false, null, "", 0)
        val menus =
            createMenus(
                activity,
                handler = { req, done ->
                    requests += req
                    when (req) {
                        is TdApi.GetPasswordState -> done(offState)
                        is TdApi.SetPassword -> done(TdApi.PasswordState(true, "My hint", false, false, null, "", 0))
                        else -> done(TdApi.Error(400, "UNEXPECTED"))
                    }
                },
                toasts = toasts,
            )

        menus.twoStep()
        pressKey(latestOptionsDialog(), KeyEvent.KEYCODE_1)
        submitKeypadInput("topsecret")
        submitKeypadInput("topsecret")
        submitKeypadInput("My hint")
        submitKeypadInput("")

        val warning = ShadowDialog.getLatestDialog() as? PromptDialog
        assertNotNull(warning)
        val message = warning!!.findViewById<TextView>(R.id.tv_prompt_message).text.toString()
        assertTrue(message.contains("lock you out", ignoreCase = true))

        warning.findViewById<Button>(R.id.btn_prompt_positive).performClick()
        ShadowLooper.idleMainLooper()

        val setReq = requests.filterIsInstance<TdApi.SetPassword>().single()
        assertFalse(setReq.setRecoveryEmailAddress)
        assertEquals("", setReq.newRecoveryEmailAddress)
        assertTrue(toasts.any { it.first == "Two-step password updated" && !it.second })
    }

    @Test
    fun changePasswordPreservesRecoveryEmailAndForgotPasswordRecovers() {
        val activity = createActivity()
        val requests = mutableListOf<TdApi.Function<*>>()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val verifiedState = TdApi.PasswordState(true, "Saved hint", true, false, null, "", 0)
        val menus =
            createMenus(
                activity,
                handler = { req, done ->
                    requests += req
                    when (req) {
                        is TdApi.GetPasswordState -> done(verifiedState)
                        is TdApi.SetPassword -> done(verifiedState)
                        is TdApi.RequestPasswordRecovery -> done(TdApi.EmailAddressAuthenticationCodeInfo("j***@example.com", 6))
                        is TdApi.RecoverPassword -> done(verifiedState)
                        else -> done(TdApi.Error(400, "UNEXPECTED"))
                    }
                },
                toasts = toasts,
            )

        menus.twoStep()
        val menuDialog = latestOptionsDialog()
        assertEquals(
            listOf(
                "1." to "Change password",
                "2." to "Change recovery email",
                "3." to "Forgot password",
                "4." to "Disable two-step verification",
            ),
            optionShortcutsAndTitles(menuDialog),
        )

        // Option 1: Change password -> setRecoveryEmailAddress must be false
        pressKey(menuDialog, KeyEvent.KEYCODE_1)
        submitKeypadInput("oldpass")
        submitKeypadInput("newpass")
        submitKeypadInput("newpass")
        submitKeypadInput("newhint")

        val setReq = requests.filterIsInstance<TdApi.SetPassword>().single()
        assertEquals("oldpass", setReq.oldPassword)
        assertEquals("newpass", setReq.newPassword)
        assertFalse(setReq.setRecoveryEmailAddress)

        // Reopen and pick Option 3: Forgot password
        menus.twoStep()
        pressKey(latestOptionsDialog(), KeyEvent.KEYCODE_3)
        // Confirm sending recovery code (option 2)
        pressKey(latestOptionsDialog(), KeyEvent.KEYCODE_2)
        assertTrue(requests.any { it is TdApi.RequestPasswordRecovery })

        submitKeypadInput("998877")
        submitKeypadInput("resetpass")
        submitKeypadInput("resetpass")
        submitKeypadInput("resethint")

        val recoverReq = requests.filterIsInstance<TdApi.RecoverPassword>().single()
        assertEquals("998877", recoverReq.recoveryCode)
        assertEquals("resetpass", recoverReq.newPassword)
        assertEquals("resethint", recoverReq.newHint)
        assertTrue(toasts.any { it.first == "Two-step password reset" && !it.second })
    }

    @Test
    fun passwordAndRecoveryEmailPromptsStartInLowercaseWhileHintStaysCapFirst() {
        val activity = createActivity()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val offState = TdApi.PasswordState(false, "", false, false, null, "", 0)
        val verifiedState = TdApi.PasswordState(true, "Hint", true, false, null, "", 0)
        var currentState = offState
        val menus =
            createMenus(
                activity,
                handler = { req, done ->
                    when (req) {
                        is TdApi.GetPasswordState -> done(currentState)
                        is TdApi.SetPassword -> done(verifiedState)
                        is TdApi.SetRecoveryEmailAddress -> done(verifiedState)
                        else -> done(TdApi.Error(400, "UNEXPECTED"))
                    }
                },
                toasts = toasts,
            )

        // Initial setup: new password (LOWER) -> repeat password (LOWER) -> hint (CAP_FIRST) -> recovery email (LOWER)
        menus.twoStep()
        pressKey(latestOptionsDialog(), KeyEvent.KEYCODE_1)

        val newPassDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        assertEquals(InputMode.LOWER, newPassDialog.engine!!.currentMode)
        submitKeypadInput("topsecret")

        val repeatPassDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        assertEquals(InputMode.LOWER, repeatPassDialog.engine!!.currentMode)
        submitKeypadInput("topsecret")

        val hintDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        assertEquals(InputMode.CAP_FIRST, hintDialog.engine!!.currentMode)
        submitKeypadInput("My hint")

        val initialEmailDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        assertEquals(InputMode.LOWER, initialEmailDialog.engine!!.currentMode)
        submitKeypadInput("alice@example.com")

        // Change recovery email flow: current password (LOWER) -> recovery email address (LOWER)
        currentState = verifiedState
        menus.twoStep()
        pressKey(latestOptionsDialog(), KeyEvent.KEYCODE_2)

        val currentPassDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        assertEquals(InputMode.LOWER, currentPassDialog.engine!!.currentMode)
        submitKeypadInput("topsecret")

        val changeEmailDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        assertEquals(InputMode.LOWER, changeEmailDialog.engine!!.currentMode)
        changeEmailDialog.dismiss()
    }
}
