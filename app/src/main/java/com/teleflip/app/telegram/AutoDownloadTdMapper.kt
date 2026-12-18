package com.teleflip.app.telegram

import com.teleflip.app.storage.AutoDownloadNetwork
import com.teleflip.app.storage.AutoDownloadPolicy
import com.teleflip.app.storage.AutoDownloadPreset
import com.teleflip.app.storage.MediaTypeRule
import com.teleflip.app.storage.NetworkAutoDownloadPolicy
import org.drinkless.tdlib.TdApi

/**
 * Pure mapper between Teleflip's per-network auto-download policies and TDLib
 * `TdApi.AutoDownloadSettings` / `TdApi.NetworkType` objects.
 */
object AutoDownloadTdMapper {
    fun toTdNetworkType(network: AutoDownloadNetwork): TdApi.NetworkType =
        when (network) {
            AutoDownloadNetwork.WIFI -> TdApi.NetworkTypeWiFi()
            AutoDownloadNetwork.MOBILE -> TdApi.NetworkTypeMobile()
            AutoDownloadNetwork.ROAMING -> TdApi.NetworkTypeMobileRoaming()
        }

    fun toTdSettings(policy: NetworkAutoDownloadPolicy): TdApi.AutoDownloadSettings {
        val anyEnabled = policy.isAnyEnabled()
        val photoMax =
            if (policy.photos.enabled) {
                policy.photos.maxBytes.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            } else {
                0
            }
        val videoMax =
            if (policy.videos.enabled) {
                policy.videos.maxBytes.coerceAtLeast(0L)
            } else {
                0L
            }
        val otherMax =
            listOf(policy.voiceNotes, policy.filesAndAudio, policy.stickersAndAnimations)
                .filter { it.enabled && it.maxBytes > 0L }
                .maxOfOrNull { it.maxBytes }
                ?: 0L
        return TdApi.AutoDownloadSettings(
            anyEnabled,
            photoMax,
            videoMax,
            otherMax,
            0,
            false,
            false,
            false,
            false,
        )
    }

    fun fromTdSettings(
        preset: AutoDownloadPreset,
        td: TdApi.AutoDownloadSettings?,
    ): NetworkAutoDownloadPolicy {
        if (td == null || !td.isAutoDownloadEnabled) {
            return AutoDownloadPolicy.defaultPresetPolicy(AutoDownloadPreset.OFF)
        }
        val photoBytes = td.maxPhotoFileSize.toLong().coerceAtLeast(0L)
        val videoBytes = td.maxVideoFileSize.coerceAtLeast(0L)
        val otherBytes = td.maxOtherFileSize.coerceAtLeast(0L)
        val otherRule = MediaTypeRule(enabled = otherBytes > 0L, maxBytes = otherBytes)
        return NetworkAutoDownloadPolicy(
            preset = preset,
            photos = MediaTypeRule(enabled = photoBytes > 0L, maxBytes = photoBytes),
            voiceNotes = otherRule,
            videos = MediaTypeRule(enabled = videoBytes > 0L, maxBytes = videoBytes),
            filesAndAudio = otherRule,
            stickersAndAnimations = otherRule,
        )
    }

    fun fromTdPresets(presets: TdApi.AutoDownloadSettingsPresets): Map<AutoDownloadPreset, NetworkAutoDownloadPolicy> =
        mapOf(
            AutoDownloadPreset.LOW to fromTdSettings(AutoDownloadPreset.LOW, presets.low),
            AutoDownloadPreset.MEDIUM to fromTdSettings(AutoDownloadPreset.MEDIUM, presets.medium),
            AutoDownloadPreset.HIGH to fromTdSettings(AutoDownloadPreset.HIGH, presets.high),
        )
}
