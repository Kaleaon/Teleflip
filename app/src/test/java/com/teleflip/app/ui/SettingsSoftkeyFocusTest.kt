package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 27], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
@Suppress("LargeClass")
class SettingsSoftkeyFocusTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        StatusMessageDispatcher.clearDispatchedStatusesForTesting()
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

    private fun expectedHubControls(activity: MainActivity): List<View> =
        viewsForIds(
            activity,
            R.id.layout_settings_profile_card,
            R.id.row_settings_cat_account,
            R.id.row_settings_cat_notifications,
            R.id.row_settings_cat_privacy,
            R.id.row_settings_cat_appearance,
            R.id.row_settings_cat_storage,
            R.id.row_settings_cat_backup,
            R.id.row_settings_cat_developer,
            R.id.btn_logout,
        )

    private fun getSettingsInputEngines(activity: MainActivity): Map<Int, KeypadInputEngine> {
        return activity.screenBindingHost.current<SettingsBinding>()?.settingsInputEngines ?: emptyMap()
    }

    @Test
    fun testCenterAndEnterOnTimeoutButtonOpensOptionsMenuDialogAndStaysInSettings() {
        val activity = openSettingsActivity()
        openCategory(activity, SettingsCategory.APPEARANCE_KEYPAD)
        val btnTimeout = activity.findViewById<Button>(R.id.btn_keypad_timeout)
        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = activity.findViewById<TextView>(R.id.tv_softkey_right)

        assertTrue(btnTimeout.requestFocus())
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Help", tvLeft.text.toString())
        assertEquals("Select", tvCenter.text.toString())
        assertEquals("Select softkey", tvCenter.contentDescription.toString())
        assertEquals("Back", tvRight.text.toString())

        dispatchKey(activity, KeyEvent.KEYCODE_DPAD_CENTER)
        val dialogCenter = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("DPAD_CENTER on btn_keypad_timeout must open OptionsMenuDialog", dialogCenter)
        assertTrue(dialogCenter!!.isShowing)
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        dialogCenter.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        dispatchKey(activity, KeyEvent.KEYCODE_ENTER)
        val dialogEnter = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("ENTER on btn_keypad_timeout must open OptionsMenuDialog", dialogEnter)
        assertTrue(dialogEnter!!.isShowing)
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        dialogEnter.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        tvCenter.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val dialogSoftkey = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Center softkey click on btn_keypad_timeout must open OptionsMenuDialog", dialogSoftkey)
        assertTrue(dialogSoftkey!!.isShowing)
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        dialogSoftkey.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun testTimeoutPickerPersistsImmediatelyViaNumberKeysAndDpadWithoutReconnect() {
        val activity = openSettingsActivity()
        openCategory(activity, SettingsCategory.DEVELOPER_API)
        dispatchKey(activity, KeyEvent.KEYCODE_SOFT_RIGHT)
        openCategory(activity, SettingsCategory.APPEARANCE_KEYPAD)
        val btnTimeout = activity.findViewById<Button>(R.id.btn_keypad_timeout)
        val engines = getSettingsInputEngines(activity)
        assertTrue("Settings input engines should be initialized after visiting Developer & API", engines.isNotEmpty())
        assertTrue(btnTimeout.text.toString().contains("500 ms (Normal)"))

        assertTrue(btnTimeout.requestFocus())
        shadowOf(Looper.getMainLooper()).idle()

        // 1. Select 300 ms (Fast) via keypad shortcut '1'
        dispatchKey(activity, KeyEvent.KEYCODE_DPAD_CENTER)
        val dialogFast = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(dialogFast.isShowing)
        dialogFast.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(dialogFast.isShowing)
        assertEquals(300L, activity.telegramManager.keypadTimeoutMs)
        assertTrue("All settings input engines must update to 300L", engines.values.all { it.timeoutMs == 300L })
        assertTrue(btnTimeout.text.toString().contains("300 ms (Fast)"))
        assertEquals("Multi-tap timeout set to 300 ms (Fast)", StatusMessageDispatcher.latestDispatchedMessageForTesting())
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        assertEquals(AuthState.Ready, activity.telegramManager.authState.value)
        assertTrue("Focus must return to btn_keypad_timeout after selection", btnTimeout.hasFocus())

        // 2. Select 900 ms (Slow) via D-pad Center on the third option
        dispatchKey(activity, KeyEvent.KEYCODE_DPAD_CENTER)
        val dialogSlow = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(dialogSlow.isShowing)
        val rv = dialogSlow.findViewById<RecyclerView>(R.id.rv_menu_options)
        rv.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.AT_MOST))
        rv.layout(0, 0, 320, 400)
        val thirdItem = rv.findViewHolderForAdapterPosition(2)?.itemView
        assertNotNull("Third timeout option should be bound", thirdItem)
        assertTrue(thirdItem!!.requestFocus())
        shadowOf(Looper.getMainLooper()).idle()
        dialogSlow.findViewById<TextView>(R.id.tv_softkey_center).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(dialogSlow.isShowing)
        assertEquals(900L, activity.telegramManager.keypadTimeoutMs)
        assertTrue("All settings input engines must update to 900L", engines.values.all { it.timeoutMs == 900L })
        assertTrue(btnTimeout.text.toString().contains("900 ms (Slow)"))
        assertEquals("Multi-tap timeout set to 900 ms (Slow)", StatusMessageDispatcher.latestDispatchedMessageForTesting())
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        assertEquals(AuthState.Ready, activity.telegramManager.authState.value)
        assertTrue(btnTimeout.hasFocus())

        // 3. Select 500 ms (Normal) via keypad shortcut '2'
        dispatchKey(activity, KeyEvent.KEYCODE_DPAD_CENTER)
        val dialogNormal = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        dialogNormal.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(500L, activity.telegramManager.keypadTimeoutMs)
        assertTrue("All settings input engines must update to 500L", engines.values.all { it.timeoutMs == 500L })
        assertTrue(btnTimeout.text.toString().contains("500 ms (Normal)"))
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        assertEquals(AuthState.Ready, activity.telegramManager.authState.value)
    }

    @Test
    fun testTimeoutPickerCancelKeepsExistingValueAndRestoresFocus() {
        val activity = openSettingsActivity()
        activity.telegramManager.keypadTimeoutMs = 900L
        openCategory(activity, SettingsCategory.APPEARANCE_KEYPAD)
        val btnTimeout = activity.findViewById<Button>(R.id.btn_keypad_timeout)

        assertTrue(btnTimeout.requestFocus())
        shadowOf(Looper.getMainLooper()).idle()

        // Cancel via Back
        dispatchKey(activity, KeyEvent.KEYCODE_DPAD_CENTER)
        val dialogBack = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(dialogBack.isShowing)
        dialogBack.onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(dialogBack.isShowing)
        assertEquals(900L, activity.telegramManager.keypadTimeoutMs)
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        assertTrue("Cancelling via Back must restore focus to btn_keypad_timeout", btnTimeout.hasFocus())

        // Cancel via right softkey
        dispatchKey(activity, KeyEvent.KEYCODE_DPAD_CENTER)
        val dialogRsk = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(dialogRsk.isShowing)
        dialogRsk.findViewById<TextView>(R.id.tv_softkey_right).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(dialogRsk.isShowing)
        assertEquals(900L, activity.telegramManager.keypadTimeoutMs)
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        assertTrue("Cancelling via RSK must restore focus to btn_keypad_timeout", btnTimeout.hasFocus())
    }

    @Test
    fun testTimeoutPickerUnknownStoredPreferenceFallsBackToNormalAsActive() {
        context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
            .edit()
            .putLong("keypad_timeout_ms", 750L)
            .commit()

        val activity = openSettingsActivity()
        openCategory(activity, SettingsCategory.APPEARANCE_KEYPAD)
        val btnTimeout = activity.findViewById<Button>(R.id.btn_keypad_timeout)
        assertTrue(btnTimeout.text.toString().contains("500 ms (Normal)"))

        assertTrue(btnTimeout.requestFocus())
        shadowOf(Looper.getMainLooper()).idle()
        dispatchKey(activity, KeyEvent.KEYCODE_DPAD_CENTER)

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(dialog.isShowing)
        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        rv.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.AT_MOST))
        rv.layout(0, 0, 320, 400)

        val item0 = rv.findViewHolderForAdapterPosition(0)!!.itemView.findViewById<TextView>(R.id.tv_option_label).text.toString()
        val item1 = rv.findViewHolderForAdapterPosition(1)!!.itemView.findViewById<TextView>(R.id.tv_option_label).text.toString()
        val item2 = rv.findViewHolderForAdapterPosition(2)!!.itemView.findViewById<TextView>(R.id.tv_option_label).text.toString()
        assertFalse(item0.contains("✓"))
        assertTrue("500 ms (Normal) must be marked active on unknown stored value", item1.contains("✓") && item1.contains("500 ms (Normal)"))
        assertFalse(item2.contains("✓"))
        dialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun testFocusingEverySettingsControlUpdatesCenterSoftkeyLabelAndDescription() {
        val activity = openSettingsActivity()
        val tvLeft = activity.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = activity.findViewById<TextView>(R.id.tv_softkey_right)

        // Verify Hub controls
        expectedHubControls(activity).forEach { control ->
            assertTrue("Hub control ${control.id} should accept focus", control.requestFocus())
            shadowOf(Looper.getMainLooper()).idle()

            val expectedCenter = MainActivity.SETTINGS_CENTER_LABELS[control.id]
            assertNotNull("Expected center label mapping for hub view id=${control.id}", expectedCenter)
            assertEquals("Left softkey on Hub should be Help", "Help", tvLeft.text.toString())
            assertEquals("Right softkey on Hub should be Back", "Back", tvRight.text.toString())
            assertEquals("Center softkey text mismatch for id=${control.id}", expectedCenter, tvCenter.text.toString())
            assertEquals("$expectedCenter softkey", tvCenter.contentDescription.toString())
        }

        // Verify every category subview control
        for (category in SettingsCategory.values()) {
            openCategory(activity, category)
            val expectedLeft = if (category == SettingsCategory.DEVELOPER_API) "Save" else "Help"
            val etId = activity.findViewById<LabeledInputView>(R.id.liv_api_id)?.editText
            val etHash = activity.findViewById<LabeledInputView>(R.id.liv_api_hash)?.editText
            expectedCategoryControls(activity, category).forEach { control ->
                assertTrue("Control ${control.id} should accept focus", control.requestFocus())
                shadowOf(Looper.getMainLooper()).idle()

                val expectedCenter =
                    if (category == SettingsCategory.DEVELOPER_API && (control == etId || control == etHash)) {
                        "Save"
                    } else {
                        MainActivity.SETTINGS_CENTER_LABELS[control.id]
                    }
                assertNotNull("Expected center label mapping for view id=${control.id}", expectedCenter)
                assertEquals("Left softkey mismatch in ${category.name}", expectedLeft, tvLeft.text.toString())
                assertEquals("Right softkey should stay Back", "Back", tvRight.text.toString())
                assertEquals("Center softkey text mismatch for id=${control.id}", expectedCenter, tvCenter.text.toString())
                assertEquals("$expectedCenter softkey", tvCenter.contentDescription.toString())
            }
            dispatchKey(activity, KeyEvent.KEYCODE_SOFT_RIGHT)
        }
    }

    @Test
    fun testCenterKeyAndTvCenterInvokeFocusedNonSaveControlsInsteadOfDoSave() {
        val activity = openSettingsActivity()
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)
        val profileCard = activity.findViewById<View>(R.id.layout_settings_profile_card)

        // Focus profile card on Hub: Center key should invoke its Edit click handler
        assertTrue(profileCard.requestFocus())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Edit", tvCenter.text.toString())

        dispatchKey(activity, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        assertNotNull("Edit Profile dialog should open from profile card", ShadowDialog.getLatestDialog())
        ShadowDialog.getLatestDialog()?.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        // Open Notifications & Contacts: tvCenter and DPAD_CENTER should toggle, not save & exit
        openCategory(activity, SettingsCategory.NOTIFICATIONS_CONTACTS)
        val btnBgPush = activity.findViewById<Button>(R.id.btn_toggle_bg_notifications)
        val initialBgPush = activity.telegramManager.backgroundPushEnabled
        assertTrue(btnBgPush.requestFocus())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Toggle", tvCenter.text.toString())

        tvCenter.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(!initialBgPush, activity.telegramManager.backgroundPushEnabled)
        assertEquals(Screen.SETTINGS, activity.currentScreen)

        dispatchKey(activity, KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(initialBgPush, activity.telegramManager.backgroundPushEnabled)
        assertEquals(Screen.SETTINGS, activity.currentScreen)
    }

    @Test
    fun testSoftLeftFromDeveloperApiFlushesPendingMultiTapAndSaves() {
        val activity = openSettingsActivity()
        openCategory(activity, SettingsCategory.DEVELOPER_API)
        val etId = activity.findViewById<LabeledInputView>(R.id.liv_api_id).editText
        val etHash = activity.findViewById<LabeledInputView>(R.id.liv_api_hash).editText
        val btnMcp = activity.findViewById<Button>(R.id.btn_mcp_settings)

        etId.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        etId.setText("54321")

        etHash.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        etHash.setText("cafe")
        etHash.setSelection(4)

        // Type pending multi-tap character '2' -> 'a'
        dispatchKey(activity, KeyEvent.KEYCODE_2)

        // Move focus to another button inside Developer & API and press SOFT_LEFT -> saves and exits settings
        assertTrue(btnMcp.requestFocus())
        shadowOf(Looper.getMainLooper()).idle()
        dispatchKey(activity, KeyEvent.KEYCODE_SOFT_LEFT)

        assertEquals(54321, activity.telegramManager.apiId)
        assertEquals("cafea", activity.telegramManager.apiHash)
        assertEquals(Screen.CHAT_LIST, activity.currentScreen)
    }

    @Test
    fun testSoftLeftWhileEditingFlushesPendingMultiTapAndSaves() {
        val activity = openSettingsActivity()
        openCategory(activity, SettingsCategory.DEVELOPER_API)
        val etId = activity.findViewById<LabeledInputView>(R.id.liv_api_id).editText
        val etHash = activity.findViewById<LabeledInputView>(R.id.liv_api_hash).editText

        etId.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        etId.setText("98765")

        etHash.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        etHash.setText("beef")
        etHash.setSelection(4)

        // Leave pending multi-tap active and trigger SOFT_LEFT directly
        dispatchKey(activity, KeyEvent.KEYCODE_2)
        dispatchKey(activity, KeyEvent.KEYCODE_SOFT_LEFT)

        assertEquals(98765, activity.telegramManager.apiId)
        assertEquals("beefa", activity.telegramManager.apiHash)
        assertEquals(Screen.CHAT_LIST, activity.currentScreen)
    }

    @Test
    fun testVerticalFocusChainTraversesHubAndCategoryControlsSequentially() {
        val activity = openSettingsActivity()

        // 1. Verify Hub focus chain
        verifySequentialFocusChain(expectedHubControls(activity))

        // 2. Verify Developer & API focus chain and credential nextFocusRightId guard
        openCategory(activity, SettingsCategory.DEVELOPER_API)
        val devControls = expectedCategoryControls(activity, SettingsCategory.DEVELOPER_API)
        val etId = activity.findViewById<LabeledInputView>(R.id.liv_api_id).editText
        val etHash = activity.findViewById<LabeledInputView>(R.id.liv_api_hash).editText
        assertEquals(View.NO_ID, etId.nextFocusRightId)
        assertEquals(View.NO_ID, etHash.nextFocusRightId)
        verifySequentialFocusChain(devControls)

        // 3. Verify Appearance & Keypad focus chain
        dispatchKey(activity, KeyEvent.KEYCODE_SOFT_RIGHT)
        openCategory(activity, SettingsCategory.APPEARANCE_KEYPAD)
        verifySequentialFocusChain(expectedCategoryControls(activity, SettingsCategory.APPEARANCE_KEYPAD))

        // 4. Verify Notifications & Contacts focus chain (including Delete Synced Contacts)
        dispatchKey(activity, KeyEvent.KEYCODE_SOFT_RIGHT)
        openCategory(activity, SettingsCategory.NOTIFICATIONS_CONTACTS)
        verifySequentialFocusChain(expectedCategoryControls(activity, SettingsCategory.NOTIFICATIONS_CONTACTS))
    }

    private fun verifySequentialFocusChain(controls: List<View>) {
        controls.filterIsInstance<Button>().forEach { button ->
            assertFalse("Button ${button.id} should remain single-tap clickable", button.isFocusableInTouchMode)
        }
        for (i in 0 until controls.lastIndex) {
            val current = controls[i]
            val expectedNext = controls[i + 1]
            assertEquals("nextFocusDownId mismatch at index $i", expectedNext.id, current.nextFocusDownId)
            assertEquals("focusSearch(FOCUS_DOWN) mismatch at index $i", expectedNext, current.focusSearch(View.FOCUS_DOWN))
        }
        assertEquals(controls.last().id, controls.last().nextFocusDownId)

        for (i in controls.lastIndex downTo 1) {
            val current = controls[i]
            val expectedPrev = controls[i - 1]
            assertEquals("nextFocusUpId mismatch at index $i", expectedPrev.id, current.nextFocusUpId)
            assertEquals("focusSearch(FOCUS_UP) mismatch at index $i", expectedPrev, current.focusSearch(View.FOCUS_UP))
        }
        assertEquals(controls.first().id, controls.first().nextFocusUpId)
    }

    @Test
    fun testLogoutButtonOpensConfirmationDialogAndCancelStaysOnSettings() {
        val activity = openSettingsActivity()
        val btnLogout = activity.findViewById<Button>(R.id.btn_logout)
        assertTrue(btnLogout.requestFocus())
        shadowOf(Looper.getMainLooper()).idle()

        btnLogout.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog() as? DestructiveActionDialog
        assertNotNull("Clicking Log Out must open DestructiveActionDialog", dialog)
        assertTrue(dialog!!.isShowing)
        val btnCancel = dialog.findViewById<Button>(R.id.btn_destructive_cancel)
        assertTrue("Initial focus must be on Cancel", btnCancel.hasFocus())

        // Pressing Center on Cancel dismisses the dialog without leaving Settings
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        shadowOf(Looper.getMainLooper()).idle()

        assertFalse(dialog.isShowing)
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        assertTrue("Cancelling logout must restore focus to btn_logout", btnLogout.hasFocus())
    }

    @Test
    fun testNotificationScopesButtonOpensOptionsMenuWithAllThreeScopes() {
        val activity = openSettingsActivity()
        openCategory(activity, SettingsCategory.NOTIFICATIONS_CONTACTS)
        val btnScopes = activity.findViewById<Button>(R.id.btn_notification_scopes)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        assertTrue(btnScopes.requestFocus())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Open", tvCenter.text.toString())

        btnScopes.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Clicking Notifications & Sounds must open OptionsMenuDialog", dialog)
        assertTrue(dialog!!.isShowing)
        val title = dialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString()
        assertEquals("Notifications & Sounds", title)

        // Press '2' to open Groups scope detail menu
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2))
        shadowOf(Looper.getMainLooper()).idle()

        val detailDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Selecting Groups must open scope detail dialog", detailDialog)
        assertEquals("Notifications: Groups", detailDialog!!.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())

        // Press RSK / Back to return to parent Notifications & Sounds menu
        detailDialog.onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()

        val parentDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Back from scope detail must return to Notifications & Sounds menu", parentDialog)
        assertEquals("Notifications & Sounds", parentDialog!!.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())

        parentDialog.dismiss()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun testArchiveMuteNonContactsButtonShowsToggleSoftkeyAndPreservesFocusOnError() {
        val activity = openSettingsActivity()
        openCategory(activity, SettingsCategory.PRIVACY_SECURITY)
        val btnArchiveMute = activity.findViewById<Button>(R.id.btn_archive_mute_non_contacts)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        assertTrue(btnArchiveMute.requestFocus())
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("Toggle", tvCenter.text.toString())
        assertEquals("Toggle softkey", tvCenter.contentDescription.toString())
        assertEquals(R.id.btn_telegram_privacy, btnArchiveMute.nextFocusUpId)
        assertEquals(R.id.btn_keep_unmuted_archived, btnArchiveMute.nextFocusDownId)

        val labelBefore = btnArchiveMute.text.toString()
        btnArchiveMute.performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(Screen.SETTINGS, activity.currentScreen)
        assertEquals(labelBefore, btnArchiveMute.text.toString())
        assertTrue("Focus must remain on btn_archive_mute_non_contacts after click", btnArchiveMute.hasFocus())
    }

    @Test
    fun testKeepArchivedButtonsShowToggleSoftkeyFocusChainAndPreserveFocusOnError() {
        val activity = openSettingsActivity()
        openCategory(activity, SettingsCategory.PRIVACY_SECURITY)
        val btnKeepUnmuted = activity.findViewById<Button>(R.id.btn_keep_unmuted_archived)
        val btnKeepFolderChats = activity.findViewById<Button>(R.id.btn_keep_folder_chats_archived)
        val btnDefaultAutoDelete = activity.findViewById<Button>(R.id.btn_default_auto_delete)
        val btnAccountTtl = activity.findViewById<Button>(R.id.btn_account_ttl)
        val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

        assertTrue(btnKeepUnmuted.requestFocus())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Toggle", tvCenter.text.toString())
        assertEquals("Toggle softkey", tvCenter.contentDescription.toString())
        assertEquals(R.id.btn_archive_mute_non_contacts, btnKeepUnmuted.nextFocusUpId)
        assertEquals(R.id.btn_keep_folder_chats_archived, btnKeepUnmuted.nextFocusDownId)

        val unmutedLabelBefore = btnKeepUnmuted.text.toString()
        btnKeepUnmuted.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        assertEquals(unmutedLabelBefore, btnKeepUnmuted.text.toString())
        assertTrue("Focus must remain on btn_keep_unmuted_archived after click", btnKeepUnmuted.hasFocus())

        assertTrue(btnKeepFolderChats.requestFocus())
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Toggle", tvCenter.text.toString())
        assertEquals("Toggle softkey", tvCenter.contentDescription.toString())
        assertEquals(R.id.btn_keep_unmuted_archived, btnKeepFolderChats.nextFocusUpId)
        assertEquals(R.id.btn_default_auto_delete, btnKeepFolderChats.nextFocusDownId)
        assertEquals(R.id.btn_keep_folder_chats_archived, btnDefaultAutoDelete.nextFocusUpId)
        assertEquals(R.id.btn_account_ttl, btnDefaultAutoDelete.nextFocusDownId)
        assertEquals(R.id.btn_default_auto_delete, btnAccountTtl.nextFocusUpId)

        val folderLabelBefore = btnKeepFolderChats.text.toString()
        btnKeepFolderChats.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Screen.SETTINGS, activity.currentScreen)
        assertEquals(folderLabelBefore, btnKeepFolderChats.text.toString())
        assertTrue("Focus must remain on btn_keep_folder_chats_archived after click", btnKeepFolderChats.hasFocus())
    }

    @Test
    fun testDeleteSyncedContactsDialogCancelAndDisconnectedError() {
        TelegramManager.resetInstanceForTesting()
        try {
            val prefs = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
            prefs.edit().putBoolean("pref_sync_contacts", true).apply()
            val activity = openSettingsActivity()
            activity.telegramManager.setTdClientForTesting(null)
            openCategory(activity, SettingsCategory.NOTIFICATIONS_CONTACTS)

            val btnSync = activity.findViewById<Button>(R.id.btn_sync_contacts)
            val btnDelete = activity.findViewById<Button>(R.id.btn_delete_synced_contacts)
            val tvCenter = activity.findViewById<TextView>(R.id.tv_softkey_center)

            assertTrue(btnDelete.requestFocus())
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("Delete", tvCenter.text.toString())
            assertEquals("Delete softkey", tvCenter.contentDescription.toString())
            assertEquals(R.id.btn_sync_contacts, btnDelete.nextFocusUpId)
            assertEquals(R.id.btn_delete_synced_contacts, btnDelete.nextFocusDownId)

            // Open destructive PromptDialog and cancel
            btnDelete.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val cancelDialog = ShadowDialog.getLatestDialog() as? PromptDialog
            assertNotNull("Clicking Delete Synced Contacts must open PromptDialog", cancelDialog)
            assertTrue(cancelDialog!!.isShowing)
            assertEquals("Delete Synced Contacts?", cancelDialog.findViewById<TextView>(R.id.tv_prompt_title).text.toString())
            val btnCancel = cancelDialog.findViewById<Button>(R.id.btn_prompt_negative)
            val btnConfirm = cancelDialog.findViewById<Button>(R.id.btn_prompt_positive)
            assertEquals("Cancel", btnCancel.text.toString())
            assertEquals("Delete", btnConfirm.text.toString())
            assertTrue("Destructive PromptDialog must default focus to Cancel", btnCancel.hasFocus())

            btnCancel.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertFalse(cancelDialog.isShowing)
            assertTrue("Cancel must keep syncContactsEnabled unchanged", activity.telegramManager.syncContactsEnabled)
            assertTrue("Cancel must return focus to btn_delete_synced_contacts", btnDelete.hasFocus())

            // Confirm while TDLib is disconnected -> error toast, toggle stays ON
            btnDelete.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val errorDialog = ShadowDialog.getLatestDialog() as PromptDialog
            errorDialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
            shadowOf(Looper.getMainLooper()).idle()

            assertTrue("Disconnected failure must keep syncContactsEnabled true", activity.telegramManager.syncContactsEnabled)
            assertTrue(btnSync.text.toString().contains("ON"))
            val toastText = StatusMessageDispatcher.latestDispatchedMessageForTesting()
            assertNotNull("Disconnected failure must show error toast", toastText)
            assertTrue("Error toast should mention Client not connected: $toastText", toastText.orEmpty().contains("Client not connected"))
            assertTrue("Error must return focus to btn_delete_synced_contacts", btnDelete.hasFocus())
        } finally {
            TelegramManager.resetInstanceForTesting()
        }
    }

    @Test
    fun testDeleteSyncedContactsSuccessDisablesSyncAndClearsFingerprint() {
        TelegramManager.resetInstanceForTesting()
        try {
            val prefs = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
            prefs
                .edit()
                .putBoolean("pref_sync_contacts", true)
                .putString("pref_contacts_import_fingerprint_1", "abc123")
                .apply()

            val activity = openSettingsActivity()
            val mockClient = mock(Client::class.java)
            val sentFunctions = mutableListOf<TdApi.Function<*>>()
            doAnswer { invocation ->
                val fn = invocation.arguments[0] as TdApi.Function<*>
                val handler = invocation.arguments[1] as Client.ResultHandler
                sentFunctions.add(fn)
                when (fn) {
                    is TdApi.ClearImportedContacts -> handler.onResult(TdApi.Ok())
                    is TdApi.GetContacts -> handler.onResult(TdApi.Users(0, LongArray(0)))
                }
                null
            }.`when`(mockClient).send(any(), any())
            activity.telegramManager.setTdClientForTesting(mockClient)

            openCategory(activity, SettingsCategory.NOTIFICATIONS_CONTACTS)
            val btnSync = activity.findViewById<Button>(R.id.btn_sync_contacts)
            val btnDelete = activity.findViewById<Button>(R.id.btn_delete_synced_contacts)

            btnDelete.performClick()
            shadowOf(Looper.getMainLooper()).idle()
            val dialog = ShadowDialog.getLatestDialog() as PromptDialog
            dialog.findViewById<Button>(R.id.btn_prompt_positive).performClick()
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals(1, sentFunctions.filterIsInstance<TdApi.ClearImportedContacts>().size)
            assertFalse("Successful deletion must disable syncContactsEnabled", activity.telegramManager.syncContactsEnabled)
            assertTrue("btn_sync_contacts label must update to OFF", btnSync.text.toString().contains("OFF"))
            assertNull("Fingerprint pref must be cleared", prefs.getString("pref_contacts_import_fingerprint_1", null))
            assertEquals("Synced contacts deleted", StatusMessageDispatcher.latestDispatchedMessageForTesting())
            assertTrue("Success must return focus to btn_delete_synced_contacts", btnDelete.hasFocus())
        } finally {
            TelegramManager.resetInstanceForTesting()
        }
    }
}

