package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewStub
import android.widget.Button
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class SettingsLazyInflationTest {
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

    private fun startSettingsHub(): ActivityController<MainActivity> {
        val intent = Intent(context, MainActivity::class.java)
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup().visible()
        val activity = controller.get()
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        ShadowLooper.idleMainLooper()
        pressKey(activity, KeyEvent.KEYCODE_0)
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        return controller
    }

    private fun pressKey(
        activity: MainActivity,
        keyCode: Int,
    ) {
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        ShadowLooper.idleMainLooper()
    }

    private fun countViews(root: View): Int {
        if (root !is ViewGroup) return 1
        var count = 1
        for (i in 0 until root.childCount) {
            count += countViews(root.getChildAt(i))
        }
        return count
    }

    private fun countViewStubs(root: View): Int {
        if (root is ViewStub) return 1
        if (root !is ViewGroup) return 0
        var count = 0
        for (i in 0 until root.childCount) {
            count += countViewStubs(root.getChildAt(i))
        }
        return count
    }

    @Test
    fun openingSettingsHub_leavesAllCategoryStubsUninflatedAndStartsNoHiddenCategoryJobs() {
        val controller = startSettingsHub()
        try {
            val activity = controller.get()
            val binding = activity.screenBindingHost.current<SettingsBinding>()
            assertNotNull(binding)
            binding!!

            for (category in SettingsCategory.entries) {
                assertNotNull(
                    "Stub for ${category.name} should remain uninflated on Hub open",
                    activity.findViewById<ViewStub>(category.stubId),
                )
                assertNull(
                    "Container for ${category.name} should not be inflated on Hub open",
                    activity.findViewById<View>(category.containerId),
                )
            }

            val scrollSettings = activity.findViewById<View>(R.id.scroll_settings)
            assertNotNull(scrollSettings)
            assertEquals(7, countViewStubs(scrollSettings))
            assertTrue(
                "Expected <= 50 inflated views in scroll_settings on Hub open (was 106 before lazy inflation), got ${countViews(scrollSettings)}",
                countViews(scrollSettings) <= 50,
            )

            assertTrue(
                "No KeypadInputEngine should be created on Hub open",
                binding.settingsInputEngines.isEmpty(),
            )
            assertNotNull("Hub currentUser collector should be active", binding.currentUserJob)
            assertNull("storageLabelsJob should not start on Hub open", binding.storageLabelsJob)
            assertNull("proxyLabelJob should not start on Hub open", binding.proxyLabelJob)
            assertNull("mcpLabelJob should not start on Hub open", binding.mcpLabelJob)
            assertNull("bugReportsJob should not start on Hub open", binding.bugReportsJob)
            assertNull("defaultReactionJob should not start on Hub open", binding.defaultReactionJob)
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun openingCategory_inflatesOnlyTargetStubAndReusesContainerOnReentry() {
        val controller = startSettingsHub()
        try {
            val activity = controller.get()

            // Open Appearance & Keypad (key 4).
            pressKey(activity, KeyEvent.KEYCODE_4)
            assertNull(activity.findViewById<ViewStub>(SettingsCategory.APPEARANCE_KEYPAD.stubId))
            val firstAppearanceContainer =
                activity.findViewById<View>(SettingsCategory.APPEARANCE_KEYPAD.containerId)
            assertNotNull(firstAppearanceContainer)
            assertEquals(View.VISIBLE, firstAppearanceContainer.visibility)

            for (other in SettingsCategory.entries) {
                if (other == SettingsCategory.APPEARANCE_KEYPAD) continue
                assertNotNull(
                    "Unvisited category ${other.name} stub should remain uninflated",
                    activity.findViewById<ViewStub>(other.stubId),
                )
                assertNull(
                    "Unvisited category ${other.name} container should remain null",
                    activity.findViewById<View>(other.containerId),
                )
            }

            // Return to Hub and re-enter Appearance & Keypad.
            pressKey(activity, KeyEvent.KEYCODE_SOFT_RIGHT)
            assertEquals(View.GONE, firstAppearanceContainer.visibility)

            pressKey(activity, KeyEvent.KEYCODE_4)
            val secondAppearanceContainer =
                activity.findViewById<View>(SettingsCategory.APPEARANCE_KEYPAD.containerId)
            assertSame(firstAppearanceContainer, secondAppearanceContainer)
            assertEquals(View.VISIBLE, secondAppearanceContainer.visibility)

            // Return to Hub and open Developer / API (key 7).
            pressKey(activity, KeyEvent.KEYCODE_SOFT_RIGHT)
            pressKey(activity, KeyEvent.KEYCODE_7)
            assertEquals(View.GONE, firstAppearanceContainer.visibility)
            val devContainer = activity.findViewById<View>(SettingsCategory.DEVELOPER_API.containerId)
            assertNotNull(devContainer)
            assertEquals(View.VISIBLE, devContainer.visibility)

            val binding = activity.screenBindingHost.current<SettingsBinding>()!!
            val livId = activity.findViewById<LabeledInputView>(R.id.liv_api_id)
            val livHash = activity.findViewById<LabeledInputView>(R.id.liv_api_hash)
            assertEquals(2, binding.settingsInputEngines.size)
            assertNotNull(binding.settingsInputEngines[livId.editText.id])
            assertNotNull(binding.settingsInputEngines[livHash.editText.id])
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun recreateInAppearanceCategory_inflatesOnlyAppearanceStubAndRestoresThemeFocus() {
        val recreateIntent =
            Intent(context, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_REOPEN_SETTINGS, true)
                putExtra(MainActivity.EXTRA_REOPEN_SETTINGS_CATEGORY, SettingsCategory.APPEARANCE_KEYPAD.name)
                putExtra(MainActivity.EXTRA_REOPEN_SETTINGS_FOCUS_ID, R.id.btn_theme)
            }

        val controller = Robolectric.buildActivity(MainActivity::class.java, recreateIntent).setup().visible()
        try {
            val activity = controller.get()
            activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
            ShadowLooper.idleMainLooper()

            assertEquals(Screen.SETTINGS, activity.currentScreen)
            assertNull(activity.findViewById<ViewStub>(SettingsCategory.APPEARANCE_KEYPAD.stubId))
            val appearanceContainer =
                activity.findViewById<View>(SettingsCategory.APPEARANCE_KEYPAD.containerId)
            assertNotNull(appearanceContainer)
            assertEquals(View.VISIBLE, appearanceContainer.visibility)

            for (other in SettingsCategory.entries) {
                if (other == SettingsCategory.APPEARANCE_KEYPAD) continue
                assertNotNull(
                    "Category ${other.name} stub should remain uninflated on Appearance recreate",
                    activity.findViewById<ViewStub>(other.stubId),
                )
            }

            val btnTheme = activity.findViewById<Button>(R.id.btn_theme)
            assertNotNull(btnTheme)
            assertTrue("Expected btn_theme to be focused after recreate", btnTheme.isFocused)

            val binding = activity.screenBindingHost.current<SettingsBinding>()!!
            assertTrue(binding.settingsInputEngines.isEmpty())
            assertNull(binding.storageLabelsJob)
            assertNull(binding.proxyLabelJob)
            assertNull(binding.mcpLabelJob)
            assertNull(binding.bugReportsJob)
            assertNotNull("defaultReactionJob should start when Appearance opens", binding.defaultReactionJob)
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun openingDeveloperApiFromLogin_inflatesOnlyDeveloperStub() {
        val intent = Intent(context, MainActivity::class.java)
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent).setup().visible()
        try {
            val activity = controller.get()
            activity.telegramManager.setAuthStateForTesting(AuthState.WaitPhoneNumber())
            ShadowLooper.idleMainLooper()

            val tvLeftLogin = activity.findViewById<TextView>(R.id.tv_softkey_left)
            assertEquals("Options", tvLeftLogin.text.toString())
            tvLeftLogin.performClick()
            ShadowLooper.idleMainLooper()

            val optionsDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
            assertNotNull("Options softkey must open OptionsMenuDialog", optionsDialog)
            val optionsField = OptionsMenuDialog::class.java.getDeclaredField("options")
            optionsField.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            val options = optionsField.get(optionsDialog) as List<MenuOption>
            val apiOption =
                options.firstOrNull { (it.titleText?.resolve(activity) ?: it.title) == "API Credentials & Settings" }
            assertNotNull("Login Options menu must include API Credentials & Settings", apiOption)
            optionsDialog?.dismiss()
            apiOption!!.action()
            ShadowLooper.idleMainLooper()

            assertEquals(Screen.SETTINGS, activity.currentScreen)
            assertNull(activity.findViewById<ViewStub>(SettingsCategory.DEVELOPER_API.stubId))
            val devContainer = activity.findViewById<View>(SettingsCategory.DEVELOPER_API.containerId)
            assertNotNull(devContainer)
            assertEquals(View.VISIBLE, devContainer.visibility)

            for (other in SettingsCategory.entries) {
                if (other == SettingsCategory.DEVELOPER_API) continue
                assertNotNull(
                    "Category ${other.name} stub should remain uninflated when entering Developer API from Login",
                    activity.findViewById<ViewStub>(other.stubId),
                )
            }

            val binding = activity.screenBindingHost.current<SettingsBinding>()!!
            assertEquals(2, binding.settingsInputEngines.size)
            assertNotNull("mcpLabelJob should start when Developer API opens", binding.mcpLabelJob)
            assertNull(binding.storageLabelsJob)
            assertNull(binding.proxyLabelJob)
            assertNull(binding.bugReportsJob)
            assertNull(binding.defaultReactionJob)
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun unbind_cancelsTrackedBugReportsJobAndClearsLazyEngines() {
        val controller = startSettingsHub()
        try {
            val activity = controller.get()
            pressKey(activity, KeyEvent.KEYCODE_7)
            val binding = activity.screenBindingHost.current<SettingsBinding>()!!
            assertEquals(2, binding.settingsInputEngines.size)

            val gate = CompletableDeferred<Unit>()
            val pendingBugReportsJob =
                activity.lifecycleScope.launch(start = CoroutineStart.UNDISPATCHED) {
                    gate.await()
                }
            binding.bugReportsJob = pendingBugReportsJob

            binding.unbind()

            assertTrue("bugReportsJob should be cancelled on unbind", pendingBugReportsJob.isCancelled)
            assertNull("bugReportsJob reference should be cleared on unbind", binding.bugReportsJob)
            assertTrue("settingsInputEngines should be cleared on unbind", binding.settingsInputEngines.isEmpty())
        } finally {
            controller.destroy()
        }
    }
}
