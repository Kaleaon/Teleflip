// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.MainActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.TelegramManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.ShadowDialog

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class UnreadTabAndBulkReadTest {
    private fun chat(
        id: Long,
        title: String,
        unreadCount: Int = 0,
        isMarkedUnread: Boolean = false,
        isArchived: Boolean = false,
        chatType: ChatType = ChatType.GROUP,
    ): ChatModel =
        ChatModel(
            id = id,
            title = title,
            lastMessage = "Last message",
            time = "12:00",
            unreadCount = unreadCount,
            chatType = chatType,
            avatarLetters = title.take(2).uppercase(),
            isMarkedUnread = isMarkedUnread,
            isArchived = isArchived,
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

    private fun extractOptionsDialogs(activity: MainActivity): ChatListOptionsDialogs {
        val field = MainActivity::class.java.getDeclaredField("chatListOptionsDialogs\$delegate")
        field.isAccessible = true
        val lazy = field.get(activity) as Lazy<*>
        return lazy.value as ChatListOptionsDialogs
    }

    @Test
    fun dpadRightFromAllSelectsUnreadTabFiltersNonArchivedUnreadAndShowsLiveCount() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val tm = extractTelegramManager(activity)
        tm.setChatsForTesting(
            listOf(
                chat(1L, "Read Chat", unreadCount = 0),
                chat(2L, "Family Group", unreadCount = 3),
                chat(3L, "Marked Unread", unreadCount = 0, isMarkedUnread = true),
                chat(4L, "Archived Unread", unreadCount = 5, isArchived = true),
            ),
        )
        showChatList(activity)

        val tabAll = activity.findViewById<TextView>(R.id.tab_all)
        val tabUnread = activity.findViewById<TextView>(R.id.tab_unread)
        assertNotNull(tabUnread)
        assertNull("Unread tab must not attach OnFocusChangeListener", tabUnread.onFocusChangeListener)
        assertEquals("Unread (2)", tabUnread.text.toString())
        assertTrue(tabAll.isSelected)

        // Focus All tab and press D-pad right -> selects Unread tab
        tabAll.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue("Unread tab should be selected after D-pad right from All", tabUnread.isSelected)
        assertFalse(tabAll.isSelected)

        val rv = activity.findViewById<RecyclerView>(R.id.rv_chats)
        val adapter = rv.adapter as ChatListAdapter
        // ListAdapter diffs on a background executor; CI #1896
        // read currentList before it landed. Wait like the
        // pound-key test below already does.
        val deadline = System.currentTimeMillis() + 2_000L
        while (adapter.currentList.map { it.id } != listOf(2L, 3L) && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertEquals(listOf(2L, 3L), adapter.currentList.map { it.id })
    }

    @Test
    fun poundKeyJumpsToNextUnreadWrapsAndNotifiesWhenNone() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val tm = extractTelegramManager(activity)
        tm.setChatsForTesting(
            listOf(
                chat(1L, "Read 1", unreadCount = 0),
                chat(2L, "Unread 1", unreadCount = 2),
                chat(3L, "Read 2", unreadCount = 0),
                chat(4L, "Unread 2", unreadCount = 0, isMarkedUnread = true),
            ),
        )
        showChatList(activity)

        val rv = activity.findViewById<RecyclerView>(R.id.rv_chats)
        rv.measure(
            View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY),
        )
        rv.layout(0, 0, 320, 480)
        shadowOf(Looper.getMainLooper()).idle()

        // Press # -> focuses index 1 (Unread 1)
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, rv.getChildAdapterPosition(rv.focusedChild))

        // Press # -> focuses index 3 (Unread 2)
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(3, rv.getChildAdapterPosition(rv.focusedChild))

        // Press # -> wraps back to index 1 (Unread 1)
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, rv.getChildAdapterPosition(rv.focusedChild))

        // Clear all unread and press # -> shows status notice
        val adapter = rv.adapter as ChatListAdapter
        tm.setChatsForTesting(listOf(chat(1L, "Read 1", unreadCount = 0)))
        val deadline = System.currentTimeMillis() + 2_000L
        while (adapter.currentList.size != 1 && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, adapter.currentList.size)
        StatusMessageDispatcher.clearDispatchedStatusesForTesting()
        activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_POUND))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("No unread chats in this tab", StatusMessageDispatcher.latestDispatchedMessageForTesting())
    }

    @Test
    fun markAllReadOnPageOneConfirmsClearsBothKindsAndTransitionsUnreadTabToAllCaughtUp() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val tm = extractTelegramManager(activity)
        tm.setChatsForTesting(
            listOf(
                chat(10L, "Family Group", unreadCount = 3),
                chat(20L, "Manual Unread", unreadCount = 0, isMarkedUnread = true),
                chat(30L, "Archived Unread", unreadCount = 7, isArchived = true),
            ),
        )
        showChatList(activity)

        // Switch to Unread tab via focus + click
        val tabUnread = activity.findViewById<TextView>(R.id.tab_unread)
        tabUnread.requestFocus()
        tabUnread.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(tabUnread.isSelected)
        assertEquals("Unread (2)", tabUnread.text.toString())

        // Open Chat Options -> More Tools and verify Mark all read is on page 1 (first 9 items)
        extractOptionsDialogs(activity).showChatListOptionsMenu()
        shadowOf(Looper.getMainLooper()).idle()

        val rootMenuDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Expected Chat Options dialog to open", rootMenuDialog)
        val optionsField = OptionsMenuDialog::class.java.getDeclaredField("options")
        optionsField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val rootOptions = optionsField.get(rootMenuDialog) as List<MenuOption>
        val moreToolsOption = rootOptions.firstOrNull { it.title.contains("More Tools") }
        assertNotNull("Expected More Tools option in Chat Options", moreToolsOption)
        moreToolsOption!!.action()
        rootMenuDialog?.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        val menuDialog = ShadowDialog.getLatestDialog() as? OptionsMenuDialog
        assertNotNull("Expected More Tools OptionsMenuDialog to open", menuDialog)
        @Suppress("UNCHECKED_CAST")
        val options = optionsField.get(menuDialog) as List<MenuOption>
        val markAllIdx = options.indexOfFirst { it.title.contains("Mark all read", ignoreCase = true) }
        assertTrue("Mark all read must be on page 1 of More Tools (index 0..8), was $markAllIdx", markAllIdx in 0..8)

        // Trigger Mark all read -> opens confirmation dialog listing tab name and count
        options[markAllIdx].action()
        menuDialog?.dismiss()
        shadowOf(Looper.getMainLooper()).idle()

        val confirmDialog = ShadowDialog.getLatestDialog() as? DestructiveActionDialog
        assertNotNull("Expected confirmation dialog", confirmDialog)
        val messageText = confirmDialog!!.findViewById<TextView>(R.id.tv_destructive_message)?.text.toString()
        assertTrue("Confirmation must mention tab name Unread: $messageText", messageText.contains("Unread"))
        assertTrue("Confirmation must mention count 2: $messageText", messageText.contains("2"))

        // Confirm -> clears non-archived unread chats, leaves archived chat untouched
        confirmDialog.findViewById<Button>(R.id.btn_destructive_confirm)?.performClick()
        tm.flushChatListNowForTesting()
        shadowOf(Looper.getMainLooper()).idle()

        val chatsAfter = tm.chats.value.associateBy { it.id }
        assertEquals(0, chatsAfter[10L]?.unreadCount)
        assertFalse(chatsAfter[20L]?.isMarkedUnread == true)
        assertEquals("Archived chat must not be cleared from Unread tab", 7, chatsAfter[30L]?.unreadCount)

        // Unread tab transitions cleanly to All caught up empty state and keeps focus on tab bar
        assertEquals("Unread", tabUnread.text.toString())
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.layout_empty_state).visibility)
        assertEquals("All caught up", activity.findViewById<TextView>(R.id.tv_empty_title).text.toString())
        assertTrue("Focus should remain on Unread tab when list becomes empty", tabUnread.hasFocus())
    }
}
