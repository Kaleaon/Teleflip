// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.app.Activity
import android.view.KeyEvent
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class SavedMessagesHubDialogTest {
    private fun createActivity(themeResId: Int = R.style.Theme_TeleFlip): AppCompatActivity {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java)
        controller.get().setTheme(themeResId)
        return controller.setup().get()
    }

    private fun sampleRows(
        count: Int,
        onPicked: (String) -> Unit,
    ): List<SavedHubRow> =
        (1..count).map { idx ->
            SavedHubRow(
                id = "row_$idx",
                title = "Topic $idx",
                subtitle = "Preview $idx",
                action = { onPicked("row_$idx") },
            )
        }

    @Test
    fun digitShortcutAndPaginationWorkEndToEnd() {
        val activity: Activity = createActivity()
        var picked: String? = null
        val dialog =
            SavedMessagesHubDialog(
                context = activity,
                items = sampleRows(12) { picked = it },
                totalCountLabel = "12",
            )
        dialog.show()

        val title = dialog.findViewById<TextView>(R.id.tv_saved_hub_title)
        assertTrue(title.text.toString().contains("1/2"))
        assertEquals(0, dialog.currentPage)

        // D-pad Right advances to page 2 (items 10..12)
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertEquals(1, dialog.currentPage)
        assertTrue(title.text.toString().contains("2/2"))

        // Pressing digit 2 on page 2 activates item 11 ("row_11") and dismisses
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals("row_11", picked)
        assertFalse(dialog.isShowing)
    }

    @Test
    fun optionsSoftkeyAndLightThemeRenderCleanly() {
        val activity = createActivity(R.style.Theme_TeleFlip_Light)
        var optionsOpened = false
        val dialog =
            SavedMessagesHubDialog(
                context = activity,
                items = sampleRows(3) {},
                totalCountLabel = "3",
                statusMessage = "Tags require Telegram Premium",
                onOptions = { optionsOpened = true },
            )
        dialog.show()

        val status = dialog.findViewById<TextView>(R.id.tv_saved_hub_status)
        assertEquals("Tags require Telegram Premium", status.text.toString())

        // LSK triggers Options
        assertTrue(dialog.onKeyDown(KeyEvent.KEYCODE_MENU, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MENU)))
        assertTrue(optionsOpened)
        assertFalse(dialog.isShowing)
    }
}
