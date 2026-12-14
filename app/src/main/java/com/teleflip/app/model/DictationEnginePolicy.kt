package com.teleflip.app.model

/**
 * Which speech-to-text engine dictation uses (B10, parity Class 1 #13).
 *
 * Dictation today only works through a configured MCP speech server;
 * with none configured it dead-ends in MCP settings. The on-device
 * engine is Vosk with the small English model, downloaded on demand
 * (about 40 MB — too big to bundle in the APK, and the flip phone's
 * storage is the user's to spend). This policy is the decision seam:
 * the model spec and readiness markers live here, the download and
 * recognizer plug in behind [decide] without touching the dictation
 * flow again.
 *
 * Order: a configured MCP server wins (Joe's own speech server,
 * better accuracy, no storage cost); the phone's built-in recognizer
 * (Google speech service where present, Dec 14, 2026) is next — it
 * needs no model download and no server, so dictation works out of
 * the box on handsets that ship one; on-device Vosk is the fully
 * offline fallback; none ready means dictation explains itself and
 * opens settings, exactly as before this policy existed.
 */
object DictationEnginePolicy {
    enum class Engine {
        MCP_SERVER,
        GOOGLE_BUILTIN,
        ON_DEVICE,
        NONE,
    }

    /** On-demand model; never bundled. Unzips to a folder of this name. */
    const val MODEL_NAME = "vosk-model-small-en-us-0.15"
    const val MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"

    /** Approximate download size, for the settings row label. */
    const val MODEL_SIZE_LABEL = "about 40 MB"

    /** Folder under filesDir the model unzips into. */
    const val MODEL_DIR = "vosk"

    // Files whose presence proves a complete unzip. A partial download
    // or interrupted extract must never read as ready: the recognizer
    // would fail to load and dictation would break silently instead
    // of offering the download again.
    val MODEL_MARKERS =
        listOf(
            "am/final.mdl",
            "conf/model.conf",
            "graph/HCLr.fst",
        )

    /**
     * The Vosk recognizer landed in B10 slice 3 (DeviceStt +
     * PcmRecorder), so a downloaded model now enables on-device
     * dictation with no speech server configured.
     */
    const val RECOGNIZER_AVAILABLE = true

    /** True only when every marker file is present in the model folder. */
    fun modelReady(presentMarkers: Set<String>): Boolean = MODEL_MARKERS.all { it in presentMarkers }

    fun decide(
        mcpConfigured: Boolean,
        onDeviceModelReady: Boolean,
        recognizerAvailable: Boolean = RECOGNIZER_AVAILABLE,
        googleRecognizerAvailable: Boolean = false,
    ): Engine =
        when {
            mcpConfigured -> Engine.MCP_SERVER
            googleRecognizerAvailable -> Engine.GOOGLE_BUILTIN
            onDeviceModelReady && recognizerAvailable -> Engine.ON_DEVICE
            else -> Engine.NONE
        }

    /** Why dictation cannot start, for the NONE case; null when it can. */
    fun unavailableMessage(
        mcpConfigured: Boolean,
        onDeviceModelReady: Boolean,
        recognizerAvailable: Boolean = RECOGNIZER_AVAILABLE,
        googleRecognizerAvailable: Boolean = false,
    ): String? =
        when (decide(mcpConfigured, onDeviceModelReady, recognizerAvailable, googleRecognizerAvailable)) {
            Engine.MCP_SERVER, Engine.GOOGLE_BUILTIN, Engine.ON_DEVICE -> null
            Engine.NONE ->
                if (onDeviceModelReady && !recognizerAvailable) {
                    "On-device dictation is not ready yet"
                } else {
                    "Dictation needs a speech server, a built-in recognizer, or the on-device voice model ($MODEL_SIZE_LABEL)"
                }
        }
}
