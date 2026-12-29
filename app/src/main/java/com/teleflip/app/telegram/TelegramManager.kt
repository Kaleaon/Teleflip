package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import android.database.ContentObserver
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import android.util.Log
import com.teleflip.app.calls.AndroidCallAudioSession
import com.teleflip.app.calls.AndroidCallTonePlayer
import com.teleflip.app.calls.CallAudioSession
import com.teleflip.app.calls.CallLogPage
import com.teleflip.app.calls.CallTonePlayer
import com.teleflip.app.calls.CallTransport
import com.teleflip.app.calls.NtgCallTransport
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.AvailableMessageSender
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.BoundedSet
import com.teleflip.app.model.CallAudioRoute
import com.teleflip.app.model.ChatAdminPinRights
import com.teleflip.app.model.ChatEventLogPolicy
import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatListTarget
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatProfile
import com.teleflip.app.model.ChatThemeOption
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ConnectedWebsiteModel
import com.teleflip.app.model.ContactModel
import com.teleflip.app.model.FolderUnreadCount
import com.teleflip.app.model.ForumTopicModel
import com.teleflip.app.model.GiveawayBoostPolicy
import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.GroupMembersPage
import com.teleflip.app.model.InviteLinkPolicy
import com.teleflip.app.model.InvoicePaymentPolicy
import com.teleflip.app.model.JoinRequestPolicy
import com.teleflip.app.model.LinkPreviewSummary
import com.teleflip.app.model.ListLoadOutcome
import com.teleflip.app.model.LiveMessageRetentionPolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MemoryTrimPolicy
import com.teleflip.app.model.MessageEffectPickerPolicy
import com.teleflip.app.model.MessageFormatting
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSearchResult
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.PaidMediaItem
import com.teleflip.app.model.PaidReactorSummary
import com.teleflip.app.model.PersonalChatOption
import com.teleflip.app.model.PinnedBannerPolicy
import com.teleflip.app.model.PinnedMessagePreview
import com.teleflip.app.model.PollOption
import com.teleflip.app.model.ProfileBirthdate
import com.teleflip.app.model.ProxyItem
import com.teleflip.app.model.ProxyType
import com.teleflip.app.model.ReportChatPolicy
import com.teleflip.app.model.SavedGifItem
import com.teleflip.app.model.SearchFilterPolicy
import com.teleflip.app.model.SearchOutcome
import com.teleflip.app.model.SessionModel
import com.teleflip.app.model.SharedMediaPolicy
import com.teleflip.app.model.SlowModeState
import com.teleflip.app.model.StickerItem
import com.teleflip.app.model.StickerSetModel
import com.teleflip.app.model.UserProfileModel
import com.teleflip.app.model.WallpaperOption
import com.teleflip.app.notifications.NotificationHelper
import com.teleflip.app.notifications.cancelMissedCallNotifications
import com.teleflip.app.storage.ChatCacheStore
import com.teleflip.app.storage.ChatExportOptions
import com.teleflip.app.storage.ChatExportProgress
import com.teleflip.app.storage.StagedUploadCachePruner
import com.teleflip.app.storage.StorageManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch

sealed class AuthState {
    object Initial : AuthState()

    object WaitParameters : AuthState()

    data class WaitPhoneNumber(
        val errorMessage: String? = null,
        val initialPhoneNumber: String = "",
    ) : AuthState()

    data class WaitOtherDeviceConfirmation(val link: String = "", val errorMessage: String? = null) : AuthState()

    data class WaitCode(
        val info: String = "",
        val errorMessage: String? = null,
        val phoneNumber: String = "",
        val deliveryMethod: String = "",
        val nextDeliveryMethod: String? = null,
        val timeoutSeconds: Int = 0,
        val resendAvailableAtMs: Long = 0L,
        val isAlphanumeric: Boolean = false,
    ) : AuthState()

    data class WaitEmailAddress(
        val errorMessage: String? = null,
    ) : AuthState()

    data class WaitEmailCode(
        val emailAddressPattern: String = "",
        val codeLength: Int = 0,
        val errorMessage: String? = null,
    ) : AuthState()

    data class WaitPassword(
        val hint: String = "",
        val hasRecoveryEmailAddress: Boolean = false,
        val recoveryEmailAddressPattern: String = "",
        val errorMessage: String? = null,
    ) : AuthState()

    data class WaitPasswordRecoveryCode(
        val recoveryEmailPattern: String = "",
        val errorMessage: String? = null,
    ) : AuthState()

    data class WaitRegistration(
        val termsOfServiceText: String = "",
        val minUserAge: Int = 0,
        val showTermsPopup: Boolean = false,
        val errorMessage: String? = null,
    ) : AuthState()

    object Ready : AuthState()

    data class Error(val message: String) : AuthState()
}

