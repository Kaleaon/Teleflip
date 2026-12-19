package com.teleflip.app.ui

import android.app.Activity
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ActiveStoryLabel
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.VideoChatLabel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows
import org.robolectric.android.controller.ActivityController

@RunWith(AndroidJUnit4::class)
class ChatListAdapterMetaLayoutTest {
    private lateinit var controller: ActivityController<Activity>
    private lateinit var activity: Activity

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(Activity::class.java).setup()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun directChatWithWarningsAndIdentityLabels_preservesTitleWidthAndPrioritizesWarning() {
        val chat =
            ChatModel(
                id = 1L,
                title = "Alice Long Name Example",
                lastMessage = "Hello there",
                time = "12:34",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "AL",
                isPinned = true,
                publicUsername = "alice_super_long_username_handle",
                activeStoryState = ActiveStoryLabel.UNREAD,
                isCloseFriend = true,
                isMutualContact = true,
                isVerified = true,
                verificationWarningState = 1,
                paidMessageStarCount = 5L,
            )

        val holder = bindAndMeasureAtWidthDp(chat, widthDp = 240f)
        val tvTitle = holder.itemView.findViewById<TextView>(R.id.tv_chat_title)
        val tvTime = holder.itemView.findViewById<TextView>(R.id.tv_chat_time)
        val maxTimePx = dpToPx(80f)

        assertTrue("tv_chat_title must retain positive width on 240dp screens", tvTitle.width > 0)
        assertEquals(1, tvTime.maxLines)
        assertEquals(TextUtils.TruncateAt.END, tvTime.ellipsize)
        assertTrue("tv_chat_time must stay single-line", tvTime.lineCount <= 1)
        assertTrue("tv_chat_time width (${tvTime.width}) must stay within 80dp ($maxTimePx)", tvTime.width <= maxTimePx)
        assertEquals("12:34 · scam warning", tvTime.text.toString())

        val cd = tvTime.contentDescription?.toString().orEmpty()
        assertTrue("contentDescription must keep scam warning: $cd", cd.contains("scam"))
        assertTrue("contentDescription must keep paid messages: $cd", cd.contains("5 Telegram Stars"))
        assertTrue("contentDescription must keep username: $cd", cd.contains("@alice_super_long_username_handle"))
        assertTrue("contentDescription must keep active story: $cd", cd.contains("unread active story"))
        assertTrue("contentDescription must keep mutual contact: $cd", cd.contains("mutual contact"))
    }

    @Test
    fun supergroupForumWithManyFlags_keepsTitleReadableAndCapsSuffixes() {
        val chat =
            ChatModel(
                id = 2L,
                title = "TeleFlip Developers Forum",
                lastMessage = "New release posted",
                time = "11:20",
                unreadCount = 3,
                chatType = ChatType.GROUP,
                avatarLetters = "TD",
                isForum = true,
                memberCount = 420,
                supergroupCreatedDate = 1704067200,
                hasForumTabs = true,
                hasForumSidebar = true,
                isSlowModeEnabled = true,
                isReadOnlyGroup = true,
                isReactionsOffGroup = true,
                isInfoLockedGroup = true,
                isTopicsLockedGroup = true,
            )

        val holder = bindAndMeasureAtWidthDp(chat, widthDp = 240f)
        val tvTitle = holder.itemView.findViewById<TextView>(R.id.tv_chat_title)
        val tvTime = holder.itemView.findViewById<TextView>(R.id.tv_chat_time)
        val maxTimePx = dpToPx(80f)

        assertTrue("tv_chat_title must retain positive width for supergroup forum", tvTitle.width > 0)
        assertTrue("tv_chat_time must stay single-line", tvTime.lineCount <= 1)
        assertTrue("tv_chat_time width (${tvTime.width}) must stay within 80dp ($maxTimePx)", tvTime.width <= maxTimePx)
        assertEquals("11:20 · 420 members", tvTime.text.toString())

        val cd = tvTime.contentDescription?.toString().orEmpty()
        assertTrue("contentDescription must keep member count: $cd", cd.contains("420 members"))
        assertTrue("contentDescription must keep creation year: $cd", cd.contains("created in 2024"))
        assertTrue("contentDescription must keep forum tabs: $cd", cd.contains("forum"))
        assertTrue("contentDescription must keep slow mode: $cd", cd.contains("slow mode"))
        assertTrue("contentDescription must keep read-only flag: $cd", cd.contains("read-only"))
    }

