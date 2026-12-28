package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.AccountSlotPolicy
import com.teleflip.app.model.ChatType
import com.teleflip.app.storage.AccountSlots
import org.drinkless.tdlib.TdApi

data class BadgeCounterPrefs(
    val showBadge: Boolean = true,
    val includeMutedChats: Boolean = true,
    val countUnreadMessages: Boolean = true,
)

data class InAppNotificationPrefs(
    val soundsEnabled: Boolean = true,
    val vibrateEnabled: Boolean = true,
    val previewEnabled: Boolean = true,
)

internal enum class NotificationScopeKey(val prefSuffix: String) {
    PRIVATE("private"),
    GROUP("group"),
    CHANNEL("channel"),
    ;

    companion object {
        fun fromTdScope(scopeType: TdApi.NotificationSettingsScope): NotificationScopeKey =
            when (scopeType.constructor) {
                TdApi.NotificationSettingsScopeGroupChats.CONSTRUCTOR -> GROUP
                TdApi.NotificationSettingsScopeChannelChats.CONSTRUCTOR -> CHANNEL
                else -> PRIVATE
            }

        fun fromChatType(chatType: ChatType): NotificationScopeKey =
            when (chatType) {
                ChatType.GROUP -> GROUP
                ChatType.CHANNEL -> CHANNEL
                ChatType.DIRECT, ChatType.BOT -> PRIVATE
            }
    }
}

/**
 * Per-account-slot persistence for extended notification preferences:
 * per-scope sound mute, sound URI, vibration, mentions, pinned messages,
 * per-chat vibration override, Badge Counter settings, and In-App alert settings.
 *
 * Writes into the same per-account preferences file as [NotificationMuteStore]
 * (`teleflip_mute_prefs_acct<slot>`) so account switching and logout stay isolated.
 */
