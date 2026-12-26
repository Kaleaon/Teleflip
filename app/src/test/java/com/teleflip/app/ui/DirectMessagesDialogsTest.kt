package com.teleflip.app.ui

import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.DirectMessagesLabels
import com.teleflip.app.model.DirectMessagesTopicModel
import com.teleflip.app.model.GroupSettingsPolicy
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.eq
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(AndroidJUnit4::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi")
class DirectMessagesDialogsTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var telegramManager: TelegramManager

    private val channelChat =
        ChatModel(
            id = -1001L,
            title = "Tech Daily",
            lastMessage = "New post",
            time = "10:00",
            unreadCount = 0,
            chatType = ChatType.CHANNEL,
            avatarLetters = "TD",
            paidMessageStarCount = 25L,
        ).withSecondaryMetadata { m -> m.copy(hasDirectMessagesGroup = true) }

    private val adminDmChat =
        ChatModel(
            id = -2002L,
            title = "Tech Daily",
            lastMessage = "Sponsor question",
            time = "10:05",
            unreadCount = 3,
            chatType = ChatType.GROUP,
            avatarLetters = "TD",
            paidMessageStarCount = 25L,
        ).withSecondaryMetadata { m ->
            m.copy(
                isDirectMessagesGroup = true,
                isAdministeredDirectMessagesGroup = true,
            )
        }

    private val sampleTopics =
        listOf(
            DirectMessagesTopicModel(
                chatId = -2002L,
                topicId = 101L,
                senderName = "Alex Rivera",
                order = 200L,
                unreadCount = 2,
                lastMessagePreview = "Sponsor question",
                lastMessageDateSeconds = 1_700_000_200,
                lastMessageIsOutgoing = false,
            ),
            DirectMessagesTopicModel(
                chatId = -2002L,
                topicId = 102L,
                senderName = "Samir Patel",
                order = 100L,
                unreadCount = 0,
                lastMessagePreview = "Sure, send the draft",
                lastMessageDateSeconds = 1_700_000_100,
                lastMessageIsOutgoing = true,
            ),
        )

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).create().start().resume().visible()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        telegramManager = mock(TelegramManager::class.java)
        `when`(telegramManager.connectionState).thenReturn(MutableStateFlow("Connected"))
        `when`(telegramManager.getEnabledProxy()).thenReturn(null)
    }

    @After
    fun tearDown() {
        ShadowDialog.getShownDialogs().forEach { dialog ->
            if (dialog.isShowing) dialog.dismiss()
        }
        controller.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun topicsInboxRendersBannerSubscriberRowsAndOpensSelectedThread() {
        doAnswer { inv ->
            val cb = inv.getArgument<(List<DirectMessagesTopicModel>, String?) -> Unit>(2)
            cb(sampleTopics, null)
            null
        }.`when`(telegramManager).loadDirectMessagesTopics(eq(-2002L), anyInt(), anyKotlin())

        doAnswer { inv ->
            val cb = inv.getArgument<(ChatModel?, String?) -> Unit>(1)
            cb(channelChat, null)
            null
        }.`when`(telegramManager).resolveDirectMessagesParentChannel(eq(-2002L), anyKotlin())

        var openedChat: ChatModel? = null
        var openedForce = false
        var settingsChannel: ChatModel? = null
        val dialogs =
            DirectMessagesTopicDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                commitInputEngines = {},
                host =
                    object : DirectMessagesTopicHost {
                        override fun openConversation(
                            chat: ChatModel,
                            forceConversation: Boolean,
                        ) {
                            openedChat = chat
                            openedForce = forceConversation
                        }

                        override fun showDirectMessagesSettings(channelChat: ChatModel) {
                            settingsChannel = channelChat
                        }
                    },
            )

        dialogs.showTopicsInbox(adminDmChat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertEquals("Direct Messages (Tech Daily)", titleOf(dialog))
        assertEquals(
            "Direct Messages: On · 25 Stars per message",
            dialog.findViewById<TextView>(R.id.tv_menu_banner)?.text?.toString(),
        )
        assertEquals("Settings", dialog.findViewById<TextView>(R.id.tv_softkey_left)?.text?.toString())
        assertEquals("Open", dialog.findViewById<TextView>(R.id.tv_softkey_center)?.text?.toString())

        val options = extractOptions(dialog)
        assertEquals(3, options.size)
        assertTrue(options[0].title.contains("Alex Rivera"))
        assertTrue(options[0].title.contains("(2)"))
        assertEquals("Sponsor question", options[0].subtitle)
        assertTrue(options[1].title.contains("Samir Patel"))
        assertEquals("You: Sure, send the draft", options[1].subtitle)
        assertEquals(DirectMessagesLabels.SETTINGS_ROW_TITLE, options[2].title)

        // Select first subscriber thread
        options[0].action.invoke()
        verify(telegramManager).selectDirectMessagesTopic(-2002L, 101L, "Alex Rivera")
        assertNotNull(openedChat)
        assertEquals(101L, openedChat?.activeTopicId)
        assertEquals("Alex Rivera", openedChat?.activeTopicName)
        assertTrue(openedForce)

        // Left softkey opens parent channel Direct Messages settings
        dialog.findViewById<TextView>(R.id.tv_softkey_left)?.performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        assertEquals(channelChat, settingsChannel)
    }

    @Test
    fun attachMenuShowsMessageChannelOnlyWhenChannelHasDirectMessagesGroup() {
        val chatHost = mock(AttachChatHost::class.java)
        val dmTopicDialogs = mock(DirectMessagesTopicDialogs::class.java)
        var openedDmChat: ChatModel? = null
        val attachMenuDialogs =
            AttachMenuDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                commitInputEngines = {},
                composeHost = mock(AttachComposeHost::class.java),
                chatHost = chatHost,
                historyHost = mock(AttachHistoryHost::class.java),
                menus =
                    AttachMenuMenus(
                        featureMenus = mock(TelegramFeatureMenus::class.java),
                        sendOptionsDialogs = mock(SendOptionsDialogs::class.java),
                        forumTopicDialogs = mock(ForumTopicDialogs::class.java),
                        chatMuteBlockedUsersDialogs = mock(ChatMuteBlockedUsersDialogs::class.java),
                        sharedMediaDialogs = mock(SharedMediaDialogs::class.java),
                        directMessagesTopicDialogs = { dmTopicDialogs },
                        openConversation = { openedDmChat = it },
                    ),
            )

        // Channel without Direct Messages hides action
        val noDmChannel = channelChat.withSecondaryMetadata { m -> m.copy(hasDirectMessagesGroup = false) }
        attachMenuDialogs.showAttachMenu(noDmChannel)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val noDmDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertFalse(extractOptions(noDmDialog).any { it.title == DirectMessagesLabels.MESSAGE_CHANNEL_ACTION })
        noDmDialog.dismiss()

        // Channel with Direct Messages shows action and opens DM chat
        val subscriberDmChat = adminDmChat.withSecondaryMetadata { m -> m.copy(isAdministeredDirectMessagesGroup = false) }
        doAnswer { inv ->
            val cb = inv.getArgument<(ChatModel?, String?) -> Unit>(1)
            cb(subscriberDmChat, null)
            null
        }.`when`(telegramManager).openChannelDirectMessages(eq(-1001L), anyKotlin())

        attachMenuDialogs.showAttachMenu(channelChat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val dmChannelDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val msgChannelOpt = extractOptions(dmChannelDialog).find { it.title == DirectMessagesLabels.MESSAGE_CHANNEL_ACTION }
        assertNotNull(msgChannelOpt)
        msgChannelOpt!!.action.invoke()
        assertEquals(subscriberDmChat, openedDmChat)
        dmChannelDialog.dismiss()

        // Administered DM group shows Direct Messages Topics row
        attachMenuDialogs.showAttachMenu(adminDmChat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val adminDmDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val topicsOpt = extractOptions(adminDmDialog).find { it.title == DirectMessagesLabels.TOPICS_INBOX_ACTION }
        assertNotNull(topicsOpt)
        topicsOpt!!.action.invoke()
        verify(dmTopicDialogs).showTopicsInbox(adminDmChat)
        adminDmDialog.dismiss()
    }

    @Test
    fun groupSettingsShowsDirectMessagesSubmenuAndCustomStarsKeypadDialog() {
        val settings =
            GroupSettingsPolicy.Settings(
                chatId = -1001L,
                supergroupId = 501L,
                title = "Tech Daily",
                isChannel = true,
                capabilities =
                    GroupSettingsPolicy.Capabilities(
                        canManageDirectMessages = true,
                    ),
                directMessages =
                    GroupSettingsPolicy.DirectMessagesSettings(
                        isEnabled = true,
                        directMessagesChatId = -2002L,
                        paidMessageStarCount = 25L,
                    ),
            )

        doAnswer { inv ->
            val cb = inv.getArgument<(GroupSettingsPolicy.Settings?, String?) -> Unit>(1)
            cb(settings, null)
            null
        }.`when`(telegramManager).loadGroupSettings(eq(-1001L), anyKotlin())

        var capturedEnabled: Boolean? = null
        var capturedStars: Long? = null
        doAnswer { inv ->
            capturedEnabled = inv.getArgument(1)
            capturedStars = inv.getArgument(2)
            val cb = inv.getArgument<(Boolean, String?) -> Unit>(3)
            cb(true, null)
            null
        }.`when`(telegramManager).setChannelDirectMessagesGroup(eq(-1001L), anyBoolean(), anyLong(), anyKotlin())

        val dialogs =
            GroupSettingsDialogs(
                activity = activity,
                telegramManager = telegramManager,
                notify = { _, _ -> },
                commitInputEngines = {},
            )

        dialogs.showGroupSettingsMenu(channelChat)
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        val rootMenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val dmRow = extractOptions(rootMenu).find { it.title.startsWith("Direct Messages:") }
        assertNotNull(dmRow)
        assertEquals("Direct Messages: On (25 Stars)", dmRow?.title)

        // Open Direct Messages submenu
        dmRow!!.action.invoke()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val dmSubmenu = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        assertTrue(titleOf(dmSubmenu).startsWith("Direct Messages: Tech Daily"))
        val subOptions = extractOptions(dmSubmenu)
        assertTrue(subOptions.any { it.title == "Turn Off Direct Messages" && it.isDestructive })
        assertTrue(subOptions.any { it.title == "⭐ Free (0 Stars)" })
        val customOpt = subOptions.find { it.title == "Custom Stars Amount..." }
        assertNotNull(customOpt)

        // Open custom Stars KeypadTextDialog and submit 75
        customOpt!!.action.invoke()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()
        val keypadDialog = ShadowDialog.getLatestDialog() as KeypadTextDialog
        assertTrue(keypadDialog.isShowing)
        val input = keypadDialog.findViewById<LabeledInputView>(R.id.liv_keypad_text_input).editText
        input.setText("75")
        keypadDialog.findViewById<Button>(R.id.btn_keypad_text_submit).performClick()
        ShadowLooper.runUiThreadTasksIncludingDelayedTasks()

        assertEquals(true, capturedEnabled)
        assertEquals(75L, capturedStars)
    }

    private fun titleOf(dialog: OptionsMenuDialog): String = dialog.findViewById<TextView>(R.id.tv_menu_title).text.toString()

    @Suppress("UNCHECKED_CAST")
    private fun extractOptions(dialog: OptionsMenuDialog): List<MenuOption> {
        val field = OptionsMenuDialog::class.java.getDeclaredField("options")
        field.isAccessible = true
        return field.get(dialog) as List<MenuOption>
    }

    private fun <T> anyKotlin(): T {
        org.mockito.Mockito.any<T>()
        @Suppress("UNCHECKED_CAST")
        return null as T
    }
}
