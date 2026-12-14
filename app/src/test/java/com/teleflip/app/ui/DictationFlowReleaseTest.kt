package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.Screen
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.media.DeviceStt
import com.teleflip.app.media.SttModel
import com.teleflip.app.media.SttRecognizer
import com.teleflip.app.media.VoiceRecorder
import com.teleflip.app.media.VoiceRecorderError
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class DictationFlowReleaseTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private class TrackingModel : SttModel {
        @Volatile
        var closed: Boolean = false
            private set

        override fun createRecognizer(sampleRate: Float): SttRecognizer =
            object : SttRecognizer {
                override fun acceptWaveForm(
                    data: ByteArray,
                    length: Int,
                ): Boolean = false

                override fun result(): String = """{"text": ""}"""

                override fun finalResult(): String = """{"text": "hi"}"""

                override fun close() = Unit
            }

        override fun close() {
            closed = true
        }
    }

    private fun createDictationFlow(
        activity: AppCompatActivity,
        model: TrackingModel,
    ): DictationFlow {
        val flow =
            DictationFlow(
                activity = activity,
                notify = { _, _ -> },
                keypadTimeoutMs = { 500L },
                reqAudioPerm = 100,
                voiceRecorder = { mock(VoiceRecorder::class.java) },
                softkeyManager = { mock(SoftkeyManager::class.java) },
                views =
                    DictationViews(
                        layoutCompose = { null },
                        layoutVoiceRecording = { null },
                        tvRecordTimer = { null },
                        tvRecordStatus = { null },
                        etComposeInput = { null },
                        composeInputEngine = { null },
                    ),
                host =
                    object : DictationHost {
                        override fun handleVoiceRecordingError(
                            chat: ChatModel,
                            error: VoiceRecorderError,
                        ) = Unit

                        override fun cancelActiveVoiceOperations(chat: ChatModel) = Unit

                        override fun restoreConversationSoftkeys(chat: ChatModel) = Unit

                        override fun mcpFailureLine(failure: McpFailure): String = ""
                    },
            )
        flow.releaseDispatcher = Dispatchers.Unconfined
        flow.deviceSttFactory = { dir -> DeviceStt(dir) { model } }
        return flow
    }

    private fun createPcmFile(): File {
        val file = tempFolder.newFile("sample.pcm")
        file.writeBytes(ByteArray(128) { 1 })
        return file
    }

    @Test
    fun idleReleaseTimer_shutsDownDeviceSttAfterDelay() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        try {
            val activity = controller.get()
            val model = TrackingModel()
            val flow = createDictationFlow(activity, model)
            flow.idleReleaseDelayMs = 50L

            val stt = flow.getOrCreateDeviceStt(tempFolder.root)
            assertEquals("hi", stt.transcribePcmFile(createPcmFile()))
            assertFalse(model.closed)

            flow.scheduleIdleRelease()
            shadowOf(activity.mainLooper).idleFor(100L, TimeUnit.MILLISECONDS)

            assertTrue("Idle timer should release Vosk model after delay", model.closed)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun startDictationFlow_cancelsPendingIdleReleaseTimer() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        try {
            val activity = controller.get()
            val model = TrackingModel()
            val flow = createDictationFlow(activity, model)
            flow.idleReleaseDelayMs = 50L

            val stt = flow.getOrCreateDeviceStt(tempFolder.root)
            assertEquals("hi", stt.transcribePcmFile(createPcmFile()))

            flow.scheduleIdleRelease()
            // Starting a new dictation cancels the idle timer before permission/engine checks return.
            flow.startDictationFlow(
                ChatModel(
                    id = 1L,
                    title = "Test",
                    lastMessage = "",
                    time = "",
                    unreadCount = 0,
                    chatType = ChatType.DIRECT,
                    avatarLetters = "T",
                ),
            )
            shadowOf(activity.mainLooper).idleFor(100L, TimeUnit.MILLISECONDS)

            assertFalse("Starting dictation should cancel the pending idle release", model.closed)

            flow.shutdownDeviceStt()
            assertTrue(model.closed)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun lifecycleFlowOnStop_invokesShutdownDeviceStt() {
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        try {
            val activity = controller.get()
            val shutdownCalls = AtomicInteger(0)
            val lifecycleFlow =
                LifecycleFlow(
                    activity = activity,
                    state =
                        LifecycleState(
                            telegramManager = { mock(TelegramManager::class.java) },
                            currentScreen = { Screen.CHAT_LIST },
                            activeChat = { null },
                            pendingTargetMessageId = { null },
                        ),
                    views =
                        LifecycleViews(
                            rvChats = { null },
                            chatListAdapter = { null },
                            focusedChatId = { null },
                            rvMessages = { null },
                            messageAdapter = { null },
                            focusedMessageId = { null },
                            etComposeInput = { null },
                        ),
                    actions =
                        LifecycleActions(
                            navigateTo = { _, _ -> },
                            renderConversation = { _, _ -> },
                            renderProfileScreen = { _ -> },
                            renderSettingsScreen = { },
                            renderCallsScreen = { },
                            renderLoginScreen = { },
                            renderChatListScreen = { },
                            markVisibleConversationRead = { },
                            ensureLiveLocationRefreshLoop = { },
                        ),
                    focusActions =
                        LifecycleFocusActions(
                            isActiveCallOverlayFocused = { false },
                            isTabViewFocused = { false },
                            focusChatAt = { _ -> },
                            restoreCallsFocus = { },
                            isConversationControlFocused = { false },
                            focusMessageAt = { _ -> },
                        ),
                    teardown =
                        LifecycleTeardown(
                            cancelLiveLocationRefresh = { },
                            unregisterReportFlushNetworkCallback = { },
                            cancelMcpAssist = { },
                            cancelJobs = { },
                            cancelActiveVoiceOperations = { },
                            cancelVoiceRecorder = { },
                            cancelDictationPcm = { },
                            stopVoicePlayer = { },
                            shutdownDeviceTts = { },
                        ),
                    shutdown =
                        LifecycleShutdown(
                            shutdownDeviceStt = { shutdownCalls.incrementAndGet() },
                            cleanupInCallAudio = { },
                            commitPendingUndo = { },
                        ),
                )

            lifecycleFlow.onStop()
            assertEquals(1, shutdownCalls.get())
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
