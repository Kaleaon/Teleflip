package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.UiText
import com.teleflip.app.storage.AutoDownloadMediaType
import com.teleflip.app.storage.AutoDownloadNetwork
import com.teleflip.app.storage.AutoDownloadPolicy
import com.teleflip.app.storage.AutoDownloadPreset
import com.teleflip.app.storage.MediaSizeCapOption
import com.teleflip.app.storage.MediaTypeRule
import com.teleflip.app.storage.NetworkAutoDownloadPolicy
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.telegram.TelegramManager

/**
 * Nested D-pad / keypad auto-download configuration flow using [OptionsMenuDialog].
 *
 * Top-level menu lists Wi-Fi, Mobile Data, Roaming, and Reset to Defaults.
 * Selecting a network opens its 8-row configuration screen (preset summary,
 * 5 per-media-type size caps, Quick Preset picker, and Switch Network) matching
 * the approved Stitch design.
 */
class AutoDownloadSettingsDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
) {
    fun showAutoDownloadDialog(onChanged: () -> Unit) {
        if (!telegramManager.isAutoDownloadSynced()) {
            telegramManager.fetchAutoDownloadPresets()
        }
        val config = StorageManager.getAutoDownloadConfig(activity)
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_auto_download_settings_dialogs_wi_fi, config.wifi.preset.label)) {
                    showNetworkDialog(AutoDownloadNetwork.WIFI, onChanged)
                },
                MenuOption(2, UiText.resource(R.string.menu_auto_download_settings_dialogs_mobile_data, config.mobile.preset.label)) {
                    showNetworkDialog(AutoDownloadNetwork.MOBILE, onChanged)
                },
                MenuOption(3, UiText.resource(R.string.menu_auto_download_settings_dialogs_roaming, config.roaming.preset.label)) {
                    showNetworkDialog(AutoDownloadNetwork.ROAMING, onChanged)
                },
                MenuOption(4, UiText.resource(R.string.menu_auto_download_settings_dialogs_reset_to_defaults)) {
                    val defaults = StorageManager.resetAutoDownloadConfig(activity)
                    syncAllNetworks(defaults)
                    notify("Auto-download settings reset to defaults", false)
                    onChanged()
                    showAutoDownloadDialog(onChanged)
                },
            )
        OptionsMenuDialog(activity, "📥 Auto-Download Media", options).show()
    }

    fun showNetworkDialog(
        network: AutoDownloadNetwork,
        onChanged: () -> Unit,
    ) {
        val policy = StorageManager.getNetworkAutoDownloadPolicy(activity, network)
        val syncStatus = if (telegramManager.isAutoDownloadSynced()) "Synced with Telegram" else "Local only"
        val title = "Auto-Download: ${network.label} • $syncStatus"
        val options =
            buildList {
                add(
                    MenuOption(1, AutoDownloadPolicy.formatPresetRow(policy)) {
                        showPresetPickerDialog(network, onChanged)
                    },
                )
                AutoDownloadMediaType.values().forEachIndexed { idx, mediaType ->
                    val rule = policy.ruleFor(mediaType)
                    val check = if (rule.enabled && rule.maxBytes > 0L) "✓ " else ""
                    add(
                        MenuOption(idx + 2, UiText.resource(R.string.menu_auto_download_settings_dialogs_option, check, mediaType.label, rule.formatLimit())) {
                            showMediaCapDialog(network, mediaType, onChanged)
                        },
                    )
                }
                add(
                    MenuOption(7, UiText.resource(R.string.menu_auto_download_settings_dialogs_apply_quick_preset_off_low)) {
                        showPresetPickerDialog(network, onChanged)
                    },
                )
                add(
                    MenuOption(8, UiText.resource(R.string.menu_auto_download_settings_dialogs_switch_network_wi_fi_mobile)) {
                        showAutoDownloadDialog(onChanged)
                    },
                )
            }
        OptionsMenuDialog(
            context = activity,
            title = title,
            options = options,
            onCancel = { showAutoDownloadDialog(onChanged) },
        ).show()
    }

    private fun showPresetPickerDialog(
        network: AutoDownloadNetwork,
        onChanged: () -> Unit,
    ) {
        val current = StorageManager.getNetworkAutoDownloadPolicy(activity, network)
        val options =
            AutoDownloadPolicy.QUICK_PRESETS.mapIndexed { idx, preset ->
                val check = if (current.preset == preset) "✓ " else ""
                MenuOption(idx + 1, UiText.resource(R.string.menu_auto_download_settings_dialogs_option, check, preset.label, presetDescription(preset))) {
                    val chosen = telegramManager.getAutoDownloadPresetPolicy(preset)
                    saveAndSync(network, chosen)
                    notify("${network.label} auto-download: ${preset.label}", false)
                    onChanged()
                    showNetworkDialog(network, onChanged)
                }
            }
        OptionsMenuDialog(
            context = activity,
            title = "${network.label}: Quick Preset",
            options = options,
            onCancel = { showNetworkDialog(network, onChanged) },
        ).show()
    }

    private fun showMediaCapDialog(
        network: AutoDownloadNetwork,
        mediaType: AutoDownloadMediaType,
        onChanged: () -> Unit,
    ) {
        val currentPolicy = StorageManager.getNetworkAutoDownloadPolicy(activity, network)
        val currentRule = currentPolicy.ruleFor(mediaType)
        val options =
            AutoDownloadPolicy.SIZE_CAP_OPTIONS.mapIndexed { idx, cap ->
                val selected = isCapSelected(currentRule, cap)
                val check = if (selected) "✓ " else ""
                MenuOption(idx + 1, UiText.resource(R.string.menu_auto_download_settings_dialogs_option_2, check, cap.label)) {
                    val nextRule = MediaTypeRule(enabled = cap.enabled, maxBytes = cap.maxBytes)
                    val updated = currentPolicy.withRule(mediaType, nextRule)
                    saveAndSync(network, updated)
                    notify("${network.label} ${mediaType.label}: ${cap.label}", false)
                    onChanged()
                    showNetworkDialog(network, onChanged)
                }
            }
        OptionsMenuDialog(
            context = activity,
            title = "${network.label}: ${mediaType.label}",
            options = options,
            onCancel = { showNetworkDialog(network, onChanged) },
        ).show()
    }

    private fun saveAndSync(
        network: AutoDownloadNetwork,
        policy: NetworkAutoDownloadPolicy,
    ) {
        StorageManager.setNetworkAutoDownloadPolicy(activity, network, policy)
        telegramManager.syncAutoDownloadSettings(network, policy)
    }

    private fun syncAllNetworks(config: com.teleflip.app.storage.AutoDownloadConfig) {
        telegramManager.syncAutoDownloadSettings(AutoDownloadNetwork.WIFI, config.wifi)
        telegramManager.syncAutoDownloadSettings(AutoDownloadNetwork.MOBILE, config.mobile)
        telegramManager.syncAutoDownloadSettings(AutoDownloadNetwork.ROAMING, config.roaming)
    }

    private fun isCapSelected(
        rule: MediaTypeRule,
        cap: MediaSizeCapOption,
    ): Boolean =
        if (!cap.enabled) {
            !rule.enabled || rule.maxBytes <= 0L
        } else {
            rule.enabled && rule.maxBytes == cap.maxBytes
        }

    private fun presetDescription(preset: AutoDownloadPreset): String =
        when (preset) {
            AutoDownloadPreset.OFF -> "Manual download only"
            AutoDownloadPreset.LOW -> "Photos, Voice & Stickers (1 MB)"
            AutoDownloadPreset.MEDIUM -> "All media up to 5 MB"
            AutoDownloadPreset.HIGH, AutoDownloadPreset.CUSTOM -> "All media up to 15 MB"
        }
}
