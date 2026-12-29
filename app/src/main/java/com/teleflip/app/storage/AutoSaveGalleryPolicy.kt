// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.SharedPreferences
import com.teleflip.app.model.ChatType

const val AUTO_SAVE_BYTES_PER_KB: Long = 1024L
const val AUTO_SAVE_BYTES_PER_MB: Long = 1024L * 1024L

/** TDLib minimum `max_video_file_size` for `scopeAutosaveSettings` (512 KB). */
const val AUTO_SAVE_MIN_VIDEO_BYTES: Long = 512L * AUTO_SAVE_BYTES_PER_KB

/** TDLib maximum `max_video_file_size` for `scopeAutosaveSettings` (4000 MB). */
const val AUTO_SAVE_MAX_VIDEO_BYTES: Long = 4000L * AUTO_SAVE_BYTES_PER_MB

const val AUTO_SAVE_CAP_5_MB: Long = 5L * AUTO_SAVE_BYTES_PER_MB
const val AUTO_SAVE_CAP_15_MB: Long = 15L * AUTO_SAVE_BYTES_PER_MB
const val AUTO_SAVE_CAP_50_MB: Long = 50L * AUTO_SAVE_BYTES_PER_MB
const val AUTO_SAVE_CAP_100_MB: Long = 100L * AUTO_SAVE_BYTES_PER_MB

private const val PREF_MIGRATED_V2 = "pref_save_to_downloads_v2_migrated"
private const val PREF_PREFIX = "pref_auto_save_"
private const val PREF_EXCEPTION_IDS = "pref_auto_save_exception_ids"
private const val PREF_PENDING_SYNC = "pref_auto_save_pending_sync"

enum class AutoSaveScope(
    val key: String,
    val label: String,
    val shortLabel: String,
) {
    PRIVATE_CHATS("private", "Private Chats", "Private"),
    GROUPS("groups", "Groups", "Groups"),
    CHANNELS("channels", "Channels", "Channels"),
    ;

    companion object {
        fun fromChatType(chatType: ChatType): AutoSaveScope =
            when (chatType) {
                ChatType.DIRECT, ChatType.BOT -> PRIVATE_CHATS
                ChatType.GROUP -> GROUPS
                ChatType.CHANNEL -> CHANNELS
            }
    }
}

enum class AutoSaveMediaKind {
    PHOTO,
    VIDEO,
    OTHER,
}

data class AutoSaveVideoCapOption(
    val label: String,
    val maxBytes: Long,
)

data class AutoSaveScopeRule(
    val autosavePhotos: Boolean = false,
    val autosaveVideos: Boolean = false,
    val maxVideoFileSize: Long = AUTO_SAVE_CAP_15_MB,
) {
    fun isAnyEnabled(): Boolean = autosavePhotos || autosaveVideos

    fun allows(
        mediaKind: AutoSaveMediaKind,
        fileBytes: Long,
    ): Boolean =
        when (mediaKind) {
            AutoSaveMediaKind.PHOTO -> autosavePhotos
            AutoSaveMediaKind.VIDEO -> autosaveVideos && fileBytes <= maxVideoFileSize
            AutoSaveMediaKind.OTHER -> false
        }

    fun formatSummary(): String {
        val videoText = formatVideoLimitClause(maxVideoFileSize)
        return when {
            autosavePhotos && autosaveVideos -> "Photos, $videoText"
            autosavePhotos -> "Photos only"
            autosaveVideos -> videoText
            else -> "Off"
        }
    }
}

