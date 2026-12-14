// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Application
import android.view.KeyEvent
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.update.UpdateInfo
import com.teleflip.app.update.UpdateState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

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
