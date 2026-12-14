package com.teleflip.app.media

import android.speech.SpeechRecognizer
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleSttTest {
    @Test
    fun errorMessagesArePlainLanguage() {
        assertTrue(GoogleStt.errorMessage(SpeechRecognizer.ERROR_NO_MATCH).contains("Nothing heard"))
        assertTrue(GoogleStt.errorMessage(SpeechRecognizer.ERROR_SPEECH_TIMEOUT).contains("Nothing heard"))
        assertTrue(
            GoogleStt.errorMessage(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
                .contains("Microphone permission"),
        )
        assertTrue(GoogleStt.errorMessage(SpeechRecognizer.ERROR_NETWORK).contains("network"))
        assertTrue(GoogleStt.errorMessage(SpeechRecognizer.ERROR_RECOGNIZER_BUSY).contains("busy"))
        // Unknown / newer codes still explain the fallback, never crash.
        assertTrue(GoogleStt.errorMessage(999).contains("still work"))
    }
}