data class AutoSaveGalleryConfig(
    val privateChats: AutoSaveScopeRule = AutoSaveScopeRule(),
    val groups: AutoSaveScopeRule = AutoSaveScopeRule(),
    val channels: AutoSaveScopeRule = AutoSaveScopeRule(),
    val exceptions: Map<Long, AutoSaveScopeRule> = emptyMap(),
) {
    fun ruleFor(scope: AutoSaveScope): AutoSaveScopeRule =
        when (scope) {
            AutoSaveScope.PRIVATE_CHATS -> privateChats
            AutoSaveScope.GROUPS -> groups
            AutoSaveScope.CHANNELS -> channels
        }

    fun effectiveRuleFor(
        chatId: Long,
        scope: AutoSaveScope,
    ): AutoSaveScopeRule = exceptions[chatId] ?: ruleFor(scope)

    fun withScopeRule(
        scope: AutoSaveScope,
        rule: AutoSaveScopeRule,
    ): AutoSaveGalleryConfig =
        when (scope) {
            AutoSaveScope.PRIVATE_CHATS -> copy(privateChats = rule)
            AutoSaveScope.GROUPS -> copy(groups = rule)
            AutoSaveScope.CHANNELS -> copy(channels = rule)
        }

    fun withException(
        chatId: Long,
        rule: AutoSaveScopeRule,
    ): AutoSaveGalleryConfig = copy(exceptions = exceptions + (chatId to rule))

    fun withoutException(chatId: Long): AutoSaveGalleryConfig = copy(exceptions = exceptions - chatId)

    fun withoutAllExceptions(): AutoSaveGalleryConfig = copy(exceptions = emptyMap())

    fun isAnyEnabled(): Boolean =
        privateChats.isAnyEnabled() ||
            groups.isAnyEnabled() ||
            channels.isAnyEnabled() ||
            exceptions.values.any { it.isAnyEnabled() }
}

object AutoSaveGalleryPolicy {
    val VIDEO_CAP_OPTIONS: List<AutoSaveVideoCapOption> =
        listOf(
            AutoSaveVideoCapOption("Up to 5 MB", AUTO_SAVE_CAP_5_MB),
            AutoSaveVideoCapOption("Up to 15 MB", AUTO_SAVE_CAP_15_MB),
            AutoSaveVideoCapOption("Up to 50 MB", AUTO_SAVE_CAP_50_MB),
            AutoSaveVideoCapOption("Up to 100 MB", AUTO_SAVE_CAP_100_MB),
            AutoSaveVideoCapOption("Unlimited (4 GB)", AUTO_SAVE_MAX_VIDEO_BYTES),
        )

    fun defaultConfig(): AutoSaveGalleryConfig =
        AutoSaveGalleryConfig(
            privateChats = AutoSaveScopeRule(autosavePhotos = false, autosaveVideos = false, maxVideoFileSize = AUTO_SAVE_CAP_15_MB),
            groups = AutoSaveScopeRule(autosavePhotos = false, autosaveVideos = false, maxVideoFileSize = AUTO_SAVE_CAP_15_MB),
            channels = AutoSaveScopeRule(autosavePhotos = false, autosaveVideos = false, maxVideoFileSize = AUTO_SAVE_CAP_15_MB),
            exceptions = emptyMap(),
        )

    fun migrateLegacyEnabled(legacyEnabled: Boolean): AutoSaveGalleryConfig {
        if (!legacyEnabled) return defaultConfig()
        val fullRule = AutoSaveScopeRule(autosavePhotos = true, autosaveVideos = true, maxVideoFileSize = AUTO_SAVE_MAX_VIDEO_BYTES)
        return AutoSaveGalleryConfig(privateChats = fullRule, groups = fullRule, channels = fullRule)
    }

    fun clampVideoFileSize(bytes: Long): Long = bytes.coerceIn(AUTO_SAVE_MIN_VIDEO_BYTES, AUTO_SAVE_MAX_VIDEO_BYTES)

