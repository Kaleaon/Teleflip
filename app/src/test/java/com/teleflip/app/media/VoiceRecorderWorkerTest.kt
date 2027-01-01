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

    @Test
    fun boundedCollector_preservesShortClipsFoldsLongStreamsAndFlushesPartialBucket() {
        val collector = BoundedAmplitudeCollector()
        assertEquals(2 * VoiceWaveformEncoder.MAX_BARS, collector.capacity)

        // Short clip (<= 100 samples): exact sample count and parity with List<Int>
        val shortSamples = listOf(100, 500, 2_000, 1_000, 0)
        shortSamples.forEach { collector.add(it) }
        assertEquals(5, collector.count)
        assertEquals(1, collector.stride)
        val shortEncoded = collector.encodeAndReset()
        assertEquals(VoiceWaveformEncoder.encode(shortSamples).toList(), shortEncoded.toList())
        assertEquals(0, collector.count)
        assertEquals(1, collector.stride)

        // Long stream: 2,505 samples should stay bounded at 200 elements, fold in place, and flush partial bucket
        val totalSamples = 2_505
        for (i in 0 until totalSamples) {
            val amplitude = if (i in 500..600) 30_000 else 1_000
            collector.add(amplitude)
        }
        assertEquals(200, collector.buffer.size)
        assertTrue("Buffer count must stay below capacity", collector.count in 100 until 200)
        assertEquals(16, collector.stride)
        assertTrue("Expected partial bucket before flush", collector.pendingTicks > 0)
        assertEquals(16, collector.pollStride(baseIntervalMs = 100L, maxIntervalMs = 2_000L))
        assertEquals(8, collector.pollStride(baseIntervalMs = 100L, maxIntervalMs = 1_000L))

        val longEncoded = collector.encodeAndReset()
        assertEquals(63, longEncoded.size)
        assertTrue("Encoded long waveform should contain non-zero peaks", longEncoded.any { it != 0.toByte() })
        assertEquals(0, collector.count)
        assertEquals(1, collector.stride)
        assertEquals(0, collector.pendingTicks)
    }

    @Test
    fun longRecording_scalesPollingIntervalAndCapsWakeups() {
        val tempDir = Files.createTempDirectory("voice_worker_adaptive_poll").toFile()
        val directExecutor = directExecutorService()
        try {
            val pollCount = AtomicInteger(0)
            val mockMediaRecorder =
                mock(MediaRecorder::class.java).apply {
                    doAnswer { invocation ->
                        File(invocation.getArgument<String>(0)).writeBytes(ByteArray(512) { 3 })
                        null
                    }.`when`(this).setOutputFile(anyString())
                    doAnswer {
                        val call = pollCount.incrementAndGet()
                        if (call % 5 == 0) 28_000 else 4_000
                    }.`when`(this).maxAmplitude
                }

            val recorder =
                VoiceRecorder(mock(Context::class.java)).apply {
                    workerExecutor = directExecutor
                    mediaRecorderFactory = { mockMediaRecorder }
                    outputDirProvider = { tempDir }
                    amplitudePollIntervalMs = 100L
                    maxAmplitudePollIntervalMs = 2_000L
                }

            val (startedOk, _) = awaitBooleanCallback { cb -> recorder.startRecording(onTick = {}, onStarted = cb) }
            assertTrue(startedOk)

            // Simulate 10 minutes (600 seconds) of continuous recording:
            // Unadapted 10 Hz polling would fire 6,000 times; adapted polling capped at 1,600 ms fires < 1,000 times.
            shadowOf(Looper.getMainLooper()).idleFor(600, TimeUnit.SECONDS)

            val pollsDuringRecording = pollCount.get()
            assertTrue(
                "Expected adapted polling to drastically reduce wakeups (got $pollsDuringRecording)",
                pollsDuringRecording in 500..1_000,
            )
            assertEquals(200, recorder.amplitudeCollector.buffer.size)
            assertTrue("Expected stride to exceed poll cap on 10-minute recording", recorder.amplitudeCollector.stride >= 32)
            assertEquals(
                16,
                recorder.amplitudeCollector.pollStride(recorder.amplitudePollIntervalMs, recorder.maxAmplitudePollIntervalMs),
            )

            val recordingRef = AtomicReference<VoiceRecording?>()
            recorder.stopRecording { rec -> recordingRef.set(rec) }
            shadowOf(Looper.getMainLooper()).idle()

            val recording = recordingRef.get()
            assertNotNull(recording)
            assertEquals(63, recording!!.waveform.size)
            assertTrue(recording.waveform.any { it != 0.toByte() })
            assertEquals(0, recorder.amplitudeCollector.count)
            assertEquals(1, recorder.amplitudeCollector.stride)
        } finally {
            directExecutor.shutdownNow()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun pauseAndResumeAtAdaptedStride_excludesPausedPeriodsAndPreservesAdaptedPolling() {
        val tempDir = Files.createTempDirectory("voice_worker_adapted_pause").toFile()
        val directExecutor = directExecutorService()
        try {
            val pollCount = AtomicInteger(0)
            val pausedFlag = AtomicBoolean(false)
            val calledWhilePaused = AtomicBoolean(false)
            val mockMediaRecorder =
                mock(MediaRecorder::class.java).apply {
                    doAnswer { invocation ->
                        File(invocation.getArgument<String>(0)).writeBytes(ByteArray(256) { 4 })
                        null
                    }.`when`(this).setOutputFile(anyString())
                    doAnswer {
                        if (pausedFlag.get()) {
                            calledWhilePaused.set(true)
                        }
                        pollCount.incrementAndGet()
                        16_000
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
                    workerExecutor = directExecutor
                    mediaRecorderFactory = { mockMediaRecorder }
                    outputDirProvider = { tempDir }
                    amplitudePollIntervalMs = 100L
                    maxAmplitudePollIntervalMs = 1_000L
                }

            val (startedOk, _) = awaitBooleanCallback { cb -> recorder.startRecording(onTick = {}, onStarted = cb) }
            assertTrue(startedOk)

            // Run 45 seconds so stride scales to 4 (400 ms poll interval)
            shadowOf(Looper.getMainLooper()).idleFor(45, TimeUnit.SECONDS)
            val strideBeforePause = recorder.amplitudeCollector.stride
            assertTrue("Expected stride >= 4 before pause, got $strideBeforePause", strideBeforePause >= 4)

            val (pausedOk, _) = awaitBooleanCallback { cb -> recorder.pauseRecording(cb) }
            assertTrue(pausedOk)
            val pollsAtPause = pollCount.get()

            // Idle for 10 seconds while paused: zero polls allowed
            shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.SECONDS)
            assertEquals("No amplitude polls while paused", pollsAtPause, pollCount.get())
            assertFalse(calledWhilePaused.get())

            // Resume and idle for 2 seconds: should poll at adapted interval (400 ms => ~5 polls, not 20)
            val (resumedOk, _) = awaitBooleanCallback { cb -> recorder.resumeRecording(cb) }
            assertTrue(resumedOk)
            shadowOf(Looper.getMainLooper()).idleFor(2, TimeUnit.SECONDS)
            val pollsAfterResume = pollCount.get() - pollsAtPause
            assertTrue("Expected adapted poll count (~5) after resume, got $pollsAfterResume", pollsAfterResume in 3..7)

            // Pause again and stop while paused: must not call maxAmplitude while paused and must encode waveform
            val (pausedAgainOk, _) = awaitBooleanCallback { cb -> recorder.pauseRecording(cb) }
            assertTrue(pausedAgainOk)
            val pollsBeforeStop = pollCount.get()

            val recordingRef = AtomicReference<VoiceRecording?>()
            recorder.stopRecording { rec -> recordingRef.set(rec) }
            shadowOf(Looper.getMainLooper()).idle()

            assertEquals("Stop while paused must not call maxAmplitude", pollsBeforeStop, pollCount.get())
            assertFalse(calledWhilePaused.get())
            assertNotNull(recordingRef.get())
            assertEquals(63, recordingRef.get()!!.waveform.size)
            assertEquals(0, recorder.amplitudeCollector.count)
            assertEquals(1, recorder.amplitudeCollector.stride)
        } finally {
            directExecutor.shutdownNow()
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun collectorResetsOnCancelAndRuntimeError_andIgnoresFailedMaxAmplitudeReads() {
        val tempDir = Files.createTempDirectory("voice_worker_reset_errors").toFile()
        val directExecutor = directExecutorService()
        try {
            val pollCalls = AtomicInteger(0)
            val errorListenerRef = AtomicReference<MediaRecorder.OnErrorListener?>()
            val mockMediaRecorder =
                mock(MediaRecorder::class.java).apply {
                    doAnswer { invocation ->
                        File(invocation.getArgument<String>(0)).writeBytes(ByteArray(256) { 5 })
                        null
                    }.`when`(this).setOutputFile(anyString())
                    doAnswer { invocation ->
                        errorListenerRef.set(invocation.getArgument(0))
                        null
                    }.`when`(this).setOnErrorListener(org.mockito.ArgumentMatchers.any())
                    doAnswer {
                        val call = pollCalls.incrementAndGet()
                        if (call % 2 == 0) {
                            throw IllegalStateException("transient maxAmplitude failure")
                        }
                        12_000
                    }.`when`(this).maxAmplitude
                }

            val recorder =
                VoiceRecorder(mock(Context::class.java)).apply {
                    workerExecutor = directExecutor
                    mediaRecorderFactory = { mockMediaRecorder }
                    outputDirProvider = { tempDir }
                }

            // 1. Transient maxAmplitude failures must not fail the recording; cancel resets collector
            val errorReceived = AtomicBoolean(false)
            val (startedOk, _) =
                awaitBooleanCallback { cb ->
                    recorder.startRecording(onTick = {}, onError = { _, _ -> errorReceived.set(true) }, onStarted = cb)
                }
            assertTrue(startedOk)
            shadowOf(Looper.getMainLooper()).idleFor(25, TimeUnit.SECONDS)
            assertFalse("Transient maxAmplitude exceptions must be ignored", errorReceived.get())
            assertTrue("Expected collector to have folded samples", recorder.amplitudeCollector.count > 0)

            recorder.cancelRecording()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(0, recorder.amplitudeCollector.count)
            assertEquals(1, recorder.amplitudeCollector.stride)
            assertEquals(0, recorder.amplitudeCollector.pendingTicks)

            // 2. Runtime error callback must also reset collector state
            val (restartedOk, _) =
                awaitBooleanCallback { cb ->
                    recorder.startRecording(onTick = {}, onError = { _, _ -> errorReceived.set(true) }, onStarted = cb)
                }
            assertTrue(restartedOk)
            shadowOf(Looper.getMainLooper()).idleFor(25, TimeUnit.SECONDS)
            assertTrue(recorder.amplitudeCollector.count > 0)

            errorListenerRef.get()!!.onError(mockMediaRecorder, MediaRecorder.MEDIA_ERROR_SERVER_DIED, 0)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(errorReceived.get())
            assertEquals(0, recorder.amplitudeCollector.count)
            assertEquals(1, recorder.amplitudeCollector.stride)
            assertEquals(0, recorder.amplitudeCollector.pendingTicks)
        } finally {
            directExecutor.shutdownNow()
            tempDir.deleteRecursively()
        }
    }

    private fun directExecutorService(): java.util.concurrent.ExecutorService =
        object : java.util.concurrent.AbstractExecutorService() {
            @Volatile private var shutdown = false

            override fun shutdown() {
                shutdown = true
            }

            override fun shutdownNow(): MutableList<Runnable> {
                shutdown = true
                return mutableListOf()
            }

            override fun isShutdown(): Boolean = shutdown

            override fun isTerminated(): Boolean = shutdown

            override fun awaitTermination(
                timeout: Long,
                unit: TimeUnit,
            ): Boolean = true

            override fun execute(command: Runnable) {
                if (!shutdown) {
                    command.run()
                }
            }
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
