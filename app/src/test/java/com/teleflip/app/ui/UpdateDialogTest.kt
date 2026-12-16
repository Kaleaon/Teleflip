// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.update.UpdateInfo
import com.teleflip.app.update.UpdateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
class UpdateDialogTest {
    private fun appContext(): Application {
        val context: Application = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
        return context
    }

    @Test
    fun cancelledWithInfoTriggersDownloadOnLeftAndCenterSoftkeys() {
        val downloaded = mutableListOf<UpdateInfo>()
        val dialog = UpdateDialog(appContext(), onDownload = { downloaded.add(it) })
        dialog.show()
        dialog.render(UpdateState.Cancelled(UPDATE_INFO))

        assertEquals("Resume", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("Resume", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(listOf(UPDATE_INFO, UPDATE_INFO), downloaded)
        dialog.dismiss()
    }

    @Test
    fun cancelledWithoutInfoDoesNotTriggerDownload() {
        val downloaded = mutableListOf<UpdateInfo>()
        val dialog = UpdateDialog(appContext(), onDownload = { downloaded.add(it) })
        dialog.show()
        dialog.render(UpdateState.Cancelled())

        assertEquals("", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(downloaded.isEmpty())
        dialog.dismiss()
    }

    @Test
    fun errorWithInfoTriggersDownloadOnLeftAndCenterSoftkeys() {
        val downloaded = mutableListOf<UpdateInfo>()
        val dialog = UpdateDialog(appContext(), onDownload = { downloaded.add(it) })
        dialog.show()
        dialog.render(UpdateState.Error("Update download failed: network error", UPDATE_INFO))

        assertEquals("Retry", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("Retry", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(listOf(UPDATE_INFO, UPDATE_INFO), downloaded)
        dialog.dismiss()
    }

    @Test
    fun errorWithoutInfoDoesNotTriggerDownload() {
        val downloaded = mutableListOf<UpdateInfo>()
        val dialog = UpdateDialog(appContext(), onDownload = { downloaded.add(it) })
        dialog.show()
        dialog.render(UpdateState.Error("Could not check for updates — no connection"))

        assertEquals("", dialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("", dialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())

        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT))
        dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(downloaded.isEmpty())
        dialog.dismiss()
    }

    @Test
    fun overflowingUpdateDialogScrollsWithDpadResetsOnRenderAndPreservesSoftkeys() {
        val downloaded = mutableListOf<UpdateInfo>()
        var closed = false
        val dialog =
            UpdateDialog(
                appContext(),
                onDownload = { downloaded.add(it) },
                onClosed = { closed = true },
            )
        dialog.show()
        dialog.render(UpdateState.UpdateAvailable(UPDATE_INFO))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val scrollView = dialog.findViewById<ScrollView>(R.id.scroll_update_body)
        assertNotNull(scrollView)
        assertTrue(scrollView.isFocused)
        assertTrue(scrollView.isFocusable)
        assertTrue(scrollView.isFocusableInTouchMode)
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, scrollView.descendantFocusability)
        assertNotNull(scrollView.background)

        scrollView.layout(0, 0, 240, 180)
        scrollView.getChildAt(0).layout(0, 0, 240, 600)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected update ScrollView to scroll down", scrollView.scrollY > 0)

        scrollView.scrollTo(0, 220)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        ShadowLooper.idleMainLooper()
        assertTrue("Expected update ScrollView to scroll up", scrollView.scrollY < 220)

        // Rendering a new state must reset the scroll offset to 0.
        scrollView.scrollTo(0, 180)
        assertEquals(180, scrollView.scrollY)
        dialog.render(UpdateState.Error("Download failed: timeout", UPDATE_INFO))
        assertEquals(0, scrollView.scrollY)

        // Softkeys still work after scrolling and re-rendering.
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_LEFT)))
        assertEquals(listOf(UPDATE_INFO), downloaded)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SOFT_RIGHT)))
        assertTrue(closed)
        assertFalse(dialog.isShowing)
    }

    companion object {
        private val UPDATE_INFO =
            UpdateInfo(
                versionCode = 8,
                versionName = "1.0.7",
                apkUrl = "https://github.com/Kaleaon/Teleflip/releases/download/v1.0.7/TeleFlip-1.0.7.apk",
                sha256 = "a".repeat(64),
                sizeBytes = 44_040_192L,
            )
    }
}
