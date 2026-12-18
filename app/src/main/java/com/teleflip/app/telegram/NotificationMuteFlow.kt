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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class NotificationExceptionChat(
    val chatId: Long,
    val title: String,
    val isMuted: Boolean,
    val isSoundMuted: Boolean = false,
    val hasCustomSound: Boolean = false,
)

private fun chatTypeForScope(scopeType: TdApi.NotificationSettingsScope): ChatType =
    when (scopeType.constructor) {
        TdApi.NotificationSettingsScopeGroupChats.CONSTRUCTOR -> ChatType.GROUP
        TdApi.NotificationSettingsScopeChannelChats.CONSTRUCTOR -> ChatType.CHANNEL
        else -> ChatType.DIRECT
    }

private fun hasCustomNotificationSound(
    soundUri: String?,
    settings: TdApi.ChatNotificationSettings?,
): Boolean = !soundUri.isNullOrBlank() || (settings != null && !settings.useDefaultSound && settings.soundId != 0L)

private fun fetchMissingExceptions(
    client: Client,
    scope: CoroutineScope,
    chatIds: LongArray,
    resolved: Array<NotificationExceptionChat?>,
    missingIndices: List<Int>,
    buildFetched: (Long, TdApi.Chat?) -> NotificationExceptionChat,
    onResult: (List<NotificationExceptionChat>, String?) -> Unit,
) {
    val remaining = AtomicInteger(missingIndices.size)
    missingIndices.forEach { index ->
        val chatId = chatIds[index]
        client.send(TdApi.GetChat(chatId)) { chatObj ->
            resolved[index] = buildFetched(chatId, chatObj as? TdApi.Chat)
            if (remaining.decrementAndGet() == 0) {
                scope.launch(Dispatchers.Main) {
                    onResult(resolved.filterNotNull(), null)
                }
            }
        }
    }
}

