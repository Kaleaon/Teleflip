package com.teleflip.app.telegram

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.text.format.DateFormat
import android.util.Log
import androidx.core.content.ContextCompat
import com.teleflip.app.calls.AndroidCallAudioSession
import com.teleflip.app.calls.AndroidCallTonePlayer
import com.teleflip.app.calls.CallAudioSession
import com.teleflip.app.calls.CallLabels
import com.teleflip.app.calls.CallLogEntry
import com.teleflip.app.calls.CallLogPage
import com.teleflip.app.calls.CallTonePlayer
import com.teleflip.app.calls.CallTransport
import com.teleflip.app.calls.CallTransportController
import com.teleflip.app.calls.NtgCallTransport
import com.teleflip.app.calls.TransportState
import com.teleflip.app.model.ActiveCall
import com.teleflip.app.model.BatchChatFetchPolicy
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.CallState
import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatFolderPolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatProfile
import com.teleflip.app.model.ChatStatisticsPolicy
import com.teleflip.app.model.ChatThemeOption
import com.teleflip.app.model.ChatThemePolicy
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ChatWallpaperPolicy
import com.teleflip.app.model.ContactModel
import com.teleflip.app.model.ContactsImportPolicy
import com.teleflip.app.model.DiceGamePolicy
import com.teleflip.app.model.FolderUnreadCount
import com.teleflip.app.model.ForumTopicGatePolicy
import com.teleflip.app.model.ForumTopicModel
import com.teleflip.app.model.ForumTopicNavPolicy
import com.teleflip.app.model.GiveawayBoostPolicy
import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.InlineBotResultType
import com.teleflip.app.model.InlineQueryOutcome
import com.teleflip.app.model.InviteLinkPolicy
import com.teleflip.app.model.InvoicePaymentPolicy
import com.teleflip.app.model.JoinRequestPolicy
import com.teleflip.app.model.LinkPreviewSummary
import com.teleflip.app.model.MediaSearchPolicy
import com.teleflip.app.model.MediaType
import com.teleflip.app.model.MemberBanPolicy
import com.teleflip.app.model.MessageEffectPickerPolicy
import com.teleflip.app.model.MessageFormatting
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MessageSearchResult
import com.teleflip.app.model.MessageStatus
import com.teleflip.app.model.PollOption
import com.teleflip.app.model.PremiumStarsPolicy
import com.teleflip.app.model.ProxyItem
import com.teleflip.app.model.ProxyType
import com.teleflip.app.model.ReportChatPolicy
import com.teleflip.app.model.SavedGifItem
import com.teleflip.app.model.SearchFilterPolicy
import com.teleflip.app.model.SessionModel
import com.teleflip.app.model.SharedMediaPolicy
import com.teleflip.app.model.SlowModeState
import com.teleflip.app.model.StatusRefreshPolicy
import com.teleflip.app.model.StickerItem
import com.teleflip.app.model.StickerSetModel
import com.teleflip.app.model.TdlibErrorPolicy
import com.teleflip.app.model.UserProfileModel
import com.teleflip.app.model.VenuePolicy
import com.teleflip.app.model.WallpaperKind
import com.teleflip.app.model.WallpaperOption
import com.teleflip.app.notifications.NotificationHelper
import com.teleflip.app.notifications.cancelMissedCallNotifications
import com.teleflip.app.notifications.showMissedCallNotification
import com.teleflip.app.security.CredentialStore
import com.teleflip.app.security.DatabaseKeyStore
import com.teleflip.app.storage.CachedChat
import com.teleflip.app.storage.CachedMessage
import com.teleflip.app.storage.ChatCacheLimits
import com.teleflip.app.storage.ChatCacheStore
import com.teleflip.app.storage.ChatExportManager
import com.teleflip.app.storage.ChatExportOptions
import com.teleflip.app.storage.ChatExportProgress
import com.teleflip.app.storage.ProxyStorage
import com.teleflip.app.storage.StorageManager
import com.teleflip.app.ui.ChatNotificationGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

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
        ChatCacheStore(if (subdir == null) base else java.io.File(base, subdir))
    },
) : Client.ResultHandler {
    private val context: Context = paramContext.applicationContext ?: paramContext
    private val tag = "TelegramManager"
    private val scope =
        CoroutineScope(
            SupervisorJob() + Dispatchers.IO +
                com.teleflip.app.report.CoroutineFailureHandler.handler("TelegramManager"),
        )
    private val prefs: SharedPreferences = context.getSharedPreferences("teleflip_prefs", Context.MODE_PRIVATE)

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

    // Chat ids TDLib answered "Chat not found" for in a batch fetch:
    // pagination keeps re-asking for the loaded prefix, and without
    // this every page re-spends GetChat slots (and used to file a
    // bug report) on ids that will never load. Capped via
    // BatchChatFetchPolicy.MAX_DEAD_CHAT_IDS.
    private val deadChatIds = java.util.Collections.synchronizedSet(HashSet<Long>())
    private val _chats = MutableStateFlow<List<ChatModel>>(emptyList())
    val chats: StateFlow<List<ChatModel>> = _chats.asStateFlow()

    // Stories (parity A2 step 2): raw poster reports keyed by chatId,
    // folded by StorySummary.applyUpdate; the flow is the render-ready
    // unseen-first poster list step 3's D-pad screen will collect.
    private var storyPosterInputs: Map<Long, StorySummary.PosterInput> = emptyMap()
    private val _storyPosters = MutableStateFlow<List<StorySummary.PosterSummary>>(emptyList())
    val storyPosters: StateFlow<List<StorySummary.PosterSummary>> = _storyPosters.asStateFlow()

    private val _missedCallCount = MutableStateFlow(0)
    val missedCallCount: StateFlow<Int> = _missedCallCount.asStateFlow()
    private val missedNotifiedCallIds = java.util.Collections.synchronizedSet(HashSet<Int>())

    fun clearMissedCallCount() {
        _missedCallCount.value = 0
        NotificationHelper.cancelMissedCallNotifications(context)
    }

    private val _messages = MutableStateFlow<Map<Long, List<MessageModel>>>(emptyMap())
    val messages: StateFlow<Map<Long, List<MessageModel>>> = _messages.asStateFlow()

    // B3 step 2: Joe's own running live shares, as TDLib reports them
    // via UpdateActiveLiveLocationMessages. The UI reads this to offer
    // "Stop sharing" and to drive the once-a-minute position refresh.
    private val _activeLiveShares =
        MutableStateFlow<List<com.teleflip.app.model.ActiveLiveShare>>(emptyList())
    val activeLiveShares: StateFlow<List<com.teleflip.app.model.ActiveLiveShare>> =
        _activeLiveShares.asStateFlow()

    // B5 chat wallpaper: each chat's current background, from
    // TdApi.Chat.background and UpdateChatBackground. A chat with no
    // entry (or a null background) paints the palette colour.
    private val _chatWallpapers = MutableStateFlow<Map<Long, WallpaperOption>>(emptyMap())
    val chatWallpapers: StateFlow<Map<Long, WallpaperOption>> = _chatWallpapers.asStateFlow()

    // D2 per-chat emoji themes: the themes TDLib offers
    // (UpdateEmojiChatThemes) and each chat's current pick by emoji
    // name (TdApi.Chat.theme and UpdateChatTheme; a gift theme is
    // recorded as ChatThemePolicy.GIFT_THEME_MARKER).
    private val _emojiChatThemes = MutableStateFlow<List<ChatThemeOption>>(emptyList())
    val emojiChatThemes: StateFlow<List<ChatThemeOption>> = _emojiChatThemes.asStateFlow()
    private val _chatThemes = MutableStateFlow<Map<Long, String>>(emptyMap())
    val chatThemes: StateFlow<Map<Long, String>> = _chatThemes.asStateFlow()

    // Live per-chat peer activity ("typing…", "Alice is recording voice…")
    // driven by UpdateChatAction with one 6-second expiry Job per chat.
    private val _chatActions = MutableStateFlow<Map<Long, String>>(emptyMap())
    val chatActions: StateFlow<Map<Long, String>> = _chatActions.asStateFlow()
    private val chatActionsLock = Any()
    private val activeChatActionEntries = HashMap<Long, LinkedHashMap<String, ActivePeerAction>>()
    private val chatActionExpiryJobs = ConcurrentHashMap<Long, Job>()
    private val lastSentChatAction = ConcurrentHashMap<Long, Pair<Int, Long>>()
    internal var chatActionExpiryMs: Long = 6_000L
    internal var chatActionThrottleMs: Long = 5_000L
    internal var chatActionClockMs: () -> Long = { System.currentTimeMillis() }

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
    private val forumCheckedSupergroups = BoundedCache<Long, Boolean>(USER_SIDE_CACHE_LIMIT)

    /**
     * Record a supergroup's forum state on its chat model. Forum
     * state lives on TdApi.Supergroup, not TdApi.Chat, and was
     * never read before: ChatModel.isForum stayed false for every
     * real forum supergroup, so topic navigation never engaged
     * from the chat list (Joe, Dec 10 2026).
     */
    private fun applySupergroupForumState(supergroup: TdApi.Supergroup) {
        val chatId = supergroupToChatIdMap[supergroup.id] ?: return
        val isForum = supergroup.isForum && !supergroup.isChannel
        synchronized(pendingChats) {
            pendingChats[chatId]?.let { pendingChats[chatId] = it.copy(isForum = isForum) }
        }
        synchronized(chatMap) {
            chatMap[chatId]?.let { chatMap[chatId] = it.copy(isForum = isForum) }
        }
        _chats.value =
            _chats.value.map { if (it.id == chatId) it.copy(isForum = isForum) else it }
    }

    private val _slowModeStates = MutableStateFlow<Map<Long, SlowModeState>>(emptyMap())
    val slowModeStates: StateFlow<Map<Long, SlowModeState>> = _slowModeStates.asStateFlow()

    fun getChatIdForSupergroup(supergroupId: Long): Long {
        val cached = supergroupToChatIdMap[supergroupId]
        if (cached != null) return cached
        val chatModel =
            _chats.value.find {
                (it.chatType == ChatType.GROUP || it.chatType == ChatType.CHANNEL)
            }
        return chatModel?.id ?: 0L
    }

    fun getSlowModeState(chatId: Long): SlowModeState? {
        return _slowModeStates.value[chatId]
    }

    fun getSlowModeRemainingSeconds(chatId: Long): Int {
        return _slowModeStates.value[chatId]?.remainingSeconds() ?: 0
    }

    fun updateSlowModeCooldown(
        chatId: Long,
        seconds: Int,
    ) {
        if (seconds <= 0) return
        val now = System.currentTimeMillis()
        val expiresAtMs = now + (seconds * 1000L)
        _slowModeStates.update { current ->
            val existing = current[chatId]
            val delay = if ((existing?.delaySeconds ?: 0) > 0) existing!!.delaySeconds else seconds
            current + (chatId to SlowModeState(chatId, delay, expiresAtMs))
        }
    }

    fun updateSlowModeStateFromSupergroupInfo(
        chatId: Long,
        delaySeconds: Int,
        expiresInSeconds: Double,
    ) {
        val now = System.currentTimeMillis()
        val expiresAtMs =
            if (expiresInSeconds > 0) {
                now + (expiresInSeconds * 1000).toLong()
            } else {
                0L
            }
        _slowModeStates.update { current ->
            current + (chatId to SlowModeState(chatId, delaySeconds, expiresAtMs))
        }
    }

    private val _activeCall = MutableStateFlow<ActiveCall?>(null)
    val activeCall: StateFlow<ActiveCall?> = _activeCall.asStateFlow()

    private val _contacts = MutableStateFlow<List<ContactModel>>(emptyList())
    val contacts: StateFlow<List<ContactModel>> = _contacts.asStateFlow()

    // Live presence: TDLib reports status changes as updateUserStatus, which
    // the dispatcher applies here. The map is the source of truth for "is
    // this user online right now"; readers fall back to the cached User
    // object for users whose status has never arrived live.
    private val _userStatuses = MutableStateFlow<Map<Long, TdApi.UserStatus>>(emptyMap())
    val userStatuses: StateFlow<Map<Long, TdApi.UserStatus>> = _userStatuses.asStateFlow()

    /** Last status TDLib reported for [userId], from live updates or the user cache. */
    fun getUserStatus(userId: Long): TdApi.UserStatus? = _userStatuses.value[userId] ?: userCache[userId]?.status

    /**
     * Apply a status TDLib reported for a user: keep the live map fresh and
     * refresh the contacts entry, so online / last-seen never goes stale
     * after the initial load.
     */
    fun applyUserStatus(
        userId: Long,
        status: TdApi.UserStatus?,
    ) {
        if (status == null) return
        // Heap slice 2 (Dec 12 OOM family): the connect-time status
        // flood mostly re-reports what the map already holds, and
        // each replacement copied the whole map. Skip the copy when
        // nothing the app reads changed; the contacts refresh below
        // still runs (it no-ops on its own when already current).
        if (!PresenceUpdatePolicy.equivalent(_userStatuses.value[userId], status)) {
            _userStatuses.update {
                PresenceUpdatePolicy.boundedStatuses(it, userId, status, USER_STATUS_CACHE_LIMIT)
            }
        }
        val current = _contacts.value
        val index = current.indexOfFirst { it.userId == userId }
        if (index < 0) return
        val old = current[index]
        val newIsOnline = isUserOnline(status)
        val newLastSeen = lastSeenMillis(status)
        if (old.isOnline == newIsOnline && old.lastSeenMillis == newLastSeen) return
        val updated = current.toMutableList()
        updated[index] = old.copy(isOnline = newIsOnline, lastSeenMillis = newLastSeen)
        _contacts.value = updated
    }

    /** Ask TDLib for one user's fresh status; the result flows through [userStatuses]. */
    fun refreshUserStatus(userId: Long) {
        // Best-effort presence refresh (triage #4): racing client
        // teardown used to escape as an uncaught "TDLib client is
        // null" ERROR report. Fail soft — cached status stays, the
        // next chat open retries.
        if (!StatusRefreshPolicy.shouldAttempt(tdClient != null)) return
        scope.launch {
            try {
                val user =
                    withTimeoutOrNull(3000L) {
                        sendQuery(TdApi.GetUser(userId))
                    } as? TdApi.User
                if (user != null) updateUserCache(user)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(tag, "Status refresh skipped (${StatusRefreshPolicy.classifyError(e.message)}): ${e.message}")
            }
        }
    }

    var syncContactsEnabled: Boolean
        get() = prefs.getBoolean("pref_sync_contacts", true)
        set(value) {
            prefs.edit().putBoolean("pref_sync_contacts", value).apply()
            if (value && authState.value is AuthState.Ready) {
                syncContacts(force = true)
            }
        }

    private val callDispatcher by lazy { callTaskDispatcher ?: Executors.newSingleThreadExecutor { task -> Thread(task, "TeleFlipCall").apply { isDaemon = true } }.asCoroutineDispatcher() }
    private val callAudio by lazy { audioFactory(context) }
    private val callTonePlayer by lazy { tonePlayerFactory(context) }
    private var callClock: Job? = null
    private var acceptingCallId: Int? = null
    private var connectedAt: Long? = null

    @Volatile private var callAudioPrepared = false

    @Volatile private var callRequestPending = false

    @Volatile private var cancelCallRequest = false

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

    @androidx.annotation.VisibleForTesting
    internal fun getOpenChatIdForTesting(): Long = openChatId

    val hasOngoingCall: Boolean get() = callRequestPending || _activeCall.value?.state?.let { it != CallState.ERROR && it != CallState.DISCARDED } == true
    private val callTransportDelegate =
        lazy {
            CallTransportController(
                transportFactory(context),
                onSignaling = { id, data ->
                    tdClient?.send(TdApi.SendCallSignalingData(id, data)) { result ->
                        if (result is TdApi.Error) failCall(id, result.message)
                    }
                },
                onState = { id, state ->
                    scope.launch(Dispatchers.Main) {
                        val current = _activeCall.value
                        if (current?.callId == id && current.state != CallState.ERROR && current.state != CallState.DISCARDED && current.state != CallState.HANGING_UP) {
                            when (state) {
                                TransportState.CONNECTED -> {
                                    _activeCall.value = current.copy(state = CallState.READY)
                                    if (connectedAt == null) connectedAt = SystemClock.elapsedRealtime()
                                    if (callClock?.isActive != true) {
                                        callClock =
                                            scope.launch {
                                                while (_activeCall.value?.callId == id) {
                                                    _activeCall.update {
                                                        it?.takeIf {
                                                                call ->
                                                            call.callId == id
                                                        }?.copy(durationSec = ((SystemClock.elapsedRealtime() - (connectedAt ?: SystemClock.elapsedRealtime())) / 1000).toInt()) ?: it
                                                    }
                                                    delay(1000)
                                                }
                                            }
                                    }
                                }
                                TransportState.CONNECTING -> _activeCall.value = current.copy(state = CallState.CONNECTING)
                                else -> failCall(id, "Call audio connection ended")
                            }
                        }
                    }
                },
            )
        }

    private val callTransport get() = callTransportDelegate.value

    private fun prepareCallAudio() {
        check(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) { "Microphone permission is required for calls" }
        callAudio.start { _activeCall.value?.let { failCall(it.callId, "Call audio focus was lost") } }
        callAudioPrepared = true
        callAudio.speaker(_activeCall.value?.isSpeakerOn ?: false)
    }

    private fun stopPreparedCallAudio() {
        callTonePlayer.stop()
        callAudioPrepared = false
        runCatching { callAudio.stop() }
    }

    private fun releaseCallAudio(id: Int) {
        callTonePlayer.stop()
        if (acceptingCallId == id) acceptingCallId = null
        callClock?.cancel()
        callClock = null
        connectedAt = null
        if (callTransportDelegate.isInitialized()) scope.launch(callDispatcher) { runCatching { callTransport.stop(id) } }
        stopPreparedCallAudio()
    }

    fun onCallAudioServiceStopped() {
        if (callAudioPrepared) _activeCall.value?.let { failCall(it.callId, "Call audio service stopped") }
    }

    private fun failCall(
        id: Int,
        message: String,
    ) {
        scope.launch(Dispatchers.Main) {
            callTonePlayer.stop()
            if (_activeCall.value?.callId != id || _activeCall.value?.state == CallState.DISCARDED || _activeCall.value?.state == CallState.ERROR) return@launch
            _activeCall.update { it?.copy(state = CallState.ERROR) }
            releaseCallAudio(id)
            reportOperationError(message)
            tdClient?.send(TdApi.DiscardCall(id, true, "", _activeCall.value?.durationSec ?: 0, false, 0L)) { }
        }
    }

    val features = TelegramFeatures(::sendFeatureRequest, ::parseFormattedText)

    // C10 advanced bot buttons, own holder (TooManyFunctions).
    val botButtons = BotButtonFeatures(::sendFeatureRequest)

    // Generalized inline bot query engine shared by compose drawer and @gif picker.
    val inlineBots = InlineBotEngine(::sendFeatureRequest, ::requestFileDownload)

    private fun sendFeatureRequest(
        request: TdApi.Function<*>,
        done: (TdApi.Object) -> Unit,
    ) {
        val client = tdClient
        if (client == null) {
            done(TdApi.Error(-1, "TDLib is not connected"))
        } else {
            if (request is TdApi.SendMessage) {
                val topic = chatMap[request.chatId]?.activeTopicId ?: 0
                if (topic != 0L && request.topicId == null) request.topicId = TdApi.MessageTopicForum(topic.toInt())
            }
            if (request is TdApi.SendMessageAlbum && request.topicId == null) {
                val topic = chatMap[request.chatId]?.activeTopicId ?: 0
                if (topic != 0L) request.topicId = TdApi.MessageTopicForum(topic.toInt())
            }
            client.send(request) { done(it) }
        }
    }

    fun featureChat(chat: TdApi.Chat): ChatModel = cacheCreatedChat(chat)

    fun markChatUnread(
        chatId: Long,
        unread: Boolean,
        done: (Result<TdApi.Ok>) -> Unit,
    ) {
        features.markUnread(chatId, unread) { result ->
            if (result.isSuccess) {
                synchronized(pendingChats) { pendingChats[chatId]?.let { pendingChats[chatId] = it.copy(isMarkedUnread = unread) } }
                synchronized(chatMap) {
                    val existing = chatMap[chatId]
                    if (existing != null) chatMap[chatId] = existing.copy(isMarkedUnread = unread)
                }
                _chats.value = synchronized(chatMap) { chatMap.values.toList() }
            }
            done(result)
        }
    }

    fun deleteSelectedMessages(
        chatId: Long,
        ids: LongArray,
        forEveryone: Boolean,
        done: (Result<TdApi.Ok>) -> Unit,
    ) {
        features.delete(chatId, ids, forEveryone) { result ->
            if (result.isSuccess) _messages.update { map -> map + (chatId to map[chatId].orEmpty().filterNot { it.id in ids }) }
            done(result)
        }
    }

    // Heap slice 3 (Dec 12 OOM family): these lookup caches were
    // unbounded ConcurrentHashMaps — every user/chat TDLib ever
    // reported stayed resident for the process life. All entries
    // are re-fetchable from TDLib, so each cache is now LRU-bounded
    // (see BoundedCache). chatDrafts stays unbounded on purpose:
    // evicting it would silently lose a typed draft.
    val subscriberCache = BoundedCache<Long, Boolean>(USER_SIDE_CACHE_LIMIT)
    val userSubscriberCache get() = subscriberCache
    val chatIdToUserId = BoundedCache<Long, Long>(USER_SIDE_CACHE_LIMIT)
    val userPhoneCache = BoundedCache<Long, String>(USER_SIDE_CACHE_LIMIT)
    val userCache = BoundedCache<Long, TdApi.User>(USER_CACHE_LIMIT)
    val chatDrafts = java.util.concurrent.ConcurrentHashMap<Long, String>()
    val forumTopicsCache = BoundedCache<Long, List<ForumTopicModel>>(FORUM_TOPICS_CACHE_LIMIT)

    // Slice 5b: chatId -> user may manage topics there. Filled
    // when forum topics load; absent means unknown, and unknown
    // never blocks a send into a closed topic.
    private val forumManageRightsCache =
        BoundedCache<Long, Boolean>(FORUM_TOPICS_CACHE_LIMIT)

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
    var scopePrivateChatsMuted = false
    var scopeGroupChatsMuted = false
    var scopeChannelChatsMuted = false
    private val prefMutedChatsKey = "teleflip_muted_chat_ids"
    private val prefMutedSoundChatsKey = "teleflip_muted_sound_chat_ids"
    private val prefChatSoundUriPrefix = "teleflip_chat_sound_uri_"
    private val prefSavedStickersKey = "teleflip_saved_stickers"
    private val prefSavedGifsKey = "teleflip_saved_gifs"
    private val prefPendingDownloadsKey = "pending_download_file_ids"
    private val maxPendingDownloads = 200
    private val localSavedStickers = java.util.concurrent.CopyOnWriteArrayList<StickerItem>()
    private val localSavedGifs = java.util.concurrent.CopyOnWriteArrayList<SavedGifItem>()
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

    private var tdClient: Client? = null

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
        _chats.value = synchronized(chatMap) { chatMap.values.toList() }
    }

    @androidx.annotation.VisibleForTesting
    internal fun setMessagesForTesting(messages: Map<Long, List<MessageModel>>) {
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

    // =========================================================================
    // Persistent chat cache (Joe-reported 1.0.7 bug (b), Dec 3 2026)
    // =========================================================================
    //
    // The chat list and every conversation used to live only in memory:
    // on a cold start the UI was empty until TDLib synced. The cache
    // core (`storage/ChatCache.kt`) holds the snapshots; this section
    // wires it in:
    //   - restoreChatCache(): on start, before TDLib connects, load the
    //     saved chat list + each chat's messages into _chats/_messages
    //     so the UI is populated instantly. Live sync merges over it:
    //     handleMessagesList merges by id, and addOrUpdateChat keeps
    //     the restored pin/order for stale snapshots (pins fix).
    //   - snapshot collectors: every _chats / _messages emission is
    //     debounced (chatCacheSnapshotDelayMs) and then written back,
    //     so every mutation site is covered without touching ~30 call
    //     sites. An empty chat list is never persisted — before the
    //     first sync the flow is transiently empty and must not wipe
    //     a saved cache.
    // A cache failure must never block login: start() wraps the
    // restore + collector start, and the snapshot writers log and
    // swallow storage errors (a failed write retries on the next
    // change).

    /** Debounce between the last _chats/_messages emission and its snapshot write. */
    var chatCacheSnapshotDelayMs: Long = 2_000L

    // B12 slice 3: one store per account slot, resolved by the
    // active slot at call time. The primary slot keeps the cache
    // dir itself; later slots use their own subdirectory
    // (AccountSlotPolicy.chatCacheDirName), so switching accounts
    // can never restore or overwrite another account's chats.
    private val chatCacheStores = mutableMapOf<Int, ChatCacheStore>()

    private fun chatCacheStore(slot: Int): ChatCacheStore =
        synchronized(chatCacheStores) {
            chatCacheStores.getOrPut(slot) { chatCacheStoreFactory(context, slot) }
        }

    private fun activeChatCacheStore(): ChatCacheStore = chatCacheStore(com.teleflip.app.storage.AccountSlots.activeSlot(context))

    /**
     * Chat-cache size control (Joe-reported 1.0.7 bug (b), step 3):
     * the cap lives in the cache's own meta.json — the store is the
     * single source of truth, so the Settings button reads it here
     * and writes it here, with no second preference to drift.
     * Setting a smaller cap shrinks the cache to it right away
     * (oldest unpinned chats first; pinned chats and the chat list
     * are never evicted); the callback reports the bytes freed, on
     * the main thread, so Settings can toast it like the Keep-Media
     * dialog. The getter reads one tiny file; the setters run the
     * file walk off the main thread.
     */
    fun getChatCacheMaxBytes(): Long = activeChatCacheStore().getMaxBytes()

    fun setChatCacheMaxBytes(
        bytes: Long,
        onResult: (Long) -> Unit,
    ) {
        scope.launch(Dispatchers.IO) {
            val store = activeChatCacheStore()
            store.setMaxBytes(ChatCacheLimits.clamp(bytes))
            val freed = store.enforceLimit()
            withContext(Dispatchers.Main) {
                onResult(freed)
            }
        }
    }

    /** Current cache usage in bytes, read off the main thread for the Settings dialog title. */
    fun getChatCacheUsageBytes(onResult: (Long) -> Unit) {
        scope.launch(Dispatchers.IO) {
            val used =
                try {
                    activeChatCacheStore().totalBytes()
                } catch (_: Exception) {
                    0L
                }
            withContext(Dispatchers.Main) {
                onResult(used)
            }
        }
    }

    private var chatCacheRestored = false
    private var chatCacheCollectorsStarted = false
    private var lastSavedChats: List<ChatModel>? = null
    private var lastSavedMessages: Map<Long, List<MessageModel>> = emptyMap()

    @androidx.annotation.VisibleForTesting
    internal fun restoreChatCache() {
        if (chatCacheRestored) return
        // B12 slice 3: restore the active slot's own cache. The
        // slot is captured up front and re-checked before anything
        // is applied, so a switch mid-load cannot land the old
        // account's chats under the new one.
        val slot = com.teleflip.app.storage.AccountSlots.activeSlot(context)
        val store = chatCacheStore(slot)
        if (chatMap.isEmpty() && _chats.value.isEmpty()) {
            val cachedChats = store.loadChats()
            if (cachedChats.isNotEmpty() &&
                com.teleflip.app.storage.AccountSlots.activeSlot(context) == slot
            ) {
                val models = cachedChats.map { it.toModel() }
                // Restore now runs beside TDLib client creation (see
                // start()), so live chats may have landed while the
                // cache was loading: re-check under the lock and
                // never overwrite them.
                val applied =
                    synchronized(chatMap) {
                        if (chatMap.isEmpty()) {
                            models.forEach { chatMap[it.id] = it }
                            true
                        } else {
                            false
                        }
                    }
                if (applied) {
                    _chats.value = synchronized(chatMap) { chatMap.values.toList() }
                    // Bounded restore (Joe-reported 1.1.6 startup,
                    // Dec 12 2026): this used to load EVERY cached
                    // chat's messages into _messages, where they
                    // stayed retained for the whole process on a
                    // 48 MiB heap — minutes of sync later the heap
                    // was pinned and few-KB allocations OOM'd
                    // (fingerprints 57a137c2 / 9d3e0035). Only the
                    // most recent chats get their tail restored;
                    // the rest load from TDLib when opened, and
                    // their cache files stay on disk untouched.
                    val restoredMessages = restoreBoundedMessages(store, models)
                    if (restoredMessages.isNotEmpty() && _messages.value.isEmpty()) {
                        _messages.value = restoredMessages
                    }
                    lastSavedChats = models
                    lastSavedMessages = restoredMessages
                }
            }
        }
        // Live data already present (reconnect, or a test seeded it):
        // the cache must never overwrite it. A switch during the
        // load reset the flag for the new slot; do not set it here
        // or the new slot would never restore its own cache.
        if (com.teleflip.app.storage.AccountSlots.activeSlot(context) == slot) {
            chatCacheRestored = true
        }
    }

    private fun restoreBoundedMessages(
        store: com.teleflip.app.storage.ChatCacheStore,
        models: List<ChatModel>,
    ): Map<Long, List<MessageModel>> {
        val restoredMessages = mutableMapOf<Long, List<MessageModel>>()
        try {
            for (chat in models.take(RESTORE_MESSAGE_CHAT_LIMIT)) {
                val cached = store.loadMessages(chat.id)
                if (cached.isNotEmpty()) {
                    restoredMessages[chat.id] =
                        cached.takeLast(RESTORE_MESSAGE_PER_CHAT_LIMIT).map { it.toModel() }
                }
            }
        } catch (_: OutOfMemoryError) {
            // The chat list is the instant-open win; restored
            // messages are a convenience. Drop them rather than
            // die before TDLib connects.
            restoredMessages.clear()
        }
        return restoredMessages
    }

    @androidx.annotation.VisibleForTesting
    internal fun startChatCacheSnapshotCollectors() {
        if (chatCacheCollectorsStarted) return
        chatCacheCollectorsStarted = true
        scope.launch {
            _chats.collectLatest {
                delay(chatCacheSnapshotDelayMs)
                snapshotChats()
            }
        }
        scope.launch {
            _messages.collectLatest {
                delay(chatCacheSnapshotDelayMs)
                snapshotMessages()
            }
        }
    }

    private fun snapshotChats() {
        // B12 slice 3: snapshot into the active slot's own cache.
        // Slot and chats are captured together and the slot is
        // re-checked before writing, so a switch in between cannot
        // persist the old account's list as the new account's.
        val slot = com.teleflip.app.storage.AccountSlots.activeSlot(context)
        val chats = _chats.value
        if (chats.isEmpty() || chats == lastSavedChats) return
        if (com.teleflip.app.storage.AccountSlots.activeSlot(context) != slot) return
        try {
            val store = chatCacheStore(slot)
            store.saveChats(chats.map { CachedChat.fromModel(it) })
            store.enforceLimit()
            if (com.teleflip.app.storage.AccountSlots.activeSlot(context) == slot) {
                lastSavedChats = chats
            }
        } catch (e: OutOfMemoryError) {
            // Dec 9 OOM pair: this snapshot OOM'd in CachedChat.fromModel
            // on the Schok's 48 MiB heap and, OutOfMemoryError not being
            // an Exception, escaped as a crash. The cache is a cold-start
            // convenience — skip this snapshot, drop it (no retry until
            // the list changes again), and do not report: building a
            // report allocates too.
            if (com.teleflip.app.storage.AccountSlots.activeSlot(context) == slot) {
                lastSavedChats = chats
            }
        } catch (e: Exception) {
            com.teleflip.app.report.AdbReporter.reportError(tag, "Chat cache snapshot failed: ${e.message}")
        }
    }

    private fun snapshotMessages() {
        // Same slot-capture guard as snapshotChats (B12 slice 3).
        val slot = com.teleflip.app.storage.AccountSlots.activeSlot(context)
        val current = _messages.value
        if (com.teleflip.app.storage.AccountSlots.activeSlot(context) != slot) return
        try {
            val store = chatCacheStore(slot)
            for ((chatId, messages) in current) {
                if (messages == lastSavedMessages[chatId]) continue
                store.saveMessages(chatId, messages.map { CachedMessage.fromModel(it) })
                if (messages.isNotEmpty()) store.touchChat(chatId)
            }
            if (com.teleflip.app.storage.AccountSlots.activeSlot(context) == slot) {
                lastSavedMessages = current
            }
        } catch (e: OutOfMemoryError) {
            // Same Dec 9 OOM class as snapshotChats: skip, drop, no report.
            if (com.teleflip.app.storage.AccountSlots.activeSlot(context) == slot) {
                lastSavedMessages = current
            }
        } catch (e: Exception) {
            com.teleflip.app.report.AdbReporter.reportError(tag, "Chat cache snapshot failed: ${e.message}")
        }
    }

    var chatBatchSize: Int = DEFAULT_CHAT_BATCH_SIZE

    companion object {
        const val DEFAULT_CHAT_BATCH_SIZE = 10

        /** Chats whose cached messages restore at startup (see restoreChatCache). */
        const val RESTORE_MESSAGE_CHAT_LIMIT = 15

        /** Cached messages restored per chat at startup (the tail). */
        const val RESTORE_MESSAGE_PER_CHAT_LIMIT = 50

        /** Delay before the automatic contact sync after Ready. */
        const val AUTO_CONTACT_SYNC_DELAY_MS = 30_000L

        /** Full TdApi.User objects kept resident (heap slice 3). */
        const val USER_CACHE_LIMIT = 512

        /** Live presence entries kept resident (heap slice 3). */
        const val USER_STATUS_CACHE_LIMIT = 1024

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
        const val DEFAULT_MUTE_DURATION_SECONDS = 31_536_000
        private val MEDIA_TYPE_BY_CONSTRUCTOR =
            mapOf(
                TdApi.MessageContact.CONSTRUCTOR to MediaType.CONTACT,
                TdApi.MessageVoiceNote.CONSTRUCTOR to MediaType.VOICE,
                TdApi.MessageAudio.CONSTRUCTOR to MediaType.AUDIO,
                TdApi.MessageLocation.CONSTRUCTOR to MediaType.LOCATION,
                TdApi.MessageLiveLocation.CONSTRUCTOR to MediaType.LOCATION,
                TdApi.MessageVenue.CONSTRUCTOR to MediaType.LOCATION,
                TdApi.MessagePhoto.CONSTRUCTOR to MediaType.PHOTO,
                TdApi.MessageDocument.CONSTRUCTOR to MediaType.DOCUMENT,
                TdApi.MessageSticker.CONSTRUCTOR to MediaType.STICKER,
                TdApi.MessageVideo.CONSTRUCTOR to MediaType.VIDEO,
                TdApi.MessageVideoNote.CONSTRUCTOR to MediaType.VIDEO,
                TdApi.MessageAnimation.CONSTRUCTOR to MediaType.ANIMATION,
                TdApi.MessagePoll.CONSTRUCTOR to MediaType.POLL,
                TdApi.MessagePaidMedia.CONSTRUCTOR to MediaType.PAID_MEDIA,
                TdApi.MessageInvoice.CONSTRUCTOR to MediaType.INVOICE,
                TdApi.MessagePaymentSuccessful.CONSTRUCTOR to MediaType.PAYMENT_RECEIPT,
                TdApi.MessagePaymentSuccessfulBot.CONSTRUCTOR to MediaType.PAYMENT_RECEIPT,
            )
        const val PREMIUM_BOT_USERNAME = "PremiumBot"

        fun isInsufficientStarsError(errorMessage: String?): Boolean = com.teleflip.app.model.StarsPaymentErrorMatcher.isInsufficientStarsError(errorMessage)

        fun classifyStarsPaymentError(
            result: TdApi.Object?,
            requiredStars: Long = 0L,
            messageFormatter: ((rawError: String?, verificationUrl: String?) -> String)? = null,
        ): StarsPurchaseResult.Failure {
            val defaultMessage = "Payment was not completed. Check your Stars balance and try again."
            return when (result) {
                is TdApi.Error -> {
                    val rawMessage = result.message.orEmpty()
                    val kind =
                        if (isInsufficientStarsError(rawMessage)) {
                            StarsPaymentErrorKind.INSUFFICIENT_STARS
                        } else {
                            StarsPaymentErrorKind.GENERIC
                        }
                    StarsPurchaseResult.Failure(
                        kind = kind,
                        message = messageFormatter?.invoke(rawMessage, null) ?: rawMessage.ifBlank { defaultMessage },
                        requiredStars = requiredStars,
                        code = result.code,
                    )
                }
                is TdApi.PaymentResult -> {
                    val verificationUrl = result.verificationUrl.orEmpty()
                    val kind =
                        if (verificationUrl.isNotBlank()) {
                            StarsPaymentErrorKind.VERIFICATION_REQUIRED
                        } else {
                            StarsPaymentErrorKind.GENERIC
                        }
                    StarsPurchaseResult.Failure(
                        kind = kind,
                        message = messageFormatter?.invoke(null, verificationUrl) ?: defaultMessage,
                        requiredStars = requiredStars,
                    )
                }
                else ->
                    StarsPurchaseResult.Failure(
                        kind = StarsPaymentErrorKind.GENERIC,
                        message = messageFormatter?.invoke(null, null) ?: defaultMessage,
                        requiredStars = requiredStars,
                    )
            }
        }

        private val DEFAULT_CUSTOM_EMOJIS =
            mapOf(
                "custom_emoji_1001" to StickerItem(fileId = 1001, emoji = "⭐", filePath = null, setName = "Custom Emoji 1001"),
                "custom_emoji_1002" to StickerItem(fileId = 1002, emoji = "🚀", filePath = null, setName = "Custom Emoji 1002"),
                "custom_emoji_1003" to StickerItem(fileId = 1003, emoji = "💎", filePath = null, setName = "Custom Emoji 1003"),
                "custom_emoji_1004" to StickerItem(fileId = 1004, emoji = "⚡", filePath = null, setName = "Custom Emoji 1004"),
                "custom_emoji_1005" to StickerItem(fileId = 1005, emoji = "🎉", filePath = null, setName = "Custom Emoji 1005"),
            )

        // Heap slice 6: was an unbounded static ConcurrentHashMap;
        // every registered custom emoji stayed resident for the
        // process life. Defaults are re-seeded here and also fall
        // back via DEFAULT_CUSTOM_EMOJIS on read, so eviction of a
        // default is harmless; a registered sticker evicted under
        // pressure simply re-registers on its next use.
        private val customEmojiCache =
            BoundedCache<String, StickerItem>(CUSTOM_EMOJI_CACHE_LIMIT).apply {
                DEFAULT_CUSTOM_EMOJIS.forEach { (key, item) -> this[key] = item }
            }

        @Volatile
        private var instance: TelegramManager? = null

        fun getInstance(context: Context): TelegramManager {
            return instance ?: synchronized(this) {
                instance ?: TelegramManager(context.applicationContext ?: context).also { instance = it }
            }
        }

        @androidx.annotation.VisibleForTesting
        internal fun resetInstance() {
            synchronized(this) {
                instance = null
            }
        }

        @androidx.annotation.VisibleForTesting
        internal fun resetInstanceForTesting() {
            synchronized(this) {
                instance = null
            }
        }

        @androidx.annotation.VisibleForTesting
        internal fun setInstanceForTesting(manager: TelegramManager?) {
            synchronized(this) {
                instance = manager
            }
        }

        fun registerCustomEmojiSticker(
            key: String,
            item: StickerItem,
        ) {
            customEmojiCache[key] = item
        }

        fun getCustomEmojiSticker(key: String): StickerItem? = customEmojiCache[key] ?: DEFAULT_CUSTOM_EMOJIS[key]

        fun getCustomEmojiFilePath(key: String): String? {
            val item = getCustomEmojiSticker(key) ?: return null
            return item.filePath?.ifBlank { null }
        }
    }

    private suspend fun sendQuery(query: TdApi.Function<*>): TdApi.Object =
        suspendCancellableCoroutine { continuation ->
            val client = tdClient
            if (client == null) {
                continuation.resumeWith(Result.failure(IllegalStateException("TDLib client is null")))
                return@suspendCancellableCoroutine
            }
            try {
                client.send(query) { obj ->
                    if (continuation.isActive) {
                        if (obj is TdApi.Error) {
                            continuation.resumeWith(Result.failure(Exception("TDLib Error [${obj.code}]: ${obj.message}")))
                        } else if (obj != null) {
                            continuation.resumeWith(Result.success(obj))
                        } else {
                            continuation.resumeWith(Result.failure(NullPointerException("Received null result from TDLib")))
                        }
                    }
                }
            } catch (e: Exception) {
                if (continuation.isActive) {
                    continuation.resumeWith(Result.failure(e))
                }
            }
        }

    fun dispatchChatBatches(
        chatIds: LongArray,
        batchSize: Int = chatBatchSize,
        skipKnown: Boolean = false,
    ) {
        if (chatIds.isEmpty()) return
        val effectiveBatchSize = batchSize.coerceAtLeast(1)
        val semaphore = Semaphore(effectiveBatchSize)
        // Failure accounting for ONE coalesced summary (triage #1+#2):
        // timeouts and stale ids used to file a bug report per chat.
        val timeouts = AtomicInteger(0)
        val chatNotFound = AtomicInteger(0)
        val unexpected = AtomicInteger(0)
        val firstUnexpected = java.util.concurrent.atomic.AtomicReference<String?>(null)
        scope.launch {
            val jobs =
                chatIds.asList().mapNotNull { id ->
                    // Pagination re-asks for the whole loaded prefix every
                    // page: re-fetching chats already in the map wastes the
                    // GetChat slots the tail needs on a slow phone, so the
                    // Chats handler skips them (their updates still arrive
                    // via updateNewChat / updateChatPosition). Ids TDLib
                    // already called not-found are skipped the same way.
                    if (deadChatIds.contains(id)) return@mapNotNull null
                    if (skipKnown && synchronized(chatMap) { chatMap.containsKey(id) }) {
                        return@mapNotNull null
                    }
                    launch {
                        semaphore.withPermit {
                            fetchChatInBatch(id, timeouts, chatNotFound, unexpected, firstUnexpected)
                        }
                    }
                }
            jobs.joinAll()
            val summary =
                BatchChatFetchPolicy.summaryReport(
                    timeouts.get(),
                    chatNotFound.get(),
                    unexpected.get(),
                    firstUnexpected.get(),
                )
            if (summary != null) {
                com.teleflip.app.report.AdbReporter.reportError(tag, summary)
            } else if (timeouts.get() > 0 || chatNotFound.get() > 0) {
                Log.w(
                    tag,
                    "Batch chat fetch: ${timeouts.get()} timeout(s), " +
                        "${chatNotFound.get()} chat-not-found (local only)",
                )
            }
        }
    }

    private suspend fun fetchChatInBatch(
        id: Long,
        timeouts: AtomicInteger,
        chatNotFound: AtomicInteger,
        unexpected: AtomicInteger,
        firstUnexpected: java.util.concurrent.atomic.AtomicReference<String?>,
    ) {
        try {
            val result =
                withTimeoutOrNull(10000L) {
                    sendQuery(TdApi.GetChat(id))
                }
            if (result is TdApi.Chat) {
                addOrUpdateChat(result)
            } else if (result == null) {
                timeouts.incrementAndGet()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            when (BatchChatFetchPolicy.classifyError(e.message)) {
                BatchChatFetchPolicy.Failure.CHAT_NOT_FOUND -> {
                    chatNotFound.incrementAndGet()
                    synchronized(deadChatIds) {
                        if (BatchChatFetchPolicy.shouldRememberDead(deadChatIds.size)) {
                            deadChatIds.add(id)
                        }
                    }
                }
                BatchChatFetchPolicy.Failure.EXPECTED,
                BatchChatFetchPolicy.Failure.TIMEOUT,
                -> Unit
                BatchChatFetchPolicy.Failure.UNEXPECTED -> {
                    unexpected.incrementAndGet()
                    firstUnexpected.compareAndSet(null, e.message)
                }
            }
        }
    }

    // Telegram API credentials (SEC-04): stored encrypted under a
    // Keystore-held wrapping key via CredentialStore; a plaintext
    // value from an older install is migrated on first read. A null
    // read (unset, or Keystore key lost) falls back to the compiled-in
    // BuildVars values, exactly as the old plaintext read did.
    var apiId: Int
        get() {
            val v = CredentialStore.getApiId(context)
            if (v != null && v !in setOf(0, 21724, 4)) return v
            return org.telegram.messenger.BuildVars.APP_ID
        }
        set(value) = CredentialStore.setApiId(context, value)

    var apiHash: String
        get() {
            val h = CredentialStore.getApiHash(context)
            if (!h.isNullOrBlank() && h != "3e0cb5da6ec029b3a0b168a6b23d57f7" && h != "014b35b6184100b085b0d0572f9b5103") return h
            return org.telegram.messenger.BuildVars.APP_HASH
        }
        set(value) = CredentialStore.setApiHash(context, value)

    var keypadTimeoutMs: Long
        get() {
            return try {
                val v = prefs.getLong("keypad_timeout_ms", 500L)
                if (v == 300L || v == 500L || v == 900L) v else 500L
            } catch (e: Exception) {
                try {
                    val v = prefs.getInt("keypad_timeout_ms", 500).toLong()
                    if (v == 300L || v == 500L || v == 900L) v else 500L
                } catch (e2: Exception) {
                    500L
                }
            }
        }
        set(value) {
            val validValue = if (value == 300L || value == 500L || value == 900L) value else 500L
            prefs.edit().putLong("keypad_timeout_ms", validValue).apply()
        }

    var backgroundPushEnabled: Boolean
        get() =
            try {
                prefs.getBoolean("bg_push_enabled", true)
            } catch (_: Exception) {
                true
            }
        set(value) {
            prefs.edit()?.putBoolean("bg_push_enabled", value)?.apply()
        }

    init {
        if (instance == null) {
            instance = this
        }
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

    fun start() {
        synchronized(clientLock) {
            if (tdClient != null || isStartingClient) {
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "TDLib Client already active or starting; skipping start()")
                return
            }
            if (isClosingClient) {
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "TDLib Client is closing; queuing reconnect on close")
                reconnectPending = true
                return
            }
            isStartingClient = true
        }
        // Cache restore runs BESIDE client creation, not before
        // it (Joe-reported 1.1.6 startup, Dec 12 2026): parsing
        // the whole cache first delayed TDLib connect by however
        // long the SD-card JSON took, on every cold start.
        // restoreChatCache re-checks for live data before
        // applying, so the race is safe.
        scope.launch(Dispatchers.IO) {
            try {
                restoreChatCache()
                startChatCacheSnapshotCollectors()
            } catch (e: Exception) {
                com.teleflip.app.report.AdbReporter.reportError(tag, "Chat cache restore failed: ${e.message}")
            } catch (_: OutOfMemoryError) {
                // Restore is a convenience; never let it kill start.
            }
        }
        scope.launch(Dispatchers.IO) {
            try {
                _connectionState.value = "Connecting..."
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "Creating TDLib Client...")
                // Crash-report port (P-04, spec §5.3): the client
                // creation is a trail point — a connect crash then
                // shows whether the client was ever created.
                com.teleflip.app.report.AdbReporter.recordBreadcrumb("telegram", "creating TDLib client")
                val client = Client.create(this@TelegramManager, null, null)
                synchronized(clientLock) {
                    isStartingClient = false
                    if (client == null) {
                        _connectionState.value = "Init error"
                        com.teleflip.app.report.AdbReporter.reportError(tag, "Client.create returned null")
                    } else {
                        tdClient = client
                        applySavedProxy()
                    }
                }
            } catch (e: Throwable) {
                synchronized(clientLock) {
                    isStartingClient = false
                }
                com.teleflip.app.report.AdbReporter.reportError(tag, "Client creation error: ${e.message}", e)
                _connectionState.value = "Init error"
            }
        }
    }

    fun stop() {
        clearCallSession()
        clearAuthTimeoutSafeguard()
        isAuthQueryInProgress = false
        scope.launch(Dispatchers.IO) {
            try {
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "Closing TDLib client instance...")
                tdClient?.send(TdApi.Close(), this@TelegramManager)
            } catch (e: Throwable) {
                Log.w(tag, "Error during native client teardown: ${e.message}")
            }
            tdClient = null
            _connectionState.value = "Offline"
        }
    }

    /**
     * Stop TDLib writing its database directory so a session backup
     * (parity A1) can copy it, blocking the calling thread until
     * AuthorizationStateClosed confirms the client is released or
     * [timeoutMs] passes. True means the database directory is
     * quiesced (or no client was running); false means the backup
     * must not proceed — client still starting, another quiesce in
     * flight, or the close did not land in time. Never call on the
     * main thread. The caller restarts TDLib afterwards with
     * [restartAfterSessionBackup], whatever the outcome; if a timed
     * -out close lands later, that restart is queued behind it by
     * [start]'s reconnect-pending path.
     */
    fun quiesceForSessionBackupBlocking(timeoutMs: Long): Boolean {
        val client: Client?
        val latch = CountDownLatch(1)
        synchronized(clientLock) {
            if (quiesceLatch != null || isStartingClient) return false
            client = tdClient
            if (client == null && !isClosingClient) return true
            quiesceLatch = latch
            isClosingClient = true
            reconnectPending = false
        }
        if (client != null) {
            try {
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "Closing TDLib client for session backup...")
                client.send(TdApi.Close(), this@TelegramManager)
            } catch (e: Throwable) {
                Log.w(tag, "Error closing TDLib for session backup: ${e.message}")
                synchronized(clientLock) {
                    if (quiesceLatch === latch) quiesceLatch = null
                }
                return false
            }
        }
        return try {
            latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        } finally {
            synchronized(clientLock) {
                if (quiesceLatch === latch) quiesceLatch = null
            }
        }
    }

    /** Restart TDLib after a session backup/restore quiesce. */
    fun restartAfterSessionBackup() {
        start()
    }

    fun retryConnection() {
        clearAuthTimeoutSafeguard()
        isAuthQueryInProgress = false
        val activeClient: Client?
        synchronized(clientLock) {
            activeClient = tdClient
            if (activeClient == null && !isStartingClient) {
                reconnectPending = false
                start()
                return
            }
            isClosingClient = true
            reconnectPending = true
        }
        scope.launch(Dispatchers.IO) {
            try {
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "Closing TDLib client for clean reconnection...")
                activeClient?.send(TdApi.Close(), this@TelegramManager)
            } catch (e: Throwable) {
                Log.w(tag, "Error during native client teardown: ${e.message}")
                synchronized(clientLock) {
                    isClosingClient = false
                    tdClient = null
                }
                start()
            }
        }
    }

    /**
     * Switch the active account slot (parity B12 slice 2). The
     * registry is set first, the old account's in-memory state is
     * cleared so nothing of it renders (or snapshots into the
     * primary chat cache) under the new account, then TDLib is
     * closed and restarted — the auth handler resolves the new
     * slot's database/files/key on the fresh client, and a free
     * slot lands in the normal login flow. A free slot is marked
     * occupied as soon as login starts, so abandoning the login
     * and coming back resumes on that slot instead of offering it
     * as untouched.
     */
    fun switchAccountSlot(
        slot: Int,
        onComplete: (Boolean, String) -> Unit,
    ) {
        val active = com.teleflip.app.storage.AccountSlots.activeSlot(context)
        val occupied = com.teleflip.app.storage.AccountSlots.occupiedSlots(context)
        when (com.teleflip.app.model.AccountSlotPolicy.switchDecision(active, slot, occupied)) {
            com.teleflip.app.model.AccountSlotPolicy.SwitchDecision.SAME_SLOT -> {
                onComplete(false, "Already on ${com.teleflip.app.storage.AccountSlots.label(context, slot)}")
                return
            }
            com.teleflip.app.model.AccountSlotPolicy.SwitchDecision.INVALID -> {
                onComplete(false, "That account slot does not exist")
                return
            }
            com.teleflip.app.model.AccountSlotPolicy.SwitchDecision.SWITCH,
            com.teleflip.app.model.AccountSlotPolicy.SwitchDecision.ADD_ACCOUNT,
            -> Unit
        }
        if (!com.teleflip.app.storage.AccountSlots.setActiveSlot(context, slot)) {
            onComplete(false, "That account slot does not exist")
            return
        }
        com.teleflip.app.storage.AccountSlots.markOccupied(context, slot)
        clearCallSession()
        clearAccountScopedState()
        _authState.value = AuthState.Initial
        retryConnection()
        val label = com.teleflip.app.storage.AccountSlots.label(context, slot)
        onComplete(true, "Switching to $label...")
    }

    /**
     * Drop everything that belongs to the account being left:
     * chats, messages, folders, contacts, stories and the
     * per-chat/per-user caches. Without this the previous
     * account's chat list would render under the new account
     * until sync replaced it — and the chat-cache snapshot
     * collectors would persist it as the new account's.
     */
    private fun clearAccountScopedState() {
        synchronized(chatMap) { chatMap.clear() }
        synchronized(pendingChats) { pendingChats.clear() }
        deadChatIds.clear()
        _chats.value = emptyList()
        _messages.value = emptyMap()
        _currentUser.value = null
        _chatFolders.value = emptyList()
        _folderChatIds.value = emptyMap()
        _folderUnreadCounts.value = emptyMap()
        mainChatListPosition = 0
        folderLoadsInFlight.clear()
        _contacts.value = emptyList()
        _userStatuses.value = emptyMap()
        storyPosterInputs = emptyMap()
        _storyPosters.value = emptyList()
        _activeLiveShares.value = emptyList()
        _chatWallpapers.value = emptyMap()
        _emojiChatThemes.value = emptyList()
        _chatThemes.value = emptyMap()
        clearAllChatActions()
        lastSentChatAction.clear()
        _slowModeStates.value = emptyMap()
        _downloadProgress.value = emptyMap()
        userCache.clear()
        userPhoneCache.clear()
        subscriberCache.clear()
        forumTopicsCache.clear()
        forumManageRightsCache.clear()
        messageEffectCache.clear()
        messageEffectPending.clear()
        _availableMessageEffectIds.value = emptyList()
        currentUserIsPremium = false
        groupMembersCache.clear()
        chatNotificationSettingsCache.clear()
        supergroupToChatIdMap.clear()
        forumCheckedSupergroups.clear()
        lastSavedChats = null
        lastSavedMessages = emptyMap()
        chatCacheRestored = false
    }

    private val _isAuthQueryInProgress = MutableStateFlow(false)
    val isAuthQueryInProgressFlow: StateFlow<Boolean> = _isAuthQueryInProgress.asStateFlow()

    var isAuthQueryInProgress: Boolean
        get() = _isAuthQueryInProgress.value
        private set(value) {
            _isAuthQueryInProgress.value = value
        }

    private var authTimeoutJob: Job? = null

    private fun startAuthTimeoutSafeguard() {
        authTimeoutJob?.cancel()
        authTimeoutJob =
            scope.launch {
                delay(15_000L)
                if (isAuthQueryInProgress) {
                    com.teleflip.app.report.AdbReporter.reportError(tag, "Auth query timed out after 15 seconds")
                    isAuthQueryInProgress = false
                    val timeoutMsg = "Request timed out after 15 seconds. Please try again."
                    when (val curr = _authState.value) {
                        is AuthState.WaitPhoneNumber -> _authState.value = curr.copy(errorMessage = timeoutMsg)
                        is AuthState.WaitOtherDeviceConfirmation -> _authState.value = curr.copy(errorMessage = timeoutMsg)
                        is AuthState.WaitCode -> _authState.value = curr.copy(errorMessage = timeoutMsg)
                        is AuthState.WaitPassword -> _authState.value = curr.copy(errorMessage = timeoutMsg)
                        is AuthState.WaitRegistration -> _authState.value = curr.copy(errorMessage = timeoutMsg)
                        else -> _authState.value = AuthState.Error(timeoutMsg)
                    }
                    runAutoProxyFailover()
                }
            }
    }

    private fun clearAuthTimeoutSafeguard() {
        authTimeoutJob?.cancel()
        authTimeoutJob = null
    }

    private fun isClientActive(): Boolean {
        return tdClient != null && _connectionState.value != "Init error"
    }

    private fun handleClientUnavailable() {
        com.teleflip.app.report.AdbReporter.reportError(tag, "Authorization submission attempted while TDLib client is unavailable")
        val msg = "Telegram client unavailable. Please check connection or tap Retry Connection."
        when (val curr = _authState.value) {
            is AuthState.WaitPhoneNumber -> _authState.value = curr.copy(errorMessage = msg)
            is AuthState.WaitOtherDeviceConfirmation -> _authState.value = curr.copy(errorMessage = msg)
            is AuthState.WaitCode -> _authState.value = curr.copy(errorMessage = msg)
            is AuthState.WaitPassword -> _authState.value = curr.copy(errorMessage = msg)
            is AuthState.WaitRegistration -> _authState.value = curr.copy(errorMessage = msg)
            else -> _authState.value = AuthState.WaitPhoneNumber(errorMessage = msg)
        }
        runAutoProxyFailover()
    }

    private var lastPhoneNumber: String = ""

    @androidx.annotation.VisibleForTesting
    internal fun setAuthQueryInProgressForTesting(inProgress: Boolean) {
        isAuthQueryInProgress = inProgress
    }

    fun sendPhoneNumber(
        phone: String,
        defaultCallingCode: String? = null,
    ) {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "sendPhoneNumber ignored: authorization query already in flight")
            return
        }
        val knownCodes =
            com.teleflip.app.ui.CountryCatalog
                .loadFromAssets(context)
                .map { it.callingCode }
                .toSet()
        val normalizedResult =
            com.teleflip.app.input.PhoneNumberNormalizer.normalize(
                rawInput = phone,
                defaultCallingCode = defaultCallingCode,
                knownCallingCodes = knownCodes,
            )
        val normalized =
            when (normalizedResult) {
                is com.teleflip.app.input.PhoneNormalizationResult.Valid -> normalizedResult.e164
                is com.teleflip.app.input.PhoneNormalizationResult.Invalid -> {
                    _authState.value = AuthState.WaitPhoneNumber(errorMessage = normalizedResult.reason)
                    return
                }
            }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        isAuthQueryInProgress = true
        startAuthTimeoutSafeguard()
        lastPhoneNumber = normalized
        com.teleflip.app.report.AdbReporter.reportInfo(tag, "Submitting phone number ending in ${normalized.takeLast(2)}")
        val settings =
            TdApi.PhoneNumberAuthenticationSettings().apply {
                allowFlashCall = false
                allowMissedCall = false
                isCurrentPhoneNumber = true
                allowSmsRetrieverApi = false
            }
        tdClient?.send(TdApi.SetAuthenticationPhoneNumber(normalized, settings), this)
    }

    fun requestQrCodeLogin() {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "requestQrCodeLogin ignored: authorization query already in flight")
            return
        }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        isAuthQueryInProgress = true
        startAuthTimeoutSafeguard()
        com.teleflip.app.report.AdbReporter.reportInfo(tag, "Requesting QR code authentication")
        tdClient?.send(TdApi.RequestQrCodeAuthentication(longArrayOf()), this)
    }

    fun showPhoneNumberLogin() {
        val currentState = _authState.value
        if (isAuthQueryInProgress && currentState is AuthState.WaitCode) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "showPhoneNumberLogin ignored: authorization query already in flight")
            return
        }
        val phoneToEdit =
            when (currentState) {
                is AuthState.WaitCode -> currentState.phoneNumber.ifBlank { lastPhoneNumber }
                else -> lastPhoneNumber
            }
        _authState.value = AuthState.WaitPhoneNumber(initialPhoneNumber = phoneToEdit)
    }

    fun checkCode(code: String) {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "checkCode ignored: authorization query already in flight")
            return
        }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        isAuthQueryInProgress = true
        startAuthTimeoutSafeguard()
        tdClient?.send(TdApi.CheckAuthenticationCode(code), this)
    }

    fun resendAuthenticationCode() {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "resendAuthenticationCode ignored: authorization query already in flight")
            return
        }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        isAuthQueryInProgress = true
        startAuthTimeoutSafeguard()
        com.teleflip.app.report.AdbReporter.reportInfo(tag, "Requesting authentication code resend")
        tdClient?.send(TdApi.ResendAuthenticationCode(TdApi.ResendCodeReasonUserRequest()), this)
    }

    fun checkPassword(password: String) {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "checkPassword ignored: authorization query already in flight")
            return
        }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        isAuthQueryInProgress = true
        startAuthTimeoutSafeguard()
        tdClient?.send(TdApi.CheckAuthenticationPassword(password), this)
    }

    fun requestPasswordRecovery() {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "requestPasswordRecovery ignored: authorization query already in flight")
            return
        }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        isAuthQueryInProgress = true
        tdClient?.send(TdApi.RequestAuthenticationPasswordRecovery(), this)
    }

    fun recoverPassword(code: String) {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "recoverPassword ignored: authorization query already in flight")
            return
        }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        isAuthQueryInProgress = true
        tdClient?.send(TdApi.RecoverAuthenticationPassword(code, "", ""), this)
    }

    fun resetAccount() {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "resetAccount ignored: authorization query already in flight")
            return
        }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        isAuthQueryInProgress = true
        tdClient?.send(TdApi.DeleteAccount("Account reset requested from login view", ""), this)
    }

    fun registerUser(
        firstName: String,
        lastName: String = "",
        disableNotification: Boolean = false,
    ) {
        if (isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "registerUser ignored: authorization query already in flight")
            return
        }
        val validation = com.teleflip.app.model.RegistrationPolicy.validate(firstName, lastName)
        if (validation is com.teleflip.app.model.RegistrationPolicy.ValidationResult.Invalid) {
            val curr = _authState.value
            if (curr is AuthState.WaitRegistration) {
                _authState.value = curr.copy(errorMessage = validation.message)
            }
            return
        }
        if (!isClientActive()) {
            handleClientUnavailable()
            return
        }
        val valid = validation as com.teleflip.app.model.RegistrationPolicy.ValidationResult.Valid
        isAuthQueryInProgress = true
        startAuthTimeoutSafeguard()
        com.teleflip.app.report.AdbReporter.reportInfo(tag, "Submitting user registration")
        tdClient?.send(TdApi.RegisterUser(valid.firstName, valid.lastName, disableNotification), this)
    }

    internal fun createSendOptions(
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        effectId: Long = 0L,
    ): TdApi.MessageSendOptions {
        val effectiveSchedulingState =
            if (schedulingState is TdApi.MessageSchedulingStateSendAtDate) {
                val nowSec = (System.currentTimeMillis() / 1000).toInt()
                if (schedulingState.sendDate <= nowSec) null else schedulingState
            } else {
                schedulingState
            }
        return TdApi.MessageSendOptions().apply {
            this.disableNotification = disableNotification
            this.schedulingState = effectiveSchedulingState
            this.effectId = effectId
        }
    }

    @androidx.annotation.VisibleForTesting
    internal var textEntityParserForTesting: ((TdApi.ParseTextEntities) -> TdApi.Object?)? = null

    /**
     * Parses inline MarkdownV2 text via synchronous TDLib [TdApi.ParseTextEntities].
     * Falls back to plain [TdApi.FormattedText] when TDLib is uninitialized or returns
     * a parse error so literal punctuation never blocks sending.
     */
    internal fun parseFormattedText(text: String): TdApi.FormattedText {
        if (text.isEmpty()) return TdApi.FormattedText("", emptyArray())
        val customParser = textEntityParserForTesting
        if (customParser == null && tdClient == null) {
            return TdApi.FormattedText(text, emptyArray())
        }
        val request = TdApi.ParseTextEntities(text, TdApi.TextParseModeMarkdown(2))
        val result =
            try {
                customParser?.invoke(request) ?: Client.execute(request)
            } catch (e: Throwable) {
                Log.d(tag, "Markdown parse failed, falling back to plain text: ${e.message}")
                null
            }
        return result as? TdApi.FormattedText ?: TdApi.FormattedText(text, emptyArray())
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
    ) {
        if (text.isBlank()) return

        if (tdClient == null) {
            reportOperationError("Cannot send message: TDLib is not initialized")
            return
        }
        // Slice 5b: refuse a closed-topic send before the draft
        // is cleared, so the typed text survives the refusal.
        forumTopicSendRefusal(chatId)?.let {
            reportOperationError(it)
            return
        }
        saveChatDraft(chatId, "")

        // Live TDLib send text message
        val delay = _slowModeStates.value[chatId]?.delaySeconds ?: 0
        if (delay > 0) {
            updateSlowModeCooldown(chatId, delay)
        }

        val formattedText =
            if (entities.isNotEmpty()) {
                TdApi.FormattedText(text, entities.toTypedArray())
            } else {
                parseFormattedText(text)
            }
        val content =
            TdApi.InputMessageText(
                formattedText,
                // B2 step 2: null keeps TDLib's default (preview
                // generated); the Send Options choice sends the bare
                // link with the preview explicitly disabled.
                if (disableLinkPreview) {
                    TdApi.LinkPreviewOptions(true, "", false, false, false)
                } else {
                    null
                },
                true,
            )
        val sendReq =
            TdApi.SendMessage().apply {
                this.chatId = chatId
                this.inputMessageContent = content
                this.options =
                    createSendOptions(disableNotification, schedulingState, effectId)
                if (replyToMessageId != 0L) {
                    applyReplyToMessageId(this, replyToMessageId)
                }
            }
        dispatchMessage(sendReq)
    }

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
        _operationError.value = message
        Log.e(tag, message)
    }

    private fun dispatchMessage(request: TdApi.SendMessage) {
        val client = tdClient
        if (client == null) {
            reportOperationError("Cannot send message: TDLib is not initialized")
            return
        }
        forumTopicSendRefusal(request.chatId)?.let {
            reportOperationError(it)
            return
        }
        val topicId = chatMap[request.chatId]?.activeTopicId ?: 0L
        if (topicId != 0L) {
            request.topicId = TdApi.MessageTopicForum(topicId.toInt())
        }
        client.send(request) { result ->
            if (result is TdApi.Error) {
                val msg = result.message.orEmpty()
                val slowModeMatch = Regex("""SLOWMODE_WAIT_(\d+)""", RegexOption.IGNORE_CASE).find(msg)
                if (slowModeMatch != null) {
                    val seconds = slowModeMatch.groupValues[1].toIntOrNull() ?: 0
                    if (seconds > 0) {
                        updateSlowModeCooldown(request.chatId, seconds)
                    }
                } else {
                    reportOperationError("Message was not sent: $msg")
                }
            }
            // UpdateNewMessage owns insertion. The send callback may arrive after
            // UpdateMessageSendSucceeded and contain an obsolete pending ID.
        }
    }

    private fun applyReplyToMessageId(
        sendReq: TdApi.SendMessage,
        replyToMessageId: Long,
    ) {
        try {
            val field = sendReq.javaClass.getField("replyToMessageId")
            field.setLong(sendReq, replyToMessageId)
        } catch (e: Throwable) {
            try {
                val replyToField = sendReq.javaClass.getField("replyTo")
                val replyClass = Class.forName("org.drinkless.tdlib.TdApi\$InputMessageReplyToMessage")
                val replyObj = replyClass.getDeclaredConstructor().newInstance()
                replyClass.getField("messageId").setLong(replyObj, replyToMessageId)
                replyToField.set(sendReq, replyObj)
            } catch (ex: Throwable) {
                Log.w(tag, "Reply field mapping not supported in this TDLib build: ${ex.message}")
            }
        }
    }

    fun editMessageText(
        chatId: Long,
        messageId: Long,
        newText: String,
        onComplete: ((Boolean) -> Unit)? = null,
    ) {
        val trimmed = newText.trim()
        if (trimmed.isEmpty()) {
            onComplete?.invoke(false)
            return
        }

        val client = tdClient
        if (client == null) {
            onComplete?.invoke(false)
            return
        }

        try {
            val content =
                TdApi.InputMessageText(
                    parseFormattedText(trimmed),
                    null,
                    true,
                )
            val req =
                TdApi.EditMessageText().apply {
                    this.chatId = chatId
                    this.messageId = messageId
                    this.inputMessageContent = content
                }
            client.send(req) { result ->
                val ok = result is TdApi.Message || result is TdApi.Ok
                if (result is TdApi.Error) reportOperationError(result.message)
                if (result is TdApi.Message) handleMessageContentUpdated(chatId, messageId, result.content)
                scope.launch(Dispatchers.Main) {
                    onComplete?.invoke(ok)
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to edit message via TDLib: ${e.message}")
            onComplete?.invoke(false)
        }
    }

    fun editMessageCaption(
        chatId: Long,
        messageId: Long,
        newCaption: String,
        onComplete: ((Boolean) -> Unit)? = null,
    ) {
        val trimmed = newCaption.trim()
        val parsedCaption = parseFormattedText(trimmed)

        val currentMap = _messages.value.toMutableMap()
        val chatMsgs = (currentMap[chatId] ?: emptyList()).toMutableList()
        val idx = chatMsgs.indexOfFirst { it.id == messageId }
        if (idx >= 0) {
            val updatedMsg = chatMsgs[idx].copy(mediaCaption = parsedCaption.text, isEdited = true)
            chatMsgs[idx] = updatedMsg
            currentMap[chatId] = chatMsgs
            _messages.value = currentMap

            if (idx == chatMsgs.lastIndex) {
                _chats.value =
                    _chats.value.map {
                        if (it.id == chatId) {
                            val newSummary = updatedMsg.text.ifBlank { parsedCaption.text }
                            it.copy(lastMessage = newSummary)
                        } else {
                            it
                        }
                    }
            }
        }

        val client = tdClient
        if (client == null) {
            onComplete?.invoke(idx >= 0)
            return
        }

        try {
            val req =
                TdApi.EditMessageCaption().apply {
                    this.chatId = chatId
                    this.messageId = messageId
                    this.replyMarkup = null
                    this.caption = parsedCaption
                }
            client.send(req) { result ->
                val ok = result is TdApi.Message || result is TdApi.Ok
                if (result is TdApi.Message) handleMessageContentUpdated(chatId, messageId, result.content)
                scope.launch(Dispatchers.Main) {
                    onComplete?.invoke(ok)
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to edit message caption via TDLib: ${e.message}")
            onComplete?.invoke(idx >= 0)
        }
    }

    fun toggleMessageReaction(
        chatId: Long,
        messageId: Long,
        emoji: String,
    ) {
        if (emoji.isBlank()) return
        val client = tdClient
        if (client == null) {
            reportOperationError("TDLib is not initialized")
            return
        }
        val message = _messages.value[chatId]?.find { it.id == messageId } ?: return
        val reactionType = ReactionMapper.toTdReactionType(emoji) ?: return
        val existingReaction = message.reactions.find { it.key == emoji }
        val shouldAdd = existingReaction?.isChosen != true
        val previousReactions = message.reactions
        val optimisticReactions = ReactionMapper.applyOptimisticToggle(previousReactions, emoji, shouldAdd)

        _messages.update { current ->
            current + (
                chatId to
                    current[chatId].orEmpty().map { item ->
                        if (item.id == messageId) item.copy(reactions = optimisticReactions) else item
                    }
            )
        }

        try {
            val funcObj: TdApi.Function<*> =
                if (shouldAdd) {
                    TdApi.AddMessageReaction(chatId, messageId, reactionType, false, true)
                } else {
                    TdApi.RemoveMessageReaction(chatId, messageId, reactionType)
                }
            client.send(funcObj) { result ->
                if (result is TdApi.Error) {
                    _messages.update { current ->
                        current + (
                            chatId to
                                current[chatId].orEmpty().map { item ->
                                    if (item.id == messageId && item.reactions == optimisticReactions) {
                                        item.copy(reactions = previousReactions)
                                    } else {
                                        item
                                    }
                                }
                        )
                    }
                    reportOperationError(result.message)
                }
            }
        } catch (e: Throwable) {
            _messages.update { current ->
                current + (
                    chatId to
                        current[chatId].orEmpty().map { item ->
                            if (item.id == messageId && item.reactions == optimisticReactions) {
                                item.copy(reactions = previousReactions)
                            } else {
                                item
                            }
                        }
                )
            }
            Log.w(tag, "Reaction API dispatch skipped: ${e.message}")
        }
    }

    fun fetchAvailableReactions(
        chatId: Long,
        messageId: Long,
        rowSize: Int = ReactionMapper.AVAILABLE_REACTIONS_ROW_SIZE,
        onResult: (AvailableReactionsResult) -> Unit,
    ) {
        if (tdClient == null || _connectionState.value == "Offline") {
            scope.launch(Dispatchers.Main) {
                onResult(ReactionMapper.fallbackAvailableReactions())
            }
            return
        }
        scope.launch(Dispatchers.IO) {
            val response =
                try {
                    withTimeoutOrNull(2_500L) {
                        sendQuery(TdApi.GetMessageAvailableReactions(chatId, messageId, rowSize))
                    }
                } catch (_: Exception) {
                    null
                }
            val mapped =
                if (response is TdApi.AvailableReactions) {
                    ReactionMapper.fromAvailableReactions(response)
                } else {
                    ReactionMapper.fallbackAvailableReactions()
                }
            withContext(Dispatchers.Main) {
                onResult(mapped)
            }
        }
    }

    fun fetchMessageAddedReactions(
        chatId: Long,
        messageId: Long,
        reactionKey: String? = null,
        offset: String = "",
        limit: Int = ReactionMapper.ADDED_REACTIONS_PAGE_LIMIT,
        onResult: (AddedReactionsPage?) -> Unit,
    ) {
        if (tdClient == null || _connectionState.value == "Offline") {
            scope.launch(Dispatchers.Main) {
                onResult(null)
            }
            return
        }
        val boundedLimit = limit.coerceIn(1, ReactionMapper.ADDED_REACTIONS_PAGE_LIMIT)
        val filterType = reactionKey?.let { ReactionMapper.toTdReactionType(it) }
        scope.launch(Dispatchers.IO) {
            val response =
                try {
                    withTimeoutOrNull(5_000L) {
                        sendQuery(
                            TdApi.GetMessageAddedReactions(
                                chatId,
                                messageId,
                                filterType,
                                offset,
                                boundedLimit,
                            ),
                        )
                    }
                } catch (_: Exception) {
                    null
                }
            val page =
                if (response is TdApi.AddedReactions) {
                    val items =
                        response.reactions.orEmpty().mapNotNull { added ->
                            val key = ReactionMapper.reactionKey(added.type) ?: return@mapNotNull null
                            val senderName = resolveSenderName(added.senderId)
                            AddedReactionItem(
                                reactionKey = key,
                                senderName = senderName,
                                isOutgoing = added.isOutgoing,
                                date = added.date,
                            )
                        }
                    AddedReactionsPage(
                        totalCount = response.totalCount,
                        items = items,
                        nextOffset = response.nextOffset.orEmpty(),
                    )
                } else {
                    null
                }
            withContext(Dispatchers.Main) {
                onResult(page)
            }
        }
    }

    fun toggleChatPin(
        chatId: Long,
        currentPinned: Boolean,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val newValue = !currentPinned
        synchronized(chatMap) {
            val existing = chatMap[chatId]
            if (existing != null) {
                chatMap[chatId] = existing.copy(isPinned = newValue)
            }
            val sortedList = sortChatList(chatMap.values.toList())
            chatMap.clear()
            sortedList.forEach { chatMap[it.id] = it }
        }
        _chats.value = synchronized(chatMap) { chatMap.values.toList() }

        val client = tdClient
        if (client == null) {
            onResult?.invoke(newValue)
            return
        }

        val request =
            TdApi.ToggleChatIsPinned().apply {
                this.chatList = TdApi.ChatListMain()
                this.chatId = chatId
                this.isPinned = newValue
            }
        client.send(request) { result ->
            if (result is TdApi.Error) {
                reportOperationError(result.message)
                synchronized(chatMap) {
                    val existing = chatMap[chatId]
                    if (existing != null) {
                        chatMap[chatId] = existing.copy(isPinned = currentPinned)
                    }
                    val sortedList = sortChatList(chatMap.values.toList())
                    chatMap.clear()
                    sortedList.forEach { chatMap[it.id] = it }
                }
                _chats.value = synchronized(chatMap) { chatMap.values.toList() }
            }
            scope.launch(Dispatchers.Main) { onResult?.invoke(if (result is TdApi.Ok) newValue else currentPinned) }
        }
    }

    private fun updateLocalPinnedState(
        chatId: Long,
        messageId: Long,
        newPinned: Boolean,
    ) {
        _messages.update { current ->
            val chatMsgs =
                (current[chatId] ?: emptyList()).map { msg ->
                    if (msg.id == messageId) {
                        msg.copy(isPinned = newPinned)
                    } else {
                        msg
                    }
                }
            current + (chatId to chatMsgs)
        }

        synchronized(chatMap) {
            val existing = chatMap[chatId] ?: _chats.value.find { it.id == chatId }
            if (existing != null) {
                val currentPinnedIds = existing.getEffectivePinnedMessageIds()
                val newPinnedIds =
                    if (newPinned) {
                        if (currentPinnedIds.contains(messageId)) currentPinnedIds else currentPinnedIds + messageId
                    } else {
                        currentPinnedIds.filter { it != messageId }
                    }
                val newPinnedSingleId = newPinnedIds.lastOrNull() ?: 0L
                chatMap[chatId] =
                    existing.copy(
                        pinnedMessageId = newPinnedSingleId,
                        pinnedMessageIds = newPinnedIds,
                    )
            }
        }
        _chats.value =
            synchronized(chatMap) {
                if (chatMap.isNotEmpty()) {
                    chatMap.values.toList()
                } else {
                    _chats.value.map { chat ->
                        if (chat.id == chatId) {
                            val currentPinnedIds = chat.getEffectivePinnedMessageIds()
                            val newPinnedIds =
                                if (newPinned) {
                                    if (currentPinnedIds.contains(messageId)) currentPinnedIds else currentPinnedIds + messageId
                                } else {
                                    currentPinnedIds.filter { it != messageId }
                                }
                            val newPinnedSingleId = newPinnedIds.lastOrNull() ?: 0L
                            chat.copy(
                                pinnedMessageId = newPinnedSingleId,
                                pinnedMessageIds = newPinnedIds,
                            )
                        } else {
                            chat
                        }
                    }
                }
            }
    }

    fun togglePinMessage(
        chatId: Long,
        messageId: Long,
        currentPinned: Boolean,
        disableNotification: Boolean = false,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val newPinned = !currentPinned
        updateLocalPinnedState(chatId, messageId, newPinned)

        val client = tdClient
        if (client == null) {
            reportOperationError("TDLib is not initialized")
            onResult?.invoke(newPinned)
            return
        }
        val request =
            if (newPinned) {
                TdApi.PinChatMessage().apply {
                    this.chatId = chatId
                    this.messageId = messageId
                    this.disableNotification = disableNotification
                }
            } else {
                TdApi.UnpinChatMessage(chatId, messageId)
            }
        client.send(request) { result ->
            if (result is TdApi.Ok) {
                updateLocalPinnedState(chatId, messageId, newPinned)
            } else if (result is TdApi.Error) {
                reportOperationError(result.message)
                // The server refused the pin change: roll the optimistic
                // local state back, so the UI never shows a pin the
                // server does not have (same rule toggleChatPin
                // already applies to chat pins).
                updateLocalPinnedState(chatId, messageId, currentPinned)
            }
            if (onResult != null) {
                try {
                    scope.launch(Dispatchers.Main) { onResult.invoke(if (result is TdApi.Ok) newPinned else currentPinned) }
                } catch (e: Throwable) {
                    onResult.invoke(if (result is TdApi.Ok) newPinned else currentPinned)
                }
            }
        }
    }

    fun markChatAsRead(chatId: Long) {
        val chatMsgs = _messages.value[chatId] ?: emptyList()
        val unreadIds = chatMsgs.filter { !it.isOutbound }.map { it.id }.toLongArray()
        if (unreadIds.isNotEmpty()) {
            // Explicit user action from the chat-list menu on a closed
            // chat: force-read is correct here (see markMessagesAsRead).
            markMessagesAsRead(chatId, unreadIds, forceRead = true)
        }
        synchronized(chatMap) {
            val existing = chatMap[chatId]
            if (existing != null) chatMap[chatId] = existing.copy(unreadCount = 0)
        }
        _chats.value = synchronized(chatMap) { chatMap.values.toList() }
    }

    fun saveChatDraft(
        chatId: Long,
        draftText: String,
    ) {
        val trimmed = draftText.trim()
        if (trimmed.isEmpty()) {
            chatDrafts.remove(chatId)
        } else {
            chatDrafts[chatId] = trimmed
        }
        synchronized(chatMap) {
            val existing = chatMap[chatId]
            if (existing != null) chatMap[chatId] = existing.copy(draftText = trimmed)
        }
        // Perf round 2: coalesced flush instead of an immediate
        // whole-list emission per draft save (the collector
        // re-filters and re-submits the entire chat list).
        scheduleChatListFlush()

        val draftMessage =
            if (trimmed.isNotEmpty()) {
                TdApi.DraftMessage(
                    null,
                    (System.currentTimeMillis() / 1000).toInt(),
                    TdApi.DraftMessageContentText(
                        parseFormattedText(trimmed),
                        null,
                    ),
                    0L,
                    null,
                )
            } else {
                null
            }
        val req = TdApi.SetChatDraftMessage(chatId, null, draftMessage)
        tdClient?.send(req, this)
    }

    fun handleChatDraftUpdated(
        chatId: Long,
        draftText: String,
    ) {
        val trimmed = draftText.trim()
        if (trimmed.isEmpty()) {
            chatDrafts.remove(chatId)
        } else {
            chatDrafts[chatId] = trimmed
        }
        synchronized(chatMap) {
            val existing = chatMap[chatId]
            if (existing != null) chatMap[chatId] = existing.copy(draftText = trimmed)
        }
        // Immediate emission, unlike saveChatDraft's coalesced
        // flush: a cloud draft sync is a rare remote event, not a
        // per-keystroke local save, and chats.value must carry the
        // synced draft at once (CI #1005: coalescing here left the
        // published list stale and broke draft-sync semantics).
        _chats.value = synchronized(chatMap) { sortChatList(chatMap.values.toList()) }
    }

    fun getChatDraft(chatId: Long): String = chatDrafts[chatId] ?: ""

    fun sendPhoto(
        chatId: Long,
        filePath: String,
        caption: String = "",
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
    ) {
        try {
            val inputPhoto =
                TdApi.InputPhoto().apply {
                    this.photo = TdApi.InputFileLocal(filePath)
                }
            val photoContent =
                TdApi.InputMessagePhoto().apply {
                    this.photo = inputPhoto
                    this.caption = parseFormattedText(caption)
                }
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = photoContent
                    this.options = createSendOptions(disableNotification, schedulingState)
                }
            sendChatAction(chatId, TdApi.ChatActionUploadingPhoto(0))
            dispatchMessage(sendReq)
        } catch (e: Exception) {
            Log.e(tag, "Failed to send photo via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

    fun sendDocument(
        chatId: Long,
        filePath: String,
        caption: String = "",
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
    ) {
        try {
            val inputDoc =
                TdApi.InputDocument().apply {
                    this.document = TdApi.InputFileLocal(filePath)
                }
            val docContent =
                TdApi.InputMessageDocument().apply {
                    this.document = inputDoc
                    this.caption = parseFormattedText(caption)
                }
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = docContent
                    this.options = createSendOptions(disableNotification, schedulingState)
                }
            sendChatAction(chatId, TdApi.ChatActionUploadingDocument(0))
            dispatchMessage(sendReq)
        } catch (e: Exception) {
            Log.e(tag, "Failed to send document via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

    fun sendStickerEmoji(
        chatId: Long,
        stickerEmoji: String,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
    ) {
        if (stickerEmoji.isBlank()) return
        val client = tdClient
        if (client == null) {
            reportOperationError("TDLib is not initialized")
            return
        }
        client.send(TdApi.GetStickers(TdApi.StickerTypeRegular(), stickerEmoji, 1, chatId)) { result ->
            val sticker = (result as? TdApi.Stickers)?.stickers?.firstOrNull()
            if (sticker != null) {
                sendSticker(chatId, sticker.sticker.id, stickerEmoji, disableNotification, schedulingState)
            } else {
                reportOperationError((result as? TdApi.Error)?.message ?: "No Telegram sticker found for $stickerEmoji")
            }
        }
    }

    fun sendLocalSticker(
        chatId: Long,
        filePath: String,
    ) {
        scope.launch {
            try {
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(filePath, bounds)
                check(bounds.outWidth > 0 && bounds.outHeight > 0) { "Cannot read sticker image" }
                val options =
                    android.graphics.BitmapFactory.Options().apply {
                        inSampleSize = com.teleflip.app.ui.calculateInSampleSize(bounds, 512, 512)
                    }
                val bitmap = android.graphics.BitmapFactory.decodeFile(filePath, options) ?: error("Cannot read sticker image")
                val scale = 512f / maxOf(bitmap.width, bitmap.height)
                val resized = android.graphics.Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1), (bitmap.height * scale).toInt().coerceAtLeast(1), true)
                val file = File.createTempFile("sticker_", ".webp", StorageManager.getCacheDirectory(context))
                try {
                    file.outputStream().use {
                        @Suppress("DEPRECATION")
                        check(resized.compress(android.graphics.Bitmap.CompressFormat.WEBP, 90, it)) { "Could not encode sticker" }
                    }
                } finally {
                    if (resized !== bitmap) resized.recycle()
                    bitmap.recycle()
                }
                dispatchMessage(
                    TdApi.SendMessage().apply {
                        this.chatId = chatId
                        this.options = createSendOptions(false, null)
                        inputMessageContent =
                            TdApi.InputMessageSticker().apply {
                                sticker =
                                    TdApi.InputSticker().apply {
                                        this.sticker = TdApi.InputFileLocal(file.absolutePath)
                                        width = (bounds.outWidth * (512f / maxOf(bounds.outWidth, bounds.outHeight))).toInt().coerceAtLeast(1)
                                        height = (bounds.outHeight * (512f / maxOf(bounds.outWidth, bounds.outHeight))).toInt().coerceAtLeast(1)
                                    }
                                emoji = ""
                            }
                    },
                )
            } catch (e: Exception) {
                reportOperationError(e.message ?: "Could not send sticker")
            }
        }
    }

    fun sendSticker(
        chatId: Long,
        stickerFileId: Int,
        emoji: String = "",
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
    ) {
        try {
            val inputSticker =
                TdApi.InputSticker().apply {
                    this.sticker = TdApi.InputFileId(stickerFileId)
                }
            val content =
                TdApi.InputMessageSticker().apply {
                    this.sticker = inputSticker
                    this.emoji = emoji
                }
            val req =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = content
                    this.options = createSendOptions(disableNotification, schedulingState)
                }
            dispatchMessage(req)
        } catch (e: Exception) {
            Log.e(tag, "Failed to send sticker via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

    fun loadInstalledStickers(onResult: (List<StickerSetModel>) -> Unit) {
        val client = tdClient
        if (client == null) {
            onResult(emptyList())
            return
        }
        client.send(TdApi.GetInstalledStickerSets(TdApi.StickerTypeRegular())) { obj ->
            if (obj is TdApi.StickerSets) {
                val resultSets = mutableListOf<StickerSetModel>()
                val count = obj.sets.size
                if (count == 0) {
                    scope.launch(Dispatchers.Main) { onResult(emptyList()) }
                    return@send
                }
                var completed = 0
                for (info in obj.sets) {
                    client.send(TdApi.GetStickerSet(info.id)) { setObj ->
                        if (setObj is TdApi.StickerSet) {
                            val items =
                                setObj.stickers.map { st ->
                                    val localPath =
                                        if (st.sticker.local.isDownloadingCompleted && st.sticker.local.path.isNotBlank()) {
                                            st.sticker.local.path
                                        } else {
                                            if (!st.sticker.local.isDownloadingActive) {
                                                requestFileDownload(st.sticker.id, 1)
                                            }
                                            null
                                        }
                                    StickerItem(
                                        fileId = st.sticker.id,
                                        emoji = st.emoji,
                                        filePath = localPath,
                                        setName = setObj.title,
                                    )
                                }
                            synchronized(resultSets) {
                                resultSets.add(StickerSetModel(setObj.id, setObj.title, items))
                            }
                        }
                        completed++
                        if (completed >= count) {
                            scope.launch(Dispatchers.Main) {
                                onResult(resultSets)
                            }
                        }
                    }
                }
            } else {
                scope.launch(Dispatchers.Main) { onResult(emptyList()) }
            }
        }
    }

    fun getCustomEmojiFilePath(key: String): String? = Companion.getCustomEmojiFilePath(key)

    fun getCustomEmojiSticker(key: String): StickerItem? = Companion.getCustomEmojiSticker(key)

    fun registerCustomEmojiSticker(
        key: String,
        item: StickerItem,
    ) {
        Companion.registerCustomEmojiSticker(key, item)
    }

    fun fetchCustomEmojiStickers(onResult: (List<StickerItem>) -> Unit) {
        val client = tdClient
        val resultList = mutableListOf<StickerItem>()

        if (client == null) {
            onResult(emptyList())
            return
        }

        try {
            client.send(TdApi.GetRecentStickers(false)) { obj ->
                if (obj is TdApi.Stickers) {
                    obj.stickers.filter { it.fullType is TdApi.StickerFullTypeCustomEmoji }.forEach { st ->
                        val customEmojiId =
                            if (st.fullType is TdApi.StickerFullTypeCustomEmoji) {
                                (st.fullType as TdApi.StickerFullTypeCustomEmoji).customEmojiId
                            } else {
                                st.id
                            }
                        val item =
                            StickerItem(
                                fileId = st.sticker.id,
                                emoji = if (st.emoji.isNotBlank()) st.emoji else "✨",
                                filePath = if (st.sticker.local.isDownloadingCompleted) st.sticker.local.path else null,
                                setName = "Custom Emoji $customEmojiId",
                            )
                        val key = "custom_emoji_$customEmojiId"
                        registerCustomEmojiSticker(key, item)
                        registerCustomEmojiSticker("custom_emoji_${st.sticker.id}", item)
                        synchronized(resultList) {
                            resultList.add(item)
                        }
                        if (!st.sticker.local.isDownloadingCompleted) {
                            resolveFile(st.sticker)
                        }
                    }
                }
                client.send(TdApi.GetInstalledStickerSets(TdApi.StickerTypeCustomEmoji())) { setObj ->
                    if (setObj is TdApi.StickerSets) {
                        var pending = setObj.sets.size
                        if (pending == 0) {
                            val finalItems = resultList.distinctBy { it.fileId }
                            scope.launch(Dispatchers.Main) { onResult(finalItems) }
                        } else {
                            for (info in setObj.sets) {
                                client.send(TdApi.GetStickerSet(info.id)) { set ->
                                    if (set is TdApi.StickerSet) {
                                        set.stickers.filter { it.fullType is TdApi.StickerFullTypeCustomEmoji }.forEach { st ->
                                            val customEmojiId =
                                                if (st.fullType is TdApi.StickerFullTypeCustomEmoji) {
                                                    (st.fullType as TdApi.StickerFullTypeCustomEmoji).customEmojiId
                                                } else {
                                                    st.id
                                                }
                                            val item =
                                                StickerItem(
                                                    fileId = st.sticker.id,
                                                    emoji = if (st.emoji.isNotBlank()) st.emoji else "✨",
                                                    filePath = if (st.sticker.local.isDownloadingCompleted) st.sticker.local.path else null,
                                                    setName = set.title,
                                                )
                                            val key = "custom_emoji_$customEmojiId"
                                            registerCustomEmojiSticker(key, item)
                                            registerCustomEmojiSticker("custom_emoji_${st.sticker.id}", item)
                                            synchronized(resultList) {
                                                resultList.add(item)
                                            }
                                            if (!st.sticker.local.isDownloadingCompleted) {
                                                resolveFile(st.sticker)
                                            }
                                        }
                                    }
                                    pending--
                                    if (pending <= 0) {
                                        val finalItems = resultList.distinctBy { it.fileId }
                                        scope.launch(Dispatchers.Main) { onResult(finalItems) }
                                    }
                                }
                            }
                        }
                    } else {
                        val finalItems = resultList.distinctBy { it.fileId }
                        scope.launch(Dispatchers.Main) { onResult(finalItems) }
                    }
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to fetch custom emoji stickers: ${e.message}")
            onResult(emptyList())
        }
    }

    fun getLocalSavedStickers(): List<StickerItem> {
        val set = prefs.getStringSet(prefSavedStickersKey, emptySet()) ?: emptySet()
        val list =
            set.mapNotNull { entry ->
                val parts = entry.split("::")
                if (parts.size < 4) return@mapNotNull null
                val it = parts.iterator()
                val id = it.next().toIntOrNull() ?: return@mapNotNull null
                val emoji = it.next()
                val path = it.next().ifBlank { null }
                val setName = it.next()
                StickerItem(id, emoji, path, setName)
            }
        return (localSavedStickers + list).distinctBy { it.fileId }
    }

    fun addLocalSavedSticker(item: StickerItem) {
        localSavedStickers.add(item)
        val currentSet = prefs.getStringSet(prefSavedStickersKey, emptySet())?.toMutableSet() ?: mutableSetOf()
        currentSet.add("${item.fileId}::${item.emoji}::${item.filePath.orEmpty()}::${item.setName}")
        prefs.edit().putStringSet(prefSavedStickersKey, currentSet).apply()
    }

    fun getLocalSavedGifs(): List<SavedGifItem> {
        val set = prefs.getStringSet(prefSavedGifsKey, emptySet()) ?: emptySet()
        val list =
            set.mapNotNull { entry ->
                val parts = entry.split("::")
                if (parts.size < 4) return@mapNotNull null
                val it = parts.iterator()
                val id = it.next().toIntOrNull() ?: return@mapNotNull null
                val path = it.next().ifBlank { null }
                val dur = it.next().toIntOrNull() ?: 0
                val caption = it.next()
                SavedGifItem(id, path, dur, caption)
            }
        return (localSavedGifs + list).distinctBy { it.fileId }
    }

    fun addLocalSavedGif(item: SavedGifItem) {
        localSavedGifs.add(item)
        val currentSet = prefs.getStringSet(prefSavedGifsKey, emptySet())?.toMutableSet() ?: mutableSetOf()
        currentSet.add("${item.fileId}::${item.filePath.orEmpty()}::${item.durationSeconds}::${item.caption}")
        prefs.edit().putStringSet(prefSavedGifsKey, currentSet).apply()
    }

    fun saveSticker(
        fileId: Int,
        emoji: String = "",
        setName: String = "",
        filePath: String? = null,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val item = StickerItem(fileId, emoji, filePath, setName)
        addLocalSavedSticker(item)
        val client = tdClient
        if (client != null && fileId > 0) {
            client.send(TdApi.AddFavoriteSticker(TdApi.InputFileId(fileId))) { result ->
                val success = result is TdApi.Ok
                scope.launch(Dispatchers.Main) { onResult?.invoke(success) }
            }
        } else {
            onResult?.invoke(true)
        }
    }

    fun saveGif(
        fileId: Int,
        duration: Int = 0,
        caption: String = "",
        filePath: String? = null,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val item = SavedGifItem(fileId, filePath, duration, caption)
        addLocalSavedGif(item)
        val client = tdClient
        if (client != null && fileId > 0) {
            client.send(TdApi.AddSavedAnimation(TdApi.InputFileId(fileId))) { result ->
                val success = result is TdApi.Ok
                scope.launch(Dispatchers.Main) { onResult?.invoke(success) }
            }
        } else {
            onResult?.invoke(true)
        }
    }

    fun loadSavedStickers(onResult: (List<StickerItem>) -> Unit) {
        val client = tdClient
        val localList = getLocalSavedStickers()
        if (client == null) {
            onResult(localList)
            return
        }
        client.send(TdApi.GetFavoriteStickers()) { obj ->
            val remoteList = mutableListOf<StickerItem>()
            if (obj is TdApi.Stickers) {
                for (st in obj.stickers) {
                    val path =
                        if (st.sticker.local.isDownloadingCompleted && st.sticker.local.path.isNotBlank()) {
                            st.sticker.local.path
                        } else {
                            null
                        }
                    remoteList.add(
                        StickerItem(
                            fileId = st.sticker.id,
                            emoji = st.emoji,
                            filePath = path,
                            setName = "Favorites",
                        ),
                    )
                }
            }
            val merged = (remoteList + localList).distinctBy { it.fileId }
            scope.launch(Dispatchers.Main) {
                onResult(merged)
            }
        }
    }

    fun loadSavedGifs(onResult: (List<SavedGifItem>) -> Unit) {
        val client = tdClient
        val localList = getLocalSavedGifs()
        if (client == null) {
            onResult(localList)
            return
        }
        client.send(TdApi.GetSavedAnimations()) { obj ->
            val list = mutableListOf<SavedGifItem>()
            if (obj is TdApi.Animations) {
                for (anim in obj.animations) {
                    val file = anim.animation
                    val path =
                        if (file.local.isDownloadingCompleted && file.local.path.isNotBlank()) {
                            file.local.path
                        } else {
                            if (file.local.canBeDownloaded && !file.local.isDownloadingActive) {
                                requestFileDownload(file.id, 1)
                            }
                            null
                        }
                    list.add(
                        SavedGifItem(
                            fileId = file.id,
                            filePath = path,
                            durationSeconds = anim.duration,
                            caption = anim.fileName.ifBlank { "GIF" },
                        ),
                    )
                }
            }
            val merged = (list + localList).distinctBy { it.fileId }
            scope.launch(Dispatchers.Main) {
                onResult(merged)
            }
        }
    }

    /**
     * Keyword sticker search over public sticker sets (parity B4).
     * Results are plain stickers: sending one by file id works whether
     * or not its set is installed.
     */
    fun searchStickers(
        query: String,
        onResult: (List<StickerItem>) -> Unit,
    ) {
        val client = tdClient
        val normalized = MediaSearchPolicy.normalizeQuery(query)
        if (client == null || normalized.isEmpty()) {
            onResult(emptyList())
            return
        }
        val request =
            TdApi.SearchStickers(
                TdApi.StickerTypeRegular(),
                "",
                normalized,
                arrayOf("en"),
                0,
                MediaSearchPolicy.MAX_RESULTS,
            )
        client.send(request) { obj ->
            val items =
                if (obj is TdApi.Stickers) {
                    obj.stickers.map { st ->
                        val localPath =
                            if (st.sticker.local.isDownloadingCompleted && st.sticker.local.path.isNotBlank()) {
                                st.sticker.local.path
                            } else {
                                if (!st.sticker.local.isDownloadingActive) {
                                    requestFileDownload(st.sticker.id, 1)
                                }
                                null
                            }
                        StickerItem(
                            fileId = st.sticker.id,
                            emoji = st.emoji,
                            filePath = localPath,
                            setName = "Search",
                        )
                    }
                } else {
                    emptyList()
                }
            scope.launch(Dispatchers.Main) { onResult(items) }
        }
    }

    /** Map one TDLib background onto the pure picker/renderer model. */
    private fun wallpaperOption(
        background: TdApi.Background,
        darkThemeDimming: Int = 0,
    ): WallpaperOption {
        val (kind, colors) =
            when (val type = background.type) {
                is TdApi.BackgroundTypeWallpaper -> WallpaperKind.WALLPAPER to emptyList()
                is TdApi.BackgroundTypeFill -> WallpaperKind.FILL to fillColors(type.fill)
                is TdApi.BackgroundTypePattern -> WallpaperKind.PATTERN to fillColors(type.fill)
                is TdApi.BackgroundTypeChatTheme -> WallpaperKind.CHAT_THEME to emptyList()
                else -> WallpaperKind.UNKNOWN to emptyList()
            }
        val documentFile = background.document?.document
        val localPath = documentFile?.let { localFilePath(it) }
        if (documentFile != null && localPath == null && !documentFile.local.isDownloadingActive) {
            // Wallpaper art is small next to media; fetch it so the
            // conversation can paint it instead of the palette colour.
            requestFileDownload(documentFile.id, 1)
        }
        return WallpaperOption(
            id = background.id,
            name = background.name.orEmpty(),
            isDark = background.isDark,
            kind = kind,
            colors = colors,
            documentFileId = documentFile?.id ?: 0,
            documentPath = localPath,
            darkThemeDimming = ChatWallpaperPolicy.clampDimming(darkThemeDimming),
        )
    }

    private fun fillColors(fill: TdApi.BackgroundFill?): List<Int> =
        when (fill) {
            is TdApi.BackgroundFillSolid -> listOf(fill.color)
            is TdApi.BackgroundFillGradient -> listOf(fill.topColor, fill.bottomColor)
            is TdApi.BackgroundFillFreeformGradient -> fill.colors?.toList().orEmpty()
            else -> emptyList()
        }

    /** Record a chat's background (null clears back to the palette). */
    private fun recordChatWallpaper(
        chatId: Long,
        background: TdApi.ChatBackground?,
    ) {
        val option = background?.background?.let { wallpaperOption(it, background.darkThemeDimming) }
        _chatWallpapers.update { current ->
            if (option == null) current - chatId else current + (chatId to option)
        }
    }

    /** Installed backgrounds for the picker (parity B5). */
    fun loadInstalledWallpapers(
        forDarkTheme: Boolean,
        onResult: (List<WallpaperOption>) -> Unit,
    ) {
        val client = tdClient
        if (client == null) {
            onResult(emptyList())
            return
        }
        client.send(TdApi.GetInstalledBackgrounds(forDarkTheme)) { obj ->
            val options =
                if (obj is TdApi.Backgrounds) {
                    ChatWallpaperPolicy.pickerOptions(obj.backgrounds.orEmpty().map { wallpaperOption(it) })
                } else {
                    emptyList()
                }
            scope.launch(Dispatchers.Main) { onResult(options) }
        }
    }

    /** Set [option] as the chat's wallpaper, for Joe only. */
    fun setChatWallpaper(
        chatId: Long,
        option: WallpaperOption,
        onResult: (Boolean) -> Unit,
    ) {
        val client = tdClient
        if (client == null) {
            onResult(false)
            return
        }
        val request =
            TdApi.SetChatBackground(
                chatId,
                TdApi.InputBackgroundRemote(option.id),
                null,
                option.darkThemeDimming,
                true,
            )
        client.send(request) { obj ->
            val ok = obj is TdApi.Ok
            if (ok) {
                _chatWallpapers.update { it + (chatId to option) }
            }
            scope.launch(Dispatchers.Main) { onResult(ok) }
        }
    }

    /** Remove the chat's wallpaper, back to the palette colour. */
    fun clearChatWallpaper(
        chatId: Long,
        onResult: (Boolean) -> Unit,
    ) {
        val client = tdClient
        if (client == null) {
            onResult(false)
            return
        }
        client.send(TdApi.DeleteChatBackground(chatId, false)) { obj ->
            val ok = obj is TdApi.Ok
            if (ok) {
                _chatWallpapers.update { it - chatId }
            }
            scope.launch(Dispatchers.Main) { onResult(ok) }
        }
    }

    /** Record a chat's theme (null clears back to no theme). */
    private fun recordChatTheme(
        chatId: Long,
        theme: TdApi.ChatTheme?,
    ) {
        val name =
            when (theme) {
                is TdApi.ChatThemeEmoji -> theme.name
                is TdApi.ChatThemeGift -> ChatThemePolicy.GIFT_THEME_MARKER
                else -> null
            }
        _chatThemes.update { current ->
            if (name.isNullOrBlank()) current - chatId else current + (chatId to name)
        }
    }

    /**
     * Set the chat's emoji theme by name, or clear it with null
     * (parity D2). TDLib syncs the pick to Joe's other clients and
     * answers with UpdateChatTheme/UpdateChatBackground; the map is
     * also updated here so the picker check moves immediately.
     */
    fun setChatTheme(
        chatId: Long,
        themeName: String?,
        onResult: (Boolean) -> Unit,
    ) {
        val client = tdClient
        if (client == null) {
            onResult(false)
            return
        }
        val theme = themeName?.let { TdApi.InputChatThemeEmoji(it) }
        client.send(TdApi.SetChatTheme(chatId, theme)) { obj ->
            val ok = obj is TdApi.Ok
            if (ok) {
                _chatThemes.update { current ->
                    if (themeName.isNullOrBlank()) current - chatId else current + (chatId to themeName)
                }
            }
            scope.launch(Dispatchers.Main) { onResult(ok) }
        }
    }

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
    ) {
        if (tdClient == null) {
            onResult(emptyList())
            return
        }
        inlineBots.queryInlineBot(
            username = "gif",
            chatId = chatId,
            query = query,
            offset = "",
            verifyInlineFlag = false,
        ) { outcome ->
            val items =
                when (outcome) {
                    is InlineQueryOutcome.Success ->
                        outcome.page.items
                            .filter { it.type == InlineBotResultType.ANIMATION && it.animationFileId != 0 }
                            .take(MediaSearchPolicy.MAX_RESULTS)
                            .map { res ->
                                SavedGifItem(
                                    fileId = res.animationFileId,
                                    filePath = res.animationFilePath,
                                    durationSeconds = res.animationDuration,
                                    caption = res.title,
                                    queryId = res.queryId,
                                    resultId = res.id,
                                )
                            }
                    else -> emptyList()
                }
            scope.launch(Dispatchers.Main) { onResult(items) }
        }
    }

    fun sendInlineQueryResult(
        chatId: Long,
        queryId: Long,
        resultId: String,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
        replyToMessageId: Long = 0L,
        onComplete: ((Result<TdApi.Message>) -> Unit)? = null,
    ) {
        val client = tdClient
        if (client == null) {
            onComplete?.invoke(Result.failure(IllegalStateException("TDLib is not connected")))
            return
        }
        try {
            val req =
                TdApi.SendInlineQueryResultMessage().apply {
                    this.chatId = chatId
                    this.queryId = queryId
                    this.resultId = resultId
                    this.hideViaBot = false
                    this.options = createSendOptions(disableNotification, schedulingState)
                    if (replyToMessageId != 0L) {
                        this.replyTo = TdApi.InputMessageReplyToMessage().apply { this.messageId = replyToMessageId }
                    }
                    val topic = chatMap[chatId]?.activeTopicId ?: 0L
                    if (topic != 0L) {
                        this.topicId = TdApi.MessageTopicForum(topic.toInt())
                    }
                }
            if (onComplete == null) {
                client.send(req, this)
            } else {
                client.send(req) { obj ->
                    val outcome =
                        when (obj) {
                            is TdApi.Message -> Result.success(obj)
                            is TdApi.Error -> Result.failure(IllegalStateException(obj.message.orEmpty().ifBlank { "Failed to send inline result" }))
                            else -> Result.failure(IllegalStateException("Unexpected response from Telegram"))
                        }
                    scope.launch(Dispatchers.Main) { onComplete(outcome) }
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to send inline query result message via TDLib: ${e.message}")
            onComplete?.invoke(Result.failure(e))
        }
    }

    fun sendSavedAnimation(
        chatId: Long,
        animFileId: Int,
        duration: Int = 0,
        caption: String = "",
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
    ) {
        try {
            val inputAnim =
                TdApi.InputAnimation().apply {
                    this.animation = TdApi.InputFileId(animFileId)
                    this.duration = duration
                }
            val content =
                TdApi.InputMessageAnimation().apply {
                    this.animation = inputAnim
                    this.caption = parseFormattedText(caption)
                }
            val req =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = content
                    this.options = createSendOptions(disableNotification, schedulingState)
                }
            dispatchMessage(req)
        } catch (e: Exception) {
            Log.e(tag, "Failed to send saved animation via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

    fun sendVideo(
        chatId: Long,
        filePath: String,
        durationSeconds: Int = 0,
        caption: String = "",
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
    ) {
        try {
            val inputVideo =
                TdApi.InputVideo().apply {
                    this.video = TdApi.InputFileLocal(filePath)
                    this.duration = durationSeconds
                }
            val videoContent =
                TdApi.InputMessageVideo().apply {
                    this.video = inputVideo
                    this.caption = parseFormattedText(caption)
                }
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = videoContent
                    this.options = createSendOptions(disableNotification, schedulingState)
                }
            sendChatAction(chatId, TdApi.ChatActionUploadingVideo(0))
            dispatchMessage(sendReq)
        } catch (e: Exception) {
            Log.e(tag, "Failed to send video via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

    fun sendAnimation(
        chatId: Long,
        filePath: String,
        caption: String = "",
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
    ) {
        try {
            val inputAnim =
                TdApi.InputAnimation().apply {
                    this.animation = TdApi.InputFileLocal(filePath)
                }
            val animContent =
                TdApi.InputMessageAnimation().apply {
                    this.animation = inputAnim
                    this.caption = parseFormattedText(caption)
                }
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = animContent
                    this.options = createSendOptions(disableNotification, schedulingState)
                }
            dispatchMessage(sendReq)
        } catch (e: Exception) {
            Log.e(tag, "Failed to send GIF via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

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
    ) {
        val trimmedQuestion = question.trim()
        val cleanOptions = options.map { it.trim() }.filter { it.isNotEmpty() }
        if (trimmedQuestion.isEmpty() || cleanOptions.size < 2) return

        try {
            val pollContent =
                TdApi.InputMessagePoll().apply {
                    this.isAnonymous = isAnonymous
                    this.allowsMultipleAnswers = if (!isQuiz) allowsMultipleAnswers else false
                    if (isQuiz) {
                        val validIndex = if (correctOptionIndex in cleanOptions.indices) correctOptionIndex else 0
                        val correctOptionIds = intArrayOf(validIndex)
                        val formattedExp = TdApi.FormattedText(explanation.trim(), emptyArray())
                        this.type = TdApi.InputPollTypeQuiz(correctOptionIds, formattedExp, null)
                    } else {
                        this.type = TdApi.InputPollTypeRegular(false)
                    }
                }
            setPollQuestionAndOptionsCompat(pollContent, trimmedQuestion, cleanOptions)
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = pollContent
                    this.options = createSendOptions(disableNotification, schedulingState)
                }
            dispatchMessage(sendReq)
        } catch (e: Throwable) {
            Log.w(tag, "Failed to dispatch TDLib InputMessagePoll: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

    /**
     * Sends one of Telegram's animated dice games (parity queue C8).
     * Telegram rolls the value server-side; only the known game
     * emoji are accepted so a stray emoji cannot fail the send.
     */
    fun sendDice(
        chatId: Long,
        emoji: String,
    ) {
        val game = DiceGamePolicy.gameFor(emoji)
        if (game == null) {
            reportOperationError("That dice game is not available")
            return
        }
        try {
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = TdApi.InputMessageDice(game.emoji, true)
                    this.options = createSendOptions()
                }
            dispatchMessage(sendReq)
        } catch (e: Throwable) {
            Log.w(tag, "Failed to dispatch TDLib InputMessageDice: ${e.message}")
            reportOperationError(e.message ?: "Could not send dice game")
        }
    }

    private fun setPollQuestionAndOptionsCompat(
        pollContent: TdApi.InputMessagePoll,
        question: String,
        options: List<String>,
    ) {
        try {
            val qField = pollContent.javaClass.getField("question")
            if (qField.type == String::class.java) {
                qField.set(pollContent, question)
            } else {
                qField.set(pollContent, TdApi.FormattedText(question, emptyArray()))
            }
            val optField = pollContent.javaClass.getField("options")
            if (optField.type == Array<String>::class.java) {
                optField.set(pollContent, options.toTypedArray())
            } else if (optField.type == Array<TdApi.InputPollOption>::class.java) {
                val inputPollOptions =
                    options.map { TdApi.InputPollOption(TdApi.FormattedText(it, emptyArray()), null) }.toTypedArray()
                optField.set(pollContent, inputPollOptions)
            } else {
                val ftArray = options.map { TdApi.FormattedText(it, emptyArray()) }.toTypedArray()
                optField.set(pollContent, ftArray)
            }
        } catch (_: Throwable) {
        }
    }

    fun votePoll(
        chatId: Long,
        messageId: Long,
        optionIndex: Int,
    ) {
        votePoll(chatId, messageId, intArrayOf(optionIndex))
    }

    fun votePoll(
        chatId: Long,
        messageId: Long,
        optionIds: IntArray,
    ) {
        val client = tdClient
        if (client == null) {
            reportOperationError("TDLib is not initialized")
            return
        }
        try {
            val req =
                TdApi.SetPollAnswer().apply {
                    this.chatId = chatId
                    this.messageId = messageId
                    this.optionIds = optionIds
                }
            client.send(req) { result ->
                if (result is TdApi.Error) reportOperationError(result.message)
            }
        } catch (e: Exception) {
            Log.w(tag, "votePoll TDLib call failed: ${e.message}")
        }
    }

    fun retractPollVote(
        chatId: Long,
        messageId: Long,
    ) {
        votePoll(chatId, messageId, intArrayOf())
    }

    suspend fun getPollVoters(
        chatId: Long,
        messageId: Long,
        optionId: Int,
        offset: Int = 0,
        limit: Int = 50,
    ): Result<List<String>> {
        return try {
            val response = sendQuery(TdApi.GetPollVoters(chatId, messageId, optionId, offset, limit))
            if (response is TdApi.PollVoters) {
                val names = response.voters.orEmpty().map { voter -> resolveSenderName(voter.voterId) }
                Result.success(names)
            } else {
                Result.failure(IllegalStateException("Unexpected poll voters response"))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(tag, "getPollVoters TDLib call failed: ${e.message}")
            Result.failure(e)
        }
    }

    fun stopPoll(
        chatId: Long,
        messageId: Long,
    ) {
        val client = tdClient
        if (client == null) {
            reportOperationError("TDLib is not initialized")
            return
        }
        try {
            val req =
                TdApi.StopPoll().apply {
                    this.chatId = chatId
                    this.messageId = messageId
                }
            client.send(req) { result ->
                if (result is TdApi.Error) reportOperationError(result.message)
            }
        } catch (e: Exception) {
            Log.w(tag, "stopPoll TDLib call failed: ${e.message}")
        }
    }

    fun toggleChatArchived(
        chatId: Long,
        currentArchived: Boolean,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val newValue = !currentArchived
        synchronized(chatMap) {
            val existing = chatMap[chatId]
            if (existing != null) {
                chatMap[chatId] = existing.copy(isArchived = newValue, isPinned = if (newValue) false else existing.isPinned)
            }
        }
        _chats.value = synchronized(chatMap) { chatMap.values.toList() }

        val client = tdClient
        if (client == null) {
            onResult?.invoke(newValue)
            return
        }

        val request = TdApi.AddChatToList(chatId, if (newValue) TdApi.ChatListArchive() else TdApi.ChatListMain())
        client.send(request) { result ->
            if (result is TdApi.Error) {
                reportOperationError(result.message)
                synchronized(chatMap) {
                    val existing = chatMap[chatId]
                    if (existing != null) {
                        chatMap[chatId] = existing.copy(isArchived = currentArchived)
                    }
                }
                _chats.value = synchronized(chatMap) { chatMap.values.toList() }
            }
            scope.launch(Dispatchers.Main) { onResult?.invoke(if (result is TdApi.Ok) newValue else currentArchived) }
        }
    }

    fun assignChatToFolder(
        chatId: Long,
        folderName: String,
    ) {
        scope.launch {
            try {
                val cleanName = folderName.trim()
                val folders = _chatFolders.value
                if (cleanName.isEmpty()) {
                    for (model in folders.filter { chatId in it.includedChatIds }) {
                        toggleChatInFolderInternal(chatId, model.id, include = false)
                    }
                    synchronized(chatMap) {
                        val existing = chatMap[chatId]
                        if (existing != null) chatMap[chatId] = existing.copy(folderName = "")
                    }
                    _chats.value = synchronized(chatMap) { chatMap.values.toList() }
                    return@launch
                }
                val target = folders.find { it.title.equals(cleanName, ignoreCase = true) }
                if (target != null) {
                    toggleChatInFolderInternal(chatId, target.id, include = true)
                } else {
                    val newModel = ChatFolderModel(id = 0, title = cleanName, includedChatIds = setOf(chatId))
                    createChatFolderInternal(newModel)
                }
            } catch (e: Exception) {
                reportOperationError(e.message ?: "Could not update chat folder")
            }
        }
    }

    /**
     * Toggles [chatId] membership in the single folder [folderId] without
     * modifying membership in any other custom folder.
     */
    fun toggleChatInFolder(
        chatId: Long,
        folderId: Int,
        include: Boolean,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                toggleChatInFolderInternal(chatId, folderId, include)
                scope.launch(Dispatchers.Main) { onResult?.invoke(true, null) }
            } catch (e: Exception) {
                val msg = e.message ?: "Could not update chat folder"
                reportOperationError(msg)
                scope.launch(Dispatchers.Main) { onResult?.invoke(false, msg) }
            }
        }
    }

    private suspend fun toggleChatInFolderInternal(
        chatId: Long,
        folderId: Int,
        include: Boolean,
    ) {
        val currentFolder =
            runCatching { sendQuery(TdApi.GetChatFolder(folderId)) as TdApi.ChatFolder }
                .getOrElse {
                    val cached =
                        _chatFolders.value.find { it.id == folderId }
                            ?: throw it
                    ChatFolderPolicy.toTdApi(cached)
                }
        if (include) {
            currentFolder.includedChatIds = (currentFolder.includedChatIds.toList() + chatId).distinct().toLongArray()
            currentFolder.excludedChatIds = currentFolder.excludedChatIds.filter { it != chatId }.toLongArray()
        } else {
            currentFolder.includedChatIds = currentFolder.includedChatIds.filter { it != chatId }.toLongArray()
            currentFolder.pinnedChatIds = currentFolder.pinnedChatIds.filter { it != chatId }.toLongArray()
            val rules = ChatFolderPolicy.fromTdApi(folderId, currentFolder).rules
            if (rules.hasAnyCategoryInclusion()) {
                currentFolder.excludedChatIds = (currentFolder.excludedChatIds.toList() + chatId).distinct().toLongArray()
            }
        }
        sendQuery(TdApi.EditChatFolder(folderId, currentFolder))
        handleChatFolderReceived(currentFolder, folderId)
        loadFolderChats(folderId)
    }

    fun createChatFolder(
        model: ChatFolderModel,
        onResult: ((ChatFolderModel?, String?) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                val created = createChatFolderInternal(model)
                scope.launch(Dispatchers.Main) { onResult?.invoke(created, null) }
            } catch (e: Exception) {
                val msg = e.message ?: "Could not create chat folder"
                reportOperationError(msg)
                scope.launch(Dispatchers.Main) { onResult?.invoke(null, msg) }
            }
        }
    }

    private suspend fun createChatFolderInternal(model: ChatFolderModel): ChatFolderModel {
        val tdFolder = ChatFolderPolicy.toTdApi(model)
        val info = sendQuery(TdApi.CreateChatFolder(tdFolder)) as TdApi.ChatFolderInfo
        val created = model.copy(id = info.id, title = info.name?.text?.text?.trim().orEmpty().ifBlank { model.title.trim() })
        _chatFolders.update { current ->
            if (current.any { it.id == info.id }) {
                current.map { if (it.id == info.id) created else it }
            } else {
                current + created
            }
        }
        runCatching { sendQuery(TdApi.GetChatFolder(info.id)) as? TdApi.ChatFolder }
            .getOrNull()
            ?.let { handleChatFolderReceived(it, info.id) }
        loadFolderChats(info.id)
        return _chatFolders.value.find { it.id == info.id } ?: created
    }

    fun editChatFolder(
        model: ChatFolderModel,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                val tdFolder = ChatFolderPolicy.toTdApi(model)
                val info = sendQuery(TdApi.EditChatFolder(model.id, tdFolder)) as? TdApi.ChatFolderInfo
                val updatedTitle = info?.name?.text?.text?.trim().orEmpty().ifBlank { model.title.trim() }
                val updated = model.copy(title = updatedTitle)
                _chatFolders.update { current ->
                    current.map { if (it.id == model.id) updated else it }
                }
                runCatching { sendQuery(TdApi.GetChatFolder(model.id)) as? TdApi.ChatFolder }
                    .getOrNull()
                    ?.let { handleChatFolderReceived(it, model.id) }
                loadFolderChats(model.id)
                scope.launch(Dispatchers.Main) { onResult?.invoke(true, null) }
            } catch (e: Exception) {
                val msg = e.message ?: "Could not update chat folder"
                reportOperationError(msg)
                scope.launch(Dispatchers.Main) { onResult?.invoke(false, msg) }
            }
        }
    }

    /**
     * Deletes only the folder configuration; passes an empty `leaveChatIds`
     * array so member chats are never left or deleted.
     */
    fun deleteChatFolder(
        folderId: Int,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                sendQuery(TdApi.DeleteChatFolder(folderId, longArrayOf()))
                _chatFolders.update { current -> current.filterNot { it.id == folderId } }
                _folderChatIds.update { current -> current - folderId }
                _folderUnreadCounts.update { current -> current - folderId }
                synchronized(chatMap) {
                    chatMap.entries.forEach { (id, chat) ->
                        if (chat.folderPositions.containsKey(folderId)) {
                            chatMap[id] = chat.copy(folderPositions = chat.folderPositions - folderId)
                        }
                    }
                }
                _chats.value = synchronized(chatMap) { chatMap.values.toList() }
                scope.launch(Dispatchers.Main) { onResult?.invoke(true, null) }
            } catch (e: Exception) {
                val msg = e.message ?: "Could not delete chat folder"
                reportOperationError(msg)
                scope.launch(Dispatchers.Main) { onResult?.invoke(false, msg) }
            }
        }
    }

    fun reorderChatFolders(
        folderIds: List<Int>,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                sendQuery(TdApi.ReorderChatFolders(folderIds.toIntArray(), mainChatListPosition))
                _chatFolders.update { current ->
                    val byId = current.associateBy { it.id }
                    val reordered = folderIds.mapNotNull { byId[it] }
                    val remaining = current.filter { it.id !in folderIds }
                    reordered + remaining
                }
                scope.launch(Dispatchers.Main) { onResult?.invoke(true, null) }
            } catch (e: Exception) {
                val msg = e.message ?: "Could not reorder chat folders"
                reportOperationError(msg)
                scope.launch(Dispatchers.Main) { onResult?.invoke(false, msg) }
            }
        }
    }

    /**
     * Loads and syncs TDLib's authoritative [TdApi.ChatListFolder] for [folderId],
     * including chats beyond the initial main-list batch.
     */
    fun loadFolderChats(
        folderId: Int,
        limit: Int = 100,
        onComplete: (() -> Unit)? = null,
    ) {
        if (folderId <= 0 || tdClient == null) {
            onComplete?.invoke()
            return
        }
        if (!folderLoadsInFlight.add(folderId)) {
            return
        }
        scope.launch {
            try {
                val chatList = TdApi.ChatListFolder(folderId)
                // LoadChats populates TDLib's folder chat list from DB/server;
                // a 404 error simply indicates all chats in this list are loaded.
                runCatching { sendQuery(TdApi.LoadChats(chatList, limit)) }
                val chatsObj = runCatching { sendQuery(TdApi.GetChats(chatList, limit)) }.getOrNull() as? TdApi.Chats
                if (chatsObj != null) {
                    val ids = chatsObj.chatIds.toList()
                    _folderChatIds.update { current -> current + (folderId to ids) }
                    if (chatsObj.chatIds.isNotEmpty()) {
                        dispatchChatBatches(chatsObj.chatIds, skipKnown = true)
                    }
                }
            } finally {
                folderLoadsInFlight.remove(folderId)
                if (onComplete != null) {
                    scope.launch(Dispatchers.Main) { onComplete() }
                }
            }
        }
    }

    fun startSecretChat(
        targetQueryOrName: String,
        userId: Long = 0L,
        onResult: (ChatModel?, String?) -> Unit,
    ) {
        if (tdClient == null) {
            onResult(null, "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val resolvedId =
                    if (userId != 0L) {
                        userId
                    } else {
                        val chat = sendQuery(TdApi.SearchPublicChat(targetQueryOrName.trim().removePrefix("@"))) as TdApi.Chat
                        (chat.type as? TdApi.ChatTypePrivate)?.userId ?: error("Select a Telegram user")
                    }
                val chat = sendQuery(TdApi.CreateNewSecretChat(resolvedId)) as TdApi.Chat
                val model = cacheCreatedChat(chat)
                withContext(Dispatchers.Main) { onResult(model, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(null, e.message ?: "Could not start secret chat") }
            }
        }
    }

    fun setSelfDestructTimer(
        chatId: Long,
        seconds: Int,
        onResult: ((Boolean, String?, Int) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                val validSeconds = seconds.coerceAtLeast(0)
                val targetChat = _chats.value.find { it.id == chatId }
                if (targetChat != null && (targetChat.chatType == ChatType.GROUP || targetChat.chatType == ChatType.CHANNEL)) {
                    val me = sendQuery(TdApi.GetMe()) as? TdApi.User
                    if (me != null) {
                        val member = sendQuery(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id))) as? TdApi.ChatMember
                        val status = member?.status
                        val isAdminOrCreator = status is TdApi.ChatMemberStatusCreator || status is TdApi.ChatMemberStatusAdministrator
                        if (!isAdminOrCreator) {
                            val errStr = "Only administrators can change auto-delete timer in groups or channels"
                            reportOperationError(errStr)
                            withContext(Dispatchers.Main) { onResult?.invoke(false, errStr, 0) }
                            return@launch
                        }
                    }
                }
                sendQuery(TdApi.SetChatMessageAutoDeleteTime(chatId, validSeconds))
                handleChatMessageAutoDeleteTimeUpdated(chatId, validSeconds)
                withContext(Dispatchers.Main) { onResult?.invoke(true, null, validSeconds) }
            } catch (e: Exception) {
                val errMsg = e.message ?: "Could not update message timer"
                reportOperationError(errMsg)
                withContext(Dispatchers.Main) { onResult?.invoke(false, errMsg, 0) }
            }
        }
    }

    fun setSelfDestructTimer(
        chatId: Long,
        seconds: Int,
        onResult: ((Int) -> Unit)?,
    ) {
        setSelfDestructTimer(chatId, seconds) { success, _, appliedSec ->
            if (success) {
                onResult?.invoke(appliedSec)
            }
        }
    }

    fun handleChatMessageAutoDeleteTimeUpdated(
        chatId: Long,
        autoDeleteTime: Int,
    ) {
        synchronized(pendingChats) {
            pendingChats[chatId]?.let {
                pendingChats[chatId] = it.copy(selfDestructTimerSec = autoDeleteTime)
            }
        }
        synchronized(chatMap) {
            val existing = chatMap[chatId]
            if (existing != null) {
                chatMap[chatId] = existing.copy(selfDestructTimerSec = autoDeleteTime)
            }
        }
        _chats.update { chats ->
            chats.map { if (it.id == chatId) it.copy(selfDestructTimerSec = autoDeleteTime) else it }
        }
    }

    /** Slice 5b: plain refusal for a closed active topic, or null. */
    private fun forumTopicSendRefusal(chatId: Long): String? {
        val topicId = chatMap[chatId]?.activeTopicId ?: 0L
        if (topicId == 0L) return null
        val topic = forumTopicsCache[chatId]?.firstOrNull { it.topicId == topicId }
        return ForumTopicGatePolicy.closedSendRefusal(topic, forumManageRightsCache[chatId])
    }

    /** Slice 5b: learn whether the user may manage topics here. */
    private fun refreshForumManageRights(chatId: Long) {
        scope.launch {
            try {
                val me = sendQuery(TdApi.GetMe()) as TdApi.User
                val self =
                    sendQuery(
                        TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id)),
                    ) as TdApi.ChatMember
                forumManageRightsCache[chatId] =
                    when (val status = self.status) {
                        is TdApi.ChatMemberStatusCreator -> true
                        is TdApi.ChatMemberStatusAdministrator ->
                            status.rights.canManageTopics
                        else -> false
                    }
            } catch (e: Exception) {
                // Rights stay unknown; unknown never blocks.
                Log.w(tag, "forum rights lookup failed: ${e.message}")
            }
        }
    }

    /**
     * Slice 5b: hide or show the General topic
     * (ToggleGeneralForumTopicIsHidden), optimistic in the
     * cached list with revert on error, like the pin toggle.
     */
    fun setGeneralTopicHidden(
        chatId: Long,
        hidden: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val existing = forumTopicsCache[chatId].orEmpty()
        forumTopicsCache[chatId] =
            existing.map {
                if (ForumTopicGatePolicy.isGeneral(it)) it.copy(isHidden = hidden) else it
            }
        val client = tdClient
        if (client == null) {
            forumTopicsCache[chatId] = existing
            onResult(!hidden, "TDLib is not initialized")
            return
        }
        try {
            val req =
                TdApi.ToggleGeneralForumTopicIsHidden().apply {
                    this.chatId = chatId
                    this.isHidden = hidden
                }
            client.send(req) { obj ->
                if (obj is TdApi.Ok) {
                    scope.launch(Dispatchers.Main) { onResult(hidden, null) }
                } else {
                    forumTopicsCache[chatId] = existing
                    val errMsg =
                        (obj as? TdApi.Error)?.message
                            ?: "Could not change General topic visibility"
                    scope.launch(Dispatchers.Main) { onResult(!hidden, errMsg) }
                }
            }
        } catch (e: Exception) {
            Log.w(tag, "setGeneralTopicHidden failed: ${e.message}")
            forumTopicsCache[chatId] = existing
            onResult(!hidden, e.message)
        }
    }

    fun loadForumTopics(
        chatId: Long,
        onResult: (List<ForumTopicModel>) -> Unit,
    ) {
        val client = tdClient
        if (client == null) {
            reportOperationError("Cannot load forum topics: TDLib is not initialized")
            onResult(forumTopicsCache[chatId].orEmpty())
            return
        }
        refreshForumManageRights(chatId)
        // Page past the first 100 topics: a busy forum can hold
        // more, and the old single request silently hid the
        // rest. Capped at 10 pages so a pathological total
        // cannot keep the D-pad menu waiting forever.

        fun loadPage(
            offsetDate: Int,
            offsetMessageId: Long,
            offsetForumTopicId: Int,
            loaded: List<ForumTopicModel>,
            pagesLeft: Int,
        ) {
            client.send(
                TdApi.GetForumTopics().apply {
                    this.chatId = chatId
                    query = ""
                    this.offsetDate = offsetDate
                    this.offsetMessageId = offsetMessageId
                    this.offsetForumTopicId = offsetForumTopicId
                    limit = 100
                },
            ) { result ->
                val page = result as? TdApi.ForumTopics
                if (page == null) {
                    if (result is TdApi.Error) reportOperationError(result.message)
                    val fallback = loaded.ifEmpty { forumTopicsCache[chatId].orEmpty() }
                    scope.launch(Dispatchers.Main) { onResult(fallback) }
                    return@send
                }
                val merged =
                    ForumTopicNavPolicy.mergeTopicPage(
                        loaded,
                        page.topics.map { topic ->
                            ForumTopicModel(
                                topicId = topic.info.forumTopicId.toLong(),
                                name = topic.info.name,
                                unreadCount = topic.unreadCount,
                                iconEmoji = "💬",
                                isClosed = topic.info.isClosed,
                                isPinned = topic.isPinned,
                                isGeneral = topic.info.isGeneral,
                                isHidden = topic.info.isHidden,
                            )
                        },
                    )
                val more =
                    pagesLeft > 1 &&
                        ForumTopicNavPolicy.hasNextTopicPage(
                            totalCount = page.totalCount,
                            loadedCount = merged.size,
                            nextOffsetForumTopicId = page.nextOffsetForumTopicId,
                        )
                if (more) {
                    loadPage(
                        offsetDate = page.nextOffsetDate,
                        offsetMessageId = page.nextOffsetMessageId,
                        offsetForumTopicId = page.nextOffsetForumTopicId,
                        loaded = merged,
                        pagesLeft = pagesLeft - 1,
                    )
                } else {
                    val topics = ForumTopicNavPolicy.sortTopics(merged)
                    forumTopicsCache[chatId] = topics
                    scope.launch(Dispatchers.Main) { onResult(topics) }
                }
            }
        }
        loadPage(
            offsetDate = 0,
            offsetMessageId = 0L,
            offsetForumTopicId = 0,
            loaded = emptyList(),
            pagesLeft = 10,
        )
    }

    /**
     * Live UpdateForumTopicInfo: rename / close / hide / a topic
     * created elsewhere reaches the cached list without a
     * reload, and a renamed active topic updates its label.
     * Chats whose topics were never loaded are skipped — the
     * next loadForumTopics fetches current state anyway.
     */
    private fun applyForumTopicInfo(info: TdApi.ForumTopicInfo) {
        val cached = forumTopicsCache[info.chatId] ?: return
        forumTopicsCache[info.chatId] =
            ForumTopicNavPolicy.applyTopicInfo(
                topics = cached,
                topicId = info.forumTopicId.toLong(),
                name = info.name,
                isClosed = info.isClosed,
                isHidden = info.isHidden,
            )
        if (!info.isHidden) {
            renameActiveForumTopic(info.chatId, info.forumTopicId.toLong(), info.name)
        }
    }

    private fun renameActiveForumTopic(
        chatId: Long,
        topicId: Long,
        name: String,
    ) {
        fun ChatModel.renamed() = if (activeTopicId == topicId) copy(activeTopicName = name) else this
        synchronized(pendingChats) {
            pendingChats[chatId]?.let { pendingChats[chatId] = it.renamed() }
        }
        synchronized(chatMap) {
            chatMap[chatId]?.let { chatMap[chatId] = it.renamed() }
        }
        _chats.value = _chats.value.map { if (it.id == chatId) it.renamed() else it }
    }

    /** Live UpdateForumTopic pin change into the cached list. */
    private fun applyForumTopicPin(update: TdApi.UpdateForumTopic) {
        val cached = forumTopicsCache[update.chatId] ?: return
        forumTopicsCache[update.chatId] =
            ForumTopicNavPolicy.applyTopicPin(
                topics = cached,
                topicId = update.forumTopicId.toLong(),
                isPinned = update.isPinned,
            )
    }

    fun createForumTopic(
        chatId: Long,
        name: String,
        iconEmoji: String = "💬",
        iconColour: Int = 0x6FB9F0,
        onResult: (ForumTopicModel?, String?) -> Unit,
    ) {
        if (tdClient == null) {
            onResult(null, "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val info =
                    sendQuery(
                        TdApi.CreateForumTopic().apply {
                            this.chatId = chatId
                            this.name = name.trim()
                            this.icon = TdApi.ForumTopicIcon(iconColour, 0L)
                        },
                    ) as TdApi.ForumTopicInfo
                val topic = ForumTopicModel(info.forumTopicId.toLong(), info.name, 0, iconEmoji)
                forumTopicsCache[chatId] = forumTopicsCache[chatId].orEmpty() + topic
                selectForumTopic(chatId, topic.topicId, topic.name)
                withContext(Dispatchers.Main) { onResult(topic, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(null, e.message ?: "Could not create topic") }
            }
        }
    }

    fun toggleForumTopicPin(
        chatId: Long,
        topicId: Long,
        currentPinned: Boolean,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val newPinned = !currentPinned
        val existing = forumTopicsCache[chatId].orEmpty()
        val updated =
            existing.map {
                if (it.topicId == topicId) it.copy(isPinned = newPinned) else it
            }.sortedByDescending { it.isPinned }
        forumTopicsCache[chatId] = updated

        val client = tdClient
        if (client == null) {
            forumTopicsCache[chatId] = existing
            onResult?.invoke(currentPinned, "TDLib is not initialized")
            return
        }

        try {
            val req =
                TdApi.ToggleForumTopicIsPinned().apply {
                    this.chatId = chatId
                    this.forumTopicId = topicId.toInt()
                    this.isPinned = newPinned
                }
            client.send(req) { obj ->
                if (obj is TdApi.Ok) {
                    scope.launch(Dispatchers.Main) {
                        onResult?.invoke(newPinned, null)
                    }
                } else {
                    val errMsg = (obj as? TdApi.Error)?.message ?: "Failed to toggle topic pin"
                    val reverted =
                        existing.map {
                            if (it.topicId == topicId) it.copy(isPinned = currentPinned) else it
                        }.sortedByDescending { it.isPinned }
                    forumTopicsCache[chatId] = reverted
                    scope.launch(Dispatchers.Main) {
                        onResult?.invoke(currentPinned, errMsg)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(tag, "toggleForumTopicPin failed: ${e.message}")
            val reverted =
                existing.map {
                    if (it.topicId == topicId) it.copy(isPinned = currentPinned) else it
                }.sortedByDescending { it.isPinned }
            forumTopicsCache[chatId] = reverted
            onResult?.invoke(currentPinned, e.message)
        }
    }

    fun toggleForumTopicPin(
        chatId: Long,
        topicId: Long,
        currentPinned: Boolean,
        onResult: (Boolean) -> Unit,
    ) {
        toggleForumTopicPin(chatId, topicId, currentPinned) { isPinned, _ ->
            onResult(isPinned)
        }
    }

    fun selectForumTopic(
        chatId: Long,
        topicId: Long,
        topicName: String,
    ) {
        // chatMap is what the send path reads for the active
        // topic; updating only _chats left sends landing outside
        // the chosen topic.
        fun ChatModel.withTopic() =
            copy(
                isForum = true,
                activeTopicId = topicId,
                activeTopicName = if (topicId == 0L) "" else topicName,
            )
        synchronized(pendingChats) {
            pendingChats[chatId]?.let { pendingChats[chatId] = it.withTopic() }
        }
        synchronized(chatMap) {
            chatMap[chatId]?.let { chatMap[chatId] = it.withTopic() }
        }
        _chats.value =
            _chats.value.map { if (it.id == chatId) it.withTopic() else it }
    }

    fun getGroupMembers(chatId: Long): List<GroupMember> = groupMembersCache[chatId].orEmpty()

    fun loadGroupMembers(
        chatId: Long,
        onResult: (List<GroupMember>, String?) -> Unit,
    ) {
        if (tdClient == null) {
            onResult(groupMembersCache[chatId].orEmpty(), "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
                val members =
                    when (val type = chat.type) {
                        is TdApi.ChatTypeBasicGroup -> {
                            val info = sendQuery(TdApi.GetBasicGroupFullInfo(type.basicGroupId)) as TdApi.BasicGroupFullInfo
                            info.members.toList()
                        }
                        is TdApi.ChatTypeSupergroup -> {
                            val result =
                                sendQuery(
                                    TdApi.GetSupergroupMembers().apply {
                                        supergroupId = type.supergroupId
                                        filter = TdApi.SupergroupMembersFilterRecent()
                                        limit = 200
                                    },
                                ) as TdApi.ChatMembers
                            result.members.toList()
                        }
                        else -> error("This chat has no group members")
                    }
                val models =
                    members.mapNotNull { member ->
                        mapChatMemberToGroupMember(member)
                    }
                groupMembersCache[chatId] = models
                withContext(Dispatchers.Main) { onResult(models, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(groupMembersCache[chatId].orEmpty(), e.message) }
            }
        }
    }

    private suspend fun mapChatMemberToGroupMember(member: TdApi.ChatMember): GroupMember? {
        val userId = (member.memberId as? TdApi.MessageSenderUser)?.userId ?: return null
        val user = userCache[userId] ?: (sendQuery(TdApi.GetUser(userId)) as TdApi.User).also { userCache[userId] = it }
        val creator = member.status is TdApi.ChatMemberStatusCreator
        val admin = creator || member.status is TdApi.ChatMemberStatusAdministrator
        val username = user.usernames?.activeUsernames?.firstOrNull().orEmpty()
        val displayName = "${user.firstName} ${user.lastName}".trim().ifEmpty { username.ifEmpty { "User $userId" } }
        return GroupMember(
            userId = userId,
            name = displayName,
            username = username,
            role =
                if (creator) {
                    "Owner"
                } else if (admin) {
                    "Admin"
                } else {
                    "Member"
                },
            status = if (user.status is TdApi.UserStatusOnline) "online" else "offline",
            isAdmin = admin,
            isCreator = creator,
        )
    }

    fun searchChatMembersForMention(
        chatId: Long,
        query: String,
        limit: Int = 50,
        onResult: (List<GroupMember>, String?) -> Unit,
    ) {
        val trimmedQuery = query.trim()
        if (tdClient == null) {
            onResult(filterGroupMembersForMention(groupMembersCache[chatId].orEmpty(), trimmedQuery), "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val result =
                    sendQuery(
                        TdApi.SearchChatMembers(chatId, trimmedQuery, limit, null),
                    ) as TdApi.ChatMembers
                val models =
                    result.members.mapNotNull { member ->
                        mapChatMemberToGroupMember(member)
                    }
                if (trimmedQuery.isEmpty() && models.isNotEmpty() && groupMembersCache[chatId].isNullOrEmpty()) {
                    groupMembersCache[chatId] = models
                }
                withContext(Dispatchers.Main) { onResult(models, null) }
            } catch (e: Exception) {
                val fallback = filterGroupMembersForMention(groupMembersCache[chatId].orEmpty(), trimmedQuery)
                withContext(Dispatchers.Main) { onResult(fallback, e.message) }
            }
        }
    }

    private fun filterGroupMembersForMention(
        members: List<GroupMember>,
        query: String,
    ): List<GroupMember> {
        if (query.isBlank()) return members
        val needle = query.trim().removePrefix("@").lowercase()
        if (needle.isEmpty()) return members
        return members.filter { member ->
            member.name.lowercase().contains(needle) ||
                member.username.lowercase().contains(needle)
        }
    }

    fun setChatMemberAdminRole(
        chatId: Long,
        userId: Long,
        makeAdmin: Boolean,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                val status: TdApi.ChatMemberStatus =
                    if (makeAdmin) {
                        val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
                        val me = sendQuery(TdApi.GetMe()) as TdApi.User
                        val self = sendQuery(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id))) as TdApi.ChatMember
                        val rights =
                            when (val selfStatus = self.status) {
                                is TdApi.ChatMemberStatusCreator ->
                                    TdApi.ChatAdministratorRights().apply {
                                        canManageChat = true
                                        canDeleteMessages = true
                                        canInviteUsers = true
                                        canRestrictMembers = true
                                        canPromoteMembers = true
                                        canChangeInfo = true
                                        if ((chat.type as? TdApi.ChatTypeSupergroup)?.isChannel == true) {
                                            canPostMessages = true
                                            canEditMessages = true
                                        } else {
                                            canPinMessages = true
                                            canManageTopics = true
                                        }
                                    }
                                is TdApi.ChatMemberStatusAdministrator -> selfStatus.rights
                                else -> error("Administrator permission required")
                            }
                        TdApi.ChatMemberStatusAdministrator().apply {
                            canBeEdited = true
                            this.rights = rights
                        }
                    } else {
                        TdApi.ChatMemberStatusMember()
                    }
                sendQuery(TdApi.SetChatMemberStatus(chatId, TdApi.MessageSenderUser(userId), status))
                groupMembersCache.remove(chatId)
                withContext(Dispatchers.Main) { onResult?.invoke(true) }
            } catch (e: Exception) {
                reportOperationError(e.message ?: "Could not change member role")
                withContext(Dispatchers.Main) { onResult?.invoke(false) }
            }
        }
    }

    fun removeChatMember(
        chatId: Long,
        userId: Long,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                sendQuery(TdApi.SetChatMemberStatus(chatId, TdApi.MessageSenderUser(userId), TdApi.ChatMemberStatusLeft()))
                groupMembersCache.remove(chatId)
                withContext(Dispatchers.Main) { onResult?.invoke(true) }
            } catch (e: Exception) {
                reportOperationError(e.message ?: "Could not remove member")
                withContext(Dispatchers.Main) { onResult?.invoke(false) }
            }
        }
    }

    /**
     * C2: banned members of a supergroup/channel, for the unban
     * list. Basic groups have no banned list and report why.
     */
    fun loadBannedMembers(
        chatId: Long,
        onResult: (List<GroupMember>, String?) -> Unit,
    ) {
        if (tdClient == null) {
            onResult(emptyList(), "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
                val type =
                    chat.type as? TdApi.ChatTypeSupergroup
                        ?: error("Bans only work in supergroups and channels, not basic groups")
                val result =
                    sendQuery(
                        TdApi.GetSupergroupMembers().apply {
                            supergroupId = type.supergroupId
                            filter = TdApi.SupergroupMembersFilterBanned("")
                            limit = 200
                        },
                    ) as TdApi.ChatMembers
                val models =
                    result.members.mapNotNull { member ->
                        val userId =
                            (member.memberId as? TdApi.MessageSenderUser)?.userId
                                ?: return@mapNotNull null
                        val user =
                            userCache[userId]
                                ?: (sendQuery(TdApi.GetUser(userId)) as TdApi.User)
                                    .also { userCache[userId] = it }
                        GroupMember(
                            userId = userId,
                            name = "${user.firstName} ${user.lastName}".trim(),
                            username = user.usernames?.activeUsernames?.firstOrNull().orEmpty(),
                            role = "Banned",
                            status =
                                if (user.status is TdApi.UserStatusOnline) {
                                    "online"
                                } else {
                                    "offline"
                                },
                            isBanned = true,
                            bannedUntilDate =
                                (member.status as? TdApi.ChatMemberStatusBanned)
                                    ?.bannedUntilDate ?: 0,
                        )
                    }
                withContext(Dispatchers.Main) { onResult(models, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(emptyList(), e.message) }
            }
        }
    }

    /** C2: ban forever (bannedUntilDate 0); the right is re-checked. */
    fun banChatMember(
        chatId: Long,
        userId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        setBanStatus(chatId, userId, banned = true, onResult)
    }

    /** C2: unban to left, so they may rejoin but are not re-added. */
    fun unbanChatMember(
        chatId: Long,
        userId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        setBanStatus(chatId, userId, banned = false, onResult)
    }

    private fun setBanStatus(
        chatId: Long,
        userId: Long,
        banned: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) {
        scope.launch {
            try {
                val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
                val me = sendQuery(TdApi.GetMe()) as TdApi.User
                val self =
                    sendQuery(
                        TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id)),
                    ) as TdApi.ChatMember
                val target =
                    sendQuery(
                        TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(userId)),
                    ) as TdApi.ChatMember
                val selfStatus =
                    when (self.status) {
                        is TdApi.ChatMemberStatusCreator ->
                            GroupInfoEditPolicy.SelfStatus.CREATOR
                        is TdApi.ChatMemberStatusAdministrator ->
                            GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR
                        is TdApi.ChatMemberStatusMember ->
                            GroupInfoEditPolicy.SelfStatus.MEMBER
                        else -> GroupInfoEditPolicy.SelfStatus.OTHER
                    }
                val refusal =
                    MemberBanPolicy.refusalReason(
                        selfStatus = selfStatus,
                        adminCanRestrictMembers =
                            (self.status as? TdApi.ChatMemberStatusAdministrator)
                                ?.rights?.canRestrictMembers == true,
                        isSupergroup = chat.type is TdApi.ChatTypeSupergroup,
                        targetIsCreator =
                            target.status is TdApi.ChatMemberStatusCreator,
                        targetIsSelf = userId == me.id,
                    )
                if (refusal != null) error(refusal)
                val status: TdApi.ChatMemberStatus =
                    if (banned) {
                        TdApi.ChatMemberStatusBanned(0)
                    } else {
                        TdApi.ChatMemberStatusLeft()
                    }
                sendQuery(
                    TdApi.SetChatMemberStatus(
                        chatId,
                        TdApi.MessageSenderUser(userId),
                        status,
                    ),
                )
                groupMembersCache.remove(chatId)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not change ban status")
                }
            }
        }
    }

    /**
     * C3: invite links Joe created for this group/channel. The
     * invite-users right is checked first so the refusal is plain
     * instead of a raw TDLib error.
     */
    fun loadInviteLinks(
        chatId: Long,
        onResult: (List<InviteLinkPolicy.InviteLinkInfo>, String?) -> Unit,
    ) {
        if (tdClient == null) {
            onResult(emptyList(), "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                inviteRefusal(chatId)?.let { error(it) }
                val me = sendQuery(TdApi.GetMe()) as TdApi.User
                val result =
                    sendQuery(
                        TdApi.GetChatInviteLinks(chatId, me.id, false, 0, "", 50),
                    ) as TdApi.ChatInviteLinks
                val links = result.inviteLinks.map { inviteLinkInfoOf(it) }
                withContext(Dispatchers.Main) { onResult(links, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(emptyList(), e.message) }
            }
        }
    }

    /** C3: create an unlimited, non-expiring invite link. */
    fun createInviteLink(
        chatId: Long,
        rawName: String,
        onResult: (InviteLinkPolicy.InviteLinkInfo?, String?) -> Unit,
    ) {
        val name = InviteLinkPolicy.cleanName(rawName)
        if (name == null) {
            onResult(
                null,
                "Link name must be at most " +
                    "${InviteLinkPolicy.MAX_NAME_LENGTH} characters",
            )
            return
        }
        if (tdClient == null) {
            onResult(null, "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                inviteRefusal(chatId)?.let { error(it) }
                val created =
                    sendQuery(
                        TdApi.CreateChatInviteLink(chatId, name, 0, 0, false),
                    ) as TdApi.ChatInviteLink
                withContext(Dispatchers.Main) {
                    onResult(inviteLinkInfoOf(created), null)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(null, e.message ?: "Could not create invite link")
                }
            }
        }
    }

    /** C3: revoke a link; revoking the primary replaces it. */
    fun revokeInviteLink(
        chatId: Long,
        link: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient == null) {
            onResult(false, "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                inviteRefusal(chatId)?.let { error(it) }
                sendQuery(TdApi.RevokeChatInviteLink(chatId, link))
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not revoke invite link")
                }
            }
        }
    }

    private fun inviteLinkInfoOf(link: TdApi.ChatInviteLink): InviteLinkPolicy.InviteLinkInfo =
        InviteLinkPolicy.InviteLinkInfo(
            link = link.inviteLink.orEmpty(),
            name = link.name.orEmpty(),
            isPrimary = link.isPrimary,
            memberCount = link.memberCount,
            memberLimit = link.memberLimit,
            expirationDate = link.expirationDate,
            createsJoinRequest = link.createsJoinRequest,
            pendingJoinRequestCount = link.pendingJoinRequestCount,
        )

    /** C3 gate: creator, invite-right admin, or allowed member. */
    private suspend fun inviteRefusal(chatId: Long): String? {
        val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
        val me = sendQuery(TdApi.GetMe()) as TdApi.User
        val self =
            sendQuery(
                TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id)),
            ) as TdApi.ChatMember
        val status =
            when (self.status) {
                is TdApi.ChatMemberStatusCreator ->
                    GroupInfoEditPolicy.SelfStatus.CREATOR
                is TdApi.ChatMemberStatusAdministrator ->
                    GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR
                is TdApi.ChatMemberStatusMember ->
                    GroupInfoEditPolicy.SelfStatus.MEMBER
                else -> GroupInfoEditPolicy.SelfStatus.OTHER
            }
        return InviteLinkPolicy.refusalReason(
            selfStatus = status,
            adminCanInviteUsers =
                (self.status as? TdApi.ChatMemberStatusAdministrator)
                    ?.rights?.canInviteUsers == true,
            memberCanInviteUsers = chat.permissions?.canInviteUsers == true,
            isGroupOrChannel =
                chat.type is TdApi.ChatTypeBasicGroup ||
                    chat.type is TdApi.ChatTypeSupergroup,
        )
    }

    /**
     * C4: pending join requests for this group/channel. The
     * invite-users administrator right is checked first so the
     * refusal is plain instead of a raw TDLib error.
     */
    fun loadJoinRequests(
        chatId: Long,
        onResult: (List<JoinRequestPolicy.RequestInfo>, String?) -> Unit,
    ) {
        if (tdClient == null) {
            onResult(emptyList(), "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                joinRequestRefusal(chatId)?.let { error(it) }
                val result =
                    sendQuery(
                        TdApi.GetChatJoinRequests(chatId, "", "", null, 100),
                    ) as TdApi.ChatJoinRequests
                val requests =
                    result.requests.map { request ->
                        val user =
                            userCache[request.userId]
                                ?: (sendQuery(TdApi.GetUser(request.userId)) as TdApi.User)
                                    .also { userCache[request.userId] = it }
                        JoinRequestPolicy.RequestInfo(
                            userId = request.userId,
                            name = "${user.firstName} ${user.lastName}".trim(),
                            username =
                                user.usernames?.activeUsernames
                                    ?.firstOrNull().orEmpty(),
                            bio = request.bio.orEmpty(),
                            date = request.date,
                        )
                    }
                withContext(Dispatchers.Main) { onResult(requests, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(emptyList(), e.message) }
            }
        }
    }

    /** C4: approve or decline one pending join request. */
    fun processJoinRequest(
        chatId: Long,
        userId: Long,
        approve: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient == null) {
            onResult(false, "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                joinRequestRefusal(chatId)?.let { error(it) }
                sendQuery(TdApi.ProcessChatJoinRequest(chatId, userId, approve))
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not handle join request")
                }
            }
        }
    }

    /** C4: approve or decline every pending join request at once. */
    fun processAllJoinRequests(
        chatId: Long,
        approve: Boolean,
        onResult: (Boolean, String?) -> Unit,
    ) {
        if (tdClient == null) {
            onResult(false, "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                joinRequestRefusal(chatId)?.let { error(it) }
                sendQuery(TdApi.ProcessChatJoinRequests(chatId, "", approve))
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not handle join requests")
                }
            }
        }
    }

    /** C4 gate: creator or invite-users administrator only. */
    private suspend fun joinRequestRefusal(chatId: Long): String? {
        val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
        val me = sendQuery(TdApi.GetMe()) as TdApi.User
        val self =
            sendQuery(
                TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id)),
            ) as TdApi.ChatMember
        val status =
            when (self.status) {
                is TdApi.ChatMemberStatusCreator ->
                    GroupInfoEditPolicy.SelfStatus.CREATOR
                is TdApi.ChatMemberStatusAdministrator ->
                    GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR
                is TdApi.ChatMemberStatusMember ->
                    GroupInfoEditPolicy.SelfStatus.MEMBER
                else -> GroupInfoEditPolicy.SelfStatus.OTHER
            }
        return JoinRequestPolicy.refusalReason(
            selfStatus = status,
            adminCanInviteUsers =
                (self.status as? TdApi.ChatMemberStatusAdministrator)
                    ?.rights?.canInviteUsers == true,
            isGroupOrChannel =
                chat.type is TdApi.ChatTypeBasicGroup ||
                    chat.type is TdApi.ChatTypeSupergroup,
        )
    }

    /**
     * C6: group/channel statistics as plain menu rows. The
     * administrator gate is checked first so the refusal is
     * plain instead of a raw TDLib error; Telegram itself
     * decides whether the chat is big enough to have statistics.
     */
    fun loadChatStatistics(
        chatId: Long,
        onResult: (List<String>, String?) -> Unit,
    ) {
        if (tdClient == null) {
            onResult(emptyList(), "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                statisticsRefusal(chatId)?.let { error(it) }
                val stats =
                    sendQuery(TdApi.GetChatStatistics(chatId, false))
                        as TdApi.ChatStatistics
                val lines =
                    when (stats) {
                        is TdApi.ChatStatisticsSupergroup ->
                            ChatStatisticsPolicy.supergroupLines(
                                supergroupStatsOf(stats),
                            )
                        is TdApi.ChatStatisticsChannel ->
                            ChatStatisticsPolicy.channelLines(
                                channelStatsOf(stats),
                            )
                        else -> error("No statistics for this chat")
                    }
                withContext(Dispatchers.Main) { onResult(lines, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(emptyList(), e.message)
                }
            }
        }
    }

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
    ) {
        if (tdClient == null) {
            onResult(emptyList(), emptyList(), "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val status =
                    sendQuery(TdApi.GetChatBoostStatus(chatId))
                        as TdApi.ChatBoostStatus
                val prepaid =
                    status.prepaidGiveaways.orEmpty().map {
                        GiveawayBoostPolicy.Prepaid(
                            id = it.id,
                            winnerCount = it.winnerCount,
                            monthCount =
                                (
                                    it.prize as?
                                        TdApi.GiveawayPrizePremium
                                )
                                    ?.monthCount ?: 0,
                            starCount =
                                (
                                    it.prize as?
                                        TdApi.GiveawayPrizeStars
                                )
                                    ?.starCount ?: 0,
                            boostCount = it.boostCount,
                        )
                    }
                val lines =
                    GiveawayBoostPolicy.boostStatusLines(
                        GiveawayBoostPolicy.BoostStatus(
                            level = status.level,
                            boostCount = status.boostCount,
                            currentLevelBoostCount =
                                status.currentLevelBoostCount,
                            nextLevelBoostCount =
                                status.nextLevelBoostCount,
                            giftCodeBoostCount =
                                status.giftCodeBoostCount,
                            appliedSlotCount =
                                status.appliedSlotIds?.size ?: 0,
                            premiumMemberCount =
                                status.premiumMemberCount,
                            premiumMemberPercentage =
                                status.premiumMemberPercentage,
                            boostUrl = status.boostUrl.orEmpty(),
                            prepaidGiveaways = prepaid,
                        ),
                    )
                withContext(Dispatchers.Main) {
                    onResult(lines, prepaid, null)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(emptyList(), emptyList(), e.message)
                }
            }
        }
    }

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
    ) {
        if (tdClient == null) {
            onResult(false, "TDLib is not initialized")
            return
        }
        if (prepaid.id == 0L) {
            onResult(false, "That giveaway cannot be launched")
            return
        }
        scope.launch {
            try {
                sendQuery(
                    TdApi.LaunchPrepaidGiveaway(
                        prepaid.id,
                        TdApi.GiveawayParameters(
                            chatId,
                            longArrayOf(),
                            winnersSelectionDate,
                            false,
                            true,
                            emptyArray(),
                            "",
                        ),
                        prepaid.winnerCount,
                        prepaid.starCount,
                    ),
                )
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message)
                }
            }
        }
    }

    /**
     * C11: Premium status, Stars balance with recent
     * transactions, and received gifts, as D-pad menu rows.
     * Display only — nothing here buys anything. Each section
     * loads on its own so one failing call (say, gifts on an
     * account that has none) never blanks the rest.
     */
    fun loadPremiumStars(onResult: (List<String>, String?) -> Unit) {
        if (tdClient == null) {
            onResult(emptyList(), "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val me = sendQuery(TdApi.GetMe()) as TdApi.User
                val lines = mutableListOf<String>()
                lines.addAll(premiumSection(me))
                lines.addAll(starsSection(me.id))
                lines.addAll(giftsSection(me.id))
                withContext(Dispatchers.Main) { onResult(lines, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(emptyList(), e.message)
                }
            }
        }
    }

    private suspend fun premiumSection(me: TdApi.User): List<String> {
        val state =
            runCatching {
                sendQuery(TdApi.GetPremiumState()) as TdApi.PremiumState
            }.getOrNull()
        val options =
            state?.paymentOptions.orEmpty().map { option ->
                PremiumStarsPolicy.PaymentOption(
                    monthCount = option.paymentOption?.monthCount ?: 0,
                    amount = option.paymentOption?.amount ?: 0,
                    currency = option.paymentOption?.currency.orEmpty(),
                    discountPercentage =
                        option.paymentOption?.discountPercentage ?: 0,
                    isCurrent = option.isCurrent,
                    isUpgrade = option.isUpgrade,
                )
            }
        return PremiumStarsPolicy.premiumLines(
            isPremium = me.isPremium,
            stateText = state?.state?.text.orEmpty(),
            options = options,
        )
    }

    private suspend fun starsSection(myUserId: Long): List<String> {
        val result =
            runCatching {
                sendQuery(
                    TdApi.GetStarTransactions(
                        TdApi.MessageSenderUser(myUserId),
                        "",
                        null,
                        "",
                        20,
                    ),
                ) as TdApi.StarTransactions
            }.getOrNull()
                ?: return listOf("⭐ Stars balance: could not load")
        val transactions =
            result.transactions.orEmpty().map { transaction ->
                PremiumStarsPolicy.Transaction(
                    starCount = transaction.starAmount?.starCount ?: 0,
                    nanostarCount =
                        transaction.starAmount?.nanostarCount ?: 0,
                    isRefund = transaction.isRefund,
                    date = transaction.date,
                    kind =
                        transaction.type?.javaClass?.simpleName
                            ?.removePrefix("StarTransactionType")
                            .orEmpty(),
                )
            }
        return PremiumStarsPolicy.starsLines(
            balanceStarCount = result.starAmount?.starCount ?: 0,
            balanceNanostarCount = result.starAmount?.nanostarCount ?: 0,
            transactions = transactions,
            hasMore = !result.nextOffset.isNullOrBlank(),
        )
    }

    private suspend fun giftsSection(myUserId: Long): List<String> {
        val result =
            runCatching {
                sendQuery(
                    TdApi.GetReceivedGifts(
                        "",
                        TdApi.MessageSenderUser(myUserId),
                        0,
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        "",
                        20,
                    ),
                ) as TdApi.ReceivedGifts
            }.getOrNull()
                ?: return listOf("🎁 Gifts received: could not load")
        val gifts =
            result.gifts.orEmpty().map { gift ->
                val regular = gift.gift as? TdApi.SentGiftRegular
                PremiumStarsPolicy.Gift(
                    senderName = giftSenderName(gift.senderId),
                    starCount = regular?.gift?.starCount ?: 0,
                    isUpgraded = gift.gift is TdApi.SentGiftUpgraded,
                    uniqueNumber = gift.uniqueGiftNumber,
                    isSaved = gift.isSaved,
                    isPinned = gift.isPinned,
                    date = gift.date,
                )
            }
        return PremiumStarsPolicy.giftsLines(result.totalCount, gifts)
    }

    private suspend fun giftSenderName(senderId: TdApi.MessageSender?): String =
        when (senderId) {
            is TdApi.MessageSenderUser ->
                runCatching { userNameOf(senderId.userId) }
                    .getOrDefault("")
            is TdApi.MessageSenderChat ->
                runCatching {
                    (sendQuery(TdApi.GetChat(senderId.chatId)) as TdApi.Chat)
                        .title.orEmpty()
                }.getOrDefault("")
            else -> ""
        }

    /** C6 gate: supergroup/channel administrator or creator only. */
    private suspend fun statisticsRefusal(chatId: Long): String? {
        val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
        val me = sendQuery(TdApi.GetMe()) as TdApi.User
        val self =
            sendQuery(
                TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id)),
            ) as TdApi.ChatMember
        val status =
            when (self.status) {
                is TdApi.ChatMemberStatusCreator ->
                    GroupInfoEditPolicy.SelfStatus.CREATOR
                is TdApi.ChatMemberStatusAdministrator ->
                    GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR
                is TdApi.ChatMemberStatusMember ->
                    GroupInfoEditPolicy.SelfStatus.MEMBER
                else -> GroupInfoEditPolicy.SelfStatus.OTHER
            }
        return ChatStatisticsPolicy.refusalReason(
            selfStatus = status,
            isSupergroup = chat.type is TdApi.ChatTypeSupergroup,
        )
    }

    private fun valueOf(value: TdApi.StatisticalValue?) =
        ChatStatisticsPolicy.Value(
            value = value?.value ?: 0.0,
            previousValue = value?.previousValue ?: 0.0,
            growthRatePercentage = value?.growthRatePercentage ?: 0.0,
        )

    private suspend fun userNameOf(userId: Long): String {
        val user =
            userCache[userId]
                ?: (sendQuery(TdApi.GetUser(userId)) as TdApi.User)
                    .also { userCache[userId] = it }
        return "${user.firstName} ${user.lastName}".trim()
            .ifBlank {
                user.usernames?.activeUsernames?.firstOrNull()
                    ?.let { "@$it" }.orEmpty()
            }
    }

    private suspend fun supergroupStatsOf(stats: TdApi.ChatStatisticsSupergroup): ChatStatisticsPolicy.SupergroupStats {
        return ChatStatisticsPolicy.SupergroupStats(
            periodStart = stats.period?.startDate ?: 0,
            periodEnd = stats.period?.endDate ?: 0,
            memberCount = valueOf(stats.memberCount),
            messageCount = valueOf(stats.messageCount),
            viewerCount = valueOf(stats.viewerCount),
            senderCount = valueOf(stats.senderCount),
            topSenders =
                stats.topSenders.orEmpty().map { sender ->
                    ChatStatisticsPolicy.TopInfo(
                        name = userNameOf(sender.userId),
                        count = sender.sentMessageCount,
                        detail = "avg ${sender.averageCharacterCount} chars",
                    )
                },
            topAdministrators =
                stats.topAdministrators.orEmpty().map { admin ->
                    ChatStatisticsPolicy.TopInfo(
                        name = userNameOf(admin.userId),
                        detail =
                            "${admin.deletedMessageCount} deleted, " +
                                "${admin.bannedUserCount} banned, " +
                                "${admin.restrictedUserCount} restricted",
                    )
                },
            topInviters =
                stats.topInviters.orEmpty().map { inviter ->
                    ChatStatisticsPolicy.TopInfo(
                        name = userNameOf(inviter.userId),
                        count = inviter.addedMemberCount,
                    )
                },
        )
    }

    private fun channelStatsOf(stats: TdApi.ChatStatisticsChannel): ChatStatisticsPolicy.ChannelStats {
        return ChatStatisticsPolicy.ChannelStats(
            periodStart = stats.period?.startDate ?: 0,
            periodEnd = stats.period?.endDate ?: 0,
            memberCount = valueOf(stats.memberCount),
            meanMessageViewCount = valueOf(stats.meanMessageViewCount),
            meanMessageShareCount = valueOf(stats.meanMessageShareCount),
            meanMessageReactionCount =
                valueOf(stats.meanMessageReactionCount),
            meanStoryViewCount = valueOf(stats.meanStoryViewCount),
            meanStoryShareCount = valueOf(stats.meanStoryShareCount),
            meanStoryReactionCount = valueOf(stats.meanStoryReactionCount),
            enabledNotificationsPercentage =
                stats.enabledNotificationsPercentage,
            recentInteractions =
                stats.recentInteractions.orEmpty().map { interaction ->
                    ChatStatisticsPolicy.interactionLine(
                        isStory =
                            interaction.objectType
                                is TdApi.ChatStatisticsObjectTypeStory,
                        viewCount = interaction.viewCount,
                        forwardCount = interaction.forwardCount,
                        reactionCount = interaction.reactionCount,
                    )
                },
        )
    }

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
    ) {
        if (tdClient == null) {
            onResult(null, "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
                val me = sendQuery(TdApi.GetMe()) as TdApi.User
                ReportChatPolicy.refusalReason(
                    isSecretChat = chat.type is TdApi.ChatTypeSecret,
                    isSelfChat =
                        (chat.type as? TdApi.ChatTypePrivate)?.userId == me.id,
                )?.let { error(it) }
                val result =
                    sendQuery(
                        TdApi.ReportChat(chatId, optionId, messageIds, text),
                    ) as TdApi.ReportChatResult
                val step =
                    when (result) {
                        is TdApi.ReportChatResultOk ->
                            ReportChatPolicy.Step.Done
                        is TdApi.ReportChatResultOptionRequired ->
                            ReportChatPolicy.Step.ChooseOption(
                                title = result.title.orEmpty(),
                                options =
                                    result.options.map { option ->
                                        ReportChatPolicy.OptionInfo(
                                            id = option.id,
                                            text = option.text.orEmpty(),
                                        )
                                    },
                            )
                        is TdApi.ReportChatResultTextRequired ->
                            ReportChatPolicy.Step.EnterText(
                                optionId = result.optionId,
                                isOptional = result.isOptional,
                            )
                        is TdApi.ReportChatResultMessagesRequired ->
                            ReportChatPolicy.Step.MessagesRequired
                        else -> error("Unexpected report step from Telegram")
                    }
                withContext(Dispatchers.Main) { onResult(step, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(null, e.message ?: "Could not report this chat")
                }
            }
        }
    }

    /**
     * C1 slice 1: current title/description of a group or channel
     * plus whether Joe holds the change-info right, so the editor
     * is only offered when a save can actually land.
     */
    fun loadGroupInfo(
        chatId: Long,
        onResult: (GroupInfoEditPolicy.Info?, String?) -> Unit,
    ) {
        if (tdClient == null) {
            onResult(null, "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val info = groupInfoState(chatId)
                withContext(Dispatchers.Main) { onResult(info, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(null, e.message ?: "Could not load group info")
                }
            }
        }
    }

    private suspend fun groupInfoState(chatId: Long): GroupInfoEditPolicy.Info {
        val chat = sendQuery(TdApi.GetChat(chatId)) as TdApi.Chat
        val description =
            when (val type = chat.type) {
                is TdApi.ChatTypeBasicGroup -> {
                    val full =
                        sendQuery(TdApi.GetBasicGroupFullInfo(type.basicGroupId))
                            as? TdApi.BasicGroupFullInfo
                    full?.description.orEmpty()
                }
                is TdApi.ChatTypeSupergroup -> {
                    val full =
                        sendQuery(TdApi.GetSupergroupFullInfo(type.supergroupId))
                            as? TdApi.SupergroupFullInfo
                    full?.description.orEmpty()
                }
                else -> error("Only groups and channels have editable info")
            }
        val me = sendQuery(TdApi.GetMe()) as TdApi.User
        val self =
            sendQuery(TdApi.GetChatMember(chatId, TdApi.MessageSenderUser(me.id)))
                as TdApi.ChatMember
        val status =
            when (self.status) {
                is TdApi.ChatMemberStatusCreator -> GroupInfoEditPolicy.SelfStatus.CREATOR
                is TdApi.ChatMemberStatusAdministrator ->
                    GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR
                is TdApi.ChatMemberStatusMember -> GroupInfoEditPolicy.SelfStatus.MEMBER
                else -> GroupInfoEditPolicy.SelfStatus.OTHER
            }
        val adminRights =
            (self.status as? TdApi.ChatMemberStatusAdministrator)?.rights
        val isChannel =
            (chat.type as? TdApi.ChatTypeSupergroup)?.isChannel == true
        return GroupInfoEditPolicy.Info(
            title = chat.title.orEmpty(),
            description = description,
            canEdit =
                GroupInfoEditPolicy.canEdit(
                    status = status,
                    adminCanChangeInfo = adminRights?.canChangeInfo == true,
                    memberCanChangeInfo = chat.permissions?.canChangeInfo == true,
                ),
            hasPhoto = chat.photo != null,
            canManagePermissions =
                GroupInfoEditPolicy.canManagePermissions(
                    status = status,
                    adminCanRestrictMembers = adminRights?.canRestrictMembers == true,
                    isChannel = isChannel,
                ),
            permissions = chat.permissions?.let { memberPermissionsOf(it) },
        )
    }

    // Flag order matches GroupInfoEditPolicy.PermissionKey order.
    private fun memberPermissionsOf(permissions: TdApi.ChatPermissions): GroupInfoEditPolicy.MemberPermissions =
        GroupInfoEditPolicy.MemberPermissions(
            listOf(
                permissions.canSendBasicMessages,
                permissions.canSendAudios,
                permissions.canSendDocuments,
                permissions.canSendPhotos,
                permissions.canSendVideos,
                permissions.canSendVideoNotes,
                permissions.canSendVoiceNotes,
                permissions.canSendPolls,
                permissions.canSendOtherMessages,
                permissions.canAddLinkPreviews,
                permissions.canReactToMessages,
                permissions.canEditTag,
                permissions.canChangeInfo,
                permissions.canInviteUsers,
                permissions.canPinMessages,
                permissions.canCreateTopics,
            ),
        )

    private fun tdPermissionsOf(permissions: GroupInfoEditPolicy.MemberPermissions): TdApi.ChatPermissions {
        fun allowed(key: GroupInfoEditPolicy.PermissionKey) = permissions.isAllowed(key)
        return TdApi.ChatPermissions().apply {
            canSendBasicMessages = allowed(GroupInfoEditPolicy.PermissionKey.SEND_MESSAGES)
            canSendAudios = allowed(GroupInfoEditPolicy.PermissionKey.SEND_AUDIOS)
            canSendDocuments = allowed(GroupInfoEditPolicy.PermissionKey.SEND_DOCUMENTS)
            canSendPhotos = allowed(GroupInfoEditPolicy.PermissionKey.SEND_PHOTOS)
            canSendVideos = allowed(GroupInfoEditPolicy.PermissionKey.SEND_VIDEOS)
            canSendVideoNotes = allowed(GroupInfoEditPolicy.PermissionKey.SEND_VIDEO_NOTES)
            canSendVoiceNotes = allowed(GroupInfoEditPolicy.PermissionKey.SEND_VOICE_NOTES)
            canSendPolls = allowed(GroupInfoEditPolicy.PermissionKey.SEND_POLLS)
            canSendOtherMessages = allowed(GroupInfoEditPolicy.PermissionKey.SEND_OTHER)
            canAddLinkPreviews = allowed(GroupInfoEditPolicy.PermissionKey.ADD_LINK_PREVIEWS)
            canReactToMessages = allowed(GroupInfoEditPolicy.PermissionKey.REACT)
            canEditTag = allowed(GroupInfoEditPolicy.PermissionKey.EDIT_TAG)
            canChangeInfo = allowed(GroupInfoEditPolicy.PermissionKey.CHANGE_INFO)
            canInviteUsers = allowed(GroupInfoEditPolicy.PermissionKey.INVITE_USERS)
            canPinMessages = allowed(GroupInfoEditPolicy.PermissionKey.PIN_MESSAGES)
            canCreateTopics = allowed(GroupInfoEditPolicy.PermissionKey.CREATE_TOPICS)
        }
    }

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
    ) {
        if (tdClient == null) {
            onResult(false, "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val info = groupInfoState(chatId)
                if (!info.canManagePermissions) {
                    error("You need the Restrict members permission to change these")
                }
                val current = info.permissions ?: error("Member permissions are unavailable")
                sendQuery(
                    TdApi.SetChatPermissions(
                        chatId,
                        tdPermissionsOf(current.withPermission(key, allowed)),
                    ),
                )
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not change member permissions")
                }
            }
        }
    }

    fun updateGroupTitle(
        chatId: Long,
        rawTitle: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val title = GroupInfoEditPolicy.cleanTitle(rawTitle)
        if (title == null) {
            onResult(false, "Title must be 1-${GroupInfoEditPolicy.MAX_TITLE_LENGTH} characters")
            return
        }
        scope.launch {
            try {
                if (!groupInfoState(chatId).canEdit) {
                    error("You need the Change info permission to edit this chat")
                }
                sendQuery(TdApi.SetChatTitle(chatId, title))
                applyChatTitle(chatId, title)
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not change the title")
                }
            }
        }
    }

    fun updateGroupDescription(
        chatId: Long,
        rawDescription: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val description = GroupInfoEditPolicy.cleanDescription(rawDescription)
        if (description == null) {
            onResult(
                false,
                "Description must be at most " +
                    "${GroupInfoEditPolicy.MAX_DESCRIPTION_LENGTH} characters",
            )
            return
        }
        scope.launch {
            try {
                if (!groupInfoState(chatId).canEdit) {
                    error("You need the Change info permission to edit this chat")
                }
                sendQuery(TdApi.SetChatDescription(chatId, description))
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not change the description")
                }
            }
        }
    }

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
    ) {
        val file = java.io.File(filePath)
        if (!file.isFile || file.length() == 0L) {
            onResult(false, "That photo file could not be read")
            return
        }
        scope.launch {
            try {
                if (!groupInfoState(chatId).canEdit) {
                    error("You need the Change info permission to edit this chat")
                }
                sendQuery(
                    TdApi.SetChatPhoto(
                        chatId,
                        TdApi.InputChatPhotoStatic(TdApi.InputFileLocal(filePath)),
                    ),
                )
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not change the photo")
                }
            }
        }
    }

    /** C1 slice 2: remove the group/channel photo (null photo deletes it). */
    fun removeGroupPhoto(
        chatId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        scope.launch {
            try {
                if (!groupInfoState(chatId).canEdit) {
                    error("You need the Change info permission to edit this chat")
                }
                sendQuery(TdApi.SetChatPhoto(chatId, null))
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not remove the photo")
                }
            }
        }
    }

    private fun applyChatTitle(
        chatId: Long,
        title: String,
    ) {
        synchronized(pendingChats) {
            pendingChats[chatId]?.let { pendingChats[chatId] = it.copy(title = title) }
        }
        synchronized(chatMap) {
            chatMap[chatId]?.let { chatMap[chatId] = it.copy(title = title) }
        }
        _chats.value = synchronized(chatMap) { chatMap.values.toList() }
    }

    fun openSavedMessages(onResult: (ChatModel?, String?) -> Unit) {
        if (tdClient == null) {
            onResult(null, "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val me = sendQuery(TdApi.GetMe()) as TdApi.User
                val chat = sendQuery(TdApi.CreatePrivateChat(me.id, false)) as TdApi.Chat
                val model = cacheCreatedChat(chat).copy(title = "Saved Messages")
                withContext(Dispatchers.Main) { onResult(model, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onResult(null, e.message ?: "Could not open Saved Messages") }
            }
        }
    }

    fun openSupportChat(
        timeoutMs: Long = 10_000L,
        onResult: (ChatModel?, String?) -> Unit,
    ) {
        if (tdClient == null) {
            onResult(null, "TDLib is not initialized")
            return
        }
        if (authState.value !is AuthState.Ready) {
            onResult(null, "Please log in first to contact Telegram Support.")
            return
        }
        scope.launch {
            try {
                val supportUserObj =
                    withTimeoutOrNull(timeoutMs) {
                        sendQuery(TdApi.GetSupportUser())
                    }
                val supportUser = supportUserObj as? TdApi.User
                if (supportUser == null) {
                    val error =
                        if (supportUserObj == null) {
                            "Support request timed out. Please check your connection."
                        } else {
                            "Could not resolve Telegram Support user."
                        }
                    withContext(Dispatchers.Main) { onResult(null, error) }
                    return@launch
                }

                val chatObj =
                    withTimeoutOrNull(timeoutMs) {
                        sendQuery(TdApi.CreatePrivateChat(supportUser.id, false))
                    }
                val chat = chatObj as? TdApi.Chat
                if (chat == null) {
                    val error =
                        if (chatObj == null) {
                            "Support chat request timed out. Please check your connection."
                        } else {
                            "Could not open Telegram Support chat."
                        }
                    withContext(Dispatchers.Main) { onResult(null, error) }
                    return@launch
                }

                val cached = cacheCreatedChat(chat)
                val fallbackTitle =
                    "${supportUser.firstName} ${supportUser.lastName}".trim().ifBlank { "Telegram Support" }
                val model =
                    if (chat.title.isBlank()) {
                        cached.copy(title = fallbackTitle)
                    } else {
                        cached
                    }
                withContext(Dispatchers.Main) { onResult(model, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(null, e.message ?: "Could not open Telegram Support")
                }
            }
        }
    }

    fun resolveAndCreateChat(
        query: String,
        onResult: (ChatModel?, String?) -> Unit,
    ) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            onResult(null, "Please enter a @username or phone number")
            return
        }

        val cleanUsername = trimmed.removePrefix("@").removePrefix("https://t.me/").trim()
        val matchedExisting =
            _chats.value.find {
                it.title.equals(trimmed, ignoreCase = true) ||
                    it.title.equals(cleanUsername, ignoreCase = true)
            }
        if (matchedExisting != null && tdClient == null) {
            onResult(matchedExisting, null)
            return
        }

        val client = tdClient
        if (client == null) {
            onResult(null, "TDLib is not initialized")
            return
        }

        scope.launch {
            try {
                val isPhone = trimmed.startsWith("+") || trimmed.all { it.isDigit() || it == ' ' || it == '-' }
                // A timed-out SearchPublicChat sets this: withTimeoutOrNull
                // returns null only on timeout (sendQuery throws on a
                // TDLib error), so the failure message below can tell a
                // slow connection apart from "not found".
                var resolveTimedOut = false
                val chatObj: TdApi.Chat? =
                    if (isPhone) {
                        val contact =
                            TdApi.ImportedContact().apply {
                                phoneNumber = trimmed
                                firstName = trimmed
                            }
                        val imported =
                            withTimeoutOrNull(5000L) {
                                sendQuery(TdApi.ImportContacts(arrayOf(contact)))
                            } as? TdApi.ImportedContacts
                        val userId = imported?.userIds?.firstOrNull() ?: 0L
                        if (userId != 0L) {
                            withTimeoutOrNull(5000L) {
                                sendQuery(TdApi.CreatePrivateChat(userId, false))
                            } as? TdApi.Chat
                        } else {
                            null
                        }
                    } else {
                        // t.me deep links (Joe, Dec 2): one 5 s attempt
                        // failed silently on slow connections, so the
                        // link looked dead. Two 10 s attempts before
                        // giving up.
                        var found: TdApi.Chat? = null
                        repeat(2) {
                            if (found != null) return@repeat
                            val attempt =
                                withTimeoutOrNull(10000L) {
                                    sendQuery(TdApi.SearchPublicChat(cleanUsername))
                                }
                            if (attempt == null) {
                                resolveTimedOut = true
                            } else {
                                found = attempt as? TdApi.Chat
                            }
                        }
                        found
                    }

                if (chatObj != null) {
                    // cacheCreatedChat returns the model addOrUpdateChat
                    // built, with the chat's real type (channel / group /
                    // DM). The old hand-built model hardcoded DIRECT, so a
                    // resolved channel opened as a DM: wrong subtitle, no
                    // channel handling, presence lookup for a user that
                    // does not exist.
                    val createdModel = cacheCreatedChat(chatObj)
                    withContext(Dispatchers.Main) { onResult(createdModel, null) }
                } else {
                    withContext(Dispatchers.Main) {
                        val error =
                            if (matchedExisting != null) {
                                null
                            } else if (resolveTimedOut) {
                                "Could not reach Telegram to open $trimmed — check your connection and try again"
                            } else {
                                "User or chat not found: $trimmed"
                            }
                        onResult(matchedExisting, error)
                    }
                }
            } catch (e: Exception) {
                try {
                    withContext(Dispatchers.Main) {
                        onResult(matchedExisting, e.message ?: "Failed to resolve chat")
                    }
                } catch (ex: Throwable) {
                    onResult(matchedExisting, e.message ?: "Failed to resolve chat")
                }
            }
        }
    }

    fun createGroupOrChannel(
        title: String,
        isChannel: Boolean,
        onResult: (ChatModel?, String?) -> Unit,
    ) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) {
            onResult(null, "Please enter a title for the ${if (isChannel) "channel" else "group"}")
            return
        }

        val letters =
            trimmed.split(" ")
                .filter { it.isNotBlank() }
                .take(2)
                .map { it.first().uppercaseChar() }
                .joinToString("")
                .ifEmpty { if (isChannel) "CH" else "GR" }

        val client = tdClient
        if (client == null) {
            onResult(null, "TDLib is not initialized")
            return
        }

        scope.launch {
            try {
                val req =
                    TdApi.CreateNewSupergroupChat().apply {
                        this.title = trimmed
                        this.isChannel = isChannel
                        this.description = ""
                    }
                val chatObj = withTimeoutOrNull(5000L) { sendQuery(req) } as? TdApi.Chat
                if (chatObj != null) {
                    addOrUpdateChat(chatObj)
                    val model =
                        ChatModel(
                            id = chatObj.id,
                            title = chatObj.title.ifBlank { trimmed },
                            lastMessage = if (isChannel) "Channel created" else "Group created",
                            time = formatTime(System.currentTimeMillis()),
                            unreadCount = 0,
                            chatType = if (isChannel) ChatType.CHANNEL else ChatType.GROUP,
                            avatarLetters = letters,
                        )
                    withContext(Dispatchers.Main) { onResult(model, null) }
                } else {
                    withContext(Dispatchers.Main) { onResult(null, "Failed to create ${if (isChannel) "channel" else "group"}") }
                }
            } catch (e: Exception) {
                try {
                    withContext(Dispatchers.Main) { onResult(null, e.message) }
                } catch (ex: Throwable) {
                    onResult(null, e.message)
                }
            }
        }
    }

    fun sendVoiceNote(
        chatId: Long,
        filePath: String,
        durationSeconds: Int,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
    ) {
        // Live TDLib Send Voice Note
        try {
            val inputVoice =
                TdApi.InputVoiceNote().apply {
                    this.voiceNote = TdApi.InputFileLocal(filePath)
                    this.duration = durationSeconds
                    this.waveform = byteArrayOf()
                }
            val voiceContent =
                TdApi.InputMessageVoiceNote().apply {
                    this.voiceNote = inputVoice
                }
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = voiceContent
                    this.options = createSendOptions(disableNotification, schedulingState)
                }
            sendChatAction(chatId, TdApi.ChatActionUploadingVoiceNote(0))
            dispatchMessage(sendReq)
        } catch (e: Exception) {
            Log.e(tag, "Failed to send voice note via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

    fun sendVideoNote(
        chatId: Long,
        filePath: String,
        durationSeconds: Int,
        length: Int,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
    ) {
        // Live TDLib Send Video Note (parity queue A3, step 1; shapes
        // verified by javap against tdlib-android core 0.1.3).
        try {
            val inputVideo =
                TdApi.InputVideoNote().apply {
                    this.videoNote = TdApi.InputFileLocal(filePath)
                    this.thumbnail = null
                    this.duration = durationSeconds
                    this.length = length
                }
            val videoContent =
                TdApi.InputMessageVideoNote().apply {
                    this.videoNote = inputVideo
                }
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = videoContent
                    this.options = createSendOptions(disableNotification, schedulingState)
                }
            sendChatAction(chatId, TdApi.ChatActionUploadingVideoNote(0))
            dispatchMessage(sendReq)
        } catch (e: Exception) {
            Log.e(tag, "Failed to send video note via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

    fun recognizeSpeech(
        chatId: Long,
        messageId: Long,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                val res = sendQuery(TdApi.RecognizeSpeech(chatId, messageId))
                if (res is TdApi.Ok) {
                    withContext(Dispatchers.Main) {
                        onResult?.invoke(true, null)
                    }
                } else if (res is TdApi.Error) {
                    val errMsg = res.message.ifBlank { "Speech recognition failed" }
                    withContext(Dispatchers.Main) {
                        onResult?.invoke(false, errMsg)
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        onResult?.invoke(false, "Speech recognition failed")
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult?.invoke(false, e.message ?: "Speech recognition error")
                }
            }
        }
    }

    fun sendLocation(
        chatId: Long,
        latitude: Double,
        longitude: Double,
        accuracy: Float,
        disableNotification: Boolean = false,
        schedulingState: TdApi.MessageSchedulingState? = null,
    ) {
        // Live TDLib Send Location
        try {
            val locContent =
                TdApi.InputMessageLocation().apply {
                    this.location = TdApi.Location(latitude, longitude, accuracy.toDouble())
                }
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = locContent
                    this.options = createSendOptions(disableNotification, schedulingState)
                }
            dispatchMessage(sendReq)
        } catch (e: Exception) {
            Log.e(tag, "Failed to send location via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send message")
        }
    }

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
    ) {
        val error = VenuePolicy.sendError(title, latitude, longitude)
        if (error != null) {
            reportOperationError(error)
            return
        }
        try {
            val venue =
                TdApi.Venue(
                    TdApi.Location(latitude, longitude, accuracy.toDouble()),
                    VenuePolicy.cleanTitle(title),
                    VenuePolicy.cleanAddress(address),
                    "",
                    "",
                    "",
                )
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = TdApi.InputMessageVenue(venue)
                    this.options = createSendOptions(false, null)
                }
            dispatchMessage(sendReq)
        } catch (e: Exception) {
            Log.e(tag, "Failed to send venue via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not send venue")
        }
    }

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
    ) {
        try {
            val content =
                TdApi.InputMessageLiveLocation(
                    TdApi.LiveLocation(
                        TdApi.Location(latitude, longitude, accuracy.toDouble()),
                        livePeriodSeconds,
                        0,
                        0,
                    ),
                )
            val sendReq =
                TdApi.SendMessage().apply {
                    this.chatId = chatId
                    this.inputMessageContent = content
                    this.options = createSendOptions(false, null)
                }
            dispatchMessage(sendReq)
        } catch (e: Exception) {
            Log.e(tag, "Failed to send live location via TDLib: ${e.message}")
            reportOperationError(e.message ?: "Could not share live location")
        }
    }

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
    ) {
        if (remainingSeconds <= 0) return
        editLiveLocation(
            chatId,
            messageId,
            TdApi.LiveLocation(
                TdApi.Location(latitude, longitude, accuracy.toDouble()),
                remainingSeconds,
                0,
                0,
            ),
        )
    }

    /** End a running live share now (null location stops it in TDLib). */
    fun stopLiveLocation(
        chatId: Long,
        messageId: Long,
    ) {
        editLiveLocation(chatId, messageId, null)
    }

    private fun editLiveLocation(
        chatId: Long,
        messageId: Long,
        location: TdApi.LiveLocation?,
    ) {
        val client = tdClient
        if (client == null) {
            reportOperationError("Cannot update live location: TDLib is not initialized")
            return
        }
        try {
            client.send(TdApi.EditMessageLiveLocation(chatId, messageId, null, location)) { result ->
                if (result is TdApi.Error) {
                    Log.e(tag, "Live location edit failed: ${result.message}")
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to edit live location via TDLib: ${e.message}")
        }
    }

    fun updateMessageStatus(
        chatId: Long,
        messageId: Long,
        newStatus: MessageStatus,
    ) {
        val currentMap = _messages.value.toMutableMap()
        val chatMsgs = (currentMap[chatId] ?: emptyList()).toMutableList()
        val index = chatMsgs.indexOfFirst { it.id == messageId }
        if (index >= 0) {
            val oldMsg = chatMsgs[index]
            chatMsgs[index] = oldMsg.copy(status = newStatus)
            currentMap[chatId] = chatMsgs
            _messages.value = currentMap
        }
    }

    fun resendMessage(
        chatId: Long,
        messageId: Long,
    ) {
        val client = tdClient
        if (client == null) {
            reportOperationError("Cannot retry message: TDLib is not initialized")
            return
        }
        client.send(
            TdApi.ResendMessages().apply {
                this.chatId = chatId
                messageIds = longArrayOf(messageId)
            },
        ) { result ->
            if (result is TdApi.Error) reportOperationError(result.message)
        }
    }

    // Heap slice 5: dedupe set for reply-preview fetches, LRU-bounded;
    // an evicted entry only risks one repeat GetMessage if that old
    // reply row re-renders with a blank preview.
    private val requestedReplyPreviews =
        BoundedCache<Pair<Long, Long>, Boolean>(REPLY_PREVIEW_CACHE_LIMIT)

    private fun resolveReplyPreviewAsync(
        chatId: Long,
        replyToId: Long,
    ) {
        if (replyToId == 0L || !requestedReplyPreviews.add(chatId to replyToId, true)) return
        tdClient?.send(TdApi.GetMessage(chatId, replyToId)) { result ->
            val msg = result as? TdApi.Message ?: return@send
            val sender = getSenderDisplayName(msg)
            val snippet = extractMessageTextForMessage(msg).replace('\n', ' ').trim().take(40)
            val preview = if (snippet.isNotBlank()) "$sender: $snippet" else sender
            if (preview.isNotBlank()) {
                _messages.update { current ->
                    val existing = current[chatId] ?: return@update current
                    if (existing.none { it.replyToMessageId == replyToId && it.replyToPreview.isBlank() }) {
                        current
                    } else {
                        current + (
                            chatId to
                                existing.map { m ->
                                    if (m.replyToMessageId == replyToId && m.replyToPreview.isBlank()) {
                                        m.copy(replyToPreview = preview)
                                    } else {
                                        m
                                    }
                                }
                        )
                    }
                }
            }
        }
    }

    private fun appendMessage(
        chatId: Long,
        message: MessageModel,
    ) {
        var needAsyncReplyLookup = false
        _messages.update { current ->
            val messages = current[chatId].orEmpty()
            val index = messages.indexOfFirst { it.id == message.id }
            val updated = messages.toMutableList()
            val replyTarget =
                if (message.replyToMessageId != 0L && message.replyToPreview.isBlank()) {
                    messages.find { it.id == message.replyToMessageId }
                } else {
                    null
                }
            val resolvedPreview =
                if (replyTarget != null) {
                    val snippet = replyTarget.text.ifBlank { replyTarget.mediaCaption }.replace('\n', ' ').trim().take(40)
                    "${replyTarget.senderName}: $snippet"
                } else {
                    if (message.replyToMessageId != 0L && message.replyToPreview.isBlank()) {
                        needAsyncReplyLookup = true
                    }
                    message.replyToPreview
                }
            val resolved =
                message.copy(
                    mediaFilePath = downloadedFilePaths[message.mediaFileId] ?: message.mediaFilePath,
                    replyToPreview = resolvedPreview,
                )
            if (index < 0) updated.add(resolved) else updated[index] = resolved
            current + (chatId to updated)
        }
        if (needAsyncReplyLookup) {
            resolveReplyPreviewAsync(chatId, message.replyToMessageId)
        }

        synchronized(chatMap) {
            val existing = chatMap[chatId]
            if (existing != null && message.id >= existing.lastMessageId) {
                val nowSec = System.currentTimeMillis() / 1000L
                chatMap[chatId] =
                    existing.copy(
                        lastMessage = message.text,
                        time = message.time,
                        lastMessageId = message.id,
                        lastMessageDate = maxOf(existing.lastMessageDate, nowSec),
                    )
                val sortedList = sortChatList(chatMap.values.toList())
                chatMap.clear()
                sortedList.forEach { chatMap[it.id] = it }
            }
        }
        _chats.value = synchronized(chatMap) { chatMap.values.toList() }
    }

    fun loadChats(limit: Int = 30) {
        val client = tdClient ?: return
        chatsLoadInFlight = true
        lastChatsRequestedLimit = limit
        client.send(TdApi.GetChats(TdApi.ChatListMain(), limit), this)
    }

    /**
     * Stories fetch (parity A2 step 2): ask TDLib to load the main
     * story list; results arrive as UpdateChatActiveStories updates
     * (one per poster), folded into [storyPosters]. Sent via
     * sendQuery, NOT the shared onResult handler: an Ok/Error there
     * would clear the auth timeout safeguard / set a login error
     * (the exclusive-when trap behind CI 730). A failure just leaves
     * the list empty until the next login or manual reload.
     */
    fun loadActiveStories() {
        scope.launch {
            runCatching { sendQuery(TdApi.LoadActiveStories(TdApi.StoryListMain())) }
        }
    }

    /**
     * Stories detail fetch (parity A2 steps 3–4): OpenStory registers
     * the view, GetStory returns the full story (kind + caption —
     * neither is on StoryInfo), CloseStory ends the view. All via
     * sendQuery, never the shared onResult handler (CI-730 trap).
     * Step 4: a photo/video story's file (largest photo size via
     * [StorySummary.pickPhotoFileId]; the video file, alternative
     * as fallback) is downloaded through the existing suspending
     * path before CloseStory, so the viewer opens on a local path —
     * it cannot wait on message updates, a story has no message.
     * A failed download still returns the text detail. Callback on
     * the manager scope; callers hop to Main for UI.
     */
    fun fetchStoryDetail(
        chatId: Long,
        storyId: Int,
        callback: (StorySummary.StoryDetail?, String?) -> Unit,
    ) {
        scope.launch {
            try {
                runCatching { sendQuery(TdApi.OpenStory(chatId, storyId)) }
                val story = sendQuery(TdApi.GetStory(chatId, storyId, false)) as TdApi.Story
                val (kind, fileId, durationSeconds) = storyMedia(story.content)
                val localPath = if (fileId > 0) downloadFileSuspending(fileId) else null
                runCatching { sendQuery(TdApi.CloseStory(chatId, storyId)) }
                callback(
                    StorySummary.StoryDetail(
                        kind = kind,
                        caption = story.caption?.text?.ifBlank { null },
                        dateSeconds = story.date,
                        fileId = fileId,
                        localPath = localPath,
                        durationSeconds = durationSeconds,
                    ),
                    null,
                )
            } catch (e: Exception) {
                runCatching { sendQuery(TdApi.CloseStory(chatId, storyId)) }
                callback(null, e.message ?: "Could not load story")
            }
        }
    }

    /**
     * Kind + downloadable file for one story's content (A2 steps
     * 3–4, extracted for detekt complexity): largest photo size,
     * else the video file with the alternative as fallback.
     * fileId 0 = nothing to download (live / unsupported).
     */
    private fun storyMedia(content: TdApi.StoryContent?): Triple<StorySummary.StoryKind, Int, Int> =
        when (content) {
            is TdApi.StoryContentPhoto ->
                Triple(
                    StorySummary.StoryKind.PHOTO,
                    StorySummary.pickPhotoFileId(
                        (content.photo?.sizes ?: emptyArray()).filterNotNull().map { size ->
                            StorySummary.PhotoSizeInput(size.photo?.id ?: 0, size.width, size.height)
                        },
                    ),
                    0,
                )
            is TdApi.StoryContentVideo -> {
                val video = content.video ?: content.alternativeVideo
                Triple(
                    StorySummary.StoryKind.VIDEO,
                    video?.video?.id ?: 0,
                    (video?.duration ?: 0.0).toInt(),
                )
            }
            is TdApi.StoryContentLive -> Triple(StorySummary.StoryKind.LIVE, 0, 0)
            else -> Triple(StorySummary.StoryKind.UNSUPPORTED, 0, 0)
        }

    /**
     * Post a photo/video story as the current user (parity A2
     * step 6). TDLib wants the Saved Messages chat id when posting
     * on behalf of the current user (postStory docs), so resolve it
     * the same way [openSavedMessages] does. CanPostStory runs
     * first so a Premium/limit block reads as a plain sentence
     * instead of a raw TDLib error after an upload. All via
     * sendQuery, never the shared onResult handler (CI-730 trap).
     * Callback on Main. The story lives [StorySummary
     * .STORY_TTL_SECONDS] (24 h) and is not saved to the profile
     * page; caption may be empty.
     */
    fun postStory(
        filePath: String,
        kind: StorySummary.StoryKind,
        caption: String,
        privacy: StorySummary.PostPrivacy,
        callback: (Boolean, String?) -> Unit,
    ) {
        if (tdClient == null) {
            callback(false, "TDLib is not initialized")
            return
        }
        scope.launch {
            try {
                val me = sendQuery(TdApi.GetMe()) as TdApi.User
                val saved = sendQuery(TdApi.CreatePrivateChat(me.id, false)) as TdApi.Chat
                val canPost = sendQuery(TdApi.CanPostStory(saved.id))
                if (canPost !is TdApi.CanPostStoryResultOk) {
                    withContext(Dispatchers.Main) { callback(false, canPostStoryBlockedReason(canPost)) }
                    return@launch
                }
                val content: TdApi.InputStoryContent =
                    if (kind == StorySummary.StoryKind.VIDEO) {
                        TdApi.InputStoryContentVideo().apply {
                            video = TdApi.InputFileLocal(filePath)
                            addedStickerFileIds = intArrayOf()
                        }
                    } else {
                        TdApi.InputStoryContentPhoto().apply {
                            photo = TdApi.InputFileLocal(filePath)
                            addedStickerFileIds = intArrayOf()
                        }
                    }
                sendQuery(
                    TdApi.PostStory().apply {
                        chatId = saved.id
                        this.content = content
                        this.caption = TdApi.FormattedText(caption, emptyArray())
                        privacySettings =
                            when (privacy) {
                                StorySummary.PostPrivacy.EVERYONE ->
                                    TdApi.StoryPrivacySettingsEveryone(longArrayOf())
                                StorySummary.PostPrivacy.CONTACTS ->
                                    TdApi.StoryPrivacySettingsContacts(longArrayOf())
                                StorySummary.PostPrivacy.CLOSE_FRIENDS ->
                                    TdApi.StoryPrivacySettingsCloseFriends()
                            }
                        albumIds = intArrayOf()
                        activePeriod = StorySummary.STORY_TTL_SECONDS
                    },
                )
                loadActiveStories()
                withContext(Dispatchers.Main) { callback(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { callback(false, e.message ?: "Could not post story") }
            }
        }
    }

    /** Plain-language CanPostStory block (A2 step 6). */
    private fun canPostStoryBlockedReason(result: TdApi.Object): String =
        when (result) {
            is TdApi.CanPostStoryResultPremiumNeeded -> "Posting stories needs Telegram Premium"
            is TdApi.CanPostStoryResultActiveStoryLimitExceeded -> "Too many active stories right now"
            is TdApi.CanPostStoryResultWeeklyLimitExceeded -> "Weekly story limit reached"
            is TdApi.CanPostStoryResultMonthlyLimitExceeded -> "Monthly story limit reached"
            is TdApi.CanPostStoryResultLiveStoryIsActive -> "A live story is already active"
            is TdApi.CanPostStoryResultBoostNeeded -> "This chat needs more boosts to post stories"
            else -> "Stories can't be posted right now"
        }

    private fun applyChatActiveStories(active: TdApi.ChatActiveStories) {
        val input =
            StorySummary.PosterInput(
                chatId = active.chatId,
                order = active.order,
                maxReadStoryId = active.maxReadStoryId,
                stories =
                    (active.stories ?: emptyArray()).filterNotNull().map { info ->
                        StorySummary.StoryInput(
                            storyId = info.storyId,
                            dateSeconds = info.date,
                            isForCloseFriends = info.isForCloseFriends,
                            isLive = info.isLive,
                        )
                    },
                isArchivedList = active.list is TdApi.StoryListArchive,
            )
        synchronized(this) {
            storyPosterInputs = StorySummary.applyUpdate(storyPosterInputs, input)
            _storyPosters.value =
                StorySummary.summarize(
                    storyPosterInputs.values.toList(),
                    (System.currentTimeMillis() / 1000).toInt(),
                )
        }
    }

    /**
     * Chat-list pagination state (Joe-reported Dec 9 2026: scrolling
     * the Personal folder list showed "No chats found" and the deep
     * chats never loaded). GetChats only returns the chats TDLib has
     * loaded so far; the tail loads from its database in the
     * background. So a short page is "not loaded yet", not "end of
     * list" — the Chats handler chains a follow-up load while the
     * response is short of the known total. The in-flight flag stops
     * rapid scroll events from firing duplicate GetChats calls with
     * the same limit (each one used to re-fetch the whole loaded
     * prefix). [knownChatListTotal] is TDLib's own total for the list.
     */
    @androidx.annotation.VisibleForTesting
    internal var knownChatListTotal: Int = -1

    private var chatsLoadInFlight = false
    private var lastChatsRequestedLimit = 0
    private var chatsLoadNoGrowthChains = 0

    fun loadMoreChats(step: Int = 20) {
        if (chatsLoadInFlight) return
        val currentCount = synchronized(chatMap) { chatMap.size }
        val client = tdClient ?: return
        chatsLoadInFlight = true
        val limit = currentCount + step
        lastChatsRequestedLimit = limit
        client.send(TdApi.GetChats(TdApi.ChatListMain(), limit), this)
    }

    fun loadChatFolders() {
        val client = tdClient ?: return
        _chatFolders.value.forEach { folder ->
            if (folder.id > 0) {
                client.send(TdApi.GetChatFolder(folder.id)) { obj ->
                    if (obj is TdApi.ChatFolder) {
                        handleChatFolderReceived(obj, folder.id)
                    }
                }
                loadFolderChats(folder.id)
            }
        }
    }

    private fun handleUpdateChatFolders(
        chatFolderInfos: Array<TdApi.ChatFolderInfo>?,
        mainChatListPos: Int = mainChatListPosition,
    ) {
        if (chatFolderInfos == null) return
        mainChatListPosition = mainChatListPos
        val existingById = _chatFolders.value.associateBy { it.id }
        val updatedFolders = mutableListOf<ChatFolderModel>()
        val client = tdClient
        chatFolderInfos.forEach { info ->
            val folderName = info.name?.text?.text?.trim().orEmpty()
            if (folderName.isNotBlank()) {
                val existing = existingById[info.id]
                val merged =
                    existing?.copy(
                        title = folderName,
                        colorId = info.colorId,
                        iconName = info.icon?.name.orEmpty().ifBlank { existing.iconName },
                        isShareable = info.isShareable,
                    ) ?: ChatFolderModel(
                        id = info.id,
                        title = folderName,
                        colorId = info.colorId,
                        iconName = info.icon?.name.orEmpty(),
                        isShareable = info.isShareable,
                    )
                updatedFolders.add(merged)
            }
        }
        val activeIds = updatedFolders.map { it.id }.toSet()
        _chatFolders.value = updatedFolders
        _folderChatIds.update { current -> current.filterKeys { it in activeIds } }
        _folderUnreadCounts.update { current -> current.filterKeys { it in activeIds } }
        updatedFolders.forEach { folder ->
            if (folder.id > 0) {
                client?.send(TdApi.GetChatFolder(folder.id)) { obj ->
                    if (obj is TdApi.ChatFolder) {
                        handleChatFolderReceived(obj, folder.id)
                    }
                }
                loadFolderChats(folder.id)
            }
        }
    }

    private fun handleChatFolderReceived(
        folder: TdApi.ChatFolder,
        folderId: Int? = null,
    ) {
        val title = folder.name?.text?.text?.trim().orEmpty()
        val currentFolders = _chatFolders.value.toMutableList()
        val idx =
            when {
                folderId != null -> currentFolders.indexOfFirst { it.id == folderId }
                title.isNotBlank() -> currentFolders.indexOfFirst { it.title.equals(title, ignoreCase = true) }
                else -> -1
            }
        if (idx < 0) return
        val existing = currentFolders[idx]
        val parsed = ChatFolderPolicy.fromTdApi(existing.id, folder, fallbackTitle = existing.title)
        currentFolders[idx] = parsed
        _chatFolders.value = currentFolders
    }

    private fun handleUpdateUnreadChatCount(update: TdApi.UpdateUnreadChatCount) {
        val folderList = update.chatList as? TdApi.ChatListFolder ?: return
        val folderId = folderList.chatFolderId
        if (folderId <= 0) return
        val count =
            FolderUnreadCount(
                totalCount = update.totalCount.coerceAtLeast(0),
                unreadCount = update.unreadCount.coerceAtLeast(0),
                unreadUnmutedCount = update.unreadUnmutedCount.coerceAtLeast(0),
                markedAsUnreadCount = update.markedAsUnreadCount.coerceAtLeast(0),
                markedAsUnreadUnmutedCount = update.markedAsUnreadUnmutedCount.coerceAtLeast(0),
            )
        _folderUnreadCounts.update { current -> current + (folderId to count) }
    }

    /**
     * Chats whose pinned-message seed was already requested this
     * session (once per open). Heap slice 6: LRU-bounded — an
     * evicted chat just re-seeds once on its next open.
     */
    private val pinnedSeedRequested = BoundedCache<Long, Boolean>(PINNED_SEED_CACHE_LIMIT)

    fun loadMessages(
        chatId: Long,
        fromMessageId: Long = 0,
        limit: Int = 30,
        wholeChatHistory: Boolean = false,
        offset: Int = 0,
    ) {
        if (fromMessageId == 0L) requestPinnedMessageSeed(chatId)
        // Forum slice 2: a chosen topic fetches its own history
        // (GetForumTopicHistory, javap-verified on tdlib core
        // 0.1.3) instead of a whole-chat page filtered client-side,
        // where a busy sibling topic could fill the page and leave
        // this topic looking empty. Paging anchors must therefore
        // be messages from the active topic; callers jumping to a
        // message that may live in another topic (pinned banner)
        // pass wholeChatHistory. The display filter stays as
        // belt-and-braces for already-loaded messages.
        val chat = synchronized(chatMap) { chatMap[chatId] }
        val topicId =
            if (wholeChatHistory) {
                0L
            } else {
                ForumTopicNavPolicy.historyTopicId(
                    isForum = chat?.isForum == true,
                    activeTopicId = chat?.activeTopicId ?: 0L,
                )
            }
        if (topicId != 0L) {
            tdClient?.send(
                TdApi.GetForumTopicHistory(chatId, topicId.toInt(), fromMessageId, offset, limit),
                this,
            )
        } else {
            tdClient?.send(TdApi.GetChatHistory(chatId, fromMessageId, offset, limit, false), this)
        }
    }

    /**
     * Seed the chat's pinned-message ids from the server (pinned
     * filter), once per chat per session, so the pinned banner survives
     * restarts even when the pinned message is older than the loaded
     * history page. `TdApi.Chat` carries no pinned-message field, so
     * without this the ids live only in memory and are empty after
     * every restart. No-op when TDLib is not up (the seed retries on
     * the next open); a failed search leaves the model alone.
     */
    private fun requestPinnedMessageSeed(chatId: Long) {
        val client = tdClient ?: return
        val firstTime = pinnedSeedRequested.add(chatId, true)
        if (!firstTime) return
        val req =
            TdApi.SearchChatMessages().apply {
                this.chatId = chatId
                this.query = ""
                this.fromMessageId = 0L
                this.offset = 0
                this.limit = 100
                this.filter = TdApi.SearchMessagesFilterPinned()
            }
        client.send(req) { obj ->
            if (obj is TdApi.FoundChatMessages) {
                applyPinnedMessageSeed(chatId, obj.messages.map { it.id })
            }
        }
    }

    /** Merge a pinned-message seed (server truth) into the chat model. */
    @androidx.annotation.VisibleForTesting
    internal fun applyPinnedMessageSeed(
        chatId: Long,
        seedIds: List<Long>,
    ) {
        val existing = synchronized(chatMap) { chatMap[chatId] } ?: _chats.value.find { it.id == chatId } ?: return
        val merged = mergePinnedSeed(existing.getEffectivePinnedMessageIds(), seedIds)
        if (merged == existing.getEffectivePinnedMessageIds()) return
        synchronized(chatMap) {
            val current = chatMap[chatId] ?: return
            val fresh = mergePinnedSeed(current.getEffectivePinnedMessageIds(), seedIds)
            chatMap[chatId] =
                current.copy(
                    pinnedMessageIds = fresh,
                    pinnedMessageId = fresh.lastOrNull() ?: 0L,
                )
        }
        _chats.value = synchronized(chatMap) { chatMap.values.toList() }
    }

    suspend fun getChatHistoryBatch(
        chatId: Long,
        fromMessageId: Long = 0,
        limit: Int = 100,
    ): List<TdApi.Message> {
        return try {
            val res = sendQuery(TdApi.GetChatHistory(chatId, fromMessageId, 0, limit, false))
            if (res is TdApi.Messages) {
                res.messages.toList()
            } else {
                emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun resolveSenderName(sender: TdApi.MessageSender?): String {
        if (sender == null) return "Unknown"
        return when (sender) {
            is TdApi.MessageSenderUser -> {
                val cachedUser = userCache[sender.userId]
                if (cachedUser != null) {
                    val name = "${cachedUser.firstName} ${cachedUser.lastName}".trim()
                    if (name.isNotEmpty()) return name
                }
                try {
                    val res = sendQuery(TdApi.GetUser(sender.userId))
                    if (res is TdApi.User) {
                        userCache[sender.userId] = res
                        val name = "${res.firstName} ${res.lastName}".trim()
                        if (name.isNotEmpty()) name else "User ${sender.userId}"
                    } else {
                        "User ${sender.userId}"
                    }
                } catch (_: Exception) {
                    "User ${sender.userId}"
                }
            }
            is TdApi.MessageSenderChat -> {
                val cachedChat = chatMap[sender.chatId]
                if (cachedChat != null) return cachedChat.title
                try {
                    val res = sendQuery(TdApi.GetChat(sender.chatId))
                    if (res is TdApi.Chat) {
                        res.title
                    } else {
                        "Chat ${sender.chatId}"
                    }
                } catch (_: Exception) {
                    "Chat ${sender.chatId}"
                }
            }
            else -> "Unknown"
        }
    }

    private val pendingSenderUserIds = java.util.concurrent.ConcurrentHashMap<Long, MutableSet<Pair<Long, Long>>>()

    fun getSenderDisplayName(message: TdApi.Message): String {
        if (message.isOutgoing) return "You"
        when (val sender = message.senderId) {
            is TdApi.MessageSenderUser -> {
                val user = userCache[sender.userId]
                if (user != null) {
                    val fullName = "${user.firstName} ${user.lastName.orEmpty()}".trim()
                    return if (fullName.isNotBlank()) fullName else "Contact"
                } else if (sender.userId > 0L) {
                    if (message.chatId != 0L && message.id != 0L) {
                        pendingSenderUserIds.computeIfAbsent(sender.userId) {
                            java.util.concurrent.ConcurrentHashMap.newKeySet()
                        }.add(message.chatId to message.id)
                    }
                    tdClient?.send(TdApi.GetUser(sender.userId), this)
                }
            }
            is TdApi.MessageSenderChat -> {
                val chat = chatMap[sender.chatId]
                if (chat != null) return chat.title
            }
        }
        return "Contact"
    }

    suspend fun downloadFileSuspending(
        fileId: Int,
        noProgressTimeoutMs: Long = 30_000L,
        totalTimeoutMs: Long = 10 * 60_000L,
    ): String? {
        if (fileId <= 0 || tdClient == null) return null
        return withTimeoutOrNull(totalTimeoutMs) {
            val current = sendQuery(TdApi.GetFile(fileId)) as? TdApi.File
            current?.let { localFilePath(it) }?.let { return@withTimeoutOrNull it }
            val deferred = CompletableDeferred<String?>()
            val waiters = fileDownloadWaiters.computeIfAbsent(fileId) { CopyOnWriteArrayList() }
            waiters.add(deferred)
            try {
                requestFileDownload(fileId)
                var lastSize = current?.local?.downloadedSize ?: 0L
                while (!deferred.isCompleted) {
                    withTimeoutOrNull(noProgressTimeoutMs) { deferred.await() }
                    if (deferred.isCompleted) break
                    val size = downloadProgressSizes[fileId] ?: lastSize
                    if (size > lastSize) {
                        lastSize = size
                    } else {
                        return@withTimeoutOrNull null
                    }
                }
                deferred.await()
            } finally {
                waiters.remove(deferred)
                if (waiters.isEmpty()) fileDownloadWaiters.remove(fileId, waiters)
            }
        }
    }

    suspend fun fetchAllCloudMessages(
        chatId: Long,
        onProgress: ((loadedCount: Int) -> Unit)? = null,
    ): List<TdApi.Message> {
        val allMessages = mutableListOf<TdApi.Message>()
        var fromMessageId = 0L
        val client = tdClient ?: return emptyList()

        while (true) {
            val batch =
                suspendCancellableCoroutine<Array<TdApi.Message>?> { cont ->
                    client.send(TdApi.GetChatHistory(chatId, fromMessageId, 0, 100, false)) { result ->
                        if (result is TdApi.Messages) {
                            cont.resume(result.messages)
                        } else {
                            cont.resume(null)
                        }
                    }
                }

            if (batch.isNullOrEmpty()) {
                break
            }

            allMessages.addAll(batch)
            onProgress?.invoke(allMessages.size)

            val oldest = batch.last()
            if (oldest.id == fromMessageId || batch.size < 100) {
                break
            }
            fromMessageId = oldest.id
        }

        return allMessages
    }

    suspend fun importChatHistoryFromCloud(
        chatId: Long,
        autoDownloadMedia: Boolean = true,
        onProgress: ((loadedMessages: Int, queuedMedia: Int) -> Unit)? = null,
    ): Pair<Int, Int> =
        withContext(Dispatchers.Default) {
            val rawMessages =
                fetchAllCloudMessages(chatId) { count ->
                    onProgress?.invoke(count, 0)
                }

            val convertedList =
                rawMessages.filterNot { replacedMessageIds.containsKey(it.chatId to it.id) }.map { msg ->
                    toMessageModel(msg).copy(senderName = getSenderDisplayName(msg))
                }

            val currentMap = _messages.value.toMutableMap()
            val existing = currentMap[chatId] ?: emptyList()
            val merged =
                (existing + convertedList).distinctBy { it.id }.map { item ->
                    val resolvedPath = downloadedFilePaths[item.mediaFileId] ?: item.mediaFilePath
                    if (resolvedPath == item.mediaFilePath) item else item.copy(mediaFilePath = resolvedPath)
                }.sortedBy { it.id }
            currentMap[chatId] = merged
            _messages.value = currentMap

            var queuedMediaCount = 0
            if (autoDownloadMedia) {
                for (msg in rawMessages) {
                    val mediaInfo = extractMediaFileInfo(msg.content)
                    if (mediaInfo.first != 0 && mediaInfo.second.isNullOrBlank()) {
                        requestFileDownload(mediaInfo.first, 1)
                        queuedMediaCount++
                        onProgress?.invoke(rawMessages.size, queuedMediaCount)
                    }
                }
            }

            Pair(rawMessages.size, queuedMediaCount)
        }

    suspend fun exportChatHistory(
        chatId: Long,
        chatTitle: String,
        options: ChatExportOptions,
        onProgress: ((ChatExportProgress) -> Unit)? = null,
    ): Result<File> =
        withContext(Dispatchers.Default) {
            onProgress?.invoke(
                ChatExportProgress(
                    stage = com.teleflip.app.storage.ExportStage.FETCHING_CLOUD_HISTORY,
                    statusText = "Syncing complete cloud history for \"$chatTitle\"...",
                ),
            )

            val rawMessages =
                if (tdClient != null) {
                    fetchAllCloudMessages(chatId) { count ->
                        onProgress?.invoke(
                            ChatExportProgress(
                                stage = com.teleflip.app.storage.ExportStage.FETCHING_CLOUD_HISTORY,
                                messagesProcessed = count,
                                totalMessages = count,
                                statusText = "Loaded  cloud messages...",
                            ),
                        )
                    }
                } else {
                    emptyList()
                }

            val messagesToExport =
                if (rawMessages.isNotEmpty()) {
                    rawMessages.reversed().map { msg -> toMessageModel(msg).copy(senderName = getSenderDisplayName(msg)) }
                } else {
                    _messages.value[chatId] ?: emptyList()
                }

            ChatExportManager.exportChat(
                context = context,
                chatId = chatId,
                chatTitle = chatTitle,
                messages = messagesToExport,
                options = options,
                fileDownloader = { fileId -> downloadFileSuspending(fileId) },
                onProgress = onProgress,
            )
        }

    fun searchChats(
        query: String,
        onResult: (List<ChatModel>) -> Unit,
    ) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            onResult(emptyList())
            return
        }
        val lowerQuery = trimmed.lowercase()
        val localMatched =
            synchronized(chatMap) {
                chatMap.values.filter {
                    it.title.lowercase().contains(lowerQuery) || it.lastMessage.lowercase().contains(lowerQuery)
                }
            }
        val client = tdClient
        if (client == null) {
            onResult(localMatched)
            return
        }

        val req = TdApi.SearchChats(trimmed, null, 20)
        client.send(req) { obj ->
            if (obj is TdApi.Chats) {
                for (id in obj.chatIds) {
                    tdClient?.send(TdApi.GetChat(id), this)
                }
                scope.launch(Dispatchers.Main) {
                    val updatedList =
                        synchronized(chatMap) {
                            chatMap.values.filter {
                                it.title.lowercase().contains(lowerQuery) || it.lastMessage.lowercase().contains(lowerQuery)
                            }
                        }
                    val combined = (localMatched + updatedList).distinctBy { it.id }
                    onResult(combined.take(50))
                }
            } else {
                scope.launch(Dispatchers.Main) {
                    onResult(localMatched)
                }
            }
        }
    }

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
        onFound: (List<ChatModel>) -> Unit,
    ) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            onFound(emptyList())
            return
        }
        val client = tdClient
        if (client == null) {
            onFound(emptyList())
            return
        }
        // typeFilter is null = all public chat types (this tdlib has
        // no Group filter — only Bot and Channel — so null is the only
        // way to include groups, which is what Joe asked for).
        client.send(TdApi.SearchPublicChats(trimmed, null)) { obj ->
            if (obj !is TdApi.Chats) {
                scope.launch(Dispatchers.Main) { onFound(emptyList()) }
                return@send
            }
            val ids = obj.chatIds
            if (ids.isEmpty()) {
                scope.launch(Dispatchers.Main) { onFound(emptyList()) }
                return@send
            }
            val pending = AtomicInteger(ids.size)
            val delivered = AtomicBoolean(false)
            val collected = Collections.synchronizedList(mutableListOf<ChatModel>())

            fun finish() {
                if (delivered.compareAndSet(false, true)) {
                    scope.launch(Dispatchers.Main) { onFound(collected.toList()) }
                }
            }
            for (id in ids) {
                tdClient?.send(TdApi.GetChat(id)) { chatObj ->
                    if (chatObj is TdApi.Chat) {
                        this.onResult(chatObj)
                        // addOrUpdateChat stages the model in pendingChats
                        // and only flushes it to chatMap on the 120 ms
                        // batch job, so read the staged model here —
                        // chatMap will not have it yet.
                        val model =
                            synchronized(pendingChats) { pendingChats[id] }
                                ?: synchronized(chatMap) { chatMap[id] }
                        model?.let { collected.add(it) }
                    }
                    if (pending.decrementAndGet() == 0) finish()
                }
            }
            scope.launch {
                delay(2000)
                if (pending.get() > 0) finish()
            }
        }
    }

    fun searchContacts(
        query: String,
        onResult: (List<ChatModel>) -> Unit,
    ) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            onResult(emptyList())
            return
        }
        val lowerQuery = trimmed.lowercase()
        val localContacts =
            synchronized(chatMap) {
                chatMap.values.filter {
                    it.chatType == ChatType.DIRECT && (it.title.lowercase().contains(lowerQuery) || it.lastMessage.lowercase().contains(lowerQuery))
                }
            }
        val client = tdClient
        if (client == null) {
            onResult(localContacts)
            return
        }

        val req = TdApi.SearchContacts(trimmed, 20)
        client.send(req) { obj ->
            if (obj is TdApi.Users) {
                scope.launch(Dispatchers.Main) {
                    val combined = localContacts.toMutableList()
                    onResult(combined.take(50))
                }
            } else {
                scope.launch(Dispatchers.Main) {
                    onResult(localContacts)
                }
            }
        }
    }

    fun searchMessages(
        query: String,
        offset: String = "",
        limit: Int = 20,
        attachmentFilter: SearchFilterPolicy.AttachmentFilter = SearchFilterPolicy.AttachmentFilter.ALL,
        minDate: Int = 0,
        maxDate: Int = 0,
        onResult: (totalCount: Int, results: List<MessageSearchResult>, nextOffset: String) -> Unit,
    ) {
        val trimmed = query.trim()
        if (!SearchFilterPolicy.canExecuteSearch(trimmed, attachmentFilter, null, minDate, maxDate)) {
            onResult(0, emptyList(), "")
            return
        }

        val client = tdClient
        if (client == null) {
            val results = mutableListOf<MessageSearchResult>()
            val chatTitleMap = synchronized(chatMap) { chatMap.values.associate { it.id to it.title } }
            for ((cId, msgList) in _messages.value) {
                val chatTitle = chatTitleMap[cId] ?: "Chat #$cId"
                for (msg in msgList) {
                    if (SearchFilterPolicy.matchesOfflineMessage(msg, trimmed, attachmentFilter)) {
                        results.add(
                            MessageSearchResult(
                                messageId = msg.id,
                                chatId = msg.chatId,
                                chatTitle = chatTitle,
                                senderName = msg.senderName,
                                text = msg.text.ifBlank { msg.mediaCaption },
                                time = msg.time,
                                attachmentSummary = SearchFilterPolicy.offlineAttachmentSummary(msg),
                            ),
                        )
                    }
                }
            }
            val maxResults = results.take(50)
            onResult(maxResults.size, maxResults, "")
            return
        }

        val req =
            TdApi.SearchMessages().apply {
                this.chatList = TdApi.ChatListMain()
                this.query = trimmed
                this.offset = offset
                this.limit = limit.coerceAtMost(50)
                this.filter = searchMessagesFilter(attachmentFilter)
                this.chatTypeFilter = null
                this.minDate = minDate
                this.maxDate = maxDate
            }

        client.send(req) { obj ->
            if (obj is TdApi.FoundMessages) {
                val nextOff = obj.nextOffset
                val total = obj.totalCount
                val chatTitleMap = synchronized(chatMap) { chatMap.values.associate { it.id to it.title } }
                val list =
                    obj.messages.map { msg ->
                        buildTdSearchResult(msg, chatTitleMap[msg.chatId] ?: "Chat #${msg.chatId}")
                    }
                scope.launch(Dispatchers.Main) {
                    onResult(total, list.take(50), nextOff)
                }
            } else {
                scope.launch(Dispatchers.Main) {
                    onResult(0, emptyList(), "")
                }
            }
        }
    }

    private fun searchMessagesFilter(filter: SearchFilterPolicy.AttachmentFilter): TdApi.SearchMessagesFilter? =
        when (filter) {
            SearchFilterPolicy.AttachmentFilter.ALL -> null
            SearchFilterPolicy.AttachmentFilter.MEDIA -> TdApi.SearchMessagesFilterPhotoAndVideo()
            SearchFilterPolicy.AttachmentFilter.FILES -> TdApi.SearchMessagesFilterDocument()
            SearchFilterPolicy.AttachmentFilter.LINKS -> TdApi.SearchMessagesFilterUrl()
            SearchFilterPolicy.AttachmentFilter.MUSIC -> TdApi.SearchMessagesFilterAudio()
            SearchFilterPolicy.AttachmentFilter.VOICE -> TdApi.SearchMessagesFilterVoiceNote()
        }

    private fun buildTdSearchResult(
        msg: TdApi.Message,
        chatTitle: String,
    ): MessageSearchResult {
        val dateMillis = msg.date.toLong() * 1000L
        return MessageSearchResult(
            messageId = msg.id,
            chatId = msg.chatId,
            chatTitle = chatTitle,
            senderName = getSenderDisplayName(msg),
            text = extractMessageTextForMessage(msg),
            time = formatTime(dateMillis),
            dateMillis = dateMillis,
            dateLabel = SearchFilterPolicy.formatCalendarDate(dateMillis),
            attachmentSummary = searchAttachmentSummary(msg.content),
        )
    }

    private fun searchAttachmentSummary(content: TdApi.MessageContent?): String =
        when (content) {
            is TdApi.MessagePhoto -> "📷 Photo"
            is TdApi.MessageVideo -> formatTimedAttachment("📹 Video", content.video.duration)
            is TdApi.MessageDocument -> formatDocumentAttachment(content.document)
            is TdApi.MessageAudio -> formatAudioAttachment(content.audio)
            is TdApi.MessageVoiceNote -> formatTimedAttachment("🎤 Voice note", content.voiceNote.duration)
            is TdApi.MessageAnimation -> "🎞️ GIF"
            is TdApi.MessageVideoNote -> "🎥 Video note"
            is TdApi.MessageText -> formatTextLinkAttachment(content)
            else -> ""
        }

    private fun formatTimedAttachment(
        prefix: String,
        durationSec: Int,
    ): String {
        val dur = SharedMediaPolicy.durationLabel(durationSec)
        return if (dur.isEmpty()) prefix else "$prefix · $dur"
    }

    private fun formatDocumentAttachment(doc: TdApi.Document): String {
        val size = SharedMediaPolicy.sizeLabel(doc.document.size)
        return listOf("📄 ${doc.fileName.ifBlank { "File" }}", size)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
    }

    private fun formatAudioAttachment(audio: TdApi.Audio): String {
        val label =
            listOf(audio.performer, audio.title)
                .filter { it.isNotBlank() }
                .joinToString(" — ")
                .ifBlank { audio.fileName }
                .ifBlank { "Audio" }
        return formatTimedAttachment("🎵 $label", audio.duration)
    }

    private fun formatTextLinkAttachment(content: TdApi.MessageText): String {
        val url = content.linkPreview?.url?.takeIf { it.isNotBlank() }
        return when {
            url != null -> "🔗 $url"
            SearchFilterPolicy.containsLink(content.text.text) -> "🔗 Link"
            else -> ""
        }
    }

    /**
     * Jump-to-date (parity queue B7): resolve the message TDLib
     * places at [dateEpochSec] in [chatId], merge it and a bounded
     * surrounding history window into the message flow, and report its
     * id so the conversation can scroll to it. The merge is by id
     * (handleMessagesList), so the old page slots into the loaded
     * list sorted; the gap between it and recent history fills in
     * as Joe scrolls. Null when TDLib is down or no message exists
     * at that date (empty chat, date before the first message).
     */
    fun jumpToDate(
        chatId: Long,
        dateEpochSec: Int,
        onResult: (Long?) -> Unit,
    ) {
        val client = tdClient
        if (client == null) {
            onResult(null)
            return
        }
        client.send(TdApi.GetChatMessageByDate(chatId, dateEpochSec)) { obj ->
            if (obj is TdApi.Message) {
                handleMessagesList(arrayOf(obj))
                loadMessages(chatId, fromMessageId = obj.id, limit = 30, wholeChatHistory = true, offset = -15)
                scope.launch(Dispatchers.Main) { onResult(obj.id) }
            } else {
                scope.launch(Dispatchers.Main) { onResult(null) }
            }
        }
    }

    // =========================================================================
    // Telegram API ToS §1.4 Compliance: Chat open/close lifecycle
    // Required so that last-seen/online statuses are reported correctly
    // =========================================================================
    fun openChat(chatId: Long) {
        openChatId = chatId
        if (synchronized(chatMap) { chatMap[chatId]?.isMarkedUnread == true }) markChatUnread(chatId, false) { }
        tdClient?.send(TdApi.OpenChat(chatId), this)
    }

    fun closeChat(chatId: Long) {
        if (openChatId == chatId) openChatId = 0L
        cancelTypingAction(chatId)
        tdClient?.send(TdApi.CloseChat(chatId), this)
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
    ) {
        searchChatMessagesFiltered(
            ChatMessageSearchParams(chatId = chatId, query = query, limit = 50),
        ) { _, results, _ ->
            onResult(results)
        }
    }

    fun searchChatMessagesFiltered(
        params: ChatMessageSearchParams,
        onResult: (totalCount: Int, results: List<MessageSearchResult>, nextFromMessageId: Long) -> Unit,
    ) {
        val trimmed = params.query.trim()
        if (!SearchFilterPolicy.canExecuteSearch(
                trimmed,
                params.attachmentFilter,
                params.senderUserId,
                params.minDate,
                params.maxDate,
            )
        ) {
            onResult(0, emptyList(), 0L)
            return
        }

        val client = tdClient
        if (client == null) {
            val localMsgs = _messages.value[params.chatId].orEmpty()
            val chatTitleMap = synchronized(chatMap) { chatMap.values.associate { it.id to it.title } }
            val chatTitle = chatTitleMap[params.chatId] ?: "Chat"
            val matches =
                localMsgs.filter {
                    SearchFilterPolicy.matchesOfflineMessage(
                        it,
                        trimmed,
                        params.attachmentFilter,
                        params.senderNameFilter,
                    )
                }.map {
                    MessageSearchResult(
                        messageId = it.id,
                        chatId = it.chatId,
                        chatTitle = chatTitle,
                        senderName = it.senderName,
                        text = it.text.ifBlank { it.mediaCaption },
                        time = it.time,
                        attachmentSummary = SearchFilterPolicy.offlineAttachmentSummary(it),
                    )
                }.take(params.limit.coerceAtMost(50))
            onResult(matches.size, matches, 0L)
            return
        }

        if (params.maxDate > 0 && params.fromMessageId == 0L) {
            client.send(TdApi.GetChatMessageByDate(params.chatId, params.maxDate)) { anchorObj ->
                val anchorId = (anchorObj as? TdApi.Message)?.id ?: 0L
                sendTdChatMessageSearch(client, params.copy(fromMessageId = anchorId), trimmed, onResult)
            }
        } else {
            sendTdChatMessageSearch(client, params, trimmed, onResult)
        }
    }

    private fun sendTdChatMessageSearch(
        client: Client,
        params: ChatMessageSearchParams,
        trimmed: String,
        onResult: (totalCount: Int, results: List<MessageSearchResult>, nextFromMessageId: Long) -> Unit,
    ) {
        val req =
            TdApi.SearchChatMessages().apply {
                this.chatId = params.chatId
                this.query = trimmed
                this.senderId = params.senderUserId?.let { TdApi.MessageSenderUser(it) }
                this.fromMessageId = params.fromMessageId
                this.offset = 0
                this.limit = params.limit.coerceAtMost(50)
                this.filter = searchMessagesFilter(params.attachmentFilter)
            }

        client.send(req) { obj ->
            if (obj is TdApi.FoundChatMessages) {
                val chatTitleMap = synchronized(chatMap) { chatMap.values.associate { it.id to it.title } }
                val chatTitle = chatTitleMap[params.chatId] ?: "Chat"
                val bounded =
                    obj.messages.filter { msg ->
                        (params.minDate <= 0 || msg.date >= params.minDate) &&
                            (params.maxDate <= 0 || msg.date <= params.maxDate)
                    }
                val list = bounded.map { msg -> buildTdSearchResult(msg, chatTitle) }
                val oldestDate = obj.messages.lastOrNull()?.date ?: 0
                val nextCursor =
                    if (params.minDate > 0 && oldestDate in 1 until params.minDate) {
                        0L
                    } else {
                        obj.nextFromMessageId
                    }
                scope.launch(Dispatchers.Main) {
                    onResult(obj.totalCount, list, nextCursor)
                }
            } else {
                scope.launch(Dispatchers.Main) {
                    onResult(0, emptyList(), 0L)
                }
            }
        }
    }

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
    ) {
        val client = tdClient
        if (client == null) {
            onResult(null)
            return
        }
        val req =
            TdApi.SearchChatMessages().apply {
                this.chatId = chatId
                this.query = ""
                this.fromMessageId = fromMessageId
                this.offset = 0
                this.limit = SharedMediaPolicy.PAGE_SIZE
                this.filter = sharedMediaFilter(category)
            }
        client.send(req) { obj ->
            if (obj is TdApi.FoundChatMessages) {
                val page =
                    SharedMediaPolicy.Page(
                        totalCount = obj.totalCount,
                        items =
                            obj.messages.map { msg ->
                                SharedMediaPolicy.Item(
                                    messageId = msg.id,
                                    detail = sharedMediaDetail(msg.content),
                                    senderName = getSenderDisplayName(msg),
                                    dateLabel = sharedMediaDateLabel(msg.date),
                                )
                            },
                        nextFromMessageId = obj.nextFromMessageId,
                    )
                scope.launch(Dispatchers.Main) { onResult(page) }
            } else {
                scope.launch(Dispatchers.Main) { onResult(null) }
            }
        }
    }

    private fun sharedMediaFilter(category: SharedMediaPolicy.Category): TdApi.SearchMessagesFilter =
        when (category) {
            SharedMediaPolicy.Category.PHOTOS -> TdApi.SearchMessagesFilterPhoto()
            SharedMediaPolicy.Category.VIDEOS -> TdApi.SearchMessagesFilterVideo()
            SharedMediaPolicy.Category.GIFS -> TdApi.SearchMessagesFilterAnimation()
            SharedMediaPolicy.Category.FILES -> TdApi.SearchMessagesFilterDocument()
            SharedMediaPolicy.Category.LINKS -> TdApi.SearchMessagesFilterUrl()
            SharedMediaPolicy.Category.VOICE -> TdApi.SearchMessagesFilterVoiceNote()
            SharedMediaPolicy.Category.AUDIO -> TdApi.SearchMessagesFilterAudio()
        }

    /** Row detail per content kind; captions win where they exist. */
    private fun sharedMediaDetail(content: TdApi.MessageContent?): String =
        when (content) {
            is TdApi.MessagePhoto -> content.caption.text.ifBlank { "📷 Photo" }
            is TdApi.MessageVideo ->
                content.caption.text.ifBlank {
                    "📹 Video ${SharedMediaPolicy.durationLabel(content.video.duration)}".trim()
                }
            is TdApi.MessageAnimation -> content.caption.text.ifBlank { "🎞️ GIF" }
            is TdApi.MessageDocument -> {
                val size = SharedMediaPolicy.sizeLabel(content.document.document.size)
                val caption = content.caption.text.trim()
                listOf(content.document.fileName, size, caption)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                    .ifBlank { "📄 File" }
            }
            is TdApi.MessageAudio -> {
                val title =
                    listOf(content.audio.performer, content.audio.title)
                        .filter { it.isNotBlank() }
                        .joinToString(" — ")
                        .ifBlank { content.audio.fileName }
                        .ifBlank { "🎵 Audio" }
                val duration = SharedMediaPolicy.durationLabel(content.audio.duration)
                if (duration.isEmpty()) title else "$title · $duration"
            }
            is TdApi.MessageVoiceNote -> {
                val duration = SharedMediaPolicy.durationLabel(content.voiceNote.duration)
                val caption = content.caption.text.trim()
                listOf("🎤 Voice note", duration, caption)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
            }
            else -> extractMessageText(content)
        }

    private fun sharedMediaDateLabel(epochSec: Int): String =
        java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US)
            .format(java.util.Date(epochSec.toLong() * 1000))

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
    ) {
        val client = tdClient
        if (client == null) {
            onResult(false)
            return
        }
        client.send(TdApi.GetMessage(chatId, messageId)) { obj ->
            if (obj is TdApi.Message) {
                handleMessagesList(arrayOf(obj))
                loadMessages(chatId, fromMessageId = obj.id, limit = 30, wholeChatHistory = true, offset = -15)
                scope.launch(Dispatchers.Main) { onResult(true) }
            } else {
                scope.launch(Dispatchers.Main) { onResult(false) }
            }
        }
    }

    // =========================================================================
    // Chat History Management (Clear History & Delete Chat)
    // =========================================================================
    fun deleteChatHistory(
        chatId: Long,
        revoke: Boolean = false,
        removeFromChatList: Boolean = false,
        onComplete: (() -> Unit)? = null,
    ) {
        scope.launch {
            try {
                sendQuery(
                    TdApi.DeleteChatHistory().apply {
                        this.chatId = chatId
                        this.removeFromChatList = removeFromChatList
                        this.revoke = revoke
                    },
                )
                purgeChatLocalState(chatId, removeFromChatList = removeFromChatList)
                withContext(Dispatchers.Main) { onComplete?.invoke() }
            } catch (e: Exception) {
                reportOperationError(e.message ?: "Could not clear chat history")
            }
        }
    }

    fun deleteChat(
        chatId: Long,
        chatType: ChatType,
        isSecretChat: Boolean = false,
        secretChatId: Int = 0,
        revoke: Boolean = false,
        deleteForAllMembers: Boolean = false,
        onComplete: (() -> Unit)? = null,
    ) {
        scope.launch {
            try {
                when {
                    isSecretChat && secretChatId != 0 -> {
                        sendQuery(TdApi.CloseSecretChat(secretChatId))
                        sendQuery(TdApi.DeleteChatHistory(chatId, true, false))
                    }
                    chatType == ChatType.GROUP || chatType == ChatType.CHANNEL -> {
                        if (deleteForAllMembers) {
                            sendQuery(TdApi.DeleteChat(chatId))
                        } else {
                            sendQuery(TdApi.LeaveChat(chatId))
                        }
                    }
                    else -> {
                        sendQuery(TdApi.DeleteChatHistory(chatId, true, revoke))
                    }
                }
                purgeChatLocalState(chatId, removeFromChatList = true)
                withContext(Dispatchers.Main) { onComplete?.invoke() }
            } catch (e: Exception) {
                reportOperationError(e.message ?: "Could not delete chat")
            }
        }
    }

    private fun purgeChatLocalState(
        chatId: Long,
        removeFromChatList: Boolean,
    ) {
        activeChatCacheStore().deleteChat(chatId)
        if (removeFromChatList) {
            synchronized(chatMap) {
                chatMap.remove(chatId)
            }
            synchronized(pendingChats) {
                pendingChats.remove(chatId)
            }
            _chats.value = synchronized(chatMap) { sortChatList(chatMap.values.toList()) }
            _messages.update { it - chatId }
        } else {
            _messages.update { it + (chatId to emptyList()) }
        }
    }

    // =========================================================================
    // Contact Management
    // =========================================================================
    fun loadContacts(onResult: ((List<ContactModel>) -> Unit)? = null) {
        val client = tdClient
        if (client == null) {
            val fallbackContacts =
                _chats.value.filter { it.chatType == ChatType.DIRECT }.map {
                    ContactModel(
                        userId = it.id,
                        firstName = it.title,
                        lastName = "",
                        phoneNumber = "",
                        username = "",
                        isOnline = false,
                    )
                }
            _contacts.value = fallbackContacts
            onResult?.invoke(fallbackContacts)
            return
        }

        client.send(TdApi.GetContacts()) { obj ->
            if (obj is TdApi.Users) {
                val userIds = obj.userIds
                if (userIds.isEmpty()) {
                    _contacts.value = emptyList()
                    scope.launch(Dispatchers.Main) { onResult?.invoke(emptyList()) }
                    return@send
                }
                val contacts = mutableListOf<ContactModel>()
                val latch = java.util.concurrent.atomic.AtomicInteger(userIds.size)
                for (uid in userIds) {
                    client.send(TdApi.GetUser(uid)) { uObj ->
                        if (uObj is TdApi.User) {
                            applyUserStatus(uObj.id, uObj.status)
                            contacts.add(
                                ContactModel(
                                    userId = uObj.id,
                                    firstName = uObj.firstName,
                                    lastName = uObj.lastName,
                                    phoneNumber = uObj.phoneNumber,
                                    username = uObj.usernames?.activeUsernames?.firstOrNull() ?: "",
                                    isOnline = isUserOnline(uObj.status),
                                    lastSeenMillis = lastSeenMillis(uObj.status),
                                ),
                            )
                        }
                        if (latch.decrementAndGet() == 0) {
                            val sorted = contacts.sortedBy { "${it.firstName} ${it.lastName}".trim().lowercase() }
                            _contacts.value = sorted
                            scope.launch(Dispatchers.Main) { onResult?.invoke(sorted) }
                        }
                    }
                }
            } else {
                _contacts.value = emptyList()
                scope.launch(Dispatchers.Main) { onResult?.invoke(emptyList()) }
            }
        }
    }

    @Volatile
    private var autoContactSyncDone = false

    /**
     * Automatic contact sync, deferred off the startup path
     * (Joe-reported 1.1.6 startup, Dec 12 2026): Ready used to
     * read the whole phonebook and ImportContacts (~395 entries
     * on Joe's Schok) in the same breath as initial chat sync,
     * on every reconnect. Contacts do not need to land in the
     * first seconds; explicit Settings/permission syncs still
     * run immediately via force.
     */
    private fun scheduleAutoContactSync() {
        if (autoContactSyncDone) return
        scope.launch {
            delay(AUTO_CONTACT_SYNC_DELAY_MS)
            syncContacts()
        }
    }

    /**
     * Heap slice 2 (Dec 12 OOM family): contact sync runs on every
     * authorization Ready and used to re-send the whole phonebook
     * (395 contacts on Joe's Schok) through ImportContacts in the
     * same connect window where 1.1.6 kept dying. An unchanged
     * phonebook is already imported server-side — skip the send,
     * still load the contacts list, and report completion. The
     * fingerprint is per account slot: another account has never
     * imported this phonebook, whatever another slot stored.
     *
     * Returns the pref key + fingerprint to store after a successful
     * import, or null when the import was skipped (completion
     * already reported through [onComplete]).
     */
    private suspend fun skipUnchangedPhonebook(
        importedList: List<TdApi.ImportedContact>,
        force: Boolean,
        onComplete: ((Boolean, Int) -> Unit)?,
    ): Pair<String, String>? {
        val slot = com.teleflip.app.storage.AccountSlots.activeSlot(context)
        val fingerprintKey = "pref_contacts_import_fingerprint_$slot"
        val fingerprint =
            ContactsImportPolicy.fingerprint(
                importedList.map {
                    ContactsImportPolicy.Entry(it.phoneNumber, it.firstName, it.lastName)
                },
            )
        if (ContactsImportPolicy.shouldImport(prefs.getString(fingerprintKey, null), fingerprint, force)) {
            return fingerprintKey to fingerprint
        }
        com.teleflip.app.report.AdbReporter.reportInfo(
            tag,
            "Phonebook unchanged (${importedList.size} contacts); skipping re-import",
        )
        withContext(Dispatchers.Main) {
            loadContacts { onComplete?.invoke(true, importedList.size) }
        }
        return null
    }

    fun syncContacts(
        force: Boolean = false,
        onComplete: ((Boolean, Int) -> Unit)? = null,
    ) {
        if (!syncContactsEnabled) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "Contact sync disabled in settings")
            onComplete?.invoke(false, 0)
            return
        }
        if (androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.READ_CONTACTS,
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "READ_CONTACTS permission not granted; skipping contact sync")
            onComplete?.invoke(false, 0)
            return
        }
        if (!force && autoContactSyncDone) {
            onComplete?.invoke(false, 0)
            return
        }
        autoContactSyncDone = true
        scope.launch(Dispatchers.IO) {
            try {
                val contentResolver = context.contentResolver
                val projection =
                    arrayOf(
                        android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER,
                        android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    )
                val cursor =
                    contentResolver.query(
                        android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        projection,
                        null,
                        null,
                        null,
                    )
                val importedList = mutableListOf<TdApi.ImportedContact>()
                val seenPhones = mutableSetOf<String>()
                cursor?.use { c ->
                    val numIdx = c.getColumnIndex(android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER)
                    val nameIdx = c.getColumnIndex(android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    while (c.moveToNext()) {
                        val rawNum = if (numIdx >= 0) c.getString(numIdx) else null
                        val rawName = if (nameIdx >= 0) c.getString(nameIdx) else null
                        if (rawNum.isNullOrBlank()) continue
                        val cleanPhone = org.telegram.PhoneFormat.PhoneFormat.stripExceptNumbers(rawNum, true) ?: continue
                        if (cleanPhone.isBlank()) continue
                        val normalizedPhone = if (!cleanPhone.startsWith("+")) "+$cleanPhone" else cleanPhone
                        if (seenPhones.add(normalizedPhone)) {
                            val nameStr = rawName?.trim().orEmpty()
                            val parts = nameStr.split("\\s+".toRegex(), 2)
                            val first = parts.getOrNull(0)?.ifBlank { normalizedPhone } ?: normalizedPhone
                            val last = parts.getOrNull(1) ?: ""
                            importedList.add(
                                TdApi.ImportedContact().apply {
                                    phoneNumber = normalizedPhone
                                    firstName = first
                                    lastName = last
                                },
                            )
                        }
                    }
                }
                if (importedList.isEmpty()) {
                    com.teleflip.app.report.AdbReporter.reportInfo(tag, "No contacts found in device phonebook to sync")
                    withContext(Dispatchers.Main) { onComplete?.invoke(true, 0) }
                    return@launch
                }
                val (fingerprintKey, fingerprint) = skipUnchangedPhonebook(importedList, force, onComplete) ?: return@launch
                val client = tdClient
                if (client == null) {
                    com.teleflip.app.report.AdbReporter.reportInfo(tag, "TDLib client null during contact sync")
                    withContext(Dispatchers.Main) { onComplete?.invoke(false, 0) }
                    return@launch
                }
                client.send(TdApi.ImportContacts(importedList.toTypedArray())) { obj ->
                    scope.launch(Dispatchers.Main) {
                        if (obj is TdApi.ImportedContacts) {
                            prefs.edit().putString(fingerprintKey, fingerprint).apply()
                            com.teleflip.app.report.AdbReporter.reportInfo(
                                tag,
                                "Successfully imported ${importedList.size} contacts to Telegram",
                            )
                            loadContacts { onComplete?.invoke(true, importedList.size) }
                        } else {
                            com.teleflip.app.report.AdbReporter.reportError(
                                tag,
                                "ImportContacts returned unexpected object: $obj",
                            )
                            onComplete?.invoke(false, 0)
                        }
                    }
                }
            } catch (e: Exception) {
                com.teleflip.app.report.AdbReporter.reportError(tag, "Error during phonebook contact sync", e)
                withContext(Dispatchers.Main) { onComplete?.invoke(false, 0) }
            }
        }
    }

    fun addContact(
        phoneNumber: String,
        firstName: String,
        lastName: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val client = tdClient
        if (client == null) {
            onResult(false, "Client not connected")
            return
        }
        val cleanPhone = org.telegram.PhoneFormat.PhoneFormat.stripExceptNumbers(phoneNumber, true) ?: phoneNumber
        val normalized = if (!cleanPhone.startsWith("+")) "+$cleanPhone" else cleanPhone
        val newContact =
            TdApi.ImportedContact().apply {
                this.phoneNumber = normalized
                this.firstName = firstName
                this.lastName = lastName
            }
        val req =
            TdApi.ImportContacts().apply {
                this.contacts = arrayOf(newContact)
            }
        client.send(req) { obj ->
            scope.launch(Dispatchers.Main) {
                if (obj is TdApi.ImportedContacts) {
                    onResult(true, null)
                } else if (obj is TdApi.Error) {
                    onResult(false, obj.message)
                } else {
                    onResult(false, "Failed to add contact")
                }
            }
        }
    }

    // =========================================================================
    // User Profile Management (View & Edit Profile)
    // =========================================================================
    fun loadCurrentUser(onResult: ((UserProfileModel?) -> Unit)? = null) {
        val client = tdClient ?: return
        // B12 slice 2: remember which slot asked. If the user
        // switched accounts while GetMe was in flight, this answer
        // belongs to the old account and must not label (or
        // render as) the new slot.
        val slotAtRequest = com.teleflip.app.storage.AccountSlots.activeSlot(context)
        client.send(TdApi.GetMe()) { meObj ->
            if (meObj is TdApi.User) {
                currentUserIsPremium = meObj.isPremium
                client.send(TdApi.GetUserFullInfo(meObj.id)) { infoObj ->
                    val bioText = if (infoObj is TdApi.UserFullInfo) infoObj.bio?.text.orEmpty() else ""
                    val model =
                        UserProfileModel(
                            userId = meObj.id,
                            firstName = meObj.firstName,
                            lastName = meObj.lastName,
                            phoneNumber = meObj.phoneNumber,
                            username = meObj.usernames?.activeUsernames?.firstOrNull() ?: "",
                            bio = bioText,
                            profilePhotoId = meObj.profilePhoto?.id ?: 0L,
                        )
                    if (com.teleflip.app.storage.AccountSlots.activeSlot(context) == slotAtRequest) {
                        _currentUser.value = model
                        // Name the slot for the account list (name
                        // or @username, never the phone number)
                        // and make sure it counts as occupied.
                        val label =
                            "${model.firstName} ${model.lastName}".trim().ifBlank {
                                if (model.username.isNotBlank()) "@${model.username}" else ""
                            }
                        if (label.isNotBlank()) {
                            com.teleflip.app.storage.AccountSlots.setLabel(context, slotAtRequest, label)
                        }
                        com.teleflip.app.storage.AccountSlots.markOccupied(context, slotAtRequest)
                    }
                    scope.launch(Dispatchers.Main) {
                        onResult?.invoke(model)
                    }
                }
            } else {
                scope.launch(Dispatchers.Main) {
                    onResult?.invoke(null)
                }
            }
        }
    }

    fun updateProfile(
        firstName: String,
        lastName: String,
        bio: String,
        username: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val client = tdClient
        if (client == null) {
            onResult(false, "Client not connected")
            return
        }
        scope.launch {
            try {
                sendQuery(
                    TdApi.SetName().apply {
                        this.firstName = firstName
                        this.lastName = lastName
                    },
                )
                sendQuery(
                    TdApi.SetBio().apply {
                        this.bio = bio
                    },
                )
                if (username.isNotBlank()) {
                    val cleanUsername = username.removePrefix("@").trim()
                    sendQuery(
                        TdApi.SetUsername().apply {
                            this.username = cleanUsername
                        },
                    )
                }
                loadCurrentUser()
                withContext(Dispatchers.Main) {
                    onResult(true, null)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message)
                }
            }
        }
    }

    /**
     * C12: set the account's own profile photo from a local
     * file (already copied into the cache by the picker route).
     * isPublic = false sets the main photo, so the existing
     * profile-photo privacy setting still decides who sees it.
     */
    fun setProfilePhoto(
        filePath: String,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val file = java.io.File(filePath)
        if (!file.isFile || file.length() == 0L) {
            onResult(false, "That photo file could not be read")
            return
        }
        scope.launch {
            try {
                sendQuery(
                    TdApi.SetProfilePhoto(
                        TdApi.InputChatPhotoStatic(TdApi.InputFileLocal(filePath)),
                        false,
                    ),
                )
                loadCurrentUser()
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not set the profile photo")
                }
            }
        }
    }

    /**
     * C12: delete the current profile photo by the id TDLib
     * last reported for the account. Refuses when no photo id
     * is known, so it can never delete the wrong thing.
     */
    fun deleteProfilePhoto(onResult: (Boolean, String?) -> Unit) {
        val photoId = _currentUser.value?.profilePhotoId ?: 0L
        if (photoId == 0L) {
            onResult(false, "No profile photo to remove")
            return
        }
        scope.launch {
            try {
                sendQuery(TdApi.DeleteProfilePhoto(photoId))
                loadCurrentUser()
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, e.message ?: "Could not remove the profile photo")
                }
            }
        }
    }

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
    ) {
        if (_authState.value !is AuthState.Ready) {
            onResult(false, "Log in first, then change the number.")
            return
        }
        val settings =
            TdApi.PhoneNumberAuthenticationSettings().apply {
                allowFlashCall = false
                allowMissedCall = false
                isCurrentPhoneNumber = true
                allowSmsRetrieverApi = false
            }
        scope.launch {
            try {
                sendQuery(
                    TdApi.SendPhoneNumberCode(
                        newNumber,
                        settings,
                        TdApi.PhoneNumberCodeTypeChange(),
                    ),
                )
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(
                        false,
                        com.teleflip.app.model.ChangePhonePolicy.plainError(e.message),
                    )
                }
            }
        }
    }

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
    ) {
        if (_authState.value !is AuthState.Ready) {
            onResult(false, "Log in first, then change the number.")
            return
        }
        scope.launch {
            try {
                sendQuery(TdApi.CheckPhoneNumberCode(code))
                loadCurrentUser()
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(
                        false,
                        com.teleflip.app.model.ChangePhonePolicy.plainError(e.message),
                    )
                }
            }
        }
    }

    /** D1: ask Telegram to send a fresh change code. */
    fun resendChangePhoneNumberCode(onResult: (Boolean, String?) -> Unit) {
        if (_authState.value !is AuthState.Ready) {
            onResult(false, "Log in first, then change the number.")
            return
        }
        scope.launch {
            try {
                sendQuery(
                    TdApi.ResendPhoneNumberCode(
                        TdApi.ResendCodeReasonUserRequest(),
                    ),
                )
                withContext(Dispatchers.Main) { onResult(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(
                        false,
                        com.teleflip.app.model.ChangePhonePolicy.plainError(e.message),
                    )
                }
            }
        }
    }

    // =========================================================================
    // Group Administration: Add Member
    // =========================================================================
    fun addChatMember(
        chatId: Long,
        userId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val client = tdClient
        if (client == null) {
            onResult(false, "Not connected")
            return
        }
        val req =
            TdApi.AddChatMember().apply {
                this.chatId = chatId
                this.userId = userId
                this.forwardLimit = 50
            }
        client.send(req) { obj ->
            scope.launch(Dispatchers.Main) {
                if (obj is TdApi.Ok) {
                    onResult(true, null)
                } else if (obj is TdApi.Error) {
                    onResult(false, obj.message)
                } else {
                    onResult(false, "Unable to add member")
                }
            }
        }
    }

    // =========================================================================
    // Active Sessions & Devices Security
    // =========================================================================
    fun loadActiveSessions(onResult: (List<SessionModel>) -> Unit) {
        val client = tdClient
        if (client == null) {
            onResult(emptyList())
            return
        }
        client.send(TdApi.GetActiveSessions()) { obj ->
            if (obj is TdApi.Sessions) {
                val list =
                    obj.sessions.map { s ->
                        val dateStr = formatTime(s.lastActiveDate.toLong() * 1000)
                        SessionModel(
                            id = s.id,
                            isCurrent = s.isCurrent,
                            deviceModel = s.deviceModel,
                            platform = s.platform,
                            systemVersion = s.systemVersion,
                            appName = s.applicationName,
                            appVersion = s.applicationVersion,
                            ip = s.ipAddress,
                            country = s.location,
                            activeDate = dateStr,
                        )
                    }
                scope.launch(Dispatchers.Main) {
                    onResult(list)
                }
            } else {
                scope.launch(Dispatchers.Main) {
                    onResult(emptyList())
                }
            }
        }
    }

    fun terminateAllOtherSessions(onResult: (Boolean, String?) -> Unit) {
        val client = tdClient
        if (client == null) {
            onResult(false, "Not connected")
            return
        }
        client.send(TdApi.TerminateAllOtherSessions()) { obj ->
            scope.launch(Dispatchers.Main) {
                if (obj is TdApi.Ok) {
                    onResult(true, null)
                } else if (obj is TdApi.Error) {
                    onResult(false, obj.message)
                } else {
                    onResult(false, "Failed to terminate sessions")
                }
            }
        }
    }

    fun terminateSession(
        sessionId: Long,
        onResult: (Boolean, String?) -> Unit,
    ) {
        val client = tdClient
        if (client == null) {
            onResult(false, "Not connected")
            return
        }
        client.send(TdApi.TerminateSession(sessionId)) { obj ->
            scope.launch(Dispatchers.Main) {
                if (obj is TdApi.Ok) {
                    onResult(true, null)
                } else if (obj is TdApi.Error) {
                    onResult(false, obj.message)
                } else {
                    onResult(false, "Failed to terminate session")
                }
            }
        }
    }

    // =========================================================================
    // Storage & Media Cache Cleaner
    // =========================================================================
    fun clearMediaCache(
        ttlDays: Int = 0,
        onResult: (Boolean, Long) -> Unit,
    ) {
        scope.launch(Dispatchers.IO) {
            var freedBytes = 0L
            try {
                val cacheDir = context.cacheDir
                cacheDir?.listFiles()?.forEach { file ->
                    // The persistent chat cache lives in this dir too
                    // (bug (b)) and survives a media-cache clear: only
                    // the size cap (or a future explicit clear) drops
                    // it — Settings "Clear cache" must not silently
                    // wipe the chats Joe asked to keep.
                    if (ChatCacheStore.ownsEntry(file.name)) return@forEach
                    freedBytes += file.length()
                    file.deleteRecursively()
                }
                val sdCacheDir = StorageManager.getCacheDirectory(context)
                if (sdCacheDir != cacheDir) {
                    sdCacheDir.listFiles()?.forEach { file ->
                        if (ChatCacheStore.ownsEntry(file.name)) return@forEach
                        freedBytes += file.length()
                        file.deleteRecursively()
                    }
                }
                val extCache = context.externalCacheDir
                extCache?.listFiles()?.forEach { file ->
                    freedBytes += file.length()
                    file.deleteRecursively()
                }
                val client = tdClient
                if (client != null) {
                    val ttlSec =
                        if (ttlDays > 0) {
                            ttlDays * com.teleflip.app.storage.StorageManager.SECONDS_PER_DAY
                        } else {
                            -1
                        }
                    val req =
                        TdApi.OptimizeStorage().apply {
                            this.size = -1L
                            this.ttl = ttlSec
                            this.count = -1
                            this.immunityDelay = -1
                        }
                    client.send(req) {}
                }
                withContext(Dispatchers.Main) {
                    onResult(true, freedBytes)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onResult(false, 0L)
                }
            }
        }
    }

    fun switchStorageLocation(
        newType: com.teleflip.app.storage.StorageLocationType,
        onComplete: (Boolean, String) -> Unit,
    ) {
        if (newType == com.teleflip.app.storage.StorageLocationType.SD_CARD &&
            !com.teleflip.app.storage.StorageManager.isSdCardAvailable(context)
        ) {
            onComplete(false, "Storage location is not available or not mounted")
            return
        }

        if (com.teleflip.app.storage.MediaMigrationWorker.isMigrationRunning) {
            onComplete(false, "Media migration already in progress. Please wait.")
            return
        }

        val currentType = com.teleflip.app.storage.StorageManager.getSelectedStorageType(context)
        val oldDir = com.teleflip.app.storage.StorageManager.getFilesDirectoryForType(context, currentType)
        val newDir = com.teleflip.app.storage.StorageManager.getFilesDirectoryForType(context, newType)

        if (currentType != newType) {
            val success = com.teleflip.app.storage.StorageManager.setSelectedStorageType(context, newType)
            if (!success) {
                onComplete(false, "Storage location is not available or not mounted")
                return
            }
        }

        // Restart TDLib with updated filesDirectory
        val activeClient: Client?
        synchronized(clientLock) {
            activeClient = tdClient
            if (activeClient == null && !isStartingClient) {
                reconnectPending = false
                start()
            } else {
                isClosingClient = true
                reconnectPending = true
                scope.launch(Dispatchers.IO) {
                    try {
                        activeClient?.send(TdApi.Close(), this@TelegramManager)
                    } catch (e: Throwable) {
                        Log.w(tag, "Error closing client for storage switch: ${e.message}")
                        synchronized(clientLock) {
                            isClosingClient = false
                            tdClient = null
                        }
                        start()
                    }
                }
            }
        }

        // Enqueue background migration via WorkManager
        if (oldDir.absolutePath != newDir.absolutePath) {
            com.teleflip.app.storage.MediaMigrationWorker.enqueue(
                context = context,
                sourceDir = oldDir,
                targetDir = newDir,
                targetType = newType,
            )
        }

        val label =
            if (newType == com.teleflip.app.storage.StorageLocationType.SD_CARD) {
                "MicroSD Card"
            } else {
                "Internal Storage"
            }
        onComplete(true, "Storage switched to $label. Background migration started.")
    }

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
    ) {
        if (messageIds.isEmpty()) return
        // Viewing a forum topic reports that source so TDLib
        // clears the topic's unread state, not just the chat's.
        val source =
            if (forumTopicId != 0L) TdApi.MessageSourceForumTopicHistory() else null
        tdClient?.send(TdApi.ViewMessages(chatId, messageIds, source, forceRead), this)
    }

    // =========================================================================
    // Telegram API ToS §1.4 Compliance: Typing indicator & chat actions
    // Typing/recording/upload statuses must be sent and displayed correctly
    // =========================================================================
    fun sendChatAction(
        chatId: Long,
        action: TdApi.ChatAction,
        messageThreadId: Long = 0L,
    ) {
        try {
            val now = chatActionClockMs()
            if (action is TdApi.ChatActionCancel) {
                lastSentChatAction.remove(chatId)
            } else {
                val previous = lastSentChatAction[chatId]
                if (previous != null && previous.first == action.constructor && (now - previous.second) < chatActionThrottleMs) {
                    return
                }
                lastSentChatAction[chatId] = action.constructor to now
            }
            val resolvedThreadId = if (messageThreadId != 0L) messageThreadId else (chatMap[chatId]?.activeTopicId ?: 0L)
            val req =
                TdApi.SendChatAction().apply {
                    this.chatId = chatId
                    if (resolvedThreadId != 0L) {
                        this.topicId = TdApi.MessageTopicForum(resolvedThreadId.toInt())
                    }
                    this.action = action
                }
            tdClient?.send(req, this)
        } catch (e: Exception) {
            Log.w(tag, "sendChatAction failed: ${e.message}")
        }
    }

    fun sendTypingAction(
        chatId: Long,
        messageThreadId: Long = 0L,
    ) {
        sendChatAction(chatId, TdApi.ChatActionTyping(), messageThreadId)
    }

    fun cancelTypingAction(
        chatId: Long,
        messageThreadId: Long = 0L,
    ) {
        sendChatAction(chatId, TdApi.ChatActionCancel(), messageThreadId)
    }

    fun getActiveChatAction(
        chatId: Long,
        messageThreadId: Long = 0L,
    ): String {
        val entries =
            synchronized(chatActionsLock) {
                activeChatActionEntries[chatId]?.values?.toList().orEmpty()
            }
        if (entries.isEmpty()) return ""
        val filtered = filterActionsForTopic(entries, messageThreadId)
        val isGroup = chatMap[chatId]?.chatType == ChatType.GROUP
        return formatActiveChatActions(filtered, isGroup)
    }

    internal fun handleChatActionUpdate(update: TdApi.UpdateChatAction) {
        val sender = update.senderId
        val myUserId = _currentUser.value?.userId
        if (sender is TdApi.MessageSenderUser && myUserId != null && sender.userId == myUserId) {
            return
        }
        val senderKey = chatActionSenderKey(sender) ?: return
        val label = formatChatActionLabel(update.action)
        val newChatLabel: String
        synchronized(chatActionsLock) {
            if (label == null) {
                val perChat = activeChatActionEntries[update.chatId]
                perChat?.remove(senderKey)
                if (perChat != null && perChat.isEmpty()) {
                    activeChatActionEntries.remove(update.chatId)
                }
            } else {
                val perChat = activeChatActionEntries.getOrPut(update.chatId) { LinkedHashMap() }
                val entry =
                    ActivePeerAction(
                        senderKey = senderKey,
                        senderName = resolveChatActionSenderName(sender),
                        label = label,
                        messageThreadId = chatActionTopicThreadId(update.topicId),
                        expiresAtMillis = chatActionClockMs() + chatActionExpiryMs,
                    )
                perChat.remove(senderKey)
                perChat[senderKey] = entry
            }
            newChatLabel = recomputeChatActionLocked(update.chatId)
            scheduleChatActionExpiryLocked(update.chatId)
        }
        publishChatActionLabel(update.chatId, newChatLabel)
    }

    private fun clearChatActionForSender(
        chatId: Long,
        sender: TdApi.MessageSender?,
    ) {
        val senderKey = chatActionSenderKey(sender) ?: return
        val newChatLabel: String
        var changed = false
        synchronized(chatActionsLock) {
            val perChat = activeChatActionEntries[chatId] ?: return
            if (perChat.remove(senderKey) != null) {
                changed = true
                if (perChat.isEmpty()) {
                    activeChatActionEntries.remove(chatId)
                }
                newChatLabel = recomputeChatActionLocked(chatId)
                scheduleChatActionExpiryLocked(chatId)
            } else {
                newChatLabel = ""
            }
        }
        if (changed) {
            publishChatActionLabel(chatId, newChatLabel)
        }
    }

    private fun clearAllChatActions() {
        synchronized(chatActionsLock) {
            chatActionExpiryJobs.values.forEach { it.cancel() }
            chatActionExpiryJobs.clear()
            activeChatActionEntries.clear()
        }
        _chatActions.value = emptyMap()
    }

    private fun resolveChatActionSenderName(sender: TdApi.MessageSender?): String =
        when (sender) {
            is TdApi.MessageSenderUser -> {
                val user = userCache[sender.userId]
                val name = user?.firstName?.trim().orEmpty()
                name.ifBlank { user?.lastName?.trim().orEmpty() }
            }
            is TdApi.MessageSenderChat -> chatMap[sender.chatId]?.title?.trim().orEmpty()
            else -> ""
        }

    private fun recomputeChatActionLocked(chatId: Long): String {
        val entries = activeChatActionEntries[chatId]?.values.orEmpty()
        if (entries.isEmpty()) return ""
        val isGroup = chatMap[chatId]?.chatType == ChatType.GROUP
        return formatActiveChatActions(entries, isGroup)
    }

    private fun scheduleChatActionExpiryLocked(chatId: Long) {
        chatActionExpiryJobs.remove(chatId)?.cancel()
        val nextExpiry = activeChatActionEntries[chatId]?.values?.minOfOrNull { it.expiresAtMillis } ?: return
        val delayMs = (nextExpiry - chatActionClockMs()).coerceAtLeast(1L)
        chatActionExpiryJobs[chatId] =
            scope.launch {
                delay(delayMs)
                pruneExpiredChatActions(chatId)
            }
    }

    private fun pruneExpiredChatActions(chatId: Long) {
        val now = chatActionClockMs()
        val newChatLabel: String
        synchronized(chatActionsLock) {
            val perChat = activeChatActionEntries[chatId] ?: return
            val iterator = perChat.values.iterator()
            while (iterator.hasNext()) {
                if (iterator.next().expiresAtMillis <= now) {
                    iterator.remove()
                }
            }
            if (perChat.isEmpty()) {
                activeChatActionEntries.remove(chatId)
            }
            newChatLabel = recomputeChatActionLocked(chatId)
            scheduleChatActionExpiryLocked(chatId)
        }
        publishChatActionLabel(chatId, newChatLabel)
    }

    private fun publishChatActionLabel(
        chatId: Long,
        label: String,
    ) {
        val currentMap = _chatActions.value
        val previous = currentMap[chatId].orEmpty()
        if (previous != label) {
            val updated = currentMap.toMutableMap()
            if (label.isEmpty()) {
                updated.remove(chatId)
            } else {
                updated[chatId] = label
            }
            _chatActions.value = updated
        }
        var chatListChanged = false
        synchronized(chatMap) {
            val existing = chatMap[chatId]
            if (existing != null && existing.activeChatAction != label) {
                chatMap[chatId] = existing.copy(activeChatAction = label)
                chatListChanged = true
            }
        }
        if (chatListChanged) {
            _chats.value = synchronized(chatMap) { chatMap.values.toList() }
        }
    }

    // =========================================================================
    // Telegram API ToS §3.3 Compliance: Sponsored messages
    // If channel content is shown, official sponsored messages must be included
    // =========================================================================
    fun loadSponsoredMessages(chatId: Long) {
        try {
            tdClient?.send(TdApi.GetChatSponsoredMessages(chatId), this)
        } catch (e: Exception) {
            Log.w(tag, "Sponsored messages not available in this TDLib version: ${e.message}")
        }
    }

    fun getUserPhoneNumber(userId: Long): String? = userPhoneCache[userId]

    fun getDirectChatUserId(chatId: Long): Long? = chatIdToUserId[chatId] ?: if (chatId > 0) chatId else null

    fun forwardMessage(
        fromChatId: Long,
        toChatId: Long,
        messageId: Long,
        sendCopy: Boolean = false,
        removeCaption: Boolean = false,
        onComplete: ((Boolean) -> Unit)? = null,
    ) {
        val client = tdClient
        if (client == null) {
            onComplete?.invoke(false)
            return
        }

        try {
            val req =
                TdApi.ForwardMessages().apply {
                    this.chatId = toChatId
                    this.fromChatId = fromChatId
                    this.messageIds = longArrayOf(messageId)
                    this.sendCopy = sendCopy
                    this.removeCaption = removeCaption
                }
            client.send(req) { result ->
                val success = result is TdApi.Messages
                scope.launch(Dispatchers.Main) {
                    onComplete?.invoke(success)
                }
            }
        } catch (e: Exception) {
            Log.e(tag, "Failed to forward message: ${e.message}")
            onComplete?.invoke(false)
        }
    }

    fun downloadFilePriority(fileId: Int) {
        if (fileId <= 0) return
        requestFileDownload(fileId)
    }

    /**
     * Pause or resume one download (B8 download manager). Pausing
     * keeps the partial file and the pending-download record, so
     * resume continues where it stopped; the progress row stays
     * visible, marked paused. No-op without a TDLib client.
     */
    fun setDownloadPaused(
        fileId: Int,
        paused: Boolean,
    ) {
        if (fileId <= 0) return
        val client = tdClient ?: return
        if (!paused) {
            // Resume re-issues the download as well as unpausing:
            // requestFileDownload clears the paused mark, sends
            // ToggleDownloadIsPaused(false), then DownloadFile, so
            // the transfer restarts even if TDLib wants a fresh
            // request after a pause.
            _downloadProgress.update { current ->
                val entry = current[fileId] ?: return@update current
                current + (fileId to entry.copy(isPaused = false))
            }
            requestFileDownload(fileId)
            return
        }
        pausedDownloadIds.add(fileId)
        _downloadProgress.update { current ->
            val entry = current[fileId] ?: return@update current
            current + (fileId to entry.copy(isPaused = true))
        }
        try {
            client.send(TdApi.ToggleDownloadIsPaused(fileId, true)) { result ->
                if (result is TdApi.Error) {
                    pausedDownloadIds.remove(fileId)
                    _downloadProgress.update { current ->
                        val entry = current[fileId] ?: return@update current
                        current + (fileId to entry.copy(isPaused = false))
                    }
                    reportOperationError("Could not pause download: ${result.message}")
                }
            }
        } catch (e: Exception) {
            reportOperationError(e.message ?: "Could not pause download")
        }
    }

    /**
     * Cancel one download (B8 download manager): TDLib stops it,
     * the pending record is cleared so it is not resumed on the
     * next start, and anyone waiting on the file is released.
     */
    fun cancelDownload(fileId: Int) {
        if (fileId <= 0) return
        pausedDownloadIds.remove(fileId)
        clearPendingDownload(fileId)
        downloadProgressSizes.remove(fileId)
        removeDownloadProgress(fileId)
        fileDownloadWaiters.remove(fileId)?.forEach { it.complete(null) }
        val client = tdClient ?: return
        try {
            client.send(TdApi.CancelDownloadFile(fileId, false)) { result ->
                if (result is TdApi.Error) {
                    reportOperationError("Could not cancel download: ${result.message}")
                }
            }
        } catch (e: Exception) {
            reportOperationError(e.message ?: "Could not cancel download")
        }
    }

    /** Cancel every download the manager is tracking (B8). */
    fun cancelAllDownloads() {
        val ids = _downloadProgress.value.keys + pausedDownloadIds
        ids.forEach { cancelDownload(it) }
    }

    private fun readPendingDownloadIds(): Set<Int> {
        val raw = prefs.getStringSet(prefPendingDownloadsKey, emptySet()) ?: return emptySet()
        return raw.mapNotNull { it.toIntOrNull() }.toSet()
    }

    private fun recordPendingDownload(fileId: Int) {
        if (fileId <= 0) return
        val current = prefs.getStringSet(prefPendingDownloadsKey, emptySet())?.toMutableSet() ?: mutableSetOf()
        current.add(fileId.toString())
        val trimmed =
            if (current.size > maxPendingDownloads) {
                val live = fileDownloadWaiters.keys.map { it.toString() }.toSet()
                (live + fileId.toString()).take(maxPendingDownloads).toSet()
            } else {
                current
            }
        prefs.edit().putStringSet(prefPendingDownloadsKey, trimmed).apply()
    }

    private fun clearPendingDownload(fileId: Int) {
        val current = prefs.getStringSet(prefPendingDownloadsKey, emptySet()) ?: return
        if (!current.contains(fileId.toString())) return
        val updated = current.toMutableSet().apply { remove(fileId.toString()) }
        prefs.edit().putStringSet(prefPendingDownloadsKey, updated).apply()
    }

    /**
     * Re-issues downloads that were in flight when the process died or TDLib closed.
     * TDLib keeps the partial file under its filesDirectory and resumes from it on a
     * re-issued DownloadFile, so this needs re-issue, not offset math. Runs once per
     * AuthorizationStateReady — never on reconnect — and skips ids that are already
     * complete or gone server-side.
     */
    @androidx.annotation.VisibleForTesting
    internal suspend fun resumePendingDownloads() {
        val pending = readPendingDownloadIds()
        if (pending.isEmpty()) return
        for (fileId in pending) {
            if (fileId <= 0) {
                clearPendingDownload(fileId)
                continue
            }
            val current =
                try {
                    sendQuery(TdApi.GetFile(fileId)) as? TdApi.File
                } catch (e: Exception) {
                    null
                }
            if (current == null) {
                clearPendingDownload(fileId)
                continue
            }
            if (localFilePath(current) != null) {
                clearPendingDownload(fileId)
                continue
            }
            requestFileDownload(fileId, 1)
        }
    }

    private val avatarDownloadsInFlight =
        java.util.concurrent.ConcurrentHashMap
            .newKeySet<Int>()

    private fun requestFileDownload(
        fileId: Int,
        priority: Int = 32,
        recordPending: Boolean = true,
    ) {
        val client = tdClient
        if (client == null) {
            reportOperationError("Cannot download media: TDLib is not initialized")
            fileDownloadWaiters.remove(fileId)?.forEach { it.complete(null) }
            return
        }
        if (recordPending) recordPendingDownload(fileId)
        if (pausedDownloadIds.remove(fileId)) {
            try {
                client.send(TdApi.ToggleDownloadIsPaused(fileId, false)) { }
            } catch (_: Exception) {
                // The DownloadFile below still re-issues the request.
            }
        }
        try {
            client.send(TdApi.DownloadFile(fileId, priority, 0, 0, false)) { result ->
                when (result) {
                    is TdApi.File -> handleFileUpdate(result)
                    is TdApi.Error -> {
                        avatarDownloadsInFlight.remove(fileId)
                        clearPendingDownload(fileId)
                        downloadProgressSizes.remove(fileId)
                        removeDownloadProgress(fileId)
                        fileDownloadWaiters.remove(fileId)?.forEach { it.complete(null) }
                        reportOperationError("Media download failed: ${result.message}")
                    }
                }
            }
        } catch (e: Exception) {
            clearPendingDownload(fileId)
            downloadProgressSizes.remove(fileId)
            removeDownloadProgress(fileId)
            fileDownloadWaiters.remove(fileId)?.forEach { it.complete(null) }
            reportOperationError(e.message ?: "Media download failed")
        }
    }

    fun initiateTelegramCall(
        userId: Long,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val userName =
            userCache[userId]?.let { u ->
                if (!u.lastName.isNullOrBlank()) "${u.firstName} ${u.lastName}" else u.firstName
            } ?: chatMap[userId]?.title ?: "Telegram Call"

        val client = tdClient
        if (client == null) {
            onResult?.invoke(false, "TDLib client is not available")
            return
        }
        if (hasOngoingCall) {
            onResult?.invoke(false, "Another call is already active")
            return
        }
        try {
            prepareCallAudio()
            callRequestPending = true
            cancelCallRequest = false
            val protocol = callTransport.protocol()
            val req = TdApi.CreateCall(userId, protocol, false)
            client.send(req) { result ->
                scope.launch(Dispatchers.Main) {
                    callRequestPending = false
                    if (result is TdApi.CallId) {
                        if (cancelCallRequest) {
                            client.send(TdApi.DiscardCall(result.id, false, "", 0, false, 0L)) { }
                            stopPreparedCallAudio()
                            onResult?.invoke(false, "Call canceled")
                            return@launch
                        }
                        if (_activeCall.value?.callId != result.id) {
                            _activeCall.value =
                                ActiveCall(
                                    callId = result.id,
                                    userId = userId,
                                    userName = userName,
                                    isOutgoing = true,
                                    state = CallState.PENDING,
                                    durationSec = 0,
                                )
                        }
                        callTonePlayer.startDialTone()
                        onResult?.invoke(true, "Call initiated (ID: ${result.id})")
                    } else if (result is TdApi.Error) {
                        stopPreparedCallAudio()
                        onResult?.invoke(false, result.message)
                    } else {
                        stopPreparedCallAudio()
                        onResult?.invoke(false, "Call initiation returned unexpected result")
                    }
                }
            }
        } catch (e: Throwable) {
            callRequestPending = false
            if (_activeCall.value == null) stopPreparedCallAudio()
            Log.e(tag, "Failed to create call: ${e.message}")
            onResult?.invoke(false, e.message)
        }
    }

    fun acceptCall(
        callId: Int,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val client = tdClient
        if (client == null) {
            onResult?.invoke(false, "TDLib client is not available")
            return
        }
        if (acceptingCallId == callId) {
            onResult?.invoke(true, "Call acceptance is already in progress")
            return
        }
        if (_activeCall.value?.callId != callId || _activeCall.value?.state != CallState.PENDING) {
            onResult?.invoke(false, "This call is no longer available")
            return
        }
        val protocol =
            try {
                prepareCallAudio()
                callTransport.protocol()
            } catch (error: Throwable) {
                runCatching { callAudio.stop() }
                onResult?.invoke(false, error.message)
                reportOperationError(error.message ?: "Unable to start call audio")
                return
            }
        val req =
            TdApi.AcceptCall().apply {
                this.callId = callId
                this.protocol = protocol
            }
        acceptingCallId = callId
        client.send(req) { result ->
            scope.launch(Dispatchers.Main) {
                if (_activeCall.value?.callId != callId) return@launch
                if (result is TdApi.Ok) {
                    _activeCall.update { if (it?.callId == callId && it.state == CallState.PENDING) it.copy(state = CallState.EXCHANGING_KEYS) else it }
                    onResult?.invoke(true, "Call accepted")
                } else if (result is TdApi.Error) {
                    releaseCallAudio(callId)
                    onResult?.invoke(false, result.message)
                } else {
                    releaseCallAudio(callId)
                    onResult?.invoke(false, "Failed to accept call")
                }
            }
        }
    }

    fun endCurrentCall() {
        callTonePlayer.stop()
        val call = _activeCall.value
        if (call != null) {
            discardCall(call.callId, call.durationSec)
        } else if (callRequestPending) {
            cancelCallRequest = true
            stopPreparedCallAudio()
        }
    }

    fun stopDialTone() {
        callTonePlayer.stop()
    }

    fun discardCall(
        callId: Int,
        durationSec: Int = 0,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        if (_activeCall.value?.callId == callId && _activeCall.value?.state in setOf(CallState.HANGING_UP, CallState.DISCARDED, CallState.ERROR)) {
            onResult?.invoke(true, "Call is already ending")
            return
        }
        val client = tdClient
        if (_activeCall.value?.callId != callId) {
            onResult?.invoke(false, "This call is no longer active")
            return
        }
        if (client == null) {
            releaseCallAudio(callId)
            _activeCall.update { if (it?.callId == callId) it.copy(state = CallState.DISCARDED) else it }
            onResult?.invoke(false, "TDLib is not initialized")
            return
        }
        releaseCallAudio(callId)
        _activeCall.update { if (it?.callId == callId) it.copy(state = CallState.HANGING_UP) else it }
        val req =
            TdApi.DiscardCall().apply {
                this.callId = callId
                this.isDisconnected = false
                this.inviteLink = ""
                this.duration = durationSec
                this.isVideo = _activeCall.value?.isVideo ?: false
                this.connectionId = 0L
            }
        client.send(req) { result ->
            scope.launch(Dispatchers.Main) {
                if (result is TdApi.Ok) {
                    _activeCall.update { if (it?.callId == callId) it.copy(state = CallState.DISCARDED) else it }
                    scope.launch {
                        delay(1200L)
                        if (_activeCall.value?.callId == callId) _activeCall.value = null
                    }
                    onResult?.invoke(true, "Call discarded")
                } else if (result is TdApi.Error) {
                    _activeCall.update { if (it?.callId == callId) it.copy(state = CallState.ERROR) else it }
                    reportOperationError(result.message)
                    onResult?.invoke(false, result.message)
                }
            }
        }
    }

    fun updateCallAudioState(
        isMuted: Boolean? = null,
        isSpeakerOn: Boolean? = null,
    ) {
        val curr = _activeCall.value ?: return
        try {
            if (isSpeakerOn != null) callAudio.speaker(isSpeakerOn)
            if (isMuted != null && callTransportDelegate.isInitialized()) {
                scope.launch(callDispatcher) {
                    try {
                        callTransport.setMuted(curr.callId, isMuted)
                    } catch (error: Throwable) {
                        failCall(curr.callId, error.message ?: "Unable to mute call")
                    }
                }
            }
        } catch (error: Exception) {
            reportOperationError(error.message ?: "Unable to change audio output")
            return
        }
        _activeCall.value =
            curr.copy(
                isMuted = isMuted ?: curr.isMuted,
                isSpeakerOn = isSpeakerOn ?: curr.isSpeakerOn,
            )
    }

    fun updateCallDuration(durationSec: Int) {
        val curr = _activeCall.value ?: return
        _activeCall.value = curr.copy(durationSec = durationSec)
    }

    fun handleCallUpdate(call: TdApi.Call) {
        val previous = _activeCall.value
        val terminalUpdate = call.state is TdApi.CallStateDiscarded || call.state is TdApi.CallStateError
        if (previous?.callId == call.id && (previous.state == CallState.ERROR || previous.state == CallState.DISCARDED || previous.state == CallState.HANGING_UP) && !terminalUpdate) return
        if (callRequestPending && !call.isOutgoing) {
            tdClient?.send(TdApi.DiscardCall(call.id, false, "", 0, call.isVideo, 0L)) { }
            return
        }
        if (previous != null && previous.callId != call.id && previous.state != CallState.ERROR && previous.state != CallState.DISCARDED) {
            tdClient?.send(TdApi.DiscardCall(call.id, false, "", 0, call.isVideo, 0L)) { }
            return
        }
        val state =
            when (call.state.constructor) {
                TdApi.CallStatePending.CONSTRUCTOR -> CallState.PENDING
                TdApi.CallStateExchangingKeys.CONSTRUCTOR -> CallState.EXCHANGING_KEYS
                TdApi.CallStateReady.CONSTRUCTOR -> if (_activeCall.value?.callId == call.id && _activeCall.value?.state == CallState.READY) CallState.READY else CallState.CONNECTING
                TdApi.CallStateHangingUp.CONSTRUCTOR -> CallState.HANGING_UP
                TdApi.CallStateDiscarded.CONSTRUCTOR -> CallState.DISCARDED
                TdApi.CallStateError.CONSTRUCTOR -> CallState.ERROR
                else -> CallState.PENDING
            }

        val userName =
            userCache[call.userId]?.let { u ->
                if (!u.lastName.isNullOrBlank()) "${u.firstName} ${u.lastName}" else u.firstName
            } ?: chatMap[call.userId]?.title ?: "Telegram Call"

        val existing = _activeCall.value?.takeIf { it.callId == call.id }
        val updated =
            ActiveCall(
                callId = call.id,
                userId = call.userId,
                userName = userName,
                isOutgoing = call.isOutgoing,
                state = state,
                durationSec = existing?.durationSec ?: 0,
                verificationEmojis = (call.state as? TdApi.CallStateReady)?.emojis?.toList() ?: existing?.verificationEmojis.orEmpty(),
                isMuted = existing?.isMuted ?: false,
                isSpeakerOn = existing?.isSpeakerOn ?: false,
                isVideo = call.isVideo,
            )
        _activeCall.value = updated
        if (call.isOutgoing) {
            if ((state == CallState.PENDING || state == CallState.EXCHANGING_KEYS) && call.state !is TdApi.CallStateReady) {
                callTonePlayer.startDialTone()
            } else {
                callTonePlayer.stop()
                if ((state == CallState.DISCARDED || state == CallState.ERROR) &&
                    (existing?.state == CallState.PENDING || existing?.state == CallState.EXCHANGING_KEYS || existing?.state == CallState.CONNECTING)
                ) {
                    callTonePlayer.playBusyTone()
                }
            }
        } else {
            if (state == CallState.PENDING) {
                callTonePlayer.startRingtone()
            } else {
                callTonePlayer.stop()
            }
        }
        if (state != CallState.PENDING) {
            runCatching { (context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager)?.cancel(900000 + call.id) }
        }
        if (call.state is TdApi.CallStateReady) {
            scope.launch(callDispatcher) {
                try {
                    val current = _activeCall.value
                    if (current?.callId != call.id || current.state == CallState.ERROR || current.state == CallState.DISCARDED || current.state == CallState.HANGING_UP) return@launch
                    callTransport.select(call.id)
                    (call.state as? TdApi.CallStateReady)?.let { ready ->
                        callTransport.setMuted(call.id, current.isMuted)
                        callTransport.start(call.id, call.isOutgoing, ready)
                    }
                } catch (error: Throwable) {
                    failCall(call.id, error.message ?: "Unable to start call transport")
                }
            }
        } else if (state == CallState.DISCARDED || state == CallState.ERROR || state == CallState.HANGING_UP) {
            releaseCallAudio(call.id)
        }
        if (!call.isOutgoing && state == CallState.PENDING && backgroundPushEnabled) {
            NotificationHelper.showIncomingCallNotification(context, call.id, userName, call.isVideo)
        }

        val discardedReason = (call.state as? TdApi.CallStateDiscarded)?.reason
        if (!call.isOutgoing && discardedReason is TdApi.CallDiscardReasonMissed && missedNotifiedCallIds.add(call.id)) {
            _missedCallCount.value += 1
            NotificationHelper.showMissedCallNotification(context, call.id, userName, call.isVideo)
        }

        if (state == CallState.DISCARDED || state == CallState.ERROR) {
            scope.launch {
                delay(1500L)
                if (_activeCall.value?.callId == call.id) {
                    _activeCall.value = null
                }
            }
        }
    }

    fun searchCallMessages(
        offset: String = "",
        limit: Int = 30,
        onlyMissed: Boolean = false,
        onResult: (CallLogPage?, String?) -> Unit,
    ) {
        val client = tdClient
        if (client == null) {
            scope.launch(Dispatchers.Main) {
                onResult(null, "Not connected to Telegram")
            }
            return
        }
        client.send(TdApi.SearchCallMessages(offset, limit, onlyMissed)) { result ->
            when (result) {
                is TdApi.FoundMessages -> {
                    val entries = result.messages?.mapNotNull { mapCallLogMessage(it) }.orEmpty()
                    val page =
                        CallLogPage(
                            entries = entries,
                            nextOffset = result.nextOffset.orEmpty(),
                            totalCount = result.totalCount,
                        )
                    scope.launch(Dispatchers.Main) { onResult(page, null) }
                }
                is TdApi.Error -> {
                    scope.launch(Dispatchers.Main) { onResult(null, result.message) }
                }
                else -> {
                    scope.launch(Dispatchers.Main) { onResult(null, "Unexpected call history response") }
                }
            }
        }
    }

    private fun mapCallLogMessage(msg: TdApi.Message): CallLogEntry? {
        val call = msg.content as? TdApi.MessageCall ?: return null
        val chat = chatMap[msg.chatId]
        val userId = getDirectChatUserId(msg.chatId) ?: msg.chatId
        val user = userCache[userId]
        val peerName =
            chat?.title?.takeIf { it.isNotBlank() }
                ?: user?.let { u ->
                    if (!u.lastName.isNullOrBlank()) "${u.firstName} ${u.lastName}" else u.firstName
                }?.takeIf { it.isNotBlank() }
                ?: "Chat #${msg.chatId}"
        val avatarLetters =
            chat?.avatarLetters?.takeIf { it.isNotBlank() }
                ?: peerName.split(" ").mapNotNull { it.firstOrNull()?.uppercaseChar() }.take(2).joinToString("").ifBlank { "TG" }
        val outcome = CallLabels.outcomeFor(msg.isOutgoing, call.discardReason, call.duration)
        val dateMillis = msg.date.toLong() * 1000L
        return CallLogEntry(
            messageId = msg.id,
            chatId = msg.chatId,
            userId = userId,
            peerName = peerName,
            avatarLetters = avatarLetters,
            avatarFilePath = chat?.avatarPath,
            isOutgoing = msg.isOutgoing,
            isVideo = call.isVideo,
            outcome = outcome,
            durationSec = call.duration,
            dateSec = msg.date,
            timeLabel = formatTime(dateMillis),
        )
    }

    fun loadChatProfile(
        chatId: Long,
        onResult: (ChatProfile) -> Unit,
    ) {
        val chatModel = chatMap[chatId]

        scope.launch {
            try {
                val chatObj =
                    withTimeoutOrNull(4000L) {
                        sendQuery(TdApi.GetChat(chatId))
                    } as? TdApi.Chat

                val title = chatObj?.title ?: chatModel?.title ?: "Chat"
                val chatType = chatModel?.chatType ?: ChatType.DIRECT
                val avatarPath = chatModel?.avatarPath
                val avatarLetters = chatModel?.avatarLetters ?: "TG"
                val isPremium = chatModel?.isPremium ?: false
                val isMuted =
                    chatObj?.notificationSettings?.let {
                        isNotificationSettingsMuted(it, chatType)
                    } ?: isChatMuted(chatId)

                var username = ""
                var phone = ""
                var bio = ""
                var memberCount = 0
                var statusText = ""

                if (chatObj?.type is TdApi.ChatTypePrivate) {
                    val userId = (chatObj.type as TdApi.ChatTypePrivate).userId
                    val userObj =
                        withTimeoutOrNull(3000L) {
                            sendQuery(TdApi.GetUser(userId))
                        } as? TdApi.User
                    val fullInfo =
                        withTimeoutOrNull(3000L) {
                            sendQuery(TdApi.GetUserFullInfo(userId))
                        } as? TdApi.UserFullInfo

                    if (userObj != null) {
                        username = userObj.usernames?.activeUsernames?.firstOrNull()?.let { "@$it" } ?: ""
                        phone = userObj.phoneNumber ?: ""
                        statusText = userStatusText(userObj.status, is24Hour = is24HourClock())
                    }
                    bio = fullInfo?.bio?.text ?: ""
                } else if (chatObj?.type is TdApi.ChatTypeBasicGroup) {
                    val basicGroupId = (chatObj.type as TdApi.ChatTypeBasicGroup).basicGroupId
                    val groupFull =
                        withTimeoutOrNull(3000L) {
                            sendQuery(TdApi.GetBasicGroupFullInfo(basicGroupId))
                        } as? TdApi.BasicGroupFullInfo
                    bio = groupFull?.description ?: ""
                    memberCount = groupFull?.members?.size ?: 0
                    statusText = "$memberCount members"
                } else if (chatObj?.type is TdApi.ChatTypeSupergroup) {
                    val supergroupId = (chatObj.type as TdApi.ChatTypeSupergroup).supergroupId
                    supergroupToChatIdMap[supergroupId] = chatId
                    val supergroupFull =
                        withTimeoutOrNull(3000L) {
                            sendQuery(TdApi.GetSupergroupFullInfo(supergroupId))
                        } as? TdApi.SupergroupFullInfo
                    bio = supergroupFull?.description ?: ""
                    memberCount = supergroupFull?.memberCount ?: 0
                    statusText = if (chatType == ChatType.CHANNEL) "$memberCount subscribers" else "$memberCount members"
                    if (!supergroupFull?.inviteLink?.inviteLink.isNullOrBlank()) {
                        username = supergroupFull?.inviteLink?.inviteLink ?: ""
                    }
                    if (supergroupFull != null) {
                        updateSlowModeStateFromSupergroupInfo(
                            chatId = chatId,
                            delaySeconds = supergroupFull.slowModeDelay,
                            expiresInSeconds = supergroupFull.slowModeDelayExpiresIn,
                        )
                    }
                }

                val membersList =
                    if (chatType == ChatType.GROUP || chatType == ChatType.CHANNEL) {
                        getGroupMembers(chatId)
                    } else {
                        emptyList()
                    }
                val profile =
                    ChatProfile(
                        chatId = chatId,
                        title = title,
                        chatType = chatType,
                        avatarPath = avatarPath,
                        avatarLetters = avatarLetters,
                        statusText = statusText,
                        username = username,
                        phoneNumber = phone,
                        bio = bio,
                        memberCount = if (memberCount > 0) memberCount else membersList.size,
                        isMuted = isMuted,
                        isPremium = isPremium,
                        isForum = chatModel?.isForum ?: false,
                        isSecretChat = chatModel?.isSecretChat ?: false,
                        selfDestructTimerSec = chatModel?.selfDestructTimerSec ?: 0,
                        members = membersList,
                        slowModeDelay =
                            (chatObj?.type as? TdApi.ChatTypeSupergroup)?.let {
                                _slowModeStates.value[chatId]?.delaySeconds ?: 0
                            } ?: 0,
                        slowModeDelayExpiresIn =
                            (chatObj?.type as? TdApi.ChatTypeSupergroup)?.let {
                                _slowModeStates.value[chatId]?.remainingSeconds()?.toDouble() ?: 0.0
                            } ?: 0.0,
                    )

                try {
                    withContext(Dispatchers.Main) {
                        onResult(profile)
                    }
                } catch (e: Throwable) {
                    onResult(profile)
                }
            } catch (e: Exception) {
                Log.e(tag, "Failed to load chat profile: ${e.message}")
                val fallbackType = chatModel?.chatType ?: ChatType.DIRECT
                val fallbackMembers =
                    if (fallbackType == ChatType.GROUP || fallbackType == ChatType.CHANNEL) {
                        getGroupMembers(chatId)
                    } else {
                        emptyList()
                    }
                val fallback =
                    ChatProfile(
                        chatId = chatId,
                        title = chatModel?.title ?: "Chat",
                        chatType = fallbackType,
                        avatarPath = chatModel?.avatarPath,
                        avatarLetters = chatModel?.avatarLetters ?: "TG",
                        statusText = "Details unavailable",
                        isPremium = chatModel?.isPremium ?: false,
                        isForum = chatModel?.isForum ?: false,
                        isSecretChat = chatModel?.isSecretChat ?: false,
                        selfDestructTimerSec = chatModel?.selfDestructTimerSec ?: 0,
                        members = fallbackMembers,
                    )
                try {
                    withContext(Dispatchers.Main) {
                        onResult(fallback)
                    }
                } catch (e: Throwable) {
                    onResult(fallback)
                }
            }
        }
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
        synchronized(chatMap) {
            val existing = chatMap[chatId]
            if (existing != null) {
                chatMap[chatId] = existing.copy(isMuted = isMuted)
            }
        }
        _chats.value = synchronized(chatMap) { chatMap.values.toList() }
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
        _chats.value = synchronized(chatMap) { chatMap.values.toList() }
    }

    fun loadScopeNotificationSettings() {
        val client = tdClient ?: return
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

    fun setNetworkType(type: TdApi.NetworkType) {
        tdClient?.send(TdApi.SetNetworkType(type)) { /* no-op */ }
    }

    fun toggleChatMute(
        chatId: Long,
        currentMuted: Boolean,
        onResult: ((Boolean) -> Unit)? = null,
    ) {
        val client = tdClient
        if (client == null) {
            onResult?.invoke(currentMuted)
            return
        }
        val newMuted = !currentMuted
        val muteFor = if (newMuted) DEFAULT_MUTE_DURATION_SECONDS else 0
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
        val client = tdClient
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
        _chats.value = synchronized(chatMap) { chatMap.values.toList() }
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
                    _chats.value = synchronized(chatMap) { chatMap.values.toList() }
                    onResult?.invoke(revertedMuted)
                }
            } else {
                scope.launch(Dispatchers.Main) {
                    onResult?.invoke(isMuted)
                }
            }
        }
    }

    // =========================================================================
    // Blocked Users Management
    // =========================================================================
    fun loadBlockedUsers(onResult: (List<ContactModel>) -> Unit) {
        val client = tdClient
        if (client == null) {
            onResult(emptyList())
            return
        }
        val req = TdApi.GetBlockedMessageSenders(TdApi.BlockListMain(), 0, 100)
        client.send(req) { obj ->
            if (obj is TdApi.MessageSenders) {
                val userIds =
                    obj.senders.mapNotNull { sender ->
                        if (sender is TdApi.MessageSenderUser) sender.userId else null
                    }
                if (userIds.isEmpty()) {
                    scope.launch(Dispatchers.Main) { onResult(emptyList()) }
                    return@send
                }
                val blockedList = mutableListOf<ContactModel>()
                val latch = java.util.concurrent.atomic.AtomicInteger(userIds.size)
                for (uid in userIds) {
                    client.send(TdApi.GetUser(uid)) { uObj ->
                        if (uObj is TdApi.User) {
                            blockedList.add(
                                ContactModel(
                                    userId = uObj.id,
                                    firstName = uObj.firstName,
                                    lastName = uObj.lastName,
                                    phoneNumber = uObj.phoneNumber,
                                    username = uObj.usernames?.activeUsernames?.firstOrNull() ?: "",
                                    isOnline = false,
                                ),
                            )
                        }
                        if (latch.decrementAndGet() == 0) {
                            scope.launch(Dispatchers.Main) { onResult(blockedList) }
                        }
                    }
                }
            } else {
                scope.launch(Dispatchers.Main) { onResult(emptyList()) }
            }
        }
    }

    fun blockUser(
        userId: Long,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val client = tdClient
        if (client == null) {
            onResult?.invoke(false, "Not connected")
            return
        }
        val req = TdApi.SetMessageSenderBlockList(TdApi.MessageSenderUser(userId), TdApi.BlockListMain())
        client.send(req) { obj ->
            scope.launch(Dispatchers.Main) {
                if (obj is TdApi.Ok) {
                    onResult?.invoke(true, null)
                } else if (obj is TdApi.Error) {
                    onResult?.invoke(false, obj.message)
                } else {
                    onResult?.invoke(false, "Failed to block user")
                }
            }
        }
    }

    fun unblockUser(
        userId: Long,
        onResult: ((Boolean, String?) -> Unit)? = null,
    ) {
        val client = tdClient
        if (client == null) {
            onResult?.invoke(false, "Not connected")
            return
        }
        val req = TdApi.SetMessageSenderBlockList(TdApi.MessageSenderUser(userId), null)
        client.send(req) { obj ->
            scope.launch(Dispatchers.Main) {
                if (obj is TdApi.Ok) {
                    onResult?.invoke(true, null)
                } else if (obj is TdApi.Error) {
                    onResult?.invoke(false, obj.message)
                } else {
                    onResult?.invoke(false, "Failed to unblock user")
                }
            }
        }
    }

    private fun clearCallSession() {
        cancelCallRequest = true
        callRequestPending = false
        _activeCall.value?.let { releaseCallAudio(it.callId) }
        if (callAudioPrepared) stopPreparedCallAudio()
        _activeCall.value = null
        paidMediaQuotes.clear()
    }

    fun logOut() {
        clearCallSession()
        // B12 slice 2: the slot keeps its (now signed-out)
        // database, but its account-list name goes with the login.
        com.teleflip.app.storage.AccountSlots.clearLabel(
            context,
            com.teleflip.app.storage.AccountSlots.activeSlot(context),
        )
        _currentUser.value = null
        clearAllChatActions()
        lastSentChatAction.clear()
        synchronized(clientLock) {
            reconnectPending = false
        }
        tdClient?.send(TdApi.LogOut(), this)
    }

    fun close() {
        clearCallSession()
        val client: Client?
        synchronized(clientLock) {
            reconnectPending = false
            client = tdClient
            if (client == null || isClosingClient) return
            isClosingClient = true
        }
        scope.launch(Dispatchers.IO) {
            try {
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "Closing TDLib client gracefully...")
                client?.send(TdApi.Close(), this@TelegramManager)
            } catch (e: Throwable) {
                com.teleflip.app.report.AdbReporter.reportWarning(tag, "Error during native close: ${e.message}")
            }
        }
    }

    override fun onResult(obj: TdApi.Object?) {
        if (obj == null) return

        when (obj.constructor) {
            TdApi.UpdateSupergroup.CONSTRUCTOR -> {
                applySupergroupForumState((obj as TdApi.UpdateSupergroup).supergroup)
            }
            TdApi.Supergroup.CONSTRUCTOR -> {
                applySupergroupForumState(obj as TdApi.Supergroup)
            }
            TdApi.UpdateSupergroupFullInfo.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateSupergroupFullInfo
                val fullInfo = update.supergroupFullInfo
                if (fullInfo != null) {
                    val chatId = getChatIdForSupergroup(update.supergroupId)
                    if (chatId != 0L) {
                        updateSlowModeStateFromSupergroupInfo(
                            chatId = chatId,
                            delaySeconds = fullInfo.slowModeDelay,
                            expiresInSeconds = fullInfo.slowModeDelayExpiresIn,
                        )
                    }
                }
            }
            TdApi.UpdateForumTopicInfo.CONSTRUCTOR -> {
                applyForumTopicInfo((obj as TdApi.UpdateForumTopicInfo).info)
            }
            TdApi.UpdateForumTopic.CONSTRUCTOR -> {
                applyForumTopicPin(obj as TdApi.UpdateForumTopic)
            }
            TdApi.UpdateChatIsMarkedAsUnread.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateChatIsMarkedAsUnread
                synchronized(pendingChats) { pendingChats[update.chatId]?.let { pendingChats[update.chatId] = it.copy(isMarkedUnread = update.isMarkedAsUnread) } }
                synchronized(chatMap) {
                    val existing = chatMap[update.chatId]
                    if (existing != null) chatMap[update.chatId] = existing.copy(isMarkedUnread = update.isMarkedAsUnread)
                }
                _chats.value = synchronized(chatMap) { chatMap.values.toList() }
            }
            TdApi.UpdateNewCallSignalingData.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateNewCallSignalingData
                scope.launch(Dispatchers.Main) {
                    if (_activeCall.value?.callId != update.callId) return@launch
                    scope.launch(callDispatcher) {
                        try {
                            if (_activeCall.value?.callId == update.callId) {
                                callTransport.select(update.callId)
                                callTransport.receiveSignaling(update.callId, update.data)
                            }
                        } catch (error: Throwable) {
                            failCall(update.callId, error.message ?: "Invalid call signaling")
                        }
                    }
                }
            }
            TdApi.UpdateCall.CONSTRUCTOR -> {
                val updateCall = obj as TdApi.UpdateCall
                scope.launch(Dispatchers.Main) { handleCallUpdate(updateCall.call) }
            }
            TdApi.UpdateChatActiveStories.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateChatActiveStories
                update.activeStories?.let { applyChatActiveStories(it) }
            }
            TdApi.UpdateUser.CONSTRUCTOR -> {
                val updateUser = obj as TdApi.UpdateUser
                updateUserCache(updateUser.user)
            }
            TdApi.UpdateUserStatus.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateUserStatus
                applyUserStatus(update.userId, update.status)
            }
            TdApi.User.CONSTRUCTOR -> {
                val user = obj as TdApi.User
                updateUserCache(user)
            }
            TdApi.UpdateAuthorizationState.CONSTRUCTOR -> {
                val auth = (obj as TdApi.UpdateAuthorizationState).authorizationState
                handleAuthState(auth)
            }
            TdApi.UpdateConnectionState.CONSTRUCTOR -> {
                val conn = (obj as TdApi.UpdateConnectionState).state
                handleConnectionState(conn)
            }
            TdApi.UpdateNewChat.CONSTRUCTOR -> {
                val updateChat = (obj as TdApi.UpdateNewChat).chat
                addOrUpdateChat(updateChat)
            }
            TdApi.UpdateChatLastMessage.CONSTRUCTOR -> {
                val updateLast = obj as TdApi.UpdateChatLastMessage
                updateChatLastMessage(updateLast.chatId, updateLast.lastMessage, updateLast.positions)
            }
            TdApi.UpdateChatPosition.CONSTRUCTOR -> {
                val updatePosition = obj as TdApi.UpdateChatPosition
                updateChatPosition(updatePosition.chatId, updatePosition.position)
            }
            TdApi.UpdateChatTitle.CONSTRUCTOR -> {
                // C1: a title changed here or on another client
                // refreshes the chat list without a reload.
                val update = obj as TdApi.UpdateChatTitle
                applyChatTitle(update.chatId, update.title)
            }
            TdApi.UpdateChatPhoto.CONSTRUCTOR -> {
                val updatePhoto = obj as TdApi.UpdateChatPhoto
                // A photo change carries no new file data — re-fetch
                // the chat so addOrUpdateChat re-resolves photo.small,
                // requests the download, and updates the model. The
                // TdApi.Chat case below routes the GetChat response
                // back here. Without this, a changed profile photo
                // was silently dropped and the stale avatar survived
                // until the next full chat-list reload (Joe-reported
                // pic bug, Dec 4 2026).
                tdClient?.send(TdApi.GetChat(updatePhoto.chatId), this)
            }
            TdApi.UpdateChatDraftMessage.CONSTRUCTOR -> {
                val updateDraft = obj as TdApi.UpdateChatDraftMessage
                val draftText = (updateDraft.draftMessage?.content as? TdApi.DraftMessageContentText)?.text?.text.orEmpty()
                handleChatDraftUpdated(updateDraft.chatId, draftText)
            }
            TdApi.UpdateChatAction.CONSTRUCTOR -> {
                handleChatActionUpdate(obj as TdApi.UpdateChatAction)
            }
            TdApi.UpdateChatMessageAutoDeleteTime.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateChatMessageAutoDeleteTime
                handleChatMessageAutoDeleteTimeUpdated(update.chatId, update.messageAutoDeleteTime)
            }
            TdApi.UpdateChatNotificationSettings.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateChatNotificationSettings
                handleChatNotificationSettingsUpdated(update.chatId, update.notificationSettings)
            }
            TdApi.UpdateScopeNotificationSettings.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateScopeNotificationSettings
                handleScopeNotificationSettingsUpdated(update.scope, update.notificationSettings)
            }
            TdApi.UpdateNewMessage.CONSTRUCTOR -> {
                val updateMsg = obj as TdApi.UpdateNewMessage
                handleIncomingMessage(updateMsg.message)
            }
            TdApi.UpdateActiveLiveLocationMessages.CONSTRUCTOR -> {
                // B3 step 2: TDLib's list of Joe's own running shares.
                // expiresIn is seconds left at receipt; pin it to a
                // wall-clock expiry so the refresh loop and the stop
                // option can reason about it later.
                val update = obj as TdApi.UpdateActiveLiveLocationMessages
                val now = System.currentTimeMillis()
                _activeLiveShares.value =
                    update.messages.orEmpty().mapNotNull { message ->
                        val content = message.content as? TdApi.MessageLiveLocation
                        val expiresIn = content?.expiresIn ?: 0
                        if (expiresIn <= 0) {
                            null
                        } else {
                            com.teleflip.app.model.ActiveLiveShare(
                                chatId = message.chatId,
                                messageId = message.id,
                                expiresAtMillis = now + expiresIn * 1000L,
                            )
                        }
                    }
            }
            TdApi.UpdateChatBackground.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateChatBackground
                recordChatWallpaper(update.chatId, update.background)
            }
            TdApi.UpdateChatTheme.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateChatTheme
                recordChatTheme(update.chatId, update.theme)
            }
            TdApi.UpdateEmojiChatThemes.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateEmojiChatThemes
                _emojiChatThemes.value =
                    ChatThemePolicy.pickerOptions(
                        update.chatThemes.orEmpty().map { theme ->
                            ChatThemeOption(
                                name = theme.name.orEmpty(),
                                lightAccent = theme.lightSettings?.accentColor ?: 0,
                                darkAccent = theme.darkSettings?.accentColor ?: 0,
                            )
                        },
                    )
            }
            TdApi.UpdateAvailableMessageEffects.CONSTRUCTOR -> {
                // B13 slice 2: reaction ids are the text-sendable
                // effects; sticker ids belong to sticker sends.
                val update = obj as TdApi.UpdateAvailableMessageEffects
                _availableMessageEffectIds.value =
                    MessageEffectPickerPolicy
                        .usableIds(update.reactionEffectIds)
            }
            TdApi.UpdatePoll.CONSTRUCTOR -> {
                val poll = (obj as TdApi.UpdatePoll).poll
                _messages.update { current ->
                    current.mapValues { (chatId, messages) ->
                        messages.map { message ->
                            if (pollMessageIds[chatId to message.id] == poll.id) {
                                message.copy(
                                    pollQuestion = poll.question.text,
                                    pollOptions = pollOptions(poll),
                                    pollIsAnonymous = poll.isAnonymous,
                                    pollIsClosed = poll.isClosed,
                                    pollTotalVoters = poll.totalVoterCount,
                                )
                            } else {
                                message
                            }
                        }
                    }
                }
            }
            TdApi.UpdateMessageIsPinned.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateMessageIsPinned
                _messages.update { current ->
                    current + (
                        update.chatId to
                            current[update.chatId].orEmpty().map {
                                if (it.id == update.messageId) it.copy(isPinned = update.isPinned) else it
                            }
                    )
                }
                // Mirror into the chat model's pinned-message ids (the
                // list the pinned banner reads), so a pin/unpin from
                // another device or a server sync reaches the banner
                // too — the row flag alone never got there.
                var pinnedIdsChanged = false
                synchronized(chatMap) {
                    val existing = chatMap[update.chatId]
                    if (existing != null) {
                        val currentIds = existing.getEffectivePinnedMessageIds()
                        val newIds = applyMessagePin(currentIds, update.messageId, update.isPinned)
                        if (newIds != currentIds) {
                            chatMap[update.chatId] =
                                existing.copy(
                                    pinnedMessageIds = newIds,
                                    pinnedMessageId = newIds.lastOrNull() ?: 0L,
                                )
                            pinnedIdsChanged = true
                        }
                    }
                }
                if (pinnedIdsChanged) {
                    _chats.value = synchronized(chatMap) { chatMap.values.toList() }
                }
            }
            TdApi.UpdateMessageInteractionInfo.CONSTRUCTOR -> {
                // C7 + reactions: live view/forward counts and structured reactions.
                val update = obj as TdApi.UpdateMessageInteractionInfo
                val views = update.interactionInfo?.viewCount ?: 0
                val forwards = update.interactionInfo?.forwardCount ?: 0
                val (mappedReactions, canGetAdded) = ReactionMapper.fromInteractionInfo(update.interactionInfo)
                _messages.update { current ->
                    val existing = current[update.chatId] ?: return@update current
                    val needsUpdate =
                        existing.any {
                            val countsChanged = it.viewCount != views || it.forwardCount != forwards
                            val reactionsChanged = it.reactions != mappedReactions || it.canGetAddedReactions != canGetAdded
                            it.id == update.messageId && (countsChanged || reactionsChanged)
                        }
                    if (!needsUpdate) {
                        current
                    } else {
                        current + (
                            update.chatId to
                                existing.map {
                                    if (it.id == update.messageId) {
                                        it.copy(
                                            viewCount = views,
                                            forwardCount = forwards,
                                            reactions = mappedReactions,
                                            canGetAddedReactions = canGetAdded,
                                        )
                                    } else {
                                        it
                                    }
                                }
                        )
                    }
                }
            }
            TdApi.UpdateDeleteMessages.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateDeleteMessages
                if (update.isPermanent) {
                    val deleted = update.messageIds.toSet()
                    _messages.update { current -> current + (update.chatId to current[update.chatId].orEmpty().filterNot { it.id in deleted }) }
                }
            }
            TdApi.UpdateMessageContent.CONSTRUCTOR -> {
                val updateContent = obj as TdApi.UpdateMessageContent
                handleMessageContentUpdated(updateContent.chatId, updateContent.messageId, updateContent.newContent)
            }
            TdApi.UpdateMessageEdited.CONSTRUCTOR -> {
                val updateEdited = obj as TdApi.UpdateMessageEdited
                handleMessageEditedFlag(updateEdited.chatId, updateEdited.messageId, updateEdited.editDate)
                val hasButtons = updateEdited.replyMarkup is TdApi.ReplyMarkupInlineKeyboard || updateEdited.replyMarkup is TdApi.ReplyMarkupShowKeyboard
                _messages.update {
                        current ->
                    current + (updateEdited.chatId to current[updateEdited.chatId].orEmpty().map { if (it.id == updateEdited.messageId) it.copy(hasBotButtons = hasButtons) else it })
                }
            }
            TdApi.UpdateChatReadOutbox.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateChatReadOutbox
                lastReadOutboxIds[update.chatId] = update.lastReadOutboxMessageId
                _messages.update { current ->
                    val existing = current[update.chatId] ?: return@update current
                    if (existing.none { it.isOutbound && it.status == MessageStatus.SENT && it.id <= update.lastReadOutboxMessageId }) {
                        current
                    } else {
                        current + (
                            update.chatId to
                                existing.map { message ->
                                    if (message.isOutbound && message.status == MessageStatus.SENT && message.id <= update.lastReadOutboxMessageId) {
                                        message.copy(status = MessageStatus.READ)
                                    } else {
                                        message
                                    }
                                }
                        )
                    }
                }
            }
            TdApi.UpdateMessageSendSucceeded.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateMessageSendSucceeded
                reconcileSentMessage(update.oldMessageId, update.message)
            }
            TdApi.UpdateMessageSendFailed.CONSTRUCTOR -> {
                val update = obj as TdApi.UpdateMessageSendFailed
                reconcileSentMessage(update.oldMessageId, update.message)
                reportOperationError("Message failed to send: ${update.error.message}")
            }
            TdApi.Chats.CONSTRUCTOR -> {
                val chatsResult = obj as TdApi.Chats
                knownChatListTotal = chatsResult.totalCount
                chatsLoadInFlight = false
                val mapSizeBefore = synchronized(chatMap) { chatMap.size }
                dispatchChatBatches(chatsResult.chatIds, skipKnown = true)
                // A short page means TDLib hasn't loaded that far yet,
                // not that the list ends there: chain one follow-up load
                // while the response is short of the known total, so the
                // tail keeps loading without another scroll. Bounded: the
                // chain stops after three consecutive follow-ups that add
                // nothing, and only runs when no other load is in flight.
                if (chatsResult.chatIds.size < chatsResult.totalCount) {
                    scope.launch {
                        delay(750)
                        if (!chatsLoadInFlight) {
                            val mapSizeNow = synchronized(chatMap) { chatMap.size }
                            if (mapSizeNow > mapSizeBefore) chatsLoadNoGrowthChains = 0 else chatsLoadNoGrowthChains++
                            if (chatsLoadNoGrowthChains < 3) loadMoreChats()
                        }
                    }
                }
            }
            TdApi.Chat.CONSTRUCTOR -> {
                addOrUpdateChat(obj as TdApi.Chat)
            }
            TdApi.UpdateChatFolders.CONSTRUCTOR -> {
                val updateFolders = obj as TdApi.UpdateChatFolders
                handleUpdateChatFolders(updateFolders.chatFolders, updateFolders.mainChatListPosition)
            }
            TdApi.ChatFolder.CONSTRUCTOR -> {
                val folder = obj as TdApi.ChatFolder
                handleChatFolderReceived(folder)
            }
            TdApi.UpdateUnreadChatCount.CONSTRUCTOR -> {
                handleUpdateUnreadChatCount(obj as TdApi.UpdateUnreadChatCount)
            }
            TdApi.Messages.CONSTRUCTOR -> {
                val msgs = (obj as TdApi.Messages).messages
                handleMessagesList(msgs)
            }
            TdApi.UpdateFile.CONSTRUCTOR -> {
                val fileUpdate = obj as TdApi.UpdateFile
                handleFileUpdate(fileUpdate.file)
            }
            TdApi.File.CONSTRUCTOR -> {
                val file = obj as TdApi.File
                handleFileUpdate(file)
            }
            TdApi.EmailAddressAuthenticationCodeInfo.CONSTRUCTOR -> {
                isAuthQueryInProgress = false
                val info = obj as TdApi.EmailAddressAuthenticationCodeInfo
                _authState.value = AuthState.WaitPasswordRecoveryCode(recoveryEmailPattern = info.emailAddressPattern ?: "")
            }
            TdApi.Ok.CONSTRUCTOR -> {
                clearAuthTimeoutSafeguard()
                isAuthQueryInProgress = false
            }
            TdApi.Error.CONSTRUCTOR -> {
                // A failed GetChats must not wedge pagination: clear the
                // in-flight flag so the next scroll can retry the load.
                // (Merged here: this `when` is exclusive, so a separate
                // Error branch above used to swallow every TdApi.Error
                // and the auth error mapping below never ran — 2FA/login
                // errors never reached the auth screen, CI 730.)
                chatsLoadInFlight = false
                clearAuthTimeoutSafeguard()
                isAuthQueryInProgress = false
                val err = obj as TdApi.Error
                val msg = err.message ?: ""
                // Expected user-facing errors (no admin rights, no
                // write access, stale target, rate limit) are not
                // bugs: local log + a popup the user can act on,
                // never an ERROR bug report (triage Dec 10 18:39).
                // The popup only fires once logged in; during auth
                // the errorMessage mapping below owns the surface.
                if (TdlibErrorPolicy.shouldReport(TdlibErrorPolicy.classify(err.code, err.message))) {
                    com.teleflip.app.report.AdbReporter.reportError(tag, "TDLib Server Error [Code: ${err.code}]: ${err.message}")
                } else {
                    com.teleflip.app.report.AdbReporter.reportWarning(tag, "Expected TDLib error [Code: ${err.code}]: ${err.message}")
                    if (_authState.value is AuthState.Ready && msg.isNotBlank()) {
                        reportOperationError(msg)
                    }
                }
                if (msg.contains("lock file", ignoreCase = true) || msg.contains("already in use", ignoreCase = true)) {
                    com.teleflip.app.report.AdbReporter.reportWarning(tag, "Database lock contention detected. Attempting clean retry after release...")
                    scope.launch(Dispatchers.IO) {
                        delay(1500L)
                        retryConnection()
                    }
                    return
                }
                when (val curr = _authState.value) {
                    is AuthState.WaitPhoneNumber -> _authState.value = curr.copy(errorMessage = err.message)
                    is AuthState.WaitOtherDeviceConfirmation -> _authState.value = curr.copy(errorMessage = err.message)
                    is AuthState.WaitCode -> _authState.value = curr.copy(errorMessage = err.message)
                    is AuthState.WaitPassword -> _authState.value = curr.copy(errorMessage = err.message)
                    is AuthState.WaitPasswordRecoveryCode -> _authState.value = curr.copy(errorMessage = err.message)
                    is AuthState.WaitRegistration -> _authState.value = curr.copy(errorMessage = err.message)
                    else -> {
                        if (_authState.value !is AuthState.Ready && _authState.value !is AuthState.Initial && _authState.value !is AuthState.WaitParameters) {
                            _authState.value = AuthState.WaitPhoneNumber(errorMessage = err.message)
                        }
                    }
                }
            }
        }
    }

    internal fun mapWaitCodeState(
        codeInfo: TdApi.AuthenticationCodeInfo?,
        nowMs: Long = System.currentTimeMillis(),
    ): AuthState.WaitCode {
        val phone = codeInfo?.phoneNumber?.trim().orEmpty().ifBlank { lastPhoneNumber }
        if (phone.isNotBlank()) {
            lastPhoneNumber = phone
        }
        val delivery = describeCodeDeliveryType(codeInfo?.type)
        val nextDelivery = codeInfo?.nextType?.let { describeCodeDeliveryType(it).ifBlank { null } }
        val timeout = (codeInfo?.timeout ?: 0).coerceAtLeast(0)
        val resendAvailableAtMs = if (nextDelivery != null && timeout > 0) nowMs + (timeout * 1000L) else 0L
        val isAlphanumeric =
            codeInfo?.type is TdApi.AuthenticationCodeTypeSmsWord ||
                codeInfo?.type is TdApi.AuthenticationCodeTypeSmsPhrase
        return AuthState.WaitCode(
            info = delivery,
            phoneNumber = phone,
            deliveryMethod = delivery,
            nextDeliveryMethod = nextDelivery,
            timeoutSeconds = timeout,
            resendAvailableAtMs = resendAvailableAtMs,
            isAlphanumeric = isAlphanumeric,
        )
    }

    private fun describeCodeDeliveryType(type: TdApi.AuthenticationCodeType?): String =
        when (type) {
            is TdApi.AuthenticationCodeTypeTelegramMessage -> "Telegram"
            is TdApi.AuthenticationCodeTypeSms,
            is TdApi.AuthenticationCodeTypeSmsWord,
            is TdApi.AuthenticationCodeTypeSmsPhrase,
            is TdApi.AuthenticationCodeTypeFirebaseAndroid,
            is TdApi.AuthenticationCodeTypeFirebaseIos,
            -> "SMS"
            is TdApi.AuthenticationCodeTypeCall -> "Phone Call"
            is TdApi.AuthenticationCodeTypeFlashCall -> "Flash Call"
            is TdApi.AuthenticationCodeTypeMissedCall -> "Missed Call"
            is TdApi.AuthenticationCodeTypeFragment -> "Fragment"
            else -> ""
        }

    private fun handleAuthState(state: TdApi.AuthorizationState) {
        clearAuthTimeoutSafeguard()
        isAuthQueryInProgress = false
        com.teleflip.app.report.AdbReporter.reportInfo(tag, "Auth state updated: ${state.javaClass.simpleName}")
        // Crash-report port (P-04, spec §5.3): auth transitions
        // are trail points — a connect crash then shows how far
        // auth got.
        com.teleflip.app.report.AdbReporter.recordBreadcrumb("telegram", "auth state: ${state.javaClass.simpleName}")
        when (state.constructor) {
            TdApi.AuthorizationStateWaitTdlibParameters.CONSTRUCTOR -> {
                if (this@TelegramManager.apiId == 0 || this@TelegramManager.apiHash.isBlank()) {
                    _authState.value = AuthState.WaitPhoneNumber(errorMessage = "Please configure your Telegram API ID & Hash in Settings (Config)")
                    return
                }
                // Multi-account (B12): resolve the active slot's
                // database directory. Slot 1 is the original
                // tdlib_<apiId> (legacy rename included); later
                // slots get their own suffixed directory and key.
                val accountSlot = com.teleflip.app.storage.AccountSlots.activeSlot(context)
                val targetDbDir =
                    File(
                        context.filesDir,
                        com.teleflip.app.model.AccountSlotPolicy.databaseDirName(
                            this@TelegramManager.apiId,
                            accountSlot,
                        ),
                    )
                val legacyDbDir = File(context.filesDir, "tdlib")
                val shouldRenameLegacy =
                    accountSlot == com.teleflip.app.model.AccountSlotPolicy.PRIMARY_SLOT &&
                        !targetDbDir.exists() && legacyDbDir.exists() && legacyDbDir.isDirectory
                if (shouldRenameLegacy) {
                    legacyDbDir.renameTo(targetDbDir)
                }
                // SEC-03: encrypt the TDLib database. Fresh installs get a
                // Keystore-wrapped random key; existing unencrypted databases
                // keep running unencrypted (TDLib cannot re-key in place)
                // and are flagged for a later re-encrypt action.
                val encryptionKey = DatabaseKeyStore.resolveDatabaseKey(context, targetDbDir, accountSlot)
                if (!targetDbDir.exists()) {
                    targetDbDir.mkdirs()
                }
                val dbDir = targetDbDir.absolutePath
                val filesDir = com.teleflip.app.storage.StorageManager.getFilesDirectory(context).absolutePath
                val params =
                    TdApi.SetTdlibParameters().apply {
                        databaseDirectory = dbDir
                        databaseEncryptionKey = encryptionKey
                        filesDirectory = filesDir
                        useFileDatabase = true
                        useMessageDatabase = true
                        useSecretChats = true
                        apiId = this@TelegramManager.apiId
                        apiHash = this@TelegramManager.apiHash
                        systemLanguageCode = "en"
                        deviceModel = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim().ifEmpty { "Schok SC3218" }
                        systemVersion = "Android ${android.os.Build.VERSION.RELEASE}"
                        applicationVersion = org.telegram.messenger.BuildVars.BUILD_VERSION_STRING
                    }
                tdClient?.send(params, this)
            }
            TdApi.AuthorizationStateWaitPhoneNumber.CONSTRUCTOR -> {
                _authState.value = AuthState.WaitPhoneNumber()
            }
            TdApi.AuthorizationStateWaitOtherDeviceConfirmation.CONSTRUCTOR -> {
                val waitOther = state as TdApi.AuthorizationStateWaitOtherDeviceConfirmation
                _authState.value = AuthState.WaitOtherDeviceConfirmation(link = waitOther.link ?: "")
            }
            TdApi.AuthorizationStateWaitCode.CONSTRUCTOR -> {
                val waitCode = state as TdApi.AuthorizationStateWaitCode
                _authState.value = mapWaitCodeState(waitCode.codeInfo)
            }
            TdApi.AuthorizationStateWaitPassword.CONSTRUCTOR -> {
                val waitPass = state as TdApi.AuthorizationStateWaitPassword
                val hint = waitPass.passwordHint ?: ""
                val hasEmail = waitPass.hasRecoveryEmailAddress
                val pattern = waitPass.recoveryEmailAddressPattern ?: ""
                _authState.value =
                    AuthState.WaitPassword(
                        hint = hint,
                        hasRecoveryEmailAddress = hasEmail,
                        recoveryEmailAddressPattern = pattern,
                    )
            }
            TdApi.AuthorizationStateReady.CONSTRUCTOR -> {
                _authState.value = AuthState.Ready
                loadChats(100)
                loadActiveStories()
                loadCurrentUser()
                loadChatFolders()
                loadScopeNotificationSettings()
                scheduleAutoContactSync()
                scope.launch { resumePendingDownloads() }
            }
            TdApi.AuthorizationStateClosing.CONSTRUCTOR -> {
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "TDLib is closing gracefully...")
            }
            TdApi.AuthorizationStateLoggingOut.CONSTRUCTOR -> {
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "TDLib is logging out...")
                _authState.value = AuthState.Initial
            }
            TdApi.AuthorizationStateWaitRegistration.CONSTRUCTOR -> {
                val waitReg = state as TdApi.AuthorizationStateWaitRegistration
                val tos = waitReg.termsOfService
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "TDLib requires registration (new user)")
                _authState.value =
                    AuthState.WaitRegistration(
                        termsOfServiceText = tos?.text?.text.orEmpty(),
                        minUserAge = tos?.minUserAge ?: 0,
                        showTermsPopup = tos?.showPopup ?: false,
                    )
            }
            TdApi.AuthorizationStateWaitEmailAddress.CONSTRUCTOR -> {
                com.teleflip.app.report.AdbReporter.reportWarning(tag, "TDLib requires email address")
                _authState.value = AuthState.WaitPhoneNumber(errorMessage = "Email verification required. Please log in on another device first.")
            }
            TdApi.AuthorizationStateWaitEmailCode.CONSTRUCTOR -> {
                com.teleflip.app.report.AdbReporter.reportWarning(tag, "TDLib requires email code")
                _authState.value = AuthState.WaitPhoneNumber(errorMessage = "Email verification code required.")
            }
            TdApi.AuthorizationStateWaitPremiumPurchase.CONSTRUCTOR -> {
                com.teleflip.app.report.AdbReporter.reportWarning(tag, "TDLib requires premium purchase")
                _authState.value = AuthState.WaitPhoneNumber(errorMessage = "Premium subscription required.")
            }
            TdApi.AuthorizationStateClosed.CONSTRUCTOR -> {
                clearCallSession()
                com.teleflip.app.report.AdbReporter.reportInfo(tag, "AuthorizationStateClosed received. Previous client released.")
                val shouldRestart: Boolean
                synchronized(clientLock) {
                    tdClient = null
                    isClosingClient = false
                    shouldRestart = reconnectPending
                    reconnectPending = false
                }
                quiesceLatch?.countDown()
                _authState.value = AuthState.Initial
                if (shouldRestart) {
                    start()
                }
            }
        }
    }

    private fun handleConnectionState(state: TdApi.ConnectionState) {
        val isProxyActive = getEnabledProxy() != null || activeProxyId != 0
        val label =
            when (state.constructor) {
                TdApi.ConnectionStateConnecting.CONSTRUCTOR -> if (isProxyActive) "Connecting via Proxy..." else "Connecting..."
                TdApi.ConnectionStateConnectingToProxy.CONSTRUCTOR -> "Proxy..."
                TdApi.ConnectionStateUpdating.CONSTRUCTOR -> "Updating..."
                TdApi.ConnectionStateReady.CONSTRUCTOR -> if (isProxyActive) "Online via Proxy" else "Online"
                else -> "Waiting for network"
            }
        _connectionState.value = label
        com.teleflip.app.report.AdbReporter.reportInfo(tag, "Connection state: $label")
        // Crash-report port (P-04, spec §5.3): connection
        // transitions are trail points — a crash report then shows
        // the last connection state.
        com.teleflip.app.report.AdbReporter.recordBreadcrumb("telegram", "connection state: $label")
    }

    fun updateUserCache(user: TdApi.User) {
        userCache[user.id] = user
        user.status?.let { applyUserStatus(user.id, it) }
        userSubscriberCache[user.id] = user.isPremium
        subscriberCache[user.id] = user.isPremium
        if (!user.phoneNumber.isNullOrBlank()) {
            userPhoneCache[user.id] = user.phoneNumber
        }
        var updated = false
        synchronized(chatMap) {
            for ((id, chat) in chatMap) {
                val uId = chatIdToUserId[id] ?: if (chat.chatType == ChatType.DIRECT) id else null
                if (uId == user.id && chat.isPremium != user.isPremium) {
                    chatMap[id] = chat.copy(isPremium = user.isPremium)
                    updated = true
                }
            }
        }
        if (updated) {
            scheduleChatListFlush()
        }
        synchronized(pendingChats) {
            for ((id, chat) in pendingChats) {
                val uId = chatIdToUserId[id] ?: if (chat.chatType == ChatType.DIRECT) id else null
                if (uId == user.id && chat.isPremium != user.isPremium) {
                    pendingChats[id] = chat.copy(isPremium = user.isPremium)
                }
            }
        }
        val fullName = "${user.firstName} ${user.lastName.orEmpty()}".trim()
        if (fullName.isNotBlank()) {
            val pendingRefs = pendingSenderUserIds.remove(user.id)
            if (!pendingRefs.isNullOrEmpty()) {
                _messages.update { current ->
                    current.mapValues { (cId, msgList) ->
                        if (pendingRefs.any { it.first == cId }) {
                            msgList.map { m ->
                                if (pendingRefs.contains(cId to m.id) && !m.isOutbound) {
                                    m.copy(senderName = fullName)
                                } else {
                                    m
                                }
                            }
                        } else {
                            msgList
                        }
                    }
                }
            }
        }
    }

    private val pendingChats = mutableMapOf<Long, ChatModel>()
    private var batchJob: Job? = null

    fun handleUserUpdate(user: TdApi.User) {
        updateUserCache(user)
    }

    private fun cacheCreatedChat(chat: TdApi.Chat): ChatModel {
        addOrUpdateChat(chat)
        val model =
            synchronized(pendingChats) { pendingChats[chat.id] }
                ?: synchronized(chatMap) { chatMap[chat.id] }
                ?: _chats.value.first { it.id == chat.id }
        synchronized(chatMap) {
            chatMap[model.id] = model
            val list = listOf(model) + chatMap.values.filter { it.id != model.id }
            chatMap.clear()
            list.forEach { chatMap[it.id] = it }
        }
        _chats.value = synchronized(chatMap) { chatMap.values.toList() }
        return model
    }

    internal fun addOrUpdateChatForTesting(chat: TdApi.Chat) = addOrUpdateChat(chat)

    private fun addOrUpdateChat(chat: TdApi.Chat) {
        if (chat.type is TdApi.ChatTypeSupergroup) {
            val supergroupType = chat.type as TdApi.ChatTypeSupergroup
            supergroupToChatIdMap[supergroupType.supergroupId] = chat.id
            if (!supergroupType.isChannel &&
                forumCheckedSupergroups.add(supergroupType.supergroupId, true)
            ) {
                tdClient?.send(TdApi.GetSupergroup(supergroupType.supergroupId), this)
            }
        }
        lastReadOutboxIds[chat.id] = chat.lastReadOutboxMessageId
        recordChatWallpaper(chat.id, chat.background)
        recordChatTheme(chat.id, chat.theme)
        val title = chat.title.ifBlank { "Chat #${chat.id}" }
        val lastMsg = chat.lastMessage
        val lastMsgText = extractMessageTextForMessage(lastMsg)
        val timeStr = if (lastMsg != null) formatTime(lastMsg.date.toLong() * 1000) else ""

        val type =
            when (chat.type.constructor) {
                TdApi.ChatTypePrivate.CONSTRUCTOR, TdApi.ChatTypeSecret.CONSTRUCTOR -> ChatType.DIRECT
                TdApi.ChatTypeBasicGroup.CONSTRUCTOR -> ChatType.GROUP
                TdApi.ChatTypeSupergroup.CONSTRUCTOR -> if ((chat.type as TdApi.ChatTypeSupergroup).isChannel) ChatType.CHANNEL else ChatType.GROUP
                else -> ChatType.CHANNEL
            }

        var isPremium = false
        if (chat.type.constructor == TdApi.ChatTypePrivate.CONSTRUCTOR) {
            val privateUserId = (chat.type as TdApi.ChatTypePrivate).userId
            chatIdToUserId[chat.id] = privateUserId
            val cachedPremium = subscriberCache[privateUserId]
            if (cachedPremium != null) {
                isPremium = cachedPremium
            } else {
                tdClient?.send(TdApi.GetUser(privateUserId), this)
            }
        }

        val letters =
            title.split(" ")
                .filter { it.isNotBlank() }
                .take(2)
                .map { it.first().uppercaseChar() }
                .joinToString("")
                .ifEmpty { "TG" }

        val photo = chat.photo
        val small = photo?.small
        var avatarPath: String? = null
        var avatarFileId = 0
        if (small != null) {
            avatarFileId = small.id
            val resolvedAvatar =
                localFilePath(small) ?: downloadedFilePaths[small.id]?.takeIf { File(it).isFile }
            if (resolvedAvatar != null) {
                avatarPath = resolvedAvatar
            } else if (small.local.canBeDownloaded && !small.local.isDownloadingActive) {
                // Avatars are decoration: lowest priority, no
                // pending-download record (that prefs set copy +
                // apply per chat was part of the startup storm),
                // and never twice for the same file.
                if (avatarDownloadsInFlight.add(small.id)) {
                    requestFileDownload(small.id, 1, recordPending = false)
                }
            }
        }

        val existingModel = chatMap[chat.id]
        val mainPosition = chat.positions?.let { mainListPosition(it) }
        // Snapshots can be stale: a GetChat response sent before a pin
        // toggle can arrive after the UpdateChatPosition that confirmed
        // it. A live model therefore keeps its pin/order; the snapshot
        // only initializes a chat with no live model yet. See ChatPinState.
        val isPinnedChat = resolveSnapshotPinned(existingModel?.isPinned, mainPosition?.isPinned)
        chat.notificationSettings?.let {
            chatNotificationSettingsCache[chat.id] = it
        }
        val isMutedChat =
            chat.notificationSettings?.let {
                isNotificationSettingsMuted(it, type)
            } ?: (existingModel?.isMuted ?: getPersistedMutedChatIds().contains(chat.id.toString()))
        persistChatMuted(chat.id, isMutedChat)
        val cloudDraft = (chat.draftMessage?.content as? TdApi.DraftMessageContentText)?.text?.text.orEmpty()
        if (cloudDraft.isNotEmpty() && !chatDrafts.containsKey(chat.id)) {
            chatDrafts[chat.id] = cloudDraft
        }
        val draftStr = chatDrafts[chat.id] ?: cloudDraft

        val existingPinnedIds = existingModel?.getEffectivePinnedMessageIds() ?: emptyList()
        val newModel =
            ChatModel(
                id = chat.id,
                isSecretChat = chat.type is TdApi.ChatTypeSecret,
                secretChatId = (chat.type as? TdApi.ChatTypeSecret)?.secretChatId ?: 0,
                title = title,
                lastMessage = lastMsgText,
                time = timeStr,
                unreadCount = chat.unreadCount,
                isMarkedUnread = chat.isMarkedAsUnread,
                chatType = type,
                avatarLetters = letters,
                isPinned = isPinnedChat,
                avatarPath = avatarPath,
                avatarFileId = avatarFileId,
                isPremium = isPremium,
                isMuted = isMutedChat,
                draftText = draftStr,
                pinnedMessageId = existingModel?.pinnedMessageId ?: existingPinnedIds.lastOrNull() ?: 0L,
                pinnedMessageIds = existingPinnedIds,
                // Folder assignment + archive state are app-side, not in
                // TdApi.Chat: a refresh must carry them over, or every
                // GetChat/updateNewChat silently un-files the chat from
                // its folder (Joe-reported Dec 9 2026: contacts assigned
                // to Personal vanished from the folder list as the list
                // re-fetched them while scrolling) and un-archives it.
                // Same carry-over pattern as pin/order above.
                folderName = existingModel?.folderName ?: "",
                folderPositions = ChatFolderPolicy.mergeFolderPositions(existingModel?.folderPositions ?: emptyMap(), chat.positions),
                isArchived = existingModel?.isArchived ?: false,
                // Forum state + chosen topic are app-side (from
                // TdApi.Supergroup / selectForumTopic), not in
                // TdApi.Chat: without carry-over every refresh
                // reset isForum/activeTopic and the chat fell back
                // to the flattened view mid-conversation.
                isForum = existingModel?.isForum ?: false,
                activeTopicId = existingModel?.activeTopicId ?: 0L,
                activeTopicName = existingModel?.activeTopicName ?: "",
                order = resolveSnapshotOrder(existingModel?.order, mainPosition?.order),
                lastMessageDate = lastMsg?.date?.toLong() ?: existingModel?.lastMessageDate ?: 0L,
                lastMessageId = lastMsg?.id ?: existingModel?.lastMessageId ?: 0L,
                selfDestructTimerSec = chat.messageAutoDeleteTime,
                canBeDeletedOnlyForSelf = chat.canBeDeletedOnlyForSelf,
                canBeDeletedForAllUsers = chat.canBeDeletedForAllUsers,
                activeChatAction = _chatActions.value[chat.id] ?: existingModel?.activeChatAction ?: "",
            )

        synchronized(pendingChats) {
            pendingChats[chat.id] = newModel
        }
        scheduleChatListFlush()
    }

    private var chatListFlushRequested = false
    private val chatListFlushLock = Any()

    /**
     * Coalesced chat-list publication (Joe-reported 1.1.6
     * startup, Dec 12 2026). addOrUpdateChat already batched at
     * 120 ms, but updateChatLastMessage / updateChatPosition /
     * updateUserCache each did a full sort + full list copy +
     * StateFlow emission per TDLib update — hundreds of them
     * during initial sync, each one re-filtering and
     * re-submitting the whole list on the main thread. That is
     * the 15-30 s hang and a steady allocation stream against
     * the 48 MiB heap. Every mutation now just marks the list
     * dirty; one flush per 120 ms window sorts and emits once.
     */
    private fun scheduleChatListFlush() {
        synchronized(chatListFlushLock) {
            chatListFlushRequested = true
            if (batchJob?.isActive == true) return
            batchJob =
                scope.launch {
                    while (true) {
                        delay(120)
                        val updates: List<ChatModel>
                        synchronized(pendingChats) {
                            updates = pendingChats.values.toList()
                            pendingChats.clear()
                        }
                        // Exit only under the same lock schedule
                        // takes, so a mutation landing as the loop
                        // idles out can never be lost.
                        val idle =
                            synchronized(chatListFlushLock) {
                                if (updates.isEmpty() && !chatListFlushRequested) {
                                    batchJob = null
                                    true
                                } else {
                                    chatListFlushRequested = false
                                    false
                                }
                            }
                        if (idle) return@launch
                        synchronized(chatMap) {
                            for (model in updates) {
                                chatMap[model.id] = model
                            }
                            val sortedList = sortChatList(chatMap.values.toList())
                            chatMap.clear()
                            sortedList.forEach { chatMap[it.id] = it }
                        }
                        _chats.value = synchronized(chatMap) { chatMap.values.toList() }
                    }
                }
        }
    }

    private fun updateChatLastMessage(
        chatId: Long,
        msg: TdApi.Message?,
        positions: Array<TdApi.ChatPosition>? = null,
    ) {
        synchronized(chatMap) {
            val old = chatMap[chatId]
            if (old != null) {
                val lastMsgText = if (msg != null) extractMessageTextForMessage(msg) else old.lastMessage
                val timeStr = if (msg != null) formatTime(msg.date.toLong() * 1000) else old.time
                val mainPosition = positions?.let { mainListPosition(it) }
                chatMap[chatId] =
                    old.copy(
                        lastMessage = lastMsgText,
                        time = timeStr,
                        lastMessageDate = msg?.date?.toLong() ?: old.lastMessageDate,
                        lastMessageId = msg?.id ?: old.lastMessageId,
                        // A main position carried by the update is fresh
                        // (update stream order); when the update carries
                        // none, keep the live values instead of
                        // defaulting to unpinned / order 0. See ChatPinState.
                        order = resolveLastMessageOrder(old.order, mainPosition?.order),
                        isPinned = resolveLastMessagePinned(old.isPinned, mainPosition?.isPinned),
                        folderPositions = ChatFolderPolicy.mergeFolderPositions(old.folderPositions, positions),
                    )
            }
        }
        scheduleChatListFlush()
    }

    private fun updateChatPosition(
        chatId: Long,
        position: TdApi.ChatPosition,
    ) {
        when (val list = position.list) {
            is TdApi.ChatListMain -> {
                synchronized(chatMap) {
                    val old = chatMap[chatId]
                    if (old != null) {
                        chatMap[chatId] = old.copy(order = position.order, isPinned = position.isPinned)
                    }
                }
                scheduleChatListFlush()
            }
            is TdApi.ChatListFolder -> {
                val folderId = list.chatFolderId
                synchronized(chatMap) {
                    val old = chatMap[chatId]
                    if (old != null) {
                        val updatedPositions =
                            ChatFolderPolicy.applySingleFolderPosition(
                                existing = old.folderPositions,
                                folderId = folderId,
                                order = position.order,
                                isPinned = position.isPinned,
                            )
                        chatMap[chatId] = old.copy(folderPositions = updatedPositions)
                    }
                }
                scheduleChatListFlush()
            }
            else -> return
        }
    }

    private fun mainListPosition(positions: Array<TdApi.ChatPosition>): TdApi.ChatPosition? = positions.firstOrNull { it.list is TdApi.ChatListMain }

    /**
     * Sorts chats like official Telegram clients: pinned first, then by TDLib
     * list order, falling back to the last message date (newest at top).
     */
    @androidx.annotation.VisibleForTesting
    internal fun sortChatList(chats: List<ChatModel>): List<ChatModel> =
        chats.sortedWith(
            compareByDescending<ChatModel> { it.isPinned }
                .thenByDescending { it.order }
                .thenByDescending { it.lastMessageDate }
                .thenByDescending { it.lastMessageId },
        )

    @androidx.annotation.VisibleForTesting
    internal fun extractStickerInfo(content: TdApi.MessageContent?): Pair<String, Boolean> {
        if (content == null) return Pair("", false)
        if (content.constructor == TdApi.MessageSticker.CONSTRUCTOR) {
            val sticker = (content as TdApi.MessageSticker).sticker
            if (sticker != null) {
                val emoji = sticker.emoji ?: ""
                val isPremium = sticker.fullType?.javaClass?.simpleName?.contains("Premium") == true
                return Pair(emoji, isPremium)
            }
        }
        return Pair("", false)
    }

    private fun extractVoiceTranscript(content: TdApi.MessageContent?): String {
        if (content is TdApi.MessageVoiceNote) {
            val result = content.voiceNote?.speechRecognitionResult ?: return ""
            return when (result.constructor) {
                TdApi.SpeechRecognitionResultText.CONSTRUCTOR -> {
                    (result as TdApi.SpeechRecognitionResultText).text ?: ""
                }
                TdApi.SpeechRecognitionResultPending.CONSTRUCTOR -> {
                    (result as TdApi.SpeechRecognitionResultPending).partialText ?: ""
                }
                else -> ""
            }
        }
        return ""
    }

    private fun extractFormatting(content: TdApi.MessageContent?): List<MessageFormatting> {
        val formatted =
            when (content) {
                is TdApi.MessageText -> content.text
                is TdApi.MessagePhoto -> content.caption
                is TdApi.MessageVideo -> content.caption
                is TdApi.MessageAnimation -> content.caption
                is TdApi.MessageDocument -> content.caption
                is TdApi.MessageAudio -> content.caption
                is TdApi.MessageVoiceNote -> content.caption
                is TdApi.MessagePaidMedia -> content.caption
                else -> null
            }
        return formatted?.entities.orEmpty().mapNotNull { entity ->
            val kind =
                when (entity.type) {
                    is TdApi.TextEntityTypeBold -> "bold"
                    is TdApi.TextEntityTypeItalic -> "italic"
                    is TdApi.TextEntityTypeUnderline -> "underline"
                    is TdApi.TextEntityTypeStrikethrough -> "strike"
                    is TdApi.TextEntityTypeCode, is TdApi.TextEntityTypePre, is TdApi.TextEntityTypePreCode -> "code"
                    is TdApi.TextEntityTypeSpoiler -> "spoiler"
                    is TdApi.TextEntityTypeUrl, is TdApi.TextEntityTypeTextUrl -> "url"
                    is TdApi.TextEntityTypeMention, is TdApi.TextEntityTypeMentionName -> "mention"
                    else -> return@mapNotNull null
                }
            val start = entity.offset.toLong()
            val end = start + entity.length
            if (start < 0 || entity.length <= 0 || end > formatted!!.text.length) return@mapNotNull null
            val url = (entity.type as? TdApi.TextEntityTypeTextUrl)?.url ?: if (kind == "url") formatted!!.text.substring(entity.offset, end.toInt()) else ""
            MessageFormatting(entity.offset, entity.length, kind, url)
        }
    }

    private fun extractMediaMimeType(content: TdApi.MessageContent?): String =
        when (content) {
            is TdApi.MessageDocument -> content.document.mimeType.orEmpty()
            is TdApi.MessageAudio -> content.audio.mimeType.orEmpty()
            is TdApi.MessageVideo -> content.video.mimeType.orEmpty()
            is TdApi.MessageAnimation -> content.animation.mimeType.orEmpty()
            is TdApi.MessagePaidMedia ->
                when (val paid = content.media.firstOrNull()) {
                    is TdApi.PaidMediaVideo -> paid.video.mimeType.orEmpty().ifBlank { "video/mp4" }
                    else -> ""
                }
            else -> ""
        }

    private fun handleMessageContentUpdated(
        chatId: Long,
        messageId: Long,
        newContent: TdApi.MessageContent?,
    ) {
        if (newContent == null) return
        val newText = extractMessageText(newContent)
        val newCaption = extractMediaCaption(newContent)
        val newMediaType = extractMediaType(newContent)
        val newMediaInfo = extractMediaFileInfo(newContent)
        val starCount = extractStarCount(newContent)
        val isLocked = extractIsPaidMediaLocked(newContent)
        val newTranscript = extractVoiceTranscript(newContent)
        _messages.update { current ->
            val list = current[chatId] ?: return@update current
            current + (
                chatId to
                    list.map { old ->
                        if (old.id != messageId) {
                            old
                        } else {
                            val updatedModel =
                                applyLocationFields(
                                    old.copy(
                                        text = if (newText.isNotBlank()) newText else old.text,
                                        mediaCaption = newCaption,
                                        formatting = extractFormatting(newContent),
                                        mediaType = newMediaType,
                                        mediaFileId = newMediaInfo.first,
                                        mediaFilePath =
                                            newMediaInfo.second
                                                ?: downloadedFilePaths[newMediaInfo.first]
                                                ?: old.mediaFilePath.takeIf { old.mediaFileId == newMediaInfo.first },
                                        mediaMimeType = extractMediaMimeType(newContent),
                                        starCount = starCount,
                                        isPaidMediaLocked = isLocked,
                                        transcript = if (newTranscript.isNotBlank()) newTranscript else old.transcript,
                                        linkPreview = extractLinkPreview(newContent),
                                        // Live-location and invoice payment status updates arrive as
                                        // content updates; they are not user text edits.
                                        isEdited = if (isNonEditContentUpdate(newContent)) old.isEdited else true,
                                    ),
                                    newContent,
                                )
                            applyInvoiceFields(updatedModel, newContent)
                        }
                    }
            )
        }
    }

    private fun handleMessageEditedFlag(
        chatId: Long,
        messageId: Long,
        editDate: Int,
    ) {
        if (editDate <= 0) return
        val currentMap = _messages.value.toMutableMap()
        val list = (currentMap[chatId] ?: return).toMutableList()
        val idx = list.indexOfFirst { it.id == messageId }
        if (idx >= 0) {
            list[idx] = list[idx].copy(isEdited = true)
            currentMap[chatId] = list
            _messages.value = currentMap
        }
    }

    private data class PollData(
        val question: String = "",
        val options: List<PollOption> = emptyList(),
        val isAnonymous: Boolean = true,
        val isClosed: Boolean = false,
        val totalVoters: Int = 0,
        val isQuiz: Boolean = false,
        val correctOptionIndex: Int = -1,
        val explanation: String = "",
        val allowsMultipleAnswers: Boolean = false,
    )

    private fun extractPollData(content: TdApi.MessageContent?): PollData {
        if (content !is TdApi.MessagePoll) return PollData()
        val poll = content.poll ?: return PollData()
        val questionText = poll.question?.text ?: ""
        val optionsList =
            poll.options?.map { opt ->
                PollOption(
                    text = opt.text?.text ?: "",
                    voterCount = opt.voterCount,
                    votePercentage = opt.votePercentage,
                    isChosen = opt.isChosen,
                )
            } ?: emptyList()

        var isQuizMode = false
        var correctIndex = -1
        var explanationText = ""

        when (val pollType = poll.type) {
            is TdApi.PollTypeQuiz -> {
                isQuizMode = true
                correctIndex = pollType.correctOptionIds?.firstOrNull() ?: -1
                explanationText = pollType.explanation?.text ?: ""
            }
            else -> {}
        }

        return PollData(
            question = questionText,
            options = optionsList,
            isAnonymous = poll.isAnonymous,
            isClosed = poll.isClosed,
            totalVoters = poll.totalVoterCount,
            isQuiz = isQuizMode,
            correctOptionIndex = correctIndex,
            explanation = explanationText,
            allowsMultipleAnswers = poll.allowsMultipleAnswers,
        )
    }

    private fun messageStatus(msg: TdApi.Message): MessageStatus =
        when {
            !msg.isOutgoing -> MessageStatus.READ
            msg.sendingState is TdApi.MessageSendingStatePending -> MessageStatus.SENDING
            msg.sendingState is TdApi.MessageSendingStateFailed -> MessageStatus.FAILED
            msg.id <= (lastReadOutboxIds[msg.chatId] ?: 0L) -> MessageStatus.READ
            else -> MessageStatus.SENT
        }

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
    ) {
        if (message.schedulingState != null) return
        if (oldMessageId != message.id) replacedMessageIds[message.chatId to oldMessageId] = message.id
        val model = toMessageModel(message)
        _messages.update { current ->
            val messages = current[message.chatId].orEmpty()
            val index = messages.indexOfFirst { it.id == oldMessageId || it.id == message.id }
            val updated = messages.filterNot { it.id == oldMessageId || it.id == message.id }.toMutableList()
            val resolved = model.copy(mediaFilePath = downloadedFilePaths[model.mediaFileId] ?: model.mediaFilePath)
            updated.add(if (index < 0) updated.size else index.coerceAtMost(updated.size), resolved)
            current + (message.chatId to updated)
        }
    }

    // Heap slice 5: LRU-bounded; an evicted entry only means a
    // live UpdatePoll no longer patches that ancient poll row.
    private val pollMessageIds =
        BoundedCache<Pair<Long, Long>, Long>(POLL_MESSAGE_CACHE_LIMIT)

    private fun pollOptions(poll: TdApi.Poll): List<PollOption> =
        poll.options.map { option ->
            PollOption(option.text.text, option.voterCount, option.votePercentage, option.isChosen)
        }

    private fun extractForwardedFrom(forwardInfo: TdApi.MessageForwardInfo?): String {
        val origin = forwardInfo?.origin ?: return ""
        return when (origin) {
            is TdApi.MessageOriginUser -> {
                val user = userCache[origin.senderUserId]
                if (user != null) {
                    "${user.firstName} ${user.lastName.orEmpty()}".trim().ifBlank { "User" }
                } else {
                    if (origin.senderUserId > 0L) tdClient?.send(TdApi.GetUser(origin.senderUserId), this)
                    "User"
                }
            }
            is TdApi.MessageOriginHiddenUser -> origin.senderName.ifBlank { "Hidden User" }
            is TdApi.MessageOriginChat -> {
                _chats.value.find { it.id == origin.senderChatId }?.title
                    ?: origin.authorSignature.ifBlank { "Chat" }
            }
            is TdApi.MessageOriginChannel -> {
                _chats.value.find { it.id == origin.chatId }?.title
                    ?: origin.authorSignature.ifBlank { "Channel" }
            }
            else -> ""
        }
    }

    private fun toMessageModel(msg: TdApi.Message): MessageModel {
        (msg.content as? TdApi.MessagePoll)?.poll?.let { pollMessageIds[msg.chatId to msg.id] = it.id }
        val mediaType = extractMediaType(msg.content)
        val mediaInfo = extractMediaFileInfo(msg.content)
        val stickerInfo = extractStickerInfo(msg.content)
        val pollData = extractPollData(msg.content)
        val (mappedReactions, canGetAdded) = ReactionMapper.fromInteractionInfo(msg.interactionInfo)
        val model =
            MessageModel(
                id = msg.id,
                chatId = msg.chatId,
                senderName = getSenderDisplayName(msg),
                text = extractMessageTextForMessage(msg),
                time = formatTime(msg.date.toLong() * 1000),
                isOutbound = msg.isOutgoing,
                status = messageStatus(msg),
                mediaType = mediaType,
                formatting = extractFormatting(msg.content),
                hasBotButtons = msg.replyMarkup is TdApi.ReplyMarkupInlineKeyboard || msg.replyMarkup is TdApi.ReplyMarkupShowKeyboard,
                mediaCaption = extractMediaCaption(msg.content),
                mediaFilePath = mediaInfo.second,
                mediaFileId = mediaInfo.first,
                mediaMimeType = extractMediaMimeType(msg.content),
                stickerFormat =
                    when ((msg.content as? TdApi.MessageSticker)?.sticker?.format) {
                        is TdApi.StickerFormatTgs -> "tgs"
                        is TdApi.StickerFormatWebm -> "webm"
                        else -> "webp"
                    },
                stickerEmoji = stickerInfo.first,
                isPremiumSticker = stickerInfo.second,
                starCount = extractStarCount(msg.content),
                isPaidMediaLocked = extractIsPaidMediaLocked(msg.content),
                transcript = extractVoiceTranscript(msg.content),
                durationSeconds =
                    when (val content = msg.content) {
                        is TdApi.MessageVoiceNote -> content.voiceNote?.duration ?: 0
                        is TdApi.MessageAudio -> content.audio?.duration ?: 0
                        is TdApi.MessageVideo -> content.video?.duration ?: 0
                        is TdApi.MessageVideoNote -> content.videoNote?.duration ?: 0
                        is TdApi.MessageAnimation -> content.animation?.duration ?: 0
                        else -> 0
                    },
                latitude = extractLatitude(msg.content),
                longitude = extractLongitude(msg.content),
                livePeriodSeconds = (msg.content as? TdApi.MessageLiveLocation)?.location?.livePeriod ?: 0,
                liveExpiresInSeconds = (msg.content as? TdApi.MessageLiveLocation)?.expiresIn ?: 0,
                venueTitle = (msg.content as? TdApi.MessageVenue)?.venue?.title ?: "",
                venueAddress = (msg.content as? TdApi.MessageVenue)?.venue?.address ?: "",
                pollQuestion = pollData.question,
                pollOptions = pollData.options,
                pollIsAnonymous = pollData.isAnonymous,
                pollIsClosed = pollData.isClosed,
                pollTotalVoters = pollData.totalVoters,
                pollIsQuiz = pollData.isQuiz,
                pollCorrectOptionIndex = pollData.correctOptionIndex,
                pollExplanation = pollData.explanation,
                pollAllowsMultipleAnswers = pollData.allowsMultipleAnswers,
                messageThreadId = (msg.topicId as? TdApi.MessageTopicForum)?.forumTopicId?.toLong() ?: 0L,
                replyToMessageId = (msg.replyTo as? TdApi.MessageReplyToMessage)?.messageId ?: 0L,
                replyToPreview =
                    (msg.replyTo as? TdApi.MessageReplyToMessage)?.let { reply ->
                        reply.quote?.text?.text ?: extractMessageText(reply.content)
                    }.orEmpty(),
                forwardedFrom = extractForwardedFrom(msg.forwardInfo),
                linkPreview = extractLinkPreview(msg.content),
                selfDestructSeconds = (msg.selfDestructType as? TdApi.MessageSelfDestructTypeTimer)?.selfDestructTime ?: 0,
                isEdited = msg.editDate > 0,
                isPinned = msg.isPinned,
                reactions = mappedReactions,
                canGetAddedReactions = canGetAdded,
                effectId = msg.effectId,
                effectEmoji = messageEffectCache[msg.effectId]?.first ?: "",
                effectIsPremium = messageEffectCache[msg.effectId]?.second ?: false,
                viewCount = msg.interactionInfo?.viewCount ?: 0,
                forwardCount = msg.interactionInfo?.forwardCount ?: 0,
            )
        if (msg.effectId != 0L && !messageEffectCache.containsKey(msg.effectId)) {
            resolveMessageEffect(msg.effectId)
        }

        return applyInvoiceFields(model, msg.content)
    }

    /**
     * Resolve a message effect's emoji/Premium flag (B13) and patch
     * any already-rendered messages carrying it. Failure leaves the
     * sparkles-only label; the pending guard is released so a later
     * load can retry.
     */
    private fun resolveMessageEffect(effectId: Long) {
        if (!messageEffectPending.add(effectId)) return
        val client = tdClient
        if (client == null) {
            messageEffectPending.remove(effectId)
            return
        }
        client.send(TdApi.GetMessageEffect(effectId)) { result ->
            messageEffectPending.remove(effectId)
            val effect = result as? TdApi.MessageEffect ?: return@send
            val resolved = (effect.emoji ?: "") to effect.isPremium
            messageEffectCache[effectId] = resolved
            _messages.value =
                _messages.value.mapValues { (_, messages) ->
                    messages.map { message ->
                        if (message.effectId == effectId &&
                            message.effectEmoji != resolved.first
                        ) {
                            message.copy(
                                effectEmoji = resolved.first,
                                effectIsPremium = resolved.second,
                            )
                        } else {
                            message
                        }
                    }
                }
        }
    }

    /**
     * Resolve the currently available text-sendable effects (B13
     * slice 2) to picker entries, order preserved. Cached lookups
     * answer at once; misses go through GetMessageEffect and an
     * unresolved effect still lists (sparkles label) rather than
     * vanishing. [onResult] may run on a TDLib thread.
     */
    fun messageEffectChoices(onResult: (List<MessageEffectPickerPolicy.Entry>) -> Unit) {
        val ids = _availableMessageEffectIds.value
        if (ids.isEmpty()) {
            onResult(emptyList())
            return
        }
        val resolved = java.util.concurrent.ConcurrentHashMap<Long, Pair<String, Boolean>>()
        val remaining = java.util.concurrent.atomic.AtomicInteger(ids.size)

        fun finishOne(
            id: Long,
            value: Pair<String, Boolean>,
        ) {
            resolved[id] = value
            if (remaining.decrementAndGet() == 0) {
                onResult(
                    ids.map { effectId ->
                        val pair = resolved[effectId] ?: ("" to false)
                        MessageEffectPickerPolicy.Entry(
                            effectId,
                            pair.first,
                            pair.second,
                        )
                    },
                )
            }
        }
        for (id in ids) {
            val cached = messageEffectCache[id]
            val client = tdClient
            if (cached != null || client == null) {
                finishOne(id, cached ?: ("" to false))
            } else {
                client.send(TdApi.GetMessageEffect(id)) { result ->
                    val effect = result as? TdApi.MessageEffect
                    val value =
                        if (effect == null) {
                            "" to false
                        } else {
                            ((effect.emoji ?: "") to effect.isPremium).also {
                                messageEffectCache[id] = it
                            }
                        }
                    finishOne(id, value)
                }
            }
        }
    }

    private fun handleIncomingMessage(msg: TdApi.Message) {
        if (msg.schedulingState != null) return
        if (replacedMessageIds.containsKey(msg.chatId to msg.id)) return
        if (!msg.isOutgoing) {
            clearChatActionForSender(msg.chatId, msg.senderId)
        }
        val alreadyPresent = _messages.value[msg.chatId].orEmpty().any { it.id == msg.id }
        val model = toMessageModel(msg)
        appendMessage(msg.chatId, model)
        // Joe-reported 1.0.7 bug (e): never notify for the chat Joe is
        // currently looking at. A TDLib replay on (re)connect would
        // otherwise re-post the notification for the chat he just
        // opened from a tap, and a message arriving while he reads the
        // chat would sit in the shade until cleared by hand.
        if (!ChatNotificationGate.shouldPostMessageNotification(
                chatId = msg.chatId,
                openChatId = openChatId,
                alreadyPresent = alreadyPresent,
                isOutgoing = msg.isOutgoing,
                backgroundPushEnabled = backgroundPushEnabled,
                isMuted = isChatMuted(msg.chatId),
            )
        ) {
            return
        }
        val targetChat = chatMap[msg.chatId]
        val cachedSettings = chatNotificationSettingsCache[msg.chatId]
        if (targetChat == null && cachedSettings == null) {
            val client = tdClient
            if (client != null) {
                client.send(TdApi.GetChat(msg.chatId)) { obj ->
                    handleUnknownChatNotification(obj, msg, model)
                }
                return
            }
        }
        if (!isChatMuted(msg.chatId)) {
            val chatTitle = targetChat?.title ?: "Telegram"
            postMessageNotification(
                msg = msg,
                model = model,
                chatTitle = chatTitle,
                isSoundMuted = isChatSoundMuted(msg.chatId),
                customSoundUri = getChatSoundUri(msg.chatId),
            )
        }
    }

    /**
     * Notification decision for a message from a chat whose settings
     * the app has never seen: fetches them via GetChat and posts only
     * when they say the chat is not muted — and, re-checked here at
     * post time, only when Joe is not looking at the chat (the
     * round-trip is async; the chat may have opened meanwhile).
     * Split out of handleIncomingMessage so that function stays under
     * the detekt cyclomatic-complexity threshold.
     */
    private fun handleUnknownChatNotification(
        obj: TdApi.Object,
        msg: TdApi.Message,
        model: MessageModel,
    ) {
        if (obj is TdApi.Chat) {
            val settings = obj.notificationSettings
            if (settings != null) {
                chatNotificationSettingsCache[msg.chatId] = settings
                val isMuted = isNotificationSettingsMuted(settings, ChatType.DIRECT)
                persistChatMuted(msg.chatId, isMuted)
                if (!isMuted) {
                    postMessageNotification(
                        msg = msg,
                        model = model,
                        chatTitle = obj.title.ifBlank { "Telegram" },
                    )
                }
            } else if (!isChatMuted(msg.chatId)) {
                postMessageNotification(
                    msg = msg,
                    model = model,
                    chatTitle = obj.title.ifBlank { "Telegram" },
                )
            }
        } else {
            if (!isChatMuted(msg.chatId)) {
                postMessageNotification(
                    msg = msg,
                    model = model,
                    chatTitle = "Telegram",
                )
            }
        }
    }

    /**
     * Single post site for incoming-message notifications. Re-checks
     * the open-chat gate at post time: the GetChat callback above is
     * async, and the chat may have opened mid-round-trip.
     */
    private fun postMessageNotification(
        msg: TdApi.Message,
        model: MessageModel,
        chatTitle: String,
        isSoundMuted: Boolean = false,
        customSoundUri: String? = null,
    ) {
        if (msg.chatId == openChatId) return
        val senderKey =
            when (val sender = msg.senderId) {
                is TdApi.MessageSenderUser -> "user:${sender.userId}"
                is TdApi.MessageSenderChat -> "chat:${sender.chatId}"
                else -> "chat:${msg.chatId}"
            }
        val timestampMs = if (msg.date > 0) msg.date.toLong() * 1000L else System.currentTimeMillis()
        NotificationHelper.showIncomingMessageNotification(
            context = context,
            notification =
                com.teleflip.app.notifications.IncomingMessageNotification(
                    chatId = msg.chatId,
                    chatTitle = chatTitle,
                    senderKey = senderKey,
                    senderName = model.senderName,
                    messageText = model.text,
                    timestampMs = timestampMs,
                    isSoundMuted = isSoundMuted,
                    customSoundUri = customSoundUri,
                ),
        )
    }

    private fun handleMessagesList(msgs: Array<TdApi.Message>) {
        if (msgs.isEmpty()) return
        val chatId = msgs.first().chatId
        val existing = _messages.value[chatId].orEmpty()
        val existingMap = existing.associateBy { it.id }
        val chat = _chats.value.find { it.id == chatId }
        val pinnedIds = chat?.getEffectivePinnedMessageIds() ?: emptyList()

        val list =
            msgs.reversed()
                .filterNot { it.schedulingState != null || replacedMessageIds.containsKey(it.chatId to it.id) }
                .map { msg ->
                    val model = toMessageModel(msg)
                    val wasPinned = existingMap[msg.id]?.isPinned == true || pinnedIds.contains(msg.id) || msg.isPinned
                    if (wasPinned) model.copy(isPinned = true) else model
                }

        val unresolvedReplyIds = mutableSetOf<Long>()
        _messages.update { current ->
            val currentExisting = current[chatId].orEmpty()
            val rawMerged = (currentExisting + list).distinctBy { it.id }.sortedBy { it.id }
            val byId = rawMerged.associateBy { it.id }
            val merged =
                rawMerged.map { item ->
                    val resolvedPath = downloadedFilePaths[item.mediaFileId] ?: item.mediaFilePath
                    val resolvedPreview =
                        if (item.replyToMessageId != 0L && item.replyToPreview.isBlank()) {
                            val target = byId[item.replyToMessageId]
                            if (target != null) {
                                val snippet = target.text.ifBlank { target.mediaCaption }.replace('\n', ' ').trim().take(40)
                                "${target.senderName}: $snippet"
                            } else {
                                unresolvedReplyIds.add(item.replyToMessageId)
                                item.replyToPreview
                            }
                        } else {
                            item.replyToPreview
                        }
                    copyIfResolved(item, resolvedPath, resolvedPreview)
                }
            if (merged == currentExisting) current else current + (chatId to merged)
        }

        syncPinnedMessagesToChat(chatId, chat)

        unresolvedReplyIds.forEach { replyId ->
            resolveReplyPreviewAsync(chatId, replyId)
        }
    }

    /**
     * Perf round 2: only copy when something actually resolved —
     * the history merge maps over the chat's whole retained
     * history per page, and copying every model each time is
     * pure allocation churn on the 48 MiB heap.
     */
    private fun copyIfResolved(
        item: MessageModel,
        resolvedPath: String?,
        resolvedPreview: String,
    ): MessageModel =
        if (resolvedPath == item.mediaFilePath && resolvedPreview == item.replyToPreview) {
            item
        } else {
            item.copy(mediaFilePath = resolvedPath, replyToPreview = resolvedPreview)
        }

    private fun syncPinnedMessagesToChat(
        chatId: Long,
        chat: ChatModel?,
    ) {
        if (chat == null) return
        val allPinnedMsgIds = _messages.value[chatId].orEmpty().filter { it.isPinned }.map { it.id }
        if (allPinnedMsgIds.isNotEmpty()) {
            val updatedPinnedIds = (chat.getEffectivePinnedMessageIds() + allPinnedMsgIds).distinct()
            if (updatedPinnedIds != chat.pinnedMessageIds) {
                synchronized(chatMap) {
                    val existingChat = chatMap[chatId] ?: chat
                    chatMap[chatId] =
                        existingChat.copy(
                            pinnedMessageIds = updatedPinnedIds,
                            pinnedMessageId = updatedPinnedIds.lastOrNull() ?: existingChat.pinnedMessageId,
                        )
                }
                _chats.value = synchronized(chatMap) { chatMap.values.toList() }
            }
        }
    }

    private fun removeDownloadProgress(fileId: Int) {
        lastProgressEmittedAtMs.remove(fileId)
        lastProgressEmittedPercent.remove(fileId)
        _downloadProgress.update { it - fileId }
    }

    private fun handleFileUpdate(file: TdApi.File) {
        if (localFilePath(file) != null) avatarDownloadsInFlight.remove(file.id)
        fileUpdateListeners.forEach { listener ->
            try {
                listener(file)
            } catch (e: Exception) {
                Log.e(tag, "Error in fileUpdateListener: ${e.message}")
            }
        }

        val path = localFilePath(file)
        if (path != null) {
            pausedDownloadIds.remove(file.id)
            downloadedFilePaths[file.id] = path
            downloadProgressSizes.remove(file.id)
            removeDownloadProgress(file.id)
            clearPendingDownload(file.id)
            fileDownloadWaiters.remove(file.id)?.forEach { it.complete(path) }
        } else {
            downloadedFilePaths.remove(file.id)
            file.local?.let { local ->
                val paused = file.id in pausedDownloadIds
                if (local.isDownloadingActive || paused) {
                    val size = local.downloadedSize
                    downloadProgressSizes.compute(file.id) { _, old ->
                        if (old == null || size > old) size else old
                    }
                    val total = if (file.expectedSize > 0) file.expectedSize else file.size
                    val percent = DownloadProgressFormatter.percentOf(size, total)
                    val now = System.currentTimeMillis()
                    if (shouldEmitProgress(now, lastProgressEmittedAtMs[file.id], lastProgressEmittedPercent[file.id], percent)) {
                        lastProgressEmittedAtMs[file.id] = now
                        lastProgressEmittedPercent[file.id] = percent
                        _downloadProgress.update {
                            it + (file.id to DownloadProgress(file.id, size, total, true, paused))
                        }
                    }
                }
            }
            if (file.local?.isDownloadingActive == true || file.id in pausedDownloadIds) return
        }
        customEmojiCache.replaceAll { _, item -> if (item.fileId == file.id) item.copy(filePath = path) else item }
        synchronized(pendingChats) {
            pendingChats.replaceAll { _, chat -> if (chat.avatarFileId == file.id) chat.copy(avatarPath = path) else chat }
        }
        var chatUpdated = false
        synchronized(chatMap) {
            for ((id, chat) in chatMap) {
                if (chat.avatarFileId == file.id && chat.avatarPath != path) {
                    chatMap[id] = chat.copy(avatarPath = path)
                    chatUpdated = true
                }
            }
        }
        if (chatUpdated) {
            _chats.value = synchronized(chatMap) { chatMap.values.toList() }
        }
        _messages.update { current ->
            fun matches(m: MessageModel) =
                (m.mediaFileId == file.id && m.mediaFilePath != path) ||
                    (m.linkPreview?.photoFileId == file.id && m.linkPreview.photoFilePath != path)
            val hasMatch = current.values.any { list -> list.any(::matches) }
            if (!hasMatch) {
                current
            } else {
                current.mapValues { (_, messages) ->
                    if (messages.none(::matches)) {
                        messages
                    } else {
                        messages.map { m ->
                            if (!matches(m)) {
                                m
                            } else {
                                m.copy(
                                    mediaFilePath = if (m.mediaFileId == file.id) path else m.mediaFilePath,
                                    linkPreview =
                                        m.linkPreview?.let { lp ->
                                            if (lp.photoFileId == file.id) lp.copy(photoFilePath = path) else lp
                                        },
                                )
                            }
                        }
                    }
                }
            }
        }
        if (path != null && com.teleflip.app.storage.StorageManager.isSaveToDownloadsEnabled(context)) {
            scope.launch(Dispatchers.IO) {
                try {
                    val source = File(path)
                    val destination = File(com.teleflip.app.storage.StorageManager.getDownloadDirectory(context), source.name)
                    if (!destination.exists()) source.copyTo(destination)
                } catch (e: Exception) {
                    Log.w(tag, "Could not save downloaded media: ${e.message}")
                }
            }
        }
    }

    private fun extractLinkPreview(content: TdApi.MessageContent?): LinkPreviewSummary? {
        val preview = (content as? TdApi.MessageText)?.linkPreview ?: return null
        // B2 step 3: a photo preview's image, sized for the flip
        // screen. An already-downloaded size wins (no re-fetch);
        // otherwise resolveFile applies the same auto-download gate
        // (mode + size cap) as message photos, and handleFileUpdate
        // fills photoFilePath in when the download lands. Other
        // preview types (video, animation, ...) keep the text card.
        val photoInfo =
            (preview.type as? TdApi.LinkPreviewTypePhoto)?.photo?.sizes
                ?.takeIf { it.isNotEmpty() }
                ?.let { sizes ->
                    val downloaded = sizes.lastOrNull { localFilePath(it.photo) != null }
                    if (downloaded != null) {
                        Pair(downloaded.photo.id, localFilePath(downloaded.photo))
                    } else {
                        val idx = LinkPreviewSummary.choosePhotoSizeIndex(sizes.map { it.width })
                        resolveFile(sizes.getOrNull(idx)?.photo)
                    }
                } ?: Pair(0, null)
        val summary =
            LinkPreviewSummary(
                url = preview.url.orEmpty(),
                displayUrl = preview.displayUrl.orEmpty(),
                siteName = preview.siteName.orEmpty(),
                title = preview.title.orEmpty(),
                description = preview.description?.text.orEmpty(),
                author = preview.author.orEmpty(),
                showAboveText = preview.showAboveText,
                photoFileId = photoInfo.first,
                photoFilePath = photoInfo.second,
            )
        return summary.takeIf { it.hasContent }
    }

    private fun extractStarCount(content: TdApi.MessageContent?): Long {
        if (content == null) return 0L
        return if (content.constructor == TdApi.MessagePaidMedia.CONSTRUCTOR) {
            (content as TdApi.MessagePaidMedia).starCount
        } else {
            0L
        }
    }

    private fun extractIsPaidMediaLocked(content: TdApi.MessageContent?): Boolean {
        if (content == null) return false
        if (content.constructor == TdApi.MessagePaidMedia.CONSTRUCTOR) {
            val paidMedia = content as TdApi.MessagePaidMedia
            if (paidMedia.media.isEmpty()) return true
            return paidMedia.media.any { it.constructor == TdApi.PaidMediaPreview.CONSTRUCTOR }
        }
        return false
    }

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
        ) : InvoiceQuote()

        data class Unsupported(
            val chatId: Long,
            val messageId: Long,
            val details: InvoicePaymentPolicy.UnsupportedCheckout,
        ) : InvoiceQuote()
    }

    data class PaymentReceiptSummary(
        val details: InvoicePaymentPolicy.ReceiptDetails,
    )

    private val paidMediaQuotes = java.util.concurrent.ConcurrentHashMap<String, PaidMediaQuote>()
    private val invoiceQuotes = java.util.concurrent.ConcurrentHashMap<String, InvoiceQuote.Stars>()

    fun quotePaidMedia(
        chatId: Long,
        messageId: Long,
        callback: (PaidMediaQuote?, String?) -> Unit,
    ) {
        val client =
            tdClient ?: run {
                callback(null, "TDLib is not initialized")
                return
            }
        client.send(TdApi.GetPaymentForm(TdApi.InputInvoiceMessage(chatId, messageId), null)) { result ->
            val form = result as? TdApi.PaymentForm
            val stars = (form?.type as? TdApi.PaymentFormTypeStars)?.starCount
            if (form != null && stars != null && stars > 0) {
                val now = elapsedRealtimeMs()
                paidMediaQuotes.entries.removeAll { now - it.value.createdAt > InvoicePaymentPolicy.QUOTE_TTL_MS }
                val quote = PaidMediaQuote(java.util.UUID.randomUUID().toString(), chatId, messageId, stars, form.id, now)
                paidMediaQuotes[quote.token] = quote
                callback(quote, null)
            } else {
                callback(null, (result as? TdApi.Error)?.message ?: "This media has no supported Stars payment form")
            }
        }
    }

    fun purchasePaidMedia(
        quote: PaidMediaQuote,
        callback: (Boolean, String?) -> Unit,
    ) {
        purchasePaidMediaWithResult(quote) { result ->
            when (result) {
                is StarsPurchaseResult.Success -> callback(true, null)
                is StarsPurchaseResult.Failure -> callback(false, result.message)
            }
        }
    }

    fun purchasePaidMediaWithResult(
        quote: PaidMediaQuote,
        callback: (StarsPurchaseResult) -> Unit,
    ) {
        val client =
            tdClient ?: run {
                callback(
                    StarsPurchaseResult.Failure(
                        kind = StarsPaymentErrorKind.NOT_INITIALIZED,
                        message = "TDLib is not initialized",
                        requiredStars = quote.stars,
                    ),
                )
                return
            }
        if (!paidMediaQuotes.remove(quote.token, quote) || elapsedRealtimeMs() - quote.createdAt > InvoicePaymentPolicy.QUOTE_TTL_MS) {
            callback(
                StarsPurchaseResult.Failure(
                    kind = StarsPaymentErrorKind.QUOTE_EXPIRED,
                    message = "Payment confirmation expired. Please check the price again.",
                    requiredStars = quote.stars,
                ),
            )
            return
        }
        paidMediaQuotes.entries.removeAll { it.value.chatId == quote.chatId && it.value.messageId == quote.messageId }
        // Consuming the form prevents repeated taps from sending the same payment twice.
        client.send(TdApi.SendPaymentForm(TdApi.InputInvoiceMessage(quote.chatId, quote.messageId), quote.formId, "", "", null, 0L)) { result ->
            if (result is TdApi.PaymentResult && result.success) {
                unlockPaidMedia(quote.chatId, quote.messageId)
                callback(StarsPurchaseResult.Success)
            } else {
                val failure = classifyStarsPaymentError(result, quote.stars)
                if (failure.kind == StarsPaymentErrorKind.INSUFFICIENT_STARS &&
                    elapsedRealtimeMs() - quote.createdAt <= InvoicePaymentPolicy.QUOTE_TTL_MS
                ) {
                    // Preserve the active quote when balance is too low so the user can retry after topping up.
                    paidMediaQuotes[quote.token] = quote
                }
                callback(failure)
            }
        }
    }

    fun openPremiumBotChat(onResult: (ChatModel?, String?) -> Unit) {
        val client =
            tdClient ?: run {
                onResult(null, "TDLib is not initialized")
                return
            }
        client.send(TdApi.SearchPublicChat(PREMIUM_BOT_USERNAME)) { result ->
            when (result) {
                is TdApi.Chat -> onResult(cacheCreatedChat(result), null)
                is TdApi.Error -> onResult(null, result.message.ifBlank { "Could not open @$PREMIUM_BOT_USERNAME" })
                else -> onResult(null, "Could not open @$PREMIUM_BOT_USERNAME")
            }
        }
    }

    fun quoteInvoice(
        chatId: Long,
        messageId: Long,
        callback: (InvoiceQuote?, String?) -> Unit,
    ) {
        val client =
            tdClient ?: run {
                callback(null, "TDLib is not initialized")
                return
            }
        client.send(TdApi.GetPaymentForm(TdApi.InputInvoiceMessage(chatId, messageId), null)) { result ->
            val form = result as? TdApi.PaymentForm
            if (form == null) {
                callback(null, (result as? TdApi.Error)?.message ?: "Unable to load payment form")
                return@send
            }
            val title = form.productInfo?.title.orEmpty()
            val description = form.productInfo?.description?.text.orEmpty()
            when (val formType = form.type) {
                is TdApi.PaymentFormTypeStars -> {
                    if (formType.starCount <= 0L) {
                        callback(null, "Invalid Stars price returned by server")
                        return@send
                    }
                    val now = elapsedRealtimeMs()
                    invoiceQuotes.entries.removeAll { now - it.value.createdAt > InvoicePaymentPolicy.QUOTE_TTL_MS }
                    val quote =
                        InvoiceQuote.Stars(
                            token = java.util.UUID.randomUUID().toString(),
                            chatId = chatId,
                            messageId = messageId,
                            formId = form.id,
                            stars = formType.starCount,
                            title = title,
                            description = description,
                            sellerBotUserId = form.sellerBotUserId,
                            createdAt = now,
                        )
                    invoiceQuotes[quote.token] = quote
                    callback(quote, null)
                }
                is TdApi.PaymentFormTypeRegular -> {
                    val invoice = formType.invoice
                    val parts =
                        invoice?.priceParts?.map {
                            InvoicePaymentPolicy.PricePart(it.label.orEmpty(), it.amount)
                        }.orEmpty()
                    val details =
                        InvoicePaymentPolicy.UnsupportedCheckout(
                            title = title,
                            description = description,
                            currency = invoice?.currency.orEmpty(),
                            totalAmount = parts.sumOf { it.amount },
                            priceParts = parts,
                            isTest = invoice?.isTest ?: false,
                            subscriptionPeriodSeconds = invoice?.subscriptionPeriod ?: 0,
                            isStarSubscription = false,
                        )
                    callback(InvoiceQuote.Unsupported(chatId, messageId, details), null)
                }
                is TdApi.PaymentFormTypeStarSubscription -> {
                    val pricing = formType.pricing
                    val details =
                        InvoicePaymentPolicy.UnsupportedCheckout(
                            title = title,
                            description = description,
                            currency = InvoicePaymentPolicy.STARS_CURRENCY,
                            totalAmount = pricing?.starCount ?: 0L,
                            subscriptionPeriodSeconds = pricing?.period ?: 0,
                            isStarSubscription = true,
                        )
                    callback(InvoiceQuote.Unsupported(chatId, messageId, details), null)
                }
                else -> callback(null, "Unsupported payment form type")
            }
        }
    }

    fun purchaseInvoice(
        quote: InvoiceQuote.Stars,
        callback: (Boolean, String?) -> Unit,
    ) {
        purchaseInvoiceWithResult(quote) { result ->
            when (result) {
                is StarsPurchaseResult.Success -> callback(true, null)
                is StarsPurchaseResult.Failure -> callback(false, result.message)
            }
        }
    }

    fun purchaseInvoiceWithResult(
        quote: InvoiceQuote.Stars,
        callback: (StarsPurchaseResult) -> Unit,
    ) {
        val client =
            tdClient ?: run {
                callback(
                    StarsPurchaseResult.Failure(
                        kind = StarsPaymentErrorKind.NOT_INITIALIZED,
                        message = "TDLib is not initialized",
                        requiredStars = quote.stars,
                    ),
                )
                return
            }
        val expired = elapsedRealtimeMs() - quote.createdAt > InvoicePaymentPolicy.QUOTE_TTL_MS
        if (!invoiceQuotes.remove(quote.token, quote) || expired) {
            callback(
                StarsPurchaseResult.Failure(
                    kind = StarsPaymentErrorKind.QUOTE_EXPIRED,
                    message = "Payment confirmation expired. Please check the price again.",
                    requiredStars = quote.stars,
                ),
            )
            return
        }
        invoiceQuotes.entries.removeAll { it.value.chatId == quote.chatId && it.value.messageId == quote.messageId }
        val inputInvoice = TdApi.InputInvoiceMessage(quote.chatId, quote.messageId)
        client.send(TdApi.SendPaymentForm(inputInvoice, quote.formId, "", "", null, 0L)) { result ->
            if (result is TdApi.PaymentResult && result.success) {
                refreshInvoiceMessage(quote.chatId, quote.messageId)
                callback(StarsPurchaseResult.Success)
            } else {
                val failure = classifyStarsPaymentError(result, quote.stars, InvoicePaymentPolicy::paymentFailureMessage)
                if (failure.kind == StarsPaymentErrorKind.INSUFFICIENT_STARS &&
                    elapsedRealtimeMs() - quote.createdAt <= InvoicePaymentPolicy.QUOTE_TTL_MS
                ) {
                    invoiceQuotes[quote.token] = quote
                }
                callback(failure)
            }
        }
    }

    fun refreshInvoiceMessage(
        chatId: Long,
        messageId: Long,
        callback: ((MessageModel?) -> Unit)? = null,
    ) {
        val client =
            tdClient ?: run {
                callback?.invoke(null)
                return
            }
        client.send(TdApi.GetMessage(chatId, messageId)) { result ->
            val msg = result as? TdApi.Message
            val content = msg?.content
            if (msg != null && content != null) {
                handleMessageContentUpdated(chatId, messageId, content)
                val receiptMessageId = (content as? TdApi.MessageInvoice)?.receiptMessageId ?: 0L
                if (receiptMessageId != 0L) {
                    fetchAndCacheReceiptMessage(chatId, receiptMessageId)
                }
                val updated = _messages.value[chatId]?.find { it.id == messageId } ?: toMessageModel(msg)
                callback?.invoke(updated)
            } else {
                callback?.invoke(null)
            }
        }
    }

    private fun fetchAndCacheReceiptMessage(
        chatId: Long,
        receiptMessageId: Long,
    ) {
        val client = tdClient ?: return
        client.send(TdApi.GetMessage(chatId, receiptMessageId)) { result ->
            val receiptMsg = result as? TdApi.Message ?: return@send
            val receiptModel = toMessageModel(receiptMsg)
            _messages.update { current ->
                val list = current[chatId].orEmpty()
                if (list.any { it.id == receiptModel.id }) {
                    current + (chatId to list.map { if (it.id == receiptModel.id) receiptModel else it })
                } else {
                    current + (chatId to (list + receiptModel))
                }
            }
        }
    }

    fun loadPaymentReceipt(
        chatId: Long,
        messageId: Long,
        fallbackTitle: String = "",
        fallbackSeller: String = "",
        callback: (PaymentReceiptSummary?, String?) -> Unit,
    ) {
        val client =
            tdClient ?: run {
                callback(null, "TDLib is not initialized")
                return
            }
        client.send(TdApi.GetPaymentReceipt(chatId, messageId)) { result ->
            val receipt = result as? TdApi.PaymentReceipt
            if (receipt == null) {
                callback(null, (result as? TdApi.Error)?.message ?: "Unable to load payment receipt")
                return@send
            }
            resolveSellerName(receipt.sellerBotUserId, fallbackSeller) { sellerName ->
                callback(buildPaymentReceiptSummary(receipt, fallbackTitle, sellerName), null)
            }
        }
    }

    private fun resolveSellerName(
        sellerBotUserId: Long,
        fallbackSeller: String,
        callback: (String) -> Unit,
    ) {
        val cached = userCache[sellerBotUserId]
        if (cached != null) {
            val fullName = "${cached.firstName} ${cached.lastName.orEmpty()}".trim()
            callback(fullName.ifBlank { fallbackSeller.ifBlank { "Bot #$sellerBotUserId" } })
            return
        }
        val client = tdClient
        if (client == null || sellerBotUserId <= 0L) {
            callback(fallbackSeller.ifBlank { "Telegram Bot" })
            return
        }
        client.send(TdApi.GetUser(sellerBotUserId)) { userObj ->
            val user = userObj as? TdApi.User
            if (user != null) {
                userCache[user.id] = user
                val fullName = "${user.firstName} ${user.lastName.orEmpty()}".trim()
                callback(fullName.ifBlank { fallbackSeller.ifBlank { "Bot #$sellerBotUserId" } })
            } else {
                callback(fallbackSeller.ifBlank { "Bot #$sellerBotUserId" })
            }
        }
    }

    private fun buildPaymentReceiptSummary(
        receipt: TdApi.PaymentReceipt,
        fallbackTitle: String,
        sellerName: String,
    ): PaymentReceiptSummary {
        val title = receipt.productInfo?.title.orEmpty().ifBlank { fallbackTitle }
        val amountText: String
        var transactionId = ""
        var credentialsTitle = ""
        when (val receiptType = receipt.type) {
            is TdApi.PaymentReceiptTypeStars -> {
                amountText = InvoicePaymentPolicy.formatAmount(InvoicePaymentPolicy.STARS_CURRENCY, receiptType.starCount)
                transactionId = receiptType.transactionId.orEmpty()
            }
            is TdApi.PaymentReceiptTypeRegular -> {
                val invoice = receiptType.invoice
                val total = (invoice?.priceParts?.sumOf { it.amount } ?: 0L) + receiptType.tipAmount
                amountText = InvoicePaymentPolicy.formatAmount(invoice?.currency.orEmpty(), total)
                credentialsTitle = receiptType.credentialsTitle.orEmpty()
            }
            else -> {
                amountText = "Paid"
            }
        }
        return PaymentReceiptSummary(
            InvoicePaymentPolicy.ReceiptDetails(
                title = title,
                sellerName = sellerName,
                dateSeconds = receipt.date,
                amountText = amountText,
                transactionId = transactionId,
                credentialsTitle = credentialsTitle,
            ),
        )
    }

    data class SubscriptionInviteQuote(
        val token: String,
        val inviteLink: String,
        val stars: Long,
        val periodSeconds: Int,
        val formId: Long,
        val createdAt: Long,
    )

    private val subscriptionInviteQuotes = java.util.concurrent.ConcurrentHashMap<String, SubscriptionInviteQuote>()

    internal var subscriptionQuoteClock: () -> Long = { SystemClock.elapsedRealtime() }

    fun quoteSubscriptionInvite(
        inviteLink: String,
        callback: (SubscriptionInviteQuote?, String?) -> Unit,
    ) {
        val client =
            tdClient ?: run {
                callback(null, "TDLib is not initialized")
                return
            }
        val normalizedLink = inviteLink.trim()
        if (normalizedLink.isEmpty()) {
            callback(null, "Invalid invite link")
            return
        }
        val invoice = TdApi.InputInvoiceTelegram(TdApi.TelegramPaymentPurposeJoinChat(normalizedLink))
        client.send(TdApi.GetPaymentForm(invoice, null)) { result ->
            val form = result as? TdApi.PaymentForm
            val starSubscription = form?.type as? TdApi.PaymentFormTypeStarSubscription
            val starPayment = form?.type as? TdApi.PaymentFormTypeStars
            val stars = starSubscription?.pricing?.starCount ?: starPayment?.starCount
            val period =
                starSubscription?.pricing?.period?.takeIf { it > 0 }
                    ?: com.teleflip.app.model.StarSubscriptionPolicy.DEFAULT_PERIOD_SECONDS
            if (form != null && stars != null && stars > 0) {
                val now = subscriptionQuoteClock()
                val expiry = com.teleflip.app.model.StarSubscriptionPolicy.QUOTE_EXPIRY_MS
                subscriptionInviteQuotes.entries.removeAll { now - it.value.createdAt > expiry }
                val quote =
                    SubscriptionInviteQuote(
                        token = java.util.UUID.randomUUID().toString(),
                        inviteLink = normalizedLink,
                        stars = stars,
                        periodSeconds = period,
                        formId = form.id,
                        createdAt = now,
                    )
                subscriptionInviteQuotes[quote.token] = quote
                callback(quote, null)
            } else {
                callback(
                    null,
                    com.teleflip.app.model.StarSubscriptionPolicy.plainCheckoutError(
                        (result as? TdApi.Error)?.message
                            ?: "This invite has no supported Stars subscription payment form",
                    ),
                )
            }
        }
    }

    fun purchaseSubscriptionInvite(
        quote: SubscriptionInviteQuote,
        callback: (Boolean, String?) -> Unit,
    ) {
        purchaseSubscriptionInviteWithResult(quote) { result ->
            when (result) {
                is StarsPurchaseResult.Success -> callback(true, null)
                is StarsPurchaseResult.Failure -> callback(false, result.message)
            }
        }
    }

    fun purchaseSubscriptionInviteWithResult(
        quote: SubscriptionInviteQuote,
        callback: (StarsPurchaseResult) -> Unit,
    ) {
        val client =
            tdClient ?: run {
                callback(
                    StarsPurchaseResult.Failure(
                        kind = StarsPaymentErrorKind.NOT_INITIALIZED,
                        message = "TDLib is not initialized",
                        requiredStars = quote.stars,
                    ),
                )
                return
            }
        val now = subscriptionQuoteClock()
        val expiry = com.teleflip.app.model.StarSubscriptionPolicy.QUOTE_EXPIRY_MS
        if (!subscriptionInviteQuotes.remove(quote.token, quote) || now - quote.createdAt > expiry) {
            callback(
                StarsPurchaseResult.Failure(
                    kind = StarsPaymentErrorKind.QUOTE_EXPIRED,
                    message = "Payment confirmation expired. Please check the price again.",
                    requiredStars = quote.stars,
                ),
            )
            return
        }
        subscriptionInviteQuotes.entries.removeAll { it.value.inviteLink == quote.inviteLink }
        val invoice = TdApi.InputInvoiceTelegram(TdApi.TelegramPaymentPurposeJoinChat(quote.inviteLink))
        client.send(TdApi.SendPaymentForm(invoice, quote.formId, "", "", null, 0L)) { result ->
            if (result is TdApi.PaymentResult && result.success) {
                callback(StarsPurchaseResult.Success)
            } else {
                val failure =
                    classifyStarsPaymentError(result, quote.stars) { rawError, _ ->
                        com.teleflip.app.model.StarSubscriptionPolicy.plainCheckoutError(rawError)
                    }
                if (failure.kind == StarsPaymentErrorKind.INSUFFICIENT_STARS &&
                    subscriptionQuoteClock() - quote.createdAt <= expiry
                ) {
                    subscriptionInviteQuotes[quote.token] = quote
                }
                callback(failure)
            }
        }
    }

    fun unlockPaidMedia(
        chatId: Long,
        messageId: Long,
        callback: ((Boolean) -> Unit)? = null,
    ) {
        val client = tdClient
        if (client == null) {
            callback?.invoke(false)
            return
        }
        client.send(TdApi.GetMessage(chatId, messageId)) { result ->
            val content = (result as? TdApi.Message)?.content as? TdApi.MessagePaidMedia
            val available = content != null && !extractIsPaidMediaLocked(content)
            if (content != null) handleMessageContentUpdated(chatId, messageId, content)
            callback?.invoke(available)
        }
    }

    private fun extractMediaCaption(content: TdApi.MessageContent?): String {
        val formattedText =
            when (content) {
                is TdApi.MessagePhoto -> content.caption
                is TdApi.MessageDocument -> content.caption
                is TdApi.MessageVideo -> content.caption
                is TdApi.MessageAnimation -> content.caption
                is TdApi.MessageAudio -> content.caption
                is TdApi.MessagePaidMedia -> content.caption
                else -> null
            }
        return formattedText?.text.orEmpty()
    }

    private fun extractMediaFileInfo(content: TdApi.MessageContent?): Pair<Int, String?> {
        if (content == null) return Pair(0, null)
        return when (content.constructor) {
            TdApi.MessagePhoto.CONSTRUCTOR -> {
                val photo = content as TdApi.MessagePhoto
                val sizes = photo.photo.sizes
                val downloadedSize = sizes.lastOrNull { localFilePath(it.photo) != null }
                if (downloadedSize != null) {
                    Pair(downloadedSize.photo.id, localFilePath(downloadedSize.photo))
                } else {
                    val targetSize =
                        sizes.find { it.type == "m" || it.type == "x" }
                            ?: sizes.maxByOrNull { it.width.toLong() * it.height }
                    resolveFile(targetSize?.photo)
                }
            }
            TdApi.MessageVoiceNote.CONSTRUCTOR -> {
                val voice = (content as TdApi.MessageVoiceNote).voiceNote.voice
                resolveFile(voice)
            }
            TdApi.MessageAudio.CONSTRUCTOR -> {
                val audio = (content as TdApi.MessageAudio).audio.audio
                resolveFile(audio)
            }
            TdApi.MessageAnimation.CONSTRUCTOR -> {
                val anim = (content as TdApi.MessageAnimation).animation
                resolveFile(anim.animation)
            }
            TdApi.MessageSticker.CONSTRUCTOR -> {
                val sticker = (content as TdApi.MessageSticker).sticker
                resolveFile(sticker?.sticker)
            }
            TdApi.MessageVideo.CONSTRUCTOR -> {
                val video = (content as TdApi.MessageVideo).video
                resolveFile(video.video)
            }
            TdApi.MessageVideoNote.CONSTRUCTOR -> {
                val videoNote = (content as TdApi.MessageVideoNote).videoNote
                resolveFile(videoNote.video)
            }
            TdApi.MessageDocument.CONSTRUCTOR -> {
                val doc = (content as TdApi.MessageDocument).document
                resolveFile(doc.document)
            }
            TdApi.MessagePaidMedia.CONSTRUCTOR -> {
                val paidMedia = content as TdApi.MessagePaidMedia
                for (m in paidMedia.media) {
                    when (m.constructor) {
                        TdApi.PaidMediaPhoto.CONSTRUCTOR -> {
                            val photo = (m as TdApi.PaidMediaPhoto).photo
                            val size = photo.sizes.lastOrNull()
                            if (size != null) return resolveFile(size.photo)
                        }
                        TdApi.PaidMediaVideo.CONSTRUCTOR -> {
                            val video = (m as TdApi.PaidMediaVideo).video
                            if (video != null) return resolveFile(video.video)
                        }
                    }
                }
                Pair(0, null)
            }
            TdApi.MessageInvoice.CONSTRUCTOR -> {
                val sizes = (content as TdApi.MessageInvoice).productInfo?.photo?.sizes.orEmpty()
                val downloadedSize = sizes.lastOrNull { localFilePath(it.photo) != null }
                if (downloadedSize != null) {
                    Pair(downloadedSize.photo.id, localFilePath(downloadedSize.photo))
                } else {
                    val targetSize =
                        sizes.find { it.type == "m" || it.type == "x" }
                            ?: sizes.maxByOrNull { it.width.toLong() * it.height }
                    resolveFile(targetSize?.photo)
                }
            }
            else -> Pair(0, null)
        }
    }

    private val downloadedFilePaths = BoundedCache<Int, String>(DOWNLOADED_PATH_CACHE_LIMIT)

    private fun localFilePath(file: TdApi.File): String? =
        file.local?.let { local ->
            val rawPath = local.path.takeIf { local.isDownloadingCompleted && it.isNotBlank() } ?: return@let null
            val resolved = com.teleflip.app.storage.FallbackMediaResolver.resolvePath(context, rawPath)
            if (resolved != null && File(resolved).isFile) {
                resolved
            } else if (File(rawPath).isFile) {
                rawPath
            } else {
                null
            }
        }

    private fun resolveFile(f: TdApi.File?): Pair<Int, String?> {
        if (f == null) return Pair(0, null)
        val candidatePath =
            downloadedFilePaths[f.id]?.let {
                val resolved = com.teleflip.app.storage.FallbackMediaResolver.resolvePath(context, it)
                if (resolved != null && File(resolved).isFile) {
                    resolved
                } else if (File(it).isFile) {
                    it
                } else {
                    null
                }
            }
        val path = localFilePath(f) ?: candidatePath
        if (path != null) return Pair(f.id, path)
        val fileBytes = if (f.expectedSize > 0) f.expectedSize else f.size
        if (f.local?.canBeDownloaded == true &&
            !f.local.isDownloadingActive &&
            fileBytes <= 15L * 1024L * 1024L &&
            com.teleflip.app.storage.StorageManager.shouldAutoDownloadMedia(context)
        ) {
            requestFileDownload(f.id)
        }
        return Pair(f.id, candidatePath)
    }

    fun deleteMessage(
        chatId: Long,
        messageId: Long,
    ) {
        scope.launch {
            try {
                sendQuery(TdApi.DeleteMessages(chatId, longArrayOf(messageId), true))
                _messages.update { it + (chatId to it[chatId].orEmpty().filter { message -> message.id != messageId }) }
            } catch (e: Exception) {
                reportOperationError(e.message ?: "Could not delete message")
            }
        }
    }

    // Refresh coordinates/live state on a content update; other
    // content types keep the row's existing location fields.
    private fun applyLocationFields(
        model: MessageModel,
        content: TdApi.MessageContent?,
    ): MessageModel =
        when (content) {
            is TdApi.MessageLocation ->
                model.copy(latitude = extractLatitude(content), longitude = extractLongitude(content))
            is TdApi.MessageVenue ->
                model.copy(
                    latitude = extractLatitude(content),
                    longitude = extractLongitude(content),
                    venueTitle = content.venue?.title ?: model.venueTitle,
                    venueAddress = content.venue?.address ?: model.venueAddress,
                )
            is TdApi.MessageLiveLocation ->
                model.copy(
                    latitude = extractLatitude(content),
                    longitude = extractLongitude(content),
                    livePeriodSeconds = content.location?.livePeriod ?: model.livePeriodSeconds,
                    liveExpiresInSeconds = content.expiresIn,
                )
            else -> model
        }

    // Static pin and live share carry coordinates in different
    // TDLib types (MessageLocation vs MessageLiveLocation.location).
    private fun extractLatitude(content: TdApi.MessageContent?): Double =
        when (content) {
            is TdApi.MessageLocation -> content.location?.latitude ?: 0.0
            is TdApi.MessageVenue -> content.venue?.location?.latitude ?: 0.0
            is TdApi.MessageLiveLocation -> content.location?.location?.latitude ?: 0.0
            else -> 0.0
        }

    private fun extractLongitude(content: TdApi.MessageContent?): Double =
        when (content) {
            is TdApi.MessageLocation -> content.location?.longitude ?: 0.0
            is TdApi.MessageVenue -> content.venue?.location?.longitude ?: 0.0
            is TdApi.MessageLiveLocation -> content.location?.location?.longitude ?: 0.0
            else -> 0.0
        }

    private fun applyInvoiceFields(
        model: MessageModel,
        content: TdApi.MessageContent?,
    ): MessageModel =
        when (content) {
            is TdApi.MessageInvoice ->
                model.copy(
                    invoiceTitle = content.productInfo?.title.orEmpty(),
                    invoiceDescription = content.productInfo?.description?.text.orEmpty(),
                    invoiceCurrency = content.currency.orEmpty(),
                    invoiceTotalAmount = content.totalAmount,
                    invoiceIsTest = content.isTest,
                    invoiceReceiptMessageId = content.receiptMessageId,
                )
            is TdApi.MessagePaymentSuccessful ->
                model.copy(
                    invoiceTitle = content.invoiceName.orEmpty(),
                    invoiceCurrency = content.currency.orEmpty(),
                    invoiceTotalAmount = content.totalAmount,
                    paymentReceiptInvoiceChatId = content.invoiceChatId,
                    paymentReceiptInvoiceMessageId = content.invoiceMessageId,
                    paymentReceiptIsRecurring = content.isRecurring,
                    paymentReceiptIsFirstRecurring = content.isFirstRecurring,
                )
            is TdApi.MessagePaymentSuccessfulBot ->
                model.copy(
                    invoiceCurrency = content.currency.orEmpty(),
                    invoiceTotalAmount = content.totalAmount,
                    paymentReceiptIsRecurring = content.isRecurring,
                    paymentReceiptIsFirstRecurring = content.isFirstRecurring,
                )
            else -> model
        }

    private fun isNonEditContentUpdate(content: TdApi.MessageContent): Boolean =
        when (content) {
            is TdApi.MessageLiveLocation,
            is TdApi.MessageInvoice,
            is TdApi.MessagePaymentSuccessful,
            is TdApi.MessagePaymentSuccessfulBot,
            -> true
            else -> false
        }

    private fun extractMediaType(content: TdApi.MessageContent?): MediaType {
        if (content == null) return MediaType.NONE
        return MEDIA_TYPE_BY_CONSTRUCTOR[content.constructor] ?: MediaType.NONE
    }

    private fun invoiceOrReceiptText(content: TdApi.MessageContent): String? =
        when (content.constructor) {
            TdApi.MessageInvoice.CONSTRUCTOR -> {
                val invoice = content as TdApi.MessageInvoice
                InvoicePaymentPolicy.formatInvoiceText(
                    InvoicePaymentPolicy.InvoiceDisplay(
                        title = invoice.productInfo?.title.orEmpty(),
                        description = invoice.productInfo?.description?.text.orEmpty(),
                        currency = invoice.currency.orEmpty(),
                        totalAmount = invoice.totalAmount,
                        isTest = invoice.isTest,
                        isPaid = invoice.receiptMessageId != 0L,
                    ),
                )
            }
            TdApi.MessagePaymentSuccessful.CONSTRUCTOR -> {
                val payment = content as TdApi.MessagePaymentSuccessful
                InvoicePaymentPolicy.formatReceiptText(
                    InvoicePaymentPolicy.ReceiptDisplay(
                        invoiceName = payment.invoiceName.orEmpty(),
                        currency = payment.currency.orEmpty(),
                        totalAmount = payment.totalAmount,
                        isRecurring = payment.isRecurring,
                        isFirstRecurring = payment.isFirstRecurring,
                    ),
                )
            }
            TdApi.MessagePaymentSuccessfulBot.CONSTRUCTOR -> {
                val payment = content as TdApi.MessagePaymentSuccessfulBot
                InvoicePaymentPolicy.formatReceiptText(
                    InvoicePaymentPolicy.ReceiptDisplay(
                        invoiceName = "",
                        currency = payment.currency.orEmpty(),
                        totalAmount = payment.totalAmount,
                        isRecurring = payment.isRecurring,
                        isFirstRecurring = payment.isFirstRecurring,
                    ),
                )
            }
            else -> null
        }

    /**
     * C13: giveaway, gift-code, gifted-Premium/Stars and
     * chat-boost message rows; null for other content.
     */
    private fun giveawayBoostText(content: TdApi.MessageContent): String? =
        when (content.constructor) {
            TdApi.MessageGiveaway.CONSTRUCTOR -> {
                val giveaway = content as TdApi.MessageGiveaway
                GiveawayBoostPolicy.giveawayLabel(
                    GiveawayBoostPolicy.Giveaway(
                        winnerCount = giveaway.winnerCount,
                        monthCount =
                            (
                                giveaway.prize as?
                                    TdApi.GiveawayPrizePremium
                            )
                                ?.monthCount ?: 0,
                        starCount =
                            (
                                giveaway.prize as?
                                    TdApi.GiveawayPrizeStars
                            )
                                ?.starCount ?: 0,
                        winnersSelectionDate =
                            giveaway.parameters?.winnersSelectionDate ?: 0,
                        prizeDescription =
                            giveaway.parameters?.prizeDescription.orEmpty(),
                        onlyNewMembers =
                            giveaway.parameters?.onlyNewMembers ?: false,
                    ),
                )
            }
            TdApi.MessageGiveawayWinners.CONSTRUCTOR -> {
                val winners = content as TdApi.MessageGiveawayWinners
                GiveawayBoostPolicy.winnersLabel(
                    GiveawayBoostPolicy.Winners(
                        winnerCount = winners.winnerCount,
                        monthCount =
                            (
                                winners.prize as?
                                    TdApi.GiveawayPrizePremium
                            )
                                ?.monthCount ?: 0,
                        starCount =
                            (
                                winners.prize as?
                                    TdApi.GiveawayPrizeStars
                            )
                                ?.starCount ?: 0,
                        unclaimedPrizeCount = winners.unclaimedPrizeCount,
                        wasRefunded = winners.wasRefunded,
                        prizeDescription = winners.prizeDescription.orEmpty(),
                    ),
                )
            }
            TdApi.MessageGiveawayCompleted.CONSTRUCTOR -> {
                val done = content as TdApi.MessageGiveawayCompleted
                GiveawayBoostPolicy.completedLabel(
                    done.winnerCount,
                    done.isStarGiveaway,
                    done.unclaimedPrizeCount,
                )
            }
            TdApi.MessageGiveawayCreated.CONSTRUCTOR -> {
                val created = content as TdApi.MessageGiveawayCreated
                if (created.starCount > 0) {
                    "🎁 [Stars giveaway created: ${created.starCount} Stars]"
                } else {
                    "🎁 [Giveaway created]"
                }
            }
            TdApi.MessageGiveawayPrizeStars.CONSTRUCTOR -> {
                val prize = content as TdApi.MessageGiveawayPrizeStars
                GiveawayBoostPolicy.starsLabel(
                    prize.starCount,
                    wonInGiveaway = true,
                    isUnclaimed = prize.isUnclaimed,
                )
            }
            else -> null
        }

    private fun giftBoostText(content: TdApi.MessageContent): String? =
        when (content.constructor) {
            TdApi.MessagePremiumGiftCode.CONSTRUCTOR -> {
                val gift = content as TdApi.MessagePremiumGiftCode
                GiveawayBoostPolicy.giftCodeLabel(
                    gift.monthCount,
                    gift.dayCount,
                    gift.isFromGiveaway,
                    gift.isUnclaimed,
                )
            }
            TdApi.MessageGiftedPremium.CONSTRUCTOR -> {
                val gift = content as TdApi.MessageGiftedPremium
                GiveawayBoostPolicy.giftedPremiumLabel(
                    gift.monthCount,
                    gift.dayCount,
                )
            }
            TdApi.MessageGiftedStars.CONSTRUCTOR ->
                GiveawayBoostPolicy.starsLabel(
                    (content as TdApi.MessageGiftedStars).starCount,
                    wonInGiveaway = false,
                )
            TdApi.MessageChatBoost.CONSTRUCTOR ->
                GiveawayBoostPolicy.boostLabel(
                    (content as TdApi.MessageChatBoost).boostCount,
                )
            else -> null
        }

    private fun extractMessageTextForMessage(msg: TdApi.Message?): String {
        if (msg == null) return ""
        val call = msg.content as? TdApi.MessageCall
        if (call != null) {
            return CallLabels.inlineCallMessageText(
                isOutgoing = msg.isOutgoing,
                isVideo = call.isVideo,
                discardReason = call.discardReason,
                durationSec = call.duration,
            )
        }
        return extractMessageText(msg.content)
    }

    private fun extractMessageText(content: TdApi.MessageContent?): String {
        if (content == null) return ""
        giveawayBoostText(content)?.let { return it }
        giftBoostText(content)?.let { return it }
        invoiceOrReceiptText(content)?.let { return it }
        return when (content.constructor) {
            TdApi.MessageText.CONSTRUCTOR -> (content as TdApi.MessageText).text.text
            TdApi.MessagePhoto.CONSTRUCTOR -> "📷 [Photo] " + (content as TdApi.MessagePhoto).caption.text
            TdApi.MessageContact.CONSTRUCTOR -> {
                val c = (content as TdApi.MessageContact).contact
                "Contact: ${c.firstName} ${c.lastName}\n${c.phoneNumber}".trim()
            }
            TdApi.MessageVoiceNote.CONSTRUCTOR -> "🎤 [Voice Note]"
            TdApi.MessageLocation.CONSTRUCTOR -> "📍 [Location]"
            TdApi.MessageVenue.CONSTRUCTOR -> {
                val venue = (content as TdApi.MessageVenue).venue
                VenuePolicy.label(venue?.title ?: "", venue?.address ?: "")
            }
            TdApi.MessageLiveLocation.CONSTRUCTOR ->
                if ((content as TdApi.MessageLiveLocation).expiresIn > 0) {
                    "📍 [Live location]"
                } else {
                    "📍 [Live location ended]"
                }
            TdApi.MessageAudio.CONSTRUCTOR -> "🎵 [Audio]"
            TdApi.MessageVideo.CONSTRUCTOR -> "📹 [Video] " + (content as TdApi.MessageVideo).caption.text
            TdApi.MessageVideoNote.CONSTRUCTOR -> "📹 [Video]"
            TdApi.MessageAnimation.CONSTRUCTOR -> "🎞️ [GIF] " + (content as TdApi.MessageAnimation).caption.text
            TdApi.MessagePoll.CONSTRUCTOR -> "📊 [Poll]"
            TdApi.MessageDocument.CONSTRUCTOR -> "📄 " + (content as TdApi.MessageDocument).document.fileName
            TdApi.MessageSticker.CONSTRUCTOR -> {
                val emoji = (content as TdApi.MessageSticker).sticker?.emoji ?: ""
                if (emoji.isNotBlank()) "🎨 [Sticker $emoji]" else "🎨 [Sticker]"
            }
            TdApi.MessagePaidMedia.CONSTRUCTOR -> {
                val paid = content as TdApi.MessagePaidMedia
                val isLocked = extractIsPaidMediaLocked(content)
                val lockTag = if (isLocked) "🔒 Locked" else "🔓 Unlocked"
                val cap = paid.caption.text
                val base = "⭐ ${paid.starCount} Stars • $lockTag"
                if (cap.isNotBlank()) "$base • $cap" else base
            }
            TdApi.MessageCall.CONSTRUCTOR -> {
                val call = content as TdApi.MessageCall
                CallLabels.inlineCallMessageText(
                    isOutgoing = false,
                    isVideo = call.isVideo,
                    discardReason = call.discardReason,
                    durationSec = call.duration,
                )
            }
            TdApi.MessagePinMessage.CONSTRUCTOR -> "📌 [Pinned a message]"
            TdApi.MessageChatAddMembers.CONSTRUCTOR -> "👥 [Added member(s)]"
            TdApi.MessageChatJoinByLink.CONSTRUCTOR -> "👥 [Joined via invite link]"
            TdApi.MessageChatJoinByRequest.CONSTRUCTOR -> "👥 [Joined the chat]"
            TdApi.MessageChatDeleteMember.CONSTRUCTOR -> "👤 [Left the chat]"
            TdApi.MessageChatChangeTitle.CONSTRUCTOR -> "✏️ [Changed title to \"${(content as TdApi.MessageChatChangeTitle).title}\"]"
            TdApi.MessageChatChangePhoto.CONSTRUCTOR -> "🖼️ [Changed chat photo]"
            TdApi.MessageChatDeletePhoto.CONSTRUCTOR -> "🖼️ [Removed chat photo]"
            TdApi.MessageScreenshotTaken.CONSTRUCTOR -> "📸 [Took a screenshot]"
            TdApi.MessageAnimatedEmoji.CONSTRUCTOR -> (content as TdApi.MessageAnimatedEmoji).emoji.ifBlank { "✨ [Emoji]" }
            TdApi.MessageDice.CONSTRUCTOR -> {
                val dice = content as TdApi.MessageDice
                DiceGamePolicy.resultLabel(dice.emoji, dice.value)
            }
            TdApi.MessageForumTopicCreated.CONSTRUCTOR -> "🧵 [Topic created: ${(content as TdApi.MessageForumTopicCreated).name}]"
            TdApi.MessageForumTopicEdited.CONSTRUCTOR -> "🧵 [Topic edited]"
            TdApi.MessageForumTopicIsClosedToggled.CONSTRUCTOR -> "🧵 [Topic status updated]"
            TdApi.MessageBasicGroupChatCreate.CONSTRUCTOR -> "👥 [Group created]"
            TdApi.MessageSupergroupChatCreate.CONSTRUCTOR -> "👥 [Chat created]"
            TdApi.MessageCustomServiceAction.CONSTRUCTOR -> (content as TdApi.MessageCustomServiceAction).text.ifBlank { "ℹ️ [Service message]" }
            else -> "[Message]"
        }
    }

    /**
     * Phone clock-format flag (phase109), read defensively: a context whose
     * resources are unavailable (mock contexts in unit tests) makes
     * [DateFormat.is24HourFormat] throw, so fall back to 24-hour — the
     * pre-phase109 rendering — instead of crashing the caller.
     */
    private fun is24HourClock(): Boolean = runCatching { DateFormat.is24HourFormat(context) }.getOrDefault(true)

    private fun formatTime(millis: Long): String = formatTimeOfDay(millis, is24HourClock())

    var activeProxyId: Int = 0

    fun getProxies(): List<ProxyItem> {
        return ProxyStorage.getProxies(context)
    }

    fun getEnabledProxy(): ProxyItem? {
        return ProxyStorage.getEnabledProxy(context)
    }

    private fun buildTdApiProxy(proxyItem: ProxyItem): TdApi.Proxy {
        val proxyType: TdApi.ProxyType =
            when (proxyItem.type) {
                ProxyType.SOCKS5 -> TdApi.ProxyTypeSocks5(proxyItem.username, proxyItem.password)
                ProxyType.MTPROTO -> TdApi.ProxyTypeMtproto(proxyItem.secret)
            }
        return TdApi.Proxy(proxyItem.server, proxyItem.port, proxyType)
    }

    fun applySavedProxy() {
        val enabledProxy = ProxyStorage.getEnabledProxy(context) ?: return
        scope.launch {
            try {
                val tdProxy = buildTdApiProxy(enabledProxy)
                val result = sendQuery(TdApi.AddProxy(tdProxy, true, ""))
                if (result is TdApi.AddedProxy) {
                    activeProxyId = result.id
                    sendQuery(TdApi.EnableProxy(result.id))
                    val updatedItem = enabledProxy.copy(id = result.id, isEnabled = true)
                    ProxyStorage.saveProxy(context, updatedItem)
                    com.teleflip.app.report.AdbReporter.reportInfo(
                        tag,
                        "Applied saved proxy id=${result.id} (${enabledProxy.server}:${enabledProxy.port})",
                    )
                }
            } catch (e: Exception) {
                com.teleflip.app.report.AdbReporter.reportError(tag, "Failed to apply saved proxy: ${e.message}")
            }
        }
    }

    fun addProxy(
        server: String,
        port: Int,
        type: ProxyType,
        username: String = "",
        password: String = "",
        secret: String = "",
        enableNow: Boolean = true,
        callback: ((Boolean, String?) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                val item = ProxyItem(server = server, port = port, type = type, username = username, password = password, secret = secret)
                val result = sendQuery(TdApi.AddProxy(buildTdApiProxy(item), enableNow, "")) as TdApi.AddedProxy
                ProxyStorage.saveProxy(context, item.copy(id = result.id, isEnabled = enableNow))
                if (enableNow) activeProxyId = result.id
                callback?.invoke(true, null)
            } catch (e: Exception) {
                callback?.invoke(false, e.message ?: "Could not add proxy")
            }
        }
    }

    private suspend fun enableProxyInternal(proxyId: Int): ProxyItem? {
        val item = ProxyStorage.getProxies(context).find { it.id == proxyId } ?: error("Proxy not found")
        val added = sendQuery(TdApi.AddProxy(buildTdApiProxy(item), true, "")) as TdApi.AddedProxy
        ProxyStorage.deleteProxy(context, proxyId)
        val updated = ProxyStorage.saveProxy(context, item.copy(id = added.id, isEnabled = true))
        activeProxyId = added.id
        return updated
    }

    fun enableProxy(
        proxyId: Int,
        callback: ((Boolean, String?) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                enableProxyInternal(proxyId)
                withContext(Dispatchers.Main) { callback?.invoke(true, null) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { callback?.invoke(false, e.message ?: "Could not enable proxy") }
            }
        }
    }

    fun disableProxy(callback: ((Boolean, String?) -> Unit)? = null) {
        scope.launch {
            try {
                sendQuery(TdApi.DisableProxy())
                ProxyStorage.disableAllProxies(context)
                activeProxyId = 0
                callback?.invoke(true, null)
            } catch (e: Exception) {
                callback?.invoke(false, e.message ?: "Could not disable proxy")
            }
        }
    }

    fun deleteProxy(
        proxyId: Int,
        callback: ((Boolean, String?) -> Unit)? = null,
    ) {
        scope.launch {
            try {
                if (activeProxyId == proxyId) sendQuery(TdApi.DisableProxy())
                sendQuery(TdApi.RemoveProxy(proxyId))
                ProxyStorage.deleteProxy(context, proxyId)
                if (activeProxyId == proxyId) activeProxyId = 0
                callback?.invoke(true, null)
            } catch (e: Exception) {
                callback?.invoke(false, e.message ?: "Could not delete proxy")
            }
        }
    }

    fun pingProxy(
        proxy: ProxyItem,
        callback: (Long?) -> Unit,
    ) {
        scope.launch {
            try {
                val tdProxy = buildTdApiProxy(proxy)
                val result = sendQuery(TdApi.PingProxy(tdProxy))
                val latencyMs =
                    if (result is TdApi.Seconds) {
                        (result.seconds * 1000.0).toLong()
                    } else {
                        null
                    }
                withContext(Dispatchers.Main) { callback(latencyMs) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { callback(null) }
            }
        }
    }

    suspend fun pingProxy(
        proxy: ProxyItem,
        timeoutMs: Long = 3000L,
    ): Long? {
        if (tdClient != null) {
            try {
                val tdProxy = buildTdApiProxy(proxy)
                val startTime = System.currentTimeMillis()
                val result =
                    withTimeoutOrNull(timeoutMs) {
                        sendQuery(TdApi.PingProxy(tdProxy))
                    }
                if (result is TdApi.Seconds) {
                    val duration = (result.seconds * 1000).toLong()
                    return if (duration > 0) duration else (System.currentTimeMillis() - startTime)
                }
            } catch (e: Exception) {
                com.teleflip.app.report.AdbReporter.reportInfo(
                    tag,
                    "TdApi.PingProxy failed for ${proxy.server}:${proxy.port}: ${e.message}",
                )
            }
        }
        return withContext(Dispatchers.IO) {
            try {
                val startTime = System.currentTimeMillis()
                val socket = java.net.Socket()
                socket.connect(java.net.InetSocketAddress(proxy.server, proxy.port), timeoutMs.toInt())
                val latency = System.currentTimeMillis() - startTime
                socket.close()
                latency
            } catch (_: Exception) {
                null
            }
        }
    }

    fun pingProxy(
        proxyId: Int,
        callback: (Long?) -> Unit,
    ) {
        val proxy = getProxies().find { it.id == proxyId }
        if (proxy != null) {
            pingProxy(proxy, callback)
        } else {
            callback(null)
        }
    }

    fun parseProxyUri(uri: Uri): ProxyItem? {
        val scheme = uri.scheme?.lowercase(Locale.getDefault()) ?: return null
        val host = uri.host?.lowercase(Locale.getDefault()) ?: ""
        val path = uri.path?.lowercase(Locale.getDefault()) ?: ""

        val isMtproto: Boolean
        val isSocks5: Boolean

        if (scheme == "tg") {
            isMtproto = host == "proxy"
            isSocks5 = host == "socks"
        } else if (scheme == "http" || scheme == "https") {
            if (host != "t.me" && host != "telegram.me") return null
            isMtproto = path.startsWith("/proxy")
            isSocks5 = path.startsWith("/socks")
        } else {
            return null
        }

        if (!isMtproto && !isSocks5) return null

        val server = uri.getQueryParameter("server") ?: uri.getQueryParameter("host") ?: ""
        if (server.isBlank()) return null

        val port = uri.getQueryParameter("port")?.toIntOrNull() ?: 1080

        return if (isMtproto) {
            val secret = uri.getQueryParameter("secret") ?: ""
            ProxyItem(server = server, port = port, type = ProxyType.MTPROTO, secret = secret)
        } else {
            val username = uri.getQueryParameter("user") ?: uri.getQueryParameter("username") ?: ""
            val password = uri.getQueryParameter("pass") ?: uri.getQueryParameter("password") ?: ""
            ProxyItem(server = server, port = port, type = ProxyType.SOCKS5, username = username, password = password)
        }
    }

    fun parseProxyUrl(url: String): ProxyItem? {
        return try {
            parseProxyUri(Uri.parse(url))
        } catch (e: Exception) {
            null
        }
    }

    fun runAutoProxyFailover(callback: ((ProxyItem?, Long?) -> Unit)? = null) {
        if (!ProxyStorage.isAutoProxyFailoverEnabled(context)) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "Auto proxy failover disabled by user preference")
            _failoverStatus.value = "Auto failover disabled in settings"
            callback?.invoke(null, null)
            return
        }

        val storedProxies = ProxyStorage.getProxies(context)
        if (storedProxies.isEmpty()) {
            com.teleflip.app.report.AdbReporter.reportInfo(tag, "No saved proxies available for failover")
            _failoverStatus.value = "Connection timeout. No saved proxies found."
            callback?.invoke(null, null)
            return
        }

        scope.launch {
            _failoverStatus.value = "⚠️ Network block detected. Benchmarking proxies..."
            com.teleflip.app.report.AdbReporter.reportInfo(
                tag,
                "Starting proxy failover ping benchmarks across ${storedProxies.size} proxies",
            )

            var bestProxy: ProxyItem? = null
            var bestIndex = -1
            var bestPing: Long = Long.MAX_VALUE

            for ((index, proxy) in storedProxies.withIndex()) {
                _failoverStatus.value = "Benchmarking proxy ${index + 1}/${storedProxies.size} (${proxy.server}:${proxy.port})..."
                val ping = pingProxy(proxy, timeoutMs = 2500L)
                if (ping != null) {
                    com.teleflip.app.report.AdbReporter.reportInfo(
                        tag,
                        "Proxy benchmark: #${index + 1} (${proxy.type}) = ${ping}ms",
                    )
                    if (ping < bestPing) {
                        bestPing = ping
                        bestProxy = proxy
                        bestIndex = index
                    }
                    if (bestPing < 300L) {
                        break
                    }
                } else {
                    com.teleflip.app.report.AdbReporter.reportInfo(
                        tag,
                        "Proxy benchmark: #${index + 1} (${proxy.type}) = Failed",
                    )
                }
            }

            if (bestProxy != null && bestPing != Long.MAX_VALUE) {
                val pingMs = bestPing
                _failoverStatus.value = "🟢 Auto-selected Proxy: ${bestProxy.server}:${bestProxy.port} (${pingMs}ms)"
                com.teleflip.app.report.AdbReporter.reportInfo(
                    tag,
                    "Selected best proxy: #${bestIndex + 1} (${bestProxy.type}) with latency ${pingMs}ms",
                )

                try {
                    val updatedProxy = enableProxyInternal(bestProxy.id)
                    val activeProxy = ProxyStorage.getEnabledProxy(context) ?: updatedProxy
                    if (updatedProxy != null) {
                        retryConnection()
                        callback?.invoke(activeProxy, pingMs)
                    } else {
                        callback?.invoke(null, null)
                    }
                } catch (_: Exception) {
                    callback?.invoke(null, null)
                }
            } else {
                _failoverStatus.value = "🔴 Proxy failover: All stored proxies unreachable"
                com.teleflip.app.report.AdbReporter.reportError(tag, "Proxy failover failed: no working proxy found")
                callback?.invoke(null, null)
            }
        }
    }

    @Suppress("CyclomaticComplexMethod", "MagicNumber")
    fun handleDeepLinkProxy(
        uri: android.net.Uri,
        callback: ((Boolean, String) -> Unit)? = null,
    ) {
        val server = uri.getQueryParameter("server") ?: uri.getQueryParameter("host") ?: ""
        if (server.isBlank()) {
            val err = "Invalid proxy link: missing server"
            _failoverStatus.value = "🔴 $err"
            callback?.invoke(false, err)
            return
        }

        val portStr = uri.getQueryParameter("port") ?: ""
        val secret = uri.getQueryParameter("secret") ?: ""
        val username = uri.getQueryParameter("username") ?: uri.getQueryParameter("user") ?: ""
        val password = uri.getQueryParameter("password") ?: uri.getQueryParameter("pass") ?: ""

        val type = if (secret.isNotBlank()) ProxyType.MTPROTO else ProxyType.SOCKS5
        val defaultPort = if (type == ProxyType.MTPROTO) 443 else 1080
        val port = portStr.toIntOrNull() ?: defaultPort

        val newItem =
            ProxyItem(
                server = server,
                port = port,
                type = type,
                username = username,
                password = password,
                secret = secret,
                isEnabled = false,
            )

        val savedProxy = ProxyStorage.saveProxy(context, newItem)
        _failoverStatus.value = "Verifying deep-link proxy ${savedProxy.server}:${savedProxy.port}..."

        scope.launch {
            val ping = pingProxy(savedProxy, timeoutMs = 3000L)
            if (ping != null) {
                try {
                    enableProxyInternal(savedProxy.id)
                    val msg = "🟢 Proxy deep-link activated: ${savedProxy.server}:${savedProxy.port} (${ping}ms)"
                    _failoverStatus.value = msg
                    callback?.invoke(true, msg)
                } catch (e: Exception) {
                    val msg = "🔴 Failed to enable deep-link proxy: ${e.message ?: "Unknown error"}"
                    _failoverStatus.value = msg
                    callback?.invoke(false, msg)
                }
            } else {
                val msg = "🔴 Deep-link proxy failed latency ping test: ${savedProxy.server}:${savedProxy.port}"
                _failoverStatus.value = msg
                callback?.invoke(false, msg)
            }
        }
    }
}