    fun formatVideoCap(bytes: Long): String {
        val clamped = clampVideoFileSize(bytes)
        return when {
            clamped >= AUTO_SAVE_MAX_VIDEO_BYTES -> "Unlimited (4 GB)"
            clamped >= AUTO_SAVE_BYTES_PER_MB && clamped % AUTO_SAVE_BYTES_PER_MB == 0L ->
                "Up to ${clamped / AUTO_SAVE_BYTES_PER_MB} MB"
            clamped >= AUTO_SAVE_BYTES_PER_MB ->
                "Up to ${((clamped + AUTO_SAVE_BYTES_PER_MB - 1L) / AUTO_SAVE_BYTES_PER_MB)} MB"
            else ->
                "Up to ${((clamped + AUTO_SAVE_BYTES_PER_KB - 1L) / AUTO_SAVE_BYTES_PER_KB).coerceAtLeast(1L)} KB"
        }
    }

    fun formatExceptionsSubtitle(count: Int): String =
        when (count) {
            0 -> "No chat exceptions"
            1 -> "1 chat overrides defaults"
            else -> "$count chats override defaults"
        }

    fun formatSettingsSummary(config: AutoSaveGalleryConfig): String {
        if (!config.isAnyEnabled()) return "Off"
        val enabledScopes =
            AutoSaveScope.values()
                .filter { config.ruleFor(it).isAnyEnabled() }
                .map { it.shortLabel }
        val activeExceptions = config.exceptions.values.count { it.isAnyEnabled() }
        return when {
            enabledScopes.size == AutoSaveScope.values().size && config.exceptions.isEmpty() -> "All scopes"
            enabledScopes.isNotEmpty() && activeExceptions > 0 ->
                "${enabledScopes.joinToString(", ")} +$activeExceptions"
            enabledScopes.isNotEmpty() -> enabledScopes.joinToString(", ")
            activeExceptions == 1 -> "1 chat exception"
            else -> "$activeExceptions chat exceptions"
        }
    }

    fun readConfig(
        prefs: SharedPreferences,
        legacyKey: String,
    ): AutoSaveGalleryConfig {
        if (!prefs.getBoolean(PREF_MIGRATED_V2, false)) {
            val migrated = migrateLegacyEnabled(prefs.getBoolean(legacyKey, false))
            writeConfig(prefs, migrated, legacyKey)
            return migrated
        }
        return AutoSaveGalleryConfig(
            privateChats = readScopeRule(prefs, AutoSaveScope.PRIVATE_CHATS),
            groups = readScopeRule(prefs, AutoSaveScope.GROUPS),
            channels = readScopeRule(prefs, AutoSaveScope.CHANNELS),
            exceptions = readExceptions(prefs),
        )
    }

    fun writeConfig(
        prefs: SharedPreferences,
        config: AutoSaveGalleryConfig,
        legacyKey: String,
    ) {
        val oldIds = readExceptionIds(prefs)
        val editor =
            prefs.edit()
                .putBoolean(PREF_MIGRATED_V2, true)
                .putBoolean(legacyKey, config.isAnyEnabled())
        writeScopeRule(editor, AutoSaveScope.PRIVATE_CHATS, config.privateChats)
        writeScopeRule(editor, AutoSaveScope.GROUPS, config.groups)
        writeScopeRule(editor, AutoSaveScope.CHANNELS, config.channels)
        for (oldId in oldIds) {
            if (oldId !in config.exceptions) {
                removeExceptionRule(editor, oldId)
            }
        }
        editor.putStringSet(PREF_EXCEPTION_IDS, config.exceptions.keys.map { it.toString() }.toSet())
        for ((chatId, rule) in config.exceptions) {
            writeExceptionRule(editor, chatId, rule)
        }
        editor.apply()
    }

    fun hasPendingSync(prefs: SharedPreferences): Boolean = prefs.getBoolean(PREF_PENDING_SYNC, false)

    fun setPendingSync(
        prefs: SharedPreferences,
        pending: Boolean,
    ) {
        prefs.edit().putBoolean(PREF_PENDING_SYNC, pending).apply()
    }
}

