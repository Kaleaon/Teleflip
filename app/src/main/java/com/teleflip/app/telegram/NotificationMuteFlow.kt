package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import com.teleflip.app.model.AccountSlotPolicy
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.CustomSoundLabel
import com.teleflip.app.model.CustomStorySoundLabel
import com.teleflip.app.model.MentionNotificationsLabel
import com.teleflip.app.model.MuteDurationLabel
import com.teleflip.app.model.MutedStoriesLabel
import com.teleflip.app.model.PinnedNotificationsLabel
import com.teleflip.app.model.PreviewHiddenLabel
import com.teleflip.app.model.StoryPosterHiddenLabel
import com.teleflip.app.notifications.NotificationHelper
import com.teleflip.app.notifications.deleteAllCustomChannels
import com.teleflip.app.storage.AccountSlots
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.util.concurrent.ConcurrentHashMap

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

private fun matchesScope(
    scopeType: TdApi.NotificationSettingsScope,
    chatType: ChatType,
): Boolean =
    when (scopeType.constructor) {
        TdApi.NotificationSettingsScopePrivateChats.CONSTRUCTOR ->
            chatType == ChatType.DIRECT || chatType == ChatType.BOT
        TdApi.NotificationSettingsScopeGroupChats.CONSTRUCTOR ->
            chatType == ChatType.GROUP
        TdApi.NotificationSettingsScopeChannelChats.CONSTRUCTOR ->
            chatType == ChatType.CHANNEL
        else -> false
    }

private fun hasCustomNotificationSound(
    soundUri: String?,
    settings: TdApi.ChatNotificationSettings?,
): Boolean = !soundUri.isNullOrBlank() || (settings != null && !settings.useDefaultSound && settings.soundId != 0L)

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

private fun buildUpdatedScopeSettings(
    previousEffective: TdApi.ScopeNotificationSettings,
    muteFor: Int,
    showPreview: Boolean,
    disablePinnedMessageNotifications: Boolean?,
    disableMentionNotifications: Boolean?,
    isSoundMuted: Boolean?,
): TdApi.ScopeNotificationSettings {
    val resolvedSoundId =
        when (isSoundMuted) {
            true -> 0L
            false -> if (previousEffective.soundId != 0L) previousEffective.soundId else 1L
            null -> previousEffective.soundId
        }
    return TdApi.ScopeNotificationSettings(
        muteFor,
        resolvedSoundId,
        showPreview,
        previousEffective.useDefaultMuteStories,
        previousEffective.muteStories,
        previousEffective.storySoundId,
        previousEffective.showStoryPoster,
        disablePinnedMessageNotifications ?: previousEffective.disablePinnedMessageNotifications,
        disableMentionNotifications ?: previousEffective.disableMentionNotifications,
    )
}

/**
 * Chat notification mute/sound persistence and scope settings,
 * extracted verbatim from TelegramManager (CODE-01 slice 75).
 * TelegramManager keeps delegating stubs for every entry point;
 * context, prefs, the coroutine scope, TDLib client lookup, the
 * shared chat map and settings cache, chat-list publishing, and
 * operation-error reporting arrive as seams so behaviour is
 * unchanged. In-memory caching, debounced writes, per-account
 * isolation, and legacy migration live in [NotificationMuteStore].
 */