private fun clearPersistedNotificationPreferences(
    prefs: SharedPreferences,
    mutedChatsKey: String,
    mutedSoundChatsKey: String,
    soundUriPrefix: String,
    scopeMutedKeys: List<String>,
    scopePreviewKeys: List<String>,
) {
    val editor = prefs.edit() ?: return
    editor.remove(mutedChatsKey)
    editor.remove(mutedSoundChatsKey)
    val allKeys =
        try {
            prefs.all?.keys?.toList().orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
    allKeys.filter { it.startsWith(soundUriPrefix) }.forEach { editor.remove(it) }
    scopeMutedKeys.forEach { editor.putBoolean(it, false) }
    scopePreviewKeys.forEach { editor.putBoolean(it, true) }
    editor.apply()
}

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
@Suppress("LongParameterList")
class NotificationMuteFlow(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val chatNotificationSettingsCache: BoundedCache<Long, TdApi.ChatNotificationSettings>,
    private val mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    private val mutateAllChats: ((ChatModel) -> ChatModel) -> Boolean,
    private val reportOperationError: (String) -> Unit,
) {
    var scopePrivateChatsMuted = false
    var scopeGroupChatsMuted = false
    var scopeChannelChatsMuted = false
    var scopePrivateChatsShowPreview = true
    var scopeGroupChatsShowPreview = true
    var scopeChannelChatsShowPreview = true
    private val scopeSettingsCache = ConcurrentHashMap<Int, TdApi.ScopeNotificationSettings>()
    private val prefMutedChatsKey = "teleflip_muted_chat_ids"
    private val prefMutedSoundChatsKey = "teleflip_muted_sound_chat_ids"
    private val prefChatSoundUriPrefix = "teleflip_chat_sound_uri_"
    private val prefScopePrivateMutedKey = "teleflip_scope_private_muted"
    private val prefScopeGroupMutedKey = "teleflip_scope_group_muted"
    private val prefScopeChannelMutedKey = "teleflip_scope_channel_muted"
    private val prefScopePrivateShowPreviewKey = "teleflip_scope_private_show_preview"
    private val prefScopeGroupShowPreviewKey = "teleflip_scope_group_show_preview"
    private val prefScopeChannelShowPreviewKey = "teleflip_scope_channel_show_preview"

    init {
        loadPersistedScopeSettings()
    }

    private fun readPersistedBoolean(
        key: String,
        defaultValue: Boolean,
    ): Boolean =
        try {
            if (prefs.contains(key)) prefs.getBoolean(key, defaultValue) else defaultValue
        } catch (_: Exception) {
            defaultValue
        }

    private fun loadPersistedScopeSettings() {
        scopePrivateChatsMuted = readPersistedBoolean(prefScopePrivateMutedKey, false)
        scopeGroupChatsMuted = readPersistedBoolean(prefScopeGroupMutedKey, false)
        scopeChannelChatsMuted = readPersistedBoolean(prefScopeChannelMutedKey, false)
        scopePrivateChatsShowPreview = readPersistedBoolean(prefScopePrivateShowPreviewKey, true)
        scopeGroupChatsShowPreview = readPersistedBoolean(prefScopeGroupShowPreviewKey, true)
        scopeChannelChatsShowPreview = readPersistedBoolean(prefScopeChannelShowPreviewKey, true)
    }

    private fun persistScopeFlags(
        scopeType: TdApi.NotificationSettingsScope,
        isMuted: Boolean,
        showPreview: Boolean,
    ) {
        val (mutedKey, previewKey) =
            when (scopeType.constructor) {
                TdApi.NotificationSettingsScopePrivateChats.CONSTRUCTOR ->
                    prefScopePrivateMutedKey to prefScopePrivateShowPreviewKey
                TdApi.NotificationSettingsScopeGroupChats.CONSTRUCTOR ->
                    prefScopeGroupMutedKey to prefScopeGroupShowPreviewKey
                TdApi.NotificationSettingsScopeChannelChats.CONSTRUCTOR ->
                    prefScopeChannelMutedKey to prefScopeChannelShowPreviewKey
                else -> return
            }
        prefs.edit()
            ?.putBoolean(mutedKey, isMuted)
            ?.putBoolean(previewKey, showPreview)
            ?.apply()
    }

    private fun copyScopeSettings(source: TdApi.ScopeNotificationSettings): TdApi.ScopeNotificationSettings =
        TdApi.ScopeNotificationSettings(
            source.muteFor,
            source.soundId,
            source.showPreview,
            source.useDefaultMuteStories,
            source.muteStories,
            source.storySoundId,
            source.showStoryPoster,
            source.disablePinnedMessageNotifications,
            source.disableMentionNotifications,
        )

    fun isScopeMuted(scopeType: TdApi.NotificationSettingsScope): Boolean =
        when (scopeType.constructor) {
            TdApi.NotificationSettingsScopePrivateChats.CONSTRUCTOR -> scopePrivateChatsMuted
            TdApi.NotificationSettingsScopeGroupChats.CONSTRUCTOR -> scopeGroupChatsMuted
            TdApi.NotificationSettingsScopeChannelChats.CONSTRUCTOR -> scopeChannelChatsMuted
            else -> false
        }

    fun isScopeShowPreview(scopeType: TdApi.NotificationSettingsScope): Boolean =
        when (scopeType.constructor) {
            TdApi.NotificationSettingsScopePrivateChats.CONSTRUCTOR -> scopePrivateChatsShowPreview
            TdApi.NotificationSettingsScopeGroupChats.CONSTRUCTOR -> scopeGroupChatsShowPreview
            TdApi.NotificationSettingsScopeChannelChats.CONSTRUCTOR -> scopeChannelChatsShowPreview
            else -> true
        }

    fun isScopeShowPreview(chatType: ChatType): Boolean =
        when (chatType) {
            ChatType.DIRECT, ChatType.BOT -> scopePrivateChatsShowPreview
            ChatType.GROUP -> scopeGroupChatsShowPreview
            ChatType.CHANNEL -> scopeChannelChatsShowPreview
        }

    fun getScopeNotificationSettings(scopeType: TdApi.NotificationSettingsScope): TdApi.ScopeNotificationSettings {
        val cached = scopeSettingsCache[scopeType.constructor]
        if (cached != null) {
            return copyScopeSettings(cached)
        }
        return TdApi.ScopeNotificationSettings().apply {
            muteFor = if (isScopeMuted(scopeType)) TelegramManager.DEFAULT_MUTE_DURATION_SECONDS else 0
            showPreview = isScopeShowPreview(scopeType)
        }
    }

    fun isNotificationSettingsShowPreview(
        settings: TdApi.ChatNotificationSettings?,
        chatType: ChatType = ChatType.DIRECT,
    ): Boolean {
        if (settings != null && !settings.useDefaultShowPreview) {
            return settings.showPreview
        }
        return isScopeShowPreview(chatType)
    }

    fun shouldShowChatPreview(chatId: Long): Boolean {
        val chatType = chatMap[chatId]?.chatType ?: ChatType.DIRECT
        val settings = chatNotificationSettingsCache[chatId]
        return isNotificationSettingsShowPreview(settings, chatType)
    }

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
        mutateChat(chatId) { it.copy(isMuted = isMuted) }
    }

    private fun applyScopeNotificationSettings(
        scopeType: TdApi.NotificationSettingsScope,
        notificationSettings: TdApi.ScopeNotificationSettings,
        cacheEntry: TdApi.ScopeNotificationSettings? = copyScopeSettings(notificationSettings),
    ) {
        if (cacheEntry != null) {
            scopeSettingsCache[scopeType.constructor] = cacheEntry
        } else {
            scopeSettingsCache.remove(scopeType.constructor)
        }
        val isScopeMuted = notificationSettings.muteFor > 0
        val showPreview = notificationSettings.showPreview
        when (scopeType.constructor) {
            TdApi.NotificationSettingsScopePrivateChats.CONSTRUCTOR -> {
                scopePrivateChatsMuted = isScopeMuted
                scopePrivateChatsShowPreview = showPreview
            }
            TdApi.NotificationSettingsScopeGroupChats.CONSTRUCTOR -> {
                scopeGroupChatsMuted = isScopeMuted
                scopeGroupChatsShowPreview = showPreview
            }
            TdApi.NotificationSettingsScopeChannelChats.CONSTRUCTOR -> {
                scopeChannelChatsMuted = isScopeMuted
                scopeChannelChatsShowPreview = showPreview
            }
        }
        persistScopeFlags(scopeType, isScopeMuted, showPreview)
        mutateAllChats { chat ->
            val cached = chatNotificationSettingsCache[chat.id]
            if (cached != null && cached.useDefaultMuteFor) {
                val newMuted = isNotificationSettingsMuted(cached, chat.chatType)
                persistChatMuted(chat.id, newMuted)
                if (newMuted) {
                    NotificationHelper.cancelMessageNotification(context, chat.id)
                }
                if (chat.isMuted != newMuted) {
                    chat.copy(isMuted = newMuted)
                } else {
                    chat
                }
            } else {
                chat
            }
        }
    }

    fun handleScopeNotificationSettingsUpdated(
        scope: TdApi.NotificationSettingsScope,
        notificationSettings: TdApi.ScopeNotificationSettings,
    ) {
        applyScopeNotificationSettings(scope, notificationSettings)
    }

    fun setScopeNotificationSettings(
        scopeType: TdApi.NotificationSettingsScope,
        muteFor: Int,
        showPreview: Boolean,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val client = tdClient()
        if (client == null) {
            val errMsg = "TDLib is not initialized"
            reportOperationError(errMsg)
            onResult?.invoke(false, errMsg)
            return
        }
        val previousCached = scopeSettingsCache[scopeType.constructor]?.let { copyScopeSettings(it) }
        val previousEffective = previousCached ?: getScopeNotificationSettings(scopeType)
        val newSettings =
            TdApi.ScopeNotificationSettings(
                muteFor,
                previousEffective.soundId,
                showPreview,
                previousEffective.useDefaultMuteStories,
                previousEffective.muteStories,
                previousEffective.storySoundId,
                previousEffective.showStoryPoster,
                previousEffective.disablePinnedMessageNotifications,
                previousEffective.disableMentionNotifications,
            )
        applyScopeNotificationSettings(scopeType, newSettings)
        val req = TdApi.SetScopeNotificationSettings(scopeType, newSettings)
        client.send(req) { obj ->
            if (obj is TdApi.Ok) {
                if (onResult != null) {
                    scope.launch(Dispatchers.Main) {
                        onResult(true, null)
                    }
                }
            } else {
                val errMsg =
                    (obj as? TdApi.Error)?.message?.takeIf { it.isNotBlank() }
                        ?: "Failed to update notification settings"
                applyScopeNotificationSettings(
                    scopeType = scopeType,
                    notificationSettings = previousEffective,
                    cacheEntry = previousCached,
                )
                reportOperationError(errMsg)
                if (onResult != null) {
                    scope.launch(Dispatchers.Main) {
                        onResult(false, errMsg)
                    }
                }
            }
        }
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

    fun getChatNotificationSettingsExceptions(
        scopeType: TdApi.NotificationSettingsScope,
        compareSound: Boolean = true,
        onResult: (List<NotificationExceptionChat>, String?) -> Unit,
    ) {
        val client = tdClient()
        if (client == null) {
            val errMsg = "TDLib is not initialized"
            reportOperationError(errMsg)
            onResult(emptyList(), errMsg)
            return
        }
        client.send(TdApi.GetChatNotificationSettingsExceptions(scopeType, compareSound)) { obj ->
            if (obj !is TdApi.Chats) {
                val errMsg =
                    (obj as? TdApi.Error)?.message?.takeIf { it.isNotBlank() }
                        ?: "Failed to load notification exceptions"
                reportOperationError(errMsg)
                scope.launch(Dispatchers.Main) {
                    onResult(emptyList(), errMsg)
                }
                return@send
            }
            val chatIds = obj.chatIds ?: LongArray(0)
            if (chatIds.isEmpty()) {
                scope.launch(Dispatchers.Main) {
                    onResult(emptyList(), null)
                }
                return@send
            }
            resolveNotificationExceptions(client, scopeType, chatIds, onResult)
        }
    }

    private fun resolveNotificationExceptions(
        client: Client,
        scopeType: TdApi.NotificationSettingsScope,
        chatIds: LongArray,
        onResult: (List<NotificationExceptionChat>, String?) -> Unit,
    ) {
        val resolved = arrayOfNulls<NotificationExceptionChat>(chatIds.size)
        val missingIndices = mutableListOf<Int>()
        chatIds.forEachIndexed { index, chatId ->
            val cachedChat = chatMap[chatId]
            if (cachedChat != null) {
                resolved[index] = buildCachedException(chatId, cachedChat.title)
            } else {
                missingIndices.add(index)
            }
        }
        if (missingIndices.isEmpty()) {
            scope.launch(Dispatchers.Main) { onResult(resolved.filterNotNull(), null) }
            return
        }
        val fallbackType = chatTypeForScope(scopeType)
        fetchMissingExceptions(
            client = client,
            scope = scope,
            chatIds = chatIds,
            resolved = resolved,
            missingIndices = missingIndices,
            buildFetched = { chatId, chat -> buildFetchedException(chatId, chat, fallbackType) },
            onResult = onResult,
        )
    }

    private fun buildCachedException(
        chatId: Long,
        rawTitle: String,
    ): NotificationExceptionChat =
        NotificationExceptionChat(
            chatId = chatId,
            title = rawTitle.ifBlank { "Chat $chatId" },
            isMuted = isChatMuted(chatId),
            isSoundMuted = isChatSoundMuted(chatId),
            hasCustomSound = hasCustomNotificationSound(getChatSoundUri(chatId), chatNotificationSettingsCache[chatId]),
        )

    private fun buildFetchedException(
        chatId: Long,
        chat: TdApi.Chat?,
        fallbackType: ChatType,
    ): NotificationExceptionChat {
        if (chat == null) return buildCachedException(chatId, "")
        val settings = chat.notificationSettings?.also { chatNotificationSettingsCache[chatId] = it }
        val isMuted = if (settings != null) isNotificationSettingsMuted(settings, fallbackType) else isChatMuted(chatId)
        val isSoundMuted =
            (settings != null && !settings.useDefaultSound && settings.soundId == 0L) ||
                getPersistedMutedSoundChatIds().contains(chatId.toString())
        return NotificationExceptionChat(
            chatId = chatId,
            title = chat.title?.takeIf { it.isNotBlank() } ?: "Chat $chatId",
            isMuted = isMuted,
            isSoundMuted = isSoundMuted,
            hasCustomSound = hasCustomNotificationSound(getChatSoundUri(chatId), settings),
        )
    }

    fun resetAllNotificationSettings(onResult: ((Boolean, String?) -> Unit)? = null) {
        val client = tdClient()
        if (client == null) {
            val errMsg = "TDLib is not initialized"
            reportOperationError(errMsg)
            onResult?.invoke(false, errMsg)
            return
        }
        client.send(TdApi.ResetAllNotificationSettings()) { obj ->
            if (obj is TdApi.Ok) {
                clearLocalNotificationSettings()
                loadScopeNotificationSettings()
                onResult?.let { cb -> scope.launch(Dispatchers.Main) { cb(true, null) } }
            } else {
                val errMsg =
                    (obj as? TdApi.Error)?.message?.takeIf { it.isNotBlank() }
                        ?: "Failed to reset notification settings"
                reportOperationError(errMsg)
                onResult?.let { cb -> scope.launch(Dispatchers.Main) { cb(false, errMsg) } }
            }
        }
    }

    private fun clearLocalNotificationSettings() {
        chatNotificationSettingsCache.clear()
        scopeSettingsCache.clear()
        scopePrivateChatsMuted = false
        scopeGroupChatsMuted = false
        scopeChannelChatsMuted = false
        scopePrivateChatsShowPreview = true
        scopeGroupChatsShowPreview = true
        scopeChannelChatsShowPreview = true
        clearPersistedNotificationPreferences(
            prefs = prefs,
            mutedChatsKey = prefMutedChatsKey,
            mutedSoundChatsKey = prefMutedSoundChatsKey,
            soundUriPrefix = prefChatSoundUriPrefix,
            scopeMutedKeys = listOf(prefScopePrivateMutedKey, prefScopeGroupMutedKey, prefScopeChannelMutedKey),
            scopePreviewKeys = listOf(prefScopePrivateShowPreviewKey, prefScopeGroupShowPreviewKey, prefScopeChannelShowPreviewKey),
        )
        mutateAllChats { chat -> if (chat.isMuted) chat.copy(isMuted = false) else chat }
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
        mutateChat(chatId) { it.copy(isMuted = isMuted) }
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
                    mutateChat(chatId) { it.copy(isMuted = revertedMuted) }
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