private fun expectedCategoryControls(
    activity: MainActivity,
    category: SettingsCategory,
): List<View> =
    when (category) {
        SettingsCategory.ACCOUNT_PROFILE ->
            viewsForIds(
                activity,
                R.id.btn_profile_photo,
                R.id.btn_my_qr_code,
                R.id.btn_change_phone,
                R.id.btn_accounts,
                R.id.btn_chat_folders,
                R.id.btn_star_subscriptions,
            )
        SettingsCategory.NOTIFICATIONS_CONTACTS ->
            viewsForIds(
                activity,
                R.id.btn_toggle_bg_notifications,
                R.id.btn_notification_scopes,
                R.id.btn_sync_contacts,
                R.id.btn_delete_synced_contacts,
            )
        SettingsCategory.PRIVACY_SECURITY ->
            viewsForIds(
                activity,
                R.id.btn_telegram_privacy,
                R.id.btn_archive_mute_non_contacts,
                R.id.btn_keep_unmuted_archived,
                R.id.btn_keep_folder_chats_archived,
                R.id.btn_default_auto_delete,
                R.id.btn_account_ttl,
                R.id.btn_two_step,
                R.id.btn_active_sessions,
                R.id.btn_connected_websites,
                R.id.btn_blocked_users,
                R.id.btn_passcode_lock,
                R.id.btn_proxy_settings,
            )
        SettingsCategory.APPEARANCE_KEYPAD ->
            viewsForIds(
                activity,
                R.id.btn_theme,
                R.id.btn_night_mode,
                R.id.btn_font_size,
                R.id.btn_reduce_motion,
                R.id.btn_translation_language,
                R.id.btn_keypad_timeout,
                R.id.btn_undo_timeout,
                R.id.btn_quick_reaction,
                R.id.btn_link_routing,
                R.id.btn_single_key_shortcuts,
                R.id.btn_keypad,
            )
        SettingsCategory.STORAGE_MEDIA ->
            viewsForIds(
                activity,
                R.id.btn_storage_location,
                R.id.btn_auto_download,
                R.id.btn_downloads,
                R.id.btn_keep_media,
                R.id.btn_media_cache_limit,
                R.id.btn_chat_cache_size,
                R.id.btn_save_to_gallery,
                R.id.btn_storage_usage,
                R.id.btn_clear_cache,
                R.id.btn_voice_model,
                R.id.btn_raise_to_listen,
            )
        SettingsCategory.BACKUP_SUPPORT ->
            viewsForIds(
                activity,
                R.id.btn_backup_session,
                R.id.btn_restore_session,
                R.id.btn_check_updates,
                R.id.btn_ask_question,
                R.id.btn_telegram_faq,
                R.id.btn_send_bug_reports,
                R.id.btn_diagnostics,
            )
        SettingsCategory.DEVELOPER_API -> {
            val etId = activity.findViewById<LabeledInputView>(R.id.liv_api_id).editText
            val etHash = activity.findViewById<LabeledInputView>(R.id.liv_api_hash).editText
            listOf(etId, etHash) +
                viewsForIds(
                    activity,
                    R.id.btn_save_config,
                    R.id.btn_mcp_settings,
                    R.id.btn_mcp_control,
                )
        }
    }

private fun viewsForIds(
    activity: MainActivity,
    vararg ids: Int,
): List<View> =
    ids.map { id ->
        val v = activity.findViewById<View>(id)
        assertNotNull("Expected settings view for id=$id", v)
        v
    }
