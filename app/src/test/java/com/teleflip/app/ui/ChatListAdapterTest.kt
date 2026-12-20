package com.teleflip.app.ui

import android.content.Context
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class ChatListAdapterTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
    }

    private fun baseChat(id: Long = 1L) =
        ChatModel(
            id = id,
            title = "Alice",
            lastMessage = "Initial message",
            time = "10:00",
            unreadCount = 1,
            chatType = ChatType.DIRECT,
            avatarLetters = "AL",
        )

    @Test
    fun testFormatChatTitleSkipsBuildStringWhenNoFlags() {
        val plain = baseChat()
        assertSame(plain.title, formatChatTitle(plain))
        assertEquals("🔒 Alice", formatChatTitle(plain.copy(isSecretChat = true)))
        assertEquals("🧵 Alice", formatChatTitle(plain.copy(isForum = true)))
        assertEquals("🔒 🧵 Alice", formatChatTitle(plain.copy(isSecretChat = true, isForum = true)))
    }

    @Test
    fun testMetaSuffixAndContentDescriptionOutput() {
        val plain = baseChat()
        assertEquals("", chatMetaSuffix(plain))
        assertNull(chatMetaContentDescription(plain))

        val rich =
            plain.copy(
                isVerified = true,
                isBot = true,
                publicUsername = "alice_bot",
                hasScheduledMessages = true,
                unreadMentionCount = 2,
                hasProtectedContent = true,
                mentionAlertsOff = true,
                pinnedAlertsOff = true,
                storiesMuted = true,
            )
        // With time present, chatMetaSuffix caps to 1 prioritized suffix (actionable outranks identity/group).
        assertEquals(" · @2", chatMetaSuffix(rich))
        // With blank time, chatMetaSuffix allows up to 2 prioritized suffixes.
        assertEquals(" · @2 · scheduled", chatMetaSuffix(rich.copy(time = "")))
        // Secondary profile alert markers render when no higher-tier suffix is set.
        assertEquals(
            " · mention alerts off · pinned alerts off",
            chatMetaSuffix(plain.copy(time = "", mentionAlertsOff = true, pinnedAlertsOff = true)),
        )
        assertEquals(
            com.teleflip.app.model.MutedStoriesLabel.metaSuffix(true),
            chatMetaSuffix(plain.copy(storiesMuted = true)),
        )
        assertEquals(
            listOfNotNull(
                com.teleflip.app.model.PublicUsernameLabel.contentDescription(rich.publicUsername),
                com.teleflip.app.model.MentionNotificationsLabel.contentDescription(rich.mentionAlertsOff),
                com.teleflip.app.model.PinnedNotificationsLabel.contentDescription(rich.pinnedAlertsOff),
                com.teleflip.app.model.MutedStoriesLabel.contentDescription(rich.storiesMuted),
                com.teleflip.app.model.VerifiedLabel.contentDescription(rich.isVerified),
                com.teleflip.app.model.BotLabel.contentDescription(rich.isBot),
                com.teleflip.app.model.ScheduledMessagesLabel.contentDescription(rich.hasScheduledMessages),
                com.teleflip.app.model.ProtectedContentLabel.contentDescription(canBeSaved = !rich.hasProtectedContent),
            ).joinToString(", "),
            chatMetaContentDescription(rich),
        )
    }

    @Test
    fun testPartialPayloadRebindsOnlyChangedViews() {
        val adapter = ChatListAdapter()
        val initial = baseChat(id = 10L)
        adapter.submitList(listOf(initial))

        val parent = FrameLayout(context)
        val holder = adapter.onCreateViewHolder(parent, 0)
        adapter.onBindViewHolder(holder, 0)

        val tvTitle = holder.itemView.findViewById<TextView>(R.id.tv_chat_title)
        val tvTime = holder.itemView.findViewById<TextView>(R.id.tv_chat_time)
        val tvLastMsg = holder.itemView.findViewById<TextView>(R.id.tv_last_message)
        val tvUnread = holder.itemView.findViewById<TextView>(R.id.tv_unread_count)

        assertEquals("Alice", tvTitle.text.toString())
        assertEquals("10:00", tvTime.text.toString())
        assertEquals("Initial message", tvLastMsg.text.toString())
        assertEquals(View.VISIBLE, tvUnread.visibility)
        assertEquals("1", tvUnread.text.toString())

        // Sentinel on tvTitle to verify partial bind does NOT touch title view.
        tvTitle.text = "SENTINEL_TITLE"

        val updated =
            initial.copy(
                lastMessage = "Updated preview",
                time = "10:05",
                unreadCount = 4,
            )
        val committed = CountDownLatch(1)
        adapter.submitList(listOf(updated)) {
            committed.countDown()
        }
        val deadline = System.currentTimeMillis() + 5_000L
        while (committed.count > 0 && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        assertTrue("Updated list should commit", committed.await(1, TimeUnit.SECONDS))

        val payload = ChatDiffCallback().getChangePayload(initial, updated)!!
        adapter.onBindViewHolder(holder, 0, mutableListOf(payload))

        assertEquals("SENTINEL_TITLE", tvTitle.text.toString())
        assertEquals("10:05", tvTime.text.toString())
        assertEquals("Updated preview", tvLastMsg.text.toString())
        assertEquals(View.VISIBLE, tvUnread.visibility)
        assertEquals("4", tvUnread.text.toString())
    }

    @Test
    fun testListenersDispatchLatestChatAfterRecyclingAndNotAfterOnViewRecycled() {
        val focusedIds = mutableListOf<Long>()
        val selectedIds = mutableListOf<Long>()
        val adapter =
            ChatListAdapter(
                onChatFocused = { focusedIds.add(it.id) },
                onChatSelected = { selectedIds.add(it.id) },
            )

        val chat1 = baseChat(id = 101L)
        val chat2 = baseChat(id = 202L).copy(title = "Bob")
        adapter.submitList(listOf(chat1, chat2))

        val parent = FrameLayout(context)
        val holder = adapter.onCreateViewHolder(parent, 0)

        adapter.onBindViewHolder(holder, 0)
        holder.itemView.onFocusChangeListener?.onFocusChange(holder.itemView, true)
        holder.itemView.performClick()

        // Rebind same holder to chat2 (recycling)
        adapter.onBindViewHolder(holder, 1)
        holder.itemView.onFocusChangeListener?.onFocusChange(holder.itemView, true)
        holder.itemView.performClick()

        assertEquals(listOf(101L, 202L), focusedIds)
        assertEquals(listOf(101L, 202L), selectedIds)

        // After onViewRecycled, stale item must never dispatch
        adapter.onViewRecycled(holder)
        holder.itemView.onFocusChangeListener?.onFocusChange(holder.itemView, true)
        holder.itemView.performClick()

        assertEquals(listOf(101L, 202L), focusedIds)
        assertEquals(listOf(101L, 202L), selectedIds)
    }
}
