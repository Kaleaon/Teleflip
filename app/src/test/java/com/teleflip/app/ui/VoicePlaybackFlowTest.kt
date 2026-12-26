package com.teleflip.app.ui

import android.view.View
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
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
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.mockito.Mockito.any
import org.mockito.Mockito.anyBoolean
import org.mockito.Mockito.anyInt
import org.mockito.Mockito.anyLong
import org.mockito.Mockito.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class VoicePlaybackFlowTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var activity: AppCompatActivity
    private lateinit var rvMessages: RecyclerView
    private lateinit var etComposeInput: EditText
    private lateinit var messageAdapter: MessageAdapter
    private lateinit var readAloud: ReadAloudDialogs
    private lateinit var voicePlayer: VoicePlayer
    private lateinit var host: FakeHost
    private lateinit var flow: VoicePlaybackFlow

    private val chat1 =
        ChatModel(
            id = 100L,
            title = "Alice",
            lastMessage = "",
            time = "10:00",
            unreadCount = 0,
            chatType = ChatType.DIRECT,
            avatarLetters = "AL",
        )

    private val chat2 = chat1.copy(id = 200L, title = "Bob", avatarLetters = "BO")

    private var messages: List<MessageModel> = emptyList()
    private val playingUpdates = mutableListOf<Pair<Long?, Float>>()
    private val pausedUpdates = mutableListOf<Long?>()
    private val playedPaths = mutableListOf<String>()

    private var activePath: String? = null
    private var pausedPath: String? = null
    private var playerSpeed: Float = 1.0f
    private var activeOnError: (() -> Unit)? = null
    private var activeOnCompletion: (() -> Unit)? = null

    private class FakeHost(
        var screen: Screen = Screen.CONVERSATION,
        var chat: ChatModel? = null,
    ) : VoicePlaybackHost {
        val focusedPositions = mutableListOf<Int>()
        val softkeyUpdates = mutableListOf<Pair<Long, Long>>()
        val toasts = mutableListOf<Pair<String, Boolean>>()
        val pendingDownloads = mutableListOf<Pair<MessageModel, (MessageModel) -> Unit>>()
        val playbackStateUpdates = mutableListOf<ActiveAudioPlaybackState?>()
        var chatMessagesById: Map<Long, List<MessageModel>> = emptyMap()

        override fun currentScreen(): Screen = screen

        override fun activeChat(): ChatModel? = chat

        override fun withDownloadedMedia(
            msg: MessageModel,
            onReady: (MessageModel) -> Unit,
        ) {
            pendingDownloads.add(msg to onReady)
        }

        override fun updateSoftkeysForFocusedMessage(
            chat: ChatModel,
            msg: MessageModel,
        ) {
            softkeyUpdates.add(chat.id to msg.id)
        }

        override fun focusMessageAt(position: Int) {
            focusedPositions.add(position)
        }

        override fun showToast(
            msg: String,
            isError: Boolean,
        ) {
            toasts.add(msg to isError)
        }

        override fun messagesForChat(chatId: Long): List<MessageModel> = chatMessagesById[chatId].orEmpty()

        override fun onAudioPlaybackStateChanged(state: ActiveAudioPlaybackState?) {
            playbackStateUpdates.add(state)
        }
    }

    @Before
    fun setUp() {
        activity = mock(AppCompatActivity::class.java)
        rvMessages = mock(RecyclerView::class.java)
        etComposeInput = mock(EditText::class.java)
        messageAdapter = mock(MessageAdapter::class.java)
        readAloud = mock(ReadAloudDialogs::class.java)
        voicePlayer = mock(VoicePlayer::class.java)
        host = FakeHost(screen = Screen.CONVERSATION, chat = chat1)

        `when`(etComposeInput.hasFocus()).thenReturn(false)
        `when`(activity.currentFocus).thenReturn(null)

        stubMessageAdapter()
        stubVoicePlayer()

        val testDispatcher = UnconfinedTestDispatcher()
        FallbackMediaResolver.ioDispatcher = testDispatcher
        flow =
            VoicePlaybackFlow(
                activity = activity,
                voicePlayer = { voicePlayer },
                readAloud = { readAloud },
                host = host,
                views =
                    VoicePlaybackViews(
                        rvMessages = { rvMessages },
                        etComposeInput = { etComposeInput },
                        messageAdapter = { messageAdapter },
                    ),
            ).apply {
                playbackScopeProvider = { CoroutineScope(testDispatcher) }
                ioDispatcher = testDispatcher
            }
    }

    @After
    fun tearDown() {
        FallbackMediaResolver.ioDispatcher = Dispatchers.IO
        FallbackMediaResolver.clearResolvedPathCache()
    }

    private fun stubMessageAdapter() {
        `when`(messageAdapter.getPositionForMessageId(anyLong())).thenAnswer { inv ->
            val id = inv.getArgument<Long>(0)
            messages.indexOfFirst { it.id == id }
        }
        `when`(messageAdapter.getItemAt(anyInt())).thenAnswer { inv ->
            val pos = inv.getArgument<Int>(0)
            messages.getOrNull(pos)
        }
        doAnswer { inv ->
            val id = inv.getArgument<Long?>(0)
            val speed = inv.getArgument<Float>(1)
            playingUpdates.add(id to speed)
            null
        }.`when`(messageAdapter).setPlayingMessageId(any(), org.mockito.ArgumentMatchers.anyFloat())
        doAnswer { inv ->
            pausedUpdates.add(inv.getArgument<Long?>(0))
            null
        }.`when`(messageAdapter).setPausedMessageId(any())
    }

    private fun stubVoicePlayer() {
        `when`(voicePlayer.currentSpeed).thenAnswer { playerSpeed }
        `when`(voicePlayer.isPlayingPath(anyString())).thenAnswer { inv ->
            activePath != null && activePath == inv.getArgument<String>(0)
        }
        `when`(voicePlayer.isPausedPath(anyString())).thenAnswer { inv ->
            pausedPath != null && pausedPath == inv.getArgument<String>(0)
        }
        doAnswer {
            if (activePath != null) {
                pausedPath = activePath
                activePath = null
            }
            null
        }.`when`(voicePlayer).pause()
        `when`(voicePlayer.resume()).thenAnswer {
            if (pausedPath != null) {
                activePath = pausedPath
                pausedPath = null
                true
            } else {
                false
            }
        }
        doAnswer {
            activePath = null
            pausedPath = null
            activeOnCompletion = null
            activeOnError = null
            null
        }.`when`(voicePlayer).stop()
        `when`(
            voicePlayer.playResolved(
                originalPath = anyKotlin(),
                resolvedPath = anyKotlin(),
                fileExists = anyBoolean(),
                onProgress = anyNullable(),
                onStateChanged = anyNullable(),
                onError = anyNullable(),
                onCompletion = anyKotlin(),
            ),
        ).thenAnswer { inv ->
            val path = inv.getArgument<String>(0)
            activePath = path
            pausedPath = null
            activeOnError = inv.getArgument(5)
            activeOnCompletion = inv.getArgument(6)
            playedPaths.add(path)
            true
        }
    }

    private fun newAudioFile(name: String): File = tempFolder.newFile(name).apply { writeBytes(byteArrayOf(1, 2, 3)) }

    private fun mediaMsg(
        id: Long,
        mediaType: MediaType,
        path: String? = null,
        chatId: Long = chat1.id,
        mediaFileId: Int = 0,
    ): MessageModel =
        MessageModel(
            id = id,
            chatId = chatId,
            senderName = "Alice",
            text = "",
            time = "10:00",
            isOutbound = false,
            status = MessageStatus.READ,
            mediaType = mediaType,
            mediaFilePath = path,
            mediaFileId = mediaFileId,
        )

    private fun setFocusedRow(position: Int) {
        val focusedView = mock(View::class.java)
        val vh = mock(RecyclerView.ViewHolder::class.java)
        `when`(vh.adapterPosition).thenReturn(position)
        `when`(activity.currentFocus).thenReturn(focusedView)
        `when`(rvMessages.findContainingViewHolder(focusedView)).thenReturn(vh)
        `when`(etComposeInput.hasFocus()).thenReturn(false)
    }

    private fun completeCurrentTrack() {
        val completion = activeOnCompletion
        activePath = null
        pausedPath = null
        activeOnCompletion = null
        activeOnError = null
        completion?.invoke()
    }

    private fun failCurrentTrack() {
        val error = activeOnError
        activePath = null
        pausedPath = null
        activeOnCompletion = null
        activeOnError = null
        error?.invoke()
    }

    @Test
    fun autoAdvancesAcrossConsecutiveVoiceAndAudioRows() {
        val f1 = newAudioFile("v1.ogg")
        val f2 = newAudioFile("a2.mp3")
        val f3 = newAudioFile("v3.ogg")
        val m1 = mediaMsg(1L, MediaType.VOICE, f1.absolutePath)
        val m2 = mediaMsg(2L, MediaType.AUDIO, f2.absolutePath)
        val m3 = mediaMsg(3L, MediaType.VOICE, f3.absolutePath)
        messages = listOf(m1, m2, m3)

        flow.handlePlayVoiceMessage(m1)
        assertEquals(listOf(f1.absolutePath), playedPaths)

        completeCurrentTrack()
        assertEquals(listOf(f1.absolutePath, f2.absolutePath), playedPaths)

        completeCurrentTrack()
        assertEquals(listOf(f1.absolutePath, f2.absolutePath, f3.absolutePath), playedPaths)

        completeCurrentTrack()
        assertEquals(3, playedPaths.size)
        assertEquals(null, playingUpdates.last().first)
    }

    @Test
    fun stopsAtNonAudioRowAndClearsPlayingState() {
        val f1 = newAudioFile("v1.ogg")
        val f3 = newAudioFile("v3.ogg")
        val m1 = mediaMsg(1L, MediaType.VOICE, f1.absolutePath)
        val m2 = mediaMsg(2L, MediaType.NONE)
        val m3 = mediaMsg(3L, MediaType.VOICE, f3.absolutePath)
        messages = listOf(m1, m2, m3)

        flow.handlePlayVoiceMessage(m1)
        completeCurrentTrack()

        assertEquals(listOf(f1.absolutePath), playedPaths)
        assertEquals(null, playingUpdates.last().first)
    }

    @Test
    fun preservesPlaybackSpeedAcrossAutoAdvancedTracks() {
        val f1 = newAudioFile("v1.ogg")
        val f2 = newAudioFile("a2.mp3")
        val m1 = mediaMsg(1L, MediaType.VOICE, f1.absolutePath)
        val m2 = mediaMsg(2L, MediaType.AUDIO, f2.absolutePath)
        messages = listOf(m1, m2)
        playerSpeed = 1.5f

        flow.handlePlayVoiceMessage(m1)
        completeCurrentTrack()

        assertEquals(listOf(f1.absolutePath, f2.absolutePath), playedPaths)
        assertEquals(2L to 1.5f, playingUpdates.last())
    }

    @Test
    fun doesNotAutoAdvanceAfterLeavingConversationOrSwitchingChat() {
        val f1 = newAudioFile("v1.ogg")
        val f2 = newAudioFile("v2.ogg")
        val m1 = mediaMsg(1L, MediaType.VOICE, f1.absolutePath)
        val m2 = mediaMsg(2L, MediaType.VOICE, f2.absolutePath)
        messages = listOf(m1, m2)

        flow.handlePlayVoiceMessage(m1)
        host.screen = Screen.CHAT_LIST
        completeCurrentTrack()
        assertEquals(listOf(f1.absolutePath), playedPaths)

        host.screen = Screen.CONVERSATION
        flow.handlePlayVoiceMessage(m1)
        host.chat = chat2
        completeCurrentTrack()
        assertEquals(listOf(f1.absolutePath, f1.absolutePath), playedPaths)
    }

    @Test
    fun stopsCleanlyOnErrorAndManualStopWithoutAutoAdvancing() {
        val f1 = newAudioFile("v1.ogg")
        val f2 = newAudioFile("v2.ogg")
        val m1 = mediaMsg(1L, MediaType.VOICE, f1.absolutePath)
        val m2 = mediaMsg(2L, MediaType.VOICE, f2.absolutePath)
        messages = listOf(m1, m2)

        flow.handlePlayVoiceMessage(m1)
        failCurrentTrack()
        assertEquals(listOf(f1.absolutePath), playedPaths)
        assertEquals(1, host.toasts.size)
        assertTrue(host.toasts.first().second)

        flow.handlePlayVoiceMessage(m1)
        voicePlayer.stop()
        completeCurrentTrack()
        assertEquals(listOf(f1.absolutePath, f1.absolutePath), playedPaths)
    }

    @Test
    fun pauseAndResumeStillAutoAdvancesWhenTrackFinishes() {
        val f1 = newAudioFile("v1.ogg")
        val f2 = newAudioFile("v2.ogg")
        val m1 = mediaMsg(1L, MediaType.VOICE, f1.absolutePath)
        val m2 = mediaMsg(2L, MediaType.VOICE, f2.absolutePath)
        messages = listOf(m1, m2)

        flow.handlePlayVoiceMessage(m1)
        flow.handlePlayVoiceMessage(m1) // pause
        assertEquals(listOf(1L), pausedUpdates)

        flow.handlePlayVoiceMessage(m1) // resume
        completeCurrentTrack()

        assertEquals(listOf(f1.absolutePath, f2.absolutePath), playedPaths)
    }

    @Test
    fun skipsNextRowWithMissingLocalFileAndInvalidMediaFileId() {
        val f1 = newAudioFile("v1.ogg")
        val m1 = mediaMsg(1L, MediaType.VOICE, f1.absolutePath)
        val m2 = mediaMsg(2L, MediaType.VOICE, path = null, mediaFileId = 0)
        messages = listOf(m1, m2)

        flow.handlePlayVoiceMessage(m1)
        completeCurrentTrack()

        assertEquals(listOf(f1.absolutePath), playedPaths)
        assertTrue(host.pendingDownloads.isEmpty())
        assertTrue(host.toasts.isEmpty())
    }

    @Test
    fun downloadsNextRowWhenMediaFileIdValidAndPlaysWhenReady() {
        val f1 = newAudioFile("v1.ogg")
        val f2 = newAudioFile("v2.ogg")
        val m1 = mediaMsg(1L, MediaType.VOICE, f1.absolutePath)
        val m2 = mediaMsg(2L, MediaType.VOICE, path = null, mediaFileId = 77)
        messages = listOf(m1, m2)

        flow.handlePlayVoiceMessage(m1)
        completeCurrentTrack()

        assertEquals(1, host.pendingDownloads.size)
        val (requestedMsg, callback) = host.pendingDownloads.first()
        assertEquals(2L, requestedMsg.id)

        callback(requestedMsg.copy(mediaFilePath = f2.absolutePath))
        assertEquals(listOf(f1.absolutePath, f2.absolutePath), playedPaths)
    }

    @Test
    fun cancelsStaleAutoAdvanceDownloadOnManualPlayOrChatExit() {
        val f1 = newAudioFile("v1.ogg")
        val f2 = newAudioFile("v2.ogg")
        val m1 = mediaMsg(1L, MediaType.VOICE, f1.absolutePath)
        val m2 = mediaMsg(2L, MediaType.VOICE, path = null, mediaFileId = 77)
        messages = listOf(m1, m2)

        flow.handlePlayVoiceMessage(m1)
        completeCurrentTrack()
        val (requested1, callback1) = host.pendingDownloads.removeAt(0)

        // Manual play cancels the in-flight auto-advance download.
        flow.handlePlayVoiceMessage(m1)
        callback1(requested1.copy(mediaFilePath = f2.absolutePath))
        assertEquals(listOf(f1.absolutePath, f1.absolutePath), playedPaths)

        // Exiting and re-entering the same chat invalidates the in-flight download.
        completeCurrentTrack()
        val (requested2, callback2) = host.pendingDownloads.removeAt(0)
        flow.cancelPendingPlayback()
        callback2(requested2.copy(mediaFilePath = f2.absolutePath))
        assertEquals(listOf(f1.absolutePath, f1.absolutePath), playedPaths)
    }

    @Test
    fun focusAdvancesOnlyFromCompletedRowAndNeverStealsFromComposeOrOtherRow() {
        val f1 = newAudioFile("v1.ogg")
        val f2 = newAudioFile("v2.ogg")
        val f3 = newAudioFile("v3.ogg")
        val m0 = mediaMsg(0L, MediaType.NONE)
        val m1 = mediaMsg(1L, MediaType.VOICE, f1.absolutePath)
        val m2 = mediaMsg(2L, MediaType.AUDIO, f2.absolutePath)
        val m3 = mediaMsg(3L, MediaType.VOICE, f3.absolutePath)
        messages = listOf(m0, m1, m2, m3)

        // Focus sits on m1 (pos 1) -> advancing moves focus to pos 2 and updates softkeys.
        setFocusedRow(1)
        flow.handlePlayVoiceMessage(m1)
        host.softkeyUpdates.clear()
        completeCurrentTrack()
        assertEquals(listOf(2), host.focusedPositions)
        assertEquals(listOf(chat1.id to 2L), host.softkeyUpdates)

        // Focus moves to etComposeInput -> advancing plays m3 without stealing focus or softkeys.
        `when`(etComposeInput.hasFocus()).thenReturn(true)
        host.softkeyUpdates.clear()
        completeCurrentTrack()
        assertEquals(listOf(f1.absolutePath, f2.absolutePath, f3.absolutePath), playedPaths)
        assertEquals(listOf(2), host.focusedPositions)
        assertTrue(host.softkeyUpdates.isEmpty())

        // Focus sits on m0 (pos 0) -> advancing plays m2 without moving focus or softkeys.
        setFocusedRow(0)
        flow.handlePlayVoiceMessage(m1)
        host.focusedPositions.clear()
        host.softkeyUpdates.clear()
        completeCurrentTrack()
        assertTrue(host.focusedPositions.isEmpty())
        assertTrue(host.softkeyUpdates.isEmpty())
    }

    @Test
    fun focusDoesNotStealFromComposeIfMovedDuringAsyncDownload() {
        val f1 = newAudioFile("v1.ogg")
        val f2 = newAudioFile("v2.ogg")
        val m1 = mediaMsg(1L, MediaType.VOICE, f1.absolutePath)
        val m2 = mediaMsg(2L, MediaType.VOICE, path = null, mediaFileId = 88)
        messages = listOf(m1, m2)

        setFocusedRow(0)
        flow.handlePlayVoiceMessage(m1)
        completeCurrentTrack()
        val (requested, callback) = host.pendingDownloads.removeAt(0)

        // User moves focus to compose box while m2 is downloading.
        `when`(etComposeInput.hasFocus()).thenReturn(true)
        host.focusedPositions.clear()
        host.softkeyUpdates.clear()

        callback(requested.copy(mediaFilePath = f2.absolutePath))
        assertEquals(listOf(f1.absolutePath, f2.absolutePath), playedPaths)
        assertTrue(host.focusedPositions.isEmpty())
        assertTrue(host.softkeyUpdates.isEmpty())
    }

    @Test
    fun toggleFocusedVoiceMessageTogglesPlayingAndPausedAndIgnoresIdleOrFocusedCompose() {
        val f1 = newAudioFile("v1.ogg")
        val m0 = mediaMsg(0L, MediaType.NONE)
        val m1 = mediaMsg(1L, MediaType.VOICE, f1.absolutePath)
        messages = listOf(m0, m1)

        // Idle voice message -> does not toggle
        setFocusedRow(1)
        assertFalse(flow.toggleFocusedVoiceMessage())

        // Playing voice message -> toggles to paused
        flow.handlePlayVoiceMessage(m1)
        assertEquals(f1.absolutePath, activePath)
        assertTrue(flow.toggleFocusedVoiceMessage())
        assertEquals(null, activePath)
        assertEquals(f1.absolutePath, pausedPath)
        assertEquals(listOf(1L), pausedUpdates)

        // Paused voice message -> toggles back to playing
        assertTrue(flow.toggleFocusedVoiceMessage())
        assertEquals(f1.absolutePath, activePath)
        assertEquals(null, pausedPath)

        // Compose focused -> ignored
        `when`(etComposeInput.hasFocus()).thenReturn(true)
        assertFalse(flow.toggleFocusedVoiceMessage())
        assertEquals(f1.absolutePath, activePath)

        // Non-voice row focused -> ignored
        setFocusedRow(0)
        assertFalse(flow.toggleFocusedVoiceMessage())
        assertEquals(f1.absolutePath, activePath)
    }

    @Test
    fun retainsPlaybackStateAcrossCancelPendingPlaybackAndAutoAdvancesCrossScreen() {
        val f1 = newAudioFile("v1.ogg")
        val f2 = newAudioFile("v2.ogg")
        val m1 = mediaMsg(1L, MediaType.VOICE, f1.absolutePath).copy(durationSeconds = 90)
        val m2 = mediaMsg(2L, MediaType.VOICE, f2.absolutePath).copy(durationSeconds = 45)
        messages = listOf(m1, m2)
        host.chatMessagesById = mapOf(chat1.id to messages)

        flow.handlePlayVoiceMessage(m1)
        val initialState = flow.activePlaybackState
        assertEquals(chat1.id, initialState?.chatId)
        assertEquals(chat1.title, initialState?.chatTitle)
        assertEquals(1L, initialState?.messageId)
        assertEquals(90_000, initialState?.durationMs)
        assertFalse(initialState?.isPaused ?: true)

        // Leaving conversation triggers cancelPendingPlayback(); active metadata must stay intact.
        host.screen = Screen.CHAT_LIST
        host.chat = null
        flow.cancelPendingPlayback()
        assertEquals(1L, flow.activePlaybackState?.messageId)

        // Completion while on another screen auto-advances to the next consecutive voice note.
        completeCurrentTrack()
        assertEquals(listOf(f1.absolutePath, f2.absolutePath), playedPaths)
        assertEquals(2L, flow.activePlaybackState?.messageId)
        assertEquals(chat1.title, flow.activePlaybackState?.chatTitle)

        // Final completion clears playback state cleanly.
        completeCurrentTrack()
        assertEquals(null, flow.activePlaybackState)
        assertEquals(null, host.playbackStateUpdates.last())
    }

    @Test
    fun miniPlayerControlsToggleSeekCycleSpeedStopAndSyncAdapter() {
        val f1 = newAudioFile("v1.ogg")
        val m1 = mediaMsg(1L, MediaType.VOICE, f1.absolutePath).copy(durationSeconds = 120)
        messages = listOf(m1)
        `when`(voicePlayer.seekBy(anyInt())).thenReturn(25_000)
        `when`(voicePlayer.cyclePlaybackSpeed()).thenAnswer {
            playerSpeed =
                when (playerSpeed) {
                    1.0f -> 1.5f
                    1.5f -> 2.0f
                    else -> 1.0f
                }
            playerSpeed
        }

        flow.handlePlayVoiceMessage(m1)
        assertTrue(flow.seekActivePlayback(5_000))
        assertEquals(25_000, flow.activePlaybackState?.elapsedMs)

        assertEquals(1.5f, flow.cycleActivePlaybackSpeed())
        assertEquals(1.5f, flow.activePlaybackState?.speed)

        // Pause via mini-player control
        flow.toggleActivePlayback()
        assertTrue(flow.activePlaybackState?.isPaused == true)

        // Re-entering source chat restores paused state, speed, and progress on a fresh adapter
        val freshAdapter = mock(MessageAdapter::class.java)
        flow.syncToMessageAdapter(chat1.id, freshAdapter)
        org.mockito.Mockito.verify(freshAdapter).setPausedMessageId(1L)
        org.mockito.Mockito.verify(freshAdapter).setPlaybackSpeed(1.5f)
        org.mockito.Mockito.verify(freshAdapter).setPlaybackProgress(1L, 25_000, 120_000)

        // Resume and stop via mini-player controls
        flow.toggleActivePlayback()
        assertFalse(flow.activePlaybackState?.isPaused ?: true)
        flow.stopActivePlayback()
        assertEquals(null, flow.activePlaybackState)
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> anyKotlin(): T {
        any<T>()
        return null as T
    }

    private fun <T> anyNullable(): T? = any()
}