    @Test
    fun priorityTiers_warningsOutrankActionableWhichOutrankIdentityAndGroup() {
        val paidVsActionable =
            ChatModel(
                id = 3L,
                title = "Paid Channel",
                lastMessage = "Msg",
                time = "09:15",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "PC",
                paidMessageStarCount = 10L,
                unreadMentionCount = 2,
                videoChatState = VideoChatLabel.LIVE,
                publicUsername = "paid_user",
            )
        val paidHolder = bindAndMeasureAtWidthDp(paidVsActionable, widthDp = 240f)
        assertEquals(
            "09:15 · 10 stars/message",
            paidHolder.itemView.findViewById<TextView>(R.id.tv_chat_time).text.toString(),
        )

        val actionableVsIdentity =
            ChatModel(
                id = 4L,
                title = "Live Group",
                lastMessage = "Msg",
                time = "09:16",
                unreadCount = 0,
                chatType = ChatType.GROUP,
                avatarLetters = "LG",
                videoChatState = VideoChatLabel.LIVE,
                pendingJoinRequestCount = 4,
                publicUsername = "live_group",
                memberCount = 99,
                supergroupCreatedDate = 1704067200,
            )
        val actionableHolder = bindAndMeasureAtWidthDp(actionableVsIdentity, widthDp = 240f)
        assertEquals(
            "09:16 · live video chat",
            actionableHolder.itemView.findViewById<TextView>(R.id.tv_chat_time).text.toString(),
        )
    }

    @Test
    fun blankTime_allowsUpToTwoSuffixesAndStripsLeadingSeparator() {
        val chat =
            ChatModel(
                id = 5L,
                title = "Blank Time Chat",
                lastMessage = "Msg",
                time = "",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "BT",
                verificationWarningState = 2,
                paidMessageStarCount = 3L,
                publicUsername = "should_be_capped",
                isMutualContact = true,
            )

        val holder = bindAndMeasureAtWidthDp(chat, widthDp = 240f)
        val tvTime = holder.itemView.findViewById<TextView>(R.id.tv_chat_time)
        val text = tvTime.text.toString()

        assertFalse("Blank time must not leave a leading dot: '$text'", text.startsWith("·") || text.startsWith(" ·"))
        assertEquals("fake warning · 3 stars/message", text)

        val emptyMetaChat =
            ChatModel(
                id = 6L,
                title = "Plain Chat",
                lastMessage = "Msg",
                time = "",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "PL",
            )
        val emptyHolder = bindAndMeasureAtWidthDp(emptyMetaChat, widthDp = 240f)
        assertEquals("", emptyHolder.itemView.findViewById<TextView>(R.id.tv_chat_time).text.toString())
    }

    @Test
    fun longLocalizedTimestampAndUsername_truncatesTimeWithoutCollapsingTitle() {
        val chat =
            ChatModel(
                id = 7L,
                title = "Bob Long Contact Name",
                lastMessage = "Msg",
                time = "Yesterday, 12:34 PM",
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = "BL",
                publicUsername = "extremely_long_telegram_username_handle_2026",
            )

        val holder = bindAndMeasureAtWidthDp(chat, widthDp = 240f)
        val tvTitle = holder.itemView.findViewById<TextView>(R.id.tv_chat_title)
        val tvTime = holder.itemView.findViewById<TextView>(R.id.tv_chat_time)
        val maxTimePx = dpToPx(80f)

        assertNotNull(tvTitle)
        assertTrue("tv_chat_title must keep positive width with long timestamp and username", tvTitle.width > 0)
        assertTrue("tv_chat_time must stay single-line", tvTime.lineCount <= 1)
        assertTrue("tv_chat_time width (${tvTime.width}) must stay within 80dp ($maxTimePx)", tvTime.width <= maxTimePx)
    }

    private fun bindAndMeasureAtWidthDp(
        chat: ChatModel,
        widthDp: Float,
    ): ChatListAdapter.ChatViewHolder {
        val parent = FrameLayout(activity)
        val adapter = ChatListAdapter()
        val holder = adapter.onCreateViewHolder(parent, 0)
        holder.bind(chat, 0)

        val widthPx = dpToPx(widthDp)
        holder.itemView.measure(
            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        holder.itemView.layout(0, 0, holder.itemView.measuredWidth, holder.itemView.measuredHeight)
        return holder
    }

    private fun dpToPx(dp: Float): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp,
            activity.resources.displayMetrics,
        ).toInt()
}
