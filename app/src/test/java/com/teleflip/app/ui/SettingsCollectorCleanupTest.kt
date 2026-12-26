package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ChangePhonePolicy
import com.teleflip.app.model.ProfilePhotoPolicy
import com.teleflip.app.model.UserProfileModel
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class SettingsCollectorCleanupTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PasscodeManager.disablePasscode(context)
    }

    @After
    fun tearDown() {
        PasscodeManager.disablePasscode(context)
    }

    private fun createController(): ActivityController<MainActivity> {
        val intent = Intent(context, MainActivity::class.java)
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup().visible()
        controller.get().telegramManager.setAuthStateForTesting(AuthState.Ready)
        shadowOf(Looper.getMainLooper()).idle()
        return controller
    }

    @Suppress("UNCHECKED_CAST")
    private fun currentUserFlow(activity: MainActivity): MutableStateFlow<UserProfileModel?> {
        val field = activity.telegramManager.javaClass.getDeclaredField("_currentUser")
        field.isAccessible = true
        return field.get(activity.telegramManager) as MutableStateFlow<UserProfileModel?>
    }

    private fun settingsInputEngines(activity: MainActivity): Map<Int, Any> {
        return activity.screenBindingHost.current<SettingsBinding>()?.settingsInputEngines ?: emptyMap()
    }

    private fun settingsFocusControls(activity: MainActivity): List<View> {
        return activity.screenBindingHost.current<SettingsBinding>()?.settingsFocusControls ?: emptyList()
    }

    private fun settingsSoftkeyUpdater(activity: MainActivity): Any? {
        return activity.screenBindingHost.current<SettingsBinding>()?.settingsSoftkeyUpdater
    }

    private fun isSettingsRenderFlowInitialized(activity: MainActivity): Boolean {
        val field = MainActivity::class.java.getDeclaredField("settingsRenderFlowLazy")
        field.isAccessible = true
        val lazyDelegate = field.get(activity) as Lazy<*>
        return lazyDelegate.isInitialized()
    }

    private fun invokeNoArg(
        activity: MainActivity,
        methodName: String,
    ) {
        val method = MainActivity::class.java.getDeclaredMethod(methodName)
        method.isAccessible = true
        method.invoke(activity)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun openCategory(
        activity: MainActivity,
        category: SettingsCategory,
    ) {
        val keyCode = KeyEvent.KEYCODE_1 + category.keyIndex - 1
        activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, 0))
        activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, keyCode, 0))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun repeatedRenderSettingsScreen_keepsSingleCollectorAndUpdatesOnlyLatestViews() {
        val controller = createController()
        try {
            val activity = controller.get()
            val userFlow = currentUserFlow(activity)
            val baselineSubscribers = userFlow.subscriptionCount.value

            invokeNoArg(activity, "showSettingsScreen")
            assertEquals(Screen.SETTINGS, activity.currentScreen)
            assertEquals(baselineSubscribers + 1, userFlow.subscriptionCount.value)
            openCategory(activity, SettingsCategory.ACCOUNT_PROFILE)

            val firstTvUser = activity.findViewById<TextView>(R.id.tv_settings_user)
            val firstTvStatus = activity.findViewById<TextView>(R.id.tv_settings_status)
            val firstBtnPhoto = activity.findViewById<Button>(R.id.btn_profile_photo)
            val firstBtnPhone = activity.findViewById<Button>(R.id.btn_change_phone)

            userFlow.value =
                UserProfileModel(
                    userId = 1L,
                    firstName = "Ada",
                    lastName = "Lovelace",
                    phoneNumber = "+15550001111",
                    username = "ada",
                    bio = "Initial bio",
                )
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals("Account: Ada Lovelace (+15550001111)", firstTvUser.text.toString())
            assertEquals("@ada • Bio: Initial bio", firstTvStatus.text.toString())
            assertEquals(ChangePhonePolicy.settingsLabel("+15550001111"), firstBtnPhone.text.toString())
            assertEquals(ProfilePhotoPolicy.settingsLabel(0L), firstBtnPhoto.text.toString())

            // Re-render Settings repeatedly (simulating in-place refreshes).
            invokeNoArg(activity, "renderSettingsScreen")
            invokeNoArg(activity, "renderSettingsScreen")
            assertEquals(baselineSubscribers + 1, userFlow.subscriptionCount.value)
            openCategory(activity, SettingsCategory.ACCOUNT_PROFILE)

            val latestTvUser = activity.findViewById<TextView>(R.id.tv_settings_user)
            val latestTvStatus = activity.findViewById<TextView>(R.id.tv_settings_status)
            val latestBtnPhoto = activity.findViewById<Button>(R.id.btn_profile_photo)
            val latestBtnPhone = activity.findViewById<Button>(R.id.btn_change_phone)
            assertNotSame(firstTvUser, latestTvUser)

            userFlow.value =
                UserProfileModel(
                    userId = 1L,
                    firstName = "Grace",
                    lastName = "Hopper",
                    phoneNumber = "+15550002222",
                    username = "grace",
                    bio = "Updated bio",
                    profilePhotoId = 99L,
                )
            shadowOf(Looper.getMainLooper()).idle()

            // Latest views reflect the new emission.
            assertEquals("Account: Grace Hopper (+15550002222)", latestTvUser.text.toString())
            assertEquals("@grace • Bio: Updated bio", latestTvStatus.text.toString())
            assertEquals(ChangePhonePolicy.settingsLabel("+15550002222"), latestBtnPhone.text.toString())
            assertEquals(ProfilePhotoPolicy.settingsLabel(99L), latestBtnPhoto.text.toString())

            // Detached first-render views were not mutated by a leaked collector.
            assertEquals("Account: Ada Lovelace (+15550001111)", firstTvUser.text.toString())
            assertEquals("@ada • Bio: Initial bio", firstTvStatus.text.toString())
            assertEquals(ChangePhonePolicy.settingsLabel("+15550001111"), firstBtnPhone.text.toString())
            assertEquals(ProfilePhotoPolicy.settingsLabel(0L), firstBtnPhoto.text.toString())
            assertNotEquals(firstBtnPhoto.text.toString(), latestBtnPhoto.text.toString())
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun leavingSettingsScreen_cancelsCollectorAndClearsViewState() {
        val controller = createController()
        try {
            val activity = controller.get()
            val userFlow = currentUserFlow(activity)
            val baselineSubscribers = userFlow.subscriptionCount.value

            invokeNoArg(activity, "showSettingsScreen")
            assertEquals(Screen.SETTINGS, activity.currentScreen)
            assertEquals(baselineSubscribers + 1, userFlow.subscriptionCount.value)
            assertTrue(settingsInputEngines(activity).isEmpty())
            openCategory(activity, SettingsCategory.DEVELOPER_API)
            assertTrue(settingsInputEngines(activity).isNotEmpty())
            assertTrue(settingsFocusControls(activity).isNotEmpty())
            assertNotNull(settingsSoftkeyUpdater(activity))

            val detachedTvUser = activity.findViewById<TextView>(R.id.tv_settings_user)
            userFlow.value =
                UserProfileModel(
                    userId = 2L,
                    firstName = "Alan",
                    lastName = "Turing",
                    phoneNumber = "+15550003333",
                    username = "alan",
                    bio = "Before exit",
                )
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("Account: Alan Turing (+15550003333)", detachedTvUser.text.toString())

            // Navigate away from Settings to Chat List.
            invokeNoArg(activity, "showChatListScreen")
            assertEquals(Screen.CHAT_LIST, activity.currentScreen)
            assertEquals(baselineSubscribers, userFlow.subscriptionCount.value)
            assertTrue(settingsInputEngines(activity).isEmpty())
            assertTrue(settingsFocusControls(activity).isEmpty())
            assertNull(settingsSoftkeyUpdater(activity))

            // Further currentUser emissions do not touch detached Settings views.
            userFlow.value =
                UserProfileModel(
                    userId = 2L,
                    firstName = "Changed",
                    lastName = "AfterExit",
                    phoneNumber = "+15550004444",
                    username = "changed",
                    bio = "After exit",
                )
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("Account: Alan Turing (+15550003333)", detachedTvUser.text.toString())
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun passcodeLockOnStartFromSettings_clearsSettingsViewsAndCancelsCollector() {
        val controller = createController()
        try {
            val activity = controller.get()
            val userFlow = currentUserFlow(activity)
            val baselineSubscribers = userFlow.subscriptionCount.value

            invokeNoArg(activity, "showSettingsScreen")
            assertEquals(Screen.SETTINGS, activity.currentScreen)
            assertEquals(baselineSubscribers + 1, userFlow.subscriptionCount.value)
            openCategory(activity, SettingsCategory.DEVELOPER_API)
            assertTrue(settingsInputEngines(activity).isNotEmpty())
            assertTrue(settingsFocusControls(activity).isNotEmpty())
            assertNotNull(settingsSoftkeyUpdater(activity))

            // Lock the app and trigger LifecycleFlow.onStart() while on Screen.SETTINGS.
            PasscodeManager.setPasscode(context, "1234")
            PasscodeManager.lock()
            assertTrue(PasscodeManager.isLocked(activity))

            controller.stop().start()
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals(Screen.PASSCODE_LOCK, activity.currentScreen)
            assertEquals(baselineSubscribers, userFlow.subscriptionCount.value)
            assertTrue(settingsInputEngines(activity).isEmpty())
            assertTrue(settingsFocusControls(activity).isEmpty())
            assertNull(settingsSoftkeyUpdater(activity))
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun onDestroy_withoutOpeningSettings_doesNotInitializeSettingsRenderFlow() {
        val controller = createController()
        val activity = controller.get()
        assertFalse(isSettingsRenderFlowInitialized(activity))

        controller.destroy()
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(isSettingsRenderFlowInitialized(activity))
    }

    @Test
    fun onDestroy_afterOpeningSettings_cancelsCollectorAndClearsViewState() {
        val controller = createController()
        val activity = controller.get()
        val userFlow = currentUserFlow(activity)
        val baselineSubscribers = userFlow.subscriptionCount.value

        invokeNoArg(activity, "showSettingsScreen")
        assertTrue(isSettingsRenderFlowInitialized(activity))
        assertEquals(baselineSubscribers + 1, userFlow.subscriptionCount.value)

        controller.destroy()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(baselineSubscribers, userFlow.subscriptionCount.value)
        assertTrue(settingsInputEngines(activity).isEmpty())
        assertTrue(settingsFocusControls(activity).isEmpty())
        assertNull(settingsSoftkeyUpdater(activity))
    }
}
