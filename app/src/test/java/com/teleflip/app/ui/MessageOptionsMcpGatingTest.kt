package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.view.KeyEvent
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.mcp.McpConfig
import com.teleflip.app.mcp.TtsSource
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.storage.McpStorage
import com.teleflip.app.telegram.TelegramManager
import org.junit.After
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
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w320dp-h533dp-hdpi", application = Application::class)
class MessageOptionsMcpGatingTest {
    private lateinit var activity: AppCompatActivity

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.setTheme(R.style.Theme_TeleFlip)
        resetMcpStorage(app)
        activity =
            Robolectric.buildActivity(AppCompatActivity::class.java).setup().get().apply {
                setTheme(R.style.Theme_TeleFlip)
            }
    }

    @After
    fun tearDown() {
        resetMcpStorage(ApplicationProvider.getApplicationContext())
    }

    private fun resetMcpStorage(context: Context) {
        McpStorage.clearCache()
        context.getSharedPreferences("teleflip_mcp_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        McpStorage.clearCache()
    }

    private fun createDialogs(
        chat: ChatModel =
            ChatModel(
                id = 10L,
                title = "Family Group",
                lastMessage = "",
                time = "10:00",
                unreadCount = 0,
                avatarLetters = "FG",
                chatType = ChatType.GROUP,
            ),
        assistHost: MessageAssistHost = mock(MessageAssistHost::class.java),
        featureMenus: TelegramFeatureMenus = mock(TelegramFeatureMenus::class.java),
    ): MessageOptionsDialogs {
        val composeHost =
            object : MessageComposeHost {
                override fun resendMessage(msg: MessageModel) {}

                override fun showReactionPicker(msg: MessageModel) {}

                override fun startReply(msg: MessageModel) {}

                override fun jumpToQuotedMessage(quotedMessageId: Long) {}

                override fun isCaptionableMedia(msg: MessageModel): Boolean = false

                override fun startEditing(msg: MessageModel) {}

                override fun currentChat(): ChatModel = chat

                override fun openConversation(
                    chat: ChatModel,
                    targetMessageId: Long?,
                ) {}
            }
        return MessageOptionsDialogs(
            activity = activity,
            telegramManager = mock(TelegramManager::class.java),
            notify = { _, _ -> },
            commitInputEngines = {},
            forwardSaveDialogs = mock(ForwardSaveDialogs::class.java),
            featureMenus = featureMenus,
            reportStatsDialogs = mock(ReportStatsDialogs::class.java),
            voicePlayer = { mock(VoicePlayer::class.java) },
            hosts =
                MessageOptionsHosts(
                    compose = composeHost,
                    assist = assistHost,
                    media = mock(MessageMediaHost::class.java),
                ),
        )
    }

    private fun allOptions(dialog: OptionsMenuDialog): List<MenuOption> {
        val field = OptionsMenuDialog::class.java.getDeclaredField("options")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        return field.get(dialog) as List<MenuOption>
    }

    private fun sampleGroupTextMessage(): MessageModel =
        MessageModel(
            id = 42L,
            chatId = 10L,
            senderName = "Alex",
            senderUserId = 99L,
            text = "Are we still meeting at 6pm?",
            time = "10:00",
            isOutbound = false,
            status = MessageStatus.SENT,
            mediaType = MediaType.NONE,
        )

    @Test
    fun unconfiguredMcpOmitsSummarizeAndDescribeAndRoutesTranslateDirectly() {
        val assistHost = mock(MessageAssistHost::class.java)
        val featureMenus = mock(TelegramFeatureMenus::class.java)
        val msg = sampleGroupTextMessage()
        val dialogs = createDialogs(assistHost = assistHost, featureMenus = featureMenus)

        dialogs.showMessageOptionsMenu(msg)
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val options = allOptions(dialog)

        assertNull(options.find { it.title == activity.getString(R.string.mcp_summarize) })
        assertNull(options.find { it.title == activity.getString(R.string.mcp_describe_image) })

        val readAloud = options.find { it.title == activity.getString(R.string.mcp_read_aloud) }
        assertNotNull(readAloud)
        assertEquals(activity.getString(R.string.mcp_read_aloud_on_device_subtitle), readAloud?.subtitle)

        val translateOptions = options.filter { it.title.contains("Translate", ignoreCase = true) }
        assertEquals(1, translateOptions.size)
        assertEquals("Translate message", translateOptions.single().title)

        // Forward Message is promoted into the first 9-item page (index 8 -> slot 9).
        val forwardIndex = options.indexOfFirst { it.title.contains("Forward Message") }
        assertTrue("Forward Message should be on page 1 (index < 9), was $forwardIndex", forwardIndex in 0..8)

        translateOptions.single().action.invoke()
        verify(featureMenus).translate(msg)
        verify(assistHost, never()).translate(msg)
        dialog.dismiss()
    }

    @Test
    fun unconfiguredMcpWithServerTtsHidesReadAloud() {
        McpStorage.saveTtsSource(activity, TtsSource.SERVER)
        val dialogs = createDialogs()

        dialogs.showMessageOptionsMenu(sampleGroupTextMessage())
        ShadowLooper.idleMainLooper()
        val dialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val options = allOptions(dialog)

        assertNull(options.find { it.title == activity.getString(R.string.mcp_read_aloud) })
        assertNull(options.find { it.title == activity.getString(R.string.mcp_summarize) })
        assertEquals(1, options.count { it.title == "Translate message" })
        dialog.dismiss()
    }

    @Test
    fun configuredMcpShowsSummarizeDescribeAndUnifiedTranslatePicker() {
        McpStorage.saveConfig(activity, McpConfig("https://speech.example.com", "token", enabled = true))
        val assistHost = mock(MessageAssistHost::class.java)
        val featureMenus = mock(TelegramFeatureMenus::class.java)
        val photoMsg =
            MessageModel(
                id = 55L,
                chatId = 10L,
                senderName = "Alex",
                senderUserId = 99L,
                text = "",
                mediaCaption = "Menu photo",
                time = "10:05",
                isOutbound = false,
                status = MessageStatus.SENT,
                mediaType = MediaType.PHOTO,
                mediaFilePath = "/tmp/photo.jpg",
            )
        `when`(assistHost.hasLocalPhotoFile(photoMsg)).thenReturn(true)
        val dialogs = createDialogs(assistHost = assistHost, featureMenus = featureMenus)

        dialogs.showMessageOptionsMenu(photoMsg)
        ShadowLooper.idleMainLooper()
        val menuDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val options = allOptions(menuDialog)

        val readAloud = options.find { it.title == activity.getString(R.string.mcp_read_aloud) }
        assertNotNull(readAloud)
        assertEquals("", readAloud?.subtitle)
        assertNotNull(options.find { it.title == activity.getString(R.string.mcp_summarize) })
        assertNotNull(options.find { it.title == activity.getString(R.string.mcp_describe_image) })

        val translateOptions = options.filter { it.title.contains("Translate", ignoreCase = true) }
        assertEquals(1, translateOptions.size)
        assertEquals("Translate message", translateOptions.single().title)

        // Selecting Translate message opens the 2-option picker.
        translateOptions.single().action.invoke()
        ShadowLooper.idleMainLooper()
        val pickerDialog = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        val pickerOptions = allOptions(pickerDialog)
        assertEquals(
            listOf(
                activity.getString(R.string.mcp_translate_picker_telegram),
                activity.getString(R.string.mcp_translate_picker_server),
            ),
            pickerOptions.map { it.title },
        )

        // Option 1 routes to native Telegram translation.
        pickerDialog.onKeyDown(KeyEvent.KEYCODE_1, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_1))
        ShadowLooper.idleMainLooper()
        verify(featureMenus).translate(photoMsg)
        verify(assistHost, never()).translate(photoMsg)

        // Reopen picker and select option 2 -> Speech server translation.
        translateOptions.single().action.invoke()
        ShadowLooper.idleMainLooper()
        val pickerDialog2 = ShadowDialog.getLatestDialog() as OptionsMenuDialog
        pickerDialog2.onKeyDown(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2))
        ShadowLooper.idleMainLooper()
        verify(assistHost).translate(photoMsg)

        menuDialog.dismiss()
        assertFalse(pickerDialog2.isShowing)
    }
}