internal class NotificationExtraPrefsStore(
    private val context: Context,
    private val mutePrefsProvider: (Int) -> SharedPreferences = { slot ->
        context.getSharedPreferences(AccountSlotPolicy.mutePrefsName(slot), Context.MODE_PRIVATE)
    },
    private val activeSlotProvider: () -> Int = { AccountSlots.activeSlot(context) },
) {
    private val lock = Any()
    private val prefsCache = HashMap<Int, SharedPreferences>()
    private var activeSlot: Int = AccountSlotPolicy.normalizeSlot(activeSlotProvider())

    fun switchToSlot(newSlot: Int) {
        synchronized(lock) {
            activeSlot = AccountSlotPolicy.normalizeSlot(newSlot)
        }
    }

    private fun currentPrefs(): SharedPreferences =
        synchronized(lock) {
            val slot = activeSlot
            prefsCache.getOrPut(slot) { mutePrefsProvider(slot) }
        }

    private fun readBool(
        key: String,
        defaultValue: Boolean,
    ): Boolean =
        runCatching {
            val prefs = currentPrefs()
            if (prefs.contains(key)) prefs.getBoolean(key, defaultValue) else defaultValue
        }.getOrDefault(defaultValue)

    private fun writeBool(
        key: String,
        value: Boolean,
    ) {
        runCatching { currentPrefs().edit()?.putBoolean(key, value)?.apply() }
    }

    private fun readString(key: String): String? =
        runCatching {
            currentPrefs().getString(key, null)?.takeIf { it.isNotBlank() }
        }.getOrNull()

    private fun writeString(
        key: String,
        value: String?,
    ) {
        val normalized = value?.takeIf { it.isNotBlank() }
        runCatching {
            val editor = currentPrefs().edit() ?: return
            if (normalized == null) editor.remove(key) else editor.putString(key, normalized)
            editor.apply()
        }
    }

    fun isScopeSoundMuted(scopeType: TdApi.NotificationSettingsScope): Boolean = readBool(scopeKey(scopeType, SUFFIX_SOUND_MUTED), false)

    fun isScopeSoundMuted(chatType: ChatType): Boolean = readBool(scopeKey(chatType, SUFFIX_SOUND_MUTED), false)

    fun setScopeSoundMuted(
        scopeType: TdApi.NotificationSettingsScope,
        muted: Boolean,
    ) = writeBool(scopeKey(scopeType, SUFFIX_SOUND_MUTED), muted)

    fun getScopeSoundUri(scopeType: TdApi.NotificationSettingsScope): String? = readString(scopeKey(scopeType, SUFFIX_SOUND_URI))

    fun getScopeSoundUri(chatType: ChatType): String? = readString(scopeKey(chatType, SUFFIX_SOUND_URI))

    fun setScopeSoundUri(
        scopeType: TdApi.NotificationSettingsScope,
        uri: String?,
    ) = writeString(scopeKey(scopeType, SUFFIX_SOUND_URI), uri)

    fun isScopeVibrateEnabled(scopeType: TdApi.NotificationSettingsScope): Boolean = readBool(scopeKey(scopeType, SUFFIX_VIBRATE), true)

    fun isScopeVibrateEnabled(chatType: ChatType): Boolean = readBool(scopeKey(chatType, SUFFIX_VIBRATE), true)

    fun setScopeVibrateEnabled(
        scopeType: TdApi.NotificationSettingsScope,
        enabled: Boolean,
    ) = writeBool(scopeKey(scopeType, SUFFIX_VIBRATE), enabled)

    fun isScopeDisablePinnedMessages(scopeType: TdApi.NotificationSettingsScope): Boolean = readBool(scopeKey(scopeType, SUFFIX_DISABLE_PINNED), false)

    fun setScopeDisablePinnedMessages(
        scopeType: TdApi.NotificationSettingsScope,
        disabled: Boolean,
    ) = writeBool(scopeKey(scopeType, SUFFIX_DISABLE_PINNED), disabled)

    fun isScopeDisableMentions(scopeType: TdApi.NotificationSettingsScope): Boolean = readBool(scopeKey(scopeType, SUFFIX_DISABLE_MENTIONS), false)

    fun setScopeDisableMentions(
        scopeType: TdApi.NotificationSettingsScope,
        disabled: Boolean,
    ) = writeBool(scopeKey(scopeType, SUFFIX_DISABLE_MENTIONS), disabled)

    fun getChatVibrateEnabled(chatId: Long): Boolean? {
        val key = PREF_CHAT_VIBRATE_PREFIX + chatId
        return runCatching {
            val prefs = currentPrefs()
            if (prefs.contains(key)) prefs.getBoolean(key, true) else null
        }.getOrNull()
    }

    fun setChatVibrateEnabled(
        chatId: Long,
        enabled: Boolean?,
    ) {
        val key = PREF_CHAT_VIBRATE_PREFIX + chatId
        runCatching {
            val editor = currentPrefs().edit() ?: return
            if (enabled == null) editor.remove(key) else editor.putBoolean(key, enabled)
            editor.apply()
        }
    }

    fun getBadgeCounterPrefs(): BadgeCounterPrefs =
        BadgeCounterPrefs(
            showBadge = readBool(PREF_BADGE_SHOW, true),
            includeMutedChats = readBool(PREF_BADGE_INCLUDE_MUTED, true),
            countUnreadMessages = readBool(PREF_BADGE_COUNT_MESSAGES, true),
        )

    fun setBadgeCounterPrefs(prefs: BadgeCounterPrefs) {
        runCatching {
            currentPrefs().edit()
                ?.putBoolean(PREF_BADGE_SHOW, prefs.showBadge)
                ?.putBoolean(PREF_BADGE_INCLUDE_MUTED, prefs.includeMutedChats)
                ?.putBoolean(PREF_BADGE_COUNT_MESSAGES, prefs.countUnreadMessages)
                ?.apply()
        }
    }

    fun getInAppNotificationPrefs(): InAppNotificationPrefs =
        InAppNotificationPrefs(
            soundsEnabled = readBool(PREF_IN_APP_SOUNDS, true),
            vibrateEnabled = readBool(PREF_IN_APP_VIBRATE, true),
            previewEnabled = readBool(PREF_IN_APP_PREVIEW, true),
        )

    fun setInAppNotificationPrefs(prefs: InAppNotificationPrefs) {
        runCatching {
            currentPrefs().edit()
                ?.putBoolean(PREF_IN_APP_SOUNDS, prefs.soundsEnabled)
                ?.putBoolean(PREF_IN_APP_VIBRATE, prefs.vibrateEnabled)
                ?.putBoolean(PREF_IN_APP_PREVIEW, prefs.previewEnabled)
                ?.apply()
        }
    }

    private fun scopeKey(
        scopeType: TdApi.NotificationSettingsScope,
        suffix: String,
    ): String = "teleflip_scope_${NotificationScopeKey.fromTdScope(scopeType).prefSuffix}_$suffix"

    private fun scopeKey(
        chatType: ChatType,
        suffix: String,
    ): String = "teleflip_scope_${NotificationScopeKey.fromChatType(chatType).prefSuffix}_$suffix"

    companion object {
        private const val SUFFIX_SOUND_MUTED = "sound_muted"
        private const val SUFFIX_SOUND_URI = "sound_uri"
        private const val SUFFIX_VIBRATE = "vibrate"
        private const val SUFFIX_DISABLE_PINNED = "disable_pinned"
        private const val SUFFIX_DISABLE_MENTIONS = "disable_mentions"
        private const val PREF_CHAT_VIBRATE_PREFIX = "teleflip_chat_vibrate_"
        const val PREF_BADGE_SHOW = "teleflip_badge_show"
        const val PREF_BADGE_INCLUDE_MUTED = "teleflip_badge_include_muted"
        const val PREF_BADGE_COUNT_MESSAGES = "teleflip_badge_count_messages"
        const val PREF_IN_APP_SOUNDS = "teleflip_in_app_sounds"
        const val PREF_IN_APP_VIBRATE = "teleflip_in_app_vibrate"
        const val PREF_IN_APP_PREVIEW = "teleflip_in_app_preview"
    }
}
