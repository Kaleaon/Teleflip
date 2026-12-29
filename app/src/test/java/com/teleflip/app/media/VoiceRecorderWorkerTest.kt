// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import android.content.Context
import android.media.MediaRecorder
import android.os.Looper
import com.teleflip.app.storage.VoiceRecordingCachePruner
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
class VoiceRecorderWorkerTest {
    @Before
    fun setUp() {
        VoiceRecordingCachePruner.clearActiveForTesting()
    }

    @After
    fun tearDown() {
        VoiceRecordingCachePruner.clearActiveForTesting()
    }

    @Test
    fun startPauseResumeStop_runHardwareAndFileIoOffMainThreadAndDeliverCallbacksOnMainLooper() {
        val tempDir = Files.createTempDirectory("voice_worker_threads").toFile()
        try {
            val mainThread = Looper.getMainLooper().thread
            val dirThread = AtomicReference<Thread?>()
            val workerThreads = HashMap<String, AtomicReference<Thread?>>()
            val mockMediaRecorder = mockTrackingMediaRecorder(workerThreads)
            val nowMs = AtomicLong(1_000L)

            val recorder =
                VoiceRecorder(mock(Context::class.java)).apply {
                    mediaRecorderFactory = { mockMediaRecorder }
                    outputDirProvider = {
                        dirThread.set(Thread.currentThread())
                        tempDir
                    }
                    clockMillis = { nowMs.get() }
                }

            val (startedOk, onStartedThread) = awaitBooleanCallback { cb -> recorder.startRecording(onTick = {}, onStarted = cb) }
            assertTrue(startedOk)
            assertEquals(mainThread, onStartedThread)
            assertNotEquals(mainThread, dirThread.get())
            assertNotEquals(mainThread, workerThreads["prepare"]?.get())

            nowMs.set(3_000L)
            val (pausedOk, onPauseThread) = awaitBooleanCallback { cb -> recorder.pauseRecording(cb) }
            assertTrue(pausedOk)
            assertEquals(mainThread, onPauseThread)
            assertNotEquals(mainThread, workerThreads["pause"]?.get())

            val (resumedOk, onResumeThread) = awaitBooleanCallback { cb -> recorder.resumeRecording(cb) }
            assertTrue(resumedOk)
            assertEquals(mainThread, onResumeThread)
            assertNotEquals(mainThread, workerThreads["resume"]?.get())

            nowMs.set(5_000L)
            val stopLatch = CountDownLatch(1)
            val onStopThread = AtomicReference<Thread?>()
            val recordingRef = AtomicReference<VoiceRecording?>()
            recorder.stopRecording { rec ->
                onStopThread.set(Thread.currentThread())
                recordingRef.set(rec)
                stopLatch.countDown()
            }
            awaitLatchAndIdleMain(stopLatch)
            assertNotNull(recordingRef.get())
            assertEquals(4, recordingRef.get()!!.durationSeconds)
            assertEquals(mainThread, onStopThread.get())
            assertNotEquals(mainThread, workerThreads["stop"]?.get())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun mockTrackingMediaRecorder(workerThreads: MutableMap<String, AtomicReference<Thread?>>): MediaRecorder {
        val prepareThread = AtomicReference<Thread?>().also { workerThreads["prepare"] = it }
        val pauseThread = AtomicReference<Thread?>().also { workerThreads["pause"] = it }
        val resumeThread = AtomicReference<Thread?>().also { workerThreads["resume"] = it }
        val stopThread = AtomicReference<Thread?>().also { workerThreads["stop"] = it }
        return mock(MediaRecorder::class.java).apply {
            doAnswer { invocation ->
                File(invocation.getArgument<String>(0)).writeBytes(ByteArray(512) { 1 })
                null
            }.`when`(this).setOutputFile(anyString())
            doAnswer {
                prepareThread.set(Thread.currentThread())
                null
            }.`when`(this).prepare()
            doAnswer {
                pauseThread.set(Thread.currentThread())
                null
            }.`when`(this).pause()
            doAnswer {
                resumeThread.set(Thread.currentThread())
                null
            }.`when`(this).resume()
            doAnswer {
                stopThread.set(Thread.currentThread())
                null
            }.`when`(this).stop()
        }
    }

    private fun awaitBooleanCallback(invoke: ((Boolean) -> Unit) -> Unit): Pair<Boolean, Thread?> {
        val latch = CountDownLatch(1)
        val result = AtomicBoolean(false)
        val callbackThread = AtomicReference<Thread?>()
        invoke { ok ->
            callbackThread.set(Thread.currentThread())
            result.set(ok)
            latch.countDown()
        }
        awaitLatchAndIdleMain(latch)
        return result.get() to callbackThread.get()
    }

    @Test
    fun rapidStartThenCancelWhilePrepareBlocked_releasesHardwareAndDeletesPartialFile() {
        val tempDir = Files.createTempDirectory("voice_worker_cancel").toFile()
        try {
            val enteredPrepare = CountDownLatch(1)
            val releasePrepare = CountDownLatch(1)
            val startedLatch = CountDownLatch(1)
            val cancelLatch = CountDownLatch(1)
            val startedResult = AtomicBoolean(true)
            val errorInvoked = AtomicBoolean(false)
            val outputFileRef = AtomicReference<File?>()

            val mockMediaRecorder = mock(MediaRecorder::class.java)
            doAnswer { invocation ->
                val path = invocation.getArgument<String>(0)
                val file = File(path).apply { writeBytes(byteArrayOf(1, 2, 3)) }
                outputFileRef.set(file)
                null
            }.`when`(mockMediaRecorder).setOutputFile(anyString())
            doAnswer {
                enteredPrepare.countDown()
                releasePrepare.await(5, TimeUnit.SECONDS)
                null
            }.`when`(mockMediaRecorder).prepare()

            val recorder =
                VoiceRecorder(mock(Context::class.java)).apply {
                    mediaRecorderFactory = { mockMediaRecorder }
                    outputDirProvider = { tempDir }
                }

            recorder.startRecording(
                onTick = {},
                onError = { _, _ -> errorInvoked.set(true) },
                onStarted = { ok ->
                    startedResult.set(ok)
                    startedLatch.countDown()
                },
            )
            assertTrue("Worker should enter prepare()", enteredPrepare.await(5, TimeUnit.SECONDS))
            assertTrue("Recorder should report starting while setup is in flight", recorder.isStarting())

            recorder.cancelRecording { cancelLatch.countDown() }
            assertFalse("isStarting should clear immediately on cancel", recorder.isStarting())
            releasePrepare.countDown()

            awaitLatchAndIdleMain(startedLatch)
            awaitLatchAndIdleMain(cancelLatch)

            assertFalse("Cancelled start must report started=false", startedResult.get())
            assertFalse("Cancelled start must not emit onError", errorInvoked.get())
            assertFalse(recorder.isRecording())
            assertNull(recorder.recorder)
            assertNull(recorder.currentFile)
            assertNotNull(outputFileRef.get())
            assertFalse("Partial file must be deleted on mid-start cancel", outputFileRef.get()!!.exists())
            verify(mockMediaRecorder).stop()
            verify(mockMediaRecorder).release()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun amplitudePolling_runsOffMainThread_excludesPausedPeriods_andEncodesWaveform() {
        val tempDir = Files.createTempDirectory("voice_worker_waveform").toFile()
        try {
            val mainThread = Looper.getMainLooper().thread
            val amplitudeThreads = CopyOnWriteArrayList<Thread>()
            val amplitudeCalls = AtomicInteger(0)
            val pausedFlag = AtomicBoolean(false)
            val calledWhilePaused = AtomicBoolean(false)
            val sampleSequence = intArrayOf(4_000, 12_000, 24_000, 8_000, 16_000, 32_000)

            val mockMediaRecorder =
                mock(MediaRecorder::class.java).apply {
                    doAnswer { invocation ->
                        File(invocation.getArgument<String>(0)).writeBytes(ByteArray(256) { 2 })
                        null
                    }.`when`(this).setOutputFile(anyString())
                    doAnswer {
                        amplitudeThreads.add(Thread.currentThread())
                        if (pausedFlag.get()) {
                            calledWhilePaused.set(true)
                        }
                        val idx = amplitudeCalls.getAndIncrement()
                        sampleSequence[idx.coerceAtMost(sampleSequence.lastIndex)]
                    }.`when`(this).maxAmplitude
                    doAnswer {
                        pausedFlag.set(true)
                        null
                    }.`when`(this).pause()
                    doAnswer {
                        pausedFlag.set(false)
                        null
                    }.`when`(this).resume()
                }

            val recorder =
                VoiceRecorder(mock(Context::class.java)).apply {
                    mediaRecorderFactory = { mockMediaRecorder }
                    outputDirProvider = { tempDir }
                }

            val (startedOk, _) = awaitBooleanCallback { cb -> recorder.startRecording(onTick = {}, onStarted = cb) }
            assertTrue(startedOk)

            // Advance main looper to trigger periodic polling while active
            shadowOf(Looper.getMainLooper()).idleFor(350, TimeUnit.MILLISECONDS)

            val (pausedOk, _) = awaitBooleanCallback { cb -> recorder.pauseRecording(cb) }
            assertTrue(pausedOk)
            val countAtPause = amplitudeCalls.get()
            assertTrue("Expected amplitude samples before pause", countAtPause >= 2)

            // Advance main looper while paused: polling must stay paused
            shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS)
            assertEquals("No amplitude samples should be taken while paused", countAtPause, amplitudeCalls.get())
            assertFalse("getMaxAmplitude must not be called while paused", calledWhilePaused.get())

            val (resumedOk, _) = awaitBooleanCallback { cb -> recorder.resumeRecording(cb) }
            assertTrue(resumedOk)
            shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS)

            val stopLatch = CountDownLatch(1)
            val recordingRef = AtomicReference<VoiceRecording?>()
            recorder.stopRecording { rec ->
                recordingRef.set(rec)
                stopLatch.countDown()
            }
            awaitLatchAndIdleMain(stopLatch)

            val recording = recordingRef.get()
            assertNotNull(recording)
            assertTrue("Expected non-empty encoded waveform", recording!!.waveform.isNotEmpty())
            assertTrue("Expected amplitude samples after resume", amplitudeCalls.get() > countAtPause)
            assertTrue(
                "All getMaxAmplitude calls must execute off main thread",
                amplitudeThreads.isNotEmpty() && amplitudeThreads.none { it == mainThread },
            )
            assertFalse("getMaxAmplitude must never run while paused", calledWhilePaused.get())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun voiceRecording_equalsAndHashCodeUseWaveformContent() {
        val file = File("/tmp/sample.m4a")
        val first = VoiceRecording(file, 3, byteArrayOf(0x1F, 0x2A))
        val same = VoiceRecording(file, 3, byteArrayOf(0x1F, 0x2A))
        val different = VoiceRecording(file, 3, byteArrayOf(0x1F, 0x2B))

        assertEquals(first, same)
        assertEquals(first.hashCode(), same.hashCode())
        assertNotEquals(first, different)
    }

    private fun awaitLatchAndIdleMain(latch: CountDownLatch) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (latch.count > 0 && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            latch.await(10, TimeUnit.MILLISECONDS)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Timed out waiting for VoiceRecorder callback", 0L, latch.count)
    }
}
