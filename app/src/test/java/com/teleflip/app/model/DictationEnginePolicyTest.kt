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
    fun downloadedModelEnablesDictationNowRecognizerLanded() {
        // B10 slice 3: DeviceStt + PcmRecorder landed, so the default
        // (no explicit recognizer flag) routes a ready model on-device.
        assertTrue(DictationEnginePolicy.RECOGNIZER_AVAILABLE)
        assertEquals(
            DictationEnginePolicy.Engine.ON_DEVICE,
            DictationEnginePolicy.decide(mcpConfigured = false, onDeviceModelReady = true),
        )
        assertNull(
            DictationEnginePolicy.unavailableMessage(mcpConfigured = false, onDeviceModelReady = true),
        )
        // The not-ready wording still exists for a build without it.
        assertEquals(
            "On-device dictation is not ready yet",
            DictationEnginePolicy.unavailableMessage(
                mcpConfigured = false,
                onDeviceModelReady = true,
                recognizerAvailable = false,
            ),
        )
    }

    @Test
    fun builtInRecognizerIsTheNoServerNoModelEngine() {
        // Dec 14, 2026: phone's built-in (Google) recognizer needs no
        // model download and no server.
        assertEquals(
            DictationEnginePolicy.Engine.GOOGLE_BUILTIN,
            DictationEnginePolicy.decide(
                mcpConfigured = false,
                onDeviceModelReady = false,
                googleRecognizerAvailable = true,
            ),
        )
        assertNull(
            DictationEnginePolicy.unavailableMessage(
                mcpConfigured = false,
                onDeviceModelReady = false,
                googleRecognizerAvailable = true,
            ),
        )
    }

    @Test
    fun serverStillWinsOverBuiltInAndBuiltInWinsOverModel() {
        assertEquals(
            DictationEnginePolicy.Engine.MCP_SERVER,
            DictationEnginePolicy.decide(
                mcpConfigured = true,
                onDeviceModelReady = true,
                googleRecognizerAvailable = true,
            ),
        )
        assertEquals(
            DictationEnginePolicy.Engine.GOOGLE_BUILTIN,
            DictationEnginePolicy.decide(
                mcpConfigured = false,
                onDeviceModelReady = true,
                googleRecognizerAvailable = true,
            ),
        )
        // No built-in service (bare Go handset): Vosk exactly as before.
        assertEquals(
            DictationEnginePolicy.Engine.ON_DEVICE,
            DictationEnginePolicy.decide(
                mcpConfigured = false,
                onDeviceModelReady = true,
                googleRecognizerAvailable = false,
            ),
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
