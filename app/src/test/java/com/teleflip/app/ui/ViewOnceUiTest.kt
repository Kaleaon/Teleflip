package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.storage.FallbackMediaResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ViewOnceUiTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Application

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.setTheme(R.style.Theme_TeleFlip)
    }

    @After
    fun tearDown() {
        FallbackMediaResolver.ioDispatcher = Dispatchers.IO
        FallbackMediaResolver.clearResolvedPathCache()
    }

    @Test
    fun viewOnceMediaDialogAppliesFlagSecureDispatchesOpenContentAndSkipsResumePrefs() {
        val photoFile = tempFolder.newFile("secret_photo.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val message =
            MessageModel(
                id = 701L,
                chatId = 42L,
                senderName = "Alex",
                text = "📷 [Photo]",
                time = "19:43",
                isOutbound = false,
                mediaType = MediaType.PHOTO,
                mediaFileId = 999,
                mediaFilePath = photoFile.absolutePath,
                isViewOnce = true,
            )
        val updates = MutableStateFlow(mapOf(42L to listOf(message)))
        val opened = mutableListOf<Pair<Long, Long>>()

        val dialog =
            ViewOnceMediaDialog(
                context = context,
                message = message,
                onOpenContent = { chatId, msgId -> opened.add(chatId to msgId) },
                onRequestDownload = {},
                messageUpdates = updates,
            )
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val flags = dialog.window!!.attributes.flags
        assertTrue((flags and WindowManager.LayoutParams.FLAG_SECURE) != 0)
        assertEquals("Alex", dialog.findViewById<TextView>(R.id.tv_view_once_sender)?.text?.toString())
        assertEquals("1x View once", dialog.findViewById<TextView>(R.id.tv_view_once_badge)?.text?.toString())
        assertEquals("Closes after viewing", dialog.findViewById<TextView>(R.id.tv_view_once_note)?.text?.toString())
        assertEquals("Zoom", dialog.findViewById<TextView>(R.id.tv_softkey_left)?.text?.toString())
        assertEquals("Reset", dialog.findViewById<TextView>(R.id.tv_softkey_center)?.text?.toString())
        assertEquals("Close", dialog.findViewById<TextView>(R.id.tv_softkey_right)?.text?.toString())
        assertEquals(listOf(42L to 701L), opened)

        val prefs = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
        assertTrue(prefs.all.keys.none { it.startsWith("video_resume_") })

        updates.value = mapOf(42L to listOf(message.copy(isExpiredMedia = true, mediaFilePath = null, mediaType = MediaType.NONE)))
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(dialog.isShowing)
    }

    @Test
    fun messageAdapterMasksUnviewedViewOncePhotoAndVideoWithoutLoadingThumbnail() {
        val photoFile = tempFolder.newFile("hidden.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val viewOncePhoto =
            MessageModel(
                id = 801L,
                chatId = 1L,
                senderName = "Alex",
                text = "📷 [Photo]",
                time = "19:43",
                isOutbound = false,
                status = MessageStatus.READ,
                mediaType = MediaType.PHOTO,
                mediaFilePath = photoFile.absolutePath,
                isViewOnce = true,
            )
        val viewOnceVideo =
            MessageModel(
                id = 802L,
                chatId = 1L,
                senderName = "Alex",
                text = "📹 [Video]",
                time = "19:44",
                isOutbound = false,
                status = MessageStatus.READ,
                mediaType = MediaType.VIDEO,
                durationSeconds = 7,
                mediaFilePath = photoFile.absolutePath,
                isViewOnce = true,
            )

        val adapter = MessageAdapter(onMessageFocused = {})
        adapter.submitList(listOf(viewOncePhoto, viewOnceVideo))
        val parent = FrameLayout(context)

        val photoHolder = adapter.onCreateViewHolder(parent, 0)
        adapter.onBindViewHolder(photoHolder, 0)
        val ivPhoto = photoHolder.itemView.findViewById<ImageView>(R.id.iv_message_photo)
        val tvMedia = photoHolder.itemView.findViewById<TextView>(R.id.tv_media_indicator)
        val tvTime = photoHolder.itemView.findViewById<TextView>(R.id.tv_message_time)

        assertEquals(View.GONE, ivPhoto.visibility)
        assertNull(ivPhoto.drawable)
        assertTrue(tvMedia.text.toString().contains("1x View-once photo"))
        assertTrue(tvTime.text.toString().startsWith("1x "))

        val videoHolder = adapter.onCreateViewHolder(parent, 0)
        adapter.onBindViewHolder(videoHolder, 1)
        val ivVideoPhoto = videoHolder.itemView.findViewById<ImageView>(R.id.iv_message_photo)
        val tvVideoMedia = videoHolder.itemView.findViewById<TextView>(R.id.tv_media_indicator)

        assertEquals(View.GONE, ivVideoPhoto.visibility)
        assertTrue(tvVideoMedia.text.toString().contains("1x View-once video"))
    }

    private fun <T> anyArg(fallback: T): T {
        org.mockito.ArgumentMatchers.any<T>()
        return fallback
    }

    @Test
    fun voicePlaybackFlowDispatchesOpenMessageContentAndStopsWhenExpired() {
        val voiceFile = tempFolder.newFile("vo_voice.ogg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val chat = ChatModel(1L, "Alex", "", "19:43", 0, ChatType.DIRECT, "A")
        val voiceMsg =
            MessageModel(
                id = 901L,
                chatId = 1L,
                senderName = "Alex",
                text = "🎤 [Voice Note]",
                time = "19:43",
                isOutbound = false,
                mediaType = MediaType.VOICE,
                mediaFilePath = voiceFile.absolutePath,
                isViewOnce = true,
            )

        val mockPlayer = mock(VoicePlayer::class.java)
        `when`(mockPlayer.isPlayingPath(voiceFile.absolutePath)).thenReturn(false)
        `when`(mockPlayer.isPausedPath(voiceFile.absolutePath)).thenReturn(false)
        `when`(mockPlayer.currentSpeed).thenReturn(1.0f)
        `when`(
            mockPlayer.playResolved(
                originalPath = anyArg(voiceFile.absolutePath),
                resolvedPath = anyArg(voiceFile.absolutePath),
                fileExists = anyArg(true),
                onProgress = anyArg({ _, _ -> }),
                onStateChanged = anyArg({ _ -> }),
                onError = anyArg({}),
                onCompletion = anyArg({}),
            ),
        ).thenReturn(true)

        val opened = mutableListOf<Pair<Long, Long>>()
        val host =
            object : VoicePlaybackHost {
                override fun currentScreen(): Screen = Screen.CONVERSATION

                override fun activeChat(): ChatModel = chat

                override fun withDownloadedMedia(
                    msg: MessageModel,
                    onReady: (MessageModel) -> Unit,
                ) = onReady(msg)

                override fun updateSoftkeysForFocusedMessage(
                    chat: ChatModel,
                    msg: MessageModel,
                ) = Unit

                override fun focusMessageAt(position: Int) = Unit

                override fun showToast(
                    msg: String,
                    isError: Boolean,
                ) = Unit

                override fun openMessageContent(
                    chatId: Long,
                    messageId: Long,
                ) {
                    opened.add(chatId to messageId)
                }
            }

        val testDispatcher = UnconfinedTestDispatcher()
        FallbackMediaResolver.ioDispatcher = testDispatcher
        val flow =
            VoicePlaybackFlow(
                activity = mock(AppCompatActivity::class.java),
                voicePlayer = { mockPlayer },
                readAloud = { mock(ReadAloudDialogs::class.java) },
                host = host,
                views = VoicePlaybackViews({ null }, { null }, { null }),
            ).apply {
                playbackScopeProvider = { CoroutineScope(testDispatcher) }
                ioDispatcher = testDispatcher
            }

        flow.handlePlayVoiceMessage(voiceMsg)
        assertEquals(listOf(1L to 901L), opened)

        flow.stopIfExpired(listOf(voiceMsg.copy(isExpiredMedia = true, mediaFilePath = null, mediaType = MediaType.NONE)))
        verify(mockPlayer).stop()
    }

    @Test
    fun videoNoteRecordDialogTogglesViewOnceOnlyWhenAllowed() {
        val allowedDialog =
            VideoNoteRecordDialog(
                context = context,
                chatTitle = "Alex",
                onSend = {},
                onStatus = { _, _ -> },
                canSendViewOnce = true,
                onSendViewOnce = {},
            )
        allowedDialog.show()
        assertFalse(allowedDialog.isViewOnce)
        allowedDialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MENU, 0))
        assertTrue(allowedDialog.isViewOnce)
        allowedDialog.dismiss()

        val groupDialog =
            VideoNoteRecordDialog(
                context = context,
                chatTitle = "Group Chat",
                onSend = {},
                onStatus = { _, _ -> },
                canSendViewOnce = false,
            )
        groupDialog.show()
        groupDialog.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MENU, 0))
        assertFalse(groupDialog.isViewOnce)
        groupDialog.dismiss()
    }

    @Test
    fun focusedMessageSoftkeysShowsViewOnceAndDisablesExpiredMedia() {
        val tvLeft = TextView(context)
        val tvCenter = TextView(context)
        val tvRight = TextView(context)
        val softkeyManager = SoftkeyManager(View(context), tvLeft, tvCenter, tvRight)
        val opened = mutableListOf<MessageModel>()
        val host =
            object : FocusedMessageSoftkeyHost {
                override fun conversationRightSoftkeyLabel(): String = "Back"

                override fun showMessageOptionsMenu(msg: MessageModel) = Unit

                override fun handleResendMessage(msg: MessageModel) = Unit

                override fun handleConversationRightSoftkey() = Unit

                override fun openMediaViewer(msg: MessageModel) {
                    opened.add(msg)
                }

                override fun openDocument(msg: MessageModel) = Unit

                override fun showPollVoteMenu(msg: MessageModel) = Unit

                override fun updateActiveCallOverlay() = Unit
            }
        val softkeys =
            FocusedMessageSoftkeys(
                activity = mock(AppCompatActivity::class.java),
                softkeyManager = { softkeyManager },
                voicePlayer = { mock(VoicePlayer::class.java) },
                menus =
                    FocusedMessageSoftkeyMenus(
                        featureMenus = mock(TelegramFeatureMenus::class.java),
                        readAloud = { mock(ReadAloudDialogs::class.java) },
                        voicePlayback = { mock(VoicePlaybackFlow::class.java) },
                        paidMedia = { mock(PaidMediaDialogs::class.java) },
                    ),
                views = FocusedMessageSoftkeyViews({ null }, { null }),
                host = host,
            )

        val chat = ChatModel(1L, "Alex", "", "19:43", 0, ChatType.DIRECT, "A")
        val viewOncePhoto =
            MessageModel(
                id = 1001L,
                chatId = 1L,
                senderName = "Alex",
                text = "📷 [Photo]",
                time = "19:43",
                isOutbound = false,
                mediaType = MediaType.PHOTO,
                isViewOnce = true,
            )
        softkeys.updateSoftkeysForFocusedMessage(chat, viewOncePhoto)
        assertEquals("View Once", tvLeft.text.toString())
        assertEquals("Options", tvCenter.text.toString())

        val expiredPhoto = viewOncePhoto.copy(id = 1002L, isExpiredMedia = true)
        softkeys.updateSoftkeysForFocusedMessage(chat, expiredPhoto)
        assertEquals("Compose", tvLeft.text.toString())
        assertEquals("Options", tvCenter.text.toString())
    }
}
