package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.AvailableMessageSender
import com.teleflip.app.model.ChatMessageSenderInfo
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatSecondaryMetadata
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageSenderKind
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi")
class SendAsPickerDialogTest {
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager
    private lateinit var sendOptionsHost: SendOptionsHost
    private lateinit var sendOptionsDialogs: SendOptionsDialogs
    private lateinit var attachMenuDialogs: AttachMenuDialogs
    private val toasts = mutableListOf<Pair<String, Boolean>>()

    private val sendAsGroup =
        ChatModel(
            id = -1001L,
            title = "Tech News Discussion",
            lastMessage = "New post",
            time = "10:05",
            unreadCount = 0,
            chatType = ChatType.GROUP,
            avatarLetters = "TN",
            secondaryMetadata =
                ChatSecondaryMetadata(
                    hasMessageSenderChoice = true,
                    messageSenderInfo = ChatMessageSenderInfo(chatId = -2002L, displayName = "FlipPhone Daily"),
                ),
        )

    private val plainGroup =
        sendAsGroup.copy(
            id = -1002L,
            secondaryMetadata = null,
        )

    private val personal =
        AvailableMessageSender(
            userId = 42L,
            displayName = "Alex Mercer",
            needsPremium = false,
            kind = MessageSenderKind.PERSONAL,
        )

    private val channel =
        AvailableMessageSender(
            chatId = -2002L,
            displayName = "FlipPhone Daily",
            needsPremium = false,
            kind = MessageSenderKind.CHANNEL,
        )

    private val anonymous =
        AvailableMessageSender(
            chatId = -1001L,
            displayName = "Tech News Discussion",
            needsPremium = false,
            kind = MessageSenderKind.ANONYMOUS_ADMIN,
        )

    private val premiumChannel =
        AvailableMessageSender(
            chatId = -3003L,
            displayName = "Retro Tech Blog",
            needsPremium = true,
            kind = MessageSenderKind.CHANNEL,
        )