@Suppress("LongParameterList")
class NotificationMuteFlow(
    private val context: Context,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    internal val chatMap: MutableMap<Long, ChatModel>,
    internal val chatNotificationSettingsCache: BoundedCache<Long, TdApi.ChatNotificationSettings>,
    private val mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    private val mutateAllChats: ((ChatModel) -> ChatModel) -> Boolean,
    private val reportOperationError: (String) -> Unit,
    mutePrefsProvider: (Int) -> SharedPreferences = { slot ->
        context.getSharedPreferences(AccountSlotPolicy.mutePrefsName(slot), Context.MODE_PRIVATE)
    },
    activeSlotProvider: () -> Int = { AccountSlots.activeSlot(context) },
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    flushDebounceMs: Long = NotificationMuteStore.DEFAULT_FLUSH_DEBOUNCE_MS,
    private val pendingChats: MutableMap<Long, ChatModel>? = null,
    private val maxConcurrentChatFetches: Int = ChatHydration.DEFAULT_MAX_CONCURRENCY,
) {
    internal val store =
        NotificationMuteStore(
            context = context,
            legacyPrefs = prefs,
            scope = scope,
            mutePrefsProvider = mutePrefsProvider,
            activeSlotProvider = activeSlotProvider,
            ioDispatcher = ioDispatcher,
            flushDebounceMs = flushDebounceMs,
        )

    internal val extraPrefs = NotificationExtraPrefsStore(context, mutePrefsProvider, activeSlotProvider)

    var scopePrivateChatsMuted: Boolean
        get() = store.scopePrivateChatsMuted
        set(value) {
            store.scopePrivateChatsMuted = value
        }

    var scopeGroupChatsMuted: Boolean
        get() = store.scopeGroupChatsMuted
        set(value) {
            store.scopeGroupChatsMuted = value
        }

    var scopeChannelChatsMuted: Boolean
        get() = store.scopeChannelChatsMuted
        set(value) {
            store.scopeChannelChatsMuted = value
        }

    var scopePrivateChatsShowPreview: Boolean
        get() = store.scopePrivateChatsShowPreview
        set(value) {
            store.scopePrivateChatsShowPreview = value
        }

    var scopeGroupChatsShowPreview: Boolean
        get() = store.scopeGroupChatsShowPreview
        set(value) {
            store.scopeGroupChatsShowPreview = value
        }

    var scopeChannelChatsShowPreview: Boolean
        get() = store.scopeChannelChatsShowPreview
        set(value) {
            store.scopeChannelChatsShowPreview = value
        }

    internal val scopeSettingsCache = ConcurrentHashMap<Int, TdApi.ScopeNotificationSettings>()

    fun flushPendingWrites() = store.flushPendingWrites()

    fun onAccountSlotSwitched(newSlot: Int) {
        scopeSettingsCache.clear()
        store.switchToSlot(newSlot)
        extraPrefs.switchToSlot(newSlot)
    }

    fun clearSlotOnLogout(loggedOutSlot: Int) {
        scopeSettingsCache.clear()
        store.clearSlotOnLogout(loggedOutSlot)
    }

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
            soundId = if (extraPrefs.isScopeSoundMuted(scopeType)) 0L else 1L
            showPreview = isScopeShowPreview(scopeType)
            disablePinnedMessageNotifications = extraPrefs.isScopeDisablePinnedMessages(scopeType)
            disableMentionNotifications = extraPrefs.isScopeDisableMentions(scopeType)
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

    fun isPersistedChatMuted(chatId: Long): Boolean = store.isPersistedChatMuted(chatId)

    fun getPersistedMutedChatIds(): MutableSet<String> = store.getPersistedMutedChatIds()

    fun persistChatMuted(
        chatId: Long,
        isMuted: Boolean,
    ) = store.persistChatMuted(chatId, isMuted, immediate = false)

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
        return store.isPersistedChatMuted(chatId)
    }

    fun getPersistedMutedSoundChatIds(): MutableSet<String> = store.getPersistedMutedSoundChatIds()

    fun persistChatSoundMuted(
        chatId: Long,
        isMuted: Boolean,
    ) = store.persistChatSoundMuted(chatId, isMuted, immediate = false)

    fun isChatSoundMuted(chatId: Long): Boolean {
        val settings = chatNotificationSettingsCache[chatId]
        if (settings != null) {
            if (!settings.useDefaultSound && settings.soundId == 0L) {
                return true
            }
        }
        return store.isPersistedChatSoundMuted(chatId)
    }

    fun getChatSoundUri(chatId: Long): String? = store.getChatSoundUri(chatId)

    fun persistChatSoundUri(
        chatId: Long,
        uri: String?,
    ) = store.persistChatSoundUri(chatId, uri, immediate = false)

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
        val mentionAlertsOff = MentionNotificationsLabel.isOff(notificationSettings)
        val pinnedAlertsOff = PinnedNotificationsLabel.isOff(notificationSettings)
        val storiesMuted = MutedStoriesLabel.isMuted(notificationSettings)
        val previewHidden = PreviewHiddenLabel.isHidden(notificationSettings)
        val storyPosterHidden = StoryPosterHiddenLabel.isHidden(notificationSettings)
        val hasCustomStorySound = CustomStorySoundLabel.isCustom(notificationSettings)
        val hasCustomSound = CustomSoundLabel.isCustom(notificationSettings)
        val muteUntilEpochSeconds = MuteDurationLabel.untilEpochSeconds(notificationSettings)
        mutateChat(chatId) {
            val secondaryChanged =
                hasNotificationSecondaryChange(
                    it,
                    mentionAlertsOff,
                    pinnedAlertsOff,
                    storiesMuted,
                    previewHidden,
                    storyPosterHidden,
                    hasCustomStorySound,
                    hasCustomSound,
                    muteUntilEpochSeconds,
                )
            if (it.isMuted == isMuted && !secondaryChanged) {
                it
            } else {
                val updatedSecondary =
                    if (secondaryChanged) {
                        (it.secondaryMetadata ?: com.teleflip.app.model.ChatSecondaryMetadata.EMPTY).copy(
                            mentionAlertsOff = mentionAlertsOff,
                            pinnedAlertsOff = pinnedAlertsOff,
                            storiesMuted = storiesMuted,
                            previewHidden = previewHidden,
                            storyPosterHidden = storyPosterHidden,
                            hasCustomStorySound = hasCustomStorySound,
                            hasCustomSound = hasCustomSound,
                            muteUntilEpochSeconds = muteUntilEpochSeconds,
                        ).orNullIfEmpty()
                    } else {
                        it.secondaryMetadata
                    }
                it.copy(
                    isMuted = isMuted,
                    secondaryMetadata = updatedSecondary,
                )
            }
        }
    }

    @Suppress("LongParameterList")
    private fun hasNotificationSecondaryChange(
        chat: ChatModel,
        mentionAlertsOff: Boolean,
        pinnedAlertsOff: Boolean,
        storiesMuted: Boolean,
        previewHidden: Boolean,
        storyPosterHidden: Boolean,
        hasCustomStorySound: Boolean,
        hasCustomSound: Boolean,
        muteUntilEpochSeconds: Long,
    ): Boolean =
        chat.mentionAlertsOff != mentionAlertsOff ||
            chat.pinnedAlertsOff != pinnedAlertsOff ||
            chat.storiesMuted != storiesMuted ||
            chat.previewHidden != previewHidden ||
            chat.storyPosterHidden != storyPosterHidden ||
            chat.hasCustomStorySound != hasCustomStorySound ||
            chat.hasCustomSound != hasCustomSound ||
            chat.muteUntilEpochSeconds != muteUntilEpochSeconds

    private fun applyScopeNotificationSettings(
        scopeType: TdApi.NotificationSettingsScope,
        notificationSettings: TdApi.ScopeNotificationSettings,
        cacheEntry: TdApi.ScopeNotificationSettings? = copyScopeSettings(notificationSettings),
        immediate: Boolean = false,
    ) {
        if (cacheEntry != null) {
            scopeSettingsCache[scopeType.constructor] = cacheEntry
        } else {
            scopeSettingsCache.remove(scopeType.constructor)
        }
        val isScopeMuted = notificationSettings.muteFor > 0
        val showPreview = notificationSettings.showPreview
        store.setScopeFlags(scopeType, isScopeMuted, showPreview, immediate = false)
        if (notificationSettings.disablePinnedMessageNotifications != extraPrefs.isScopeDisablePinnedMessages(scopeType)) {
            extraPrefs.setScopeDisablePinnedMessages(scopeType, notificationSettings.disablePinnedMessageNotifications)
        }
        if (notificationSettings.disableMentionNotifications != extraPrefs.isScopeDisableMentions(scopeType)) {
            extraPrefs.setScopeDisableMentions(scopeType, notificationSettings.disableMentionNotifications)
        }
        mutateAllChats { chat ->
            if (!matchesScope(scopeType, chat.chatType)) {
                return@mutateAllChats chat
            }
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
        if (immediate) {
            store.flushPendingWrites()
        }
    }

    fun handleScopeNotificationSettingsUpdated(
        scope: TdApi.NotificationSettingsScope,
        notificationSettings: TdApi.ScopeNotificationSettings,
    ) {
        applyScopeNotificationSettings(scope, notificationSettings, immediate = false)
    }

    fun setScopeNotificationSettings(
        scopeType: TdApi.NotificationSettingsScope,
        muteFor: Int,
        showPreview: Boolean,
        disablePinnedMessageNotifications: Boolean? = null,
        disableMentionNotifications: Boolean? = null,
        isSoundMuted: Boolean? = null,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val client = tdClient()
        if (client == null) {
            reportOperationError("TDLib is not initialized")
            onResult?.invoke(false, TelegramCallbackErrors.notInitialized("NotificationMuteFlow.setScopeNotificationSettings"))
            return
        }
        val previousCached = scopeSettingsCache[scopeType.constructor]?.let { copyScopeSettings(it) }
        val previousEffective = previousCached ?: getScopeNotificationSettings(scopeType)
        val previousSoundMuted = extraPrefs.isScopeSoundMuted(scopeType)
        val newSettings =
            buildUpdatedScopeSettings(
                previousEffective = previousEffective,
                muteFor = muteFor,
                showPreview = showPreview,
                disablePinnedMessageNotifications = disablePinnedMessageNotifications,
                disableMentionNotifications = disableMentionNotifications,
                isSoundMuted = isSoundMuted,
            )
        if (isSoundMuted != null) {
            extraPrefs.setScopeSoundMuted(scopeType, isSoundMuted)
        }
        applyScopeNotificationSettings(scopeType, newSettings, immediate = true)
        val req = TdApi.SetScopeNotificationSettings(scopeType, newSettings)
        client.send(req) { obj ->
            if (obj is TdApi.Ok) {
                onResult?.let { cb -> scope.launch(Dispatchers.Main) { cb(true, null) } }
            } else {
                val errMsg =
                    (obj as? TdApi.Error)?.message?.takeIf { it.isNotBlank() }
                        ?: "Failed to update notification settings"
                if (isSoundMuted != null) {
                    extraPrefs.setScopeSoundMuted(scopeType, previousSoundMuted)
                }
                applyScopeNotificationSettings(
                    scopeType = scopeType,
                    notificationSettings = previousEffective,
                    cacheEntry = previousCached,
                    immediate = true,
                )
                reportOperationError(errMsg)
                onResult?.let { cb -> scope.launch(Dispatchers.Main) { cb(false, errMsg) } }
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
            reportOperationError("TDLib is not initialized")
            onResult(emptyList(), TelegramCallbackErrors.notInitialized("NotificationMuteFlow.getChatNotificationSettingsExceptions"))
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
            val cachedChat = pendingChats?.let { synchronized(it) { it[chatId] } } ?: chatMap[chatId]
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
            chatIds = chatIds,
            resolved = resolved,
            missingIndices = missingIndices,
            fallbackType = fallbackType,
            onResult = onResult,
        )
    }

    private fun fetchMissingExceptions(
        client: Client,
        chatIds: LongArray,
        resolved: Array<NotificationExceptionChat?>,
        missingIndices: List<Int>,
        fallbackType: ChatType,
        onResult: (List<NotificationExceptionChat>, String?) -> Unit,
    ) {
        val missingIds = missingIndices.map { chatIds[it] }
        scope.launch(Dispatchers.Main) {
            val fetched =
                ChatHydration.hydrateChats(
                    chatIds = missingIds,
                    maxConcurrency = maxConcurrentChatFetches,
                ) { chatId ->
                    ChatHydration.fetchChat(client, chatId)
                }
            missingIndices.forEach { index ->
                val chatId = chatIds[index]
                resolved[index] = buildFetchedException(chatId, fetched[chatId], fallbackType)
            }
            onResult(resolved.filterNotNull(), null)
        }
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
                store.isPersistedChatSoundMuted(chatId)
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
            reportOperationError("TDLib is not initialized")
            onResult?.invoke(false, TelegramCallbackErrors.notInitialized("NotificationMuteFlow.resetAllNotificationSettings"))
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
        store.clearActiveSlotPreferences()
        NotificationHelper.deleteAllCustomChannels(context)
        mutateAllChats { chat -> if (chat.isMuted) chat.copy(isMuted = false) else chat }
    }

    fun toggleChatMute(
        chatId: Long,
        currentMuted: Boolean,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        if (tdClient() == null) {
            onResult?.invoke(currentMuted)
            return
        }
        val muteFor = if (!currentMuted) TelegramManager.DEFAULT_MUTE_DURATION_SECONDS else 0
        setChatNotificationMute(chatId, muteFor, onResult)
    }

    fun setChatNotificationMute(
        chatId: Long,
        muteForSeconds: Int,
        onResult: ((Boolean) -> Unit)? = null,
    ) = setChatNotificationSettings(
        chatId = chatId,
        muteForSeconds = muteForSeconds,
        isSoundMuted = isChatSoundMuted(chatId),
        customSoundUri = getChatSoundUri(chatId),
        onResult = onResult,
    )

    fun setChatsNotificationMute(
        chatIds: Collection<Long>,
        muteForSeconds: Int,
        onResult: ((succeeded: Int, failed: Int) -> Unit)? = null,
    ) = applyBatchChatMute(chatIds, muteForSeconds, ::setChatNotificationMute, onResult)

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
        store.flushPendingWrites()

        if (isMuted) {
            NotificationHelper.cancelMessageNotification(context, chatId)
        }
        mutateChat(chatId) { it.copy(isMuted = isMuted) }
        val settings =
            buildUpdatedChatNotificationSettings(
                currentSettings = chatNotificationSettingsCache[chatId],
                muteForSeconds = muteForSeconds,
                isSoundMuted = isSoundMuted,
                customSoundUri = customSoundUri,
                soundId = soundId,
            )
        chatNotificationSettingsCache[chatId] = settings
        val req = TdApi.SetChatNotificationSettings(chatId, settings)
        client.send(req) { obj ->
            handleNotificationSettingsResult(
                success = obj is TdApi.Ok,
                chatId = chatId,
                isMuted = isMuted,
                previousMuted = previousMuted,
                store = store,
                scope = scope,
                mutateChat = mutateChat,
                onResult = onResult,
            )
        }
    }
}

