package com.teleflip.app.storage

import android.content.SharedPreferences

enum class ActiveNetworkType {
    WIFI,
    MOBILE,
    ROAMING,
    OFFLINE,
    ;

    fun toProfile(): AutoDownloadNetwork? =
        when (this) {
            WIFI -> AutoDownloadNetwork.WIFI
            MOBILE -> AutoDownloadNetwork.MOBILE
            ROAMING -> AutoDownloadNetwork.ROAMING
            OFFLINE -> null
        }
}

enum class AutoDownloadNetwork(
    val key: String,
    val label: String,
    val shortLabel: String,
) {
    WIFI("wifi", "Wi-Fi", "Wi-Fi"),
    MOBILE("mobile", "Mobile Data", "Mobile"),
    ROAMING("roaming", "Roaming", "Roaming"),
}

enum class AutoDownloadPreset(
    val label: String,
    val shortLabel: String,
) {
    OFF("Off", "Off"),
    LOW("Low", "Low"),
    MEDIUM("Medium", "Med"),
    HIGH("High", "High"),
    CUSTOM("Custom", "Custom"),
}

enum class AutoDownloadMediaType(
    val key: String,
    val label: String,
) {
    PHOTOS("photos", "Photos"),
    VOICE_NOTES("voice_notes", "Voice Notes"),
    VIDEOS("videos", "Videos"),
    FILES_AND_AUDIO("files_audio", "Files & Audio"),
    STICKERS_AND_ANIMATIONS("stickers_gifs", "Stickers & GIFs"),
}

data class MediaSizeCapOption(
    val label: String,
    val maxBytes: Long,
    val enabled: Boolean,
)

data class MediaTypeRule(
    val enabled: Boolean,
    val maxBytes: Long,
) {
    fun allows(fileBytes: Long): Boolean = enabled && maxBytes > 0L && fileBytes <= maxBytes

    fun formatLimit(): String =
        when {
            !enabled || maxBytes <= 0L -> "Off (Manual)"
            maxBytes == Long.MAX_VALUE -> "Unlimited"
            maxBytes >= AUTO_DOWNLOAD_BYTES_PER_MB && maxBytes % AUTO_DOWNLOAD_BYTES_PER_MB == 0L ->
                "Up to ${maxBytes / AUTO_DOWNLOAD_BYTES_PER_MB} MB"
            maxBytes >= AUTO_DOWNLOAD_BYTES_PER_MB ->
                "Up to ${((maxBytes + AUTO_DOWNLOAD_BYTES_PER_MB - 1) / AUTO_DOWNLOAD_BYTES_PER_MB)} MB"
            else -> "Up to ${((maxBytes + AUTO_DOWNLOAD_BYTES_PER_KB - 1) / AUTO_DOWNLOAD_BYTES_PER_KB).coerceAtLeast(1L)} KB"
        }
}

data class NetworkAutoDownloadPolicy(
    val preset: AutoDownloadPreset,
    val basePreset: AutoDownloadPreset? = null,
    val photos: MediaTypeRule,
    val voiceNotes: MediaTypeRule,
    val videos: MediaTypeRule,
    val filesAndAudio: MediaTypeRule,
    val stickersAndAnimations: MediaTypeRule,
) {
    fun ruleFor(mediaType: AutoDownloadMediaType): MediaTypeRule =
        when (mediaType) {
            AutoDownloadMediaType.PHOTOS -> photos
            AutoDownloadMediaType.VOICE_NOTES -> voiceNotes
            AutoDownloadMediaType.VIDEOS -> videos
            AutoDownloadMediaType.FILES_AND_AUDIO -> filesAndAudio
            AutoDownloadMediaType.STICKERS_AND_ANIMATIONS -> stickersAndAnimations
        }

    fun withRule(
        mediaType: AutoDownloadMediaType,
        rule: MediaTypeRule,
    ): NetworkAutoDownloadPolicy {
        val nextBase = if (preset == AutoDownloadPreset.CUSTOM) basePreset else preset
        return when (mediaType) {
            AutoDownloadMediaType.PHOTOS -> copy(preset = AutoDownloadPreset.CUSTOM, basePreset = nextBase, photos = rule)
            AutoDownloadMediaType.VOICE_NOTES -> copy(preset = AutoDownloadPreset.CUSTOM, basePreset = nextBase, voiceNotes = rule)
            AutoDownloadMediaType.VIDEOS -> copy(preset = AutoDownloadPreset.CUSTOM, basePreset = nextBase, videos = rule)
            AutoDownloadMediaType.FILES_AND_AUDIO -> copy(preset = AutoDownloadPreset.CUSTOM, basePreset = nextBase, filesAndAudio = rule)
            AutoDownloadMediaType.STICKERS_AND_ANIMATIONS ->
                copy(preset = AutoDownloadPreset.CUSTOM, basePreset = nextBase, stickersAndAnimations = rule)
        }
    }

    fun isAnyEnabled(): Boolean {
        return photos.enabled || voiceNotes.enabled || videos.enabled || filesAndAudio.enabled || stickersAndAnimations.enabled
    }

    fun shouldAutoDownload(
        mediaType: AutoDownloadMediaType,
        fileBytes: Long,
    ): Boolean = ruleFor(mediaType).allows(fileBytes)
}

