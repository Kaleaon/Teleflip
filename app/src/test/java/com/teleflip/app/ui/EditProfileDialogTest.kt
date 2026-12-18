// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.UserProfileModel
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.any
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`

@RunWith(AndroidJUnit4::class)
class EditProfileDialogTest {
    private lateinit var context: Application
    private lateinit var mockTelegramManager: TelegramManager
    private lateinit var currentUserFlow: MutableStateFlow<UserProfileModel?>

    private fun <T> anyKotlin(): T {
        any<T>()
        return uninitialized()
    }

    private fun <T> eqKotlin(obj: T): T {
        eq(obj)
        return obj
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> uninitialized(): T = null as T

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        mockTelegramManager = mock(TelegramManager::class.java)
        currentUserFlow = MutableStateFlow(null)
        `when`(mockTelegramManager.currentUser).thenReturn(currentUserFlow)
    }

    @Test
    fun testPrefillsInitialUserProfileValues() {
        currentUserFlow.value =
            UserProfileModel(
                userId = 42L,
                firstName = "Ada",
                lastName = "Lovelace",
                phoneNumber = "+15551234567",
                username = "adalovelace",
                bio = "First programmer",
            )

        val dialog = EditProfileDialog(context, mockTelegramManager)
        dialog.show()

        val etFirst = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_first_name).editText
        val etLast = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_last_name).editText
        val etUsername = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_username).editText
        val etBio = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_bio).editText

        assertEquals("Ada", etFirst.text.toString())
        assertEquals("Lovelace", etLast.text.toString())
        assertEquals("adalovelace", etUsername.text.toString())
        assertEquals("First programmer", etBio.text.toString())
        dialog.dismiss()
    }

    @Test
    fun testKeypadInputConsumedWhenEditTextFocused() {
        val dialog = EditProfileDialog(context, mockTelegramManager)
        dialog.show()

        val livFirst = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_first_name)
        val livLast = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_last_name)
        val livUsername = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_username)
        val livBio = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_bio)
        val btnSave = dialog.findViewById<Button>(R.id.btn_edit_profile_save)
        val etFirst = livFirst.editText

        assertEquals(View.VISIBLE, livFirst.modeView.visibility)
        assertEquals("[#] Abc", livFirst.modeView.text.toString())
        assertEquals(View.GONE, livLast.modeView.visibility)
        assertEquals(View.GONE, livUsername.modeView.visibility)
        assertEquals(View.GONE, livBio.modeView.visibility)

        assertTrue(
            "KEYCODE_2 ACTION_DOWN should be consumed when EditText is focused",
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)),
        )
        assertTrue(
            "KEYCODE_2 ACTION_UP should be consumed when EditText is focused",
            dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)),
        )
        assertEquals("A", etFirst.text.toString())

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_POUND)))
        assertEquals("[#] abc", livFirst.modeView.text.toString())
        assertEquals(View.GONE, livLast.modeView.visibility)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL)))
        assertEquals("", etFirst.text.toString())

        // Moving focus to another field switches the visible badge; moving to a button hides all badges
        livBio.editText.requestFocus()
        assertEquals(View.GONE, livFirst.modeView.visibility)
        assertEquals(View.VISIBLE, livBio.modeView.visibility)
        assertEquals("[#] Abc", livBio.modeView.text.toString())

        btnSave.requestFocus()
        assertEquals(View.GONE, livBio.modeView.visibility)
        dialog.dismiss()
    }

    @Test
    fun testInputKeysNotConsumedWhenNoEditTextFocused() {
        val dialog = EditProfileDialog(context, mockTelegramManager)
        dialog.show()

        dialog.currentFocus?.clearFocus()

        val handled = dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))

        assertFalse("KEYCODE_2 should not be consumed when no EditText is focused", handled)
        dialog.dismiss()
    }

    @Test
    fun testDpadNavigationCommitsPendingCharacterAndIsNotConsumed() {
        val dialog = EditProfileDialog(context, mockTelegramManager)
        dialog.show()

        val etFirst = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_first_name).editText
        etFirst.requestFocus()

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertEquals("A", etFirst.text.toString())

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))

        // Refocus etFirst and press KEYCODE_2 again: must append a new char, not cycle A -> b
        etFirst.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertEquals("Aa", etFirst.text.toString())
        dialog.dismiss()
    }

    @Test
    fun testSoftkeyBarBoundAndUpdatesWithFocus() {
        val dialog = EditProfileDialog(context, mockTelegramManager)
        dialog.show()

        val softkeyBar = dialog.findViewById<View>(R.id.softkey_bar)
        val tvLeft = dialog.findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = dialog.findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = dialog.findViewById<TextView>(R.id.tv_softkey_right)
        val etFirst = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_first_name).editText
        val btnSave = dialog.findViewById<Button>(R.id.btn_edit_profile_save)

        assertNotNull(softkeyBar)
        assertEquals(View.VISIBLE, softkeyBar.visibility)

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
    fun testSoftLeftKeyClearsFocusedEditText() {
        val dialog = EditProfileDialog(context, mockTelegramManager)
        dialog.show()

        val etFirst = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_first_name).editText
        etFirst.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertEquals("A", etFirst.text.toString())

        val handled =
            dialog.dispatchKeyEvent(
                KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT),
            )

        assertTrue("Soft Left key should clear focused EditText", handled)
        assertEquals("", etFirst.text.toString())
        dialog.dismiss()
    }

    @Test
    fun testSoftRightAndBackCommitPendingCharAndDismiss() {
        val dialog = EditProfileDialog(context, mockTelegramManager)
        dialog.show()

        val etFirst = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_first_name).editText
        etFirst.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))

        val handled =
            dialog.dispatchKeyEvent(
                KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT),
            )

        assertTrue("Soft Right key should be handled", handled)
        assertFalse("Dialog should dismiss on Soft Right key", dialog.isShowing)
        assertEquals("A", etFirst.text.toString())

        val dialog2 = EditProfileDialog(context, mockTelegramManager)
        dialog2.show()
        val etFirst2 = dialog2.findViewById<LabeledInputView>(R.id.liv_edit_profile_first_name).editText
        etFirst2.requestFocus()
        assertTrue(dialog2.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3)))
        assertTrue(dialog2.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_3)))

        val backHandled =
            dialog2.dispatchKeyEvent(
                KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK),
            )

        assertTrue("Back key should be handled", backHandled)
        assertFalse("Dialog should dismiss on Back key", dialog2.isShowing)
        assertEquals("D", etFirst2.text.toString())
    }

    @Test
    fun testDismissCommitsPendingCharacter() {
        val dialog = EditProfileDialog(context, mockTelegramManager)
        dialog.show()

        val etFirst = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_first_name).editText
        etFirst.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))

        dialog.dismiss()

        assertEquals("A", etFirst.text.toString())
        assertFalse(dialog.isShowing)
    }

    @Test
    fun testSaveDelegatesCommittedValuesAndDismissesOnSuccess() {
        var updatedCallbackCalled = false
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val callback = invocation.getArgument(4) as (Boolean, String?) -> Unit
            callback(true, null)
            null
        }.`when`(mockTelegramManager).updateProfile(
            anyKotlin(),
            anyKotlin(),
            anyKotlin(),
            anyKotlin(),
            anyKotlin(),
        )

        val dialog =
            EditProfileDialog(
                context = context,
                telegramManager = mockTelegramManager,
                onProfileUpdated = { updatedCallbackCalled = true },
            )
        dialog.show()

        val etFirst = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_first_name).editText
        val etLast = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_last_name).editText
        val etUsername = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_username).editText
        val etBio = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_bio).editText

        etFirst.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        etLast.setText("  Hopper ")
        etUsername.setText(" grace ")
        etBio.setText(" Compiler pioneer ")

        dialog.findViewById<Button>(R.id.btn_edit_profile_save).performClick()

        verify(mockTelegramManager, times(1)).updateProfile(
            eqKotlin("A"),
            eqKotlin("Hopper"),
            eqKotlin("Compiler pioneer"),
            eqKotlin("grace"),
            anyKotlin(),
        )
        assertTrue(updatedCallbackCalled)
        assertFalse("Dialog should dismiss after successful update", dialog.isShowing)
    }

    @Test
    fun testSaveErrorShowsInlineErrorAndAllowsRetry() {
        var shouldSucceed = false
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            val callback = invocation.getArgument(4) as (Boolean, String?) -> Unit
            if (shouldSucceed) {
                callback(true, null)
            } else {
                callback(false, "USERNAME_OCCUPIED")
            }
            null
        }.`when`(mockTelegramManager).updateProfile(
            anyKotlin(),
            anyKotlin(),
            anyKotlin(),
            anyKotlin(),
            anyKotlin(),
        )

        val dialog = EditProfileDialog(context, mockTelegramManager)
        dialog.show()

        val btnSave = dialog.findViewById<Button>(R.id.btn_edit_profile_save)
        val tvError = dialog.findViewById<TextView>(R.id.tv_edit_profile_error)

        btnSave.performClick()

        assertTrue("Dialog should remain open on update error", dialog.isShowing)
        assertEquals(View.VISIBLE, tvError.visibility)
        assertTrue(tvError.text.toString().contains("USERNAME_OCCUPIED"))
        assertTrue("Save button should be re-enabled after error", btnSave.isEnabled)

        shouldSucceed = true
        btnSave.performClick()
        assertFalse("Dialog should dismiss after retry succeeds", dialog.isShowing)
    }

    @Test
    fun testRapidSaveSoftkeyPressesPreventDuplicateSubmissions() {
        var capturedCallback: ((Boolean, String?) -> Unit)? = null
        doAnswer { invocation ->
            @Suppress("UNCHECKED_CAST")
            capturedCallback = invocation.getArgument(4) as (Boolean, String?) -> Unit
            null
        }.`when`(mockTelegramManager).updateProfile(
            anyKotlin(),
            anyKotlin(),
            anyKotlin(),
            anyKotlin(),
            anyKotlin(),
        )

        val dialog = EditProfileDialog(context, mockTelegramManager)
        dialog.show()

        val etFirst = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_first_name).editText
        etFirst.requestFocus()

        val centerEvent = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
        dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, centerEvent)
        dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_CENTER, centerEvent)
        dialog.findViewById<Button>(R.id.btn_edit_profile_save).performClick()

        verify(mockTelegramManager, times(1)).updateProfile(
            anyKotlin(),
            anyKotlin(),
            anyKotlin(),
            anyKotlin(),
            anyKotlin(),
        )

        capturedCallback?.invoke(true, null)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun testExplicitDirectionalFocusOrder() {
        val dialog = EditProfileDialog(context, mockTelegramManager)
        dialog.show()

        val etFirst = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_first_name).editText
        val etLast = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_last_name).editText
        val etUsername = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_username).editText
        val etBio = dialog.findViewById<LabeledInputView>(R.id.liv_edit_profile_bio).editText
        val btnSave = dialog.findViewById<Button>(R.id.btn_edit_profile_save)
        val btnCancel = dialog.findViewById<Button>(R.id.btn_edit_profile_cancel)

        assertEquals(R.id.btn_edit_profile_cancel, etFirst.nextFocusUpId)
        assertEquals(R.id.liv_edit_profile_last_name, etFirst.nextFocusDownId)
        assertEquals(R.id.liv_edit_profile_first_name, etLast.nextFocusUpId)
        assertEquals(R.id.liv_edit_profile_username, etLast.nextFocusDownId)
        assertEquals(R.id.liv_edit_profile_last_name, etUsername.nextFocusUpId)
        assertEquals(R.id.liv_edit_profile_bio, etUsername.nextFocusDownId)
        assertEquals(R.id.liv_edit_profile_username, etBio.nextFocusUpId)
        assertEquals(R.id.btn_edit_profile_save, etBio.nextFocusDownId)
        assertEquals(R.id.liv_edit_profile_bio, btnSave.nextFocusUpId)
        assertEquals(R.id.btn_edit_profile_cancel, btnSave.nextFocusDownId)
        assertEquals(R.id.btn_edit_profile_save, btnCancel.nextFocusUpId)
        assertEquals(R.id.liv_edit_profile_first_name, btnCancel.nextFocusDownId)
        dialog.dismiss()
    }

    @Test
    fun testEditProfileDialogDefaultsToSavedKeypadTimeoutAndRespectsOverride() {
        val prefs = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)

        prefs.edit().clear().commit()
        val defaultDialog = EditProfileDialog(context, mockTelegramManager)
        defaultDialog.show()
        assertEquals(4, defaultDialog.engines.size)
        assertTrue(defaultDialog.engines.values.all { it.timeoutMs == 500L })
        defaultDialog.dismiss()

        prefs.edit().putLong("keypad_timeout_ms", 900L).commit()
        val slowDialog = EditProfileDialog(context, mockTelegramManager)
        slowDialog.show()
        assertTrue(slowDialog.engines.values.all { it.timeoutMs == 900L })
        slowDialog.dismiss()

        prefs.edit().putLong("keypad_timeout_ms", 300L).commit()
        val fastDialog = EditProfileDialog(context, mockTelegramManager)
        fastDialog.show()
        assertTrue(fastDialog.engines.values.all { it.timeoutMs == 300L })
        fastDialog.dismiss()

        prefs.edit().putLong("keypad_timeout_ms", 42L).commit()
        val invalidDialog = EditProfileDialog(context, mockTelegramManager)
        invalidDialog.show()
        assertTrue(invalidDialog.engines.values.all { it.timeoutMs == 500L })
        invalidDialog.dismiss()

        prefs.edit().putLong("keypad_timeout_ms", 900L).commit()
        val overrideDialog = EditProfileDialog(context, mockTelegramManager, timeoutMs = 300L)
        overrideDialog.show()
        assertTrue(overrideDialog.engines.values.all { it.timeoutMs == 300L })
        overrideDialog.dismiss()

        prefs.edit().clear().commit()
    }
}
