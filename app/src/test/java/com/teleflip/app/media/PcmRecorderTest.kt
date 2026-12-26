// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.media

import android.content.Context
import android.media.AudioRecord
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
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.lang.reflect.Modifier
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
class PcmRecorderTest {
    @Before
    fun setUp() {
        VoiceRecordingCachePruner.clearActiveForTesting()
    }

    @After
    fun tearDown() {
        VoiceRecordingCachePruner.clearActiveForTesting()
    }

    @Test
    fun recordingField_isMarkedVolatileForCrossThreadStopVisibility() {
        val field = PcmRecorder::class.java.getDeclaredField("recording")
        assertTrue(
            "PcmRecorder.recording must be @Volatile so writerThread observes stop immediately",
            Modifier.isVolatile(field.modifiers),
        )
    }

    @Test
    fun startAndStop_runAudioRecordAndWriterJoinOffMainThreadAndDeliverCallbacksOnMainLooper() {
        val tempDir = Files.createTempDirectory("pcm_worker_threads").toFile()
        try {
            val mainThread = Looper.getMainLooper().thread
            val dirThread = AtomicReference<Thread?>()
            val factoryThread = AtomicReference<Thread?>()
            val stopThread = AtomicReference<Thread?>()
            val onStartedThread = AtomicReference<Thread?>()
            val onStopThread = AtomicReference<Thread?>()
            val nowMs = AtomicLong(2_000L)
            val reads = AtomicInteger(0)
            val wroteDataLatch = CountDownLatch(1)

            val mockRecord = mock(AudioRecord::class.java)
            `when`(mockRecord.state).thenReturn(AudioRecord.STATE_INITIALIZED)
            doAnswer { invocation ->
                val buf = invocation.getArgument<ByteArray>(0)
                if (reads.incrementAndGet() == 1) {
                    buf[0] = 0x11
                    buf[1] = 0x22
                    wroteDataLatch.countDown()
                    2
                } else {
                    Thread.sleep(5)
                    0
                }
            }.`when`(mockRecord).read(any(ByteArray::class.java), anyInt(), anyInt())
            doAnswer {
                stopThread.set(Thread.currentThread())
                null
            }.`when`(mockRecord).stop()

            val recorder =
                PcmRecorder(mock(Context::class.java)).apply {
                    minBufferSizeProvider = { 4096 }
                    audioRecordFactory = {
                        factoryThread.set(Thread.currentThread())
                        mockRecord
                    }
                    outputDirProvider = {
                        dirThread.set(Thread.currentThread())
                        tempDir
                    }
                    clockMillis = { nowMs.get() }
                }

            val startLatch = CountDownLatch(1)
            val startedOk = AtomicBoolean(false)
            recorder.startRecording(
                onTick = {},
                onStarted = { ok ->
                    onStartedThread.set(Thread.currentThread())
                    startedOk.set(ok)
                    startLatch.countDown()
                },
            )
            awaitLatchAndIdleMain(startLatch)
            assertTrue(startedOk.get())
            assertTrue(recorder.isRecording())
            assertEquals(mainThread, onStartedThread.get())
            assertNotEquals(mainThread, dirThread.get())
            assertNotEquals(mainThread, factoryThread.get())
            assertTrue("Writer thread should write PCM samples", wroteDataLatch.await(5, TimeUnit.SECONDS))

            // Active file must be protected from pruning while recording
            val activeFile = recorder.currentFile!!
            activeFile.setLastModified(1L)
            val duringRecordPrune = VoiceRecordingCachePruner.pruneDirectory(tempDir, nowMs = nowMs.get() + VoiceRecordingCachePruner.MAX_AGE_MS + 10_000L)
            assertEquals(0, duringRecordPrune.deletedCount)
            assertTrue("Active PCM file must be spared while recording", activeFile.exists())

            nowMs.set(5_000L)
            val stopLatch = CountDownLatch(1)
            val recordingRef = AtomicReference<VoiceRecording?>()
            recorder.stopRecording { rec ->
                onStopThread.set(Thread.currentThread())
                recordingRef.set(rec)
                stopLatch.countDown()
            }
            awaitLatchAndIdleMain(stopLatch)

            val recording = recordingRef.get()
            assertNotNull("stopRecording should return recorded PCM clip", recording)
            assertEquals(3, recording!!.durationSeconds)
            assertTrue(recording.file.exists())
            assertTrue(recording.file.length() >= 2L)
            assertFalse(recorder.isRecording())
            assertEquals(mainThread, onStopThread.get())
            assertNotEquals(mainThread, stopThread.get())
            verify(mockRecord).stop()
            verify(mockRecord).release()
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun rapidStartThenCancelWhileSetupBlocked_releasesAudioRecordAndDeletesPartialFile() {
        val tempDir = Files.createTempDirectory("pcm_worker_cancel").toFile()
        try {
            val enteredFactory = CountDownLatch(1)
            val releaseFactory = CountDownLatch(1)
            val startedLatch = CountDownLatch(1)
            val cancelLatch = CountDownLatch(1)
            val startedResult = AtomicBoolean(true)

            val mockRecord = mock(AudioRecord::class.java)
            `when`(mockRecord.state).thenReturn(AudioRecord.STATE_INITIALIZED)

            val recorder =
                PcmRecorder(mock(Context::class.java)).apply {
                    minBufferSizeProvider = { 4096 }
                    outputDirProvider = { tempDir }
                    audioRecordFactory = {
                        enteredFactory.countDown()
                        releaseFactory.await(5, TimeUnit.SECONDS)
                        mockRecord
                    }
                }

            recorder.startRecording(
                onTick = {},
                onStarted = { ok ->
                    startedResult.set(ok)
                    startedLatch.countDown()
                },
            )
            assertTrue("Worker should enter audioRecordFactory", enteredFactory.await(5, TimeUnit.SECONDS))
            assertTrue("PcmRecorder should report isStarting while setup is in flight", recorder.isStarting())

            recorder.cancelRecording { cancelLatch.countDown() }
            assertFalse("isStarting should clear immediately on cancel", recorder.isStarting())
            releaseFactory.countDown()

            awaitLatchAndIdleMain(startedLatch)
            awaitLatchAndIdleMain(cancelLatch)

            assertFalse("Cancelled start must report started=false", startedResult.get())
            assertFalse(recorder.isRecording())
            assertNull(recorder.recorder)
            assertNull(recorder.currentFile)
            verify(mockRecord, never()).startRecording()
            verify(mockRecord).release()
            assertEquals("No partial PCM files should remain", 0, tempDir.listFiles()?.size ?: 0)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun awaitLatchAndIdleMain(latch: CountDownLatch) {
        val deadline = System.currentTimeMillis() + 5_000L
        while (latch.count > 0 && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            latch.await(10, TimeUnit.MILLISECONDS)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("Timed out waiting for PcmRecorder callback", 0L, latch.count)
    }
}
