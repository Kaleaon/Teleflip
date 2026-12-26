package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.mcp.VoskModelDownloader
import com.teleflip.app.model.DictationEnginePolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.model.VoskModelPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings entry for the on-device voice model (B10 slice 2): one
 * D-pad button whose label carries the state — not downloaded
 * (select to download, about 40 MB), downloading with percent
 * (select to cancel), or downloaded (select to re-download or
 * delete and free the storage). The download runs off the UI
 * thread; the button label is the progress surface, so no dialog
 * has to stay open on the small screen. Once downloaded, dictation
 * works on-device with no speech server (slice 3 recognizer).
 */
class VoiceModelSettings(
    private val activity: AppCompatActivity,
    private val notify: (String, Boolean) -> Unit,
) {
    private var downloadJob: Job? = null
    private var updateLabel: ((String) -> Unit)? = null

    @Volatile
    private var cancelRequested = false

    fun settingsLabel(): String =
        when {
            downloadJob?.isActive == true ->
                VoskModelPolicy.settingsLabel(VoskModelPolicy.State.DOWNLOADING)
            VoskModelDownloader.isModelReady(activity.filesDir) ->
                VoskModelPolicy.settingsLabel(VoskModelPolicy.State.READY)
            else -> VoskModelPolicy.settingsLabel(VoskModelPolicy.State.NOT_DOWNLOADED)
        }

    fun onSettingsClick(updateLabel: (String) -> Unit) {
        this.updateLabel = updateLabel
        when {
            downloadJob?.isActive == true -> {
                cancelRequested = true
                notify("Cancelling voice model download…", false)
            }
            VoskModelDownloader.isModelReady(activity.filesDir) -> showReadyOptions()
            else -> showDownloadConfirm()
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
                    VoskModelDownloader.deleteModel(activity.filesDir)
                    refreshLabel()
                    notify("Voice model deleted", false)
                },
                MenuOption(3, UiText.resource(R.string.menu_voice_model_settings_back)) {},
            )
        OptionsMenuDialog(activity, "🎙️ Voice Model Downloaded ✓", options).show()
    }

    private fun startDownload() {
        cancelRequested = false
        refreshLabel(downloading = true, percent = null)
        notify("Downloading voice model…", false)
        downloadJob =
            activity.lifecycleScope.launch {
                val outcome =
                    withContext(Dispatchers.IO) {
                        VoskModelDownloader.download(
                            filesDir = activity.filesDir,
                            onProgress = { percent ->
                                activity.runOnUiThread {
                                    refreshLabel(downloading = true, percent = percent)
                                }
                            },
                            isCancelled = { cancelRequested },
                        )
                    }
                downloadJob = null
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
        percent: Int? = null,
    ) {
        val label =
            when {
                downloading ->
                    VoskModelPolicy.settingsLabel(VoskModelPolicy.State.DOWNLOADING, percent)
                VoskModelDownloader.isModelReady(activity.filesDir) ->
                    VoskModelPolicy.settingsLabel(VoskModelPolicy.State.READY)
                else -> VoskModelPolicy.settingsLabel(VoskModelPolicy.State.NOT_DOWNLOADED)
            }
        updateLabel?.invoke(label)
    }
}
