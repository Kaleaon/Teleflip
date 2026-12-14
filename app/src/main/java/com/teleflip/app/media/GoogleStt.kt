package com.teleflip.app.media

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import java.util.Locale

/**
 * The phone's built-in speech recognizer (Joe, Dec 14, 2026: wire the
 * phone's built-in Google TTS/STT into TeleFlip).
 *
 * This is the platform `android.speech.SpeechRecognizer` — on most
 * handsets that is Google's speech service, with no Play Services
 * dependency added by TeleFlip and nothing bundled. It needs no
 * downloaded model and no configured server, which makes it the
 * dictation engine that works out of the box; the MCP speech server
 * still wins when configured (Joe's own server, better accuracy) and
 * on-device Vosk remains the fully-offline fallback.
 *
 * Honest limitation: bare Android Go handsets (Joe's Schok SC3218
 * included) may ship without a recognition service at all, or with
 * one that has no voice data. [isAvailable] is the gate — when it
 * says no, dictation falls through to Vosk/MCP exactly as before,
 * and every recognizer error surfaces as a plain-language message,
 * never a crash or a hang. Recognition may use the network when the
 * service chooses to; that is the platform service's behaviour, the
 * same as dictating in any other app on the phone.
 *
 * Main thread only: SpeechRecognizer must be created and driven from
 * the main thread, and its callbacks arrive there.
 */
class GoogleStt(
    private val context: Context,
) {
    private var recognizer: SpeechRecognizer? = null
    private var finished = true
    private var onResult: ((String) -> Unit)? = null
    private var onError: ((String) -> Unit)? = null
    private var onPartial: ((String) -> Unit)? = null

    private val listener =
        object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) = Unit

            override fun onBeginningOfSpeech() = Unit

            override fun onRmsChanged(rmsdB: Float) = Unit

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() = Unit

            override fun onError(error: Int) {
                finish(error = errorMessage(error))
            }

            override fun onResults(results: Bundle?) {
                val text =
                    results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                finish(result = text)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val text =
                    partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                if (text.isNotBlank()) onPartial?.invoke(text)
            }

            override fun onEvent(
                eventType: Int,
                params: Bundle?,
            ) = Unit
        }

    /** True while a recognition session is live. */
    fun isListening(): Boolean = !finished

    /**
     * Start listening. Exactly one of [onResult] / [onError] fires,
     * on the main thread; [onPartial] may fire any number of times
     * first. Returns false when the recognizer could not even start
     * (no service, busy, permission) — the caller then falls back
     * instead of leaving the user on a dead recording screen.
     */
    fun start(
        onPartial: (String) -> Unit,
        onResult: (String) -> Unit,
        onError: (String) -> Unit,
    ): Boolean {
        if (!finished) return false
        this.onPartial = onPartial
        this.onResult = onResult
        this.onError = onError
        return try {
            val speech = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { recognizer = it }
            speech.setRecognitionListener(listener)
            finished = false
            speech.startListening(recognitionIntent())
            true
        } catch (t: Throwable) {
            // Missing service / SecurityException / OEM quirk: all mean
            // "built-in dictation cannot run here", never a crash.
            Log.e(TAG, "SpeechRecognizer start failed: ${t.message}")
            finished = true
            clearCallbacks()
            false
        }
    }

    /** Stop listening and deliver whatever was heard so far. */
    fun stop() {
        if (finished) return
        try {
            recognizer?.stopListening()
        } catch (t: Throwable) {
            Log.e(TAG, "SpeechRecognizer stop failed: ${t.message}")
            finish(error = "Built-in dictation stopped unexpectedly")
        }
    }

    /** Abandon the session silently; no callback fires. */
    fun cancel() {
        finished = true
        clearCallbacks()
        try {
            recognizer?.cancel()
        } catch (t: Throwable) {
            Log.e(TAG, "SpeechRecognizer cancel failed: ${t.message}")
        }
    }

    /** Release the recognizer. Safe to call repeatedly. */
    fun shutdown() {
        cancel()
        try {
            recognizer?.destroy()
        } catch (t: Throwable) {
            Log.e(TAG, "SpeechRecognizer destroy failed: ${t.message}")
        }
        recognizer = null
    }

    private fun finish(
        result: String? = null,
        error: String? = null,
    ) {
        if (finished) return
        finished = true
        val resultCallback = onResult
        val errorCallback = onError
        clearCallbacks()
        if (error != null) {
            errorCallback?.invoke(error)
        } else {
            resultCallback?.invoke(result.orEmpty())
        }
    }

    private fun clearCallbacks() {
        onPartial = null
        onResult = null
        onError = null
    }

    private fun recognitionIntent(): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }

    companion object {
        private const val TAG = "GoogleStt"

        /**
         * True when the phone has a recognition service at all.
         * False on bare Go builds without Google speech services —
         * the caller then uses Vosk/MCP, exactly as before.
         */
        fun isAvailable(context: Context): Boolean =
            try {
                SpeechRecognizer.isRecognitionAvailable(context)
            } catch (t: Throwable) {
                Log.e(TAG, "SpeechRecognizer availability check failed: ${t.message}")
                false
            }

        /** Plain-language line for a recognizer error code. */
        fun errorMessage(error: Int): String =
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                -> "Nothing heard — try again"
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                    "Microphone permission is needed for dictation"
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                -> "Built-in dictation needs a network connection right now"
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                    "Built-in dictation is busy — try again in a moment"
                SpeechRecognizer.ERROR_AUDIO ->
                    "The microphone could not be opened for dictation"
                // Language-not-supported/unavailable codes (12/13) are
                // API 31 constants; the generic line covers them on the
                // API 27 handset this ships to.
                else -> "Built-in dictation failed — the speech server and on-device model still work"
            }
    }
}
