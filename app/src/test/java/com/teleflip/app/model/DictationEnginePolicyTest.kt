package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DictationEnginePolicyTest {
    @Test
    fun configuredServerWinsEvenWithModelReady() {
        assertEquals(
            DictationEnginePolicy.Engine.MCP_SERVER,
            DictationEnginePolicy.decide(mcpConfigured = true, onDeviceModelReady = true, recognizerAvailable = true),
        )
        assertNull(
            DictationEnginePolicy.unavailableMessage(
                mcpConfigured = true,
                onDeviceModelReady = false,
                recognizerAvailable = false,
            ),
        )
    }

    @Test
    fun onDeviceIsTheNoServerFallback() {
        assertEquals(
            DictationEnginePolicy.Engine.ON_DEVICE,
            DictationEnginePolicy.decide(mcpConfigured = false, onDeviceModelReady = true, recognizerAvailable = true),
        )
        assertNull(
            DictationEnginePolicy.unavailableMessage(
                mcpConfigured = false,
                onDeviceModelReady = true,
                recognizerAvailable = true,
            ),
        )
    }

    @Test
    fun neitherReadyMeansNoneWithAnExplanation() {
        assertEquals(
            DictationEnginePolicy.Engine.NONE,
            DictationEnginePolicy.decide(mcpConfigured = false, onDeviceModelReady = false, recognizerAvailable = true),
        )
        val message =
            DictationEnginePolicy.unavailableMessage(
                mcpConfigured = false,
                onDeviceModelReady = false,
                recognizerAvailable = true,
            )
        assertTrue(message!!.contains("on-device voice model"))
    }

    @Test
    fun downloadedModelAloneDoesNotEnableDictationBeforeRecognizer() {
        // The recognizer has not landed yet: routing to ON_DEVICE now
        // would record a clip nothing can transcribe.
        assertFalse(DictationEnginePolicy.RECOGNIZER_AVAILABLE)
        assertEquals(
            DictationEnginePolicy.Engine.NONE,
            DictationEnginePolicy.decide(mcpConfigured = false, onDeviceModelReady = true),
        )
        assertEquals(
            "On-device dictation is not ready yet",
            DictationEnginePolicy.unavailableMessage(mcpConfigured = false, onDeviceModelReady = true),
        )
    }

    @Test
    fun modelReadyNeedsEveryMarker() {
        assertTrue(DictationEnginePolicy.modelReady(DictationEnginePolicy.MODEL_MARKERS.toSet()))
        assertFalse(DictationEnginePolicy.modelReady(emptySet()))
        for (missing in DictationEnginePolicy.MODEL_MARKERS) {
            assertFalse(
                "missing $missing must not read as ready",
                DictationEnginePolicy.modelReady((DictationEnginePolicy.MODEL_MARKERS - missing).toSet()),
            )
        }
        // Extra files from a complete unzip do not hurt.
        assertTrue(
            DictationEnginePolicy.modelReady(
                (DictationEnginePolicy.MODEL_MARKERS + "ivector/final.ie").toSet(),
            ),
        )
    }

    @Test
    fun modelSpecIsTheSmallEnglishDownload() {
        assertEquals("vosk-model-small-en-us-0.15", DictationEnginePolicy.MODEL_NAME)
        assertTrue(DictationEnginePolicy.MODEL_URL.endsWith("${DictationEnginePolicy.MODEL_NAME}.zip"))
        assertTrue(DictationEnginePolicy.MODEL_URL.startsWith("https://"))
    }
}
