package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.Button
import android.widget.ScrollView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
class PasscodeResetConfirmDialogTest {
    private fun appContext(): Application {
        val context: Application = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        return context
    }

    @Test
    fun overflowingPasscodeResetDialogFocusesCancelScrollsWithDpadAndBlocksLeftSoftkey() {
        var confirmed = false
        val dialog =
            DestructiveActionDialog(
                context = appContext(),
                spec = buildPasscodeResetSpec(),
                onConfirm = { confirmed = true },
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val btnCancel = dialog.findViewById<Button>(R.id.btn_destructive_cancel)
        val btnConfirm = dialog.findViewById<Button>(R.id.btn_destructive_confirm)
        val scrollView = dialog.findViewById<ScrollView>(R.id.scroll_destructive_message)
        assertNotNull(btnCancel)
        assertNotNull(btnConfirm)
        assertNotNull(scrollView)
        assertTrue("Initial focus should be on Cancel", btnCancel.isFocused)
        assertTrue(scrollView.isFocusable)
        assertTrue(scrollView.isFocusableInTouchMode)
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, scrollView.descendantFocusability)
        assertNotNull(scrollView.background)

        scrollView.layout(0, 0, 240, 140)
        scrollView.getChildAt(0).layout(0, 0, 240, 480)

        // Pressing D-pad Up from Cancel enters the scrollable message area
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue("Expected ScrollView to gain focus on D-pad Up from Cancel", scrollView.isFocused)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected passcode reset ScrollView to scroll down", scrollView.scrollY > 0)

        scrollView.scrollTo(0, 180)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected passcode reset ScrollView to scroll up", scrollView.scrollY < 180)

        // Left softkey must NOT confirm or dismiss
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)))
        assertFalse(confirmed)
        assertTrue(dialog.isShowing)

        // Focusing Log Out & Reset button and pressing Center confirms
        btnConfirm.requestFocus()
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertTrue(confirmed)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun rightSoftkeyDismissesWithoutConfirmingAfterScrolling() {
        var confirmed = false
        val dialog =
            DestructiveActionDialog(
                context = appContext(),
                spec = buildPasscodeResetSpec(),
                onConfirm = { confirmed = true },
            )
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val scrollView = dialog.findViewById<ScrollView>(R.id.scroll_destructive_message)
        scrollView.layout(0, 0, 240, 140)
        scrollView.getChildAt(0).layout(0, 0, 240, 480)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.idleMainLooper()

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)))
        assertFalse(confirmed)
        assertFalse(dialog.isShowing)
    }
}
