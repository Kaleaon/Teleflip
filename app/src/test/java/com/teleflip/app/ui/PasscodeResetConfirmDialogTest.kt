package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.view.ViewGroup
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
    fun overflowingPasscodeResetDialogFocusesScrollViewScrollsWithDpadAndKeepsSoftkeys() {
        var confirmed = false
        val dialog = PasscodeResetConfirmDialog(appContext()) { confirmed = true }
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val scrollView = dialog.findViewById<ScrollView>(R.id.scroll_passcode_reset_confirm)
        assertNotNull(scrollView)
        assertTrue(scrollView.isFocused)
        assertTrue(scrollView.isFocusable)
        assertTrue(scrollView.isFocusableInTouchMode)
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, scrollView.descendantFocusability)
        assertNotNull(scrollView.background)

        scrollView.layout(0, 0, 240, 140)
        scrollView.getChildAt(0).layout(0, 0, 240, 480)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected passcode reset ScrollView to scroll down", scrollView.scrollY > 0)

        scrollView.scrollTo(0, 180)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected passcode reset ScrollView to scroll up", scrollView.scrollY < 180)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)))
        assertTrue(confirmed)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun rightSoftkeyDismissesWithoutConfirmingAfterScrolling() {
        var confirmed = false
        val dialog = PasscodeResetConfirmDialog(appContext()) { confirmed = true }
        dialog.show()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val scrollView = dialog.findViewById<ScrollView>(R.id.scroll_passcode_reset_confirm)
        scrollView.layout(0, 0, 240, 140)
        scrollView.getChildAt(0).layout(0, 0, 240, 480)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.idleMainLooper()

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)))
        assertFalse(confirmed)
        assertFalse(dialog.isShowing)
    }
}
