// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.Manifest
import android.media.AudioRecord
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.media.DeviceStt
import com.teleflip.app.media.PcmRecorder
import com.teleflip.app.media.SttModel
import com.teleflip.app.media.SttRecognizer
import com.teleflip.app.media.VoiceRecorder
import com.teleflip.app.media.VoiceRecorderError
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.DictationEnginePolicy
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class DictationFlowCleanupTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val testChat =
        ChatModel(
            id = 77L,
            title = "Dictation Test",
            lastMessage = "",
            time = "",
            unreadCount = 0,
            chatType = ChatType.DIRECT,
            avatarLetters = "DT",
        )

    private fun prepareOnDeviceModel(activity: AppCompatActivity) {
        val modelDir =
            File(
                activity.filesDir,
                "${DictationEnginePolicy.MODEL_DIR}/${DictationEnginePolicy.MODEL_NAME}",
            ).apply { mkdirs() }
        for (marker in DictationEnginePolicy.MODEL_MARKERS) {
            File(modelDir, marker).apply {
                parentFile?.mkdirs()
                writeText("ok")
            }
        }
    }

    private fun createDirectPcmRecorder(
        activity: AppCompatActivity,
        outputDir: File,
    ): PcmRecorder {
        val reads = AtomicInteger(0)
        val mockRecord = mock(AudioRecord::class.java)
        `when`(mockRecord.state).thenReturn(AudioRecord.STATE_INITIALIZED)
        doAnswer { invocation ->
            val buf = invocation.getArgument<ByteArray>(0)
            if (reads.incrementAndGet() == 1) {
                buf[0] = 1
                buf[1] = 2
                2
            } else {
                -1
            }
        }.`when`(mockRecord).read(any(ByteArray::class.java), anyInt(), anyInt())

        return PcmRecorder(activity).apply {
            minBufferSizeProvider = { 4096 }
            audioRecordFactory = { mockRecord }
            outputDirProvider = { outputDir }
            workerExecutor = directExecutor()
            mainPoster = { it() }
        }
    }

    private fun createFlow(
        activity: AppCompatActivity,
        pcmRecorder: PcmRecorder,
        model: SttModel,
    ): DictationFlow =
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
        ).apply {
            releaseDispatcher = Dispatchers.Unconfined
            ioDispatcher = Dispatchers.Unconfined
            pcmRecorderFactory = { pcmRecorder }
            deviceSttFactory = { dir -> DeviceStt(dir) { model } }
        }

    @Test
    fun stopAndTranscribe_deletesPcmClipAfterSuccessfulTranscription() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val outputDir = tempFolder.newFolder("dictate_success")
        try {
            val activity = controller.get()
            prepareOnDeviceModel(activity)
            val pcmRecorder = createDirectPcmRecorder(activity, outputDir)
            val model = simpleModel("""{"text": "hello world"}""")
            val flow = createFlow(activity, pcmRecorder, model)

            flow.startDictationFlow(testChat)
            val clipFile = pcmRecorder.currentFile
            assertNotNull("Expected PCM clip file during dictation", clipFile)

            // Wait briefly for writerThread to flush the first chunk
            val deadline = System.currentTimeMillis() + 2_000L
            while ((clipFile?.length() ?: 0L) == 0L && System.currentTimeMillis() < deadline) {
                Thread.sleep(5)
            }
            assertTrue("Expected non-empty PCM clip before stop", clipFile!!.exists() && clipFile.length() > 0L)

            flow.stopAndTranscribe(testChat)
            shadowOf(activity.mainLooper).idle()

            assertFalse("Temporary PCM clip must be deleted after successful transcription", clipFile.exists())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun stopAndTranscribe_deletesPcmClipAfterFailedTranscription() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val outputDir = tempFolder.newFolder("dictate_failure")
        try {
            val activity = controller.get()
            prepareOnDeviceModel(activity)
            val pcmRecorder = createDirectPcmRecorder(activity, outputDir)
            val failingModel =
                object : SttModel {
                    override fun createRecognizer(sampleRate: Float): SttRecognizer {
                        throw IllegalStateException("recognizer failed")
                    }

                    override fun close() = Unit
                }
            val flow = createFlow(activity, pcmRecorder, failingModel)

            flow.startDictationFlow(testChat)
            val clipFile = pcmRecorder.currentFile!!
            val deadline = System.currentTimeMillis() + 2_000L
            while (clipFile.length() == 0L && System.currentTimeMillis() < deadline) {
                Thread.sleep(5)
            }

            flow.stopAndTranscribe(testChat)
            shadowOf(activity.mainLooper).idle()

            assertFalse("Temporary PCM clip must be deleted after failed transcription", clipFile.exists())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun stopAndTranscribe_deletesPcmClipWhenCancelledMidTranscription() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val outputDir = tempFolder.newFolder("dictate_cancel")
        try {
            val activity = controller.get()
            prepareOnDeviceModel(activity)
            val pcmRecorder = createDirectPcmRecorder(activity, outputDir)
            val enteredTranscribe = CountDownLatch(1)
            val releaseTranscribe = CountDownLatch(1)
            val blockingModel =
                object : SttModel {
                    override fun createRecognizer(sampleRate: Float): SttRecognizer =
                        object : SttRecognizer {
                            override fun acceptWaveForm(
                                data: ByteArray,
                                length: Int,
                            ): Boolean {
                                enteredTranscribe.countDown()
                                releaseTranscribe.await(5, TimeUnit.SECONDS)
                                return false
                            }

                            override fun result(): String = """{"text": ""}"""

                            override fun finalResult(): String = """{"text": "cancelled"}"""

                            override fun close() = Unit
                        }

                    override fun close() = Unit
                }
            val flow =
                createFlow(activity, pcmRecorder, blockingModel).apply {
                    ioDispatcher = Dispatchers.IO
                }

            flow.startDictationFlow(testChat)
            val clipFile = pcmRecorder.currentFile!!
            val deadline = System.currentTimeMillis() + 2_000L
            while (clipFile.length() == 0L && System.currentTimeMillis() < deadline) {
                Thread.sleep(5)
            }

            flow.stopAndTranscribe(testChat)
            assertTrue("Expected transcription to start on IO", enteredTranscribe.await(5, TimeUnit.SECONDS))

            flow.cancelDictation()
            releaseTranscribe.countDown()

            val deleteDeadline = System.currentTimeMillis() + 5_000L
            while (clipFile.exists() && System.currentTimeMillis() < deleteDeadline) {
                shadowOf(activity.mainLooper).idle()
                Thread.sleep(10)
            }
            assertFalse("Temporary PCM clip must be deleted when dictation is cancelled", clipFile.exists())
        } finally {
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun duplicateStartAndStopPressesWhileInFlight_areIgnored() {
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO)
        val controller = Robolectric.buildActivity(AppCompatActivity::class.java).setup()
        val outputDir = tempFolder.newFolder("dictate_dup")
        try {
            val activity = controller.get()
            prepareOnDeviceModel(activity)
            val queued = mutableListOf<Runnable>()
            val startCount = AtomicInteger(0)
            val mockRecord = mock(AudioRecord::class.java)
            `when`(mockRecord.state).thenReturn(AudioRecord.STATE_INITIALIZED)
            doAnswer {
                startCount.incrementAndGet()
                null
            }.`when`(mockRecord).startRecording()
            doAnswer { -1 }.`when`(mockRecord).read(any(ByteArray::class.java), anyInt(), anyInt())

            val pcmRecorder =
                PcmRecorder(activity).apply {
                    minBufferSizeProvider = { 4096 }
                    audioRecordFactory = { mockRecord }
                    outputDirProvider = { outputDir }
                    workerExecutor =
                        object : AbstractExecutorService() {
                            override fun shutdown() = Unit

                            override fun shutdownNow(): MutableList<Runnable> = mutableListOf()

                            override fun isShutdown(): Boolean = false

                            override fun isTerminated(): Boolean = false

                            override fun awaitTermination(
                                timeout: Long,
                                unit: TimeUnit,
                            ): Boolean = true

                            override fun execute(command: Runnable) {
                                queued.add(command)
                            }
                        }
                    mainPoster = { it() }
                }
            val flow = createFlow(activity, pcmRecorder, simpleModel("""{"text": "ok"}"""))

            // Two rapid Start presses before worker executes
            flow.startDictationFlow(testChat)
            flow.startDictationFlow(testChat)
            assertEquals("Duplicate start press while starting must be ignored", 1, queued.size)

            // Stop press while start is still in flight must be ignored
            flow.stopAndTranscribe(testChat)
            assertEquals("Stop press while starting must be ignored", 1, queued.size)

            queued.removeAt(0).run()
            assertEquals(1, startCount.get())

            // Two rapid Stop presses while stop is in flight
            flow.stopAndTranscribe(testChat)
            flow.stopAndTranscribe(testChat)
            assertEquals("Duplicate stop press while stopping must be ignored", 1, queued.size)

            queued.removeAt(0).run()
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun simpleModel(finalJson: String): SttModel =
        object : SttModel {
            override fun createRecognizer(sampleRate: Float): SttRecognizer =
                object : SttRecognizer {
                    override fun acceptWaveForm(
                        data: ByteArray,
                        length: Int,
                    ): Boolean = false

                    override fun result(): String = """{"text": ""}"""

                    override fun finalResult(): String = finalJson

                    override fun close() = Unit
                }

            override fun close() = Unit
        }

    private fun directExecutor() =
        object : AbstractExecutorService() {
            override fun shutdown() = Unit

            override fun shutdownNow(): MutableList<Runnable> = mutableListOf()

            override fun isShutdown(): Boolean = false

            override fun isTerminated(): Boolean = false

            override fun awaitTermination(
                timeout: Long,
                unit: TimeUnit,
            ): Boolean = true

            override fun execute(command: Runnable) {
                command.run()
            }
        }
}