    @Before
    fun setUp() {
        toasts.clear()
        activity = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().get()
        activity.setTheme(R.style.Theme_TeleFlip)
        telegramManager = mock(TelegramManager::class.java)
        `when`(telegramManager.connectionState).thenReturn(MutableStateFlow("Connected"))
        `when`(telegramManager.chats).thenReturn(MutableStateFlow(listOf(sendAsGroup, plainGroup)))
        `when`(telegramManager.availableMessageEffectIds).thenReturn(MutableStateFlow(emptyList()))
        `when`(telegramManager.getEnabledProxy()).thenReturn(null)
        `when`(telegramManager.currentUserIsPremium).thenReturn(false)

        sendOptionsHost = mock(SendOptionsHost::class.java)
        `when`(sendOptionsHost.draftText()).thenReturn("")
        `when`(sendOptionsHost.isEditing()).thenReturn(false)

        sendOptionsDialogs =
            SendOptionsDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, err -> toasts.add(msg to err) },
                commitInputEngines = {},
                host = sendOptionsHost,
            )

        attachMenuDialogs =
            AttachMenuDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { msg, err -> toasts.add(msg to err) },
                commitInputEngines = {},
                composeHost = mock(AttachComposeHost::class.java),
                chatHost = mock(AttachChatHost::class.java),
                historyHost = mock(AttachHistoryHost::class.java),
                menus =
                    AttachMenuMenus(
                        featureMenus = mock(TelegramFeatureMenus::class.java),
                        sendOptionsDialogs = sendOptionsDialogs,
                        forumTopicDialogs = mock(ForumTopicDialogs::class.java),
                        chatMuteBlockedUsersDialogs = mock(ChatMuteBlockedUsersDialogs::class.java),
                        sharedMediaDialogs = mock(SharedMediaDialogs::class.java),
                    ),
            )
    }

    @Test
    fun chatAndAdminAndSendOptions_showSendAsWhenEnabledAndHideWhenDisabled() {
        attachMenuDialogs.showChatAndAdminMenu(sendAsGroup)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val adminWithChoice = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(extractOptions(adminWithChoice).any { it.title == "Send As: FlipPhone Daily" })
        adminWithChoice.dismiss()

        attachMenuDialogs.showChatAndAdminMenu(plainGroup)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val adminWithoutChoice = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(extractOptions(adminWithoutChoice).none { it.title.startsWith("Send As") })
        adminWithoutChoice.dismiss()

        sendOptionsDialogs.showSendOptionsMenu(sendAsGroup)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val sendOptsWithChoice = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(extractOptions(sendOptsWithChoice).any { it.title == "Send As: FlipPhone Daily" })
        sendOptsWithChoice.dismiss()

        sendOptionsDialogs.showSendOptionsMenu(plainGroup)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val sendOptsWithoutChoice = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(extractOptions(sendOptsWithoutChoice).none { it.title.startsWith("Send As") })
        sendOptsWithoutChoice.dismiss()
    }

    @Test
    fun sendAsPicker_rendersBannerCheckmarkPremiumAndSwitchesViaKeypad() {
        val senders = listOf(personal, channel, anonymous, premiumChannel)
        stubAvailableSenders(sendAsGroup.id, senders, null)
        stubSetSender(sendAsGroup.id, personal, ok = true, error = null)

        sendOptionsDialogs.showSendAsPicker(sendAsGroup)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Send As", dialog.findViewById<TextView>(R.id.tv_menu_title)?.text?.toString())
        assertEquals(View.VISIBLE, dialog.findViewById<View>(R.id.layout_menu_banner)?.visibility)
        assertEquals(
            "Current: FlipPhone Daily (Channel)",
            dialog.findViewById<TextView>(R.id.tv_menu_banner)?.text?.toString(),
        )
        assertEquals(1, dialog.initialFocusIndex)

        val options = extractOptions(dialog)
        assertEquals(4, options.size)
        assertEquals("Alex Mercer", options[0].title)
        assertEquals("Personal account", options[0].subtitle)
        assertEquals("✓ FlipPhone Daily", options[1].title)
        assertEquals("Public channel · Active", options[1].subtitle)
        assertEquals("Tech News Discussion", options[2].title)
        assertEquals("Anonymous admin", options[2].subtitle)
        assertEquals("Retro Tech Blog (Premium)", options[3].title)
        assertEquals("Public channel · Requires Telegram Premium", options[3].subtitle)

        // Press keypad '1' to switch to personal account
        dialog.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertFalse(dialog.isShowing)
        assertTrue(toasts.any { it.first == "Sending as Alex Mercer" && !it.second })
    }

    @Test
    @Config(qualifiers = "w240dp-h320dp-mdpi")
    fun sendAsPicker_compactScreenFocusesOffscreenActiveSenderAtIndexFive() {
        val activeSixthChannel =
            AvailableMessageSender(
                chatId = -6006L,
                displayName = "Sixth Channel",
                needsPremium = false,
                kind = MessageSenderKind.CHANNEL,
            )
        val extraChannel1 =
            AvailableMessageSender(
                chatId = -4004L,
                displayName = "Fourth Channel",
                needsPremium = false,
                kind = MessageSenderKind.CHANNEL,
            )
        val extraChannel2 =
            AvailableMessageSender(
                chatId = -5005L,
                displayName = "Fifth Channel",
                needsPremium = false,
                kind = MessageSenderKind.CHANNEL,
            )
        val senders = listOf(personal, channel, anonymous, extraChannel1, extraChannel2, activeSixthChannel)
        val groupWithSixthActive =
            sendAsGroup.copy(
                id = -1006L,
                secondaryMetadata =
                    ChatSecondaryMetadata(
                        hasMessageSenderChoice = true,
                        messageSenderInfo = ChatMessageSenderInfo(chatId = -6006L, displayName = "Sixth Channel"),
                    ),
            )
        `when`(telegramManager.chats).thenReturn(MutableStateFlow(listOf(sendAsGroup, plainGroup, groupWithSixthActive)))
        stubAvailableSenders(groupWithSixthActive.id, senders, null)

        sendOptionsDialogs.showSendAsPicker(groupWithSixthActive)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals(5, dialog.initialFocusIndex)

        val rv = dialog.findViewById<RecyclerView>(R.id.rv_menu_options)
        val activeRow = rv.findViewHolderForAdapterPosition(5)?.itemView
        assertNotNull("Active sender row at index 5 must be scrolled into view on 240x320 screen", activeRow)
        assertTrue("Focus must land on active sender row at index 5", activeRow!!.isFocused)

        // Pressing Center softkey activates the focused row at index 5
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertFalse(dialog.isShowing)
        assertTrue(toasts.any { it.first == "Already sending as Sixth Channel" && !it.second })
    }

    @Test
    fun sendAsPicker_blocksPremiumSenderForNonPremiumUserWithToast() {
        val senders = listOf(personal, channel, anonymous, premiumChannel)
        stubAvailableSenders(sendAsGroup.id, senders, null)

        sendOptionsDialogs.showSendAsPicker(sendAsGroup)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        dialog.onKeyDown(KeyEvent.KEYCODE_4, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4))
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertTrue(toasts.any { it.first == "Posting as Retro Tech Blog requires Telegram Premium" && it.second })
        verify(telegramManager, never()).setChatMessageSender(eqKotlin(sendAsGroup.id), eqKotlin(premiumChannel), anyKotlin())
    }

    @Test
    fun sendAsPicker_showsToastOnErrorOrEmptyListWithoutOpeningDialog() {
        ShadowDialog.reset()
        stubAvailableSenders(sendAsGroup.id, null, "Failed to load senders")

        sendOptionsDialogs.showSendAsPicker(sendAsGroup)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertNull(ShadowDialog.getLatestDialog())
        assertTrue(toasts.any { it.first == "Failed to load senders" && it.second })

        toasts.clear()
        stubAvailableSenders(sendAsGroup.id, emptyList(), null)
        sendOptionsDialogs.showSendAsPicker(sendAsGroup)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertNull(ShadowDialog.getLatestDialog())
        assertTrue(toasts.any { it.first == "No selectable message senders available" && it.second })
    }

    @Test
    fun chatListAdapter_displaysActiveSenderNameAndRefreshesViaPartialPayload() {
        val adapter = ChatListAdapter()
        adapter.submitList(listOf(sendAsGroup))

        val parent = FrameLayout(activity)
        val holder = adapter.onCreateViewHolder(parent, 0)
        adapter.onBindViewHolder(holder, 0)

        val tvTitle = holder.itemView.findViewById<TextView>(R.id.tv_chat_title)
        val tvTime = holder.itemView.findViewById<TextView>(R.id.tv_chat_time)
        assertEquals("10:05 · send as FlipPhone Daily", tvTime.text.toString())
        assertEquals("10:05, sending as FlipPhone Daily", tvTime.contentDescription?.toString())

        // Sentinel confirms partial rebind does not rebind title
        tvTitle.text = "SENTINEL"
        val updated =
            sendAsGroup.withSecondaryMetadata {
                it.copy(messageSenderInfo = ChatMessageSenderInfo(userId = 42L, displayName = "Alex Mercer"))
            }
        val payload = ChatDiffCallback().getChangePayload(sendAsGroup, updated)
        assertNotNull(payload)
        assertTrue((payload as Int and ChatDiffCallback.PAYLOAD_TIME) != 0)

        holder.bindPartial(updated, payload)
        assertEquals("SENTINEL", tvTitle.text.toString())
        assertEquals("10:05 · send as Alex Mercer", tvTime.text.toString())
        assertEquals("10:05, sending as Alex Mercer", tvTime.contentDescription?.toString())

        // Unresolved sender name falls back to " · send as"
        holder.bind(
            sendAsGroup.withSecondaryMetadata {
                it.copy(messageSenderInfo = ChatMessageSenderInfo(chatId = -2002L, displayName = ""))
            },
            0,
        )
        assertEquals("10:05 · send as", tvTime.text.toString())
        assertEquals("10:05, send-as identity set", tvTime.contentDescription?.toString())
    }

    private fun stubAvailableSenders(
        chatId: Long,
        senders: List<AvailableMessageSender>?,
        error: String?,
    ) {
        org.mockito.Mockito.doAnswer { inv ->
            @Suppress("UNCHECKED_CAST")
            val cb = inv.arguments[1] as (List<AvailableMessageSender>?, String?) -> Unit
            cb(senders, error)
            null
        }.`when`(telegramManager).getChatAvailableMessageSenders(eqKotlin(chatId), anyKotlin())
    }

    private fun stubSetSender(
        chatId: Long,
        sender: AvailableMessageSender,
        ok: Boolean,
        error: String?,
    ) {
        org.mockito.Mockito.doAnswer { inv ->
            @Suppress("UNCHECKED_CAST")
            val cb = inv.arguments[2] as (Boolean, String?) -> Unit
            cb(ok, error)
            null
        }.`when`(telegramManager).setChatMessageSender(eqKotlin(chatId), eqKotlin(sender), anyKotlin())
    }

    @Suppress("UNCHECKED_CAST")
    private fun extractOptions(dialog: OptionsMenuDialog): List<MenuOption> {
        val field = OptionsMenuDialog::class.java.getDeclaredField("options")
        field.isAccessible = true
        return field.get(dialog) as List<MenuOption>
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        return null as T
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> eqKotlin(value: T): T {
        org.mockito.Mockito.eq(value)
        return value
    }
}