class TelegramManager(
    paramContext: Context,
    private val transportFactory: (Context) -> CallTransport = { NtgCallTransport(it) },
    private val audioFactory: (Context) -> CallAudioSession = { AndroidCallAudioSession(it) },
    private val callTaskDispatcher: kotlinx.coroutines.CoroutineDispatcher? = null,
    private val tonePlayerFactory: (Context) -> CallTonePlayer = { AndroidCallTonePlayer(it) },
    private val chatCacheStoreFactory: (Context, Int) -> ChatCacheStore = { ctx, slot ->
        val base = StorageManager.getCacheDirectory(ctx)
        val subdir = com.teleflip.app.model.AccountSlotPolicy.chatCacheDirName(slot)
        ChatCacheStore(if (subdir == null) base else java.io.File(base, subdir)) {
            StorageManager.canWriteChatCache(ctx, base)
        }
    },
    private val protocolProvider: () -> TdApi.CallProtocol = { NtgCallTransport.supportedProtocol() },
) : Client.ResultHandler {
    private val context: Context = paramContext.applicationContext ?: paramContext
    private val tag = "TelegramManager"
    private val scope =
        CoroutineScope(
            SupervisorJob() + Dispatchers.IO +
                com.teleflip.app.report.CoroutineFailureHandler.handler("TelegramManager"),
        )
    private val prefs: SharedPreferences = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)
    private val managerSettingsFlow = ManagerSettingsFlow(context, prefs)
    private val clockFormatCache = ClockFormatCache(readIs24Hour = { DateFormat.is24HourFormat(context) })

    @Volatile
    private var clockFormatObserver: ContentObserver? = null

    private val _connectionState = MutableStateFlow("Offline")
    val connectionState: StateFlow<String> = _connectionState.asStateFlow()

    private val _failoverStatus = MutableStateFlow<String?>(null)
    val failoverStatus: StateFlow<String?> = _failoverStatus.asStateFlow()

    fun setFailoverStatus(status: String?) {
        _failoverStatus.value = status
    }

    private val _authState = MutableStateFlow<AuthState>(AuthState.Initial)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    internal val chatMap = java.util.Collections.synchronizedMap(LinkedHashMap<Long, ChatModel>())
    internal val fileReferenceIndex = FileReferenceIndex()

    private val _chats = MutableStateFlow<List<ChatModel>>(emptyList())
    val chats: StateFlow<List<ChatModel>> = _chats.asStateFlow()

    // Stories (parity A2 step 2): poster state lives in StoriesFlow;
    // this getter is the render-ready unseen-first poster list.
    val storyPosters: StateFlow<List<StorySummary.PosterSummary>>
        get() = storiesFlow.storyPosters

    val savedMessagesTopics: StateFlow<List<com.teleflip.app.model.SavedMessagesTopicModel>>
        get() = savedMessagesFlow.topics

    val savedMessagesTopicCount: StateFlow<Int>
        get() = savedMessagesFlow.topicCount

    val savedMessagesTags: StateFlow<Map<Long, List<com.teleflip.app.model.SavedMessagesTagModel>>>
        get() = savedMessagesFlow.tagsByTopic

    val activeSavedMessagesFilter: StateFlow<com.teleflip.app.model.SavedMessagesFilter>
        get() = savedMessagesFlow.activeFilter

    val savedMessagesScopedMessages: StateFlow<List<MessageModel>>
        get() = savedMessagesFlow.scopedMessages

    private val _missedCallCount = MutableStateFlow(0)
    val missedCallCount: StateFlow<Int> = _missedCallCount.asStateFlow()
    private val missedNotifiedCallIds = BoundedSet<Int>(MISSED_CALL_NOTIFY_CACHE_LIMIT)

    fun clearMissedCallCount() {
        _missedCallCount.value = 0
        missedNotifiedCallIds.clear()
        NotificationHelper.cancelMissedCallNotifications(context)
    }

    private val _messages = MutableStateFlow<Map<Long, List<MessageModel>>>(emptyMap())
    val messages: StateFlow<Map<Long, List<MessageModel>>> = _messages.asStateFlow()
    private val recentMessageChatOrder = LinkedHashSet<Long>()

    // B3 step 2: Joe's own running live shares, as TDLib reports them
    // via UpdateActiveLiveLocationMessages. The UI reads this to offer
    // "Stop sharing" and to drive the once-a-minute position refresh.
    private val _activeLiveShares =
        MutableStateFlow<List<com.teleflip.app.model.ActiveLiveShare>>(emptyList())
    val activeLiveShares: StateFlow<List<com.teleflip.app.model.ActiveLiveShare>> =
        _activeLiveShares.asStateFlow()

    private val _activeGroupCall = MutableStateFlow<com.teleflip.app.model.ActiveGroupCall?>(null)
    val activeGroupCall: StateFlow<com.teleflip.app.model.ActiveGroupCall?> = _activeGroupCall.asStateFlow()

    private val _groupCallSummaries = MutableStateFlow<Map<Int, com.teleflip.app.model.GroupCallSummary>>(emptyMap())
    val groupCallSummaries: StateFlow<Map<Int, com.teleflip.app.model.GroupCallSummary>> = _groupCallSummaries.asStateFlow()

    // B5 chat wallpaper: each chat's current background, from
    // TdApi.Chat.background and UpdateChatBackground. A chat with no
    // entry (or a null background) paints the palette colour.
    val chatWallpapers: StateFlow<Map<Long, WallpaperOption>>
        get() = wallpaperThemeFlow.chatWallpapers

    // D2 per-chat emoji themes: the themes TDLib offers
    // (UpdateEmojiChatThemes) and each chat's current pick by emoji
    // name (TdApi.Chat.theme and UpdateChatTheme; a gift theme is
    // recorded as ChatThemePolicy.GIFT_THEME_MARKER).
    private val _emojiChatThemes = MutableStateFlow<List<ChatThemeOption>>(emptyList())
    val emojiChatThemes: StateFlow<List<ChatThemeOption>> = _emojiChatThemes.asStateFlow()
    val chatThemes: StateFlow<Map<Long, String>>
        get() = wallpaperThemeFlow.chatThemes

    // Live per-chat peer activity ("typing…", "Alice is recording
    // voice…") — state lives in ChatActionFlow (CODE-01 slice 70).
    val chatActions: StateFlow<Map<Long, String>>
        get() = chatActionFlow.chatActions
    internal var chatActionExpiryMs: Long
        get() = chatActionFlow.chatActionExpiryMs
        set(value) {
            chatActionFlow.chatActionExpiryMs = value
        }
    internal var chatActionThrottleMs: Long
        get() = chatActionFlow.chatActionThrottleMs
        set(value) {
            chatActionFlow.chatActionThrottleMs = value
        }
    internal var chatActionClockMs: () -> Long
        get() = chatActionFlow.chatActionClockMs
        set(value) {
            chatActionFlow.chatActionClockMs = value
        }

    // Heap slice 5 (Dec 12 OOM family): these id maps/sets were
    // unbounded ConcurrentHashMaps retained for the process life.
    // Every entry is re-derivable (chat updates re-record the
    // supergroup mapping; an evicted forum check just re-queries
    // GetSupergroup once), so both are LRU-bounded like the heap
    // slice 3 / perf round 2 caches.
    private val supergroupToChatIdMap = BoundedCache<Long, Long>(USER_SIDE_CACHE_LIMIT)

    // Supergroups already asked about forum state this session, so
    // addOrUpdateChat does not re-query GetSupergroup on every
    // chat refresh. UpdateSupergroup keeps the state current.
    private val forumCheckedSupergroups = BoundedSet<Long>(USER_SIDE_CACHE_LIMIT)

    // Basic-group counterparts (slice 349): id map
    // plus the once-per-session GetBasicGroup check
    // set, bounded the same way.
    private val basicGroupToChatIdMap = BoundedCache<Long, Long>(USER_SIDE_CACHE_LIMIT)
    private val checkedBasicGroups = BoundedSet<Long>(USER_SIDE_CACHE_LIMIT)

    // Presence / slow-mode state lives in PresenceFlow (CODE-01
    // slice 108); these stubs keep the original signatures. The
    // supergroup id maps above stay here (cache-bounds tests
    // reflect on them) and reach the flow as a seam.
    private fun applySupergroupForumState(supergroup: TdApi.Supergroup) = presenceFlow.applySupergroupForumState(supergroup)

    private fun applyBasicGroupState(basicGroup: TdApi.BasicGroup) = presenceFlow.applyBasicGroupState(basicGroup)

    private fun applyBasicGroupFullInfo(
        basicGroupId: Long,
        info: TdApi.BasicGroupFullInfo,
    ) = presenceFlow.applyBasicGroupFullInfo(basicGroupId, info)

    private fun applySecretChatState(secretChat: TdApi.SecretChat) = presenceFlow.applySecretChatState(secretChat)

    val slowModeStates: StateFlow<Map<Long, SlowModeState>>
        get() = presenceFlow.slowModeStates

    fun getChatIdForSupergroup(supergroupId: Long): Long = presenceFlow.getChatIdForSupergroup(supergroupId)

    fun getSlowModeState(chatId: Long): SlowModeState? = presenceFlow.getSlowModeState(chatId)

    fun getSlowModeRemainingSeconds(chatId: Long): Int = presenceFlow.getSlowModeRemainingSeconds(chatId)

    fun updateSlowModeCooldown(
        chatId: Long,
        seconds: Int,
    ) = presenceFlow.updateSlowModeCooldown(chatId, seconds)

    fun updateSlowModeStateFromSupergroupInfo(
        chatId: Long,
        delaySeconds: Int,
        expiresInSeconds: Double,
    ) = presenceFlow.updateSlowModeStateFromSupergroupInfo(chatId, delaySeconds, expiresInSeconds)

    private val _activeCall = MutableStateFlow<ActiveCall?>(null)
    val activeCall: StateFlow<ActiveCall?> = _activeCall.asStateFlow()

    val contacts: StateFlow<List<ContactModel>>
        get() = presenceFlow.contacts

    val userStatuses: StateFlow<Map<Long, TdApi.UserStatus>>
        get() = presenceFlow.userStatuses

    /** Last status TDLib reported for [userId], from live updates or the user cache. */
    fun getUserStatus(userId: Long): TdApi.UserStatus? = presenceFlow.getUserStatus(userId)

    /**
     * Apply a status TDLib reported for a user: keep the live map fresh and
     * refresh the contacts entry, so online / last-seen never goes stale
     * after the initial load.
     */
    fun applyUserStatus(
        userId: Long,
        status: TdApi.UserStatus?,
    ) = presenceFlow.applyUserStatus(userId, status)

    /** Ask TDLib for one user's fresh status; the result flows through [userStatuses]. */
    fun refreshUserStatus(userId: Long) = presenceFlow.refreshUserStatus(userId)

    var syncContactsEnabled: Boolean
        get() = prefs.getBoolean("pref_sync_contacts", true)
        set(value) {
            prefs.edit().putBoolean("pref_sync_contacts", value).apply()
            if (value && authState.value is AuthState.Ready) {
                syncContacts(force = true)
            }
        }

    /**
     * Id of the chat currently open on screen (0 = none). Mirrors the
     * TDLib open-chat state MainActivity drives via [openChat] /
     * [closeChat]: set when a conversation is rendered, cleared when
     * Joe leaves it or the app backgrounds. Joe-reported 1.0.7 bug
     * (e): a message notification must never post for this chat — a
     * TDLib replay on (re)connect would otherwise re-post the
     * notification for the chat Joe just opened from a tap.
     */
    @Volatile
    private var openChatId: Long = 0L

    @Volatile
    private var activeFolderId: Int? = null

    fun setActiveFolderId(folderId: Int?) {
        activeFolderId = folderId?.takeIf { it > 0 }
    }

    @androidx.annotation.VisibleForTesting
    internal fun getActiveFolderIdForTesting(): Int? = activeFolderId

    @androidx.annotation.VisibleForTesting
    internal fun getOpenChatIdForTesting(): Long = openChatId

    // Call subsystem lives in CallFlow (CODE-01 slice 113);
    // these stubs keep the original signatures. _activeCall and
    // the missed-call state above stay here (tests reflect on
    // _activeCall) and reach the flow as shared-state seams.
    val hasOngoingCall: Boolean get() = callFlow.hasOngoingCall || hasOngoingGroupCall

    val hasOngoingGroupCall: Boolean
        get() = groupCallFlowDelegate.isInitialized() && groupCallFlow.hasOngoingGroupCall

    val groupCalls: GroupCallFlow get() = groupCallFlow

    fun onCallAudioServiceStopped() {
        callFlow.onCallAudioServiceStopped()
        if (groupCallFlowDelegate.isInitialized()) {
            groupCallFlow.onCallAudioServiceStopped()
        }
    }

    val features = TelegramFeatures(::sendFeatureRequest, ::parseFormattedText)

    // C10 advanced bot buttons, own holder (TooManyFunctions).
    val botButtons = BotButtonFeatures(::sendFeatureRequest)

    // Generalized inline bot query engine shared by compose drawer and @gif picker.
    val inlineBots = InlineBotEngine(::sendFeatureRequest, ::requestFileDownload)

    // Feature ops live in FeatureOpsFlow (CODE-01 slice 133);
    // stubs keep the original signatures.
    private fun sendFeatureRequest(
        request: TdApi.Function<*>,
        done: (TdApi.Object) -> Unit,
    ) = featureOpsFlow.sendFeatureRequest(request, done)

    private val featureOpsFlow: FeatureOpsFlow by lazy {
        FeatureOpsFlow(
            tdClient = { tdClient },
            chatMap = chatMap,
            features = { features },
            mutateChat = { chatId, transform ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false, transform = transform)
            },
            messages = _messages,
        )
    }

    fun featureChat(chat: TdApi.Chat): ChatModel = cacheCreatedChat(chat)

    fun markChatUnread(
        chatId: Long,
        unread: Boolean,
        done: (Result<TdApi.Ok>) -> Unit,
    ) = featureOpsFlow.markChatUnread(chatId, unread, done)

    fun deleteSelectedMessages(
        chatId: Long,
        ids: LongArray,
        forEveryone: Boolean,
        done: (Result<TdApi.Ok>) -> Unit,
    ) = featureOpsFlow.deleteSelectedMessages(chatId, ids, forEveryone, done)

    // Heap slice 3 (Dec 12 OOM family): these lookup caches were
    // unbounded ConcurrentHashMaps — every user/chat TDLib ever
    // reported stayed resident for the process life. All entries
    // are re-fetchable from TDLib, so each cache is now LRU-bounded
    // (see BoundedCache). chatDrafts stays unbounded on purpose:
    // evicting it would silently lose a typed draft.
    val subscriberCache = BoundedCache<Long, Boolean>(USER_SIDE_CACHE_LIMIT)
    val userSubscriberCache get() = subscriberCache
    internal val userChatIndex = UserChatIndex(USER_SIDE_CACHE_LIMIT)
    val chatIdToUserId =
        BoundedCache<Long, Long>(
            maxEntries = USER_SIDE_CACHE_LIMIT,
            onEvict = { evictedChatId, evictedUserId ->
                userChatIndex.prune(evictedUserId, evictedChatId)
            },
        )
    val userPhoneCache = BoundedCache<Long, String>(USER_SIDE_CACHE_LIMIT)
    val userCache = BoundedCache<Long, TdApi.User>(USER_CACHE_LIMIT)
    val chatDrafts = java.util.concurrent.ConcurrentHashMap<Long, com.teleflip.app.model.ChatDraft>()
    val forumTopicsCache = BoundedCache<Long, List<ForumTopicModel>>(FORUM_TOPICS_CACHE_LIMIT)

    // Slice 5b: chatId -> user may manage topics there. Filled
    // when forum topics load; absent means unknown, and unknown
    // never blocks a send into a closed topic.
    private val forumManageRightsCache =
        BoundedCache<Long, Boolean>(FORUM_TOPICS_CACHE_LIMIT)
    private val forumDeleteRightsCache =
        BoundedCache<Long, Boolean>(FORUM_TOPICS_CACHE_LIMIT)
    private val pinnedPreviewCache = PinnedPreviewCache()
    private val chatAdminPinRightsCache =
        BoundedCache<Long, ChatAdminPinRights>(USER_SIDE_CACHE_LIMIT)

    // Message effects (B13): effectId -> (emoji, isPremium), resolved
    // via GetMessageEffect; pending guards duplicate lookups.
    private val messageEffectCache =
        BoundedCache<Long, Pair<String, Boolean>>(MESSAGE_EFFECT_CACHE_LIMIT)
    private val messageEffectPending =
        java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Long, Boolean>())

    // B13 slice 2 (send): text-usable effect ids from
    // UpdateAvailableMessageEffects, plus whether Joe's own account
    // is Premium (Premium effects refuse to send otherwise).
    private val _availableMessageEffectIds = MutableStateFlow<List<Long>>(emptyList())
    val availableMessageEffectIds: StateFlow<List<Long>> =
        _availableMessageEffectIds.asStateFlow()

    @Volatile
    var currentUserIsPremium: Boolean = false
        private set

    // Perf round 2 (Dec 12 2026): member lists are the biggest
    // retained values in the manager (a large group is thousands
    // of models) and both caches were unbounded — every group or
    // chat ever opened stayed resident. Re-fetchable from TDLib.
    val groupMembersCache = BoundedCache<Long, List<GroupMember>>(GROUP_MEMBERS_CACHE_LIMIT)
    val chatNotificationSettingsCache =
        BoundedCache<Long, TdApi.ChatNotificationSettings>(CHAT_SETTINGS_CACHE_LIMIT)
    var scopePrivateChatsMuted: Boolean
        get() = notificationMuteFlow.scopePrivateChatsMuted
        set(value) {
            notificationMuteFlow.scopePrivateChatsMuted = value
        }
    var scopeGroupChatsMuted: Boolean
        get() = notificationMuteFlow.scopeGroupChatsMuted
        set(value) {
            notificationMuteFlow.scopeGroupChatsMuted = value
        }
    var scopeChannelChatsMuted: Boolean
        get() = notificationMuteFlow.scopeChannelChatsMuted
        set(value) {
            notificationMuteFlow.scopeChannelChatsMuted = value
        }
    var scopePrivateChatsShowPreview: Boolean
        get() = notificationMuteFlow.scopePrivateChatsShowPreview
        set(value) {
            notificationMuteFlow.scopePrivateChatsShowPreview = value
        }
    var scopeGroupChatsShowPreview: Boolean
        get() = notificationMuteFlow.scopeGroupChatsShowPreview
        set(value) {
            notificationMuteFlow.scopeGroupChatsShowPreview = value
        }
    var scopeChannelChatsShowPreview: Boolean
        get() = notificationMuteFlow.scopeChannelChatsShowPreview
        set(value) {
            notificationMuteFlow.scopeChannelChatsShowPreview = value
        }
    val fileDownloadWaiters =
        java.util.concurrent.ConcurrentHashMap<Int, CopyOnWriteArrayList<CompletableDeferred<String?>>>()
    private val downloadProgressSizes = java.util.concurrent.ConcurrentHashMap<Int, Long>()

    private val _downloadProgress = MutableStateFlow<Map<Int, DownloadProgress>>(emptyMap())
    val downloadProgress: StateFlow<Map<Int, DownloadProgress>> = _downloadProgress.asStateFlow()

    // Downloads paused from the download manager (B8). This TDLib
    // build's LocalFile has no paused flag, so the manager tracks
    // the ids itself to keep their rows visible and resumable.
    private val pausedDownloadIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    private val lastProgressEmittedAtMs = java.util.concurrent.ConcurrentHashMap<Int, Long>()
    private val lastProgressEmittedPercent = java.util.concurrent.ConcurrentHashMap<Int, Int>()

    private val _chatFolders = MutableStateFlow<List<ChatFolderModel>>(emptyList())
    val chatFolders: StateFlow<List<ChatFolderModel>> = _chatFolders.asStateFlow()

    private val _folderChatIds = MutableStateFlow<Map<Int, List<Long>>>(emptyMap())
    val folderChatIds: StateFlow<Map<Int, List<Long>>> = _folderChatIds.asStateFlow()

    private val _folderUnreadCounts = MutableStateFlow<Map<Int, FolderUnreadCount>>(emptyMap())
    val folderUnreadCounts: StateFlow<Map<Int, FolderUnreadCount>> = _folderUnreadCounts.asStateFlow()

    @androidx.annotation.VisibleForTesting
    internal var mainChatListPosition: Int = 0

    private val folderLoadsInFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()

    private val _currentUser = MutableStateFlow<UserProfileModel?>(null)
    val currentUser: StateFlow<UserProfileModel?> = _currentUser.asStateFlow()

    private val networkTypeLock = Any()
    private var lastNetworkTypeClass: Class<out TdApi.NetworkType>? = null

    @Volatile
    private var activeTdClient: Client? = null
    private var tdClient: Client?
        get() = activeTdClient
        set(value) {
            synchronized(networkTypeLock) {
                if (activeTdClient !== value) {
                    activeTdClient = value
                    lastNetworkTypeClass = null
                }
            }
        }

    @androidx.annotation.VisibleForTesting
    internal fun setTdClientForTesting(client: Client?) {
        this.tdClient = client
    }

    @androidx.annotation.VisibleForTesting
    internal fun setChatsForTesting(chats: List<ChatModel>) {
        synchronized(chatMap) {
            chatMap.clear()
            chats.forEach { chatMap[it.id] = it }
        }
        fileReferenceIndex.replaceChats(chats)
        _chats.value = synchronized(chatMap) { chatMap.values.toList() }
    }

    @androidx.annotation.VisibleForTesting
    internal fun setMessagesForTesting(messages: Map<Long, List<MessageModel>>) {
        fileReferenceIndex.replaceMessages(messages)
        _messages.value = messages
    }

    @androidx.annotation.VisibleForTesting
    internal fun handleIncomingMessageForTesting(msg: TdApi.Message) {
        handleIncomingMessage(msg)
    }

    @androidx.annotation.VisibleForTesting
    internal fun handleMessagesListForTesting(msgs: Array<TdApi.Message>) {
        handleMessagesList(msgs)
    }

    @androidx.annotation.VisibleForTesting
    internal fun appendMessageForTesting(
        chatId: Long,
        message: MessageModel,
    ) {
        appendMessage(chatId, message)
    }

    @androidx.annotation.VisibleForTesting
    internal fun snapshotChatsForTesting() {
        chatCacheFlow.snapshotChats()
    }

    @androidx.annotation.VisibleForTesting
    internal fun snapshotMessagesForTesting() {
        chatCacheFlow.snapshotMessages()
    }

    @androidx.annotation.VisibleForTesting
    internal fun setActiveCallForTesting(call: ActiveCall?) {
        _activeCall.value = call
    }

    @androidx.annotation.VisibleForTesting
    internal fun setAuthStateForTesting(state: AuthState) {
        _authState.value = state
    }

    @androidx.annotation.VisibleForTesting
    internal fun setConnectionStateForTesting(state: String) {
        _connectionState.value = state
    }

    @androidx.annotation.VisibleForTesting
    internal fun setChatFoldersForTesting(folders: List<ChatFolderModel>) {
        _chatFolders.value = folders
    }

    @androidx.annotation.VisibleForTesting
    internal fun setFolderChatIdsForTesting(folderChats: Map<Int, List<Long>>) {
        _folderChatIds.value = folderChats
    }

    @androidx.annotation.VisibleForTesting
    internal fun setFolderUnreadCountsForTesting(counts: Map<Int, FolderUnreadCount>) {
        _folderUnreadCounts.value = counts
    }

    // Persistent chat cache (Joe-reported 1.0.7 bug (b)) lives in
    // ChatCacheFlow (CODE-01 slice 107); these stubs keep the
    // original signatures for Settings, start() and tests.
    var chatCacheSnapshotDelayMs: Long
        get() = chatCacheFlow.chatCacheSnapshotDelayMs
        set(value) {
            chatCacheFlow.chatCacheSnapshotDelayMs = value
            chatCacheFlow.chatListSnapshotDebounceMs = value
        }

    var chatListSnapshotDebounceMs: Long
        get() = chatCacheFlow.chatListSnapshotDebounceMs
        set(value) {
            chatCacheFlow.chatListSnapshotDebounceMs = value
        }

    var chatListSnapshotThrottleMs: Long
        get() = chatCacheFlow.chatListSnapshotThrottleMs
        set(value) {
            chatCacheFlow.chatListSnapshotThrottleMs = value
        }

    private fun activeChatCacheStore(): ChatCacheStore = chatCacheFlow.activeChatCacheStore()

    fun getChatCacheMaxBytes(): Long = chatCacheFlow.getChatCacheMaxBytes()

    fun setChatCacheMaxBytes(
        bytes: Long,
        onResult: (Long) -> Unit,
    ) = chatCacheFlow.setChatCacheMaxBytes(bytes, onResult)

    fun getChatCacheUsageBytes(onResult: (Long) -> Unit) = chatCacheFlow.getChatCacheUsageBytes(onResult)

    @androidx.annotation.VisibleForTesting
    internal fun restoreChatCache() = chatCacheFlow.restoreChatCache()

    @androidx.annotation.VisibleForTesting
    internal fun startChatCacheSnapshotCollectors() = chatCacheFlow.startChatCacheSnapshotCollectors()

    var chatBatchSize: Int = DEFAULT_CHAT_BATCH_SIZE

    companion object {
        const val DEFAULT_CHAT_BATCH_SIZE = 10

        /** Chats whose cached messages restore at startup (see restoreChatCache). */
        const val RESTORE_MESSAGE_CHAT_LIMIT = LiveMessageRetentionPolicy.MAX_RESIDENT_CHATS

        /** Cached messages restored per chat at startup (the tail). */
        const val RESTORE_MESSAGE_PER_CHAT_LIMIT = LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT

        /** Delay before the automatic contact sync after Ready. */
        const val AUTO_CONTACT_SYNC_DELAY_MS = 30_000L

        /** Full TdApi.User objects kept resident (heap slice 3). */
        const val USER_CACHE_LIMIT = 512

        /** Live presence entries kept resident (heap slice 3). */
        const val USER_STATUS_CACHE_LIMIT = 1024

        /** Per-chat wallpaper entries kept resident. */
        const val CHAT_WALLPAPER_CACHE_LIMIT = 128

        /** Per-chat emoji theme entries kept resident. */
        const val CHAT_THEME_CACHE_LIMIT = 128

        /** Per-chat slow-mode entries kept resident. */
        const val SLOW_MODE_STATE_CACHE_LIMIT = 128

        /** Premium/phone/chat-id side-cache entries (heap slice 3). */
        const val USER_SIDE_CACHE_LIMIT = 2048

        /** Forum chats whose topic lists stay resident (heap slice 3). */
        const val FORUM_TOPICS_CACHE_LIMIT = 128

        /** Groups whose member lists stay resident (perf round 2). */
        const val GROUP_MEMBERS_CACHE_LIMIT = 32

        /** Chats whose notification settings stay resident. */
        const val CHAT_SETTINGS_CACHE_LIMIT = 512

        /** Resolved message-effect labels kept resident. */
        const val MESSAGE_EFFECT_CACHE_LIMIT = 512

        /** Downloaded file id -> path resolutions kept resident. */
        const val DOWNLOADED_PATH_CACHE_LIMIT = 2048

        /** Reply-preview dedupe entries kept resident (heap slice 5). */
        const val REPLY_PREVIEW_CACHE_LIMIT = 2048

        /** Replaced (old -> new) message ids kept resident (heap slice 5). */
        const val REPLACED_MESSAGE_CACHE_LIMIT = 4096

        /** Poll message -> poll id entries kept resident (heap slice 5). */
        const val POLL_MESSAGE_CACHE_LIMIT = 1024

        /** Custom-emoji stickers kept resident (heap slice 6). */
        const val CUSTOM_EMOJI_CACHE_LIMIT = 512

        /** Chats whose pinned seed was requested (heap slice 6). */
        const val PINNED_SEED_CACHE_LIMIT = 2048

        /** Missed call ids already notified this session. */
        const val MISSED_CALL_NOTIFY_CACHE_LIMIT = 512

        /** Pending sender-name backfill user ids kept resident. */
        const val PENDING_SENDER_CACHE_LIMIT = 512
        const val DEFAULT_MUTE_DURATION_SECONDS = 31_536_000
        const val PREMIUM_BOT_USERNAME = "PremiumBot"

        fun isInsufficientStarsError(errorMessage: String?): Boolean = com.teleflip.app.model.StarsPaymentErrorMatcher.isInsufficientStarsError(errorMessage)

        // Stars payment-error classification lives in
        // PaymentsFlow's companion (CODE-01 slice 132); this stub
        // keeps the original signature and defaults.
        fun classifyStarsPaymentError(
            result: TdApi.Object?,
            requiredStars: Long = 0L,
            messageFormatter: ((rawError: String?, verificationUrl: String?) -> String)? = null,
        ): StarsPurchaseResult.Failure = PaymentsFlow.classifyStarsPaymentError(result, requiredStars, messageFormatter)

        @Volatile
        private var instance: TelegramManager? = null

        fun getInstance(context: Context): TelegramManager {
            return instance ?: synchronized(this) {
                instance ?: TelegramManager(context.applicationContext ?: context).also { instance = it }
            }
        }

        /** Non-allocating instance getter for memory-pressure callbacks such as `onTrimMemory`. */
        fun getInstanceOrNull(): TelegramManager? = instance

        @androidx.annotation.VisibleForTesting
        internal fun resetInstance() {
            val previous =
                synchronized(this) {
                    val current = instance
                    instance = null
                    current
                }
            previous?.unregisterClockFormatObserver()
        }

        @androidx.annotation.VisibleForTesting
        internal fun resetInstanceForTesting() {
            val previous =
                synchronized(this) {
                    val current = instance
                    instance = null
                    current
                }
            previous?.unregisterClockFormatObserver()
        }

        @androidx.annotation.VisibleForTesting
        internal fun setInstanceForTesting(manager: TelegramManager?) {
            synchronized(this) {
                instance = manager
            }
        }

        // Custom-emoji registry lives in CustomEmojiRegistry
        // (CODE-01 slice 138); these stubs keep the original
        // companion signatures.
        fun registerCustomEmojiSticker(
            key: String,
            item: StickerItem,
        ) = CustomEmojiRegistry.registerCustomEmojiSticker(key, item)

        fun getCustomEmojiSticker(key: String): StickerItem? = CustomEmojiRegistry.getCustomEmojiSticker(key)

        fun getCustomEmojiFilePath(key: String): String? = CustomEmojiRegistry.getCustomEmojiFilePath(key)
    }

    // Suspending TDLib query lives in TdQueryFlow (CODE-01
    // slice 137); this stub keeps the original signature.
    private suspend fun sendQuery(query: TdApi.Function<*>): TdApi.Object = tdQueryFlow.sendQuery(query)

    // Batch chat fetching lives in ChatBatchFlow (CODE-01 slice
    // 109); this stub keeps the original signature and default.
    fun dispatchChatBatches(
        chatIds: LongArray,
        batchSize: Int = chatBatchSize,
        skipKnown: Boolean = false,
    ) = chatBatchFlow.dispatchChatBatches(chatIds, batchSize, skipKnown)

    // Settings-backed properties (API credentials, keypad
    // timeout, background-push toggle) live in
    // ManagerSettingsFlow (CODE-01 slice 139); these stubs
    // keep the original signatures.
    var apiId: Int
        get() = managerSettingsFlow.apiId
        set(value) {
            managerSettingsFlow.apiId = value
        }

    var apiHash: String
        get() = managerSettingsFlow.apiHash
        set(value) {
            managerSettingsFlow.apiHash = value
        }

    var keypadTimeoutMs: Long
        get() = managerSettingsFlow.keypadTimeoutMs
        set(value) {
            managerSettingsFlow.keypadTimeoutMs = value
        }

    var undoTimeoutSeconds: Int
        get() = managerSettingsFlow.undoTimeoutSeconds
        set(value) {
            managerSettingsFlow.undoTimeoutSeconds = value
        }

    var backgroundPushEnabled: Boolean
        get() = managerSettingsFlow.backgroundPushEnabled
        set(value) {
            managerSettingsFlow.backgroundPushEnabled = value
        }

    var singleKeyShortcutsEnabled: Boolean
        get() = managerSettingsFlow.singleKeyShortcutsEnabled
        set(value) {
            managerSettingsFlow.singleKeyShortcutsEnabled = value
        }

    var translationTargetLanguage: String
        get() = managerSettingsFlow.translationTargetLanguage
        set(value) {
            managerSettingsFlow.translationTargetLanguage = value
        }

    fun resetTranslationTargetLanguageCache() {
        managerSettingsFlow.resetTranslationTargetLanguageCache()
    }

    init {
        if (instance == null) {
            instance = this
        }
        registerClockFormatObserver()
        try {
            System.loadLibrary("tdjni")
            Client.execute(TdApi.SetLogVerbosityLevel(1))
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "TDLib tdjni native library loaded successfully.")
        } catch (e: Throwable) {
            com.teleflip.app.report.AdbReporter.reportCrash(tag, e)
        }
    }

    private val clientLock = Any()

    @Volatile
    private var isStartingClient = false

    @Volatile
    private var isClosingClient = false

    @Volatile
    private var reconnectPending = false

    // SD-card session backup quiesce (parity A1): counted down when
    // AuthorizationStateClosed lands for a quiesce-initiated close.
    @Volatile
    private var quiesceLatch: CountDownLatch? = null

    // Client lifecycle lives in ClientLifecycleFlow
    // (CODE-01 slice 125); stubs keep the original signatures.
    fun start() = clientLifecycleFlow.start()

    fun stop() {
        synchronized(networkTypeLock) {
            lastNetworkTypeClass = null
        }
        clientLifecycleFlow.stop()
    }

    fun quiesceForSessionBackupBlocking(timeoutMs: Long): Boolean = clientLifecycleFlow.quiesceForSessionBackupBlocking(timeoutMs)

    fun restartAfterSessionBackup() = clientLifecycleFlow.restartAfterSessionBackup()

    fun retryConnection() = clientLifecycleFlow.retryConnection()

    // Account-slot switching + account-scoped reset live in
    // AccountSwitchFlow (CODE-01 slice 127); stubs keep the
    // original signatures (clearAccountScopedState is
    // reflection-invoked by TelegramManagerCacheBoundsTest).
    fun switchAccountSlot(
        slot: Int,
        onComplete: (Boolean, String) -> Unit,
    ) = accountSwitchFlow.switchAccountSlot(slot, onComplete)

    private fun clearAccountScopedState() = accountSwitchFlow.clearAccountScopedState()

    private val accountSwitchFlow: AccountSwitchFlow by lazy {
        AccountSwitchFlow(
            context = context,
            authState = _authState,
            chats = _chats,
            messages = _messages,
            currentUser = _currentUser,
            chatFolders = _chatFolders,
            folderChatIds = _folderChatIds,
            folderUnreadCounts = _folderUnreadCounts,
            activeLiveShares = _activeLiveShares,
            emojiChatThemes = _emojiChatThemes,
            downloadProgress = _downloadProgress,
            downloadProgressSizes = downloadProgressSizes,
            lastProgressEmittedAtMs = lastProgressEmittedAtMs,
            lastProgressEmittedPercent = lastProgressEmittedPercent,
            pausedDownloadIds = pausedDownloadIds,
            avatarDownloadsInFlight = avatarDownloadsInFlight,
            fileDownloadWaiters = fileDownloadWaiters,
            missedNotifiedCallIds = missedNotifiedCallIds,
            chatDrafts = chatDrafts,
            chatIdToUserId = chatIdToUserId,
            availableMessageEffectIds = _availableMessageEffectIds,
            chatMap = chatMap,
            pendingChats = pendingChats,
            folderLoadsInFlight = folderLoadsInFlight,
            userCache = userCache,
            userPhoneCache = userPhoneCache,
            subscriberCache = subscriberCache,
            forumTopicsCache = forumTopicsCache,
            forumManageRightsCache = forumManageRightsCache,
            forumDeleteRightsCache = forumDeleteRightsCache,
            messageEffectCache = messageEffectCache,
            messageEffectPending = messageEffectPending,
            groupMembersCache = groupMembersCache,
            chatNotificationSettingsCache = chatNotificationSettingsCache,
            supergroupToChatIdMap = supergroupToChatIdMap,
            forumCheckedSupergroups = forumCheckedSupergroups,
            downloadedFilePaths = downloadedFilePaths,
            clearCustomEmojiCache = { CustomEmojiRegistry.clear() },
            clearFileReferenceIndex = { fileReferenceIndex.clear() },
            clearUserChatIndex = { userChatIndex.clear() },
            lastReadOutboxIds = lastReadOutboxIds,
            replacedMessageIds = replacedMessageIds,
            pollMessageIds = pollMessageIds,
            pollTargetsByPollId = pollTargetsByPollId,
            recentMessageChatOrder = recentMessageChatOrder,
            setMainChatListPosition = { position -> mainChatListPosition = position },
            setCurrentUserIsPremium = { premium -> currentUserIsPremium = premium },
            clearCallSession = { clearCallSession() },
            retryConnection = { retryConnection() },
            clearDeadChatIds = { chatBatchFlow.clearDeadChatIds() },
            clearContactsAndUserStatuses = { presenceFlow.clearContactsAndUserStatuses() },
            clearStoryPosters = { storiesFlow.clearStoryPosters() },
            clearChatWallpapers = { wallpaperThemeFlow.clearChatWallpapers() },
            clearChatThemes = { wallpaperThemeFlow.clearChatThemes() },
            clearAllChatActions = { clearAllChatActions() },
            clearSlowModeStates = {
                presenceFlow.clearSlowModeStates()
                paidMessagePriceFlow.clear()
                _paidMessageSendError.value = null
            },
            clearRequestedReplyPreviews = { messageAppendFlow.clearRequestedReplyPreviews() },
            clearPinnedSeedRequested = {
                messageLoadFlow.clearPinnedSeedRequested()
                pinnedPreviewCache.clearAll()
                chatAdminPinRightsCache.clear()
            },
            clearPendingSenderRefs = { messageLoadFlow.clearPendingSenderRefs() },
            resetChatCacheSavedState = { chatCacheFlow.resetSavedState() },
            clearSavedMessages = { savedMessagesFlow.clear() },
            resetChatListLoadState = { chatLoadFlow.resetLoadState() },
            clearMessageLoadStates = { messageLoadFlow.clearMessageLoadStates() },
            resetNotificationMuteState = {
                notificationMuteFlow.onAccountSlotSwitched(
                    com.teleflip.app.storage.AccountSlots.activeSlot(context),
                )
            },
            resetFolderSyncState = {
                activeFolderId = null
                chatFoldersFlow.resetForAccountSwitch()
            },
        )
    }

    private val stateMappingFlow: StateMappingFlow by lazy {
        StateMappingFlow(
            tag = tag,
            connectionState = _connectionState,
            isProxyActive = { getEnabledProxy() != null || activeProxyId != 0 },
            lastPhoneNumber = { lastPhoneNumber },
            setLastPhoneNumber = { phone -> lastPhoneNumber = phone },
            onConnectionReady = { flushPendingAutoSaveSync() },
        )
    }

    private val clientLifecycleFlow: ClientLifecycleFlow by lazy {
        ClientLifecycleFlow(
            scope = scope,
            tag = tag,
            clientLock = clientLock,
            tdClient = { tdClient },
            setTdClient = { client -> tdClient = client },
            isStartingClient = { isStartingClient },
            setStartingClient = { value -> isStartingClient = value },
            isClosingClient = { isClosingClient },
            setClosingClient = { value -> isClosingClient = value },
            setReconnectPending = { value -> reconnectPending = value },
            quiesceLatch = { quiesceLatch },
            setQuiesceLatch = { latch -> quiesceLatch = latch },
            connectionState = _connectionState,
            resultHandler = this,
            restoreChatCache = { restoreChatCache() },
            startChatCacheSnapshotCollectors = { startChatCacheSnapshotCollectors() },
            applySavedProxy = { applySavedProxy() },
            clearCallSession = { clearCallSession() },
            clearAuthTimeoutSafeguard = { clearAuthTimeoutSafeguard() },
            setAuthQueryInProgress = { inProgress -> isAuthQueryInProgress = inProgress },
        )
    }

    private val authStateFlow: AuthStateFlow by lazy {
        AuthStateFlow(
            context = context,
            tag = tag,
            scope = scope,
            authState = _authState,
            tdClient = { tdClient },
            resultHandler = this,
            apiId = { apiId },
            apiHash = { apiHash },
            clearAuthTimeoutSafeguard = { clearAuthTimeoutSafeguard() },
            setAuthQueryInProgress = { inProgress -> isAuthQueryInProgress = inProgress },
            mapWaitCodeState = { codeInfo -> mapWaitCodeState(codeInfo) },
            loadChats = { limit -> loadChats(limit) },
            loadActiveStories = { loadActiveStories() },
            loadCurrentUser = { loadCurrentUser() },
            loadChatFolders = { loadChatFolders() },
            loadScopeNotificationSettings = { loadScopeNotificationSettings() },
            scheduleAutoContactSync = { scheduleAutoContactSync() },
            resumePendingDownloads = { resumePendingDownloads() },
            clearCallSession = { clearCallSession() },
            releaseClosedClient = {
                val shouldRestart: Boolean
                synchronized(clientLock) {
                    tdClient = null
                    isClosingClient = false
                    shouldRestart = reconnectPending
                    reconnectPending = false
                }
                quiesceLatch?.countDown()
                shouldRestart
            },
            start = { start() },
            fetchAutoDownloadPresets = { fetchAutoDownloadPresets() },
            fetchAutoSaveSettings = { fetchAutoSaveSettings() },
        )
    }

    private val autoDownloadSyncFlow: AutoDownloadSyncFlow by lazy {
        AutoDownloadSyncFlow(
            scope = scope,
            tdClient = { tdClient },
            isReady = { _authState.value is AuthState.Ready },
        )
    }

    private val autoSaveSyncFlow: AutoSaveSyncFlow by lazy {
        AutoSaveSyncFlow(
            scope = scope,
            tdClient = { tdClient },
            isReady = { _authState.value is AuthState.Ready },
            readLocalConfig = { com.teleflip.app.storage.StorageManager.getAutoSaveGalleryConfig(context) },
            applyRemoteConfig = { config ->
                com.teleflip.app.storage.StorageManager.setAutoSaveGalleryConfig(context, config, markPendingSync = false)
            },
            hasPendingSync = { com.teleflip.app.storage.StorageManager.hasPendingAutoSaveSync(context) },
            setPendingSync = { pending ->
                com.teleflip.app.storage.StorageManager.setPendingAutoSaveSync(context, pending)
            },
        )
    }

    private val authFlow =
        AuthFlow(
            scope = scope,
            context = context,
            tdClient = { tdClient },
            authState = _authState,
            connectionState = _connectionState,
            resultHandler = this,
            runAutoProxyFailover = { runAutoProxyFailover() },
            tag = tag,
        )

    val isAuthQueryInProgressFlow: StateFlow<Boolean> get() = authFlow.isAuthQueryInProgressFlow

    var isAuthQueryInProgress: Boolean
        get() = authFlow.isAuthQueryInProgress
        private set(value) {
            authFlow.isAuthQueryInProgress = value
        }

    private fun clearAuthTimeoutSafeguard() = authFlow.clearAuthTimeoutSafeguard()

    private var lastPhoneNumber: String
        get() = authFlow.lastPhoneNumber
        set(value) {
            authFlow.lastPhoneNumber = value
        }

    @androidx.annotation.VisibleForTesting
    internal fun setAuthQueryInProgressForTesting(inProgress: Boolean) {
        isAuthQueryInProgress = inProgress
    }

    fun sendPhoneNumber(
        phone: String,
        defaultCallingCode: String? = null,
    ) = authFlow.sendPhoneNumber(phone, defaultCallingCode)

    fun requestQrCodeLogin() = authFlow.requestQrCodeLogin()

    fun showPhoneNumberLogin() = authFlow.showPhoneNumberLogin()

    fun showPasswordLogin() = authFlow.showPasswordLogin()

    fun checkCode(code: String) = authFlow.checkCode(code)

    fun resendAuthenticationCode() = authFlow.resendAuthenticationCode()

    fun setAuthenticationEmailAddress(email: String) = authFlow.setAuthenticationEmailAddress(email)

    fun checkAuthenticationEmailCode(code: String) = authFlow.checkAuthenticationEmailCode(code)

    fun resendEmailAuthenticationCode() = authFlow.resendEmailAuthenticationCode()

    fun checkPassword(password: String) = authFlow.checkPassword(password)

    fun requestPasswordRecovery() = authFlow.requestPasswordRecovery()

    fun recoverPassword(code: String) = authFlow.recoverPassword(code)

    fun resetAccount() = authFlow.resetAccount()

    fun registerUser(
        firstName: String,
        lastName: String = "",
        disableNotification: Boolean = false,
    ) = authFlow.registerUser(firstName, lastName, disableNotification)

    // Send-options + Markdown parsing live in SendTextFlow
    // (CODE-01 slice 135); stubs keep signatures/defaults.
    // textEntityParserForTesting stays here (tests set it on
    // the manager) and reaches the flow as a provider seam.
    internal fun createSendOptions(
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        effectId: Long = 0L,
        paidMessageStarCount: Long = 0L,
    ): TdApi.MessageSendOptions = sendTextFlow.createSendOptions(disableNotification, schedulingState, effectId, paidMessageStarCount)

    @androidx.annotation.VisibleForTesting
    internal var textEntityParserForTesting: ((TdApi.ParseTextEntities) -> TdApi.Object?)? = null

    internal fun parseFormattedText(text: String): TdApi.FormattedText = sendTextFlow.parseFormattedText(text)

    private val sendTextFlow: SendTextFlow by lazy {
        SendTextFlow(
            tdClient = { tdClient },
            textEntityParserForTesting = { textEntityParserForTesting },
        )
    }

    @Suppress("LongParameterList")
    fun sendMessage(
        chatId: Long,
        text: String,
        replyToMessageId: Long = 0L,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        disableLinkPreview: Boolean = false,
        effectId: Long = 0L,
        entities: List<TdApi.TextEntity> = emptyList(),
        quoteText: String? = null,
        quotePosition: Int = 0,
        paidMessageStarCount: Long = 0L,
        onSendError: ((String) -> Unit)? = null,
    ) = messageSendFlow.sendMessage(
        chatId,
        text,
        replyToMessageId,
        disableNotification,
        schedulingState,
        disableLinkPreview,
        effectId,
        entities,
        quoteText,
        quotePosition,
        paidMessageStarCount,
        onSendError,
    )

    private val _paidMessageSendError = MutableStateFlow<PaidMessageSendError?>(null)
    val paidMessageSendError: StateFlow<PaidMessageSendError?> = _paidMessageSendError.asStateFlow()

    fun clearPaidMessageSendError() {
        _paidMessageSendError.value = null
    }

    val outgoingPaidMessageStarCounts: StateFlow<Map<Long, Long>>
        get() = paidMessagePriceFlow.outgoingPaidMessageStarCounts

    fun getOutgoingPaidMessageStarCount(chatId: Long): Long = paidMessagePriceFlow.getOutgoingPaidMessageStarCount(chatId)

    fun updateOutgoingPaidMessageStarCount(
        chatId: Long,
        starCount: Long,
    ) = paidMessagePriceFlow.updateOutgoingPaidMessageStarCount(chatId, starCount)

    fun refreshOutgoingPaidMessageStarCount(
        chatId: Long,
        forceRefresh: Boolean = false,
        onResult: ((Long) -> Unit)? = null,
    ) = paidMessagePriceFlow.refreshOutgoingPaidMessageStarCount(chatId, forceRefresh, onResult)

    private val _operationError = MutableStateFlow<String?>(null)
    val operationError: StateFlow<String?> = _operationError.asStateFlow()

    fun clearOperationError() {
        _operationError.value = null
    }

    private fun reportOperationError(message: String) {
        val slowModeMatch = Regex("""SLOWMODE_WAIT_(\d+)""", RegexOption.IGNORE_CASE).find(message)
        if (slowModeMatch != null) {
            Log.d(tag, "Suppressed operation error due to slow mode wait: $message")
            return
        }
        Log.e(tag, message)
        _operationError.value = com.teleflip.app.model.TdlibErrorPolicy.formatUserError(0, message)
    }

    private fun dispatchMessage(request: TdApi.SendMessage) = messageSendFlow.dispatchMessage(request)

    fun editMessageText(
        chatId: Long,
        messageId: Long,
        newText: String,
        onComplete: ((Boolean) -> Unit)? = null,
    ) = messageEditFlow.editMessageText(chatId, messageId, newText, onComplete)

    fun editMessageCaption(
        chatId: Long,
        messageId: Long,
        newCaption: String,
        onComplete: ((Boolean) -> Unit)? = null,
    ) = messageEditFlow.editMessageCaption(chatId, messageId, newCaption, onComplete)

    fun editMessageMedia(
        chatId: Long,
        messageId: Long,
        mediaType: MediaType,
        filePath: String,
        caption: String = "",
        hasSpoiler: Boolean = false,
        onComplete: ((Boolean, String?) -> Unit)? = null,
    ) = messageEditFlow.editMessageMedia(
        chatId = chatId,
        messageId = messageId,
        mediaType = mediaType,
        filePath = filePath,
        caption = caption,
        hasSpoiler = hasSpoiler,
        onComplete = onComplete,
    )

    val defaultReactionEmoji: StateFlow<String>
        get() = reactionsFlow.defaultReactionEmoji

    fun setDefaultReactionType(
        emoji: String,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) = reactionsFlow.setDefaultReactionType(emoji, onResult)

    fun toggleMessageReaction(
        chatId: Long,
        messageId: Long,
        emoji: String,
    ) = reactionsFlow.toggleMessageReaction(chatId, messageId, emoji)

    fun fetchAvailableReactions(
        chatId: Long,
        messageId: Long,
        rowSize: Int = ReactionMapper.AVAILABLE_REACTIONS_ROW_SIZE,
        onResult: (AvailableReactionsResult) -> Unit,
    ) = reactionsFlow.fetchAvailableReactions(chatId, messageId, rowSize, onResult)

    fun fetchMessageAddedReactions(
        chatId: Long,
        messageId: Long,
        reactionKey: String? = null,
        offset: String = "",
        limit: Int = ReactionMapper.ADDED_REACTIONS_PAGE_LIMIT,
        onResult: (AddedReactionsPage?) -> Unit,
    ) = reactionsFlow.fetchMessageAddedReactions(
        chatId,
        messageId,
        reactionKey,
        offset,
        limit,
        onResult,
    )

    fun addPaidMessageReaction(
        chatId: Long,
        messageId: Long,
        starCount: Long,
        type: PaidReactionSenderChoice,
        onResult: (Boolean, String?) -> Unit,
    ) = reactionsFlow.addPaidMessageReaction(chatId, messageId, starCount, type, onResult)

    fun setPaidMessageReactionType(
        chatId: Long,
        messageId: Long,
        type: PaidReactionSenderChoice,
        onResult: (Boolean, String?) -> Unit,
    ) = reactionsFlow.setPaidMessageReactionType(chatId, messageId, type, onResult)

    fun fetchAvailablePaidReactionSenders(
        chatId: Long,
        onResult: (List<PaidReactionSenderChoice.Chat>) -> Unit,
    ) = reactionsFlow.fetchAvailablePaidReactionSenders(chatId, onResult)

    fun resolvePaidReactorNames(
        reactors: List<PaidReactorSummary>,
        onResult: (List<PaidReactorSummary>) -> Unit,
    ) = reactionsFlow.resolvePaidReactorNames(reactors, onResult)

    fun toggleChatPin(
        chatId: Long,
        currentPinned: Boolean,
        chatList: ChatListTarget = ChatListTarget.Main,
        onResult: ((Boolean) -> Unit)? = null,
    ) = pinFlow.toggleChatPin(chatId, currentPinned, chatList, onResult)

    fun setPinnedChats(
        chatList: ChatListTarget,
        chatIds: List<Long>,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) = pinFlow.setPinnedChats(chatList, chatIds, onResult)

    fun setChatsPinned(
        chatIds: Collection<Long>,
        pin: Boolean,
        chatList: ChatListTarget = ChatListTarget.Main,
        onResult: (succeeded: Int, failed: Int, firstError: String?) -> Unit,
    ) = pinFlow.setChatsPinned(chatIds, pin, chatList, onResult)

    fun togglePinMessage(
        chatId: Long,
        messageId: Long,
        currentPinned: Boolean,
        disableNotification: Boolean = false,
        onResult: ((Boolean) -> Unit)? = null,
    ) = pinFlow.togglePinMessage(
        chatId,
        messageId,
        currentPinned,
        disableNotification,
        onResult,
    )

    fun unpinAllMessages(
        chatId: Long,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) = pinFlow.unpinAllMessages(chatId, onResult)

    fun getPinnedMessagePreview(
        chatId: Long,
        messageId: Long,
    ): PinnedMessagePreview? = pinnedPreviewCache.get(chatId, messageId)

    fun getChatSnapshot(chatId: Long): ChatModel? = synchronized(chatMap) { chatMap[chatId] }

    fun canUnpinAllMessages(chat: ChatModel): Boolean =
        PinnedBannerPolicy.canUnpinAll(
            chat = chat,
            isSavedMessages = isSavedMessagesChat(chat.id),
            adminRights = chatAdminPinRightsCache[chat.id],
        )

    @androidx.annotation.VisibleForTesting
    internal fun putPinnedMessagePreviewForTesting(
        chatId: Long,
        preview: PinnedMessagePreview,
    ) {
        pinnedPreviewCache.put(chatId, preview)
    }

    @androidx.annotation.VisibleForTesting
    internal fun setChatAdminPinRightsForTesting(
        chatId: Long,
        rights: ChatAdminPinRights,
    ) {
        chatAdminPinRightsCache[chatId] = rights
    }

    fun markChatAsRead(chatId: Long) = chatOpsFlow.markChatAsRead(chatId)

    fun markChatsAsRead(chatIds: Collection<Long>): Int = chatOpsFlow.markChatsAsRead(chatIds)

    fun markChatsAsUnread(chatIds: Collection<Long>): Int = chatOpsFlow.markChatsAsUnread(chatIds)

    fun saveChatDraft(
        chatId: Long,
        draftText: String,
        replyToMessageId: Long = 0L,
        quoteText: String? = null,
        quotePosition: Int = 0,
    ) = draftFlow.saveChatDraft(chatId, draftText, replyToMessageId, quoteText, quotePosition)

    fun handleChatDraftUpdated(
        chatId: Long,
        draft: com.teleflip.app.model.ChatDraft,
    ) = draftFlow.handleChatDraftUpdated(chatId, draft)

    fun handleChatDraftUpdated(
        chatId: Long,
        draftText: String,
    ) = draftFlow.handleChatDraftUpdated(chatId, draftText)

    fun getChatDraft(chatId: Long): String = draftFlow.getChatDraft(chatId)

    fun getChatDraftState(chatId: Long): com.teleflip.app.model.ChatDraft? = draftFlow.getChatDraftState(chatId)

    fun fetchMessage(
        chatId: Long,
        messageId: Long,
        onResult: (MessageModel?) -> Unit,
    ) {
        features.message(chatId, messageId) { result ->
            onResult(result.getOrNull()?.let { toMessageModel(it) })
        }
    }

    @Suppress("LongParameterList")
    fun sendPhoto(
        chatId: Long,
        filePath: String,
        caption: String = "",
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        hasSpoiler: Boolean = false,
        replyToMessageId: Long = 0L,
        isViewOnce: Boolean = false,
        paidMessageStarCount: Long = 0L,
        showCaptionAboveMedia: Boolean = false,
    ) = mediaSendFlow.sendPhoto(
        chatId,
        filePath,
        caption,
        disableNotification,
        schedulingState,
        hasSpoiler,
        replyToMessageId,
        isViewOnce,
        paidMessageStarCount,
        showCaptionAboveMedia,
    )

    @Suppress("LongParameterList")
    fun sendDocument(
        chatId: Long,
        filePath: String,
        caption: String = "",
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        replyToMessageId: Long = 0L,
        paidMessageStarCount: Long = 0L,
    ) = mediaSendFlow.sendDocument(
        chatId,
        filePath,
        caption,
        disableNotification,
        schedulingState,
        replyToMessageId,
        paidMessageStarCount,
        disableContentTypeDetection = false,
    )

    @Suppress("LongParameterList")
    fun sendDocument(
        chatId: Long,
        filePath: String,
        caption: String = "",
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        replyToMessageId: Long = 0L,
        paidMessageStarCount: Long = 0L,
        disableContentTypeDetection: Boolean,
    ) = mediaSendFlow.sendDocument(
        chatId,
        filePath,
        caption,
        disableNotification,
        schedulingState,
        replyToMessageId,
        paidMessageStarCount,
        disableContentTypeDetection,
    )

    /**
     * Sends over-limit composed text as a .txt document (Joe,
     * Dec 15, 2026) so a large paste is delivered whole instead
     * of failing Telegram's per-message limit. The file carries
     * [text] exactly; it stays in the cache directory because
     * TDLib uploads it asynchronously.
     */
    fun sendTextAsDocument(
        chatId: Long,
        text: String,
        replyToMessageId: Long = 0L,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        paidMessageStarCount: Long = 0L,
    ) {
        scope.launch {
            try {
                val file =
                    java.io.File(
                        StorageManager.getCacheSubdirectory(context, StagedUploadCachePruner.SUBDIR_NAME),
                        com.teleflip.app.ui.LargePastePolicy.fileName(System.currentTimeMillis()),
                    )
                file.writeText(text, Charsets.UTF_8)
                sendDocument(
                    chatId = chatId,
                    filePath = file.absolutePath,
                    disableNotification = disableNotification,
                    schedulingState = schedulingState,
                    replyToMessageId = replyToMessageId,
                    paidMessageStarCount = paidMessageStarCount,
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(tag, "Failed to send text as document: ${e.message}")
                reportOperationError(e.message ?: "Could not send paste as .txt")
            }
        }
    }

    fun sendStickerEmoji(
        chatId: Long,
        stickerEmoji: String,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        replyToMessageId: Long = 0L,
        paidMessageStarCount: Long = 0L,
    ) = stickerFlow.sendStickerEmoji(
        chatId,
        stickerEmoji,
        disableNotification,
        schedulingState,
        replyToMessageId,
        paidMessageStarCount,
    )

    fun sendLocalSticker(
        chatId: Long,
        filePath: String,
        replyToMessageId: Long = 0L,
        paidMessageStarCount: Long = 0L,
    ) = stickerFlow.sendLocalSticker(chatId, filePath, replyToMessageId, paidMessageStarCount)

    fun sendSticker(
        chatId: Long,
        stickerFileId: Int,
        emoji: String = "",
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        replyToMessageId: Long = 0L,
        paidMessageStarCount: Long = 0L,
    ) = stickerFlow.sendSticker(
        chatId,
        stickerFileId,
        emoji,
        disableNotification,
        schedulingState,
        replyToMessageId,
        paidMessageStarCount,
    )

    fun loadInstalledStickers(onResult: (List<StickerSetModel>) -> Unit) = stickerFlow.loadInstalledStickers(onResult)

    fun loadInstalledStickersOutcome(onResult: (ListLoadOutcome<List<StickerSetModel>>) -> Unit) = stickerFlow.loadInstalledStickersOutcome(onResult)

    fun loadInstalledCustomEmojiSets(onResult: (List<StickerSetModel>) -> Unit) = stickerFlow.loadInstalledCustomEmojiSets(onResult)

    fun getCustomEmojiFilePath(key: String): String? = Companion.getCustomEmojiFilePath(key)

    fun getCustomEmojiSticker(key: String): StickerItem? = Companion.getCustomEmojiSticker(key)

    fun registerCustomEmojiSticker(
        key: String,
        item: StickerItem,
    ) {
        Companion.registerCustomEmojiSticker(key, item)
    }

    fun fetchCustomEmojiStickers(onResult: (List<StickerItem>) -> Unit) = stickerFlow.fetchCustomEmojiStickers(onResult)

    fun getLocalSavedStickers(): List<StickerItem> = stickerFlow.getLocalSavedStickers()

    fun addLocalSavedSticker(item: StickerItem) = stickerFlow.addLocalSavedSticker(item)

    fun getLocalSavedGifs(): List<SavedGifItem> = stickerFlow.getLocalSavedGifs()

    fun addLocalSavedGif(item: SavedGifItem) = stickerFlow.addLocalSavedGif(item)

    fun saveSticker(
        fileId: Int,
        emoji: String = "",
        setName: String = "",
        filePath: String? = null,
        onResult: ((Boolean) -> Unit)? = null,
    ) = stickerFlow.saveSticker(fileId, emoji, setName, filePath, onResult)

    fun saveGif(
        fileId: Int,
        duration: Int = 0,
        caption: String = "",
        filePath: String? = null,
        onResult: ((Boolean) -> Unit)? = null,
    ) = stickerFlow.saveGif(fileId, duration, caption, filePath, onResult)

    fun removeFavoriteSticker(
        fileId: Int,
        onResult: ((Boolean) -> Unit)? = null,
    ) = stickerFlow.removeFavoriteSticker(fileId, onResult)

    fun removeSavedGif(
        fileId: Int,
        onResult: ((Boolean) -> Unit)? = null,
    ) = stickerFlow.removeSavedGif(fileId, onResult)

    fun getStickerSet(
        setId: Long,
        onResult: (Result<StickerSetModel>) -> Unit,
    ) = stickerFlow.getStickerSet(setId, onResult)

    fun searchStickerSet(
        name: String,
        onResult: (Result<StickerSetModel>) -> Unit,
    ) = stickerFlow.searchStickerSet(name, onResult)

    fun installStickerSet(
        setId: Long,
        onResult: (Result<Unit>) -> Unit,
    ) = stickerFlow.installStickerSet(setId, onResult)

    fun uninstallStickerSet(
        setId: Long,
        onResult: (Result<Unit>) -> Unit,
    ) = stickerFlow.uninstallStickerSet(setId, onResult)

    fun loadSavedStickers(onResult: (List<StickerItem>) -> Unit) = stickerFlow.loadSavedStickers(onResult)

    fun loadSavedGifs(onResult: (List<SavedGifItem>) -> Unit) = stickerFlow.loadSavedGifs(onResult)

    /**
     * Keyword sticker search over public sticker sets (parity B4).
     * Results are plain stickers: sending one by file id works whether
     * or not its set is installed.
     */
    fun searchStickers(
        query: String,
        onResult: (List<StickerItem>) -> Unit,
    ) = stickerFlow.searchStickers(query, onResult)

    fun searchStickersOutcome(
        query: String,
        onResult: (ListLoadOutcome<List<StickerItem>>) -> Unit,
    ) = stickerFlow.searchStickersOutcome(query, onResult)

    fun searchEmojis(
        query: String,
        onResult: (List<String>) -> Unit,
    ) = stickerFlow.searchEmojis(query, onResult)

    private fun recordChatWallpaper(
        chatId: Long,
        background: TdApi.ChatBackground?,
    ) = wallpaperThemeFlow.recordChatWallpaper(chatId, background)

    /** Installed backgrounds for the picker (parity B5). */
    fun loadInstalledWallpapers(
        forDarkTheme: Boolean,
        onResult: (List<WallpaperOption>) -> Unit,
    ) = wallpaperThemeFlow.loadInstalledWallpapers(forDarkTheme, onResult)

    /** Set [option] as the chat's wallpaper, for Joe only. */
    fun setChatWallpaper(
        chatId: Long,
        option: WallpaperOption,
        onResult: (Boolean) -> Unit,
    ) = wallpaperThemeFlow.setChatWallpaper(chatId, option, onResult)

    /** Remove the chat's wallpaper, back to the palette colour. */
    fun clearChatWallpaper(
        chatId: Long,
        onResult: (Boolean) -> Unit,
    ) = wallpaperThemeFlow.clearChatWallpaper(chatId, onResult)

    private fun recordChatTheme(
        chatId: Long,
        theme: TdApi.ChatTheme?,
    ) = wallpaperThemeFlow.recordChatTheme(chatId, theme)

    /** Set the chat's emoji theme by name, or clear it with null (parity D2). */
    fun setChatTheme(
        chatId: Long,
        themeName: String?,
        onResult: (Boolean) -> Unit,
    ) = wallpaperThemeFlow.setChatTheme(chatId, themeName, onResult)

    private val fileUpdateListeners = java.util.concurrent.CopyOnWriteArrayList<(TdApi.File) -> Unit>()

    fun addFileUpdateListener(listener: (TdApi.File) -> Unit) {
        fileUpdateListeners.add(listener)
    }

    fun removeFileUpdateListener(listener: (TdApi.File) -> Unit) {
        fileUpdateListeners.remove(listener)
    }

    fun searchInlineGifs(
        query: String,
        chatId: Long = 0,
        onResult: (List<SavedGifItem>) -> Unit,
    ) = mediaSendFlow.searchInlineGifs(query, chatId, onResult)

    fun searchInlineGifsOutcome(
        query: String,
        chatId: Long = 0,
        onResult: (ListLoadOutcome<List<SavedGifItem>>) -> Unit,
    ) = mediaSendFlow.searchInlineGifsOutcome(query, chatId, onResult)

    @Suppress("LongParameterList")
    fun sendInlineQueryResult(
        chatId: Long,
        queryId: Long,
        resultId: String,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        replyToMessageId: Long = 0L,
        paidMessageStarCount: Long = 0L,
        onComplete: ((Result<TdApi.Message>) -> Unit)? = null,
    ) = mediaSendFlow.sendInlineQueryResult(
        chatId = chatId,
        queryId = queryId,
        resultId = resultId,
        disableNotification = disableNotification,
        schedulingState = schedulingState,
        replyToMessageId = replyToMessageId,
        paidMessageStarCount = paidMessageStarCount,
        onComplete = onComplete,
    )

    @Suppress("LongParameterList")
    fun sendSavedAnimation(
        chatId: Long,
        animFileId: Int,
        duration: Int = 0,
        caption: String = "",
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        hasSpoiler: Boolean = false,
        replyToMessageId: Long = 0L,
        paidMessageStarCount: Long = 0L,
    ) = mediaSendFlow.sendSavedAnimation(
        chatId,
        animFileId,
        duration,
        caption,
        disableNotification,
        schedulingState,
        hasSpoiler,
        replyToMessageId,
        paidMessageStarCount,
    )

    @Suppress("LongParameterList")
    fun sendVideo(
        chatId: Long,
        filePath: String,
        durationSeconds: Int = 0,
        caption: String = "",
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        hasSpoiler: Boolean = false,
        replyToMessageId: Long = 0L,
        isViewOnce: Boolean = false,
        paidMessageStarCount: Long = 0L,
        showCaptionAboveMedia: Boolean = false,
    ) = mediaSendFlow.sendVideo(
        chatId,
        filePath,
        durationSeconds,
        caption,
        disableNotification,
        schedulingState,
        hasSpoiler,
        replyToMessageId,
        isViewOnce,
        paidMessageStarCount,
        showCaptionAboveMedia,
    )

    @Suppress("LongParameterList")
    fun sendAnimation(
        chatId: Long,
        filePath: String,
        caption: String = "",
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        hasSpoiler: Boolean = false,
        replyToMessageId: Long = 0L,
        paidMessageStarCount: Long = 0L,
        showCaptionAboveMedia: Boolean = false,
    ) = mediaSendFlow.sendAnimation(
        chatId,
        filePath,
        caption,
        disableNotification,
        schedulingState,
        hasSpoiler,
        replyToMessageId,
        paidMessageStarCount,
        showCaptionAboveMedia,
    )

    @Suppress("LongParameterList")
    fun sendPoll(
        chatId: Long,
        question: String,
        options: List<String>,
        isAnonymous: Boolean = true,
        isQuiz: Boolean = false,
        correctOptionIndex: Int = -1,
        explanation: String = "",
        allowsMultipleAnswers: Boolean = false,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        paidMessageStarCount: Long = 0L,
        allowAddingOptions: Boolean = false,
    ) = pollDiceFlow.sendPoll(
        chatId,
        question,
        options,
        isAnonymous,
        isQuiz,
        correctOptionIndex,
        explanation,
        allowsMultipleAnswers,
        disableNotification,
        schedulingState,
        paidMessageStarCount,
        allowAddingOptions,
    )

    /**
     * Sends one of Telegram's animated dice games (parity queue C8).
     * Telegram rolls the value server-side; only the known game
     * emoji are accepted so a stray emoji cannot fail the send.
     */
    fun sendDice(
        chatId: Long,
        emoji: String,
        paidMessageStarCount: Long = 0L,
    ) = pollDiceFlow.sendDice(chatId, emoji, paidMessageStarCount)

    fun votePoll(
        chatId: Long,
        messageId: Long,
        optionIndex: Int,
    ) = pollDiceFlow.votePoll(chatId, messageId, optionIndex)

    fun votePoll(
        chatId: Long,
        messageId: Long,
        optionIds: IntArray,
    ) = pollDiceFlow.votePoll(chatId, messageId, optionIds)

    fun retractPollVote(
        chatId: Long,
        messageId: Long,
    ) = pollDiceFlow.retractPollVote(chatId, messageId)

    suspend fun getPollVoters(
        chatId: Long,
        messageId: Long,
        optionId: Int,
        offset: Int = 0,
        limit: Int = 50,
    ): Result<List<String>> = pollDiceFlow.getPollVoters(chatId, messageId, optionId, offset, limit)

    fun stopPoll(
        chatId: Long,
        messageId: Long,
    ) = pollDiceFlow.stopPoll(chatId, messageId)

    suspend fun addPollOption(
        chatId: Long,
        messageId: Long,
        text: String,
    ): Result<Unit> = pollDiceFlow.addPollOption(chatId, messageId, text)

    suspend fun deletePollOption(
        chatId: Long,
        messageId: Long,
        optionId: String,
    ): Result<Unit> = pollDiceFlow.deletePollOption(chatId, messageId, optionId)

    @Suppress("LongParameterList")
    fun sendChecklist(
        chatId: Long,
        title: String,
        tasks: List<String>,
        othersCanAddTasks: Boolean = true,
        othersCanMarkTasksAsDone: Boolean = true,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
    ) = checklistFlow.sendChecklist(
        chatId,
        title,
        tasks,
        othersCanAddTasks,
        othersCanMarkTasksAsDone,
        disableNotification,
        schedulingState,
    )

    fun markChecklistTasksAsDone(
        chatId: Long,
        messageId: Long,
        markedAsDoneTaskIds: IntArray = intArrayOf(),
        markedAsNotDoneTaskIds: IntArray = intArrayOf(),
    ) = checklistFlow.markChecklistTasksAsDone(chatId, messageId, markedAsDoneTaskIds, markedAsNotDoneTaskIds)

    fun addChecklistTasks(
        chatId: Long,
        messageId: Long,
        tasks: List<String>,
        nextTaskId: Int = 1,
    ) = checklistFlow.addChecklistTasks(chatId, messageId, tasks, nextTaskId)

    fun toggleChatArchived(
        chatId: Long,
        currentArchived: Boolean,
        onResult: ((Boolean) -> Unit)? = null,
    ) = chatAdminFlow.toggleChatArchived(chatId, currentArchived, onResult)

    fun assignChatToFolder(
        chatId: Long,
        folderName: String,
    ) = chatFoldersFlow.assignChatToFolder(chatId, folderName)

    /**
     * Toggles [chatId] membership in the single folder [folderId] without
     * modifying membership in any other custom folder.
     */
    fun toggleChatInFolder(
        chatId: Long,
        folderId: Int,
        include: Boolean,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) = chatFoldersFlow.toggleChatInFolder(chatId, folderId, include, onResult)

    fun setChatsInFolder(
        chatIds: Collection<Long>,
        folderId: Int,
        include: Boolean,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) = chatFoldersFlow.setChatsInFolder(chatIds, folderId, include, onResult)

    fun createChatFolder(
        model: ChatFolderModel,
        onResult: ((ChatFolderModel?, String?) -> Unit)? = null,
    ) = chatFoldersFlow.createChatFolder(model, onResult)

    fun editChatFolder(
        model: ChatFolderModel,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) = chatFoldersFlow.editChatFolder(model, onResult)

    /**
     * Deletes only the folder configuration; passes an empty `leaveChatIds`
     * array so member chats are never left or deleted.
     */
    fun deleteChatFolder(
        folderId: Int,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) = chatFoldersFlow.deleteChatFolder(folderId, onResult)

    fun reorderChatFolders(
        folderIds: List<Int>,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) = chatFoldersFlow.reorderChatFolders(folderIds, onResult)

    /**
     * Loads and syncs TDLib's authoritative [TdApi.ChatListFolder] for [folderId],
     * including chats beyond the initial main-list batch.
     */
    fun loadFolderChats(
        folderId: Int,
        limit: Int = 100,
        onComplete: (() -> Unit)? = null,
    ) = chatFoldersFlow.loadFolderChats(folderId, limit, onComplete)

    fun checkChatFolderInviteLink(
        inviteLink: String,
        onResult: (Result<TdApi.ChatFolderInviteLinkInfo>) -> Unit,
    ) = chatFoldersFlow.checkChatFolderInviteLink(inviteLink, onResult)

    fun addChatFolderByInviteLink(
        inviteLink: String,
        chatIds: LongArray,
        onResult: (Result<Unit>) -> Unit,
    ) = chatFoldersFlow.addChatFolderByInviteLink(inviteLink, chatIds, onResult)

    fun getChatFolderNewChats(
        folderId: Int,
        onResult: (Result<List<Long>>) -> Unit,
    ) = chatFoldersFlow.getChatFolderNewChats(folderId, onResult)

    fun getChatsForChatFolderInviteLink(
        folderId: Int,
        onResult: (Result<List<Long>>) -> Unit,
    ) = chatFoldersFlow.getChatsForChatFolderInviteLink(folderId, onResult)

    fun createChatFolderInviteLink(
        folderId: Int,
        name: String,
        chatIds: LongArray,
        onResult: (Result<TdApi.ChatFolderInviteLink>) -> Unit,
    ) = chatFoldersFlow.createChatFolderInviteLink(folderId, name, chatIds, onResult)

    fun getChatFolderInviteLinks(
        folderId: Int,
        onResult: (Result<List<TdApi.ChatFolderInviteLink>>) -> Unit,
    ) = chatFoldersFlow.getChatFolderInviteLinks(folderId, onResult)

    fun editChatFolderInviteLink(
        folderId: Int,
        inviteLink: String,
        name: String,
        chatIds: LongArray,
        onResult: (Result<TdApi.ChatFolderInviteLink>) -> Unit,
    ) = chatFoldersFlow.editChatFolderInviteLink(folderId, inviteLink, name, chatIds, onResult)

    fun deleteChatFolderInviteLink(
        folderId: Int,
        inviteLink: String,
        onResult: (Result<Unit>) -> Unit,
    ) = chatFoldersFlow.deleteChatFolderInviteLink(folderId, inviteLink, onResult)

    fun startSecretChat(
        targetQueryOrName: String,
        userId: Long = 0L,
        onResult: (ChatModel?, String?) -> Unit,
    ) = secretChatFlow.startSecretChat(targetQueryOrName, userId, onResult)

    fun getSecretChatKeyHash(
        secretChatId: Int,
        onResult: (ByteArray?, String?) -> Unit,
    ) = secretChatFlow.getSecretChatKeyHash(secretChatId, onResult)

    fun setSelfDestructTimer(
        chatId: Long,
        seconds: Int,
        onResult: ((Boolean, String?, Int) -> Unit)? = null,
    ) = secretChatFlow.setSelfDestructTimer(chatId, seconds, onResult)

    fun setSelfDestructTimer(
        chatId: Long,
        seconds: Int,
        onResult: ((Int) -> Unit)?,
    ) = secretChatFlow.setSelfDestructTimer(chatId, seconds, onResult)

    fun handleChatMessageAutoDeleteTimeUpdated(
        chatId: Long,
        autoDeleteTime: Int,
    ) = secretChatFlow.handleChatMessageAutoDeleteTimeUpdated(chatId, autoDeleteTime)

    /** Slice 5b: plain refusal for a closed active topic, or null. */
    private fun forumTopicSendRefusal(chatId: Long): String? = forumTopicsFlow.forumTopicSendRefusal(chatId)

    fun setGeneralTopicHidden(
        chatId: Long,
        hidden: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) = forumTopicsFlow.setGeneralTopicHidden(chatId, hidden, onResult)

    fun loadForumTopics(
        chatId: Long,
        onResult: (List<ForumTopicModel>) -> Unit,
    ) = forumTopicsFlow.loadForumTopics(chatId, onResult)

    private fun applyForumTopicInfo(info: TdApi.ForumTopicInfo) = forumTopicsFlow.applyForumTopicInfo(info)

    private fun applyForumTopicPin(update: TdApi.UpdateForumTopic) = forumTopicsFlow.applyForumTopicPin(update)

    fun createForumTopic(
        chatId: Long,
        name: String,
        iconEmoji: String = "💬",
        iconColour: Int = 0x6FB9F0,
        onResult: (ForumTopicModel?, String?) -> Unit,
    ) = forumTopicsFlow.createForumTopic(chatId, name, iconEmoji, iconColour, onResult)

    fun toggleForumTopicPin(
        chatId: Long,
        topicId: Long,
        currentPinned: Boolean,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) = forumTopicsFlow.toggleForumTopicPin(chatId, topicId, currentPinned, onResult)

    fun toggleForumTopicPin(
        chatId: Long,
        topicId: Long,
        currentPinned: Boolean,
        onResult: (Boolean) -> Unit,
    ) = forumTopicsFlow.toggleForumTopicPin(chatId, topicId, currentPinned, onResult)

    fun selectForumTopic(
        chatId: Long,
        topicId: Long,
        topicName: String,
    ) = forumTopicsFlow.selectForumTopic(chatId, topicId, topicName)

    fun forumTopicRights(chatId: Long) = forumTopicsFlow.forumTopicRights(chatId)

    fun renameForumTopic(
        chatId: Long,
        topicId: Long,
        newName: String,
        onResult: (String?, String?) -> Unit,
    ) = forumTopicsFlow.renameForumTopic(chatId, topicId, newName, onResult)

    fun toggleForumTopicClosed(
        chatId: Long,
        topicId: Long,
        currentClosed: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) = forumTopicsFlow.toggleForumTopicClosed(chatId, topicId, currentClosed, onResult)

    fun deleteForumTopic(
        chatId: Long,
        topicId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) = forumTopicsFlow.deleteForumTopic(chatId, topicId, onResult)

    fun readAllForumTopicMentions(
        chatId: Long,
        topicId: Long,
        onResult: ((Boolean) -> Unit)? = null,
    ) = forumTopicsFlow.readAllForumTopicMentions(chatId, topicId, onResult)

    fun readAllForumTopicReactions(
        chatId: Long,
        topicId: Long,
        onResult: ((Boolean) -> Unit)? = null,
    ) = forumTopicsFlow.readAllForumTopicReactions(chatId, topicId, onResult)

    fun readAllForumTopicPollVotes(
        chatId: Long,
        topicId: Long,
        onResult: ((Boolean) -> Unit)? = null,
    ) = forumTopicsFlow.readAllForumTopicPollVotes(chatId, topicId, onResult)

    fun isSavedMessagesChat(chatId: Long): Boolean = savedMessagesFlow.isSavedMessagesChat(chatId, _currentUser.value?.userId)

    fun loadSavedMessagesTopics(
        limit: Int = 100,
        onResult: ((List<com.teleflip.app.model.SavedMessagesTopicModel>, String?) -> Unit)? = null,
    ) = savedMessagesFlow.loadTopics(limit, onResult)

    fun loadSavedMessagesTags(
        topicId: Long = 0L,
        onResult: ((List<com.teleflip.app.model.SavedMessagesTagModel>, String?) -> Unit)? = null,
    ) = savedMessagesFlow.loadTags(topicId, onResult)

    fun setSavedMessagesTagLabel(
        reactionKey: String,
        label: String,
        onResult: (Boolean, String?) -> Unit,
    ) = savedMessagesFlow.setTagLabel(reactionKey, label, onResult)

    fun toggleSavedMessagesTopicPin(
        topicId: Long,
        currentPinned: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) = savedMessagesFlow.toggleTopicPin(topicId, currentPinned, onResult)

    fun loadSavedMessagesTopicHistory(
        topicId: Long,
        fromMessageId: Long = 0L,
        limit: Int = 30,
        onResult: ((List<MessageModel>, String?) -> Unit)? = null,
    ) = savedMessagesFlow.loadTopicHistory(topicId, fromMessageId, limit, onResult)

    fun searchSavedMessages(
        topicId: Long = 0L,
        tagKey: String? = null,
        query: String = "",
        fromMessageId: Long = 0L,
        limit: Int = 30,
        onResult: ((List<MessageModel>, Long, String?) -> Unit)? = null,
    ) = savedMessagesFlow.searchSavedMessages(topicId, tagKey, query, fromMessageId, limit, onResult)

    fun setActiveSavedMessagesFilter(filter: com.teleflip.app.model.SavedMessagesFilter) = savedMessagesFlow.setActiveFilter(filter)

    fun clearActiveSavedMessagesFilter() = savedMessagesFlow.clearActiveFilter()

    fun clearSavedMessagesTagAndQueryFilter(): com.teleflip.app.model.SavedMessagesFilter = savedMessagesFlow.clearTagAndQueryFilter()

    fun loadOlderSavedMessagesScoped(oldestMessageId: Long) = savedMessagesFlow.loadOlderScopedMessages(oldestMessageId)

    fun getGroupMembers(chatId: Long): List<GroupMember> = groupMembersFlow.getGroupMembers(chatId)

    fun loadGroupMembers(
        chatId: Long,
        onResult: (List<GroupMember>, String?) -> Unit,
    ) = groupMembersFlow.loadGroupMembers(chatId, onResult)

    fun loadGroupMembersPage(
        chatId: Long,
        offset: Int = 0,
        limit: Int = GroupMembersFlow.DEFAULT_PAGE_LIMIT,
        onResult: (GroupMembersPage, String?) -> Unit,
    ) = groupMembersFlow.loadGroupMembersPage(chatId, offset, limit, onResult)

    fun loadGroupAdministrators(
        chatId: Long,
        onResult: (List<GroupMember>, String?) -> Unit,
    ) = groupMembersFlow.loadGroupAdministrators(chatId, onResult)

    fun searchGroupMembers(
        chatId: Long,
        query: String,
        limit: Int = 50,
        onResult: (List<GroupMember>, String?) -> Unit,
    ) = groupMembersFlow.searchGroupMembers(chatId, query, limit, onResult)

    fun searchChatMembersForMention(
        chatId: Long,
        query: String,
        limit: Int = 50,
        onResult: (List<GroupMember>, String?) -> Unit,
    ) = groupMembersFlow.searchChatMembersForMention(chatId, query, limit, onResult)

    fun setChatMemberAdminRole(
        chatId: Long,
        userId: Long,
        makeAdmin: Boolean,
        onResult: ((Boolean) -> Unit)? = null,
    ) = groupMembersFlow.setChatMemberAdminRole(chatId, userId, makeAdmin, onResult)

    fun removeChatMember(
        chatId: Long,
        userId: Long,
        onResult: ((Boolean) -> Unit)? = null,
    ) = groupMembersFlow.removeChatMember(chatId, userId, onResult)

    /**
     * C2: banned members of a supergroup/channel, for the unban
     * list. Basic groups have no banned list and report why.
     */
    fun loadBannedMembers(
        chatId: Long,
        onResult: (List<GroupMember>, String?) -> Unit,
    ) = groupMembersFlow.loadBannedMembers(chatId, onResult)

    /** C2: ban forever (bannedUntilDate 0); the right is re-checked. */
    fun banChatMember(
        chatId: Long,
        userId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) = groupMembersFlow.banChatMember(chatId, userId, onResult)

    /** Ban a member until [bannedUntilDate] (Unix seconds, 0 = permanent). */
    fun banChatMember(
        chatId: Long,
        userId: Long,
        bannedUntilDate: Int,
        onResult: (Boolean, String?) -> Unit,
    ) = groupMembersFlow.banChatMember(chatId, userId, bannedUntilDate, onResult)

    /** C2: unban to left, so they may rejoin but are not re-added. */
    fun unbanChatMember(
        chatId: Long,
        userId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) = groupMembersFlow.unbanChatMember(chatId, userId, onResult)

    fun loadMemberModerationContext(
        chatId: Long,
        userId: Long,
        onResult: (com.teleflip.app.model.MemberModerationContext?, String?) -> Unit,
    ) = groupMembersFlow.loadMemberModerationContext(chatId, userId, onResult)

    fun loadRestrictedMembers(
        chatId: Long,
        onResult: (List<GroupMember>, String?) -> Unit,
    ) = groupMembersFlow.loadRestrictedMembers(chatId, onResult)

    fun restrictChatMember(
        chatId: Long,
        userId: Long,
        permissions: GroupInfoEditPolicy.MemberPermissions,
        restrictedUntilDate: Int,
        onResult: (Boolean, String?) -> Unit,
    ) = groupMembersFlow.restrictChatMember(chatId, userId, permissions, restrictedUntilDate, onResult)

    fun unrestrictChatMember(
        chatId: Long,
        userId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) = groupMembersFlow.unrestrictChatMember(chatId, userId, onResult)

    fun setChatMemberAdminRights(
        chatId: Long,
        userId: Long,
        rights: com.teleflip.app.model.AdminRightsPolicy.AdminRights,
        customTitle: String? = null,
        onResult: (Boolean, String?) -> Unit,
    ) = groupMembersFlow.setChatMemberAdminRights(chatId, userId, rights, customTitle, onResult)

    fun demoteChatMember(
        chatId: Long,
        userId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) = groupMembersFlow.demoteChatMember(chatId, userId, onResult)

    /**
     * C3: invite links Joe created for this group/channel. The
     * invite-users right is checked first so the refusal is plain
     * instead of a raw TDLib error.
     */
    fun loadInviteLinks(
        chatId: Long,
        onResult: (List<InviteLinkPolicy.InviteLinkInfo>, String?) -> Unit,
    ) = inviteJoinFlow.loadInviteLinks(chatId, onResult)

    /** C3: create an invite link with optional name, expiration, limit, or approval. */
    fun createInviteLink(
        chatId: Long,
        rawName: String,
        expirationDate: Int = 0,
        memberLimit: Int = 0,
        createsJoinRequest: Boolean = false,
        onResult: (InviteLinkPolicy.InviteLinkInfo?, String?) -> Unit,
    ) = inviteJoinFlow.createInviteLink(
        chatId = chatId,
        rawName = rawName,
        expirationDate = expirationDate,
        memberLimit = memberLimit,
        createsJoinRequest = createsJoinRequest,
        onResult = onResult,
    )

    /** C3: edit an existing secondary invite link in place. */
    fun editInviteLink(
        chatId: Long,
        inviteLink: String,
        rawName: String,
        expirationDate: Int = 0,
        memberLimit: Int = 0,
        createsJoinRequest: Boolean = false,
        onResult: (InviteLinkPolicy.InviteLinkInfo?, String?) -> Unit,
    ) = inviteJoinFlow.editInviteLink(
        chatId = chatId,
        inviteLink = inviteLink,
        rawName = rawName,
        expirationDate = expirationDate,
        memberLimit = memberLimit,
        createsJoinRequest = createsJoinRequest,
        onResult = onResult,
    )

    /** C3: revoke a link; revoking the primary replaces it. */
    fun revokeInviteLink(
        chatId: Long,
        link: String,
        onResult: (Boolean, String?) -> Unit,
    ) = inviteJoinFlow.revokeInviteLink(chatId, link, onResult)

    /**
     * C4: pending join requests for this group/channel. The
     * invite-users administrator right is checked first so the
     * refusal is plain instead of a raw TDLib error.
     */
    fun loadJoinRequests(
        chatId: Long,
        onResult: (List<JoinRequestPolicy.RequestInfo>, String?) -> Unit,
    ) = inviteJoinFlow.loadJoinRequests(chatId, onResult)

    /** C4: approve or decline one pending join request. */
    fun processJoinRequest(
        chatId: Long,
        userId: Long,
        approve: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) = inviteJoinFlow.processJoinRequest(chatId, userId, approve, onResult)

    /** C4: approve or decline every pending join request at once. */
    fun processAllJoinRequests(
        chatId: Long,
        approve: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) = inviteJoinFlow.processAllJoinRequests(chatId, approve, onResult)

    /**
     * C6: group/channel statistics as plain menu rows. The
     * administrator gate is checked first so the refusal is
     * plain instead of a raw TDLib error; Telegram itself
     * decides whether the chat is big enough to have statistics.
     */
    fun loadChatStatistics(
        chatId: Long,
        onResult: (List<String>, String?) -> Unit,
    ) = statisticsPremiumFlow.loadChatStatistics(chatId, onResult)

    /**
     * C13/D3: a chat's boost level, boost count and prepaid
     * giveaways as D-pad menu rows, plus the prepaid list
     * itself so the menu can offer launching one. Boosting a
     * chat is a later step.
     */
    fun loadChatBoostStatus(
        chatId: Long,
        onResult: (
            List<String>,
            List<GiveawayBoostPolicy.Prepaid>,
            String?,
        ) -> Unit,
    ) = statisticsPremiumFlow.loadChatBoostStatus(chatId, onResult)

    /**
     * D3: launch a prepaid giveaway already paid for and
     * waiting on [chatId]. All members eligible, winners
     * list public — the confirm menu says both before this
     * runs. Buying a new giveaway is not done here.
     */
    fun launchPrepaidGiveaway(
        chatId: Long,
        prepaid: GiveawayBoostPolicy.Prepaid,
        winnersSelectionDate: Int,
        onResult: (Boolean, String?) -> Unit,
    ) = statisticsPremiumFlow.launchPrepaidGiveaway(
        chatId,
        prepaid,
        winnersSelectionDate,
        onResult,
    )

    /**
     * C11: Premium status, Stars balance with recent
     * transactions, and received gifts, as D-pad menu rows.
     * Display only — nothing here buys anything. Each section
     * loads on its own so one failing call (say, gifts on an
     * account that has none) never blanks the rest.
     */
    fun loadPremiumStars(onResult: (List<String>, String?) -> Unit) = statisticsPremiumFlow.loadPremiumStars(onResult)

    /**
     * C5: one step of Telegram's report flow for this chat.
     * Submit with an empty [optionId] to start; Telegram answers
     * with the next step (choose an option, enter text, attach
     * messages, or done) and the UI walks it. Secret chats and
     * Saved Messages are refused plainly before the TDLib call.
     */
    fun reportChat(
        chatId: Long,
        optionId: ByteArray,
        messageIds: LongArray,
        text: String,
        onResult: (ReportChatPolicy.Step?, String?) -> Unit,
    ) = chatAdminFlow.reportChat(chatId, optionId, messageIds, text, onResult)

    /**
     * C1 slice 1: current title/description of a group or channel
     * plus whether Joe holds the change-info right, so the editor
     * is only offered when a save can actually land.
     */
    fun loadGroupInfo(
        chatId: Long,
        onResult: (GroupInfoEditPolicy.Info?, String?) -> Unit,
    ) = groupInfoEditFlow.loadGroupInfo(chatId, onResult)

    /**
     * C1 slice 3: flip one member permission. The current set is
     * re-read and sent back whole with only [key] changed, so no
     * other permission is reset; the restrict-members right is
     * re-checked before sending. UpdateChatPermissions refreshes
     * the chat on every client.
     */
    fun updateGroupPermission(
        chatId: Long,
        key: GroupInfoEditPolicy.PermissionKey,
        allowed: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) = groupInfoEditFlow.updateGroupPermission(chatId, key, allowed, onResult)

    /**
     * C1 slice 4: set the supergroup slow-mode delay (fixed
     * Telegram steps only; restrict-members right re-checked).
     */
    fun updateGroupSlowMode(
        chatId: Long,
        delaySeconds: Int,
        onResult: (Boolean, String?) -> Unit,
    ) = groupInfoEditFlow.updateGroupSlowMode(chatId, delaySeconds, onResult)

    fun updateGroupPaidMessageStarCount(
        chatId: Long,
        starCount: Long,
        onResult: (Boolean, String?) -> Unit,
    ) = groupInfoEditFlow.updateGroupPaidMessageStarCount(chatId, starCount, onResult)

    fun updateChannelAutomaticTranslation(
        chatId: Long,
        enabled: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) = groupInfoEditFlow.updateChannelAutomaticTranslation(chatId, enabled, onResult)

    fun updateGroupTitle(
        chatId: Long,
        rawTitle: String,
        onResult: (Boolean, String?) -> Unit,
    ) = groupInfoEditFlow.updateGroupTitle(chatId, rawTitle, onResult)

    fun updateGroupDescription(
        chatId: Long,
        rawDescription: String,
        onResult: (Boolean, String?) -> Unit,
    ) = groupInfoEditFlow.updateGroupDescription(chatId, rawDescription, onResult)

    /**
     * C1 slice 2: set the group/channel photo from a local file
     * (already copied into the cache by the picker route). The
     * change-info right is re-checked before sending, same as
     * title/description; UpdateChatPhoto refreshes the avatar.
     */
    fun updateGroupPhoto(
        chatId: Long,
        filePath: String,
        onResult: (Boolean, String?) -> Unit,
    ) = groupInfoEditFlow.updateGroupPhoto(chatId, filePath, onResult)

    /** C1 slice 2: remove the group/channel photo (null photo deletes it). */
    fun removeGroupPhoto(
        chatId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) = groupInfoEditFlow.removeGroupPhoto(chatId, onResult)

    fun loadGroupSettings(
        chatId: Long,
        onResult: (com.teleflip.app.model.GroupSettingsPolicy.Settings?, String?) -> Unit,
    ) = groupSettingsFlow.loadGroupSettings(chatId, onResult)

    fun updateGroupUsername(
        chatId: Long,
        rawUsername: String,
        onResult: (Boolean, String?) -> Unit,
    ) = groupSettingsFlow.updateGroupUsername(chatId, rawUsername, onResult)

    fun toggleGroupProtectedContent(
        chatId: Long,
        enabled: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) = groupSettingsFlow.toggleProtectedContent(chatId, enabled, onResult)

    fun toggleGroupHistoryVisibility(
        chatId: Long,
        isAllHistoryAvailable: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) = groupSettingsFlow.toggleHistoryVisibility(chatId, isAllHistoryAvailable, onResult)

    fun toggleChannelSignMessages(
        chatId: Long,
        enabled: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) = groupSettingsFlow.toggleSignMessages(chatId, enabled, onResult)

    fun loadSuitableDiscussionChats(
        chatId: Long,
        onResult: (List<com.teleflip.app.model.GroupSettingsPolicy.DiscussionChatOption>, String?) -> Unit,
    ) = groupSettingsFlow.loadSuitableDiscussionChats(chatId, onResult)

    fun setChannelDiscussionGroup(
        chatId: Long,
        discussionChatId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) = groupSettingsFlow.setDiscussionGroup(chatId, discussionChatId, onResult)

    fun setChannelDirectMessagesGroup(
        chatId: Long,
        isEnabled: Boolean,
        paidMessageStarCount: Long,
        onResult: (Boolean, String?) -> Unit,
    ) = groupSettingsFlow.setDirectMessagesGroup(chatId, isEnabled, paidMessageStarCount, onResult)

    fun loadDirectMessagesTopics(
        chatId: Long,
        limit: Int = 50,
        onResult: (List<com.teleflip.app.model.DirectMessagesTopicModel>, String?) -> Unit,
    ) = directMessagesTopicsFlow.loadDirectMessagesTopics(chatId, limit, onResult)

    fun selectDirectMessagesTopic(
        chatId: Long,
        topicId: Long,
        topicName: String,
    ) = directMessagesTopicsFlow.selectDirectMessagesTopic(chatId, topicId, topicName)

    fun openChannelDirectMessages(
        channelChatId: Long,
        onResult: (ChatModel?, String?) -> Unit,
    ) = directMessagesTopicsFlow.openChannelDirectMessages(channelChatId, onResult)

    fun resolveDirectMessagesParentChannel(
        dmChatId: Long,
        onResult: (ChatModel?, String?) -> Unit,
    ) = directMessagesTopicsFlow.resolveParentChannelChat(dmChatId, onResult)

    fun toggleGroupTopicsMode(
        chatId: Long,
        enabled: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) = groupSettingsFlow.toggleTopicsMode(chatId, enabled, onResult)

    fun toggleGroupAggressiveAntiSpam(
        chatId: Long,
        enabled: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) = groupSettingsFlow.toggleAggressiveAntiSpam(chatId, enabled, onResult)

    fun toggleGroupHideMembers(
        chatId: Long,
        enabled: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) = groupSettingsFlow.toggleHideMembers(chatId, enabled, onResult)

    fun setChatAvailableReactions(
        chatId: Long,
        mode: com.teleflip.app.model.GroupSettingsPolicy.ReactionMode,
        selectedEmojis: List<String> = emptyList(),
        onResult: (Boolean, String?) -> Unit,
    ) = groupSettingsFlow.setAvailableReactions(chatId, mode, selectedEmojis, onResult)

    fun loadChatEventLog(
        chatId: Long,
        request: ChatEventLogPolicy.Request = ChatEventLogPolicy.Request(),
        onResult: (ChatEventLogPolicy.Page?, String?) -> Unit,
    ) = chatEventLogFlow.loadChatEventLog(chatId, request, onResult)

    fun loadChatEventLogAdmins(
        chatId: Long,
        onResult: (List<ChatEventLogPolicy.AdminOption>, String?) -> Unit,
    ) = chatEventLogFlow.loadChatAdministrators(chatId, onResult)

    private fun applyChatTitle(
        chatId: Long,
        title: String,
    ) = chatAdminFlow.applyChatTitle(chatId, title)

    fun openSavedMessages(onResult: (ChatModel?, String?) -> Unit) = chatResolveFlow.openSavedMessages(onResult)

    fun openSupportChat(
        timeoutMs: Long = 10_000L,
        onResult: (ChatModel?, String?) -> Unit,
    ) = chatResolveFlow.openSupportChat(timeoutMs, onResult)

    fun resolveAndCreateChat(
        query: String,
        onResult: (ChatModel?, String?) -> Unit,
    ) = chatResolveFlow.resolveAndCreateChat(query, onResult)

    fun resolveChatById(
        chatId: Long,
        onResult: (ChatModel?, String?) -> Unit,
    ) = chatResolveFlow.resolveChatById(chatId, onResult)

    fun openDirectChat(
        userId: Long,
        onResult: (ChatModel?, String?) -> Unit,
    ) = chatResolveFlow.openDirectChat(userId, onResult)

    fun createGroupOrChannel(
        title: String,
        isChannel: Boolean,
        onResult: (ChatModel?, String?) -> Unit,
    ) = chatAdminFlow.createGroupOrChannel(title, isChannel, onResult)

    @Suppress("LongParameterList")
    fun sendVoiceNote(
        chatId: Long,
        filePath: String,
        durationSeconds: Int,
        waveform: ByteArray = byteArrayOf(),
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        replyToMessageId: Long = 0L,
        isViewOnce: Boolean = false,
        paidMessageStarCount: Long = 0L,
    ) = mediaNoteFlow.sendVoiceNote(
        chatId,
        filePath,
        durationSeconds,
        waveform,
        disableNotification,
        schedulingState,
        replyToMessageId,
        isViewOnce,
        paidMessageStarCount,
    )

    @Suppress("LongParameterList")
    fun sendVideoNote(
        chatId: Long,
        filePath: String,
        durationSeconds: Int,
        length: Int,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        replyToMessageId: Long = 0L,
        isViewOnce: Boolean = false,
        paidMessageStarCount: Long = 0L,
    ) = mediaNoteFlow.sendVideoNote(
        chatId,
        filePath,
        durationSeconds,
        length,
        disableNotification,
        schedulingState,
        replyToMessageId,
        isViewOnce,
        paidMessageStarCount,
    )

    fun recognizeSpeech(
        chatId: Long,
        messageId: Long,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) = mediaNoteFlow.recognizeSpeech(chatId, messageId, onResult)

    fun sendLocation(
        chatId: Long,
        latitude: Double,
        longitude: Double,
        accuracy: Float,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        paidMessageStarCount: Long = 0L,
    ) = locationSendFlow.sendLocation(
        chatId,
        latitude,
        longitude,
        accuracy,
        disableNotification,
        schedulingState,
        paidMessageStarCount,
    )

    /**
     * C9: send a named venue at the given position. The name and
     * address are hand-entered (no places database on the phone),
     * so provider/id/type stay empty; [VenuePolicy] refuses a
     * blank name or a missing position before anything is sent.
     */
    fun sendVenue(
        chatId: Long,
        latitude: Double,
        longitude: Double,
        accuracy: Float,
        title: String,
        address: String,
        paidMessageStarCount: Long = 0L,
    ) = locationSendFlow.sendVenue(chatId, latitude, longitude, accuracy, title, address, paidMessageStarCount)

    /**
     * B3 step 2: start sharing live location for [livePeriodSeconds].
     * TDLib then reports the share through
     * UpdateActiveLiveLocationMessages; the position only moves when
     * [updateLiveLocation] edits it, which the UI drives once a minute
     * (LiveLocationSharePolicy.REFRESH_INTERVAL_SECONDS).
     */
    fun sendLiveLocation(
        chatId: Long,
        latitude: Double,
        longitude: Double,
        accuracy: Float,
        livePeriodSeconds: Int,
        paidMessageStarCount: Long = 0L,
    ) = locationSendFlow.sendLiveLocation(
        chatId,
        latitude,
        longitude,
        accuracy,
        livePeriodSeconds,
        paidMessageStarCount,
    )

    /**
     * Move a running live share to a fresh position. The edit carries
     * the seconds REMAINING, not the original period — passing the
     * full period again would push the expiry out on every refresh
     * and the share would never end.
     */
    fun updateLiveLocation(
        chatId: Long,
        messageId: Long,
        latitude: Double,
        longitude: Double,
        accuracy: Float,
        remainingSeconds: Int,
    ) = locationSendFlow.updateLiveLocation(
        chatId,
        messageId,
        latitude,
        longitude,
        accuracy,
        remainingSeconds,
    )

    /** End a running live share now (null location stops it in TDLib). */
    fun stopLiveLocation(
        chatId: Long,
        messageId: Long,
    ) = locationSendFlow.stopLiveLocation(chatId, messageId)

    fun updateMessageStatus(
        chatId: Long,
        messageId: Long,
        newStatus: MessageStatus,
    ) = messageAppendFlow.updateMessageStatus(chatId, messageId, newStatus)

    fun resendMessage(
        chatId: Long,
        messageId: Long,
    ) = messageAppendFlow.resendMessage(chatId, messageId)

    private fun resolveReplyPreviewAsync(
        chatId: Long,
        replyToId: Long,
    ) = messageAppendFlow.resolveReplyPreviewAsync(chatId, replyToId)

    private fun appendMessage(
        chatId: Long,
        message: MessageModel,
    ) = messageAppendFlow.appendMessage(chatId, message)

    val chatListLoadState: StateFlow<LoadState>
        get() = chatLoadFlow.chatListLoadState

    fun loadChats(limit: Int = 30) = chatLoadFlow.loadChats(limit)

    fun loadActiveStories() = storiesFlow.loadActiveStories()

    fun fetchStoryDetail(
        chatId: Long,
        storyId: Int,
        callback: (StorySummary.StoryDetail?, String?) -> Unit,
    ) = storiesFlow.fetchStoryDetail(chatId, storyId, callback)

    fun postStory(
        filePath: String,
        kind: StorySummary.StoryKind,
        caption: String,
        options: StorySummary.PostOptions,
        callback: (Boolean, String?) -> Unit,
    ) = storiesFlow.postStory(filePath, kind, caption, options, callback)

    fun deleteStory(
        chatId: Long,
        storyId: Int,
        callback: (Boolean, String?) -> Unit,
    ) = storiesFlow.deleteStory(chatId, storyId, callback)

    fun toggleStoryPostedToChatPage(
        chatId: Long,
        storyId: Int,
        isPostedToChatPage: Boolean,
        callback: (Boolean, String?) -> Unit,
    ) = storiesFlow.toggleStoryPostedToChatPage(chatId, storyId, isPostedToChatPage, callback)

    fun setStoryPrivacy(
        storyId: Int,
        privacy: StorySummary.PostPrivacy,
        exceptUserIds: List<Long>,
        selectedUserIds: List<Long> = emptyList(),
        callback: (Boolean, String?) -> Unit,
    ) = storiesFlow.setStoryPrivacy(storyId, privacy, exceptUserIds, selectedUserIds, callback)

    fun forwardStory(
        targetChatId: Long,
        storyPosterChatId: Long,
        storyId: Int,
        callback: (Boolean, String?) -> Unit,
    ) = storiesFlow.forwardStory(targetChatId, storyPosterChatId, storyId, callback)

    fun fetchStoryAlbums(
        chatId: Long,
        callback: (List<StorySummary.StoryAlbumChoice>, String?) -> Unit,
    ) = storiesFlow.fetchStoryAlbums(chatId, callback)

    fun fetchStoryAlbumStories(
        chatId: Long,
        albumId: Int,
        offset: Int = 0,
        callback: (List<StorySummary.AlbumStoryChoice>, Int, String?) -> Unit,
    ) = storiesFlow.fetchStoryAlbumStories(chatId, albumId, offset, callback)

    fun fetchArchivedStories(
        chatId: Long,
        fromStoryId: Int = 0,
        callback: (List<StorySummary.AlbumStoryChoice>, Int, String?) -> Unit,
    ) = storiesFlow.fetchArchivedStories(chatId, fromStoryId, callback)

    fun fetchPostedStories(
        chatId: Long,
        fromStoryId: Int = 0,
        limit: Int = 100,
        callback: (List<StorySummary.AlbumStoryChoice>, Int, String?) -> Unit,
    ) = storiesFlow.fetchPostedStories(chatId, fromStoryId, limit, callback)

    fun togglePinnedStory(
        chatId: Long,
        storyId: Int,
        callback: (Boolean?, String?) -> Unit,
    ) = storiesFlow.togglePinnedStory(chatId, storyId, callback)

    fun reportStory(
        chatId: Long,
        storyId: Int,
        optionId: ByteArray,
        text: String,
        callback: (ReportChatPolicy.Step?, String?) -> Unit,
    ) = storiesFlow.reportStory(chatId, storyId, optionId, text, callback)

    fun addStoryToAlbum(
        chatId: Long,
        albumId: Int,
        storyId: Int,
        callback: (Int?, String?) -> Unit,
    ) = storiesFlow.addStoryToAlbum(chatId, albumId, storyId, callback)

    fun createStoryAlbum(
        chatId: Long,
        name: String,
        storyId: Int,
        callback: (Int?, String?) -> Unit,
    ) = storiesFlow.createStoryAlbum(chatId, name, storyId, callback)

    fun removeStoryFromAlbum(
        chatId: Long,
        albumId: Int,
        storyId: Int,
        callback: (Int?, String?) -> Unit,
    ) = storiesFlow.removeStoryFromAlbum(chatId, albumId, storyId, callback)

    fun renameStoryAlbum(
        chatId: Long,
        albumId: Int,
        name: String,
        callback: (Int?, String?) -> Unit,
    ) = storiesFlow.renameStoryAlbum(chatId, albumId, name, callback)

    fun deleteStoryAlbum(
        chatId: Long,
        albumId: Int,
        callback: (Boolean, String?) -> Unit,
    ) = storiesFlow.deleteStoryAlbum(chatId, albumId, callback)

    fun reorderStoryAlbums(
        chatId: Long,
        albumIds: List<Int>,
        callback: (Boolean, String?) -> Unit,
    ) = storiesFlow.reorderStoryAlbums(chatId, albumIds, callback)

    fun setStoryReaction(
        chatId: Long,
        storyId: Int,
        reactionKey: String?,
        callback: (Boolean, String?) -> Unit,
    ) = storiesFlow.setStoryReaction(chatId, storyId, reactionKey, callback)

    fun replyToStory(
        chatId: Long,
        storyId: Int,
        text: String,
        callback: (Boolean, String?) -> Unit,
    ) = storiesFlow.replyToStory(chatId, storyId, text, callback)

    fun getStoryInteractions(
        storyId: Int,
        offset: String = "",
        limit: Int = ReactionMapper.ADDED_REACTIONS_PAGE_LIMIT,
        callback: (StorySummary.StoryInteractionsPage?, String?) -> Unit,
    ) = storiesFlow.getStoryInteractions(storyId, offset, limit, callback)

    fun editStoryCaption(
        chatId: Long,
        storyId: Int,
        caption: String,
        callback: (Boolean, String?) -> Unit,
    ) = storiesFlow.editStoryCaption(chatId, storyId, caption, callback)

    private fun applyChatActiveStories(active: TdApi.ChatActiveStories) = storiesFlow.applyChatActiveStories(active)

    // Chat-list loading/pagination lives in ChatLoadFlow (CODE-01
    // slice 110); these stubs keep the original signatures,
    // defaults and the test-visible knownChatListTotal property.
    @androidx.annotation.VisibleForTesting
    internal var knownChatListTotal: Int
        get() = chatLoadFlow.knownChatListTotal
        set(value) {
            chatLoadFlow.knownChatListTotal = value
        }

    fun loadMoreChats(step: Int = 20) = chatLoadFlow.loadMoreChats(step)

    fun loadChatFolders() = chatFoldersFlow.loadChatFolders()

    private fun handleUpdateChatFolders(
        chatFolderInfos: Array<TdApi.ChatFolderInfo>?,
        mainChatListPos: Int = mainChatListPosition,
    ) = chatFoldersFlow.handleUpdateChatFolders(chatFolderInfos, mainChatListPos)

    private fun handleChatFolderReceived(
        folder: TdApi.ChatFolder,
        folderId: Int? = null,
    ) = chatFoldersFlow.handleChatFolderReceived(folder, folderId)

    private fun handleUpdateUnreadChatCount(update: TdApi.UpdateUnreadChatCount) = chatFoldersFlow.handleUpdateUnreadChatCount(update)

    val messageLoadStates: StateFlow<Map<MessageLoadKey, LoadState>>
        get() = messageLoadFlow.messageLoadStates

    fun messageLoadStateFor(
        chatId: Long,
        topicId: Long = 0L,
    ): LoadState = messageLoadFlow.messageLoadStateFor(chatId, topicId)

    fun loadMessages(
        chatId: Long,
        fromMessageId: Long = 0,
        limit: Int = 30,
        wholeChatHistory: Boolean = false,
        offset: Int = 0,
    ) = messageLoadFlow.loadMessages(chatId, fromMessageId, limit, wholeChatHistory, offset)

    /** Merge a pinned-message seed (server truth) into the chat model. */
    @androidx.annotation.VisibleForTesting
    internal fun applyPinnedMessageSeed(
        chatId: Long,
        seedIds: List<Long>,
    ) = messageLoadFlow.applyPinnedMessageSeed(chatId, seedIds)

    suspend fun getChatHistoryBatch(
        chatId: Long,
        fromMessageId: Long = 0,
        limit: Int = 100,
    ): List<TdApi.Message> = messageLoadFlow.getChatHistoryBatch(chatId, fromMessageId, limit)

    suspend fun resolveSenderName(sender: TdApi.MessageSender?): String = messageLoadFlow.resolveSenderName(sender)

    fun getSenderDisplayName(message: TdApi.Message): String = messageLoadFlow.getSenderDisplayName(message)

    // Suspending download wait lives in DownloadFlow
    // (CODE-01 slice 130); this stub keeps the original
    // signature and defaults.
    suspend fun downloadFileSuspending(
        fileId: Int,
        noProgressTimeoutMs: Long = 30_000L,
        totalTimeoutMs: Long = 10 * 60_000L,
    ): String? = downloadFlow.downloadFileSuspending(fileId, noProgressTimeoutMs, totalTimeoutMs)

    @Deprecated(
        message = "Buffers cloud messages in memory; use forEachCloudMessageBatch() for bounded streaming.",
        replaceWith = ReplaceWith("forEachCloudMessageBatch(chatId) { batch, totalLoaded -> }"),
    )
    @Suppress("DEPRECATION")
    suspend fun fetchAllCloudMessages(
        chatId: Long,
        maxMessages: Int = LiveMessageRetentionPolicy.ACTIVE_CHAT_MESSAGE_LIMIT,
        onProgress: ((loadedCount: Int) -> Unit)? = null,
    ): List<TdApi.Message> = historyFlow.fetchAllCloudMessages(chatId, maxMessages, onProgress)

    suspend fun forEachCloudMessageBatch(
        chatId: Long,
        onBatch: suspend (batch: List<TdApi.Message>, totalLoaded: Int) -> Unit,
    ): Int = historyFlow.forEachCloudMessageBatch(chatId, onBatch)

    suspend fun importChatHistoryFromCloud(
        chatId: Long,
        autoDownloadMedia: Boolean = true,
        onProgress: ((loadedMessages: Int, queuedMedia: Int) -> Unit)? = null,
    ): Pair<Int, Int> = historyFlow.importChatHistoryFromCloud(chatId, autoDownloadMedia, onProgress)

    suspend fun exportChatHistory(
        chatId: Long,
        chatTitle: String,
        options: ChatExportOptions,
        onProgress: ((ChatExportProgress) -> Unit)? = null,
    ): Result<File> = historyFlow.exportChatHistory(chatId, chatTitle, options, onProgress)

    fun searchChats(
        query: String,
        onResult: (SearchOutcome<ChatModel>) -> Unit,
    ) = searchFlow.searchChats(query, onResult)

    fun getRecentlyOpenedChats(
        limit: Int = 20,
        onResult: (List<ChatModel>) -> Unit,
    ) = searchFlow.getRecentlyOpenedChats(limit, onResult)

    fun getRecentlyFoundChats(
        limit: Int = 20,
        onResult: (List<ChatModel>) -> Unit,
    ) = searchFlow.getRecentlyFoundChats(limit, onResult)

    fun addRecentlyFoundChat(chatId: Long) = searchFlow.addRecentlyFoundChat(chatId)

    fun removeRecentlyFoundChat(
        chatId: Long,
        onResult: ((Boolean) -> Unit)? = null,
    ) = searchFlow.removeRecentlyFoundChat(chatId, onResult)

    fun clearRecentlyFoundChats(onResult: ((Boolean) -> Unit)? = null) = searchFlow.clearRecentlyFoundChats(onResult)

    fun hasCachedChat(chatId: Long): Boolean = searchFlow.hasCachedChat(chatId)

    /**
     * Public-group search (Joe-requested Dec 9 2026: "properly search
     * for groups ... so it works fully"). [TdApi.SearchPublicChats]
     * finds public groups and channels by username and title — chats
     * the user is NOT in yet — which [searchChats] never sees (it only
     * covers the user's own chats). Each hit is resolved with GetChat
     * through the manager's own [onResult] path so it lands in chatMap
     * like any other chat, then the collected models go back on Main.
     * A 2 s fallback delivers whatever arrived, so a dropped GetChat
     * never leaves the search spinning.
     */
    fun searchPublicChats(
        query: String,
        onFound: (SearchOutcome<ChatModel>) -> Unit,
    ) = searchFlow.searchPublicChats(query, onFound)

    fun searchContacts(
        query: String,
        onResult: (SearchOutcome<ChatModel>) -> Unit,
    ) = searchFlow.searchContacts(query, onResult)

    fun searchMessages(
        query: String,
        offset: String = "",
        limit: Int = 20,
        attachmentFilter: SearchFilterPolicy.AttachmentFilter = SearchFilterPolicy.AttachmentFilter.ALL,
        minDate: Int = 0,
        maxDate: Int = 0,
        onResult: (SearchOutcome<MessageSearchResult>) -> Unit,
    ) = searchFlow.searchMessages(query, offset, limit, attachmentFilter, minDate, maxDate, onResult)

    fun jumpToDate(
        chatId: Long,
        dateEpochSec: Int,
        onResult: (Long?) -> Unit,
    ) = sharedMediaFlow.jumpToDate(chatId, dateEpochSec, onResult)

    // Chat open/close lifecycle + live-message retention live in
    // ChatLifecycleFlow (CODE-01 slice 112); stubs keep the
    // original signatures/visibility/defaults.
    private fun touchMessageChat(chatId: Long) = chatLifecycleFlow.touchMessageChat(chatId)

    internal fun applyLiveMessageRetention(
        current: Map<Long, List<MessageModel>>,
        chatId: Long,
        updatedMessages: List<MessageModel>,
        anchor: LiveMessageRetentionPolicy.TrimAnchor = LiveMessageRetentionPolicy.TrimAnchor.NEWEST_TAIL,
    ): Map<Long, List<MessageModel>> = chatLifecycleFlow.applyLiveMessageRetention(current, chatId, updatedMessages, anchor)

    fun openChat(chatId: Long) = chatLifecycleFlow.openChat(chatId)

    fun closeChat(chatId: Long) = chatLifecycleFlow.closeChat(chatId)

    fun onTrimMemory(level: Int) {
        chatLifecycleFlow.onTrimMemory(level)
        if (chatCacheFlowDelegate.isInitialized()) {
            chatCacheFlow.onTrimMemory(level)
        }
        if (savedMessagesFlowDelegate.isInitialized()) {
            savedMessagesFlow.onTrimMemory(level)
        }
        if (MemoryTrimPolicy.shouldClearHeavyCaches(level)) {
            if (callFlowDelegate.isInitialized()) {
                callFlow.onTrimMemory(level)
            }
            if (groupCallFlowDelegate.isInitialized()) {
                groupCallFlow.onTrimMemory(level)
            }
            forumTopicsCache.clear()
            if (directMessagesTopicsFlowDelegate.isInitialized()) {
                directMessagesTopicsFlow.clear()
            }
            groupMembersCache.clear()
            userCache.clear()
            chatNotificationSettingsCache.clear()
            messageEffectCache.clear()
            CustomEmojiRegistry.clear()
            inlineBots.clearCache()
        }
        if (MemoryTrimPolicy.shouldClearLookupCaches(level)) {
            if (wallpaperThemeFlowDelegate.isInitialized()) {
                wallpaperThemeFlow.onTrimMemory(level)
            }
            if (presenceFlowDelegate.isInitialized()) {
                presenceFlow.onTrimMemory(level)
            }
            downloadedFilePaths.clear()
            subscriberCache.clear()
            chatIdToUserId.clear()
            userChatIndex.clear()
            userPhoneCache.clear()
            forumManageRightsCache.clear()
            forumDeleteRightsCache.clear()
            replacedMessageIds.clear()
            pollMessageIds.clear()
            synchronized(pollTargetsByPollId) { pollTargetsByPollId.clear() }
            messageLoadFlow.clearPinnedSeedRequested()
            pinnedPreviewCache.clearAll()
            chatAdminPinRightsCache.clear()
            messageAppendFlow.clearRequestedReplyPreviews()
            lastProgressEmittedAtMs.clear()
            lastProgressEmittedPercent.clear()
            avatarDownloadsInFlight.clear()
            missedNotifiedCallIds.clear()
            messageLoadFlow.clearPendingSenderRefs()
            if (paidMessagePriceFlowDelegate.isInitialized()) {
                paidMessagePriceFlow.onTrimMemory(level)
            }
            trimInactiveDownloadProgressSizes()
        }
    }

    internal fun clearDownloadTracking(fileId: Int) {
        downloadProgressSizes.remove(fileId)
        lastProgressEmittedAtMs.remove(fileId)
        lastProgressEmittedPercent.remove(fileId)
        pausedDownloadIds.remove(fileId)
        avatarDownloadsInFlight.remove(fileId)
        if (wallpaperThemeFlowDelegate.isInitialized()) {
            wallpaperThemeFlow.clearDownloadInFlight(fileId)
        }
    }

    private fun trimInactiveDownloadProgressSizes() {
        val activeIds =
            _downloadProgress.value.values
                .filter { it.isActive || it.isPaused }
                .map { it.fileId }
                .toSet()
        downloadProgressSizes.keys.removeIf { fileId ->
            fileId !in activeIds &&
                fileId !in pausedDownloadIds &&
                !fileDownloadWaiters.containsKey(fileId)
        }
    }

    data class ChatMessageSearchParams(
        val chatId: Long,
        val query: String = "",
        val attachmentFilter: SearchFilterPolicy.AttachmentFilter = SearchFilterPolicy.AttachmentFilter.ALL,
        val senderUserId: Long? = null,
        val senderNameFilter: String? = null,
        val minDate: Int = 0,
        val maxDate: Int = 0,
        val fromMessageId: Long = 0L,
        val limit: Int = 20,
    )

    // =========================================================================
    // In-Chat Message Search
    // =========================================================================
    fun searchChatMessages(
        chatId: Long,
        query: String,
        onResult: (List<MessageSearchResult>) -> Unit,
    ) = searchFlow.searchChatMessages(chatId, query, onResult)

    fun searchChatMessagesFiltered(
        params: ChatMessageSearchParams,
        onResult: (SearchOutcome<MessageSearchResult>) -> Unit,
    ) = searchFlow.searchChatMessagesFiltered(params, onResult)

    fun findNextUnreadMention(
        chatId: Long,
        fromMessageId: Long = 0L,
        onResult: (Long?) -> Unit,
    ) = searchFlow.findNextUnreadMention(chatId, fromMessageId, onResult)

    fun findNextUnreadReaction(
        chatId: Long,
        fromMessageId: Long = 0L,
        onResult: (Long?) -> Unit,
    ) = searchFlow.findNextUnreadReaction(chatId, fromMessageId, onResult)

    // =========================================================================
    // Shared-Media Browser (parity queue B9)
    // =========================================================================

    /**
     * One page of a chat's shared media in [category], newest
     * first, via SearchChatMessages with the matching
     * SearchMessagesFilter (javap-verified against tdlib core
     * 0.1.3, including FoundChatMessages.nextFromMessageId as the
     * older-page cursor). Pass [fromMessageId] 0 for the newest
     * page, then the previous page's nextFromMessageId. Null when
     * TDLib is down or the search fails, so the caller can say so
     * instead of claiming the chat has none.
     */
    fun loadSharedMedia(
        chatId: Long,
        category: SharedMediaPolicy.Category,
        fromMessageId: Long,
        onResult: (SharedMediaPolicy.Page?) -> Unit,
    ) = sharedMediaFlow.loadSharedMedia(chatId, category, fromMessageId, onResult)

    /**
     * Jump the conversation to one known message (shared-media
     * selection): merge the message and a history page ending at
     * it, same as jumpToDate, and report success so the caller can
     * scroll/focus through the pending-target path.
     */
    fun jumpToMessage(
        chatId: Long,
        messageId: Long,
        onResult: (Boolean) -> Unit,
    ) = sharedMediaFlow.jumpToMessage(chatId, messageId, onResult)

    fun loadUnreadWindow(
        chatId: Long,
        lastReadInboxMessageId: Long,
        onResult: (Boolean) -> Unit,
    ) = sharedMediaFlow.loadUnreadWindow(chatId, lastReadInboxMessageId, onResult)

    // =========================================================================
    // Chat History Management (Clear History & Delete Chat)
    // =========================================================================
    fun deleteChatHistory(
        chatId: Long,
        revoke: Boolean = false,
        removeFromChatList: Boolean = false,
        onComplete: (() -> Unit)? = null,
    ) = historyFlow.deleteChatHistory(chatId, revoke, removeFromChatList, onComplete)

    fun deleteChat(
        chatId: Long,
        chatType: ChatType,
        isSecretChat: Boolean = false,
        secretChatId: Int = 0,
        revoke: Boolean = false,
        deleteForAllMembers: Boolean = false,
        onComplete: (() -> Unit)? = null,
    ) = historyFlow.deleteChat(
        chatId,
        chatType,
        isSecretChat,
        secretChatId,
        revoke,
        deleteForAllMembers,
        onComplete,
    )

    fun deleteChats(
        chats: List<ChatModel>,
        revoke: Boolean = false,
        onResult: ((succeeded: Int, failed: Int, firstError: String?) -> Unit)? = null,
    ) = historyFlow.deleteChats(chats, revoke, onResult)

    // =========================================================================
    // Contact Management
    // =========================================================================
    fun loadContacts(onResult: ((List<ContactModel>) -> Unit)? = null) = contactManagementFlow.loadContacts(onResult)

    fun loadContactsOutcome(onResult: ((ListLoadOutcome<List<ContactModel>>) -> Unit)? = null) = contactManagementFlow.loadContactsOutcome(onResult)

    /**
     * Automatic contact sync, deferred off the startup path
     * (Joe-reported 1.1.6 startup, Dec 12 2026): Ready used to
     * read the whole phonebook and ImportContacts (~395 entries
     * on Joe's Schok) in the same breath as initial chat sync,
     * on every reconnect. Contacts do not need to land in the
     * first seconds; explicit Settings/permission syncs still
     * run immediately via force.
     */
    private fun scheduleAutoContactSync() = contactManagementFlow.scheduleAutoContactSync()

    fun syncContacts(
        force: Boolean = false,
        onComplete: ((Boolean, Int) -> Unit)? = null,
    ) = contactManagementFlow.syncContacts(force, onComplete)

    fun addContact(
        phoneNumber: String,
        firstName: String,
        lastName: String,
        onResult: (Boolean, String?) -> Unit,
    ) = contactManagementFlow.addContact(phoneNumber, firstName, lastName, onResult)

    fun saveContact(
        userId: Long,
        firstName: String,
        lastName: String,
        phoneNumber: String = "",
        sharePhoneNumber: Boolean = false,
        onResult: (Boolean, String?) -> Unit,
    ) = contactManagementFlow.saveContact(userId, firstName, lastName, phoneNumber, sharePhoneNumber, onResult)

    fun removeContact(
        userId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) = contactManagementFlow.removeContact(userId, onResult)

    fun clearImportedContacts(onResult: (Boolean, String?) -> Unit) = contactManagementFlow.clearImportedContacts(onResult)

    fun sharePhoneNumber(
        userId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) = contactManagementFlow.sharePhoneNumber(userId, onResult)

    // =========================================================================
    // User Profile Management (View & Edit Profile)
    // =========================================================================
    fun loadCurrentUser(onResult: ((UserProfileModel?) -> Unit)? = null) = userProfileFlow.loadCurrentUser(onResult)

    fun updateProfile(
        firstName: String,
        lastName: String,
        bio: String,
        username: String,
        birthdate: ProfileBirthdate? = null,
        personalChatId: Long = 0L,
        onResult: (Boolean, String?) -> Unit,
    ) = userProfileFlow.updateProfile(
        firstName = firstName,
        lastName = lastName,
        bio = bio,
        username = username,
        birthdate = birthdate,
        personalChatId = personalChatId,
        onResult = onResult,
    )

    fun loadSuitablePersonalChats(onResult: (List<PersonalChatOption>, String?) -> Unit) = userProfileFlow.loadSuitablePersonalChats(onResult)

    /**
     * C12: set the account's own profile photo from a local
     * file (already copied into the cache by the picker route).
     * isPublic = false sets the main photo, so the existing
     * profile-photo privacy setting still decides who sees it.
     */
    fun setProfilePhoto(
        filePath: String,
        onResult: (Boolean, String?) -> Unit,
    ) = userProfileFlow.setProfilePhoto(filePath, onResult)

    /**
     * C12: delete the current profile photo by the id TDLib
     * last reported for the account. Refuses when no photo id
     * is known, so it can never delete the wrong thing.
     */
    fun deleteProfilePhoto(onResult: (Boolean, String?) -> Unit) = userProfileFlow.deleteProfilePhoto(onResult)

    /**
     * D1: ask Telegram to send a change-phone-number code to
     * [newNumber] (already normalized by ChangePhonePolicy).
     * TDLib core 0.1.3 has no ChangePhoneNumber call; the shape
     * is SendPhoneNumberCode with PhoneNumberCodeTypeChange.
     * Goes through sendQuery, never the shared onResult auth
     * handler (its Ok/Error branches clear the auth safeguard
     * and set login errors — the CI-730 trap). The number and
     * the code are never logged.
     */
    fun startChangePhoneNumber(
        newNumber: String,
        onResult: (Boolean, String?) -> Unit,
    ) = userProfileFlow.startChangePhoneNumber(newNumber, onResult)

    /**
     * D1: finish the phone-number change with the code sent to
     * the new number. A wrong code is a plain-words error and
     * leaves the pending change alive so the user can retry.
     * On success the current-user profile is refreshed so the
     * Settings label shows the new masked number.
     */
    fun checkChangePhoneNumberCode(
        code: String,
        onResult: (Boolean, String?) -> Unit,
    ) = userProfileFlow.checkChangePhoneNumberCode(code, onResult)

    /** D1: ask Telegram to send a fresh change code. */
    fun resendChangePhoneNumberCode(onResult: (Boolean, String?) -> Unit) = userProfileFlow.resendChangePhoneNumberCode(onResult)

    // =========================================================================
    // Group Administration: Add Member
    // =========================================================================
    fun addChatMember(
        chatId: Long,
        userId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) = chatOpsFlow.addChatMember(chatId, userId, onResult)

    fun removeChatActionBar(
        chatId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) = chatOpsFlow.removeChatActionBar(chatId, onResult)

    fun getChatAvailableMessageSenders(
        chatId: Long,
        onResult: (List<AvailableMessageSender>?, String?) -> Unit,
    ) = chatOpsFlow.getChatAvailableMessageSenders(chatId, onResult)

    fun setChatMessageSender(
        chatId: Long,
        sender: AvailableMessageSender,
        onResult: (Boolean, String?) -> Unit,
    ) = chatOpsFlow.setChatMessageSender(chatId, sender, onResult)

    // =========================================================================
    // Active Sessions & Devices Security
    // =========================================================================
    fun loadActiveSessions(onResult: (List<SessionModel>) -> Unit) = accountSecurityFlow.loadActiveSessions(onResult)

    fun loadActiveSessionsWithTtl(onResult: (AccountSecurityFlow.ActiveSessionsResult) -> Unit) = accountSecurityFlow.loadActiveSessionsWithTtl(onResult)

    fun loadActiveSessionsWithTtlOutcome(onResult: (ListLoadOutcome<AccountSecurityFlow.ActiveSessionsResult>) -> Unit) {
        accountSecurityFlow.loadActiveSessionsWithTtlOutcome(onResult)
    }

    fun confirmQrCodeAuthentication(
        link: String,
        onResult: (SessionModel?, String?) -> Unit,
    ) = accountSecurityFlow.confirmQrCodeAuthentication(link, onResult)

    fun setInactiveSessionTtl(
        days: Int,
        onResult: (Boolean, String?) -> Unit,
    ) = accountSecurityFlow.setInactiveSessionTtl(days, onResult)

    fun terminateAllOtherSessions(onResult: (Boolean, String?) -> Unit) = accountSecurityFlow.terminateAllOtherSessions(onResult)

    fun terminateSession(
        sessionId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) = accountSecurityFlow.terminateSession(sessionId, onResult)

    fun loadConnectedWebsites(onResult: (List<ConnectedWebsiteModel>, String?) -> Unit) = accountSecurityFlow.loadConnectedWebsites(onResult)

    fun disconnectWebsite(
        websiteId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) = accountSecurityFlow.disconnectWebsite(websiteId, onResult)

    fun disconnectAllWebsites(onResult: (Boolean, String?) -> Unit) = accountSecurityFlow.disconnectAllWebsites(onResult)

    // =========================================================================
    // Storage & Media Cache Cleaner
    // =========================================================================
    fun clearMediaCache(
        ttlDays: Int = 0,
        onResult: (Boolean, Long) -> Unit,
    ) = chatOpsFlow.clearMediaCache(ttlDays, onResult)

    fun pruneMediaCacheByPolicy(
        maxBytes: Long = StorageManager.getMediaCacheMaxBytes(context),
        ttlDays: Int = StorageManager.getKeepMediaDuration(context).days,
        immunityDelaySeconds: Int = -1,
        onResult: (Boolean, Long) -> Unit = { _, _ -> },
    ) = chatOpsFlow.pruneMediaCacheByPolicy(maxBytes, ttlDays, immunityDelaySeconds, onResult)

    fun getStorageStatistics(
        chatLimit: Int = ChatOpsFlow.DEFAULT_STORAGE_CHAT_LIMIT,
        onResult: (com.teleflip.app.storage.StorageUsageSummary?, String?) -> Unit,
    ) = chatOpsFlow.getStorageStatistics(chatLimit, onResult)

    fun getNetworkStatistics(
        onlyCurrent: Boolean = false,
        onResult: (com.teleflip.app.storage.NetworkUsageSummary?, String?) -> Unit,
    ) = chatOpsFlow.getNetworkStatistics(onlyCurrent, onResult)

    fun resetNetworkStatistics(onResult: (Boolean, String?) -> Unit) = chatOpsFlow.resetNetworkStatistics(onResult)

    fun optimizeStorageCache(
        chatIds: LongArray = longArrayOf(),
        mediaCategories: List<com.teleflip.app.storage.StorageMediaCategory> = emptyList(),
        onResult: (Boolean, Long, String?) -> Unit,
    ) = chatOpsFlow.optimizeStorageCache(chatIds, mediaCategories, onResult)

    fun isAutoDownloadSynced(): Boolean = autoDownloadSyncFlow.isSyncedWithTelegram()

    fun getAutoDownloadPresetPolicy(preset: com.teleflip.app.storage.AutoDownloadPreset): com.teleflip.app.storage.NetworkAutoDownloadPolicy {
        return autoDownloadSyncFlow.getPresetPolicy(preset)
    }

    fun fetchAutoDownloadPresets(onResult: ((Boolean) -> Unit)? = null) = autoDownloadSyncFlow.fetchPresets(onResult)

    fun syncAutoDownloadSettings(
        network: com.teleflip.app.storage.AutoDownloadNetwork,
        policy: com.teleflip.app.storage.NetworkAutoDownloadPolicy,
        onResult: ((Boolean) -> Unit)? = null,
    ) = autoDownloadSyncFlow.syncSettings(network, policy, onResult)

    fun isAutoSaveSynced(): Boolean = autoSaveSyncFlow.isSyncedWithTelegram()

    fun fetchAutoSaveSettings(onResult: ((Boolean) -> Unit)? = null) = autoSaveSyncFlow.fetchSettings(onResult)

    fun flushPendingAutoSaveSync(onResult: ((Boolean) -> Unit)? = null) = autoSaveSyncFlow.flushPendingSyncIfNeeded(onResult)

    fun syncAutoSaveScope(
        scope: com.teleflip.app.storage.AutoSaveScope,
        rule: com.teleflip.app.storage.AutoSaveScopeRule,
        onResult: ((Boolean) -> Unit)? = null,
    ) = autoSaveSyncFlow.syncScope(scope, rule, onResult)

    fun syncAutoSaveChatException(
        chatId: Long,
        rule: com.teleflip.app.storage.AutoSaveScopeRule?,
        onResult: ((Boolean) -> Unit)? = null,
    ) = autoSaveSyncFlow.syncChatException(chatId, rule, onResult)

    fun clearAutoSaveExceptions(onResult: ((Boolean) -> Unit)? = null) = autoSaveSyncFlow.clearExceptions(onResult)

    fun pushAutoSaveConfig(
        config: com.teleflip.app.storage.AutoSaveGalleryConfig,
        onResult: ((Boolean) -> Unit)? = null,
    ) = autoSaveSyncFlow.pushFullConfig(config, onResult)

    // Storage-location switch lives in StorageSwitchFlow (CODE-01
    // slice 111); this stub keeps the original signature.
    fun switchStorageLocation(
        newType: com.teleflip.app.storage.StorageLocationType,
        onComplete: (Boolean, String) -> Unit,
    ) = storageSwitchFlow.switchStorageLocation(newType, onComplete)

    // =========================================================================
    // Telegram API ToS §1.4 Compliance: Read receipts
    // Messages must be marked as read when viewed — no "ghost mode".
    // forceRead defaults to false: TDLib then marks read only when the
    // chat is actually open (source null guesses from the open state).
    // Only the explicit "Mark as Read" menu action passes true, because
    // that chat is closed (the user is on the chat list) and the mark is
    // deliberate. Joe-reported 1.0.7 bug (d): the automatic paths used
    // to force-read unconditionally, so a backgrounded conversation
    // marked every incoming message read while Joe was not looking.
    // =========================================================================
    fun markMessagesAsRead(
        chatId: Long,
        messageIds: LongArray,
        forceRead: Boolean = false,
        forumTopicId: Long = 0L,
    ) = chatOpsFlow.markMessagesAsRead(chatId, messageIds, forceRead, forumTopicId)

    fun openMessageContent(
        chatId: Long,
        messageId: Long,
    ) = chatOpsFlow.openMessageContent(chatId, messageId)

    fun readAllChatMentions(
        chatId: Long,
        onResult: ((Boolean) -> Unit)? = null,
    ) = chatOpsFlow.readAllChatMentions(chatId, onResult)

    fun readAllChatReactions(
        chatId: Long,
        onResult: ((Boolean) -> Unit)? = null,
    ) = chatOpsFlow.readAllChatReactions(chatId, onResult)

    fun readAllChatPollVotes(
        chatId: Long,
        onResult: ((Boolean) -> Unit)? = null,
    ) = chatOpsFlow.readAllChatPollVotes(chatId, onResult)

    // Chat actions live in ChatActionFlow (CODE-01 slice 70);
    // these stubs keep every call site and signature unchanged.
    fun sendChatAction(
        chatId: Long,
        action: TdApi.ChatAction,
        messageThreadId: Long = 0L,
    ) = chatActionFlow.sendChatAction(chatId, action, messageThreadId)

    fun sendTypingAction(
        chatId: Long,
        messageThreadId: Long = 0L,
    ) = chatActionFlow.sendTypingAction(chatId, messageThreadId)

    fun cancelTypingAction(
        chatId: Long,
        messageThreadId: Long = 0L,
    ) = chatActionFlow.cancelTypingAction(chatId, messageThreadId)

    fun getActiveChatAction(
        chatId: Long,
        messageThreadId: Long = 0L,
    ): String = chatActionFlow.getActiveChatAction(chatId, messageThreadId)

    internal fun handleChatActionUpdate(update: TdApi.UpdateChatAction) = chatActionFlow.handleChatActionUpdate(update)

    private fun clearChatActionForSender(
        chatId: Long,
        sender: TdApi.MessageSender?,
    ) = chatActionFlow.clearChatActionForSender(chatId, sender)

    private fun clearAllChatActions() = chatActionFlow.clearAllChatActions()

    // =========================================================================
    // Telegram API ToS §3.3 Compliance: Sponsored messages
    // If channel content is shown, official sponsored messages must be included
    // =========================================================================
    fun loadSponsoredMessages(chatId: Long) = chatOpsFlow.loadSponsoredMessages(chatId)

    fun getUserPhoneNumber(userId: Long): String? = userPhoneCache[userId]

    fun getDirectChatUserId(chatId: Long): Long? = chatIdToUserId[chatId] ?: if (chatId > 0) chatId else null

    fun forwardMessage(
        fromChatId: Long,
        toChatId: Long,
        messageId: Long,
        sendCopy: Boolean = false,
        removeCaption: Boolean = false,
        onComplete: ((Boolean) -> Unit)? = null,
    ) = chatOpsFlow.forwardMessage(fromChatId, toChatId, messageId, sendCopy, removeCaption, onComplete)

    fun sendForwardComment(
        chatId: Long,
        text: String,
        onComplete: ((Boolean, String?) -> Unit)? = null,
    ) = chatOpsFlow.sendForwardComment(chatId, text, onComplete)

    fun downloadFilePriority(fileId: Int) = downloadFlow.downloadFilePriority(fileId)

    fun setDownloadPaused(
        fileId: Int,
        paused: Boolean,
    ) = downloadFlow.setDownloadPaused(fileId, paused)

    fun cancelDownload(fileId: Int) = downloadFlow.cancelDownload(fileId)

    fun requestEphemeralFileDownload(
        fileId: Int,
        priority: Int = 1,
    ): Boolean = downloadFlow.requestEphemeralDownload(fileId, priority)

    fun cancelEphemeralFileDownload(fileId: Int): Boolean = downloadFlow.cancelEphemeralDownload(fileId)

    fun cancelAllDownloads() = downloadFlow.cancelAllDownloads()

    fun retryDownload(fileId: Int) = downloadFlow.retryDownload(fileId)

    fun dismissFailedDownload(fileId: Int) = downloadFlow.dismissFailedDownload(fileId)

    fun retryAllFailedDownloads() = downloadFlow.retryAllFailedDownloads()

    fun clearFailedDownloads() = downloadFlow.clearFailedDownloads()

    private fun clearPendingDownload(fileId: Int) = downloadFlow.clearPendingDownload(fileId)

    @androidx.annotation.VisibleForTesting
    internal suspend fun resumePendingDownloads() = downloadFlow.resumePendingDownloads()

    private val avatarDownloadsInFlight =
        java.util.concurrent.ConcurrentHashMap
            .newKeySet<Int>()

    private fun requestFileDownload(
        fileId: Int,
        priority: Int = 32,
        recordPending: Boolean = true,
    ) = downloadFlow.requestFileDownload(fileId, priority, recordPending)

    // Call API lives in CallFlow (CODE-01 slice 113).
    fun initiateTelegramCall(
        userId: Long,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) = callFlow.initiateTelegramCall(userId, onResult)

    fun acceptCall(
        callId: Int,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) = callFlow.acceptCall(callId, onResult)

    // Route the discard back through this stub (the pre-slice-113
    // self-call) so callers/tests observing discardCall see it.
    fun endCurrentCall() {
        if (groupCallFlowDelegate.isInitialized() && groupCallFlow.hasOngoingGroupCall) {
            groupCallFlow.leaveGroupCall()
        }
        callFlow.endCurrentCall { callId, durationSec -> discardCall(callId, durationSec) }
    }

    fun stopDialTone() = callFlow.stopDialTone()

    fun discardCall(
        callId: Int,
        durationSec: Int = 0,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) = callFlow.discardCall(callId, durationSec, onResult)

    fun updateCallAudioState(
        isMuted: Boolean? = null,
        isSpeakerOn: Boolean? = null,
        audioRoute: CallAudioRoute? = null,
    ) = callFlow.updateCallAudioState(isMuted, isSpeakerOn, audioRoute)

    fun selectCallAudioRoute(route: CallAudioRoute) = callFlow.selectCallAudioRoute(route)

    fun refreshCallAudioRoutes() = callFlow.refreshCallAudioRoutes()

    fun updateCallDuration(durationSec: Int) = callFlow.updateCallDuration(durationSec)

    fun handleCallUpdate(call: TdApi.Call) = callFlow.handleCallUpdate(call)

    // Call-history log lives in CallLogFlow (CODE-01
    // slice 129); this stub keeps the original signature
    // and defaults (CallsScreen + TelegramCallHistoryTest).
    fun searchCallMessages(
        offset: String = "",
        limit: Int = 30,
        onlyMissed: Boolean = false,
        onResult: (CallLogPage?, String?) -> Unit,
    ) = callLogFlow.searchCallMessages(offset, limit, onlyMissed, onResult)

    fun deleteCallMessage(
        chatId: Long,
        messageId: Long,
        revoke: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) = callLogFlow.deleteCallMessage(chatId, messageId, revoke, onResult)

    fun deleteAllCallMessages(
        revoke: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) = callLogFlow.deleteAllCallMessages(revoke, onResult)

    private val callLogFlow: CallLogFlow by lazy {
        CallLogFlow(
            scope = scope,
            tdClient = { tdClient },
            chatMap = chatMap,
            userCache = userCache,
            getDirectChatUserId = { chatId -> getDirectChatUserId(chatId) },
            formatTime = { millis -> formatTime(millis) },
        )
    }

    fun loadChatProfile(
        chatId: Long,
        onResult: (ChatProfile) -> Unit,
    ) = chatProfileFlow.loadChatProfile(chatId, onResult)

    fun loadGroupsInCommon(
        userId: Long,
        offsetChatId: Long = 0L,
        limit: Int = 100,
        onResult: (List<ChatModel>, String?) -> Unit,
    ) = chatProfileFlow.loadGroupsInCommon(userId, offsetChatId, limit, onResult)

    fun getPersistedMutedChatIds(): MutableSet<String> = notificationMuteFlow.getPersistedMutedChatIds()

    internal fun flushNotificationMuteWritesForTesting() = notificationMuteFlow.flushPendingWrites()

    fun persistChatMuted(
        chatId: Long,
        isMuted: Boolean,
    ) = notificationMuteFlow.persistChatMuted(chatId, isMuted)

    fun isNotificationSettingsMuted(
        settings: TdApi.ChatNotificationSettings?,
        chatType: ChatType = ChatType.DIRECT,
    ): Boolean = notificationMuteFlow.isNotificationSettingsMuted(settings, chatType)

    fun isChatMuted(chatId: Long): Boolean = notificationMuteFlow.isChatMuted(chatId)

    fun getPersistedMutedSoundChatIds(): MutableSet<String> = notificationMuteFlow.getPersistedMutedSoundChatIds()

    fun persistChatSoundMuted(
        chatId: Long,
        isMuted: Boolean,
    ) = notificationMuteFlow.persistChatSoundMuted(chatId, isMuted)

    fun isChatSoundMuted(chatId: Long): Boolean = notificationMuteFlow.isChatSoundMuted(chatId)

    fun getChatSoundUri(chatId: Long): String? = notificationMuteFlow.getChatSoundUri(chatId)

    fun persistChatSoundUri(
        chatId: Long,
        uri: String?,
    ) = notificationMuteFlow.persistChatSoundUri(chatId, uri)

    fun handleChatNotificationSettingsUpdated(
        chatId: Long,
        notificationSettings: TdApi.ChatNotificationSettings,
    ) = notificationMuteFlow.handleChatNotificationSettingsUpdated(chatId, notificationSettings)

    fun handleScopeNotificationSettingsUpdated(
        scope: TdApi.NotificationSettingsScope,
        notificationSettings: TdApi.ScopeNotificationSettings,
    ) = notificationMuteFlow.handleScopeNotificationSettingsUpdated(scope, notificationSettings)

    fun loadScopeNotificationSettings() = notificationMuteFlow.loadScopeNotificationSettings()

    @Volatile
    var isAppInForeground: Boolean = false

    fun isScopeMuted(scope: TdApi.NotificationSettingsScope): Boolean = notificationMuteFlow.isScopeMuted(scope)

    fun isScopeShowPreview(scope: TdApi.NotificationSettingsScope): Boolean = notificationMuteFlow.isScopeShowPreview(scope)

    fun isScopeSoundMuted(scope: TdApi.NotificationSettingsScope): Boolean = notificationMuteFlow.isScopeSoundMuted(scope)

    fun getScopeSoundUri(scope: TdApi.NotificationSettingsScope): String? = notificationMuteFlow.getScopeSoundUri(scope)

    fun setScopeSoundUri(
        scope: TdApi.NotificationSettingsScope,
        uri: String?,
    ) = notificationMuteFlow.setScopeSoundUri(scope, uri)

    fun isScopeVibrateEnabled(scope: TdApi.NotificationSettingsScope): Boolean = notificationMuteFlow.isScopeVibrateEnabled(scope)

    fun setScopeVibrateEnabled(
        scope: TdApi.NotificationSettingsScope,
        enabled: Boolean,
    ) = notificationMuteFlow.setScopeVibrateEnabled(scope, enabled)

    fun isScopeDisablePinnedMessages(scope: TdApi.NotificationSettingsScope): Boolean = notificationMuteFlow.isScopeDisablePinnedMessages(scope)

    fun isScopeDisableMentions(scope: TdApi.NotificationSettingsScope): Boolean = notificationMuteFlow.isScopeDisableMentions(scope)

    fun getChatVibrateEnabled(chatId: Long): Boolean? = notificationMuteFlow.getChatVibrateEnabled(chatId)

    fun setChatVibrateEnabled(
        chatId: Long,
        enabled: Boolean?,
    ) = notificationMuteFlow.setChatVibrateEnabled(chatId, enabled)

    fun getBadgeCounterPrefs(): BadgeCounterPrefs = notificationMuteFlow.getBadgeCounterPrefs()

    fun setBadgeCounterPrefs(prefs: BadgeCounterPrefs) = notificationMuteFlow.setBadgeCounterPrefs(prefs)

    fun getInAppNotificationPrefs(): InAppNotificationPrefs = notificationMuteFlow.getInAppNotificationPrefs()

    fun setInAppNotificationPrefs(prefs: InAppNotificationPrefs) = notificationMuteFlow.setInAppNotificationPrefs(prefs)

    fun computeUnreadBadgeCount(): Int = notificationMuteFlow.computeUnreadBadgeCount()

    fun resolveEffectiveSoundMuted(
        chatId: Long,
        chatTypeOverride: ChatType? = null,
    ): Boolean = notificationMuteFlow.resolveEffectiveSoundMuted(chatId, chatTypeOverride)

    fun resolveEffectiveSoundUri(
        chatId: Long,
        chatTypeOverride: ChatType? = null,
    ): String? = notificationMuteFlow.resolveEffectiveSoundUri(chatId, chatTypeOverride)

    fun resolveEffectiveVibrateEnabled(
        chatId: Long,
        chatTypeOverride: ChatType? = null,
    ): Boolean = notificationMuteFlow.resolveEffectiveVibrateEnabled(chatId, chatTypeOverride)

    fun getScopeNotificationSettings(scope: TdApi.NotificationSettingsScope): TdApi.ScopeNotificationSettings {
        return notificationMuteFlow.getScopeNotificationSettings(scope)
    }

    fun setScopeNotificationSettings(
        scope: TdApi.NotificationSettingsScope,
        muteFor: Int,
        showPreview: Boolean,
        disablePinnedMessageNotifications: Boolean? = null,
        disableMentionNotifications: Boolean? = null,
        isSoundMuted: Boolean? = null,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) = notificationMuteFlow.setScopeNotificationSettings(
        scopeType = scope,
        muteFor = muteFor,
        showPreview = showPreview,
        disablePinnedMessageNotifications = disablePinnedMessageNotifications,
        disableMentionNotifications = disableMentionNotifications,
        isSoundMuted = isSoundMuted,
        onResult = onResult,
    )

    fun getChatNotificationSettingsExceptions(
        scope: TdApi.NotificationSettingsScope,
        compareSound: Boolean = true,
        onResult: (List<NotificationExceptionChat>, String?) -> Unit,
    ) = notificationMuteFlow.getChatNotificationSettingsExceptions(scope, compareSound, onResult)

    fun resetAllNotificationSettings(onResult: ((Boolean, String?) -> Unit)? = null) = notificationMuteFlow.resetAllNotificationSettings(onResult)

    fun isNotificationSettingsShowPreview(
        settings: TdApi.ChatNotificationSettings?,
        chatType: ChatType = ChatType.DIRECT,
    ): Boolean = notificationMuteFlow.isNotificationSettingsShowPreview(settings, chatType)

    fun shouldShowChatPreview(chatId: Long): Boolean = notificationMuteFlow.shouldShowChatPreview(chatId)

    fun setNetworkType(type: TdApi.NetworkType) {
        val typeClass = type.javaClass
        val client =
            synchronized(networkTypeLock) {
                val current = activeTdClient ?: return
                if (lastNetworkTypeClass == typeClass) return
                lastNetworkTypeClass = typeClass
                current
            }
        client.send(TdApi.SetNetworkType(type)) { /* no-op */ }
    }

    fun toggleChatMute(
        chatId: Long,
        currentMuted: Boolean,
        onResult: ((Boolean) -> Unit)? = null,
    ) = notificationMuteFlow.toggleChatMute(chatId, currentMuted, onResult)

    fun setChatNotificationMute(
        chatId: Long,
        muteForSeconds: Int,
        onResult: ((Boolean) -> Unit)? = null,
    ) = notificationMuteFlow.setChatNotificationMute(chatId, muteForSeconds, onResult)

    fun setChatsNotificationMute(
        chatIds: Collection<Long>,
        muteForSeconds: Int,
        onResult: ((succeeded: Int, failed: Int) -> Unit)? = null,
    ) = notificationMuteFlow.setChatsNotificationMute(chatIds, muteForSeconds, onResult)

    fun setChatNotificationSettings(
        chatId: Long,
        muteForSeconds: Int,
        isSoundMuted: Boolean = false,
        customSoundUri: String? = null,
        soundId: Long = if (isSoundMuted) 0L else 1L,
        onResult: ((Boolean) -> Unit)? = null,
    ) = notificationMuteFlow.setChatNotificationSettings(
        chatId,
        muteForSeconds,
        isSoundMuted,
        customSoundUri,
        soundId,
        onResult,
    )

    // =========================================================================
    // Blocked Users Management
    // =========================================================================
    fun loadBlockedUsers(onResult: (List<ContactModel>) -> Unit) = accountSecurityFlow.loadBlockedUsers(onResult)

    fun loadBlockedUsersOutcome(onResult: (ListLoadOutcome<List<ContactModel>>) -> Unit) = accountSecurityFlow.loadBlockedUsersOutcome(onResult)

    fun blockUser(
        userId: Long,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) = accountSecurityFlow.blockUser(userId, onResult)

    fun unblockUser(
        userId: Long,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) = accountSecurityFlow.unblockUser(userId, onResult)

    // Session teardown lives in SessionTeardownFlow
    // (CODE-01 slice 131); stubs keep the original signatures.
    private fun clearCallSession() = sessionTeardownFlow.clearCallSession()

    fun logOut() = sessionTeardownFlow.logOut()

    fun close() {
        unregisterClockFormatObserver()
        sessionTeardownFlow.close()
    }

    private val sessionTeardownFlow: SessionTeardownFlow by lazy {
        SessionTeardownFlow(
            context = context,
            scope = scope,
            tag = tag,
            tdClient = { tdClient },
            resultHandler = this,
            clientLock = clientLock,
            isClosingClient = { isClosingClient },
            setIsClosingClient = { closing -> isClosingClient = closing },
            setReconnectPending = { pending -> reconnectPending = pending },
            currentUser = _currentUser,
            clearCallFlowSession = {
                callFlow.clearCallSession()
                if (groupCallFlowDelegate.isInitialized()) {
                    groupCallFlow.clearSession()
                }
            },
            clearPaidMediaQuotes = { paymentsFlow.clearPaidMediaQuotes() },
            clearAllChatActions = { clearAllChatActions() },
            clearAccountScopedState = { clearAccountScopedState() },
            start = { start() },
            clearMutePrefsForSlot = { slot -> notificationMuteFlow.clearSlotOnLogout(slot) },
        )
    }

    // TDLib update dispatch lives in UpdateDispatchFlow
    // (CODE-01 slice 128); the override stub keeps the
    // original signature (SubscriberCacheTest calls it).
    override fun onResult(obj: TdApi.Object?) = updateDispatchFlow.onResult(obj)

    private val updateDispatchFlow: UpdateDispatchFlow by lazy {
        UpdateDispatchFlow(
            scope = scope,
            tag = tag,
            authState = _authState,
            messages = _messages,
            activeLiveShares = _activeLiveShares,
            emojiChatThemes = _emojiChatThemes,
            availableMessageEffectIds = _availableMessageEffectIds,
            mutateChat = { chatId, transform ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false, transform = transform)
            },
            pollTargetsByPollId = pollTargetsByPollId,
            lastReadOutboxIds = lastReadOutboxIds,
            tdClient = { tdClient },
            resultHandler = this,
            setAuthQueryInProgress = { inProgress -> isAuthQueryInProgress = inProgress },
            applySupergroupForumState = { supergroup -> applySupergroupForumState(supergroup) },
            applyBasicGroupState = { basicGroup -> applyBasicGroupState(basicGroup) },
            applyBasicGroupFullInfo = { basicGroupId, info -> applyBasicGroupFullInfo(basicGroupId, info) },
            applySecretChatState = { secretChat -> applySecretChatState(secretChat) },
            handleDefaultReactionTypeUpdated = { reactionType -> reactionsFlow.applyDefaultReactionType(reactionType) },
            getChatIdForSupergroup = { supergroupId -> getChatIdForSupergroup(supergroupId) },
            updateSlowModeStateFromSupergroupInfo = { chatId, delaySeconds, expiresInSeconds ->
                updateSlowModeStateFromSupergroupInfo(chatId, delaySeconds, expiresInSeconds)
            },
            applyForumTopicInfo = { info -> applyForumTopicInfo(info) },
            applyForumTopicPin = { update -> applyForumTopicPin(update) },
            applyDirectMessagesTopic = { topic -> directMessagesTopicsFlow.applyDirectMessagesTopicUpdate(topic) },
            handleCallSignalingData = { callId, data -> callFlow.handleCallSignalingData(callId, data) },
            handleCallUpdate = { call -> handleCallUpdate(call) },
            handleGroupCallUpdate = { groupCall -> groupCallFlow.handleGroupCallUpdate(groupCall) },
            handleGroupCallParticipantUpdate = { groupCallId, participant ->
                groupCallFlow.handleGroupCallParticipantUpdate(groupCallId, participant)
            },
            applyChatActiveStories = { active -> applyChatActiveStories(active) },
            updateUserCache = { user -> updateUserCache(user) },
            applyUserStatus = { userId, status -> applyUserStatus(userId, status) },
            handleAuthState = { state -> handleAuthState(state) },
            handleConnectionState = { state -> handleConnectionState(state) },
            addOrUpdateChat = { chat -> addOrUpdateChat(chat) },
            updateChatLastMessage = { chatId, msg, positions -> updateChatLastMessage(chatId, msg, positions) },
            updateChatPosition = { chatId, position -> updateChatPosition(chatId, position) },
            applyChatTitle = { chatId, title -> applyChatTitle(chatId, title) },
            handleChatDraftUpdated = { chatId, draft -> handleChatDraftUpdated(chatId, draft) },
            handleChatActionUpdate = { update -> handleChatActionUpdate(update) },
            handleChatMessageAutoDeleteTimeUpdated = { chatId, autoDeleteTime ->
                handleChatMessageAutoDeleteTimeUpdated(chatId, autoDeleteTime)
            },
            handleChatNotificationSettingsUpdated = { chatId, settings ->
                handleChatNotificationSettingsUpdated(chatId, settings)
            },
            handleScopeNotificationSettingsUpdated = { scope, settings ->
                handleScopeNotificationSettingsUpdated(scope, settings)
            },
            handleAutosaveSettingsUpdated = { update -> autoSaveSyncFlow.handleAutosaveUpdate(update) },
            handleIncomingMessage = { msg -> handleIncomingMessage(msg) },
            recordChatWallpaper = { chatId, background -> recordChatWallpaper(chatId, background) },
            recordChatTheme = { chatId, theme -> recordChatTheme(chatId, theme) },
            pollOptions = { poll -> pollOptions(poll) },
            handleMessageContentUpdated = { chatId, messageId, newContent ->
                handleMessageContentUpdated(chatId, messageId, newContent)
            },
            handleMessageContentOpened = { chatId, messageId ->
                messageModelFlow.handleMessageContentOpened(chatId, messageId)
            },
            handleMessageEphemeralContentUpdated = { chatId, messageId, ephemeralContent ->
                messageModelFlow.handleMessageEphemeralContentUpdated(chatId, messageId, ephemeralContent)
            },
            handleMessageFactCheckUpdated = { chatId, messageId, factCheck ->
                messageModelFlow.handleMessageFactCheckUpdated(chatId, messageId, factCheck)
            },
            handleMessageMentionRead = { chatId, messageId ->
                messageModelFlow.handleMessageMentionRead(chatId, messageId)
            },
            handleMessageContainsUnreadPollVotesUpdated = { chatId, messageId, containsUnreadPollVotes ->
                messageModelFlow.handleMessageContainsUnreadPollVotesUpdated(
                    chatId,
                    messageId,
                    containsUnreadPollVotes,
                )
            },
            handleMessageUnreadReactionsUpdated = { chatId, messageId, unreadReactionCount ->
                messageModelFlow.handleMessageUnreadReactionsUpdated(
                    chatId,
                    messageId,
                    unreadReactionCount,
                )
            },
            handleMessageSuggestedPostInfoUpdated = { chatId, messageId, info ->
                messageModelFlow.handleMessageSuggestedPostInfoUpdated(chatId, messageId, info)
            },
            handleMessageEditedFlag = { chatId, messageId, editDate ->
                handleMessageEditedFlag(chatId, messageId, editDate)
            },
            reconcileSentMessage = { oldMessageId, message -> reconcileSentMessage(oldMessageId, message) },
            reportOperationError = { message -> reportOperationError(message) },
            handleChatsResult = { chatsResult -> chatLoadFlow.handleChatsResult(chatsResult) },
            clearLoadInFlight = { chatLoadFlow.clearLoadInFlight() },
            handleUpdateChatFolders = { infos, position -> handleUpdateChatFolders(infos, position) },
            handleChatFolderReceived = { folder -> handleChatFolderReceived(folder) },
            handleUpdateUnreadChatCount = { update -> handleUpdateUnreadChatCount(update) },
            handleMessagesList = { msgs -> handleMessagesList(msgs) },
            handleFileUpdate = { file -> handleFileUpdate(file) },
            clearAuthTimeoutSafeguard = { clearAuthTimeoutSafeguard() },
            retryConnection = { retryConnection() },
            resolveCachedSenderName = { sender -> resolveCachedSenderName(sender) },
            updateOutgoingPaidMessageStarCount = { chatId, starCount ->
                paidMessagePriceFlow.updateOutgoingPaidMessageStarCount(chatId, starCount)
            },
            compactIndexedMessagesIfNeeded = { retained -> fileReferenceIndex.compactIfNeeded(retained) },
            applySavedMessagesTopic = { update -> savedMessagesFlow.applyTopicUpdate(update) },
            applySavedMessagesTopicCount = { update -> savedMessagesFlow.applyTopicCountUpdate(update) },
            applySavedMessagesTags = { update -> savedMessagesFlow.applyTagsUpdate(update) },
            syncSavedMessageReactions = { msgId, reactions, canGetAdded ->
                savedMessagesFlow.updateScopedMessageReactions(msgId, reactions, canGetAdded)
            },
            removeSavedMessagesDeleted = { deletedIds -> savedMessagesFlow.removeDeletedScopedMessages(deletedIds) },
            onMessagePinPreviewSync = { chatId, messageId, isPinned ->
                if (isPinned) {
                    _messages.value[chatId]
                        ?.find { it.id == messageId }
                        ?.let { pinnedPreviewCache.put(chatId, PinnedBannerPolicy.previewFromMessage(it)) }
                } else {
                    pinnedPreviewCache.remove(chatId, messageId)
                }
            },
        )
    }

    // Auth-code + connection-state mapping live in
    // StateMappingFlow (CODE-01 slice 126); stubs keep the
    // original signatures.
    internal fun mapWaitCodeState(
        codeInfo: TdApi.AuthenticationCodeInfo?,
        nowMs: Long = System.currentTimeMillis(),
    ): AuthState.WaitCode = stateMappingFlow.mapWaitCodeState(codeInfo, nowMs)

    // Authorization-state handling lives in AuthStateFlow
    // (CODE-01 slice 122); stub keeps the original signature.
    private fun handleAuthState(state: TdApi.AuthorizationState) = authStateFlow.handleAuthState(state)

    private fun handleConnectionState(state: TdApi.ConnectionState) = stateMappingFlow.handleConnectionState(state)

    // User-cache updates live in UserCacheFlow
    // (CODE-01 slice 119); stubs keep the original signatures.
    fun updateUserCache(user: TdApi.User) = userCacheFlow.updateUserCache(user)

    private val pendingChats = mutableMapOf<Long, ChatModel>()

    fun cachedChat(chatId: Long): ChatModel? = synchronized(pendingChats) { pendingChats[chatId] } ?: chatMap[chatId]

    fun handleUserUpdate(user: TdApi.User) = userCacheFlow.handleUserUpdate(user)

    // Chat-model build lives in ChatModelFlow
    // (CODE-01 slice 121); stubs keep the original signatures.
    private fun cacheCreatedChat(chat: TdApi.Chat): ChatModel = chatModelFlow.cacheCreatedChat(chat)

    internal fun addOrUpdateChatForTesting(chat: TdApi.Chat) = addOrUpdateChat(chat)

    private fun addOrUpdateChat(chat: TdApi.Chat) = chatModelFlow.addOrUpdateChat(chat)

    // Chat-list flush + sort live in ChatListFlushFlow
    // (CODE-01 slice 120); stubs keep the original signatures.
    private fun scheduleChatListFlush(needsSort: Boolean = true) = chatListFlushFlow.scheduleChatListFlush(needsSort)

    @androidx.annotation.VisibleForTesting
    internal fun flushChatListNowForTesting() = chatListFlushFlow.flushChatListNowForTesting()

    @androidx.annotation.VisibleForTesting
    internal fun sortChatListInvocationCountForTesting(): Int = chatListFlushFlow.sortChatListInvocations.get()

    @androidx.annotation.VisibleForTesting
    internal fun resetSortChatListInvocationCountForTesting() {
        chatListFlushFlow.sortChatListInvocations.set(0)
    }

    // Chat-list position updates live in ChatPositionFlow
    // (CODE-01 slice 118); stubs keep the original signatures.
    private fun updateChatLastMessage(
        chatId: Long,
        msg: TdApi.Message?,
        positions: Array<TdApi.ChatPosition>? = null,
    ) = chatPositionFlow.updateChatLastMessage(chatId, msg, positions)

    private fun updateChatPosition(
        chatId: Long,
        position: TdApi.ChatPosition,
    ) = chatPositionFlow.updateChatPosition(chatId, position)

    private fun mainListPosition(positions: Array<TdApi.ChatPosition>) = chatPositionFlow.mainListPosition(positions)

    @androidx.annotation.VisibleForTesting
    internal fun sortChatList(chats: List<ChatModel>): List<ChatModel> = chatListFlushFlow.sortChatList(chats)

    @androidx.annotation.VisibleForTesting
    internal fun extractStickerInfo(content: TdApi.MessageContent?): Triple<String, Boolean, Long> = messageExtractFlow.extractStickerInfo(content)

    private fun extractVoiceTranscript(content: TdApi.MessageContent?): String = messageExtractFlow.extractVoiceTranscript(content)

    private fun extractFormatting(content: TdApi.MessageContent?): List<MessageFormatting> = messageExtractFlow.extractFormatting(content)

    private fun extractMediaMimeType(content: TdApi.MessageContent?): String = messageExtractFlow.extractMediaMimeType(content)

    // Message-model mapping/patching lives in MessageModelFlow
    // (CODE-01 slice 123); stubs keep the original signatures.
    private fun handleMessageContentUpdated(
        chatId: Long,
        messageId: Long,
        newContent: TdApi.MessageContent?,
    ) = messageModelFlow.handleMessageContentUpdated(chatId, messageId, newContent)

    private fun handleMessageEditedFlag(
        chatId: Long,
        messageId: Long,
        editDate: Int,
    ) = messageModelFlow.handleMessageEditedFlag(chatId, messageId, editDate)

    // Heap slice 5: per-chat read watermarks and old->new message
    // id reconciliation, LRU-bounded. Chat updates refresh the
    // watermark for every live chat, so eviction only drops chats
    // untouched for thousands of others; a replaced-id eviction
    // only matters if that stale id is re-delivered after 4096
    // newer replacements.
    private val lastReadOutboxIds = BoundedCache<Long, Long>(USER_SIDE_CACHE_LIMIT)

    private val replacedMessageIds =
        BoundedCache<Pair<Long, Long>, Long>(REPLACED_MESSAGE_CACHE_LIMIT)

    private fun reconcileSentMessage(
        oldMessageId: Long,
        message: TdApi.Message,
    ) = messageModelFlow.reconcileSentMessage(oldMessageId, message)

    // Heap slice 5: LRU-bounded; an evicted entry only means a
    // live UpdatePoll no longer patches that ancient poll row.
    // Companion reverse index (pollId -> {(chatId, messageId)})
    // stays bounded via onEvict; lock order is always
    // pollMessageIds -> pollTargetsByPollId.
    private val pollTargetsByPollId = HashMap<Long, MutableSet<Pair<Long, Long>>>()

    private val pollMessageIds =
        BoundedCache<Pair<Long, Long>, Long>(
            maxEntries = POLL_MESSAGE_CACHE_LIMIT,
            onEvict = { key, pollId ->
                synchronized(pollTargetsByPollId) {
                    val targets = pollTargetsByPollId[pollId]
                    if (targets != null) {
                        targets.remove(key)
                        if (targets.isEmpty()) {
                            pollTargetsByPollId.remove(pollId)
                        }
                    }
                }
            },
        )

    private fun pollOptions(poll: TdApi.Poll): List<PollOption> = messageModelFlow.pollOptions(poll)

    private fun toMessageModel(msg: TdApi.Message): MessageModel = messageModelFlow.toMessageModel(msg)

    fun messageEffectChoices(onResult: (List<MessageEffectPickerPolicy.Entry>) -> Unit) = messageModelFlow.messageEffectChoices(onResult)

    // Incoming-message handling lives in IncomingMessageFlow
    // (CODE-01 slice 116); stub keeps the original signature.
    private fun handleIncomingMessage(msg: TdApi.Message) = incomingMessageFlow.handleIncomingMessage(msg)

    // Messages-list merge lives in MessageListFlow (CODE-01
    // slice 115); stub keeps the original signature.
    private fun handleMessagesList(msgs: Array<TdApi.Message>) = messageListFlow.handleMessagesList(msgs)

    // File-update handling lives in FileUpdateFlow
    // (CODE-01 slice 117); stubs keep the original signatures.
    private fun removeDownloadProgress(fileId: Int) = fileUpdateFlow.removeDownloadProgress(fileId)

    private fun handleFileUpdate(file: TdApi.File) = fileUpdateFlow.handleFileUpdate(file)

    private fun extractLinkPreview(content: TdApi.MessageContent?): LinkPreviewSummary? = mediaFileInfoFlow.extractLinkPreview(content)

    private fun extractStarCount(content: TdApi.MessageContent?): Long = messageExtractFlow.extractStarCount(content)

    private fun extractIsPaidMediaLocked(content: TdApi.MessageContent?): Boolean = messageExtractFlow.extractIsPaidMediaLocked(content)

    internal fun extractHasSpoiler(content: TdApi.MessageContent?): Boolean = messageExtractFlow.extractHasSpoiler(content)

    internal var elapsedRealtimeMs: () -> Long = { SystemClock.elapsedRealtime() }

    enum class StarsPaymentErrorKind {
        INSUFFICIENT_STARS,
        QUOTE_EXPIRED,
        VERIFICATION_REQUIRED,
        NOT_INITIALIZED,
        GENERIC,
    }

    sealed class StarsPurchaseResult {
        object Success : StarsPurchaseResult()

        data class Failure(
            val kind: StarsPaymentErrorKind,
            val message: String,
            val requiredStars: Long = 0L,
            val code: Int = 0,
        ) : StarsPurchaseResult()
    }

    data class PaidMediaQuote(val token: String, val chatId: Long, val messageId: Long, val stars: Long, val formId: Long, val createdAt: Long)

    sealed class InvoiceQuote {
        data class Stars(
            val token: String,
            val chatId: Long,
            val messageId: Long,
            val formId: Long,
            val stars: Long,
            val title: String,
            val description: String,
            val sellerBotUserId: Long,
            val createdAt: Long,
            val subscriptionPeriodSeconds: Int = 0,
            val invoiceSlug: String = "",
        ) : InvoiceQuote()

        data class Unsupported(
            val chatId: Long,
            val messageId: Long,
            val details: InvoicePaymentPolicy.UnsupportedCheckout,
            val invoiceSlug: String = "",
        ) : InvoiceQuote()
    }

    data class PaymentReceiptSummary(
        val details: InvoicePaymentPolicy.ReceiptDetails,
    )

    // Payments subsystem lives in PaymentsFlow (CODE-01
    // slice 114); these stubs keep the original signatures.
    // The nested quote/result types and test-set clocks stay
    // here and reach the flow as import/lambda seams.
    fun quotePaidMedia(
        chatId: Long,
        messageId: Long,
        callback: (PaidMediaQuote?, String?) -> Unit,
    ) = paymentsFlow.quotePaidMedia(chatId, messageId, callback)

    fun purchasePaidMedia(
        quote: PaidMediaQuote,
        callback: (Boolean, String?) -> Unit,
    ) = paymentsFlow.purchasePaidMedia(quote, callback)

    fun purchasePaidMediaWithResult(
        quote: PaidMediaQuote,
        callback: (StarsPurchaseResult) -> Unit,
    ) = paymentsFlow.purchasePaidMediaWithResult(quote, callback)

    fun openPremiumBotChat(onResult: (ChatModel?, String?) -> Unit) = paymentsFlow.openPremiumBotChat(onResult)

    fun quoteInvoice(
        chatId: Long,
        messageId: Long,
        callback: (InvoiceQuote?, String?) -> Unit,
    ) = paymentsFlow.quoteInvoice(chatId, messageId, callback)

    fun quoteInvoiceByName(
        slug: String,
        callback: (InvoiceQuote?, String?) -> Unit,
    ) = paymentsFlow.quoteInvoiceByName(slug, callback)

    fun purchaseInvoice(
        quote: InvoiceQuote.Stars,
        callback: (Boolean, String?) -> Unit,
    ) = paymentsFlow.purchaseInvoice(quote, callback)

    fun purchaseInvoiceWithResult(
        quote: InvoiceQuote.Stars,
        callback: (StarsPurchaseResult) -> Unit,
    ) = paymentsFlow.purchaseInvoiceWithResult(quote, callback)

    fun refreshInvoiceMessage(
        chatId: Long,
        messageId: Long,
        callback: ((MessageModel?) -> Unit)? = null,
    ) = paymentsFlow.refreshInvoiceMessage(chatId, messageId, callback)

    fun loadPaymentReceipt(
        chatId: Long,
        messageId: Long,
        fallbackTitle: String = "",
        fallbackSeller: String = "",
        callback: (PaymentReceiptSummary?, String?) -> Unit,
    ) = paymentsFlow.loadPaymentReceipt(chatId, messageId, fallbackTitle, fallbackSeller, callback)

    data class SubscriptionInviteQuote(
        val token: String,
        val inviteLink: String,
        val stars: Long,
        val periodSeconds: Int,
        val formId: Long,
        val createdAt: Long,
    )

    internal var subscriptionQuoteClock: () -> Long = { SystemClock.elapsedRealtime() }

    fun quoteSubscriptionInvite(
        inviteLink: String,
        callback: (SubscriptionInviteQuote?, String?) -> Unit,
    ) = paymentsFlow.quoteSubscriptionInvite(inviteLink, callback)

    fun purchaseSubscriptionInvite(
        quote: SubscriptionInviteQuote,
        callback: (Boolean, String?) -> Unit,
    ) = paymentsFlow.purchaseSubscriptionInvite(quote, callback)

    fun purchaseSubscriptionInviteWithResult(
        quote: SubscriptionInviteQuote,
        callback: (StarsPurchaseResult) -> Unit,
    ) = paymentsFlow.purchaseSubscriptionInviteWithResult(quote, callback)

    fun unlockPaidMedia(
        chatId: Long,
        messageId: Long,
        callback: ((Boolean) -> Unit)? = null,
    ) = paymentsFlow.unlockPaidMedia(chatId, messageId, callback)

    private fun extractMediaCaption(content: TdApi.MessageContent?): String = messageExtractFlow.extractMediaCaption(content)

    // Media file resolution lives in MediaFileInfoFlow
    // (CODE-01 slice 124); stubs keep the original signatures.
    private fun extractMediaFileInfo(content: TdApi.MessageContent?): Pair<Int, String?> = mediaFileInfoFlow.extractMediaFileInfo(content)

    private fun extractPaidMediaItems(content: TdApi.MessageContent?): List<PaidMediaItem> = mediaFileInfoFlow.extractPaidMediaItems(content)

    private val downloadedFilePaths = BoundedCache<Int, String>(DOWNLOADED_PATH_CACHE_LIMIT)

    private fun localFilePath(file: TdApi.File): String? = mediaFileInfoFlow.localFilePath(file)

    private fun resolveFile(
        f: TdApi.File?,
        mediaType: com.teleflip.app.storage.AutoDownloadMediaType = com.teleflip.app.storage.AutoDownloadMediaType.FILES_AND_AUDIO,
    ): Pair<Int, String?> = mediaFileInfoFlow.resolveFile(f, mediaType)

    fun deleteMessage(
        chatId: Long,
        messageId: Long,
    ) = messageEditFlow.deleteMessage(chatId, messageId)

    private fun applyLocationFields(
        model: MessageModel,
        content: TdApi.MessageContent?,
    ): MessageModel = messageExtractFlow.applyLocationFields(model, content)

    private fun extractLatitude(content: TdApi.MessageContent?): Double = messageExtractFlow.extractLatitude(content)

    private fun extractLongitude(content: TdApi.MessageContent?): Double = messageExtractFlow.extractLongitude(content)

    private fun applyInvoiceFields(
        model: MessageModel,
        content: TdApi.MessageContent?,
    ): MessageModel = messageExtractFlow.applyInvoiceFields(model, content)

    private fun isNonEditContentUpdate(content: TdApi.MessageContent): Boolean = messageExtractFlow.isNonEditContentUpdate(content)

    private fun extractMediaType(content: TdApi.MessageContent?): MediaType = messageExtractFlow.extractMediaType(content)

    private fun extractMessageTextForMessage(msg: TdApi.Message?): String = messageExtractFlow.extractMessageTextForMessage(msg)

    private fun extractMessageText(content: TdApi.MessageContent?): String = messageExtractFlow.extractMessageText(content)

    /**
     * Phone clock-format flag (phase109), cached in [clockFormatCache] and
     * invalidated by a [ContentObserver] on [Settings.System.TIME_12_24] plus
     * [refreshClockFormat] on foreground resume. A context whose resources are
     * unavailable (mock contexts in unit tests) makes [DateFormat.is24HourFormat]
     * throw, so [ClockFormatCache] falls back to 24-hour instead of crashing.
     */
    fun is24HourClock(): Boolean = clockFormatCache.is24Hour()

    /** Refresh the cached 12/24-hour clock format flag (called on foreground resume). */
    fun refreshClockFormat() {
        clockFormatCache.refresh()
    }

    private fun registerClockFormatObserver() {
        runCatching {
            val uri = Settings.System.getUriFor(Settings.System.TIME_12_24) ?: return
            val resolver = context.contentResolver ?: return
            val observer =
                object : ContentObserver(null) {
                    override fun onChange(selfChange: Boolean) {
                        clockFormatCache.invalidate()
                    }
                }
            resolver.registerContentObserver(uri, false, observer)
            clockFormatObserver = observer
        }
    }

    private fun unregisterClockFormatObserver() {
        val observer = clockFormatObserver ?: return
        clockFormatObserver = null
        runCatching {
            context.contentResolver?.unregisterContentObserver(observer)
        }
    }

    private fun formatTime(millis: Long): String = formatTimeOfDay(millis, is24HourClock())

    private val paymentsFlow by lazy {
        PaymentsFlow(
            tdClient = { tdClient },
            userCache = userCache,
            elapsedRealtimeMs = { elapsedRealtimeMs() },
            subscriptionQuoteClock = { subscriptionQuoteClock() },
            messages = _messages,
            cacheCreatedChat = { chat -> cacheCreatedChat(chat) },
            toMessageModel = { msg -> toMessageModel(msg) },
            handleMessageContentUpdated = { chatId, messageId, content ->
                handleMessageContentUpdated(chatId, messageId, content)
            },
            extractIsPaidMediaLocked = { content -> extractIsPaidMediaLocked(content) },
        )
    }

    private val chatActionFlow by lazy {
        ChatActionFlow(
            scope = scope,
            chatMap = chatMap,
            userCache = userCache,
            currentUserId = { _currentUser.value?.userId },
            sendRequest = { request -> tdClient?.send(request, this) },
            publishChatList = { scheduleChatListFlush(needsSort = false) },
        )
    }

    private val wallpaperThemeFlowDelegate =
        lazy {
            WallpaperThemeFlow(
                scope = scope,
                tdClient = { tdClient },
                localFilePath = { file -> localFilePath(file) },
                requestFileDownload = { fileId, priority, recordPending ->
                    requestFileDownload(fileId, priority, recordPending)
                },
                openChatId = { openChatId },
            )
        }

    private val wallpaperThemeFlow: WallpaperThemeFlow
        get() = wallpaperThemeFlowDelegate.value

    private val inviteJoinFlow by lazy {
        InviteJoinFlow(
            scope = scope,
            tdClient = { tdClient },
            sendQuery = { query -> sendQuery(query) },
            userCache = userCache,
        )
    }

    private val statisticsPremiumFlow by lazy {
        StatisticsPremiumFlow(
            scope = scope,
            tdClient = { tdClient },
            sendQuery = { query -> sendQuery(query) },
            userCache = userCache,
        )
    }

    private val accountSecurityFlow by lazy {
        AccountSecurityFlow(
            scope = scope,
            tdClient = { tdClient },
            formatTime = { millis -> formatTime(millis) },
            userCache = userCache,
        )
    }

    private val contactManagementFlow by lazy {
        ContactManagementFlow(
            context = context,
            prefs = prefs,
            scope = scope,
            tdClient = { tdClient },
            chats = { _chats.value },
            setContacts = { contacts -> presenceFlow.setContacts(contacts) },
            applyUserStatus = { userId, status -> applyUserStatus(userId, status) },
            syncContactsEnabled = { syncContactsEnabled },
            tag = tag,
            userCache = userCache,
            applyUserStatuses = { statuses -> presenceFlow.applyUserStatuses(statuses, refreshContacts = false) },
            currentContacts = { contacts.value },
        )
    }

    private val userProfileFlow by lazy {
        UserProfileFlow(
            context = context,
            scope = scope,
            tdClient = { tdClient },
            sendQuery = { query -> sendQuery(query) },
            currentUser = { _currentUser.value },
            setCurrentUser = { user -> _currentUser.value = user },
            setCurrentUserIsPremium = { premium -> currentUserIsPremium = premium },
            isReady = { _authState.value is AuthState.Ready },
        )
    }

    private val sharedMediaFlow by lazy {
        SharedMediaFlow(
            scope = scope,
            tdClient = { tdClient },
            getSenderDisplayName = { message -> getSenderDisplayName(message) },
            extractMessageText = { content -> extractMessageText(content) },
            handleMessagesList = { msgs -> handleMessagesList(msgs) },
            loadMessages = { chatId, fromMessageId, limit, wholeChatHistory, offset ->
                loadMessages(chatId, fromMessageId, limit, wholeChatHistory, offset)
            },
            toMessageModel = { msg -> toMessageModel(msg) },
            onHistoryLoading = { chatId -> messageLoadFlow.markMessagesLoading(chatId) },
            onHistoryError = { chatId -> messageLoadFlow.markMessagesError(chatId) },
        )
    }

    private val searchFlow by lazy {
        SearchFlow(
            scope = scope,
            tdClient = { tdClient },
            chatMap = chatMap,
            pendingChats = pendingChats,
            messages = { _messages.value },
            resultHandler = this,
            getSenderDisplayName = { message -> getSenderDisplayName(message) },
            extractMessageTextForMessage = { message -> extractMessageTextForMessage(message) },
            formatTime = { millis -> formatTime(millis) },
            addPublicSearchChat = { chat -> chatModelFlow.addOrUpdatePublicSearchChat(chat) },
            userCache = userCache,
            chatIdToUserId = chatIdToUserId,
        )
    }

    private val paidMessagePriceFlowDelegate =
        lazy {
            PaidMessagePriceFlow(
                scope = scope,
                sendQuery = { query -> sendQuery(query) },
                chatMap = chatMap,
                mutateChat = { chatId, transform ->
                    chatListFlushFlow.mutateChat(chatId, needsSort = false, transform = transform)
                },
                tag = tag,
            )
        }
    private val paidMessagePriceFlow: PaidMessagePriceFlow by paidMessagePriceFlowDelegate

    private val pollDiceFlow by lazy {
        PollDiceFlow(
            tdClient = { tdClient },
            createSendOptions = { disableNotification, schedulingState, paidMessageStarCount ->
                createSendOptions(disableNotification, schedulingState, paidMessageStarCount = paidMessageStarCount)
            },
            dispatchMessage = { request -> dispatchMessage(request) },
            reportOperationError = { message -> reportOperationError(message) },
            sendQuery = { query -> sendQuery(query) },
            resolveSenderName = { sender -> resolveSenderName(sender) },
        )
    }

    private val checklistFlow by lazy {
        ChecklistFlow(
            tdClient = { tdClient },
            createSendOptions = { disableNotification, schedulingState ->
                createSendOptions(disableNotification, schedulingState)
            },
            dispatchMessage = { request -> dispatchMessage(request) },
            reportOperationError = { message -> reportOperationError(message) },
        )
    }

    private val storiesFlow by lazy {
        StoriesFlow(
            scope = scope,
            sendQuery = { query -> sendQuery(query) },
            hasClient = { tdClient != null },
            downloadFileSuspending = { fileId -> downloadFileSuspending(fileId) },
            resolveSenderName = { sender -> resolveSenderName(sender) },
        )
    }

    private val forumTopicsFlow by lazy {
        ForumTopicsFlow(
            scope = scope,
            tdClient = { tdClient },
            sendQuery = { query -> sendQuery(query) },
            reportOperationError = { message -> reportOperationError(message) },
            topicsCache = forumTopicsCache,
            manageRightsCache = forumManageRightsCache,
            deleteRightsCache = forumDeleteRightsCache,
            activeTopicId = { chatId -> chatMap[chatId]?.activeTopicId ?: 0L },
            updateChat = { chatId, transform ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false, transform = transform)
            },
        )
    }

    private val directMessagesTopicsFlowDelegate =
        lazy {
            DirectMessagesTopicsFlow(
                scope = scope,
                tdClient = { tdClient },
                sendQuery = { query -> sendQuery(query) },
                reportOperationError = { message -> reportOperationError(message) },
                chatMap = chatMap,
                userCache = userCache,
                cacheCreatedChat = { chat -> cacheCreatedChat(chat) },
                updateChat = { chatId, transform ->
                    chatListFlushFlow.mutateChat(chatId, needsSort = false, transform = transform)
                },
                extractMessageText = { msg -> extractMessageTextForMessage(msg) },
                updateOutgoingPaidMessageStarCount = { chatId, starCount ->
                    paidMessagePriceFlow.updateOutgoingPaidMessageStarCount(chatId, starCount)
                },
            )
        }
    private val directMessagesTopicsFlow: DirectMessagesTopicsFlow by directMessagesTopicsFlowDelegate

    private val locationSendFlow by lazy {
        LocationSendFlow(
            tdClient = { tdClient },
            createSendOptions = { disableNotification, schedulingState, paidMessageStarCount ->
                createSendOptions(disableNotification, schedulingState, paidMessageStarCount = paidMessageStarCount)
            },
            dispatchMessage = { request -> dispatchMessage(request) },
            reportOperationError = { message -> reportOperationError(message) },
        )
    }

    private val savedMessagesFlowDelegate =
        lazy {
            SavedMessagesFlow(
                scope = scope,
                hasClient = { tdClient != null },
                sendQuery = { query -> sendQuery(query) },
                chatMap = chatMap,
                toMessageModel = { msg -> toMessageModel(msg) },
                extractMessageText = { msg -> extractMessageTextForMessage(msg) },
                formatTime = { millis -> formatTime(millis) },
                reportOperationError = { message -> reportOperationError(message) },
            )
        }

    private val savedMessagesFlow: SavedMessagesFlow
        get() = savedMessagesFlowDelegate.value

    internal val isSavedMessagesFlowInitializedForTesting: Boolean
        get() = savedMessagesFlowDelegate.isInitialized()

    internal val savedMessagesFlowForTesting: SavedMessagesFlow
        get() = savedMessagesFlow

    private val reactionsFlow by lazy {
        ReactionsFlow(
            scope = scope,
            tdClient = { tdClient },
            messages = _messages,
            connectionState = _connectionState,
            sendQuery = { query -> sendQuery(query) },
            resolveSenderName = { sender -> resolveSenderName(sender) },
            reportOperationError = { message -> reportOperationError(message) },
            findFallbackMessage = { chatId, messageId ->
                if (isSavedMessagesChat(chatId)) savedMessagesFlow.findScopedMessage(messageId) else null
            },
            onOptimisticReactionsChanged = { chatId, messageId, updatedReactions ->
                if (isSavedMessagesChat(chatId)) {
                    savedMessagesFlow.updateScopedMessageReactions(messageId, updatedReactions)
                }
            },
        )
    }

    private val chatProfileFlow by lazy {
        ChatProfileFlow(
            scope = scope,
            sendQuery = { query -> sendQuery(query) },
            chatMap = chatMap,
            supergroupToChatIdMap = supergroupToChatIdMap,
            slowModeStates = presenceFlow.mutableSlowModeStates,
            isNotificationSettingsMuted = { settings, chatType ->
                isNotificationSettingsMuted(settings, chatType)
            },
            isChatMuted = { chatId -> isChatMuted(chatId) },
            is24HourClock = { is24HourClock() },
            updateSlowModeStateFromSupergroupInfo = { chatId, delaySeconds, expiresInSeconds ->
                updateSlowModeStateFromSupergroupInfo(chatId, delaySeconds, expiresInSeconds)
            },
            getGroupMembers = { chatId -> getGroupMembers(chatId) },
            tag = tag,
            updateOutgoingPaidMessageStarCount = { chatId, starCount ->
                paidMessagePriceFlow.updateOutgoingPaidMessageStarCount(chatId, starCount)
            },
            localFilePath = { file -> localFilePath(file) },
        )
    }

    private val messageExtractFlow = MessageExtractFlow(resolveText = { it.resolve(context) })

    private val mediaFileInfoFlow by lazy {
        MediaFileInfoFlow(
            context = context,
            downloadedFilePaths = downloadedFilePaths,
            requestFileDownload = { fileId -> requestFileDownload(fileId) },
        )
    }

    private val messageModelFlow: MessageModelFlow by lazy {
        MessageModelFlow(
            messages = _messages,
            findChatById = { chatId -> synchronized(chatMap) { chatMap[chatId] } },
            availableMessageEffectIds = _availableMessageEffectIds,
            messageExtractFlow = messageExtractFlow,
            extractMediaFileInfo = { content -> extractMediaFileInfo(content) },
            extractPaidMediaItems = { content -> extractPaidMediaItems(content) },
            extractLinkPreview = { content -> extractLinkPreview(content) },
            fileReferenceIndex = fileReferenceIndex,
            downloadedFilePaths = downloadedFilePaths,
            userCache = userCache,
            messageEffectCache = messageEffectCache,
            messageEffectPending = messageEffectPending,
            lastReadOutboxIds = lastReadOutboxIds,
            replacedMessageIds = replacedMessageIds,
            pollMessageIds = pollMessageIds,
            pollTargetsByPollId = pollTargetsByPollId,
            tdClient = { tdClient },
            resultHandler = this,
            getSenderDisplayName = { msg -> getSenderDisplayName(msg) },
            formatTime = { millis -> formatTime(millis) },
        )
    }

    private val messageListFlow: MessageListFlow by lazy {
        MessageListFlow(
            messages = _messages,
            findChatById = { chatId -> synchronized(chatMap) { chatMap[chatId] } },
            mutateChat = { chatId, transform ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false, transform = transform)
            },
            replacedMessageIds = replacedMessageIds,
            downloadedFilePaths = downloadedFilePaths,
            openChatId = { openChatId },
            toMessageModel = { msg -> toMessageModel(msg) },
            applyLiveMessageRetention = { current, chatId, updated, anchor ->
                applyLiveMessageRetention(current, chatId, updated, anchor)
            },
            resolveReplyPreviewAsync = { chatId, replyToId ->
                resolveReplyPreviewAsync(chatId, replyToId)
            },
            onMessagesLoaded = { chatId, topicId ->
                messageLoadFlow.markMessagesLoaded(chatId, topicId)
            },
            pinnedPreviewCache = pinnedPreviewCache,
        )
    }

    private val userCacheFlow: UserCacheFlow by lazy {
        UserCacheFlow(
            userCache = userCache,
            subscriberCache = subscriberCache,
            userPhoneCache = userPhoneCache,
            chatIdToUserId = chatIdToUserId,
            userChatIndex = userChatIndex,
            chatMap = chatMap,
            pendingChats = pendingChats,
            messages = _messages,
            applyUserStatus = { userId, status -> applyUserStatus(userId, status) },
            scheduleChatListFlush = { scheduleChatListFlush() },
            removePendingSenderRefs = { userId -> messageLoadFlow.removePendingSenderRefs(userId) },
        )
    }

    private val chatModelFlow: ChatModelFlow by lazy {
        ChatModelFlow(
            supergroupToChatIdMap = supergroupToChatIdMap,
            forumCheckedSupergroups = forumCheckedSupergroups,
            basicGroupToChatIdMap = basicGroupToChatIdMap,
            checkedBasicGroups = checkedBasicGroups,
            lastReadOutboxIds = lastReadOutboxIds,
            chatIdToUserId = chatIdToUserId,
            userChatIndex = userChatIndex,
            subscriberCache = subscriberCache,
            chatMap = chatMap,
            pendingChats = pendingChats,
            fileReferenceIndex = fileReferenceIndex,
            chatDrafts = chatDrafts,
            chatNotificationSettingsCache = chatNotificationSettingsCache,
            downloadedFilePaths = downloadedFilePaths,
            avatarDownloadsInFlight = avatarDownloadsInFlight,
            chatActions = chatActions,
            chats = chats,
            tdClient = { tdClient },
            resultHandler = this,
            recordChatWallpaper = { chatId, background -> recordChatWallpaper(chatId, background) },
            recordChatTheme = { chatId, theme -> recordChatTheme(chatId, theme) },
            extractMessageTextForMessage = { msg -> extractMessageTextForMessage(msg) },
            formatTime = { millis -> formatTime(millis) },
            localFilePath = { file -> localFilePath(file) },
            requestFileDownload = { fileId, priority, recordPending ->
                requestFileDownload(fileId, priority, recordPending)
            },
            mainListPosition = { positions -> mainListPosition(positions) },
            isNotificationSettingsMuted = { settings, chatType ->
                isNotificationSettingsMuted(settings, chatType)
            },
            getPersistedMutedChatIds = { getPersistedMutedChatIds() },
            persistChatMuted = { chatId, isMuted -> persistChatMuted(chatId, isMuted) },
            scheduleChatListFlush = { scheduleChatListFlush() },
            isPersistedChatMuted = { chatId -> notificationMuteFlow.isPersistedChatMuted(chatId) },
            resolveCachedSenderName = { sender -> resolveCachedSenderName(sender) },
        )
    }

    private fun resolveCachedSenderName(sender: TdApi.MessageSender?): String =
        when (sender) {
            is TdApi.MessageSenderUser -> {
                val user = userCache[sender.userId]
                if (user != null) {
                    "${user.firstName} ${user.lastName.orEmpty()}".trim()
                } else {
                    ""
                }
            }
            is TdApi.MessageSenderChat -> synchronized(chatMap) { chatMap[sender.chatId]?.title.orEmpty() }
            else -> ""
        }

    private val chatListFlushFlow: ChatListFlushFlow by lazy {
        ChatListFlushFlow(
            scope = scope,
            chatMap = chatMap,
            pendingChats = pendingChats,
            chats = _chats,
        )
    }

    private val chatPositionFlow by lazy {
        ChatPositionFlow(
            chatMap = chatMap,
            pendingChats = pendingChats,
            extractMessageTextForMessage = { msg -> extractMessageTextForMessage(msg) },
            formatTime = { millis -> formatTime(millis) },
            scheduleChatListFlush = { scheduleChatListFlush() },
        )
    }

    private val fileUpdateFlow: FileUpdateFlow by lazy {
        FileUpdateFlow(
            context = context,
            tag = tag,
            scope = scope,
            avatarDownloadsInFlight = avatarDownloadsInFlight,
            fileUpdateListeners = fileUpdateListeners,
            pausedDownloadIds = pausedDownloadIds,
            downloadedFilePaths = downloadedFilePaths,
            downloadProgressSizes = downloadProgressSizes,
            lastProgressEmittedAtMs = lastProgressEmittedAtMs,
            lastProgressEmittedPercent = lastProgressEmittedPercent,
            downloadProgress = _downloadProgress,
            fileDownloadWaiters = fileDownloadWaiters,
            updateCustomEmojiFilePath = { fileId, path -> CustomEmojiRegistry.updateFilePath(fileId, path) },
            fileReferenceIndex = fileReferenceIndex,
            pendingChats = pendingChats,
            chatMap = chatMap,
            scheduleChatListFlush = { scheduleChatListFlush(needsSort = false) },
            messages = _messages,
            localFilePath = { file -> localFilePath(file) },
            clearPendingDownload = { fileId -> clearPendingDownload(fileId) },
            trimTdMediaCache = {
                if (_authState.value == AuthState.Ready) tdClient?.let { TdMediaCacheBudget.trim(context, it) }
            },
            updateWallpaperFilePath = { fileId, path ->
                if (wallpaperThemeFlowDelegate.isInitialized()) {
                    wallpaperThemeFlow.onWallpaperFileUpdated(fileId, path)
                }
            },
        )
    }

    private val incomingMessageFlow by lazy {
        IncomingMessageFlow(
            context = context,
            replacedMessageIds = replacedMessageIds,
            messages = _messages,
            chatMap = chatMap,
            chatNotificationSettingsCache = chatNotificationSettingsCache,
            openChatId = { openChatId },
            backgroundPushEnabled = { backgroundPushEnabled },
            tdClient = { tdClient },
            clearChatActionForSender = { chatId, sender -> clearChatActionForSender(chatId, sender) },
            toMessageModel = { msg -> toMessageModel(msg) },
            appendMessage = { chatId, message -> appendMessage(chatId, message) },
            isChatMuted = { chatId -> isChatMuted(chatId) },
            isChatSoundMuted = { chatId -> isChatSoundMuted(chatId) },
            getChatSoundUri = { chatId -> getChatSoundUri(chatId) },
            isNotificationSettingsMuted = { settings, chatType ->
                isNotificationSettingsMuted(settings, chatType)
            },
            persistChatMuted = { chatId, isMuted -> persistChatMuted(chatId, isMuted) },
            shouldShowChatPreview = { chatId -> shouldShowChatPreview(chatId) },
            isNotificationSettingsShowPreview = { settings, chatType ->
                isNotificationSettingsShowPreview(settings, chatType)
            },
            updateOutgoingPaidMessageStarCount = { chatId, starCount ->
                paidMessagePriceFlow.updateOutgoingPaidMessageStarCount(chatId, starCount)
            },
            isAppInForeground = { isAppInForeground },
            resolveEffectiveSoundMuted = { chatId, chatType -> resolveEffectiveSoundMuted(chatId, chatType) },
            resolveEffectiveSoundUri = { chatId, chatType -> resolveEffectiveSoundUri(chatId, chatType) },
            resolveEffectiveVibrateEnabled = { chatId, chatType -> resolveEffectiveVibrateEnabled(chatId, chatType) },
            getBadgeCounterPrefs = { getBadgeCounterPrefs() },
            getInAppNotificationPrefs = { getInAppNotificationPrefs() },
            computeUnreadBadgeCount = { computeUnreadBadgeCount() },
        )
    }

    private val chatCacheFlowDelegate =
        lazy {
            ChatCacheFlow(
                context = context,
                scope = scope,
                chats = _chats,
                messages = _messages,
                chatMap = chatMap,
                fileReferenceIndex = fileReferenceIndex,
                recentMessageChatOrder = recentMessageChatOrder,
                chatCacheStoreFactory = chatCacheStoreFactory,
                tag = tag,
            )
        }

    private val chatCacheFlow: ChatCacheFlow
        get() = chatCacheFlowDelegate.value

    private val presenceFlowDelegate =
        lazy {
            PresenceFlow(
                scope = scope,
                tdClient = { tdClient },
                chats = _chats,
                chatMap = chatMap,
                pendingChats = pendingChats,
                supergroupToChatIdMap = supergroupToChatIdMap,
                basicGroupToChatIdMap = basicGroupToChatIdMap,
                userCache = userCache,
                sendQuery = { query -> sendQuery(query) },
                updateUserCache = { user -> updateUserCache(user) },
                scheduleChatListFlush = { needsSort -> scheduleChatListFlush(needsSort = needsSort) },
                tag = tag,
                openChatId = { openChatId },
                currentUserId = { _currentUser.value?.userId },
                onChatAdminPinRights = { chatId, rights ->
                    chatAdminPinRightsCache[chatId] = rights
                },
            )
        }

    private val presenceFlow: PresenceFlow
        get() = presenceFlowDelegate.value

    private val chatBatchFlow by lazy {
        ChatBatchFlow(
            scope = scope,
            chatMap = chatMap,
            sendQuery = { query -> sendQuery(query) },
            addOrUpdateChat = { chat -> addOrUpdateChat(chat) },
            tag = tag,
        )
    }

    private val chatLoadFlow by lazy {
        ChatLoadFlow(
            scope = scope,
            tdClient = { tdClient },
            resultHandler = this,
            chatMap = chatMap,
            dispatchChatBatches = { chatIds, skipKnown ->
                dispatchChatBatches(chatIds, skipKnown = skipKnown)
            },
        )
    }

    private val storageSwitchFlow by lazy {
        StorageSwitchFlow(
            context = context,
            scope = scope,
            tag = tag,
            clientLock = clientLock,
            tdClient = { tdClient },
            clearTdClient = { tdClient = null },
            isStartingClient = { isStartingClient },
            setClosingClient = { value -> isClosingClient = value },
            setReconnectPending = { value -> reconnectPending = value },
            resultHandler = this,
            start = { start() },
        )
    }

    private val callFlowDelegate =
        lazy {
            CallFlow(
                context = context,
                scope = scope,
                tag = tag,
                activeCall = _activeCall,
                missedCallCount = _missedCallCount,
                missedNotifiedCallIds = missedNotifiedCallIds,
                userCache = userCache,
                chatMap = chatMap,
                tdClient = { tdClient },
                backgroundPushEnabled = { backgroundPushEnabled },
                reportOperationError = { message -> reportOperationError(message) },
                transportFactory = transportFactory,
                audioFactory = audioFactory,
                callTaskDispatcher = callTaskDispatcher,
                tonePlayerFactory = tonePlayerFactory,
                protocolProvider = protocolProvider,
                hasOngoingGroupCall = { hasOngoingGroupCall },
            )
        }

    private val callFlow get() = callFlowDelegate.value

    private val groupCallFlowDelegate =
        lazy {
            GroupCallFlow(
                context = context,
                scope = scope,
                tag = tag,
                activeGroupCall = _activeGroupCall,
                groupCallSummaries = _groupCallSummaries,
                userCache = userCache,
                chatMap = chatMap,
                tdClient = { tdClient },
                currentUserId = { _currentUser.value?.userId ?: 0L },
                hasOngoingOneToOneCall = {
                    callFlowDelegate.isInitialized() &&
                        _activeCall.value?.state?.let {
                            it != com.teleflip.app.model.CallState.ERROR && it != com.teleflip.app.model.CallState.DISCARDED
                        } == true
                },
                reportOperationError = { message -> reportOperationError(message) },
                transportFactory = { ctx -> com.teleflip.app.calls.NtgGroupCallTransport(ctx) },
                audioFactory = audioFactory,
                callTaskDispatcher = callTaskDispatcher,
            )
        }

    private val groupCallFlow get() = groupCallFlowDelegate.value

    internal val hasActiveCallTransportForTesting: Boolean
        get() = callFlowDelegate.isInitialized() && callFlow.hasActiveTransportForTesting

    internal val hasActiveCallExecutorForTesting: Boolean
        get() = callFlowDelegate.isInitialized() && callFlow.hasActiveExecutorForTesting

    private val tdQueryFlow by lazy {
        TdQueryFlow(tdClient = { tdClient })
    }

    private val chatLifecycleFlow by lazy {
        ChatLifecycleFlow(
            messages = _messages,
            recentMessageChatOrder = recentMessageChatOrder,
            openChatId = { openChatId },
            setOpenChatId = { value -> openChatId = value },
            chatMap = chatMap,
            markChatUnread = { chatId, unread, done -> markChatUnread(chatId, unread, done) },
            cancelTypingAction = { chatId -> cancelTypingAction(chatId) },
            tdClient = { tdClient },
            resultHandler = this,
            retainSavedFingerprints = { keys -> chatCacheFlow.retainSavedFingerprints(keys) },
            onChatOpened = { chatId ->
                if (tdClient != null && _authState.value == AuthState.Ready) {
                    paidMessagePriceFlow.refreshOutgoingPaidMessageStarCount(chatId, forceRefresh = false)
                }
                if (tdClient != null) {
                    wallpaperThemeFlow.ensureChatWallpaperDownloaded(chatId)
                }
            },
            replaceIndexedMessages = { retained -> fileReferenceIndex.replaceMessages(retained) },
            compactIndexedMessagesIfNeeded = { retained -> fileReferenceIndex.compactIfNeeded(retained) },
        )
    }

    private val messageLoadFlow: MessageLoadFlow by lazy {
        MessageLoadFlow(
            tdClient = { tdClient },
            resultHandler = this,
            sendQuery = { query -> sendQuery(query) },
            mutateChat = { chatId, transform ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false, transform = transform)
            },
            chatMap = chatMap,
            userCache = userCache,
            pinnedSeedCacheLimit = PINNED_SEED_CACHE_LIMIT,
            pendingSenderCacheLimit = PENDING_SENDER_CACHE_LIMIT,
            onMessagesResult = { chatId, topicId, msgs ->
                messageListFlow.handleMessagesList(msgs, requestedChatId = chatId, requestedTopicId = topicId)
            },
            pinnedPreviewCache = pinnedPreviewCache,
            extractMessageText = { msg -> extractMessageTextForMessage(msg) },
        )
    }

    private val chatFoldersFlow by lazy {
        ChatFoldersFlow(
            scope = scope,
            tdClient = { tdClient },
            sendQuery = { query -> sendQuery(query) },
            reportOperationError = { message -> reportOperationError(message) },
            chatFolders = _chatFolders,
            folderChatIds = _folderChatIds,
            folderUnreadCounts = _folderUnreadCounts,
            mutateChat = { chatId, transform ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false, transform = transform)
            },
            mutateAllChats = { transform ->
                chatListFlushFlow.mutateAllChats(needsSort = false, transform = transform)
            },
            folderLoadsInFlight = folderLoadsInFlight,
            mainChatListPosition = { mainChatListPosition },
            setMainChatListPosition = { position -> mainChatListPosition = position },
            dispatchChatBatches = { chatIds, skipKnown ->
                dispatchChatBatches(chatIds, skipKnown = skipKnown)
            },
            activeFolderId = { activeFolderId },
        )
    }

    private val groupMembersFlow by lazy {
        GroupMembersFlow(
            scope = scope,
            tdClient = { tdClient },
            sendQuery = { query -> sendQuery(query) },
            reportOperationError = { message -> reportOperationError(message) },
            groupMembersCache = groupMembersCache,
            userCache = userCache,
        )
    }

    private val groupInfoEditFlow by lazy {
        GroupInfoEditFlow(
            scope = scope,
            tdClient = { tdClient },
            sendQuery = { query -> sendQuery(query) },
            applyChatTitle = { chatId, title -> applyChatTitle(chatId, title) },
            onPaidMessageStarCountUpdated = { chatId, starCount ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false) {
                    if (it.paidMessageStarCount != starCount) it.copy(paidMessageStarCount = starCount) else it
                }
            },
            onAutomaticTranslationUpdated = { chatId, enabled ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false) {
                    if (it.hasAutomaticTranslation != enabled) {
                        it.withSecondaryMetadata { m -> m.copy(hasAutomaticTranslation = enabled) }
                    } else {
                        it
                    }
                }
            },
        )
    }

    private val groupSettingsFlow by lazy {
        GroupSettingsFlow(
            scope = scope,
            tdClient = { tdClient },
            sendQuery = { query -> sendQuery(query) },
            onProtectedContentUpdated = { chatId, enabled ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false) {
                    if (it.hasProtectedContent != enabled) {
                        it.withSecondaryMetadata { m -> m.copy(hasProtectedContent = enabled) }
                    } else {
                        it
                    }
                }
            },
            onSignMessagesUpdated = { chatId, enabled ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false) {
                    if (it.signMessages != enabled) {
                        it.withSecondaryMetadata { m -> m.copy(signMessages = enabled) }
                    } else {
                        it
                    }
                }
            },
            onLinkedChatUpdated = { chatId, linked ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false) {
                    if (it.hasLinkedChat != linked) {
                        it.withSecondaryMetadata { m -> m.copy(hasLinkedChat = linked) }
                    } else {
                        it
                    }
                }
            },
            onDirectMessagesUpdated = { chatId, enabled ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false) {
                    if (it.hasDirectMessagesGroup != enabled) {
                        it.withSecondaryMetadata { m -> m.copy(hasDirectMessagesGroup = enabled) }
                    } else {
                        it
                    }
                }
            },
            onForumStateUpdated = { chatId, isForum ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false) {
                    if (it.isForum != isForum) it.copy(isForum = isForum) else it
                }
            },
            onAggressiveAntiSpamUpdated = { chatId, enabled ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false) {
                    if (it.hasAggressiveAntiSpamEnabled != enabled) {
                        it.withSecondaryMetadata { m -> m.copy(hasAggressiveAntiSpamEnabled = enabled) }
                    } else {
                        it
                    }
                }
            },
            onHiddenMembersUpdated = { chatId, enabled ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false) {
                    if (it.hasHiddenMembers != enabled) {
                        it.withSecondaryMetadata { m -> m.copy(hasHiddenMembers = enabled) }
                    } else {
                        it
                    }
                }
            },
            onAvailableReactionsUpdated = { chatId, stateCode ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false) {
                    if (it.availableReactionsState != stateCode) {
                        it.withSecondaryMetadata { m -> m.copy(availableReactionsState = stateCode) }
                    } else {
                        it
                    }
                }
            },
        )
    }

    private val chatEventLogFlow by lazy {
        ChatEventLogFlow(
            scope = scope,
            tdClient = { tdClient },
            sendQuery = { query -> sendQuery(query) },
            userCache = userCache,
            chatMap = chatMap,
        )
    }

    private val notificationMuteFlow by lazy {
        NotificationMuteFlow(
            context = context,
            prefs = prefs,
            scope = scope,
            tdClient = { tdClient },
            chatMap = chatMap,
            chatNotificationSettingsCache = chatNotificationSettingsCache,
            mutateChat = { chatId, transform ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false, transform = transform)
            },
            mutateAllChats = { transform ->
                chatListFlushFlow.mutateAllChats(needsSort = false, transform = transform)
            },
            reportOperationError = { message -> reportOperationError(message) },
            pendingChats = pendingChats,
        )
    }

    private val downloadFlow by lazy {
        DownloadFlow(
            tdClient = { tdClient },
            prefs = prefs,
            downloadProgress = _downloadProgress,
            pausedDownloadIds = pausedDownloadIds,
            fileDownloadWaiters = fileDownloadWaiters,
            downloadProgressSizes = downloadProgressSizes,
            sendQuery = { query -> sendQuery(query) },
            localFilePath = { file -> localFilePath(file) },
            handleFileUpdate = { file -> handleFileUpdate(file) },
            removeDownloadProgress = { fileId -> removeDownloadProgress(fileId) },
            clearDownloadTracking = { fileId -> clearDownloadTracking(fileId) },
            reportOperationError = { message -> reportOperationError(message) },
            canDownloadMedia = {
                val unavailable = StorageManager.isTdMediaStorageBlocked(context)
                if (unavailable) StorageManager.warnSdFallback(context)
                !unavailable
            },
        )
    }

    private val stickerFlow by lazy {
        StickerFlow(
            context = context,
            prefs = prefs,
            scope = scope,
            tdClient = { tdClient },
            tag = tag,
            dispatchMessage = { request -> dispatchMessage(request) },
            createSendOptions = { disableNotification, schedulingState, paidMessageStarCount ->
                createSendOptions(disableNotification, schedulingState, paidMessageStarCount = paidMessageStarCount)
            },
            requestFileDownload = { fileId, priority -> requestFileDownload(fileId, priority) },
            resolveFile = { file, mediaType -> resolveFile(file, mediaType) },
            registerCustomEmojiSticker = { key, item -> registerCustomEmojiSticker(key, item) },
            reportOperationError = { message -> reportOperationError(message) },
        )
    }

    private val mediaSendFlow by lazy {
        MediaSendFlow(
            scope = scope,
            tdClient = { tdClient },
            tag = tag,
            inlineBots = inlineBots,
            chatMap = chatMap,
            dispatchMessage = { request -> dispatchMessage(request) },
            createSendOptions = { disableNotification, schedulingState, paidMessageStarCount ->
                createSendOptions(disableNotification, schedulingState, paidMessageStarCount = paidMessageStarCount)
            },
            parseFormattedText = { caption -> parseFormattedText(caption) },
            sendChatAction = { chatId, action -> sendChatAction(chatId, action) },
            resultHandler = this,
            reportOperationError = { message -> reportOperationError(message) },
        )
    }

    private val messageSendFlow by lazy {
        MessageSendFlow(
            tdClient = { tdClient },
            chatMap = chatMap,
            slowModeStates = presenceFlow.mutableSlowModeStates,
            forumTopicSendRefusal = { chatId -> forumTopicSendRefusal(chatId) },
            saveChatDraft = { chatId, text -> saveChatDraft(chatId, text) },
            updateSlowModeCooldown = { chatId, seconds ->
                updateSlowModeCooldown(chatId, seconds)
            },
            parseFormattedText = { text -> parseFormattedText(text) },
            createSendOptions = { disableNotification, schedulingState, effectId, paidMessageStarCount ->
                createSendOptions(disableNotification, schedulingState, effectId, paidMessageStarCount)
            },
            reportOperationError = { message -> reportOperationError(message) },
            tag = tag,
            onPaidMessageSendError = { error -> _paidMessageSendError.value = error },
        )
    }

    private val chatOpsFlow by lazy {
        ChatOpsFlow(
            scope = scope,
            tdClient = { tdClient },
            context = context,
            resultHandler = this,
            tag = tag,
            messages = _messages,
            mutateChat = { chatId, transform ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false, transform = transform)
            },
            chatMap = chatMap,
            flushChatListNow = { chatListFlushFlow.flushChatListNow() },
            mutateChats = { chatIds, transform ->
                chatListFlushFlow.mutateChats(chatIds, needsSort = false, transform = transform)
            },
            sendQuery = ::sendQuery,
            resolveCachedSenderName = { sender -> resolveCachedSenderName(sender) },
        )
    }

    @androidx.annotation.VisibleForTesting
    internal fun setChatOpsIoDispatcherForTesting(dispatcher: kotlinx.coroutines.CoroutineDispatcher) {
        chatOpsFlow.ioDispatcher = dispatcher
    }

    private val messageEditFlow by lazy {
        MessageEditFlow(
            scope = scope,
            tdClient = { tdClient },
            messages = _messages,
            mutateChat = { chatId, transform ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false, transform = transform)
            },
            parseFormattedText = { text -> parseFormattedText(text) },
            handleMessageContentUpdated = { chatId, messageId, content ->
                handleMessageContentUpdated(chatId, messageId, content)
            },
            reportOperationError = { message -> reportOperationError(message) },
            tag = tag,
            sendQuery = { query -> sendQuery(query) },
        )
    }

    private val chatAdminFlow by lazy {
        ChatAdminFlow(
            scope = scope,
            tdClient = { tdClient },
            mutateChat = { chatId, transform ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false, transform = transform)
            },
            sendQuery = { query -> sendQuery(query) },
            addOrUpdateChat = { chat -> addOrUpdateChat(chat) },
            formatTime = { millis -> formatTime(millis) },
            reportOperationError = { message -> reportOperationError(message) },
        )
    }

    private val draftFlow by lazy {
        DraftFlow(
            chatDrafts = chatDrafts,
            mutateChat = { chatId, transform ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false, transform = transform)
            },
            parseFormattedText = { text -> parseFormattedText(text) },
            tdClient = { tdClient },
            resultHandler = this,
        )
    }

    private val pinFlow by lazy {
        PinFlow(
            scope = scope,
            tdClient = { tdClient },
            chatMap = chatMap,
            chatFolders = _chatFolders,
            messages = _messages,
            mutateChat = { chatId, needsSort, transform ->
                chatListFlushFlow.mutateChat(chatId, needsSort = needsSort, transform = transform)
            },
            reportOperationError = { message -> reportOperationError(message) },
            pinnedPreviewCache = pinnedPreviewCache,
        )
    }

    private val mediaNoteFlow by lazy {
        MediaNoteFlow(
            scope = scope,
            tag = tag,
            sendQuery = { query -> sendQuery(query) },
            createSendOptions = { disableNotification, schedulingState, paidMessageStarCount ->
                createSendOptions(disableNotification, schedulingState, paidMessageStarCount = paidMessageStarCount)
            },
            sendChatAction = { chatId, action -> sendChatAction(chatId, action) },
            dispatchMessage = { request -> dispatchMessage(request) },
            reportOperationError = { message -> reportOperationError(message) },
        )
    }

    private val secretChatFlow by lazy {
        SecretChatFlow(
            scope = scope,
            tdClient = { tdClient },
            findChatById = { chatId -> synchronized(chatMap) { chatMap[chatId] } },
            mutateChat = { chatId, transform ->
                chatListFlushFlow.mutateChat(chatId, needsSort = false, transform = transform)
            },
            sendQuery = { query -> sendQuery(query) },
            cacheCreatedChat = { chat -> cacheCreatedChat(chat) },
            reportOperationError = { message -> reportOperationError(message) },
        )
    }

    private val chatResolveFlow by lazy {
        ChatResolveFlow(
            scope = scope,
            tdClient = { tdClient },
            authState = authState,
            chats = _chats,
            sendQuery = { query -> sendQuery(query) },
            cacheCreatedChat = { chat -> cacheCreatedChat(chat) },
            onSavedMessagesResolved = { chatId -> savedMessagesFlow.recordSavedMessagesChatId(chatId) },
        )
    }

    private suspend fun awaitEphemeralDownload(
        fileId: Int,
        timeoutMs: Long = HistoryFlow.DEFAULT_EPHEMERAL_DOWNLOAD_TIMEOUT_MS,
        startDownload: () -> Boolean,
    ): Boolean {
        val completed = CompletableDeferred<Unit>()
        val listener: (TdApi.File) -> Unit = { file ->
            if (file.id == fileId) {
                val done =
                    localFilePath(file) != null ||
                        file.local?.isDownloadingCompleted == true ||
                        (file.local?.isDownloadingActive == false && file.id !in pausedDownloadIds)
                if (done) {
                    completed.complete(Unit)
                }
            }
        }
        addFileUpdateListener(listener)
        try {
            if (!startDownload()) return false
            if (downloadedFilePaths[fileId] != null || _downloadProgress.value[fileId]?.isFailed == true) {
                return true
            }
            return withTimeoutOrNull(timeoutMs) {
                val observer =
                    launch {
                        _downloadProgress.collect { progressMap ->
                            val entry = progressMap[fileId]
                            if (entry != null && !entry.isActive) {
                                completed.complete(Unit)
                            }
                        }
                    }
                try {
                    completed.await()
                    true
                } finally {
                    observer.cancel()
                }
            } ?: false
        } finally {
            removeFileUpdateListener(listener)
        }
    }

    private val historyFlow by lazy {
        HistoryFlow(
            scope = scope,
            context = context,
            tdClient = { tdClient },
            messages = _messages,
            chatMap = chatMap,
            pendingChats = pendingChats,
            replacedMessageIds = replacedMessageIds,
            downloadedFilePaths = downloadedFilePaths,
            sendQuery = { query -> sendQuery(query) },
            toMessageModel = { msg -> mediaFileInfoFlow.withoutAutoDownload { toMessageModel(msg) } },
            getSenderDisplayName = { msg -> getSenderDisplayName(msg) },
            inspectMediaFile = { content -> mediaFileInfoFlow.inspectMediaFile(content) },
            requestEphemeralDownload = { fileId, priority -> downloadFlow.requestEphemeralDownload(fileId, priority) },
            cancelEphemeralDownload = { fileId -> downloadFlow.cancelEphemeralDownload(fileId) },
            awaitEphemeralDownload = { fileId, startDownload -> awaitEphemeralDownload(fileId, startDownload = startDownload) },
            downloadFileSuspending = { fileId -> downloadFileSuspending(fileId) },
            activeChatCacheStore = { activeChatCacheStore() },
            scheduleChatListFlush = { scheduleChatListFlush(needsSort = false) },
            reportOperationError = { message -> reportOperationError(message) },
            applyMessageRetention = { current, chatId, updated ->
                applyLiveMessageRetention(
                    current = current,
                    chatId = chatId,
                    updatedMessages = updated,
                    anchor = LiveMessageRetentionPolicy.TrimAnchor.NEWEST_TAIL,
                )
            },
        )
    }

    private val messageAppendFlow by lazy {
        MessageAppendFlow(
            tdClient = { tdClient },
            messages = _messages,
            chatMap = chatMap,
            fileReferenceIndex = fileReferenceIndex,
            downloadedFilePaths = downloadedFilePaths,
            getSenderDisplayName = { msg -> getSenderDisplayName(msg) },
            extractMessageTextForMessage = { msg -> extractMessageTextForMessage(msg) },
            scheduleChatListFlush = { scheduleChatListFlush(needsSort = true) },
            reportOperationError = { message -> reportOperationError(message) },
            applyMessageRetention = { current, chatId, updated ->
                applyLiveMessageRetention(
                    current = current,
                    chatId = chatId,
                    updatedMessages = updated,
                    anchor = LiveMessageRetentionPolicy.TrimAnchor.NEWEST_TAIL,
                )
            },
        )
    }

    private val proxyFlow by lazy {
        ProxyFlow(
            context = context,
            scope = scope,
            sendQuery = { query -> sendQuery(query) },
            setFailoverStatus = { status -> setFailoverStatus(status) },
            retryConnection = { retryConnection() },
            hasClient = { tdClient != null },
        )
    }

    var activeProxyId: Int
        get() = proxyFlow.activeProxyId
        set(value) {
            proxyFlow.activeProxyId = value
        }

    fun getProxies(): List<ProxyItem> = proxyFlow.getProxies()

    fun getEnabledProxy(): ProxyItem? = proxyFlow.getEnabledProxy()

    fun applySavedProxy() = proxyFlow.applySavedProxy()

    fun addProxy(
        server: String,
        port: Int,
        type: ProxyType,
        username: String = "",
        password: String = "",
        secret: String = "",
        enableNow: Boolean = true,
        callback: ((Boolean, String?) -> Unit)? = null,
    ) = proxyFlow.addProxy(server, port, type, username, password, secret, enableNow, callback)

    fun enableProxy(
        proxyId: Int,
        callback: ((Boolean, String?) -> Unit)? = null,
    ) = proxyFlow.enableProxy(proxyId, callback)

    fun disableProxy(callback: ((Boolean, String?) -> Unit)? = null) = proxyFlow.disableProxy(callback)

    fun deleteProxy(
        proxyId: Int,
        callback: ((Boolean, String?) -> Unit)? = null,
    ) = proxyFlow.deleteProxy(proxyId, callback)

    fun pingProxy(
        proxy: ProxyItem,
        callback: (Long?) -> Unit,
    ) = proxyFlow.pingProxy(proxy, callback)

    suspend fun pingProxy(
        proxy: ProxyItem,
        timeoutMs: Long = 3000L,
    ): Long? = proxyFlow.pingProxy(proxy, timeoutMs)

    fun pingProxy(
        proxyId: Int,
        callback: (Long?) -> Unit,
    ) = proxyFlow.pingProxy(proxyId, callback)

    fun parseProxyUri(uri: Uri): ProxyItem? = proxyFlow.parseProxyUri(uri)

    fun parseProxyUrl(url: String): ProxyItem? = proxyFlow.parseProxyUrl(url)

    fun runAutoProxyFailover(callback: ((ProxyItem?, Long?) -> Unit)? = null) = proxyFlow.runAutoProxyFailover(callback)

    fun handleDeepLinkProxy(
        uri: android.net.Uri,
        callback: ((Boolean, String) -> Unit)? = null,
    ) = proxyFlow.handleDeepLinkProxy(uri, callback)
}
