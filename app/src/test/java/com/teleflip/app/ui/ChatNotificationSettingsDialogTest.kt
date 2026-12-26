package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.input.InputMode
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.eq
import org.mockito.ArgumentMatchers.isNull
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

@RunWith(AndroidJUnit4::class)
class ChatNotificationSettingsDialogTest {
    private lateinit var context: Application
    private lateinit var mockTelegramManager: TelegramManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        mockTelegramManager = mock(TelegramManager::class.java)
    }

    @Test
    fun testInitialFocusWhenUnmuted_focusesUnmuteButton() {
        `when`(mockTelegramManager.isChatMuted(101L)).thenReturn(false)

        val dialog = ChatNotificationSettingsDialog(context, mockTelegramManager, 101L, "Test Chat")
        dialog.show()

        val btnUnmute = dialog.findViewById<Button>(R.id.btn_mute_preset_unmute)
        assertTrue("Unmute button should receive initial focus when chat is unmuted", btnUnmute.hasFocus())
    }

    @Test
    fun testInitialFocusWhenMuted_focusesForeverButton() {
        `when`(mockTelegramManager.isChatMuted(101L)).thenReturn(true)

        val dialog = ChatNotificationSettingsDialog(context, mockTelegramManager, 101L, "Muted Chat")
        dialog.show()

        val btnForever = dialog.findViewById<Button>(R.id.btn_mute_preset_forever)
        assertTrue("Forever button should receive initial focus when chat is muted", btnForever.hasFocus())
    }

    @Test
    fun testSoftkeyBarBoundAndVisible() {
        val dialog = ChatNotificationSettingsDialog(context, mockTelegramManager, 101L, "Test Chat")
        dialog.show()

        val softkeyBar = dialog.findViewById<View>(R.id.softkey_bar)
        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)

        assertNotNull("Softkey bar should be present in layout", softkeyBar)
        assertNotNull("Left softkey text should be present", tvLeft)
        assertNotNull("Center softkey text should be present", tvCenter)
        assertNotNull("Right softkey text should be present", tvRight)
        assertEquals("Softkey bar should be visible", View.VISIBLE, softkeyBar.visibility)
    }

    @Test
    fun testSoftkeysUpdatedOnButtonAndEditTextFocus() {
        val dialog = ChatNotificationSettingsDialog(context, mockTelegramManager, 101L, "Test Chat")
        dialog.show()

        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)
        val btnCustom = dialog.findViewById<Button>(R.id.btn_mute_preset_custom)
        val btnToggleSound = dialog.findViewById<Button>(R.id.btn_toggle_sound_mute)

        // Initial button focus
        assertEquals("", tvLeft.text.toString())
        assertEquals("Select", tvCenter.text.toString())
        assertEquals("Cancel", tvRight.text.toString())

        // Switch to Custom mode -> focuses EditText
        btnCustom.performClick()
        assertEquals("Clear", tvLeft.text.toString())
        assertEquals("Save", tvCenter.text.toString())
        assertEquals("Cancel", tvRight.text.toString())

        // Focus a button again
        btnToggleSound.requestFocus()
        assertEquals("", tvLeft.text.toString())
        assertEquals("Select", tvCenter.text.toString())
        assertEquals("Cancel", tvRight.text.toString())
    }

    @Test
    fun testSoftkeyLeftOnButtonDoesNotSaveAndSaveButtonSavesViaCenter() {
        val dialog = ChatNotificationSettingsDialog(context, mockTelegramManager, 101L, "Test Chat")
        dialog.show()

        val btn1h = dialog.findViewById<Button>(R.id.btn_mute_preset_1h)
        btn1h.requestFocus()
        btn1h.performClick()

        val event = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)
        val handled = dialog.onKeyDown(KeyEvent.KEYCODE_SOFT_LEFT, event)

        assertTrue("Left softkey should be consumed as a no-op on button focus", handled)
        assertTrue("Dialog should remain open when left softkey is pressed on button focus", dialog.isShowing)

        val btnSave = dialog.findViewById<Button>(R.id.btn_save_notification_settings)
        btnSave.requestFocus()
        dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))

        assertFalse("Dialog should dismiss after saving via Save button", dialog.isShowing)
        verify(mockTelegramManager).setChatNotificationSettings(
            eq(101L),
            eq(3600),
            eq(false),
            isNull(),
            eq(1L),
            any(),
        )
    }

    @Test
    fun testSoftkeyLeftOnEditTextClearsInput() {
        val dialog = ChatNotificationSettingsDialog(context, mockTelegramManager, 101L, "Test Chat")
        dialog.show()

        val btnCustom = dialog.findViewById<Button>(R.id.btn_mute_preset_custom)
        val etCustom = dialog.findViewById<EditText>(R.id.et_custom_duration_value)
        btnCustom.performClick()

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_4)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_5)))
        assertEquals("45", etCustom.text.toString())

        val handled = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        assertTrue("Left softkey should be handled on EditText focus", handled)
        assertEquals("", etCustom.text.toString())
        assertTrue("Dialog should remain open after clearing EditText", dialog.isShowing)
    }

    @Test
    fun testSoftkeyCenterOnButtonTriggersButtonClick() {
        val dialog = ChatNotificationSettingsDialog(context, mockTelegramManager, 101L, "Test Chat")
        dialog.show()

        val btnToggleSound = dialog.findViewById<Button>(R.id.btn_toggle_sound_mute)
        btnToggleSound.requestFocus()
        assertEquals("🔊 Sound: ON", btnToggleSound.text.toString())

        val handled = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue("Center softkey should be handled on button focus", handled)
        assertEquals("🔇 Sound: MUTED (Silent)", btnToggleSound.text.toString())
        assertTrue("Dialog should stay open after toggling sound", dialog.isShowing)
    }

    @Test
    fun testSoftkeyCenterOnEditTextTriggersSave() {
        val dialog = ChatNotificationSettingsDialog(context, mockTelegramManager, 101L, "Test Chat")
        dialog.show()

        val btnCustom = dialog.findViewById<Button>(R.id.btn_mute_preset_custom)
        btnCustom.performClick()

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_3)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0)))

        val handled = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue("Center softkey should save when EditText is focused", handled)
        assertFalse("Dialog should dismiss after saving", dialog.isShowing)
        verify(mockTelegramManager).setChatNotificationSettings(
            eq(101L),
            eq(1800),
            eq(false),
            isNull(),
            eq(1L),
            any(),
        )
    }

    @Test
    fun testSoftkeyRightAndBackDismissDialog() {
        val dialog1 = ChatNotificationSettingsDialog(context, mockTelegramManager, 101L, "Test Chat")
        dialog1.show()

        val rightHandled =
            dialog1.onKeyDown(KeyEvent.KEYCODE_SOFT_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT))
        assertTrue("Soft Right key should be handled", rightHandled)
        assertFalse("Dialog should dismiss after Soft Right key", dialog1.isShowing)

        val dialog2 = ChatNotificationSettingsDialog(context, mockTelegramManager, 101L, "Test Chat")
        dialog2.show()

        val backHandled = dialog2.onKeyDown(KeyEvent.KEYCODE_BACK, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
        assertTrue("Back key should be handled", backHandled)
        assertFalse("Dialog should dismiss after Back key", dialog2.isShowing)
    }

    @Test
    fun testDpadFocusTraversalStaticAndCustomMode() {
        val dialog = ChatNotificationSettingsDialog(context, mockTelegramManager, 101L, "Test Chat")
        dialog.show()

        val btnUnmute = dialog.findViewById<Button>(R.id.btn_mute_preset_unmute)
        val btn1h = dialog.findViewById<Button>(R.id.btn_mute_preset_1h)
        val btn8h = dialog.findViewById<Button>(R.id.btn_mute_preset_8h)
        val btn2d = dialog.findViewById<Button>(R.id.btn_mute_preset_2d)
        val btnForever = dialog.findViewById<Button>(R.id.btn_mute_preset_forever)
        val btnCustom = dialog.findViewById<Button>(R.id.btn_mute_preset_custom)
        val etCustom = dialog.findViewById<EditText>(R.id.et_custom_duration_value)
        val btnMinutes = dialog.findViewById<Button>(R.id.btn_unit_minutes)
        val btnHours = dialog.findViewById<Button>(R.id.btn_unit_hours)
        val btnDays = dialog.findViewById<Button>(R.id.btn_unit_days)
        val btnToggleSound = dialog.findViewById<Button>(R.id.btn_toggle_sound_mute)
        val btnSelectTone = dialog.findViewById<Button>(R.id.btn_select_ringtone)
        val btnSave = dialog.findViewById<Button>(R.id.btn_save_notification_settings)
        val btnCancel = dialog.findViewById<Button>(R.id.btn_cancel_notification_settings)

        // Static horizontal & vertical links
        assertEquals(R.id.btn_mute_preset_1h, btnUnmute.nextFocusRightId)
        assertEquals(R.id.btn_mute_preset_2d, btnUnmute.nextFocusDownId)
        assertEquals(R.id.btn_mute_preset_unmute, btn1h.nextFocusLeftId)
        assertEquals(R.id.btn_mute_preset_8h, btn1h.nextFocusRightId)
        assertEquals(R.id.btn_mute_preset_forever, btn1h.nextFocusDownId)
        assertEquals(R.id.btn_mute_preset_1h, btn8h.nextFocusLeftId)
        assertEquals(R.id.btn_mute_preset_custom, btn8h.nextFocusDownId)

        // Default non-custom mode skips hidden custom duration views
        assertEquals(R.id.btn_toggle_sound_mute, btn2d.nextFocusDownId)
        assertEquals(R.id.btn_toggle_sound_mute, btnForever.nextFocusDownId)
        assertEquals(R.id.btn_toggle_sound_mute, btnCustom.nextFocusDownId)
        assertEquals(R.id.btn_mute_preset_2d, btnToggleSound.nextFocusUpId)
        assertEquals(R.id.btn_select_ringtone, btnToggleSound.nextFocusDownId)
        assertEquals(R.id.btn_toggle_sound_mute, btnSelectTone.nextFocusUpId)
        assertEquals(R.id.btn_save_notification_settings, btnSelectTone.nextFocusDownId)
        assertEquals(R.id.btn_cancel_notification_settings, btnSave.nextFocusRightId)
        assertEquals(R.id.btn_save_notification_settings, btnCancel.nextFocusLeftId)

        // Enter custom mode -> vertical links route through custom EditText and unit row
        btnCustom.performClick()
        assertEquals(R.id.et_custom_duration_value, btn2d.nextFocusDownId)
        assertEquals(R.id.et_custom_duration_value, btnForever.nextFocusDownId)
        assertEquals(R.id.et_custom_duration_value, btnCustom.nextFocusDownId)
        assertEquals(R.id.btn_mute_preset_custom, etCustom.nextFocusUpId)
        assertEquals(R.id.btn_unit_minutes, etCustom.nextFocusDownId)
        assertEquals(R.id.btn_unit_hours, btnMinutes.nextFocusRightId)
        assertEquals(R.id.btn_unit_days, btnHours.nextFocusRightId)
        assertEquals(R.id.btn_unit_hours, btnDays.nextFocusLeftId)
        assertEquals(R.id.btn_toggle_sound_mute, btnMinutes.nextFocusDownId)
        assertEquals(R.id.btn_toggle_sound_mute, btnHours.nextFocusDownId)
        assertEquals(R.id.btn_toggle_sound_mute, btnDays.nextFocusDownId)
        assertEquals(R.id.btn_unit_minutes, btnToggleSound.nextFocusUpId)

        // Leave custom mode -> skips hidden custom duration views again
        btnUnmute.performClick()
        assertEquals(R.id.btn_toggle_sound_mute, btn2d.nextFocusDownId)
        assertEquals(R.id.btn_toggle_sound_mute, btnForever.nextFocusDownId)
        assertEquals(R.id.btn_toggle_sound_mute, btnCustom.nextFocusDownId)
        assertEquals(R.id.btn_mute_preset_2d, btnToggleSound.nextFocusUpId)
    }

    @Test
    fun testOnKeyDown_dpadRightNotConsumedOnCustomEditText() {
        val dialog = ChatNotificationSettingsDialog(context, mockTelegramManager, 101L, "Test Chat")
        dialog.show()

        val btnCustom = dialog.findViewById<Button>(R.id.btn_mute_preset_custom)
        btnCustom.performClick()

        val handled = dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        assertFalse("KEYCODE_DPAD_RIGHT should remain unconsumed on et_custom_duration_value", handled)
    }

    @Test
    fun testFocusLossAndDismissCommitPendingInput() {
        val dialog = ChatNotificationSettingsDialog(context, mockTelegramManager, 101L, "Test Chat")
        dialog.show()

        val engineField = ChatNotificationSettingsDialog::class.java.getDeclaredField("engine")
        engineField.isAccessible = true
        val engine = engineField.get(dialog) as KeypadInputEngine

        val btnCustom = dialog.findViewById<Button>(R.id.btn_mute_preset_custom)
        val btnMinutes = dialog.findViewById<Button>(R.id.btn_unit_minutes)
        val etCustom = dialog.findViewById<EditText>(R.id.et_custom_duration_value)
        val tvMode = dialog.findViewById<TextView>(R.id.tv_notification_input_mode)
        btnCustom.performClick()

        // Numeric custom duration field hides the mode badge and ignores '#' mode switches
        assertEquals(View.GONE, tvMode.visibility)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_POUND)))
        assertEquals(InputMode.NUMERIC, engine.currentMode)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals("2", etCustom.text.toString())

        // Explicitly set multi-tap mode on the engine to verify focus loss and dismiss commit pending input
        engine.setMode(InputMode.CAP_FIRST)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue("Engine should have pending multi-tap input", engine.hasPendingInput)

        // Losing focus to another view must invoke KeypadInputEngine's wrapped focus listener to commit pending char
        btnMinutes.requestFocus()
        assertFalse("Focus loss must commit pending input via KeypadInputEngine listener", engine.hasPendingInput)

        // Re-focus EditText, start another multi-tap char, and verify dismiss() commits it
        etCustom.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue("Engine should have pending multi-tap input before dismiss", engine.hasPendingInput)

        dialog.dismiss()
        assertFalse(dialog.isShowing)
        assertFalse("dismiss() must commit pending input", engine.hasPendingInput)
    }

    @Test
    fun testSelectRingtoneButton_opensNotificationTonePickerDialog() {
        val dialog = ChatNotificationSettingsDialog(context, mockTelegramManager, 101L, "Test Chat")
        dialog.show()

        val btnSelectTone = dialog.findViewById<Button>(R.id.btn_select_ringtone)
        btnSelectTone.performClick()

        val latest = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        assertTrue(
            "Clicking Ringtone should open NotificationTonePickerDialog",
            latest is NotificationTonePickerDialog,
        )
        latest.dismiss()
        dialog.dismiss()
    }
}