data class AutoDownloadConfig(
    val wifi: NetworkAutoDownloadPolicy,
    val mobile: NetworkAutoDownloadPolicy,
    val roaming: NetworkAutoDownloadPolicy,
) {
    fun policyFor(network: AutoDownloadNetwork): NetworkAutoDownloadPolicy =
        when (network) {
            AutoDownloadNetwork.WIFI -> wifi
            AutoDownloadNetwork.MOBILE -> mobile
            AutoDownloadNetwork.ROAMING -> roaming
        }

    fun withPolicy(
        network: AutoDownloadNetwork,
        policy: NetworkAutoDownloadPolicy,
    ): AutoDownloadConfig =
        when (network) {
            AutoDownloadNetwork.WIFI -> copy(wifi = policy)
            AutoDownloadNetwork.MOBILE -> copy(mobile = policy)
            AutoDownloadNetwork.ROAMING -> copy(roaming = policy)
        }
}

const val AUTO_DOWNLOAD_BYTES_PER_KB: Long = 1024L
const val AUTO_DOWNLOAD_BYTES_PER_MB: Long = 1024L * 1024L
const val AUTO_DOWNLOAD_CAP_1_MB: Long = 1L * AUTO_DOWNLOAD_BYTES_PER_MB
const val AUTO_DOWNLOAD_CAP_5_MB: Long = 5L * AUTO_DOWNLOAD_BYTES_PER_MB
const val AUTO_DOWNLOAD_CAP_15_MB: Long = 15L * AUTO_DOWNLOAD_BYTES_PER_MB
const val AUTO_DOWNLOAD_CAP_50_MB: Long = 50L * AUTO_DOWNLOAD_BYTES_PER_MB

object AutoDownloadPolicy {
    private const val PREF_MIGRATED_V2 = "pref_auto_download_v2_migrated"
    private const val PREF_PREFIX = "pref_auto_dl_"

    val SIZE_CAP_OPTIONS: List<MediaSizeCapOption> =
        listOf(
            MediaSizeCapOption("Off (Manual)", 0L, enabled = false),
            MediaSizeCapOption("Up to 1 MB", AUTO_DOWNLOAD_CAP_1_MB, enabled = true),
            MediaSizeCapOption("Up to 5 MB", AUTO_DOWNLOAD_CAP_5_MB, enabled = true),
            MediaSizeCapOption("Up to 15 MB", AUTO_DOWNLOAD_CAP_15_MB, enabled = true),
            MediaSizeCapOption("Up to 50 MB", AUTO_DOWNLOAD_CAP_50_MB, enabled = true),
            MediaSizeCapOption("Unlimited", Long.MAX_VALUE, enabled = true),
        )

    val QUICK_PRESETS: List<AutoDownloadPreset> =
        listOf(
            AutoDownloadPreset.OFF,
            AutoDownloadPreset.LOW,
            AutoDownloadPreset.MEDIUM,
            AutoDownloadPreset.HIGH,
        )

