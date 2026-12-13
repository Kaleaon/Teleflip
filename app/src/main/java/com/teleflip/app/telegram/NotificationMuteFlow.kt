package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.notifications.NotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Chat notification mute/sound persistence and scope settings,
 * extracted verbatim from TelegramManager (CODE-01 slice 75).
 * TelegramManager keeps delegating stubs for every entry point;
 * context, prefs, the coroutine scope, TDLib client lookup, the
 * shared chat map and settings cache, chat-list publishing, and
 * operation-error reporting arrive as seams so behaviour is
 * unchanged. The per-scope muted flags and prefs keys moved here
 * with the cluster; TelegramManager exposes the flags as
 * delegating properties.
 */
class NotificationMuteFlow(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val chatNotificationSettingsCache: BoundedCache<Long, TdApi.ChatNotificationSettings>,
    private val publishChats: () -> Unit,
    private val reportOperationError: (String) -> Unit,
) {
    var scopePrivateChatsMuted = false
    var scopeGroupChatsMuted = false
    var scopeChannelChatsMuted = false
    private val prefMutedChatsKey = "teleflip_muted_chat_ids"
    private val prefMutedSoundChatsKey = "teleflip_muted_sound_chat_ids"
    private val prefChatSoundUriPrefix = "teleflip_chat_sound_uri_"

    fun getPersistedMutedChatIds(): MutableSet<String> {
        val raw =
            try {
                prefs.getStringSet(prefMutedChatsKey, null)
            } catch (_: Exception) {
                null
            } ?: emptySet()
        return raw.toMutableSet()
    }

    fun persistChatMuted(
        chatId: Long,
        isMuted: Boolean,
    ) {
        val currentSet = getPersistedMutedChatIds()
        val idStr = chatId.toString()
        val changed =
            if (isMuted) {
                currentSet.add(idStr)
            } else {
                currentSet.remove(idStr)
            }
        if (changed) {
            prefs.edit()?.putStringSet(prefMutedChatsKey, HashSet(currentSet))?.apply()
        }
    }

    fun isNotificationSettingsMuted(
        settings: TdApi.ChatNotificationSettings?,
        chatType: ChatType = ChatType.DIRECT,
    ): Boolean {
        if (settings == null) return false
        return if (!settings.useDefaultMuteFor) {
            settings.muteFor > 0
        } else {
            when (chatType) {
                ChatType.DIRECT, ChatType.BOT -> scopePrivateChatsMuted
                ChatType.GROUP -> scopeGroupChatsMuted
                ChatType.CHANNEL -> scopeChannelChatsMuted
            }
        }
    }

    fun isChatMuted(chatId: Long): Boolean {
        val chat = chatMap[chatId]
        if (chat != null) {
            return chat.isMuted
        }
        val settings = chatNotificationSettingsCache[chatId]
        if (settings != null) {
            return isNotificationSettingsMuted(settings, ChatType.DIRECT)
        }
        return getPersistedMutedChatIds().contains(chatId.toString())
    }

    fun getPersistedMutedSoundChatIds(): MutableSet<String> {
        val raw =
            try {
                prefs.getStringSet(prefMutedSoundChatsKey, null)
            } catch (_: Exception) {
                null
            } ?: emptySet()
        return raw.toMutableSet()
    }

    fun persistChatSoundMuted(
        chatId: Long,
        isMuted: Boolean,
    ) {
        val currentSet = getPersistedMutedSoundChatIds()
        val idStr = chatId.toString()
        val changed =
            if (isMuted) {
                currentSet.add(idStr)
            } else {
                currentSet.remove(idStr)
            }
        if (changed) {
            prefs.edit()?.putStringSet(prefMutedSoundChatsKey, HashSet(currentSet))?.apply()
        }
    }

    fun isChatSoundMuted(chatId: Long): Boolean {
        val settings = chatNotificationSettingsCache[chatId]
        if (settings != null) {
            if (!settings.useDefaultSound && settings.soundId == 0L) {
                return true
            }
        }
        return getPersistedMutedSoundChatIds().contains(chatId.toString())
    }

    fun getChatSoundUri(chatId: Long): String? {
        return try {
            prefs.getString(prefChatSoundUriPrefix + chatId, null)
        } catch (_: Exception) {
            null
        }
    }

    fun persistChatSoundUri(
        chatId: Long,
        uri: String?,
    ) {
        val key = prefChatSoundUriPrefix + chatId
        if (uri.isNullOrBlank()) {
            prefs.edit()?.remove(key)?.apply()
        } else {
            prefs.edit()?.putString(key, uri)?.apply()
        }
    }

    fun handleChatNotificationSettingsUpdated(
        chatId: Long,
        notificationSettings: TdApi.ChatNotificationSettings,
    ) {
        chatNotificationSettingsCache[chatId] = notificationSettings
        val existingChat = chatMap[chatId]
        val chatType = existingChat?.chatType ?: ChatType.DIRECT
        val isMuted = isNotificationSettingsMuted(notificationSettings, chatType)
        persistChatMuted(chatId, isMuted)

        val isSoundMuted = !notificationSettings.useDefaultSound && notificationSettings.soundId == 0L
        persistChatSoundMuted(chatId, isSoundMuted)

        if (isMuted) {
            NotificationHelper.cancelMessageNotification(context, chatId)
        }
        synchronized(chatMap) {
            val existing = chatMap[chatId]
            if (existing != null) {
                chatMap[chatId] = existing.copy(isMuted = isMuted)
            }
        }
        publishChats()
    }

    fun handleScopeNotificationSettingsUpdated(
        scope: TdApi.NotificationSettingsScope,
        notificationSettings: TdApi.ScopeNotificationSettings,
    ) {
        val isScopeMuted = notificationSettings.muteFor > 0
        when (scope.constructor) {
            TdApi.NotificationSettingsScopePrivateChats.CONSTRUCTOR -> {
                scopePrivateChatsMuted = isScopeMuted
            }
            TdApi.NotificationSettingsScopeGroupChats.CONSTRUCTOR -> {
                scopeGroupChatsMuted = isScopeMuted
            }
            TdApi.NotificationSettingsScopeChannelChats.CONSTRUCTOR -> {
                scopeChannelChatsMuted = isScopeMuted
            }
        }
        synchronized(chatMap) {
            for ((key, chat) in chatMap) {
                val cached = chatNotificationSettingsCache[chat.id]
                if (cached != null && cached.useDefaultMuteFor) {
                    val newMuted = isNotificationSettingsMuted(cached, chat.chatType)
                    persistChatMuted(chat.id, newMuted)
                    if (newMuted) {
                        NotificationHelper.cancelMessageNotification(context, chat.id)
                    }
                    if (chat.isMuted != newMuted) {
                        chatMap[key] = chat.copy(isMuted = newMuted)
                    }
                }
            }
        }
        publishChats()
    }

    fun loadScopeNotificationSettings() {
        val client = tdClient() ?: return
        client.send(TdApi.GetScopeNotificationSettings(TdApi.NotificationSettingsScopePrivateChats())) { obj ->
            if (obj is TdApi.ScopeNotificationSettings) {
                handleScopeNotificationSettingsUpdated(TdApi.NotificationSettingsScopePrivateChats(), obj)
            }
        }
        client.send(TdApi.GetScopeNotificationSettings(TdApi.NotificationSettingsScopeGroupChats())) { obj ->
            if (obj is TdApi.ScopeNotificationSettings) {
                handleScopeNotificationSettingsUpdated(TdApi.NotificationSettingsScopeGroupChats(), obj)
            }
        }
        client.send(TdApi.GetScopeNotificationSettings(TdApi.NotificationSettingsScopeChannelChats())) { obj ->
            if (obj is TdApi.ScopeNotificationSettings) {
                handleScopeNotificationSettingsUpdated(TdApi.NotificationSettingsScopeChannelChats(), obj)
            }
        }
    }

    fun toggleChatMute(
        chatId: Long,
        currentMuted: Boolean,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val client = tdClient()
        if (client == null) {
            onResult?.invoke(currentMuted)
            return
        }
        val newMuted = !currentMuted
        val muteFor = if (newMuted) TelegramManager.DEFAULT_MUTE_DURATION_SECONDS else 0
        setChatNotificationMute(chatId, muteFor, onResult)
    }

    fun setChatNotificationMute(
        chatId: Long,
        muteForSeconds: Int,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        setChatNotificationSettings(
            chatId = chatId,
            muteForSeconds = muteForSeconds,
            isSoundMuted = isChatSoundMuted(chatId),
            customSoundUri = getChatSoundUri(chatId),
            onResult = onResult,
        )
    }

    fun setChatNotificationSettings(
        chatId: Long,
        muteForSeconds: Int,
        isSoundMuted: Boolean = false,
        customSoundUri: String? = null,
        soundId: Long = if (isSoundMuted) 0L else 1L,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val client = tdClient()
        val previousMuted = isChatMuted(chatId)
        if (client == null) {
            reportOperationError("TDLib is not initialized")
            onResult?.invoke(previousMuted)
            return
        }
        val isMuted = muteForSeconds > 0
        persistChatMuted(chatId, isMuted)
        persistChatSoundMuted(chatId, isSoundMuted)
        persistChatSoundUri(chatId, customSoundUri)

        if (isMuted) {
            NotificationHelper.cancelMessageNotification(context, chatId)
        }
        synchronized(chatMap) {
            val existing = chatMap[chatId]
            if (existing != null) chatMap[chatId] = existing.copy(isMuted = isMuted)
        }
        publishChats()
        val currentSettings = chatNotificationSettingsCache[chatId]
        val settings =
            TdApi.ChatNotificationSettings().apply {
                if (currentSettings != null) {
                    this.useDefaultShowPreview = currentSettings.useDefaultShowPreview
                    this.showPreview = currentSettings.showPreview
                    this.useDefaultMuteStories = currentSettings.useDefaultMuteStories
                    this.muteStories = currentSettings.muteStories
                    this.useDefaultDisablePinnedMessageNotifications = currentSettings.useDefaultDisablePinnedMessageNotifications
                    this.disablePinnedMessageNotifications = currentSettings.disablePinnedMessageNotifications
                    this.useDefaultDisableMentionNotifications = currentSettings.useDefaultDisableMentionNotifications
                    this.disableMentionNotifications = currentSettings.disableMentionNotifications
                } else {
                    this.useDefaultSound = true
                    this.useDefaultShowPreview = true
                    this.useDefaultMuteStories = true
                    this.useDefaultDisablePinnedMessageNotifications = true
                    this.useDefaultDisableMentionNotifications = true
                }
                this.useDefaultMuteFor = false
                this.muteFor = muteForSeconds

                if (isSoundMuted) {
                    this.useDefaultSound = false
                    this.soundId = 0L
                } else {
                    this.useDefaultSound = (soundId == 0L && currentSettings?.useDefaultSound != false && customSoundUri == null)
                    this.soundId = if (soundId != 0L) soundId else (currentSettings?.soundId ?: 1L)
                }
            }
        chatNotificationSettingsCache[chatId] = settings
        val req = TdApi.SetChatNotificationSettings(chatId, settings)
        client.send(req) { obj ->
            val success = obj is TdApi.Ok
            if (!success) {
                val revertedMuted = previousMuted
                persistChatMuted(chatId, revertedMuted)
                scope.launch(Dispatchers.Main) {
                    synchronized(chatMap) {
                        val existing = chatMap[chatId]
                        if (existing != null) {
                            chatMap[chatId] = existing.copy(isMuted = revertedMuted)
                        }
                    }
                    publishChats()
                    onResult?.invoke(revertedMuted)
                }
            } else {
                scope.launch(Dispatchers.Main) {
                    onResult?.invoke(isMuted)
                }
            }
        }
    }
}
