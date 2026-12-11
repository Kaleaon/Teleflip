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
 * Order: a configured MCP server wins (better accuracy, no storage
 * cost); on-device is the fallback that makes dictation work with no
 * server at all; neither ready means dictation explains itself and
 * opens settings, exactly as before this policy existed.
 */
object DictationEnginePolicy {
    enum class Engine {
        MCP_SERVER,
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
     * Flipped when the Vosk recognizer lands. Until then a downloaded
     * model alone does not enable dictation, so [decide] never routes
     * to an engine that cannot transcribe yet.
     */
    const val RECOGNIZER_AVAILABLE = false

    /** True only when every marker file is present in the model folder. */
    fun modelReady(presentMarkers: Set<String>): Boolean = MODEL_MARKERS.all { it in presentMarkers }

    fun decide(
        mcpConfigured: Boolean,
        onDeviceModelReady: Boolean,
        recognizerAvailable: Boolean = RECOGNIZER_AVAILABLE,
    ): Engine =
        when {
            mcpConfigured -> Engine.MCP_SERVER
            onDeviceModelReady && recognizerAvailable -> Engine.ON_DEVICE
            else -> Engine.NONE
        }

    /** Why dictation cannot start, for the NONE case; null when it can. */
    fun unavailableMessage(
        mcpConfigured: Boolean,
        onDeviceModelReady: Boolean,
        recognizerAvailable: Boolean = RECOGNIZER_AVAILABLE,
    ): String? =
        when (decide(mcpConfigured, onDeviceModelReady, recognizerAvailable)) {
            Engine.MCP_SERVER, Engine.ON_DEVICE -> null
            Engine.NONE ->
                if (onDeviceModelReady && !recognizerAvailable) {
                    "On-device dictation is not ready yet"
                } else {
                    "Dictation needs a speech server or the on-device voice model ($MODEL_SIZE_LABEL)"
                }
        }
}
