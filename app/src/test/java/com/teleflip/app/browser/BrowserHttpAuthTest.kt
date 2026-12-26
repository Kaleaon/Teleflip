// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.view.KeyEvent
import android.webkit.HttpAuthHandler
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.input.InputMode
import com.teleflip.app.ui.KeypadTextDialog
import com.teleflip.app.ui.LabeledInputView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.times
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoMoreInteractions
import org.robolectric.Robolectric
import org.robolectric.shadows.ShadowDialog

@RunWith(AndroidJUnit4::class)
class BrowserHttpAuthTest {
    @Test
    fun `host is trimmed for the title`() {
        assertEquals("router.local", BrowserHttpAuth.hostLabel("  router.local "))
        assertEquals("192.168.1.1", BrowserHttpAuth.hostLabel("192.168.1.1"))
    }

    @Test
    fun `missing host reads as empty`() {
        assertEquals("", BrowserHttpAuth.hostLabel(null))
        assertEquals("", BrowserHttpAuth.hostLabel(""))
        assertEquals("", BrowserHttpAuth.hostLabel("   "))
    }

    @Test
    fun `realm is trimmed and kept whole when short`() {
        assertEquals("Members only", BrowserHttpAuth.realmText("  Members only "))
    }

    @Test
    fun `missing realm reads as empty`() {
        assertEquals("", BrowserHttpAuth.realmText(null))
        assertEquals("", BrowserHttpAuth.realmText(""))
        assertEquals("", BrowserHttpAuth.realmText("  \n\t "))
    }

    @Test
    fun `realm control characters are stripped`() {
        assertEquals("SafeArea", BrowserHttpAuth.realmText("Safe\u0007Area"))
        assertEquals("ab", BrowserHttpAuth.realmText("a\u001Bb"))
    }

    @Test
    fun `long realm is capped with an ellipsis`() {
        val realm = "x".repeat(BrowserHttpAuth.MAX_REALM_LENGTH + 40)
        val shown = BrowserHttpAuth.realmText(realm)
        assertEquals(BrowserHttpAuth.MAX_REALM_LENGTH + 1, shown.length)
        assertEquals("…", shown.takeLast(1))
    }

    @Test
    fun `backing out of either step cancels, never signs in`() {
        assertEquals(BrowserHttpAuth.Choice.CANCEL, BrowserHttpAuth.choiceForCancel())
        assertFalse(BrowserHttpAuth.proceeds(BrowserHttpAuth.choiceForCancel()))
    }

    @Test
    fun `only sign in sends the credentials`() {
        assertTrue(BrowserHttpAuth.proceeds(BrowserHttpAuth.Choice.SIGN_IN))
        assertFalse(BrowserHttpAuth.proceeds(BrowserHttpAuth.Choice.CANCEL))
    }

    @Test
    fun `the username step is asked only while the browser is still there`() {
        assertTrue(BrowserHttpAuth.shouldAsk(activityGone = false))
        assertFalse(BrowserHttpAuth.shouldAsk(activityGone = true))
    }

    @Test
    fun `the password step is asked only while the browser is still there`() {
        // The same gate guards the second step: leaving after
        // the username cancels instead of asking for a password
        // on a dead screen.
        assertTrue(BrowserHttpAuth.shouldAsk(activityGone = false))
        assertFalse(BrowserHttpAuth.shouldAsk(activityGone = true))
    }

    @Test
    fun `sign in sends the credentials only while the browser is still there`() {
        assertTrue(
            BrowserHttpAuth.shouldProceed(
                activityGone = false,
                choice = BrowserHttpAuth.Choice.SIGN_IN,
            ),
        )
        assertFalse(
            BrowserHttpAuth.shouldProceed(
                activityGone = true,
                choice = BrowserHttpAuth.Choice.SIGN_IN,
            ),
        )
    }

    @Test
    fun `cancel never sends the credentials, gone or not`() {
        assertFalse(
            BrowserHttpAuth.shouldProceed(
                activityGone = false,
                choice = BrowserHttpAuth.Choice.CANCEL,
            ),
        )
        assertFalse(
            BrowserHttpAuth.shouldProceed(
                activityGone = true,
                choice = BrowserHttpAuth.Choice.CANCEL,
            ),
        )
        assertFalse(
            BrowserHttpAuth.shouldProceed(
                activityGone = false,
                choice = BrowserHttpAuth.choiceForCancel(),
            ),
        )
        assertFalse(
            BrowserHttpAuth.shouldProceed(
                activityGone = true,
                choice = BrowserHttpAuth.choiceForCancel(),
            ),
        )
    }

    @Test
    fun `destroy during username step dismisses dialog and cancels handler once`() {
        val activity =
            Robolectric.buildActivity(AppCompatActivity::class.java).setup().get().apply {
                setTheme(R.style.Theme_TeleFlip)
            }
        val controller = BrowserHttpAuthController(activity)
        val handler = mock(HttpAuthHandler::class.java)

        controller.onReceivedHttpAuthRequest(handler, "router.local", "Admin")
        val usernameDialog = ShadowDialog.getLatestDialog()
        assertNotNull(usernameDialog)
        assertTrue(usernameDialog.isShowing)

        controller.destroy()
        controller.destroy()

        assertFalse(usernameDialog.isShowing)
        verify(handler, times(1)).cancel()
        verifyNoMoreInteractions(handler)
    }

    @Test
    fun `destroy during password step dismisses password dialog and cancels handler once`() {
        val activity =
            Robolectric.buildActivity(AppCompatActivity::class.java).setup().get().apply {
                setTheme(R.style.Theme_TeleFlip)
            }
        val controller = BrowserHttpAuthController(activity)
        val handler = mock(HttpAuthHandler::class.java)

        controller.onReceivedHttpAuthRequest(handler, "router.local", "Admin")
        val usernameDialog = ShadowDialog.getLatestDialog()
        assertNotNull(usernameDialog)
        usernameDialog.findViewById<Button>(R.id.btn_keypad_text_submit).performClick()

        val passwordDialog = ShadowDialog.getLatestDialog()
        assertNotNull(passwordDialog)
        assertNotSame(usernameDialog, passwordDialog)
        assertTrue(passwordDialog.isShowing)

        controller.destroy()
        controller.destroy()

        assertFalse(passwordDialog.isShowing)
        verify(handler, times(1)).cancel()
        verifyNoMoreInteractions(handler)
    }

    @Test
    fun `username and password prompts start in lowercase mode`() {
        val activity =
            Robolectric.buildActivity(AppCompatActivity::class.java).setup().get().apply {
                setTheme(R.style.Theme_TeleFlip)
            }
        val controller = BrowserHttpAuthController(activity)
        val handler = mock(HttpAuthHandler::class.java)

        controller.onReceivedHttpAuthRequest(handler, "router.local", "Admin")
        val usernameDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        val usernameLiv = usernameDialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input)
        assertEquals(InputMode.LOWER, usernameDialog.engine!!.currentMode)
        assertEquals("[#] abc", usernameLiv.modeView.text.toString())
        usernameDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        usernameDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2))
        usernameDialog.findViewById<Button>(R.id.btn_keypad_text_submit).performClick()

        val passwordDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        val passwordLiv = passwordDialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input)
        assertEquals(InputMode.LOWER, passwordDialog.engine!!.currentMode)
        assertEquals("[#] abc", passwordLiv.modeView.text.toString())
        passwordDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_3))
        passwordDialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_3))
        passwordDialog.findViewById<Button>(R.id.btn_keypad_text_submit).performClick()

        verify(handler, times(1)).proceed("a", "d")
        verifyNoMoreInteractions(handler)
    }
}