private fun applyBatchChatMute(
    chatIds: Collection<Long>,
    muteForSeconds: Int,
    setChatMute: (Long, Int, ((Boolean) -> Unit)?) -> Unit,
    onResult: ((succeeded: Int, failed: Int) -> Unit)?,
) {
    val uniqueIds = chatIds.distinct()
    if (uniqueIds.isEmpty()) {
        onResult?.invoke(0, 0)
        return
    }
    val targetMuted = muteForSeconds > 0
    val remaining = java.util.concurrent.atomic.AtomicInteger(uniqueIds.size)
    val succeeded = java.util.concurrent.atomic.AtomicInteger(0)
    val failed = java.util.concurrent.atomic.AtomicInteger(0)
    uniqueIds.forEach { chatId ->
        setChatMute(chatId, muteForSeconds) { isNowMuted ->
            if (isNowMuted == targetMuted) {
                succeeded.incrementAndGet()
            } else {
                failed.incrementAndGet()
            }
            if (remaining.decrementAndGet() == 0) {
                onResult?.invoke(succeeded.get(), failed.get())
            }
        }
    }
}

@Suppress("LongParameterList")
private fun handleNotificationSettingsResult(
    success: Boolean,
    chatId: Long,
    isMuted: Boolean,
    previousMuted: Boolean,
    store: NotificationMuteStore,
    scope: CoroutineScope,
    mutateChat: (Long, (ChatModel) -> ChatModel) -> Boolean,
    onResult: ((Boolean) -> Unit)?,
) {
    if (!success) {
        store.persistChatMuted(chatId, previousMuted, immediate = true)
        scope.launch(Dispatchers.Main) {
            mutateChat(chatId) { it.copy(isMuted = previousMuted) }
            onResult?.invoke(previousMuted)
        }
    } else {
        scope.launch(Dispatchers.Main) {
            onResult?.invoke(isMuted)
        }
    }
}

