// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.UnreadDividerPolicy
import com.teleflip.app.telegram.TelegramManager
import org.drinkless.tdlib.TdApi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UnreadAnchorAndDividerTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        TelegramManager.resetInstanceForTesting()
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
    }

    @After
    fun tearDown() {
        TelegramManager.resetInstanceForTesting()
    }

    @Test
    fun tdlibChatAndUpdateChatReadInboxTrackLastReadInboxMessageId() {
        val manager = TelegramManager.getInstance(context)
        val tdChat =
            TdApi.Chat().apply {
                id = 777L
                title = "Neighborhood Watch"
                type = TdApi.ChatTypeBasicGroup(99L)
                unreadCount = 5
                lastReadInboxMessageId = 100L
            }
        manager.addOrUpdateChatForTesting(tdChat)
        manager.flushChatListNowForTesting()

        val initial = manager.chats.value.first { it.id == 777L }
        assertEquals(5, initial.unreadCount)
        assertEquals(100L, initial.lastReadInboxMessageId)

        manager.onResult(TdApi.UpdateChatReadInbox(777L, 103L, 2))
        manager.flushChatListNowForTesting()

        val updated = manager.chats.value.first { it.id == 777L }
        assertEquals(2, updated.unreadCount)
        assertEquals(103L, updated.lastReadInboxMessageId)
    }

    @Test
    fun messageAdapterBindsNonFocusableUnreadDividerOnlyAboveFirstUnreadRow() {
        val adapter = MessageAdapter()
        val messages =
            listOf(
                MessageModel(id = 10L, chatId = 1L, senderName = "Devon", text = "Read 1", time = "14:10", isOutbound = false),
                MessageModel(id = 20L, chatId = 1L, senderName = "Devon", text = "Read 2", time = "14:12", isOutbound = false),
                MessageModel(id = 30L, chatId = 1L, senderName = "Maya", text = "Unread 1", time = "14:18", isOutbound = false),
                MessageModel(id = 40L, chatId = 1L, senderName = "Priya", text = "Unread 2", time = "14:19", isOutbound = false),
            )
        adapter.setUnreadDividerAnchor(lastReadInboxMessageId = 20L, unreadCount = 2)
        adapter.submitList(messages)

        val parent = FrameLayout(context)
        for (pos in messages.indices) {
            val holder = adapter.onCreateViewHolder(parent, 0)
            adapter.onBindViewHolder(holder, pos)
            val tvDivider = holder.itemView.findViewById<TextView>(R.id.tv_unread_divider)
            val layoutDivider = holder.itemView.findViewById<View>(R.id.layout_unread_divider)
            assertFalse("tv_unread_divider must never be focusable", tvDivider.isFocusable)
            assertFalse("layout_unread_divider must never be focusable", layoutDivider.isFocusable)
            if (pos == 2) {
                assertEquals(View.VISIBLE, tvDivider.visibility)
                assertEquals(View.VISIBLE, layoutDivider.visibility)
                assertEquals(UnreadDividerPolicy.DIVIDER_LABEL, tvDivider.text.toString())
            } else {
                assertEquals(View.GONE, tvDivider.visibility)
                assertEquals(View.GONE, layoutDivider.visibility)
            }
        }
    }
}
