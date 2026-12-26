// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.os.Looper
import android.view.KeyEvent
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class ChatListStarSearchShortcutTest {
    private fun sampleChat(
        id: Long = 1L,
        title: String = "Alex Rivera",
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "Hello",
            time = "14:22",
            unreadCount = 0,
            chatType = ChatType.DIRECT,
            avatarLetters = title.take(2).uppercase(),
            lastMessageId = id * 100L,
        )

    private fun extractTelegramManager(activity: MainActivity): TelegramManager {
        val field = MainActivity::class.java.getDeclaredField("telegramManager")
        field.isAccessible = true
        return field.get(activity) as TelegramManager
    }

    private fun showChatList(activity: MainActivity) {
        val method = MainActivity::class.java.getDeclaredMethod("showChatListScreen")
        method.isAccessible = true
        method.invoke(activity)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun showSettings(activity: MainActivity) {
        val method = MainActivity::class.java.getDeclaredMethod("showSettingsScreen")
        method.isAccessible = true
        method.invoke(activity)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun starKeyOnChatListOpensGlobalSearchOnceAndIgnoresRepeats() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        extractTelegramManager(activity).setChatsForTesting(listOf(sampleChat()))
        showChatList(activity)

        val hintText = activity.findViewById<TextView>(R.id.tv_chat_list_hint)?.text?.toString()
        assertEquals("* Search  ·  # Next unread  ·  0 Settings", hintText)

        ShadowDialog.reset()

        val starDown = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR, 0)
        assertTrue("KEYCODE_STAR ACTION_DOWN must be consumed on chat list", activity.dispatchKeyEvent(starDown))
        shadowOf(Looper.getMainLooper()).idle()

        val firstDialog = ShadowDialog.getLatestDialog() as? SearchDialog
        assertNotNull("Pressing * on chat list should open SearchDialog", firstDialog)
        assertFalse("Global search dialog must not be chat-scoped", firstDialog!!.isChatScoped)
        assertEquals(1, ShadowDialog.getShownDialogs().count { it is SearchDialog })

        val starRepeat = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR, 1)
        assertTrue("Repeated KEYCODE_STAR must be consumed on chat list", activity.dispatchKeyEvent(starRepeat))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(
            "Held * key repeat must not stack another SearchDialog",
            1,
            ShadowDialog.getShownDialogs().count { it is SearchDialog },
        )

        // Once SearchDialog is open, pressing * inside the dialog opens SymbolsDialog rather than stacking SearchDialog
        val dialogStarDown = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR, 0)
        assertTrue("SearchDialog must handle KEYCODE_STAR for its input", firstDialog.dispatchKeyEvent(dialogStarDown))
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(
            "Pressing * inside SearchDialog should open SymbolsDialog",
            ShadowDialog.getLatestDialog() is SymbolsDialog,
        )
        assertEquals(1, ShadowDialog.getShownDialogs().count { it is SearchDialog })

        ShadowDialog.getLatestDialog()?.dismiss()
        firstDialog.dismiss()
    }

    @Test
    fun starKeyOnSettingsDoesNotOpenGlobalSearchDialog() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        extractTelegramManager(activity).setChatsForTesting(listOf(sampleChat()))
        showChatList(activity)
        showSettings(activity)

        ShadowDialog.reset()

        val starDown = KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_STAR, 0)
        activity.dispatchKeyEvent(starDown)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(
            "KEYCODE_STAR must stay scoped to Screen.CHAT_LIST and not open SearchDialog on Settings",
            0,
            ShadowDialog.getShownDialogs().count { it is SearchDialog },
        )
    }
}
