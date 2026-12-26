package com.teleflip.app.telegram

import com.teleflip.app.model.ChatType
import com.teleflip.app.notifications.NotificationBadgePolicy
import org.drinkless.tdlib.TdApi

fun NotificationMuteFlow.isScopeSoundMuted(scopeType: TdApi.NotificationSettingsScope): Boolean = extraPrefs.isScopeSoundMuted(scopeType)

fun NotificationMuteFlow.getScopeSoundUri(scopeType: TdApi.NotificationSettingsScope): String? = extraPrefs.getScopeSoundUri(scopeType)

fun NotificationMuteFlow.setScopeSoundUri(
    scopeType: TdApi.NotificationSettingsScope,
    uri: String?,
) = extraPrefs.setScopeSoundUri(scopeType, uri)

fun NotificationMuteFlow.isScopeVibrateEnabled(scopeType: TdApi.NotificationSettingsScope): Boolean = extraPrefs.isScopeVibrateEnabled(scopeType)

fun NotificationMuteFlow.setScopeVibrateEnabled(
    scopeType: TdApi.NotificationSettingsScope,
    enabled: Boolean,
) = extraPrefs.setScopeVibrateEnabled(scopeType, enabled)

fun NotificationMuteFlow.isScopeDisablePinnedMessages(scopeType: TdApi.NotificationSettingsScope): Boolean =
    scopeSettingsCache[scopeType.constructor]?.disablePinnedMessageNotifications
        ?: extraPrefs.isScopeDisablePinnedMessages(scopeType)

fun NotificationMuteFlow.isScopeDisableMentions(scopeType: TdApi.NotificationSettingsScope): Boolean =
    scopeSettingsCache[scopeType.constructor]?.disableMentionNotifications
        ?: extraPrefs.isScopeDisableMentions(scopeType)

fun NotificationMuteFlow.getChatVibrateEnabled(chatId: Long): Boolean? = extraPrefs.getChatVibrateEnabled(chatId)

fun NotificationMuteFlow.setChatVibrateEnabled(
    chatId: Long,
    enabled: Boolean?,
) = extraPrefs.setChatVibrateEnabled(chatId, enabled)

fun NotificationMuteFlow.getBadgeCounterPrefs(): BadgeCounterPrefs = extraPrefs.getBadgeCounterPrefs()

fun NotificationMuteFlow.setBadgeCounterPrefs(prefs: BadgeCounterPrefs) = extraPrefs.setBadgeCounterPrefs(prefs)

fun NotificationMuteFlow.getInAppNotificationPrefs(): InAppNotificationPrefs = extraPrefs.getInAppNotificationPrefs()

fun NotificationMuteFlow.setInAppNotificationPrefs(prefs: InAppNotificationPrefs) = extraPrefs.setInAppNotificationPrefs(prefs)

fun NotificationMuteFlow.computeUnreadBadgeCount(): Int {
    val badgePrefs = extraPrefs.getBadgeCounterPrefs()
    return NotificationBadgePolicy.computeBadgeCount(
        chats = chatMap.values,
        showBadge = badgePrefs.showBadge,
        includeMutedChats = badgePrefs.includeMutedChats,
        countUnreadMessages = badgePrefs.countUnreadMessages,
    )
}

/**
 * Resolves effective sound mute with clear precedence:
 * per-chat override first, then scope setting, then app default (false).
 */
fun NotificationMuteFlow.resolveEffectiveSoundMuted(
    chatId: Long,
    chatTypeOverride: ChatType? = null,
): Boolean {
    val settings = chatNotificationSettingsCache[chatId]
    val chatSoundUri = getChatSoundUri(chatId)
    if (settings != null && !settings.useDefaultSound) {
        return settings.soundId == 0L
    }
    if (store.isPersistedChatSoundMuted(chatId)) {
        return true
    }
    if (!chatSoundUri.isNullOrBlank()) {
        return false
    }
    val chatType = chatTypeOverride ?: chatMap[chatId]?.chatType ?: ChatType.DIRECT
    return extraPrefs.isScopeSoundMuted(chatType)
}

/**
 * Resolves effective notification sound URI with clear precedence:
 * per-chat override first, then scope setting, then app default (null).
 */
fun NotificationMuteFlow.resolveEffectiveSoundUri(
    chatId: Long,
    chatTypeOverride: ChatType? = null,
): String? {
    if (resolveEffectiveSoundMuted(chatId, chatTypeOverride)) {
        return null
    }
    val chatSoundUri = getChatSoundUri(chatId)
    if (!chatSoundUri.isNullOrBlank()) {
        return chatSoundUri
    }
    val chatType = chatTypeOverride ?: chatMap[chatId]?.chatType ?: ChatType.DIRECT
    return extraPrefs.getScopeSoundUri(chatType)
}

/**
 * Resolves effective vibration enabled state with clear precedence:
 * per-chat override first, then scope setting, then app default (true).
 */
fun NotificationMuteFlow.resolveEffectiveVibrateEnabled(
    chatId: Long,
    chatTypeOverride: ChatType? = null,
): Boolean {
    val chatOverride = extraPrefs.getChatVibrateEnabled(chatId)
    if (chatOverride != null) {
        return chatOverride
    }
    val chatType = chatTypeOverride ?: chatMap[chatId]?.chatType ?: ChatType.DIRECT
    return extraPrefs.isScopeVibrateEnabled(chatType)
}