private fun buildUpdatedChatNotificationSettings(
    currentSettings: TdApi.ChatNotificationSettings?,
    muteForSeconds: Int,
    isSoundMuted: Boolean,
    customSoundUri: String?,
    soundId: Long,
): TdApi.ChatNotificationSettings =
    TdApi.ChatNotificationSettings().apply {
        if (currentSettings != null) {
            this.useDefaultShowPreview = currentSettings.useDefaultShowPreview
            this.showPreview = currentSettings.showPreview
            this.useDefaultMuteStories = currentSettings.useDefaultMuteStories
            this.muteStories = currentSettings.muteStories
            this.useDefaultStorySound = currentSettings.useDefaultStorySound
            this.storySoundId = currentSettings.storySoundId
            this.useDefaultShowStoryPoster = currentSettings.useDefaultShowStoryPoster
            this.showStoryPoster = currentSettings.showStoryPoster
            this.useDefaultDisablePinnedMessageNotifications = currentSettings.useDefaultDisablePinnedMessageNotifications
            this.disablePinnedMessageNotifications = currentSettings.disablePinnedMessageNotifications
            this.useDefaultDisableMentionNotifications = currentSettings.useDefaultDisableMentionNotifications
            this.disableMentionNotifications = currentSettings.disableMentionNotifications
        } else {
            this.useDefaultSound = true
            this.useDefaultShowPreview = true
            this.useDefaultMuteStories = true
            this.useDefaultStorySound = true
            this.useDefaultShowStoryPoster = true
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
