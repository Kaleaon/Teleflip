package com.teleflip.app.media

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale

/**
 * On-device TTS fallback for read-aloud (Phase 5b).
 *
 * Thin wrapper over `android.speech.tts.TextToSpeech`. The engine is
 * constructed lazily — availability is asynchronous (there is no static
 * pre-check; `getEngines()` is an instance method), and binding the
 * engine service can stall app start on bare AOSP builds, so nothing is
 * built in `onCreate`. Readiness = `onInit` SUCCESS and an English voice
 * available. All callbacks run on the main thread.
 *
 * One in-flight utterance, mirroring the server path: a second [speak]
 * while one is pending replaces it, and [stop] cancels it silently.
 * A failed probe releases the engine, so the next [ensureReady] retries
 * construction once — a missing engine never spins.
 */
class DeviceTts(
    private val context: Context,
) {
    private var engine: TextToSpeech? = null
    private var ready: Boolean? = null
    private var initInFlight = false
    private var pendingReady = mutableListOf<(Boolean) -> Unit>()
    private var pendingSpeak: PendingSpeak? = null
    private var currentSpeak: PendingSpeak? = null
    private var timeoutRunnable: Runnable? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private val utteranceListener =
        object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                // Nothing to do when an utterance starts.
            }

            override fun onDone(utteranceId: String?) {
                if (utteranceId == UTTERANCE_ID) mainHandler.post { finishSpeak(done = true) }
            }

            override fun onError(utteranceId: String?) {
                if (utteranceId == UTTERANCE_ID) mainHandler.post { finishSpeak(done = false) }
            }

            override fun onError(
                utteranceId: String?,
                errorCode: Int,
            ) {
                if (utteranceId == UTTERANCE_ID) mainHandler.post { finishSpeak(done = false) }
            }

            override fun onStop(
                utteranceId: String?,
                interrupted: Boolean,
            ) {
                if (utteranceId == UTTERANCE_ID) mainHandler.post { finishSpeak(done = false) }
            }
        }

    /** Async readiness probe. Callback runs on the main thread. */
    fun ensureReady(onReady: (Boolean) -> Unit) {
        if (ready == true) {
            onReady(true)
            return
        }
        pendingReady.add(onReady)
        if (!initInFlight) {
            initInFlight = true
            buildEngine()
        }
    }

    /** Speak [text] (already selected + length-checked by the caller). */
    fun speak(
        text: String,
        onDone: () -> Unit,
        onError: () -> Unit,
    ) {
        pendingSpeak = PendingSpeak(text, onDone, onError)
        if (ready == true) {
            val pending = pendingSpeak
            pendingSpeak = null
            if (pending != null) speakNow(pending)
        } else {
            ensureReady { }
        }
    }

    /** Stop any in-progress utterance. Safe no-op when never initialised. */
    fun stop() {
        pendingSpeak = null
        currentSpeak = null
        try {
            engine?.stop()
        } catch (e: Exception) {
            Log.e(TAG, "TextToSpeech stop failed: ${e.message}")
        }
    }

    /** Release the engine. Call from `onDestroy` / `dismiss`. */
    fun shutdown() {
        stop()
        cancelTimeout()
        releaseEngine()
        ready = null
        pendingReady.clear()
    }

    private fun buildEngine() {
        try {
            engine = TextToSpeech(context) { status -> mainHandler.post { onEngineInit(status) } }
            val timeout = Runnable { onInitTimeout() }
            timeoutRunnable = timeout
            mainHandler.postDelayed(timeout, INIT_TIMEOUT_MS)
        } catch (e: Exception) {
            Log.e(TAG, "TextToSpeech construction failed: ${e.message}")
            finishInit(false)
        }
    }

    private fun onEngineInit(status: Int) {
        if (!initInFlight) return
        cancelTimeout()
        if (status != TextToSpeech.SUCCESS) {
            finishInit(false)
            return
        }
        val tts = engine
        if (tts == null) {
            finishInit(false)
            return
        }
        val available =
            try {
                tts.setLanguage(Locale.ENGLISH)
                when (tts.isLanguageAvailable(Locale.ENGLISH)) {
                    TextToSpeech.LANG_AVAILABLE,
                    TextToSpeech.LANG_COUNTRY_AVAILABLE,
                    TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE,
                    -> true

                    else -> false
                }
            } catch (e: Exception) {
                Log.e(TAG, "TextToSpeech language check failed: ${e.message}")
                false
            }
        if (available) {
            tts.setOnUtteranceProgressListener(utteranceListener)
        }
        finishInit(available)
    }

    private fun onInitTimeout() {
        timeoutRunnable = null
        Log.e(TAG, "TextToSpeech init timed out")
        releaseEngine()
        finishInit(false)
    }

    private fun finishInit(available: Boolean) {
        initInFlight = false
        ready = available
        if (!available) releaseEngine()
        val callbacks = pendingReady.toList()
        pendingReady.clear()
        callbacks.forEach { it(available) }
        val pending = pendingSpeak
        pendingSpeak = null
        if (pending != null) {
            if (available) speakNow(pending) else pending.onError()
        }
    }

    private fun speakNow(pending: PendingSpeak) {
        val tts = engine
        if (tts == null) {
            pending.onError()
            return
        }
        currentSpeak = pending
        try {
            tts.speak(pending.text, TextToSpeech.QUEUE_FLUSH, null, UTTERANCE_ID)
        } catch (e: Exception) {
            Log.e(TAG, "TextToSpeech speak failed: ${e.message}")
            currentSpeak = null
            pending.onError()
        }
    }

    private fun finishSpeak(done: Boolean) {
        val pending = currentSpeak ?: return
        currentSpeak = null
        if (done) pending.onDone() else pending.onError()
    }

    private fun cancelTimeout() {
        val timeout = timeoutRunnable
        timeoutRunnable = null
        if (timeout != null) mainHandler.removeCallbacks(timeout)
    }

    private fun releaseEngine() {
        val tts = engine
        engine = null
        if (tts != null) {
            try {
                tts.shutdown()
            } catch (e: Exception) {
                Log.e(TAG, "TextToSpeech shutdown failed: ${e.message}")
            }
        }
    }

    private data class PendingSpeak(
        val text: String,
        val onDone: () -> Unit,
        val onError: () -> Unit,
    )
}

private const val TAG = "DeviceTts"
private const val UTTERANCE_ID = "teleflip-read-aloud"
private const val INIT_TIMEOUT_MS = 3000L
