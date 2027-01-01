package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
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
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.LooperMode

@RunWith(AndroidJUnit4::class)
@LooperMode(LooperMode.Mode.PAUSED)
class KeyDispatchFlowCenterKeyReleaseTest {
    private lateinit var controller: ActivityController<AppCompatActivity>
    private lateinit var activity: AppCompatActivity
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

    private val centerKeys =
        listOf(
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
        )

    @Before
    fun setUp() {
        controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        activity = controller.get()
        activity.setTheme(R.style.Theme_TeleFlip)
        softkeyManager =
            SoftkeyManager(
                tvLeft = TextView(activity),
                tvCenter = TextView(activity),
                tvRight = TextView(activity),
            )
    }

    @After
    fun tearDown() {
        controller.pause().stop().destroy()
    }

    @Test
    fun audioCaptureModes_consumeCenterAndEnterReleasesEvenAfterTransitionToNone() {
        val modes =
            listOf(
                AudioCaptureMode.VOICE_RECORDING,
                AudioCaptureMode.DICTATION_RECORDING,
                AudioCaptureMode.VOICE_REVIEW,
            )
        for (keyCode in centerKeys) {
            for (initialMode in modes) {
                var mode = initialMode
                var stopCount = 0
                var togglePlaybackCount = 0
                val superEvents = mutableListOf<KeyEvent>()
                val flow =
                    buildKeyDispatchFlow(
                        audioCaptureMode = { mode },
                        onStopRecording = {
                            stopCount++
                            mode = AudioCaptureMode.NONE
                        },
                        onTogglePlayback = {
                            togglePlaybackCount++
                            mode = AudioCaptureMode.NONE
                        },
                        onSuperDispatch = { event ->
                            superEvents.add(event)
                            false
                        },
                    )

                assertTrue(flow.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode)))
                assertTrue(flow.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode)))

                if (initialMode == AudioCaptureMode.VOICE_REVIEW) {
                    assertEquals(0, stopCount)
                    assertEquals(1, togglePlaybackCount)
                } else {
                    assertEquals(1, stopCount)
                    assertEquals(0, togglePlaybackCount)
                }
                assertTrue(superEvents.isEmpty())
            }
        }
    }

    @Test
    fun centerClickableView_performsClickOnceAndConsumesCenterAndEnterRelease() {
        for (keyCode in centerKeys) {
            val button = Button(activity)
            var currentFocus: View? = button
            var clickCount = 0
            button.setOnClickListener {
                clickCount++
                // Simulate focus moving away during click (e.g., banner dismissed or screen changed)
                currentFocus = null
            }
            val convFocusFlow = mock(ConversationFocusFlow::class.java)
            `when`(convFocusFlow.isCenterClickableView(button)).thenReturn(true)
            val superEvents = mutableListOf<KeyEvent>()
            val flow =
                buildKeyDispatchFlow(
                    currentFocus = { currentFocus },
                    conversationFocusFlow = convFocusFlow,
                    onSuperDispatch = { event ->
                        superEvents.add(event)
                        false
                    },
                )

            assertTrue(flow.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode)))
            assertTrue(flow.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode)))

            assertEquals(1, clickCount)
            assertTrue(superEvents.isEmpty())
        }
    }

    @Test
    fun softkeyManager_runsOnCenterClickOnceAndConsumesReleaseWhenCallbackClearsSoftkeyOrMovesFocus() {
        for (keyCode in centerKeys) {
            val editText = EditText(activity)
            var currentFocus: View? = editText
            var centerClickCount = 0
            softkeyManager.update(
                center = "Send",
                onCenter = {
                    centerClickCount++
                    softkeyManager.update(center = "", onCenter = null)
                    currentFocus = null
                },
            )
            val superEvents = mutableListOf<KeyEvent>()
            val flow =
                buildKeyDispatchFlow(
                    currentFocus = { currentFocus },
                    onSuperDispatch = { event ->
                        superEvents.add(event)
                        false
                    },
                )

            assertTrue(flow.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode)))
            assertTrue(flow.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode)))

            assertEquals(1, centerClickCount)
            assertTrue(superEvents.isEmpty())
        }
    }

    @Test
    fun heldRepeatDown_isSwallowedAndSubsequentReleaseIsConsumedOnce() {
        for (keyCode in centerKeys) {
            var centerClickCount = 0
            softkeyManager.update(
                center = "Play",
                onCenter = { centerClickCount++ },
            )
            val superEvents = mutableListOf<KeyEvent>()
            val flow =
                buildKeyDispatchFlow(
                    onSuperDispatch = { event ->
                        superEvents.add(event)
                        false
                    },
                )

            assertTrue(flow.dispatchKeyEvent(KeyEvent(1_000L, 1_000L, KeyEvent.ACTION_DOWN, keyCode, 0)))
            assertTrue(flow.dispatchKeyEvent(KeyEvent(1_000L, 1_300L, KeyEvent.ACTION_DOWN, keyCode, 1)))
            assertTrue(flow.dispatchKeyEvent(KeyEvent(1_000L, 1_600L, KeyEvent.ACTION_DOWN, keyCode, 2)))
            assertTrue(flow.dispatchKeyEvent(KeyEvent(1_000L, 1_700L, KeyEvent.ACTION_UP, keyCode, 0)))

            assertEquals(1, centerClickCount)
            assertTrue(superEvents.isEmpty())
        }
    }

    @Test
    fun unhandledCenterAndEnter_forwardsBothDownAndUpToSuperDispatch() {
        for (keyCode in centerKeys) {
            softkeyManager.update(center = "", onCenter = null)
            val superEvents = mutableListOf<KeyEvent>()
            val flow =
                buildKeyDispatchFlow(
                    onSuperDispatch = { event ->
                        superEvents.add(event)
                        false
                    },
                )

            assertFalse(flow.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode)))
            assertFalse(flow.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode)))

            assertEquals(2, superEvents.size)
            assertEquals(KeyEvent.ACTION_DOWN, superEvents[0].action)
            assertEquals(keyCode, superEvents[0].keyCode)
            assertEquals(KeyEvent.ACTION_UP, superEvents[1].action)
            assertEquals(keyCode, superEvents[1].keyCode)
        }
    }

    @Test
    fun stolenActionUp_isClearedOnNextInitialDownSoUnhandledPressForwardsBothDownAndUp() {
        for (keyCode in centerKeys) {
            var centerClickCount = 0
            softkeyManager.update(
                center = "Open",
                onCenter = {
                    centerClickCount++
                    // Simulate dialog opening and clearing activity center softkey;
                    // the dialog steals ACTION_UP so KeyDispatchFlow never receives it.
                    softkeyManager.update(center = "", onCenter = null)
                },
            )
            val superEvents = mutableListOf<KeyEvent>()
            val flow =
                buildKeyDispatchFlow(
                    onSuperDispatch = { event ->
                        superEvents.add(event)
                        false
                    },
                )

            // First press handled, ACTION_UP never delivered to KeyDispatchFlow
            assertTrue(flow.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode)))
            assertEquals(1, centerClickCount)
            assertTrue(superEvents.isEmpty())

            // Later unhandled press must clear stale tracking and pass both DOWN and UP through
            assertFalse(flow.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode)))
            assertFalse(flow.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode)))

            assertEquals(2, superEvents.size)
            assertEquals(KeyEvent.ACTION_DOWN, superEvents[0].action)
            assertEquals(keyCode, superEvents[0].keyCode)
            assertEquals(KeyEvent.ACTION_UP, superEvents[1].action)
            assertEquals(keyCode, superEvents[1].keyCode)
        }
    }

    @Test
    fun centerAndEnterTracking_isIsolatedPerKeyCode() {
        softkeyManager.update(
            center = "Send",
            onCenter = { softkeyManager.update(center = "", onCenter = null) },
        )
        val superEvents = mutableListOf<KeyEvent>()
        val flow =
            buildKeyDispatchFlow(
                onSuperDispatch = { event ->
                    superEvents.add(event)
                    false
                },
            )

        assertTrue(flow.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        // Unrelated ENTER release must not be swallowed by DPAD_CENTER tracking
        assertFalse(flow.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)))
        assertEquals(1, superEvents.size)
        assertEquals(KeyEvent.KEYCODE_ENTER, superEvents[0].keyCode)

        // Matching DPAD_CENTER release is still consumed
        assertTrue(flow.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertEquals(1, superEvents.size)
    }

    @Suppress("LongParameterList")
    private fun buildKeyDispatchFlow(
        currentFocus: () -> View? = { null },
        decorFindFocus: () -> View? = { null },
        audioCaptureMode: () -> AudioCaptureMode = { AudioCaptureMode.NONE },
        conversationFocusFlow: ConversationFocusFlow = mock(ConversationFocusFlow::class.java),
        onStopRecording: () -> Unit = {},
        onTogglePlayback: () -> Unit = {},
        onSuperDispatch: (KeyEvent) -> Boolean = { false },
    ): KeyDispatchFlow {
        val telegramManager = mock(TelegramManager::class.java)
        `when`(telegramManager.activeCall).thenReturn(MutableStateFlow<ActiveCall?>(null))
        return KeyDispatchFlow(
            views =
                KeyDispatchViews(
                    currentFocus = currentFocus,
                    decorFindFocus = decorFindFocus,
                    etLoginInput = { null },
                    etRegisterFirstName = { null },
                    etRegisterLastName = { null },
                    rvChats = { null },
                    viewById = { null },
                ),
            state =
                KeyDispatchState(
                    currentScreen = { Screen.CONVERSATION },
                    activeChat = { directChat },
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
                    focusNavigationFlow = { mock(FocusNavigationFlow::class.java) },
                    conversationDpadFlow = { mock(ConversationDpadFlow::class.java) },
                    conversationKeypadSoftkeyFlow = { mock(ConversationKeypadSoftkeyFlow::class.java) },
                    conversationFocusFlow = { conversationFocusFlow },
                    overlaySoftkeySync = { mock(OverlaySoftkeySync::class.java) },
                    chatListTabFilter = { mock(ChatListTabFilter::class.java) },
                ),
            actions =
                KeyDispatchActions(
                    handlePasscodeLockKeyDown = { _, _ -> false },
                    stopRecordingFlow = { onStopRecording() },
                    sendPendingVoiceRecording = {},
                    togglePendingVoicePlayback = { onTogglePlayback() },
                    showSettingsScreen = {},
                    openConversation = {},
                    superDispatch = { event -> onSuperDispatch(event) },
                ),
            callsScreen = { mock(CallsScreen::class.java) },
            showCallsScreen = {},
        )
    }
}
