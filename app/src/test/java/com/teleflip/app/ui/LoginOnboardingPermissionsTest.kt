package com.teleflip.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
class LoginOnboardingPermissionsTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PasscodeManager.disablePasscode(context)
        TelegramManager.getInstance(context).setAuthStateForTesting(AuthState.WaitPhoneNumber(null))
    }

    @After
    fun tearDown() {
        TelegramManager.getInstance(context).setAuthStateForTesting(AuthState.WaitPhoneNumber(null))
    }

    @Suppress("UNCHECKED_CAST")
    private fun extractMenuOptions(dialog: OptionsMenuDialog): List<MenuOption> {
        val field = OptionsMenuDialog::class.java.getDeclaredField("options")
        field.isAccessible = true
        return field.get(dialog) as List<MenuOption>
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.TIRAMISU])
    fun coldLaunchRequestsZeroRuntimePermissionsBeforeSignIn() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.telegramManager.setAuthStateForTesting(AuthState.WaitPhoneNumber(null))
        ShadowLooper.idleMainLooper()

        val lastRequest = shadowOf(activity).lastRequestedPermission
        assertNull("Cold launch must not request any runtime permissions before sign-in", lastRequest)
    }

    @Test
    fun loginScreenShowsOnlyPrimaryPhoneControlsAndOptionsMenuExposesSetupActions() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.telegramManager.setAuthStateForTesting(AuthState.WaitPhoneNumber(null))
        ShadowLooper.idleMainLooper()

        assertEquals(View.VISIBLE, activity.findViewById<Button>(R.id.btn_login_country).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.liv_login_input).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<Button>(R.id.btn_login_submit).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<Button>(R.id.btn_qr_login).visibility)
        assertEquals(View.GONE, activity.findViewById<Button>(R.id.btn_use_sim_number).visibility)

        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)
        assertEquals("Options", tvLeft.text.toString())
        tvLeft.performClick()
        ShadowLooper.idleMainLooper()

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Pressing Options softkey must open OptionsMenuDialog", dialog)
        val titles = extractMenuOptions(dialog!!).map { it.title }
        assertEquals(
            listOf("Use SIM Phone Number", "Proxy Settings", "API Credentials & Settings"),
            titles,
        )
        dialog.dismiss()
    }

    @Test
    fun useSimPhoneNumberRequestsTelephonyPermissionsOnDemand() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.telegramManager.setAuthStateForTesting(AuthState.WaitPhoneNumber(null))
        ShadowLooper.idleMainLooper()

        assertNull(shadowOf(activity).lastRequestedPermission)

        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)
        tvLeft.performClick()
        ShadowLooper.idleMainLooper()

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull(dialog)
        val simOption = extractMenuOptions(dialog!!).first { it.title == "Use SIM Phone Number" }
        dialog.dismiss()

        simOption.action()
        ShadowLooper.idleMainLooper()

        val request = shadowOf(activity).lastRequestedPermission
        assertNotNull("Selecting Use SIM Phone Number must request telephony permissions", request)
        val requested = request.requestedPermissions.toSet()
        assertEquals(
            setOf(
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.READ_PHONE_NUMBERS,
            ),
            requested,
        )
    }

    @Test
    fun leftSoftkeyUsesOptionsOnQrLoginAndPreservesSymbolsOnPasswordEmailRegistration() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)

        activity.telegramManager.setAuthStateForTesting(AuthState.WaitOtherDeviceConfirmation("tg://login?token=xyz"))
        ShadowLooper.idleMainLooper()
        assertEquals("Options", tvLeft.text.toString())

        activity.telegramManager.setAuthStateForTesting(AuthState.WaitPassword(hint = "hint"))
        ShadowLooper.idleMainLooper()
        assertEquals("Symbols", tvLeft.text.toString())

        activity.telegramManager.setAuthStateForTesting(AuthState.WaitEmailAddress())
        ShadowLooper.idleMainLooper()
        assertEquals("Symbols", tvLeft.text.toString())

        activity.telegramManager.setAuthStateForTesting(AuthState.WaitRegistration())
        ShadowLooper.idleMainLooper()
        assertEquals("Symbols", tvLeft.text.toString())
    }

    @Test
    @Config(sdk = [Build.VERSION_CODES.TIRAMISU])
    fun postNotificationsRequestedOnceAfterAuthReadyAndDenialDoesNotBlockChats() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        activity.telegramManager.setAuthStateForTesting(AuthState.WaitPhoneNumber(null))
        ShadowLooper.idleMainLooper()

        assertNull("No permission request before AuthState.Ready", shadowOf(activity).lastRequestedPermission)

        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        ShadowLooper.idleMainLooper()

        assertEquals(Screen.CHAT_LIST, activity.currentScreen)
        val request = shadowOf(activity).lastRequestedPermission
        assertNotNull("POST_NOTIFICATIONS must be requested on API 33+ after AuthState.Ready", request)
        assertEquals(listOf(Manifest.permission.POST_NOTIFICATIONS), request.requestedPermissions.toList())

        // Denying POST_NOTIFICATIONS leaves chat list usable
        activity.onRequestPermissionsResult(
            request.requestCode,
            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            intArrayOf(PackageManager.PERMISSION_DENIED),
        )
        ShadowLooper.idleMainLooper()
        assertEquals(Screen.CHAT_LIST, activity.currentScreen)
        assertTrue(!activity.isFinishing)
    }
}