    fun defaultPresetPolicy(preset: AutoDownloadPreset): NetworkAutoDownloadPolicy {
        val off = MediaTypeRule(enabled = false, maxBytes = 0L)
        return when (preset) {
            AutoDownloadPreset.OFF ->
                NetworkAutoDownloadPolicy(
                    preset = AutoDownloadPreset.OFF,
                    photos = off,
                    voiceNotes = off,
                    videos = off,
                    filesAndAudio = off,
                    stickersAndAnimations = off,
                )
            AutoDownloadPreset.LOW -> {
                val cap = MediaTypeRule(enabled = true, maxBytes = AUTO_DOWNLOAD_CAP_1_MB)
                NetworkAutoDownloadPolicy(
                    preset = AutoDownloadPreset.LOW,
                    photos = cap,
                    voiceNotes = cap,
                    videos = off,
                    filesAndAudio = off,
                    stickersAndAnimations = cap,
                )
            }
            AutoDownloadPreset.MEDIUM -> {
                val cap = MediaTypeRule(enabled = true, maxBytes = AUTO_DOWNLOAD_CAP_5_MB)
                NetworkAutoDownloadPolicy(
                    preset = AutoDownloadPreset.MEDIUM,
                    photos = cap,
                    voiceNotes = cap,
                    videos = cap,
                    filesAndAudio = cap,
                    stickersAndAnimations = cap,
                )
            }
            AutoDownloadPreset.HIGH, AutoDownloadPreset.CUSTOM -> {
                val cap = MediaTypeRule(enabled = true, maxBytes = AUTO_DOWNLOAD_CAP_15_MB)
                NetworkAutoDownloadPolicy(
                    preset = AutoDownloadPreset.HIGH,
                    photos = cap,
                    voiceNotes = cap,
                    videos = cap,
                    filesAndAudio = cap,
                    stickersAndAnimations = cap,
                )
            }
        }
    }

    fun defaultConfig(): AutoDownloadConfig =
        AutoDownloadConfig(
            wifi = defaultPresetPolicy(AutoDownloadPreset.HIGH),
            mobile = defaultPresetPolicy(AutoDownloadPreset.LOW),
            roaming = defaultPresetPolicy(AutoDownloadPreset.OFF),
        )

    fun migrateLegacyMode(mode: AutoDownloadMode): AutoDownloadConfig =
        when (mode) {
            AutoDownloadMode.WIFI_ONLY ->
                AutoDownloadConfig(
                    wifi = defaultPresetPolicy(AutoDownloadPreset.HIGH),
                    mobile = defaultPresetPolicy(AutoDownloadPreset.OFF),
                    roaming = defaultPresetPolicy(AutoDownloadPreset.OFF),
                )
            AutoDownloadMode.ALWAYS ->
                AutoDownloadConfig(
                    wifi = defaultPresetPolicy(AutoDownloadPreset.HIGH),
                    mobile = defaultPresetPolicy(AutoDownloadPreset.HIGH),
                    roaming = defaultPresetPolicy(AutoDownloadPreset.OFF),
                )
            AutoDownloadMode.NEVER ->
                AutoDownloadConfig(
                    wifi = defaultPresetPolicy(AutoDownloadPreset.OFF),
                    mobile = defaultPresetPolicy(AutoDownloadPreset.OFF),
                    roaming = defaultPresetPolicy(AutoDownloadPreset.OFF),
                )
        }

    fun formatSettingsSummary(config: AutoDownloadConfig): String {
        val allOff = !config.wifi.isAnyEnabled() && !config.mobile.isAnyEnabled() && !config.roaming.isAnyEnabled()
        return if (allOff) {
            "Off"
        } else {
            "Wi-Fi: ${config.wifi.preset.shortLabel} • Mobile: ${config.mobile.preset.shortLabel}"
        }
    }

    fun formatPresetRow(policy: NetworkAutoDownloadPolicy): String {
        val suffix =
            if (policy.preset == AutoDownloadPreset.CUSTOM && policy.basePreset != null) {
                " (from ${policy.basePreset.label})"
            } else {
                ""
            }
        return "Preset: ${policy.preset.label}$suffix"
    }

    fun readConfig(
        prefs: SharedPreferences,
        legacyKey: String,
    ): AutoDownloadConfig {
        if (!prefs.getBoolean(PREF_MIGRATED_V2, false)) {
            val migrated =
                if (prefs.contains(legacyKey)) {
                    val raw = prefs.getString(legacyKey, AutoDownloadMode.WIFI_ONLY.name)
                    val mode =
                        try {
                            AutoDownloadMode.valueOf(raw ?: AutoDownloadMode.WIFI_ONLY.name)
                        } catch (_: Exception) {
                            AutoDownloadMode.WIFI_ONLY
                        }
                    migrateLegacyMode(mode)
                } else {
                    defaultConfig()
                }
            writeConfig(prefs, migrated)
            return migrated
        }
        return AutoDownloadConfig(
            wifi = readNetworkPolicy(prefs, AutoDownloadNetwork.WIFI, defaultPresetPolicy(AutoDownloadPreset.HIGH)),
            mobile = readNetworkPolicy(prefs, AutoDownloadNetwork.MOBILE, defaultPresetPolicy(AutoDownloadPreset.LOW)),
            roaming = readNetworkPolicy(prefs, AutoDownloadNetwork.ROAMING, defaultPresetPolicy(AutoDownloadPreset.OFF)),
        )
    }

