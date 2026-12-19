package com.teleflip.app.ui

import android.app.Application
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.VideoView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ApplicationProvider
import coil.Coil
import coil.EventListener
import coil.ImageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Dimension
import coil.size.Size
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
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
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
                ioDispatcher = UnconfinedTestDispatcher(),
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

    @Test
    fun viewOncePhotoBoundsCoilDecodeSizeAndDisablesCaches() {
        val photoFile = tempFolder.newFile("bounded_photo.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val recordedRequests = mutableListOf<ImageRequest>()
        val recordedSizes = mutableListOf<Size>()
        val recordingLoader =
            ImageLoader.Builder(context)
                .dispatcher(Dispatchers.Unconfined)
                .eventListener(
                    object : EventListener {
                        override fun onStart(request: ImageRequest) {
                            recordedRequests.add(request)
                        }

                        override fun resolveSizeEnd(
                            request: ImageRequest,
                            size: Size,
                        ) {
                            recordedSizes.add(size)
                        }
                    },
                )
                .build()

        val previousLoader = Coil.imageLoader(context)
        Coil.setImageLoader(recordingLoader)
        try {
            val message =
                MessageModel(
                    id = 702L,
                    chatId = 42L,
                    senderName = "Alex",
                    text = "📷 [Photo]",
                    time = "19:45",
                    isOutbound = false,
                    mediaType = MediaType.PHOTO,
                    mediaFileId = 1001,
                    mediaFilePath = photoFile.absolutePath,
                    isViewOnce = true,
                )
            val dialog =
                ViewOnceMediaDialog(
                    context = context,
                    message = message,
                    onOpenContent = { _, _ -> },
                    onRequestDownload = {},
                    ioDispatcher = UnconfinedTestDispatcher(),
                )
            dialog.show()
            shadowOf(Looper.getMainLooper()).idle()

            val expectedWidth = context.resources.displayMetrics.widthPixels.coerceAtLeast(1)
            val expectedHeight = context.resources.displayMetrics.heightPixels.coerceAtLeast(1)
            assertTrue("Expected Coil image request for view-once photo", recordedRequests.isNotEmpty())
            val request = recordedRequests.first()
            assertEquals(photoFile, request.data)
            assertEquals(CachePolicy.DISABLED, request.memoryCachePolicy)
            assertEquals(CachePolicy.DISABLED, request.diskCachePolicy)
            assertFalse(request.allowHardware)
            assertTrue("Expected resolved Coil decode size", recordedSizes.isNotEmpty())
            assertEquals(Dimension.Pixels(expectedWidth), recordedSizes.first().width)
            assertEquals(Dimension.Pixels(expectedHeight), recordedSizes.first().height)

            dialog.dismiss()
        } finally {
            Coil.setImageLoader(previousLoader)
            recordingLoader.shutdown()
        }
    }

    @Test
    fun viewOnceBindMediaRunsFileCheckOffMainThreadAndCancelsOnStop() {
        val photoFile = tempFolder.newFile("async_photo.jpg").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val message =
            MessageModel(
                id = 703L,
                chatId = 42L,
                senderName = "Alex",
                text = "📷 [Photo]",
                time = "19:46",
                isOutbound = false,
                mediaType = MediaType.PHOTO,
                mediaFileId = 1002,
                mediaFilePath = photoFile.absolutePath,
                isViewOnce = true,
            )

        val stopDispatcher = StandardTestDispatcher()
        val openedStopped = mutableListOf<Pair<Long, Long>>()
        val stoppedDialog =
            ViewOnceMediaDialog(
                context = context,
                message = message,
                onOpenContent = { chatId, msgId -> openedStopped.add(chatId to msgId) },
                onRequestDownload = {},
                ioDispatcher = stopDispatcher,
            )
        stoppedDialog.show()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("onOpenContent must not fire synchronously before IO completes", openedStopped.isEmpty())

        stoppedDialog.onStop()
        stopDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("onOpenContent must not fire after onStop() cancels IO", openedStopped.isEmpty())

        val readyDispatcher = StandardTestDispatcher()
        val openedReady = mutableListOf<Pair<Long, Long>>()
        val readyDialog =
            ViewOnceMediaDialog(
                context = context,
                message = message,
                onOpenContent = { chatId, msgId -> openedReady.add(chatId to msgId) },
                onRequestDownload = {},
                ioDispatcher = readyDispatcher,
            )
        readyDialog.show()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(openedReady.isEmpty())

        readyDispatcher.scheduler.advanceUntilIdle()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(listOf(42L to 703L), openedReady)
        readyDialog.dismiss()
    }

    @Test
    fun viewOnceVideoManagesAudioFocusOnPrepareCompletionAndError() {
        val videoFile = tempFolder.newFile("secret_video.mp4").apply { writeBytes(byteArrayOf(7, 8, 9)) }
        val message =
            MessageModel(
                id = 704L,
                chatId = 42L,
                senderName = "Alex",
                text = "📹 [Video]",
                time = "19:47",
                isOutbound = false,
                mediaType = MediaType.VIDEO,
                mediaFileId = 1003,
                mediaFilePath = videoFile.absolutePath,
                isViewOnce = true,
            )
        val mockAudioManager = mock(AudioManager::class.java)
        `when`(mockAudioManager.requestAudioFocus(any(AudioFocusRequest::class.java)))
            .thenReturn(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)

        val dialog =
            ViewOnceMediaDialog(
                context = context,
                message = message,
                onOpenContent = { _, _ -> },
                onRequestDownload = {},
                ioDispatcher = UnconfinedTestDispatcher(),
            )
        dialog.videoAudioController.audioManager = mockAudioManager
        dialog.videoAudioController.sdkVersion = Build.VERSION_CODES.O
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val videoView = dialog.findViewById<VideoView>(R.id.vv_view_once_video)
        assertNotNull(videoView)
        val shadowVideo = shadowOf(videoView)
        val mockPlayer = mock(MediaPlayer::class.java)

        shadowVideo.onPreparedListener.onPrepared(mockPlayer)
        val firstRequest = checkNotNull(dialog.videoAudioController.audioFocusRequest)
        verify(mockAudioManager).requestAudioFocus(firstRequest)

        shadowVideo.onCompletionListener.onCompletion(mockPlayer)
        verify(mockAudioManager).abandonAudioFocusRequest(firstRequest)
        assertNull(dialog.videoAudioController.audioFocusRequest)

        shadowVideo.onPreparedListener.onPrepared(mockPlayer)
        val secondRequest = checkNotNull(dialog.videoAudioController.audioFocusRequest)
        shadowVideo.onErrorListener.onError(mockPlayer, MediaPlayer.MEDIA_ERROR_UNKNOWN, 0)
        verify(mockAudioManager).abandonAudioFocusRequest(secondRequest)
        assertNull(dialog.videoAudioController.audioFocusRequest)

        dialog.dismiss()
    }

    @Test
    fun viewOnceOnStopReleasesPhotoDrawableVideoListenersAudioFocusAndJobs() {
        val mediaFile = tempFolder.newFile("teardown_media.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val photoMessage =
            MessageModel(
                id = 705L,
                chatId = 42L,
                senderName = "Alex",
                text = "📷 [Photo]",
                time = "19:48",
                isOutbound = false,
                mediaType = MediaType.PHOTO,
                mediaFilePath = mediaFile.absolutePath,
                isViewOnce = true,
            )
        val updates = MutableStateFlow(mapOf(42L to listOf(photoMessage)))
        val photoDialog =
            ViewOnceMediaDialog(
                context = context,
                message = photoMessage,
                onOpenContent = { _, _ -> },
                onRequestDownload = {},
                messageUpdates = updates,
                ioDispatcher = UnconfinedTestDispatcher(),
            )
        photoDialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val ivPhoto = photoDialog.findViewById<ImageView>(R.id.iv_view_once_photo)
        ivPhoto.setImageDrawable(ColorDrawable(Color.RED))
        assertNotNull(ivPhoto.drawable)
        assertTrue(photoDialog.dialogJob.children.any())

        photoDialog.onStop()
        assertNull(ivPhoto.drawable)
        assertTrue(photoDialog.dialogJob.children.none { it.isActive })
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(photoDialog.dialogJob.children.any())

        val videoMessage = photoMessage.copy(id = 706L, mediaType = MediaType.VIDEO)
        val mockAudioManager = mock(AudioManager::class.java)
        `when`(mockAudioManager.requestAudioFocus(any(AudioFocusRequest::class.java)))
            .thenReturn(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        val videoDialog =
            ViewOnceMediaDialog(
                context = context,
                message = videoMessage,
                onOpenContent = { _, _ -> },
                onRequestDownload = {},
                messageUpdates = MutableStateFlow(mapOf(42L to listOf(videoMessage))),
                ioDispatcher = UnconfinedTestDispatcher(),
            )
        videoDialog.videoAudioController.audioManager = mockAudioManager
        videoDialog.videoAudioController.sdkVersion = Build.VERSION_CODES.O
        videoDialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val shadowVideo = shadowOf(videoDialog.findViewById<VideoView>(R.id.vv_view_once_video))
        shadowVideo.onPreparedListener.onPrepared(mock(MediaPlayer::class.java))
        val focusRequest = checkNotNull(videoDialog.videoAudioController.audioFocusRequest)
        assertNotNull(shadowVideo.onPreparedListener)
        assertNotNull(shadowVideo.onCompletionListener)
        assertNotNull(shadowVideo.onErrorListener)

        videoDialog.onStop()
        assertNull(shadowVideo.onPreparedListener)
        assertNull(shadowVideo.onCompletionListener)
        assertNull(shadowVideo.onErrorListener)
        verify(mockAudioManager).abandonAudioFocusRequest(focusRequest)
        assertNull(videoDialog.videoAudioController.audioFocusRequest)
        assertTrue(videoDialog.dialogJob.children.none { it.isActive })
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(videoDialog.dialogJob.children.any())
    }

    @Test
    fun viewOnceVideoSoftkeysAndProgressBarVisibilityAndFormatting() {
        val videoFile = tempFolder.newFile("vo_progress.mp4").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val photoFile = tempFolder.newFile("vo_progress_photo.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }

        val photoDialog = createViewOnceDialog(context, MediaType.PHOTO, photoFile.absolutePath, id = 710L)
        photoDialog.show()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.GONE, photoDialog.findViewById<View>(R.id.layout_view_once_progress).visibility)
        photoDialog.dismiss()

        val videoDialog = createViewOnceDialog(context, MediaType.VIDEO, videoFile.absolutePath, id = 711L)
        videoDialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val flags = videoDialog.window!!.attributes.flags
        assertTrue((flags and WindowManager.LayoutParams.FLAG_SECURE) != 0)
        assertEquals(View.VISIBLE, videoDialog.findViewById<View>(R.id.layout_view_once_progress).visibility)
        assertEquals("Restart", videoDialog.findViewById<TextView>(R.id.tv_softkey_left).text.toString())
        assertEquals("Play", videoDialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        assertEquals("Close", videoDialog.findViewById<TextView>(R.id.tv_softkey_right).text.toString())

        val videoView = videoDialog.findViewById<VideoView>(R.id.vv_view_once_video)
        val shadowVideo = shadowOf(videoView)
        shadowVideo.setDuration(65_000)
        shadowVideo.onPreparedListener.onPrepared(mock(MediaPlayer::class.java))
        assertEquals("Pause", videoDialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())

        assertEquals("00:00", videoDialog.formatTimeMs(0))
        assertEquals("01:05", videoDialog.formatTimeMs(65_000))
        assertEquals("00:00", videoDialog.formatTimeMs(-500))

        val pb = videoDialog.findViewById<ProgressBar>(R.id.pb_view_once_progress)
        val tvTime = videoDialog.findViewById<TextView>(R.id.tv_view_once_time)
        videoDialog.updateProgressUI(currentMs = 15_000, totalMs = 65_000)
        assertEquals(65_000, pb.max)
        assertEquals(15_000, pb.progress)
        assertEquals("00:15 / 01:05", tvTime.text.toString())

        videoDialog.updateProgressUI(currentMs = 5_000, totalMs = 0)
        assertEquals(100, pb.max)
        assertEquals(0, pb.progress)
        assertEquals("0:00 / 0:00", tvTime.text.toString())

        videoDialog.findViewById<TextView>(R.id.tv_softkey_center).performClick()
        assertEquals("Play", videoDialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        videoDialog.findViewById<TextView>(R.id.tv_softkey_left).performClick()
        assertEquals("Pause", videoDialog.findViewById<TextView>(R.id.tv_softkey_center).text.toString())
        assertEquals(0, videoView.currentPosition)

        shadowVideo.onErrorListener.onError(mock(MediaPlayer::class.java), MediaPlayer.MEDIA_ERROR_UNKNOWN, 0)
        assertEquals(View.GONE, videoDialog.findViewById<View>(R.id.layout_view_once_progress).visibility)
        videoDialog.dismiss()
    }

    @Test
    fun viewOnceVideoDpadAndKeypadControlsSeekVolumeMuteRestartAndConsumeUp() {
        val videoFile = tempFolder.newFile("vo_keys.mp4").apply { writeBytes(byteArrayOf(4, 5, 6)) }
        val mockAudioManager = mock(AudioManager::class.java)
        `when`(mockAudioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)).thenReturn(10)
        `when`(mockAudioManager.getStreamVolume(AudioManager.STREAM_MUSIC)).thenReturn(5)

        val dialog = createViewOnceDialog(context, MediaType.VIDEO, videoFile.absolutePath, id = 712L)
        dialog.videoAudioController.audioManager = mockAudioManager
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        val videoView = dialog.findViewById<VideoView>(R.id.vv_view_once_video)
        val shadowVideo = shadowOf(videoView)
        val tvTime = dialog.findViewById<TextView>(R.id.tv_view_once_time)

        // Guarded seek before duration is prepared
        shadowVideo.setDuration(0)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertEquals("0:00 / 0:00", tvTime.text.toString())

        // Prepared video seek with D-pad Left/Right and 4/6
        shadowVideo.setDuration(30_000)
        shadowVideo.onPreparedListener.onPrepared(mock(MediaPlayer::class.java))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertEquals(5_000, videoView.currentPosition)
        assertEquals("00:05 / 00:30", tvTime.text.toString())

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_6)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_6)))
        assertEquals(10_000, videoView.currentPosition)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_4)))
        assertEquals(5_000, videoView.currentPosition)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT)))
        assertEquals(0, videoView.currentPosition)

        // Volume Up/Down, Mute (5), and Restart (0)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_UP)))
        verify(mockAudioManager).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN)))
        verify(mockAudioManager).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_5)))
        verify(mockAudioManager).adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)

        videoView.seekTo(12_000)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_0)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_0)))
        assertEquals(0, videoView.currentPosition)
        assertTrue(dialog.isShowing)
        dialog.dismiss()
    }

    @Test
    fun viewOncePhotoDigitZoomShortcutsAndDpadPanConsumeUp() {
        val photoFile = tempFolder.newFile("vo_photo_keys.jpg").apply { writeBytes(byteArrayOf(7, 8, 9)) }
        val dialog = createViewOnceDialog(context, MediaType.PHOTO, photoFile.absolutePath, id = 713L)
        dialog.show()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(1.0f, dialog.zoomLevel, 0.001f)
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_2)))
        assertEquals(1.5f, dialog.zoomLevel, 0.001f)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        assertEquals(2.0f, dialog.zoomLevel, 0.001f)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT)))
        assertEquals(48f, dialog.panX, 0.001f)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_8)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_8)))
        assertEquals(1.5f, dialog.zoomLevel, 0.001f)

        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_5)))
        assertTrue(dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_5)))
        assertEquals(1.0f, dialog.zoomLevel, 0.001f)
        assertEquals(0f, dialog.panX, 0.001f)
        assertTrue(dialog.isShowing)
        dialog.dismiss()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun createViewOnceDialog(
    context: Context,
    mediaType: MediaType,
    path: String,
    id: Long,
): ViewOnceMediaDialog =
    ViewOnceMediaDialog(
        context = context,
        message =
            MessageModel(
                id = id,
                chatId = 42L,
                senderName = "Alex",
                text = if (mediaType == MediaType.VIDEO) "📹 [Video]" else "📷 [Photo]",
                time = "19:50",
                isOutbound = false,
                mediaType = mediaType,
                mediaFileId = id.toInt(),
                mediaFilePath = path,
                isViewOnce = true,
            ),
        onOpenContent = { _, _ -> },
        onRequestDownload = {},
        ioDispatcher = UnconfinedTestDispatcher(),
    )
