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
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 27], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class SettingsHubNavigationTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PasscodeManager.disablePasscode(context)
    }

    private fun openSettingsActivity(): MainActivity {
        val intent = Intent(context, MainActivity::class.java)
        val activity = Robolectric.buildActivity(MainActivity::class.java, intent).setup().visible().get()
        activity.telegramManager.setAuthStateForTesting(AuthState.Ready)
        dispatchKey(activity, KeyEvent.KEYCODE_0)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        return activity
    }

    private fun openCategory(
        activity: MainActivity,
        category: SettingsCategory,
    ) {
        dispatchKey(activity, KeyEvent.KEYCODE_1 + category.keyIndex - 1)
        assertEquals(
            "Expected active category ${category.name}",
            category,
            activity.screenBindingHost.current<SettingsBinding>()?.activeSettingsCategory,
        )
    }

    private fun dispatchKey(
        activity: MainActivity,
        keyCode: Int,
    ) {
        activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, 0))
        activity.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_UP, keyCode, 0))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun testOpeningSettingsViaKey0ShowsHubWithCategory1FocusedNotApiId() {
        val activity = openSettingsActivity()
        val binding = activity.screenBindingHost.current<SettingsBinding>()
        val layoutHub = activity.findViewById<View>(R.id.layout_settings_hub)
        val rowCat1 = activity.findViewById<View>(R.id.row_settings_cat_account)
        val livApiId = activity.findViewById<LabeledInputView>(R.id.liv_api_id)
        val tvTitle = activity.findViewById<TextView>(R.id.tv_settings_title)
        val tvHint = activity.findViewById<TextView>(R.id.tv_settings_hint)
        val tvInputMode = activity.findViewById<TextView>(R.id.tv_settings_input_mode)
        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = activity.findViewById<TextView>(R.id.tv_softkey_right)

        assertNull("Settings should open on Hub (no active category)", binding?.activeSettingsCategory)
        assertEquals(View.VISIBLE, layoutHub.visibility)
        assertTrue("Category 1 should be focused on Hub open", rowCat1.hasFocus())
        assertNull("liv_api_id must not be inflated on Hub open", livApiId)
        assertEquals("Settings", tvTitle.text.toString())
        assertEquals(View.VISIBLE, tvHint.visibility)
        assertEquals("Keys 1-7", tvHint.text.toString())
        assertEquals(View.GONE, tvInputMode.visibility)
        assertEquals("Help", tvLeft.text.toString())
        assertEquals("Open", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())
    }

    @Test
    fun testNumberKeys1To7OpenEachCategoryAndBackReturnsToHubWithCategoryFocused() {
        val activity = openSettingsActivity()
        val layoutHub = activity.findViewById<View>(R.id.layout_settings_hub)
        val tvTitle = activity.findViewById<TextView>(R.id.tv_settings_title)

        for (category in SettingsCategory.values()) {
            openCategory(activity, category)
            assertEquals(View.GONE, layoutHub.visibility)
            assertEquals(View.VISIBLE, activity.findViewById<View>(category.containerId).visibility)
            assertEquals(category.title, tvTitle.text.toString())

            dispatchKey(activity, KeyEvent.KEYCODE_SOFT_RIGHT)
            assertNull(activity.screenBindingHost.current<SettingsBinding>()?.activeSettingsCategory)
            assertEquals(View.VISIBLE, layoutHub.visibility)
            assertEquals(View.GONE, activity.findViewById<View>(category.containerId).visibility)
            assertTrue(
                "Returning from ${category.name} must focus ${category.hubRowId}",
                activity.findViewById<View>(category.hubRowId).hasFocus(),
            )
            assertEquals(Screen.SETTINGS, activity.currentScreen)
        }

        openCategory(activity, SettingsCategory.STORAGE_MEDIA)
        activity.onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        assertNull(activity.screenBindingHost.current<SettingsBinding>()?.activeSettingsCategory)
        assertTrue(activity.findViewById<View>(R.id.row_settings_cat_storage).hasFocus())

        dispatchKey(activity, KeyEvent.KEYCODE_SOFT_RIGHT)
        assertEquals(Screen.CHAT_LIST, activity.currentScreen)
    }

    @Test
    fun testLeftSoftkeyOutsideDeveloperApiOpensHelpAndNeverSavesOrReconnects() {
        val activity = openSettingsActivity()
        val originalApiId = activity.telegramManager.apiId
        val originalApiHash = activity.telegramManager.apiHash
        openCategory(activity, SettingsCategory.DEVELOPER_API)
        val etId = activity.findViewById<LabeledInputView>(R.id.liv_api_id).editText
        val etHash = activity.findViewById<LabeledInputView>(R.id.liv_api_hash).editText
        etId.setText("99999")
        etHash.setText("changed_hash_should_not_save")
        dispatchKey(activity, KeyEvent.KEYCODE_SOFT_RIGHT)

        dispatchKey(activity, KeyEvent.KEYCODE_SOFT_LEFT)
        val hubHelpDialog = ShadowDialog.getLatestDialog() as? KeypadReferenceDialog
        assertNotNull("LSK on Hub should open KeypadReferenceDialog", hubHelpDialog)
        assertTrue(hubHelpDialog!!.isShowing)
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        assertEquals(originalApiId, activity.telegramManager.apiId)
        assertEquals(originalApiHash, activity.telegramManager.apiHash)
        hubHelpDialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        openCategory(activity, SettingsCategory.APPEARANCE_KEYPAD)
        dispatchKey(activity, KeyEvent.KEYCODE_SOFT_LEFT)
        val subviewHelpDialog = ShadowDialog.getLatestDialog() as? KeypadReferenceDialog
        assertNotNull("LSK in Appearance & Keypad should open KeypadReferenceDialog", subviewHelpDialog)
        assertTrue(subviewHelpDialog!!.isShowing)
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        assertEquals(originalApiId, activity.telegramManager.apiId)
        assertEquals(originalApiHash, activity.telegramManager.apiHash)
        subviewHelpDialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun testLoginConfigCredentialsOpensDeveloperApiDirectlyWithApiIdFocusAndSaveSoftkey() {
        val intent = Intent(context, MainActivity::class.java)
        val activity = Robolectric.buildActivity(MainActivity::class.java, intent).setup().visible().get()
        activity.telegramManager.setAuthStateForTesting(AuthState.WaitPhoneNumber())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Screen.LOGIN, activity.currentScreen)

        val tvLeftLogin = activity.findViewById<TextView>(R.id.tv_softkey_left)
        assertEquals("Options", tvLeftLogin.text.toString())
        tvLeftLogin.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val optionsDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Options softkey must open OptionsMenuDialog", optionsDialog)
        val optionsField = OptionsMenuDialog::class.java.getDeclaredField("options")
        optionsField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val options = optionsField.get(optionsDialog) as List<MenuOption>
        val apiOption = options.firstOrNull { it.title == "API Credentials & Settings" }
        assertNotNull("Login Options menu must include API Credentials & Settings", apiOption)
        optionsDialog?.dismiss()
        apiOption!!.action()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(Screen.SETTINGS, activity.currentScreen)
        assertEquals(
            SettingsCategory.DEVELOPER_API,
            activity.screenBindingHost.current<SettingsBinding>()?.activeSettingsCategory,
        )
        val etId = activity.findViewById<LabeledInputView>(R.id.liv_api_id).editText
        val etHash = activity.findViewById<LabeledInputView>(R.id.liv_api_hash).editText
        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)
        val tvInputMode = activity.findViewById<TextView>(R.id.tv_settings_input_mode)
        assertTrue("Focus must land on liv_api_id EditText", etId.hasFocus())
        assertEquals("Save", tvLeft.text.toString())
        assertEquals(View.GONE, tvInputMode.visibility)
        assertTrue(etHash.requestFocus())
        assertEquals(View.VISIBLE, tvInputMode.visibility)
    }

    @Test
    fun testNumberKeysActivateVisibleRowsInsideNonInputCategorySubviews() {
        val activity = openSettingsActivity()
        openCategory(activity, SettingsCategory.NOTIFICATIONS_CONTACTS)

        val initialBgPush = activity.telegramManager.backgroundPushEnabled
        dispatchKey(activity, KeyEvent.KEYCODE_1)

        assertEquals(!initialBgPush, activity.telegramManager.backgroundPushEnabled)
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        assertEquals(
            SettingsCategory.NOTIFICATIONS_CONTACTS,
            activity.screenBindingHost.current<SettingsBinding>()?.activeSettingsCategory,
        )
    }

    @Test
    fun testAppearanceButtonsPersistCategoryAndFocusAcrossActivityRecreate() {
        val appearanceButtons = listOf(R.id.btn_theme, R.id.btn_night_mode, R.id.btn_font_size)
        for (buttonId in appearanceButtons) {
            val activity = openSettingsActivity()
            openCategory(activity, SettingsCategory.APPEARANCE_KEYPAD)

            val button = activity.findViewById<Button>(buttonId)
            assertTrue(button.requestFocus())
            shadowOf(Looper.getMainLooper()).idle()
            button.performClick()

            if (buttonId == R.id.btn_night_mode) {
                // Night mode opens a mode picker instead of cycling in
                // place; applying a mode is what recreates with the
                // reopen-settings extras. Pick the first mode (Off)
                // through the dialog's options, as the login-options
                // test above does. No looper idle after the action:
                // the posted recreate would consume the extras before
                // they can be read back below.
                val nightModeDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
                assertNotNull("Night mode button must open OptionsMenuDialog", nightModeDialog)
                assertTrue(nightModeDialog!!.isShowing)
                val optionsField = OptionsMenuDialog::class.java.getDeclaredField("options")
                optionsField.isAccessible = true
                @Suppress("UNCHECKED_CAST")
                val options = optionsField.get(nightModeDialog) as List<MenuOption>
                assertTrue("Night mode dialog must offer modes", options.isNotEmpty())
                nightModeDialog.dismiss()
                options.first().action()
            }

            val recreateIntent = Intent(activity.intent)
            assertTrue(recreateIntent.getBooleanExtra(MainActivity.EXTRA_REOPEN_SETTINGS, false))
            assertEquals(
                SettingsCategory.APPEARANCE_KEYPAD.name,
                recreateIntent.getStringExtra(MainActivity.EXTRA_REOPEN_SETTINGS_CATEGORY),
            )
            assertEquals(
                buttonId,
                recreateIntent.getIntExtra(MainActivity.EXTRA_REOPEN_SETTINGS_FOCUS_ID, View.NO_ID),
            )

            val recreated = Robolectric.buildActivity(MainActivity::class.java, recreateIntent).setup().visible().get()
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals(Screen.SETTINGS, recreated.currentScreen)
            assertEquals(
                SettingsCategory.APPEARANCE_KEYPAD,
                recreated.screenBindingHost.current<SettingsBinding>()?.activeSettingsCategory,
            )
            assertTrue(
                "Recreated activity must restore focus to button id=$buttonId",
                recreated.findViewById<View>(buttonId).hasFocus(),
            )
        }
    }
}
