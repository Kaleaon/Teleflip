package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.mcp.VoskModelDownloader
import com.teleflip.app.model.DictationEnginePolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.model.VoskModelPolicy
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Settings entry for the on-device voice model (B10 slice 2): one
 * D-pad button whose label carries the state — not downloaded
 * (select to download, about 40 MB), downloading with percent
 * (select to cancel), deleting, or downloaded (select to re-download
 * or delete and free the storage). Download, deletion, and disk
 * readiness checks all run off the UI thread; the button label is
 * the progress surface, so no dialog has to stay open on the small
 * screen. Once downloaded, dictation works on-device with no speech
 * server (slice 3 recognizer).
 */
class VoiceModelSettings(
    private val activity: AppCompatActivity,
    private val notify: (String, Boolean) -> Unit,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val isModelReady: (File) -> Boolean = VoskModelDownloader::isModelReady,
    private val deleteModel: (File) -> Unit = VoskModelDownloader::deleteModel,
    private val downloadModel: (File, (Int?) -> Unit, () -> Boolean) -> VoskModelDownloader.Outcome =
        VoskModelDownloader::download,
) {
    constructor(
        activity: AppCompatActivity,
        notify: (String, Boolean) -> Unit,
    ) : this(
        activity = activity,
        notify = notify,
        ioDispatcher = Dispatchers.IO,
    )

    private var downloadJob: Job? = null
    private var deleteJob: Job? = null
    private var readyCheckJob: Job? = null
    private var clickResolveJob: Job? = null
    private var cachedReady: Boolean? = null
    private var lastDownloadPercent: Int? = null
    private var updateLabel: ((String) -> Unit)? = null

    @Volatile
    private var cancelRequested = false

    fun settingsLabel(): String =
        when {
            downloadJob?.isActive == true ->
                VoskModelPolicy.settingsLabel(VoskModelPolicy.State.DOWNLOADING, lastDownloadPercent)
            deleteJob?.isActive == true ->
                VoskModelPolicy.settingsLabel(VoskModelPolicy.State.DELETING)
            cachedReady == true ->
                VoskModelPolicy.settingsLabel(VoskModelPolicy.State.READY)
            else -> VoskModelPolicy.settingsLabel(VoskModelPolicy.State.NOT_DOWNLOADED)
        }

    fun refreshModelState(updateLabel: (String) -> Unit) {
        this.updateLabel = updateLabel
        if (downloadJob?.isActive == true || deleteJob?.isActive == true) {
            updateLabel(settingsLabel())
            return
        }
        readyCheckJob?.cancel()
        readyCheckJob =
            activity.lifecycleScope.launch {
                val ready = withContext(ioDispatcher) { isModelReady(activity.filesDir) }
                if (downloadJob?.isActive == true || deleteJob?.isActive == true) return@launch
                cachedReady = ready
                refreshLabel()
            }
    }

    fun detachLabelUpdater() {
        updateLabel = null
        readyCheckJob?.cancel()
        readyCheckJob = null
        clickResolveJob?.cancel()
        clickResolveJob = null
    }

    fun onSettingsClick(updateLabel: (String) -> Unit) {
        this.updateLabel = updateLabel
        when {
            downloadJob?.isActive == true -> {
                cancelRequested = true
                notify("Cancelling voice model download…", false)
            }
            deleteJob?.isActive == true -> return
            cachedReady == true -> showReadyOptions()
            cachedReady == false -> showDownloadConfirm()
            else -> resolveAndOpenDialog()
        }
    }

    private fun resolveAndOpenDialog() {
        if (clickResolveJob?.isActive == true) return
        clickResolveJob =
            activity.lifecycleScope.launch {
                val ready = withContext(ioDispatcher) { isModelReady(activity.filesDir) }
                if (downloadJob?.isActive == true || deleteJob?.isActive == true) return@launch
                cachedReady = ready
                refreshLabel()
                if (activity.isFinishing || activity.isDestroyed) return@launch
                if (ready) showReadyOptions() else showDownloadConfirm()
            }
    }

    private fun showDownloadConfirm() {
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_voice_model_settings_download_voice_model, DictationEnginePolicy.MODEL_SIZE_LABEL)) {
                    startDownload()
                },
                MenuOption(2, UiText.resource(R.string.menu_voice_model_settings_back)) {},
            )
        OptionsMenuDialog(activity, "🎙️ On-Device Voice Model", options).show()
    }

    private fun showReadyOptions() {
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_voice_model_settings_re_download_voice_model, DictationEnginePolicy.MODEL_SIZE_LABEL)) {
                    startDownload()
                },
                MenuOption(2, UiText.resource(R.string.menu_voice_model_settings_delete_voice_model_free_storage)) {
                    startDelete()
                },
                MenuOption(3, UiText.resource(R.string.menu_voice_model_settings_back)) {},
            )
        OptionsMenuDialog(activity, "🎙️ Voice Model Downloaded ✓", options).show()
    }

    private fun startDelete() {
        if (deleteJob?.isActive == true || downloadJob?.isActive == true) return
        readyCheckJob?.cancel()
        clickResolveJob?.cancel()
        refreshLabel(deleting = true)
        deleteJob =
            activity.lifecycleScope.launch {
                val readyAfterDelete =
                    try {
                        withContext(ioDispatcher) {
                            deleteModel(activity.filesDir)
                            isModelReady(activity.filesDir)
                        }
                    } finally {
                        deleteJob = null
                    }
                cachedReady = readyAfterDelete
                refreshLabel()
                if (!readyAfterDelete) {
                    notify("Voice model deleted", false)
                } else {
                    notify("Could not delete voice model", true)
                }
            }
    }

    private fun startDownload() {
        if (downloadJob?.isActive == true || deleteJob?.isActive == true) return
        readyCheckJob?.cancel()
        clickResolveJob?.cancel()
        cancelRequested = false
        lastDownloadPercent = null
        refreshLabel(downloading = true, percent = null)
        notify("Downloading voice model…", false)
        downloadJob =
            activity.lifecycleScope.launch {
                val (outcome, readyAfterDownload) =
                    try {
                        withContext(ioDispatcher) {
                            val downloadOutcome =
                                downloadModel(
                                    activity.filesDir,
                                    { percent ->
                                        activity.runOnUiThread {
                                            if (downloadJob?.isActive == true) {
                                                lastDownloadPercent = percent
                                                refreshLabel(downloading = true, percent = percent)
                                            }
                                        }
                                    },
                                    { cancelRequested },
                                )
                            downloadOutcome to isModelReady(activity.filesDir)
                        }
                    } finally {
                        downloadJob = null
                        lastDownloadPercent = null
                    }
                cachedReady = readyAfterDownload
                refreshLabel()
                when (outcome) {
                    is VoskModelDownloader.Outcome.Success ->
                        notify("Voice model downloaded ✓", false)
                    is VoskModelDownloader.Outcome.Cancelled ->
                        notify("Voice model download cancelled", false)
                    is VoskModelDownloader.Outcome.Failure ->
                        notify(outcome.message, true)
                }
            }
    }

    private fun refreshLabel(
        downloading: Boolean = downloadJob?.isActive == true,
        deleting: Boolean = deleteJob?.isActive == true,
        percent: Int? = lastDownloadPercent,
    ) {
        val label =
            when {
                downloading ->
                    VoskModelPolicy.settingsLabel(VoskModelPolicy.State.DOWNLOADING, percent)
                deleting ->
                    VoskModelPolicy.settingsLabel(VoskModelPolicy.State.DELETING)
                cachedReady == true ->
                    VoskModelPolicy.settingsLabel(VoskModelPolicy.State.READY)
                else -> VoskModelPolicy.settingsLabel(VoskModelPolicy.State.NOT_DOWNLOADED)
            }
        updateLabel?.invoke(label)
    }
}
