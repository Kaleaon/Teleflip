package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.media.VoicePlayer
import com.teleflip.app.media.VoiceRecording
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.ActiveGroupCall
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.LooperMode
import java.io.File

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class AudioCaptureModeFlowTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
    private lateinit var tvLeft: TextView
    private lateinit var tvCenter: TextView
    private lateinit var tvRight: TextView
    private lateinit var softkeyManager: SoftkeyManager

    private val directChat =
        ChatModel(
            id = 1L,
            title = "Alice",
            lastMessage = "",
            time = "12:00",
            unreadCount = 0,
            chatType = ChatType.DIRECT,
            avatarLetters = "AL",
        )

    private val groupChat =
        ChatModel(
            id = 2L,
            title = "Group",
            lastMessage = "",
            time = "12:00",
            unreadCount = 0,
            chatType = ChatType.GROUP,
            avatarLetters = "GR",
        )

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        tvLeft = TextView(activity)
        tvCenter = TextView(activity)
        tvRight = TextView(activity)
        softkeyManager = SoftkeyManager(tvLeft, tvCenter, tvRight)
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
    }

    @Test
    fun resolve_prioritizesDictationThenVoiceRecordingThenReviewThenNone() {
        assertEquals(
            AudioCaptureMode.DICTATION_RECORDING,
            AudioCaptureMode.resolve(isDictating = true, isVoiceRecording = true, hasPendingVoiceRecording = true),
        )
        assertEquals(
            AudioCaptureMode.DICTATION_RECORDING,
            AudioCaptureMode.resolve(isDictating = true, isVoiceRecording = false, hasPendingVoiceRecording = false),
        )
        assertEquals(
            AudioCaptureMode.VOICE_RECORDING,
            AudioCaptureMode.resolve(isDictating = false, isVoiceRecording = true, hasPendingVoiceRecording = true),
        )
        assertEquals(
            AudioCaptureMode.VOICE_REVIEW,
            AudioCaptureMode.resolve(isDictating = false, isVoiceRecording = false, hasPendingVoiceRecording = true),
        )
        assertEquals(
            AudioCaptureMode.NONE,
            AudioCaptureMode.resolve(isDictating = false, isVoiceRecording = false, hasPendingVoiceRecording = false),
        )
    }

    @Test
    fun keyDispatchFlow_routesCallAndCenterExhaustivelyAcrossAudioCaptureModes() {
        var mode = AudioCaptureMode.DICTATION_RECORDING
        var chat = directChat
        var stopCount = 0
        var sendPendingCount = 0
        var togglePlaybackCount = 0
        var dictationCount = 0

        val telegramManager = mock(TelegramManager::class.java)
        `when`(telegramManager.activeCall).thenReturn(MutableStateFlow<ActiveCall?>(null))
        `when`(telegramManager.activeGroupCall).thenReturn(MutableStateFlow<ActiveGroupCall?>(null))
        val dpadFlow = mock(ConversationDpadFlow::class.java)
        val focusNavFlow = mock(FocusNavigationFlow::class.java)
        val keypadFlow = mock(ConversationKeypadSoftkeyFlow::class.java)
        val convFocusFlow = mock(ConversationFocusFlow::class.java)

        val flow =
            buildKeyDispatchFlow(
                activeChat = { chat },
                audioCaptureMode = { mode },
                telegramManager = telegramManager,
                focusNavigationFlow = focusNavFlow,
                conversationDpadFlow = dpadFlow,
                conversationKeypadSoftkeyFlow = keypadFlow,
                conversationFocusFlow = convFocusFlow,
                onStopRecording = { stopCount++ },
                onSendPending = { sendPendingCount++ },
                onTogglePlayback = { togglePlaybackCount++ },
                onStartDictation = { dictationCount++ },
            )

        val callDown = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CALL)
        val centerDown = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)

        assertTrue(flow.dispatchKeyEvent(callDown))
        assertTrue(flow.dispatchKeyEvent(centerDown))
        assertEquals(2, stopCount)

        mode = AudioCaptureMode.VOICE_RECORDING
        assertTrue(flow.dispatchKeyEvent(callDown))
        assertTrue(flow.dispatchKeyEvent(centerDown))
        assertEquals(4, stopCount)

        mode = AudioCaptureMode.VOICE_REVIEW
        assertTrue(flow.dispatchKeyEvent(callDown))
        assertTrue(flow.dispatchKeyEvent(centerDown))
        assertEquals(1, sendPendingCount)
        assertEquals(1, togglePlaybackCount)

        // Joe, Dec 24 2026: with nothing recording, a Call tap
        // toggles voice input (dictation) and a hold starts the
        // Telegram voice call directly — neither the old
        // tap-to-call menu nor tap-to-voice-note fires: only
        // dictation starts, and only on the tap.
        mode = AudioCaptureMode.NONE
        assertTrue(flow.dispatchKeyEvent(KeyEvent(1_000L, 1_000L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CALL, 0)))
        assertTrue(flow.dispatchKeyEvent(KeyEvent(1_000L, 1_120L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CALL, 0)))
        assertEquals(1, dictationCount)

        assertTrue(flow.dispatchKeyEvent(KeyEvent(2_000L, 2_000L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CALL, 0)))
        assertTrue(flow.dispatchKeyEvent(KeyEvent(2_000L, 2_700L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CALL, 0)))
        assertEquals(1, dictationCount)

        chat = groupChat
        assertTrue(flow.dispatchKeyEvent(KeyEvent(3_000L, 3_000L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CALL, 0)))
        assertTrue(flow.dispatchKeyEvent(KeyEvent(3_000L, 3_120L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CALL, 0)))
        assertEquals(2, dictationCount)
    }

    @Test
    fun keyDispatchFlow_blocksConversationDpadDuringCaptureButKeepsCallOverlayPrecedence() {
        var mode = AudioCaptureMode.DICTATION_RECORDING
        var superDispatchCount = 0

        val telegramManager = mock(TelegramManager::class.java)
        `when`(telegramManager.activeCall).thenReturn(MutableStateFlow<ActiveCall?>(null))
        val dpadFlow = mock(ConversationDpadFlow::class.java)
        val focusNavFlow = mock(FocusNavigationFlow::class.java)
        val keypadFlow = mock(ConversationKeypadSoftkeyFlow::class.java)
        val convFocusFlow = mock(ConversationFocusFlow::class.java)

        val flow =
            buildKeyDispatchFlow(
                activeChat = { directChat },
                audioCaptureMode = { mode },
                telegramManager = telegramManager,
                focusNavigationFlow = focusNavFlow,
                conversationDpadFlow = dpadFlow,
                conversationKeypadSoftkeyFlow = keypadFlow,
                conversationFocusFlow = convFocusFlow,
                onSuperDispatch = {
                    superDispatchCount++
                    false
                },
            )

        val dpadKeys =
            listOf(
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
            )
        for (activeMode in listOf(AudioCaptureMode.VOICE_RECORDING, AudioCaptureMode.VOICE_REVIEW, AudioCaptureMode.DICTATION_RECORDING)) {
            mode = activeMode
            for (key in dpadKeys) {
                assertTrue(flow.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key)))
            }
        }
        verify(dpadFlow, never()).handleConversationDpadKey(KeyEvent.KEYCODE_DPAD_UP)
        verify(dpadFlow, never()).handleConversationDpadKey(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(0, superDispatchCount)

        val overlayDown = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)
        `when`(focusNavFlow.handleCallOverlayDpad(KeyEvent.KEYCODE_DPAD_DOWN, overlayDown)).thenReturn(true)
        assertTrue(flow.dispatchKeyEvent(overlayDown))
        verify(focusNavFlow).handleCallOverlayDpad(KeyEvent.KEYCODE_DPAD_DOWN, overlayDown)

        mode = AudioCaptureMode.NONE
        val normalUp = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)
        `when`(dpadFlow.handleConversationDpadKey(KeyEvent.KEYCODE_DPAD_UP)).thenReturn(true)
        assertTrue(flow.dispatchKeyEvent(normalUp))
        verify(dpadFlow).handleConversationDpadKey(KeyEvent.KEYCODE_DPAD_UP)
    }

    @Test
    fun activityCreateFlow_backCancelsActiveCaptureInsteadOfExitingConversation() {
        var mode = AudioCaptureMode.DICTATION_RECORDING
        var canceledCount = 0
        var showChatListCount = 0

        val telegramManager = mock(TelegramManager::class.java)
        val inlineDrawer = mock(InlineBotDrawerController::class.java)
        val starsTopUp = mock(StarsTopUpRecoveryCoordinator::class.java)
        val createFlow =
            ActivityCreateFlow(
                activity = activity,
                state =
                    ActivityCreateState(
                        currentScreen = { Screen.CONVERSATION },
                        activeChat = { directChat },
                        audioCaptureMode = { mode },
                        activeReplyMessage = { null },
                        activeEditMessage = { null },
                        telegramManager = { telegramManager },
                        setPendingTargetChatId = {},
                        setPendingOpenMissedCalls = {},
                    ),
                views =
                    ActivityCreateViews(
                        setMainContainer = {},
                        setSoftkeyManager = {},
                        setupActiveCallOverlay = {},
                        setTelegramManager = {},
                        setVoiceRecorder = {},
                        setVoicePlayer = {},
                        setLocationHelper = {},
                    ),
                actions =
                    ActivityCreateActions(
                        cancelVoiceRecordingUI = { canceledCount++ },
                        clearReplyOrEditMode = {},
                        showChatListScreen = { showChatListCount++ },
                        openConversation = {},
                        showLoginScreen = {},
                        showSettingsScreen = {},
                        observeTelegramState = {},
                        handleInitialNotificationTargets = { false },
                    ),
                dialogs =
                    ActivityCreateDialogs(
                        selfUpdateReportFlow = { mock(SelfUpdateReportFlow::class.java) },
                        inlineBotDrawerController = { inlineDrawer },
                        starsTopUpRecovery = { starsTopUp },
                        forumTopicDialogs = { mock(ForumTopicDialogs::class.java) },
                        inCallScreen = { mock(InCallScreen::class.java) },
                        shareDeepLinkDialogs = { mock(ShareDeepLinkDialogs::class.java) },
                    ),
                constants = ActivityCreateConstants(1, 2, "reopen"),
            )

        val registerBack = ActivityCreateFlow::class.java.getDeclaredMethod("registerBackCallback")
        registerBack.isAccessible = true
        registerBack.invoke(createFlow)

        for (activeMode in listOf(AudioCaptureMode.DICTATION_RECORDING, AudioCaptureMode.VOICE_RECORDING, AudioCaptureMode.VOICE_REVIEW)) {
            mode = activeMode
            activity.onBackPressedDispatcher.onBackPressed()
        }
        assertEquals(3, canceledCount)
        assertEquals(0, showChatListCount)

        mode = AudioCaptureMode.NONE
        activity.onBackPressedDispatcher.onBackPressed()
        assertEquals(3, canceledCount)
        assertEquals(1, showChatListCount)
    }

    @Test
    fun conversationFocusFlow_guardsAllFiveFocusListenersDuringAudioCapture() {
        var mode = AudioCaptureMode.VOICE_REVIEW
        val pinnedBanner = LinearLayout(activity)
        val btnJump = Button(activity)
        val replyBar = LinearLayout(activity)
        val btnCancelReply = Button(activity)
        val btnSend = Button(activity)

        val focusFlow =
            ConversationFocusFlow(
                views =
                    ConversationFocusViews(
                        layoutPinnedBanner = { pinnedBanner },
                        btnJumpToBottom = { btnJump },
                        layoutReplyEditBar = { replyBar },
                        btnCancelReplyEdit = { btnCancelReply },
                        btnSendMessage = { btnSend },
                        etComposeInput = { null },
                        rvMessages = { null },
                        messageAdapter = { null },
                    ),
                state =
                    ConversationFocusState(
                        audioCaptureMode = { mode },
                        isTabView = { false },
                        isViewInsideDrawer = { false },
                        drawerFocusFromAbove = { false },
                        drawerFocusFromCompose = { false },
                        currentFocus = { null },
                        clearFocusedMessageId = {},
                    ),
                actions =
                    ConversationFocusActions(
                        softkeyManager = { softkeyManager },
                        conversationRightSoftkeyLabel = { "Back" },
                        handleConversationRightSoftkey = {},
                        showAttachMenu = {},
                        focusMessageAt = { _, _ -> },
                        focusActiveCallOverlayIfVisible = { false },
                    ),
            )

        focusFlow.bindConversationControlFocusListeners(directChat)
        val controls = listOf<View>(pinnedBanner, btnJump, replyBar, btnCancelReply, btnSend)

        for (activeMode in listOf(AudioCaptureMode.VOICE_RECORDING, AudioCaptureMode.VOICE_REVIEW, AudioCaptureMode.DICTATION_RECORDING)) {
            mode = activeMode
            softkeyManager.update(left = "Discard", center = "Play", right = "Send")
            for (control in controls) {
                control.onFocusChangeListener?.onFocusChange(control, true)
                assertEquals("Send", tvRight.text.toString())
            }
        }

        mode = AudioCaptureMode.NONE
        pinnedBanner.onFocusChangeListener?.onFocusChange(pinnedBanner, true)
        assertEquals("Jump", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())
    }

    @Test
    fun conversationKeypadSoftkeyFlow_guardsComposeAndInlineSoftkeysDuringCapture() {
        var mode = AudioCaptureMode.VOICE_REVIEW
        val composeInput = EditText(activity)
        val keypadFlow =
            buildKeypadFlow(
                audioCaptureMode = { mode },
                composeInput = composeInput,
            )
        val msg =
            MessageModel(
                id = 5L,
                chatId = directChat.id,
                senderName = "Alice",
                text = "hi",
                time = "12:00",
                isOutbound = false,
            )

        for (activeMode in listOf(AudioCaptureMode.VOICE_RECORDING, AudioCaptureMode.VOICE_REVIEW, AudioCaptureMode.DICTATION_RECORDING)) {
            mode = activeMode
            softkeyManager.update(left = "Discard", center = "Play", right = "Send")
            keypadFlow.updateComposeSoftkeys(directChat)
            keypadFlow.updateSoftkeysForInlineControl(msg, R.id.tv_reactions)
            assertEquals("Send", tvRight.text.toString())
            assertTrue(keypadFlow.handleConversationKeypadEvent(KeyEvent.KEYCODE_2, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_2)))
        }

        mode = AudioCaptureMode.NONE
        keypadFlow.updateComposeSoftkeys(directChat)
        assertEquals("Attach", tvLeft.text.toString())
        assertEquals("Quick", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())

        keypadFlow.updateSoftkeysForInlineControl(msg, R.id.tv_reactions)
        assertEquals("Options", tvLeft.text.toString())
        assertEquals("React", tvCenter.text.toString())
        assertEquals("Back", tvRight.text.toString())
    }

    @Test
    fun conversationKeypadSoftkeyFlow_consumesVoiceSeekKeyUpWithoutFocusingCompose() {
        var mode = AudioCaptureMode.NONE
        var canSeek = true
        val seekDeltas = mutableListOf<Int>()
        val (messageRow, composeInput) = attachMessageAndComposeViews()
        val inputEngine = mock(KeypadInputEngine::class.java)
        val keypadFlow =
            buildKeypadFlow(
                audioCaptureMode = { mode },
                composeInput = composeInput,
                composeInputEngine = { inputEngine },
                seekFocusedVoiceMessage = { delta ->
                    if (!composeInput.hasFocus() && canSeek) {
                        seekDeltas.add(delta)
                        true
                    } else {
                        false
                    }
                },
            )

        val key4Down = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4)
        val key4Up = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_4)
        val key6Down = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_6)
        val key6Up = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_6)

        // Seeking backward and forward consumes both DOWN and UP and keeps focus off compose
        assertTrue(keypadFlow.handleConversationKeypadEvent(KeyEvent.KEYCODE_4, key4Down))
        assertTrue(keypadFlow.handleConversationKeypadEvent(KeyEvent.KEYCODE_4, key4Up))
        assertFalse(composeInput.hasFocus())
        assertTrue(messageRow.hasFocus())

        // Repeated seek presses continue working
        assertTrue(keypadFlow.handleConversationKeypadEvent(KeyEvent.KEYCODE_6, key6Down))
        assertTrue(keypadFlow.handleConversationKeypadEvent(KeyEvent.KEYCODE_6, key6Up))
        assertTrue(keypadFlow.handleConversationKeypadEvent(KeyEvent.KEYCODE_4, key4Down))
        assertTrue(keypadFlow.handleConversationKeypadEvent(KeyEvent.KEYCODE_4, key4Up))
        assertEquals(listOf(-5000, 5000, -5000), seekDeltas)
        assertFalse(composeInput.hasFocus())
        verify(inputEngine, never()).handleKeyEvent(KeyEvent.KEYCODE_4, key4Up)
        verify(inputEngine, never()).handleKeyEvent(KeyEvent.KEYCODE_6, key6Up)

        // If playback ends while key 6 is held, ACTION_UP is still consumed without stealing focus
        assertTrue(keypadFlow.handleConversationKeypadEvent(KeyEvent.KEYCODE_6, key6Down))
        canSeek = false
        assertTrue(keypadFlow.handleConversationKeypadEvent(KeyEvent.KEYCODE_6, key6Up))
        assertFalse(composeInput.hasFocus())
        assertEquals(listOf(-5000, 5000, -5000, 5000), seekDeltas)

        // If voice capture starts while key 4 is held, tracked keys clear and stray ACTION_UP does not focus compose
        canSeek = true
        assertTrue(keypadFlow.handleConversationKeypadEvent(KeyEvent.KEYCODE_4, key4Down))
        mode = AudioCaptureMode.VOICE_RECORDING
        assertTrue(keypadFlow.handleConversationKeypadEvent(KeyEvent.KEYCODE_4, key4Down))
        mode = AudioCaptureMode.NONE
        keypadFlow.handleConversationKeypadEvent(KeyEvent.KEYCODE_4, key4Up)
        assertFalse(composeInput.hasFocus())
    }

    @Test
    fun conversationKeypadSoftkeyFlow_nonSeekingPressStillFocusesComposeAndRoutesToEngine() {
        val (_, composeInput) = attachMessageAndComposeViews()
        val inputEngine = mock(KeypadInputEngine::class.java)
        val keypadFlow =
            buildKeypadFlow(
                audioCaptureMode = { AudioCaptureMode.NONE },
                composeInput = composeInput,
                composeInputEngine = { inputEngine },
            )

        val key4Down = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_4)
        val key4Up = KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_4)
        `when`(inputEngine.handleKeyEvent(KeyEvent.KEYCODE_4, key4Down)).thenReturn(true)
        `when`(inputEngine.handleKeyEvent(KeyEvent.KEYCODE_4, key4Up)).thenReturn(true)

        assertTrue(keypadFlow.handleConversationKeypadEvent(KeyEvent.KEYCODE_4, key4Down))
        assertTrue(composeInput.hasFocus())
        assertTrue(keypadFlow.handleConversationKeypadEvent(KeyEvent.KEYCODE_4, key4Up))
        verify(inputEngine).handleKeyEvent(KeyEvent.KEYCODE_4, key4Down)
        verify(inputEngine).handleKeyEvent(KeyEvent.KEYCODE_4, key4Up)
    }

    private fun attachMessageAndComposeViews(): Pair<View, EditText> {
        val container = LinearLayout(activity)
        val messageRow = View(activity).apply { isFocusable = true }
        val composeInput = EditText(activity)
        container.addView(messageRow)
        container.addView(composeInput)
        activity.setContentView(container)
        messageRow.requestFocus()
        assertTrue(messageRow.hasFocus())
        assertFalse(composeInput.hasFocus())
        return messageRow to composeInput
    }

    private fun buildKeypadFlow(
        audioCaptureMode: () -> AudioCaptureMode,
        composeInput: EditText,
        composeInputEngine: () -> KeypadInputEngine? = { null },
        seekFocusedVoiceMessage: (Int) -> Boolean = { false },
    ): ConversationKeypadSoftkeyFlow =
        ConversationKeypadSoftkeyFlow(
            activity = activity,
            state =
                ConversationKeypadState(
                    audioCaptureMode = audioCaptureMode,
                    etComposeInput = { composeInput },
                    composeInputEngine = composeInputEngine,
                    inlineDrawerVisible = { false },
                    replyOrEditActive = { false },
                ),
            actions =
                ConversationKeypadActions(
                    seekFocusedVoiceMessage = seekFocusedVoiceMessage,
                    softkeyManager = { softkeyManager },
                    showAttachMenu = {},
                    dispatchOutbound = {},
                    jumpToQuotedMessage = { false },
                    handleTranscribeVoiceMessage = {},
                    showReactionPickerDialog = {},
                    showMessageOptionsMenu = {},
                ),
        )

    @Test
    fun overlaySoftkeySync_restoresDictationAndVoiceReviewSoftkeysByMode() {
        var mode = AudioCaptureMode.DICTATION_RECORDING
        val tempFile = File.createTempFile("preview", ".m4a")
        tempFile.deleteOnExit()
        val pending = VoiceRecording(file = tempFile, durationSeconds = 3)
        val voicePlayer = mock(VoicePlayer::class.java)
        `when`(voicePlayer.isPlayingPath(tempFile.absolutePath)).thenReturn(false)

        var dictationSyncCount = 0
        var voiceReviewSyncCount = 0
        var composeSyncCount = 0

        val sync =
            OverlaySoftkeySync(
                activity = activity,
                telegramManager = { mock(TelegramManager::class.java) },
                siblings =
                    OverlaySoftkeySiblings(
                        softkeyManager = { softkeyManager },
                        inCallScreen = { mock(InCallScreen::class.java) },
                    ),
                voicePlayer = { voicePlayer },
                state =
                    OverlaySoftkeyState(
                        currentScreen = { Screen.CONVERSATION },
                        activeDialogCount = { 0 },
                        activeChat = { directChat },
                        settingsSoftkeyUpdater = { null },
                        profileSoftkeyUpdater = { null },
                        focusedMessageId = { null },
                        setFocusedMessageId = {},
                        pendingVoiceRecording = { if (mode == AudioCaptureMode.VOICE_REVIEW) pending else null },
                        audioCaptureMode = { mode },
                    ),
                views =
                    OverlaySoftkeyViews(
                        rvChats = { null },
                        chatListAdapter = { null },
                        messageAdapter = { null },
                        etComposeInput = { null },
                        layoutPinnedBanner = { null },
                        mainContainer = { FrameLayout(activity) },
                        profileFocusControls = { emptyList() },
                        settingsFocusControls = { emptyList() },
                    ),
                host =
                    object : OverlaySoftkeyHost {
                        override fun showChatListOptionsMenu() = Unit

                        override fun openConversation(chat: ChatModel) = Unit

                        override fun updateVoiceReviewSoftkeys(
                            chat: ChatModel,
                            isPlaying: Boolean,
                        ) {
                            voiceReviewSyncCount++
                            softkeyManager.update(left = "Discard", center = if (isPlaying) "Pause" else "Play", right = "Send")
                        }

                        override fun updateDictationSoftkeys(chat: ChatModel) {
                            dictationSyncCount++
                            softkeyManager.update(left = "Cancel", center = "Stop & Transcribe", right = "Discard")
                        }

                        override fun updateSoftkeysForFocusedMessage(
                            chat: ChatModel,
                            msg: MessageModel,
                        ) = Unit

                        override fun isConversationControlFocused(): Boolean = false

                        override fun updateComposeSoftkeys(chat: ChatModel) {
                            composeSyncCount++
                        }
                    },
                focusHost =
                    object : OverlayFocusHost {
                        override fun focusSelectedTabView() = Unit

                        override fun isTabViewFocused(): Boolean = false

                        override fun focusChatAt(position: Int) = Unit

                        override fun isViewVisible(view: View?): Boolean = false

                        override fun focusMessageAt(
                            position: Int,
                            fromDirection: Int,
                        ) = Unit

                        override fun focusConversationZoneBelowMessages(): Boolean = false

                        override fun rebuildProfileFocusChain(allViews: List<View>) = Unit
                    },
            )

        sync.syncConversationSoftkeys(directChat)
        assertEquals(1, dictationSyncCount)
        assertEquals("Cancel", tvLeft.text.toString())
        assertEquals("Stop & Transcribe", tvCenter.text.toString())
        assertEquals("Discard", tvRight.text.toString())

        mode = AudioCaptureMode.VOICE_REVIEW
        sync.syncConversationSoftkeys(directChat)
        assertEquals(1, voiceReviewSyncCount)
        assertEquals("Discard", tvLeft.text.toString())
        assertEquals("Play", tvCenter.text.toString())
        assertEquals("Send", tvRight.text.toString())

        mode = AudioCaptureMode.VOICE_RECORDING
        sync.syncConversationSoftkeys(directChat)
        assertEquals(0, composeSyncCount)

        mode = AudioCaptureMode.NONE
        sync.syncConversationSoftkeys(directChat)
        assertEquals(1, composeSyncCount)
    }

    @Test
    fun conversationLayout_recordingBarIsFocusableWithoutTouchModeFocus() {
        val root = LayoutInflater.from(activity).inflate(R.layout.view_chat_conversation, null)
        val recordingBar = root.findViewById<View>(R.id.layout_voice_recording)
        assertTrue(recordingBar.isFocusable)
        assertFalse(recordingBar.isFocusableInTouchMode)
    }

    @Test
    fun keyDispatchFlow_focusSearchFailureFromFocusedViewIsConsumedNotCrash() {
        // Dec 24 2026 login crash x3 (4058G): TAB key-up on the
        // login EditText threw IllegalStateException from
        // TextView's focus search after the auth state advanced
        // and its target could no longer take focus.
        val telegramManager = mock(TelegramManager::class.java)
        `when`(telegramManager.activeCall).thenReturn(MutableStateFlow<ActiveCall?>(null))
        val flow =
            buildKeyDispatchFlow(
                activeChat = { directChat },
                audioCaptureMode = { AudioCaptureMode.NONE },
                telegramManager = telegramManager,
                focusNavigationFlow = mock(FocusNavigationFlow::class.java),
                conversationDpadFlow = mock(ConversationDpadFlow::class.java),
                conversationKeypadSoftkeyFlow = mock(ConversationKeypadSoftkeyFlow::class.java),
                conversationFocusFlow = mock(ConversationFocusFlow::class.java),
                onSuperDispatch = {
                    throw IllegalStateException("focus search returned a view that wasn't able to take focus!")
                },
            )

        assertTrue(flow.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN)))
    }

    @Suppress("LongParameterList")
    private fun buildKeyDispatchFlow(
        activeChat: () -> ChatModel?,
        audioCaptureMode: () -> AudioCaptureMode,
        telegramManager: TelegramManager,
        focusNavigationFlow: FocusNavigationFlow,
        conversationDpadFlow: ConversationDpadFlow,
        conversationKeypadSoftkeyFlow: ConversationKeypadSoftkeyFlow,
        conversationFocusFlow: ConversationFocusFlow,
        onStopRecording: () -> Unit = {},
        onSendPending: () -> Unit = {},
        onTogglePlayback: () -> Unit = {},
        onStartDictation: () -> Unit = {},
        onSuperDispatch: () -> Boolean = { false },
    ): KeyDispatchFlow =
        KeyDispatchFlow(
            views =
                KeyDispatchViews(
                    currentFocus = { null },
                    decorFindFocus = { null },
                    etLoginInput = { null },
                    etRegisterFirstName = { null },
                    etRegisterLastName = { null },
                    rvChats = { null },
                    viewById = { null },
                ),
            state =
                KeyDispatchState(
                    currentScreen = { Screen.CONVERSATION },
                    activeChat = activeChat,
                    chatListAdapter = { null },
                    settingsInputEngines = { emptyMap() },
                    loginInputEngine = { null },
                    registerFirstNameEngine = { null },
                    registerLastNameEngine = { null },
                    audioCaptureMode = audioCaptureMode,
                    softkeyManager = { softkeyManager },
                ),
            flows =
                KeyDispatchFlows(
                    telegramManager = { telegramManager },
                    inCallScreen = { mock(InCallScreen::class.java) },
                    focusNavigationFlow = { focusNavigationFlow },
                    conversationDpadFlow = { conversationDpadFlow },
                    conversationKeypadSoftkeyFlow = { conversationKeypadSoftkeyFlow },
                    conversationFocusFlow = { conversationFocusFlow },
                    overlaySoftkeySync = { mock(OverlaySoftkeySync::class.java) },
                    chatListTabFilter = { mock(ChatListTabFilter::class.java) },
                ),
            actions =
                KeyDispatchActions(
                    handlePasscodeLockKeyDown = { _, _ -> false },
                    stopRecordingFlow = { onStopRecording() },
                    sendPendingVoiceRecording = { onSendPending() },
                    togglePendingVoicePlayback = { onTogglePlayback() },
                    startDictationFlow = { onStartDictation() },
                    showSettingsScreen = {},
                    openConversation = {},
                    superDispatch = { onSuperDispatch() },
                ),
            callsScreen = { mock(CallsScreen::class.java) },
            showCallsScreen = {},
        )
}
