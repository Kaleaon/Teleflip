package com.teleflip.app.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class DeviceSttTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeRecognizer(
        private val id: Int,
        private val transcript: String,
        private val events: MutableList<String>,
        private val onAccept: (() -> Unit)? = null,
    ) : SttRecognizer {
        var closed: Boolean = false
            private set

        override fun acceptWaveForm(
            data: ByteArray,
            length: Int,
        ): Boolean {
            onAccept?.invoke()
            return false
        }

        override fun result(): String = """{"text": ""}"""

        override fun finalResult(): String = """{"text": "$transcript"}"""

        override fun close() {
            closed = true
            events += "recognizer-$id-close"
        }
    }

    private class FakeModel(
        private val id: Int,
        private val transcript: String = "hello world",
        private val events: MutableList<String> = Collections.synchronizedList(mutableListOf()),
        private val onAccept: (() -> Unit)? = null,
    ) : SttModel {
        val recognizerCount = AtomicInteger(0)

        @Volatile
        var closed: Boolean = false
            private set

        override fun createRecognizer(sampleRate: Float): SttRecognizer {
            val recId = recognizerCount.incrementAndGet()
            events += "recognizer-$recId-create"
            return FakeRecognizer(recId, transcript, events, onAccept)
        }

        override fun close() {
            closed = true
            events += "model-$id-close"
        }
    }

    private fun createPcmFile(name: String = "clip.pcm"): File {
        val file = tempFolder.newFile(name)
        file.writeBytes(ByteArray(320) { 1 })
        return file
    }

    @Test
    fun lazyLoad_doesNotLoadModelUntilFirstTranscription() {
        val loadCount = AtomicInteger(0)
        val model = FakeModel(id = 1)
        val stt =
            DeviceStt(tempFolder.root) {
                loadCount.incrementAndGet()
                model
            }

        assertEquals(0, loadCount.get())

        val result = stt.transcribePcmFile(createPcmFile())
        assertEquals("hello world", result)
        assertEquals(1, loadCount.get())
        assertFalse(model.closed)
    }

    @Test
    fun reuseModel_acrossBackToBackTranscriptions() {
        val loadCount = AtomicInteger(0)
        val model = FakeModel(id = 1)
        val stt =
            DeviceStt(tempFolder.root) {
                loadCount.incrementAndGet()
                model
            }
        val pcm = createPcmFile()

        assertEquals("hello world", stt.transcribePcmFile(pcm))
        assertEquals("hello world", stt.transcribePcmFile(pcm))
        assertEquals(1, loadCount.get())
        assertEquals(2, model.recognizerCount.get())
        assertFalse(model.closed)
    }

    @Test
    fun shutdownWhenIdle_closesModelImmediatelyAndIsIdempotent() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val model = FakeModel(id = 1, events = events)
        val stt = DeviceStt(tempFolder.root) { model }

        assertEquals("hello world", stt.transcribePcmFile(createPcmFile()))
        assertFalse(model.closed)

        stt.shutdown()
        assertTrue(model.closed)
        assertEquals(1, events.count { it == "model-1-close" })

        stt.shutdown()
        assertEquals(1, events.count { it == "model-1-close" })
    }

    @Test
    fun shutdownDuringActiveTranscription_defersModelCloseUntilAfterRecognizerClose() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val transcriptionStarted = CountDownLatch(1)
        val allowFinish = CountDownLatch(1)
        val model =
            FakeModel(
                id = 1,
                transcript = "deferred close",
                events = events,
                onAccept = {
                    transcriptionStarted.countDown()
                    assertTrue(allowFinish.await(5, TimeUnit.SECONDS))
                },
            )
        val stt = DeviceStt(tempFolder.root) { model }
        val pcm = createPcmFile()
        val executor = Executors.newSingleThreadExecutor()
        try {
            val future = executor.submit<String?> { stt.transcribePcmFile(pcm) }
            assertTrue(transcriptionStarted.await(5, TimeUnit.SECONDS))

            stt.shutdown()
            assertFalse("Model must not close while recognizer is still active", model.closed)

            allowFinish.countDown()
            assertEquals("deferred close", future.get(5, TimeUnit.SECONDS))
            assertTrue("Model should close after active transcription completes", model.closed)

            val recCloseIdx = events.indexOf("recognizer-1-close")
            val modelCloseIdx = events.indexOf("model-1-close")
            assertTrue("Recognizer must close before model", recCloseIdx >= 0 && modelCloseIdx > recCloseIdx)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun shutdownDuringModelLoad_doesNotBlockAndReleasesModelAfterTranscription() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val loadStarted = CountDownLatch(1)
        val allowLoadFinish = CountDownLatch(1)
        val model = FakeModel(id = 1, transcript = "loaded then released", events = events)
        val stt =
            DeviceStt(tempFolder.root) {
                loadStarted.countDown()
                assertTrue(allowLoadFinish.await(5, TimeUnit.SECONDS))
                model
            }
        val pcm = createPcmFile()
        val executor = Executors.newSingleThreadExecutor()
        try {
            val future = executor.submit<String?> { stt.transcribePcmFile(pcm) }
            assertTrue(loadStarted.await(5, TimeUnit.SECONDS))

            // Must return immediately without waiting for modelLoader to finish.
            stt.shutdown()
            assertFalse(model.closed)

            allowLoadFinish.countDown()
            assertEquals("loaded then released", future.get(5, TimeUnit.SECONDS))
            assertTrue("Model loaded during shutdown must be released after transcription", model.closed)

            val recCloseIdx = events.indexOf("recognizer-1-close")
            val modelCloseIdx = events.indexOf("model-1-close")
            assertTrue("Recognizer must close before model", recCloseIdx >= 0 && modelCloseIdx > recCloseIdx)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun concurrentTranscriptions_defersModelCloseUntilLastFinishes() {
        val events = Collections.synchronizedList(mutableListOf<String>())
        val bothStarted = CountDownLatch(2)
        val firstCanFinish = CountDownLatch(1)
        val secondCanFinish = CountDownLatch(1)
        val oneFinished = CountDownLatch(1)
        val concurrentPhase = AtomicBoolean(false)
        val callIndex = AtomicInteger(0)
        val model =
            FakeModel(
                id = 1,
                transcript = "ok",
                events = events,
                onAccept = {
                    if (concurrentPhase.get()) {
                        val idx = callIndex.incrementAndGet()
                        bothStarted.countDown()
                        if (idx == 1) {
                            assertTrue(firstCanFinish.await(5, TimeUnit.SECONDS))
                        } else {
                            assertTrue(secondCanFinish.await(5, TimeUnit.SECONDS))
                        }
                    }
                },
            )
        val stt = DeviceStt(tempFolder.root) { model }
        val pcm1 = createPcmFile("clip1.pcm")
        val pcm2 = createPcmFile("clip2.pcm")
        // Load the model before the concurrent phase: two racing
        // first transcriptions can both run the loader, and the
        // duplicate-load path would close this same fake instance.
        assertEquals("ok", stt.transcribePcmFile(pcm1))
        concurrentPhase.set(true)
        val executor = Executors.newFixedThreadPool(2)
        try {
            // Whichever thread reaches onAccept first takes
            // firstCanFinish, so neither future is tied to a
            // specific latch: releasing the first latch lets
            // exactly one transcription finish, whichever it is.
            val f1 =
                executor.submit<String?> {
                    try {
                        stt.transcribePcmFile(pcm1)
                    } finally {
                        oneFinished.countDown()
                    }
                }
            val f2 =
                executor.submit<String?> {
                    try {
                        stt.transcribePcmFile(pcm2)
                    } finally {
                        oneFinished.countDown()
                    }
                }
            assertTrue(bothStarted.await(5, TimeUnit.SECONDS))

            stt.shutdown()
            assertFalse(model.closed)

            firstCanFinish.countDown()
            assertTrue(oneFinished.await(5, TimeUnit.SECONDS))
            assertFalse("Model must stay open while second transcription is still running", model.closed)

            secondCanFinish.countDown()
            assertEquals("ok", f1.get(5, TimeUnit.SECONDS))
            assertEquals("ok", f2.get(5, TimeUnit.SECONDS))
            assertTrue("Model should close after last transcription finishes", model.closed)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun reloadAfterShutdown_loadsFreshModelCleanly() {
        val loadCount = AtomicInteger(0)
        val models = mutableListOf<FakeModel>()
        val stt =
            DeviceStt(tempFolder.root) {
                val id = loadCount.incrementAndGet()
                FakeModel(id = id, transcript = "pass-$id").also { models += it }
            }
        val pcm = createPcmFile()

        assertEquals("pass-1", stt.transcribePcmFile(pcm))
        assertEquals(1, loadCount.get())

        stt.shutdown()
        assertTrue(models[0].closed)

        assertEquals("pass-2", stt.transcribePcmFile(pcm))
        assertEquals(2, loadCount.get())
        assertFalse(models[1].closed)

        stt.shutdown()
        assertTrue(models[1].closed)
    }

    @Test
    fun modelLoadFailure_returnsNullAndAllowsLaterRetry() {
        val attempts = AtomicInteger(0)
        val stt =
            DeviceStt(tempFolder.root) {
                if (attempts.incrementAndGet() == 1) {
                    throw OutOfMemoryError("simulated OOM")
                }
                FakeModel(id = 2, transcript = "recovered")
            }
        val pcm = createPcmFile()

        assertNull(stt.transcribePcmFile(pcm))
        assertEquals("recovered", stt.transcribePcmFile(pcm))
        assertEquals(2, attempts.get())
    }
}