internal fun formatVideoLimitClause(bytes: Long): String {
    val clamped = AutoSaveGalleryPolicy.clampVideoFileSize(bytes)
    return when {
        clamped >= AUTO_SAVE_MAX_VIDEO_BYTES -> "Videos (Unlimited)"
        clamped >= AUTO_SAVE_BYTES_PER_MB && clamped % AUTO_SAVE_BYTES_PER_MB == 0L ->
            "Videos up to ${clamped / AUTO_SAVE_BYTES_PER_MB} MB"
        clamped >= AUTO_SAVE_BYTES_PER_MB ->
            "Videos up to ${((clamped + AUTO_SAVE_BYTES_PER_MB - 1L) / AUTO_SAVE_BYTES_PER_MB)} MB"
        else ->
            "Videos up to ${((clamped + AUTO_SAVE_BYTES_PER_KB - 1L) / AUTO_SAVE_BYTES_PER_KB).coerceAtLeast(1L)} KB"
    }
}

private fun readScopeRule(
    prefs: SharedPreferences,
    scope: AutoSaveScope,
): AutoSaveScopeRule {
    val p = "$PREF_PREFIX${scope.key}_"
    return AutoSaveScopeRule(
        autosavePhotos = prefs.getBoolean("${p}photos", false),
        autosaveVideos = prefs.getBoolean("${p}videos", false),
        maxVideoFileSize = AutoSaveGalleryPolicy.clampVideoFileSize(prefs.getLong("${p}max_video_bytes", AUTO_SAVE_CAP_15_MB)),
    )
}

private fun writeScopeRule(
    editor: SharedPreferences.Editor,
    scope: AutoSaveScope,
    rule: AutoSaveScopeRule,
) {
    val p = "$PREF_PREFIX${scope.key}_"
    editor.putBoolean("${p}photos", rule.autosavePhotos)
    editor.putBoolean("${p}videos", rule.autosaveVideos)
    editor.putLong("${p}max_video_bytes", AutoSaveGalleryPolicy.clampVideoFileSize(rule.maxVideoFileSize))
}

private fun readExceptionIds(prefs: SharedPreferences): Set<Long> {
    val raw = prefs.getStringSet(PREF_EXCEPTION_IDS, emptySet()).orEmpty()
    return raw.mapNotNull { it.toLongOrNull() }.toSet()
}

private fun readExceptions(prefs: SharedPreferences): Map<Long, AutoSaveScopeRule> {
    val ids = readExceptionIds(prefs)
    if (ids.isEmpty()) return emptyMap()
    val map = LinkedHashMap<Long, AutoSaveScopeRule>(ids.size)
    for (chatId in ids.sorted()) {
        val p = "${PREF_PREFIX}exc_${chatId}_"
        map[chatId] =
            AutoSaveScopeRule(
                autosavePhotos = prefs.getBoolean("${p}photos", false),
                autosaveVideos = prefs.getBoolean("${p}videos", false),
                maxVideoFileSize = AutoSaveGalleryPolicy.clampVideoFileSize(prefs.getLong("${p}max_video_bytes", AUTO_SAVE_CAP_15_MB)),
            )
    }
    return map
}

private fun writeExceptionRule(
    editor: SharedPreferences.Editor,
    chatId: Long,
    rule: AutoSaveScopeRule,
) {
    val p = "${PREF_PREFIX}exc_${chatId}_"
    editor.putBoolean("${p}photos", rule.autosavePhotos)
    editor.putBoolean("${p}videos", rule.autosaveVideos)
    editor.putLong("${p}max_video_bytes", AutoSaveGalleryPolicy.clampVideoFileSize(rule.maxVideoFileSize))
}

private fun removeExceptionRule(
    editor: SharedPreferences.Editor,
    chatId: Long,
) {
    val p = "${PREF_PREFIX}exc_${chatId}_"
    editor.remove("${p}photos")
    editor.remove("${p}videos")
    editor.remove("${p}max_video_bytes")
}