    fun writeConfig(
        prefs: SharedPreferences,
        config: AutoDownloadConfig,
    ) {
        val editor = prefs.edit().putBoolean(PREF_MIGRATED_V2, true)
        writeNetworkPolicy(editor, AutoDownloadNetwork.WIFI, config.wifi)
        writeNetworkPolicy(editor, AutoDownloadNetwork.MOBILE, config.mobile)
        writeNetworkPolicy(editor, AutoDownloadNetwork.ROAMING, config.roaming)
        editor.apply()
    }

    fun writeNetworkPolicy(
        prefs: SharedPreferences,
        network: AutoDownloadNetwork,
        policy: NetworkAutoDownloadPolicy,
    ) {
        val editor = prefs.edit().putBoolean(PREF_MIGRATED_V2, true)
        writeNetworkPolicy(editor, network, policy)
        editor.apply()
    }

    private fun readNetworkPolicy(
        prefs: SharedPreferences,
        network: AutoDownloadNetwork,
        fallback: NetworkAutoDownloadPolicy,
    ): NetworkAutoDownloadPolicy {
        val p = "$PREF_PREFIX${network.key}_"
        val preset = parsePreset(prefs.getString("${p}preset", fallback.preset.name), fallback.preset)
        val basePreset = prefs.getString("${p}base_preset", null)?.let { parseOptionalPreset(it) }
        return NetworkAutoDownloadPolicy(
            preset = preset,
            basePreset = basePreset,
            photos = readRule(prefs, p, AutoDownloadMediaType.PHOTOS, fallback.photos),
            voiceNotes = readRule(prefs, p, AutoDownloadMediaType.VOICE_NOTES, fallback.voiceNotes),
            videos = readRule(prefs, p, AutoDownloadMediaType.VIDEOS, fallback.videos),
            filesAndAudio = readRule(prefs, p, AutoDownloadMediaType.FILES_AND_AUDIO, fallback.filesAndAudio),
            stickersAndAnimations = readRule(prefs, p, AutoDownloadMediaType.STICKERS_AND_ANIMATIONS, fallback.stickersAndAnimations),
        )
    }

    private fun writeNetworkPolicy(
        editor: SharedPreferences.Editor,
        network: AutoDownloadNetwork,
        policy: NetworkAutoDownloadPolicy,
    ) {
        val p = "$PREF_PREFIX${network.key}_"
        editor.putString("${p}preset", policy.preset.name)
        if (policy.basePreset != null) {
            editor.putString("${p}base_preset", policy.basePreset.name)
        } else {
            editor.remove("${p}base_preset")
        }
        AutoDownloadMediaType.values().forEach { mediaType ->
            val rule = policy.ruleFor(mediaType)
            editor.putBoolean("$p${mediaType.key}_enabled", rule.enabled)
            editor.putLong("$p${mediaType.key}_max_bytes", rule.maxBytes)
        }
    }
}

private fun readRule(
    prefs: SharedPreferences,
    prefix: String,
    mediaType: AutoDownloadMediaType,
    fallback: MediaTypeRule,
): MediaTypeRule =
    MediaTypeRule(
        enabled = prefs.getBoolean("$prefix${mediaType.key}_enabled", fallback.enabled),
        maxBytes = prefs.getLong("$prefix${mediaType.key}_max_bytes", fallback.maxBytes),
    )

private fun parsePreset(
    raw: String?,
    fallback: AutoDownloadPreset,
): AutoDownloadPreset =
    try {
        if (raw != null) AutoDownloadPreset.valueOf(raw) else fallback
    } catch (_: Exception) {
        fallback
    }

private fun parseOptionalPreset(raw: String): AutoDownloadPreset? =
    try {
        AutoDownloadPreset.valueOf(raw)
    } catch (_: Exception) {
        null
    }
