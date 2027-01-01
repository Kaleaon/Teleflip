package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.mcp.HttpUrlConnectionTransport
import com.teleflip.app.mcp.McpClient
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.mcp.McpSummarizeHelper
import com.teleflip.app.mcp.McpTranslateHelper
import com.teleflip.app.mcp.SummarizeOutcome
import com.teleflip.app.mcp.SummaryResult
import com.teleflip.app.mcp.TranslationOutcome
import com.teleflip.app.mcp.TranslationResult
import com.teleflip.app.mcp.VisionOutcome
import com.teleflip.app.mcp.tools.describeImageFile
import com.teleflip.app.mcp.tools.summarizeMessageText
import com.teleflip.app.mcp.tools.translateMessageText
import com.teleflip.app.model.MessageModel
import com.teleflip.app.storage.FallbackMediaResolver
import com.teleflip.app.storage.McpStorage
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * MCP message assist (Phase 5c/5d/5e): describe a downloaded photo,
 * translate a message to English, or summarise a message through the
 * configured MCP server. Each result dialog can read its text aloud
 * through the same source as message read-aloud. A vision call never
 * silently downloads a photo on a flip-phone connection.
 *
 * CODE-01 slice 19 (standards gap list §5): extracted verbatim from
 * `MainActivity`; toasts go through [notify], read-aloud through
 * [readAloud]. Behaviour unchanged; the three in-flight job handles
 * live here now.
 */
class McpMessageAssistDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val readAloud: () -> ReadAloudDialogs,
) {
    private var visionJob: Job? = null
    private var translateJob: Job? = null
    private var summarizeJob: Job? = null

    /** Cancel any in-flight assist call (activity teardown). */
    fun cancelAll() {
        visionJob?.cancel()
        visionJob = null
        translateJob?.cancel()
        translateJob = null
        summarizeJob?.cancel()
        summarizeJob = null
    }

    /** True when the photo file is already on the device. */
    fun hasLocalPhotoFile(msg: MessageModel): Boolean {
        val path = FallbackMediaResolver.resolvePath(activity, msg.mediaFilePath) ?: return false
        return File(path).exists()
    }

    /** True when the photo file is already on the device, resolved off the main thread. */
    suspend fun hasLocalPhotoFileAsync(msg: MessageModel): Boolean =
        withContext(Dispatchers.IO) {
            val path = FallbackMediaResolver.resolvePathAsync(activity, msg.mediaFilePath) ?: return@withContext false
            File(path).exists()
        }

    fun describeMessageImage(msg: MessageModel) {
        visionJob?.cancel()
        visionJob =
            activity.lifecycleScope.launch {
                val (config, file) =
                    withContext(Dispatchers.IO) {
                        val path = FallbackMediaResolver.resolvePathAsync(activity, msg.mediaFilePath)
                        val localFile = path?.let { File(it) }?.takeIf { it.exists() }
                        val mcpConfig = if (localFile != null) McpStorage.getConfig(activity) else null
                        mcpConfig to localFile
                    }
                if (file == null || config == null) {
                    visionJob = null
                    notify(activity.getString(R.string.mcp_image_not_downloaded), true)
                    return@launch
                }
                notify(activity.getString(R.string.mcp_describing), false)
                val outcome =
                    withContext(Dispatchers.IO) {
                        describeImageFile(McpClient(HttpUrlConnectionTransport(), config), file)
                    }
                visionJob = null
                when (outcome) {
                    is VisionOutcome.Success -> showImageDescription(outcome.result.description)
                    is VisionOutcome.Failure -> {
                        notify(readAloud().mcpFailureLine(outcome.failure), true)
                        if (outcome.failure is McpFailure.NotConfigured) {
                            McpSettingsDialog(activity, telegramManager.keypadTimeoutMs).show()
                        }
                    }
                }
            }
    }

    private fun showImageDescription(description: String) {
        McpImageDescriptionDialog(
            activity,
            description,
            onReadAloud = { text, onDone, onError -> readAloud().readTextAloud(text, onDone, onError) },
            onStopReading = { readAloud().stopTts() },
        ).show()
    }

    /**
     * Translate a selected message to English (Phase 5d). One in-flight
     * translation: starting a second cancels the first. A failure shows
     * the shared plain-language line; an unconfigured server also opens
     * the settings dialog, mirroring the read-aloud / describe paths.
     */
    fun translateMessage(msg: MessageModel) {
        val text = McpTranslateHelper.selectTranslatableText(msg.text, msg.mediaCaption)
        if (text == null) {
            notify(activity.getString(R.string.mcp_translate_nothing), true)
            return
        }
        if (McpTranslateHelper.isTooLong(text)) {
            notify(activity.getString(R.string.mcp_translate_too_long), true)
            return
        }
        notify(activity.getString(R.string.mcp_translating), false)
        translateJob?.cancel()
        translateJob =
            activity.lifecycleScope.launch {
                val outcome =
                    withContext(Dispatchers.IO) {
                        val config = McpStorage.getConfig(activity)
                        translateMessageText(McpClient(HttpUrlConnectionTransport(), config), text)
                    }
                translateJob = null
                when (outcome) {
                    is TranslationOutcome.Success -> showTranslation(outcome.result)
                    is TranslationOutcome.Failure -> {
                        notify(readAloud().mcpFailureLine(outcome.failure), true)
                        if (outcome.failure is McpFailure.NotConfigured) {
                            McpSettingsDialog(activity, telegramManager.keypadTimeoutMs).show()
                        }
                    }
                }
            }
    }

    private fun showTranslation(result: TranslationResult) {
        McpTranslationDialog(
            activity,
            result,
            onReadAloud = { text, onDone, onError -> readAloud().readTextAloud(text, onDone, onError) },
            onStopReading = { readAloud().stopTts() },
        ).show()
    }

    /**
     * Summarise a selected message to one short summary (Phase 5e). One
     * in-flight summary: starting a second cancels the first. A failure
     * shows the shared plain-language line; an unconfigured server also
     * opens the settings dialog, mirroring the read-aloud / describe /
     * translate paths.
     */
    fun summarizeMessage(msg: MessageModel) {
        val text = McpSummarizeHelper.selectSummarizableText(msg.text, msg.mediaCaption)
        if (text == null) {
            notify(activity.getString(R.string.mcp_summarize_nothing), true)
            return
        }
        if (McpSummarizeHelper.isTooLong(text)) {
            notify(activity.getString(R.string.mcp_summarize_too_long), true)
            return
        }
        notify(activity.getString(R.string.mcp_summarizing), false)
        summarizeJob?.cancel()
        summarizeJob =
            activity.lifecycleScope.launch {
                val outcome =
                    withContext(Dispatchers.IO) {
                        val config = McpStorage.getConfig(activity)
                        summarizeMessageText(McpClient(HttpUrlConnectionTransport(), config), text)
                    }
                summarizeJob = null
                when (outcome) {
                    is SummarizeOutcome.Success -> showSummary(outcome.result)
                    is SummarizeOutcome.Failure -> {
                        notify(readAloud().mcpFailureLine(outcome.failure), true)
                        if (outcome.failure is McpFailure.NotConfigured) {
                            McpSettingsDialog(activity, telegramManager.keypadTimeoutMs).show()
                        }
                    }
                }
            }
    }

    private fun showSummary(result: SummaryResult) {
        McpSummaryDialog(
            activity,
            result,
            onReadAloud = { text, onDone, onError -> readAloud().readTextAloud(text, onDone, onError) },
            onStopReading = { readAloud().stopTts() },
        ).show()
    }
}
