package com.teleflip.app.telegram

import android.content.Context
import com.teleflip.app.model.ChatCacheSnapshotFailurePolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.LiveMessageRetentionPolicy
import com.teleflip.app.model.MemoryTrimPolicy
import com.teleflip.app.model.MessageModel
import com.teleflip.app.storage.CachedChat
import com.teleflip.app.storage.CachedMessage
import com.teleflip.app.storage.ChatCacheLimits
import com.teleflip.app.storage.ChatCacheStore
import com.teleflip.app.storage.ChatListSnapshotFingerprint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Persistent chat cache wiring (restore, snapshot collectors and
 * writers, size controls), extracted verbatim from TelegramManager
 * (CODE-01 slice 107). TelegramManager keeps delegating stubs; the
 * context, coroutine scope, shared chat/message StateFlows and
 * maps, and the per-slot store factory arrive as seams so
 * behaviour is unchanged. The store map, restore/collector flags
 * and last-saved snapshot state move with the cluster; account
 * switching and message-retention pruning reach them through the
 * reset/retain accessors at the end of the class.
 */
@Suppress("LongParameterList")
class ChatCacheFlow(
    private val context: Context,
    private val scope: CoroutineScope,
    private val chats: MutableStateFlow<List<ChatModel>>,
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val fileReferenceIndex: FileReferenceIndex,
    private val recentMessageChatOrder: LinkedHashSet<Long>,
    private val chatCacheStoreFactory: (Context, Int) -> ChatCacheStore,
    private val tag: String,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    // =========================================================================
    // Persistent chat cache (Joe-reported 1.0.7 bug (b), Dec 3 2026)
    // =========================================================================
    //
    // The chat list and every conversation used to live only in memory:
    // on a cold start the UI was empty until TDLib synced. The cache
    // core (`storage/ChatCache.kt`) holds the snapshots; this section
    // wires it in:
    //   - restoreChatCache(): on start, before TDLib connects, load the
    //     saved chat list + each chat's messages into chats/messages
    //     so the UI is populated instantly. Live sync merges over it:
    //     handleMessagesList merges by id, and addOrUpdateChat keeps
    //     the restored pin/order for stale snapshots (pins fix).
    //   - snapshot collectors: every chats / messages emission is
    //     debounced (chatCacheSnapshotDelayMs) and then written back,
    //     so every mutation site is covered without touching ~30 call
    //     sites. An empty chat list is never persisted — before the
    //     first sync the flow is transiently empty and must not wipe
    //     a saved cache.
    // A cache failure must never block login: start() wraps the
    // restore + collector start, and the snapshot writers log and
    // swallow storage errors (a failed write retries on the next
    // change).

    /** Debounce between the last messages emission and its snapshot write. */
    var chatCacheSnapshotDelayMs: Long = DEFAULT_MESSAGE_SNAPSHOT_DELAY_MS

    /** Quiet debounce before writing the chat list snapshot. */
    var chatListSnapshotDebounceMs: Long = DEFAULT_CHAT_LIST_SNAPSHOT_DEBOUNCE_MS

    /** Minimum interval between consecutive `chats.jsonl` rewrites during live metadata bursts. */
    var chatListSnapshotThrottleMs: Long = DEFAULT_CHAT_LIST_SNAPSHOT_THROTTLE_MS

    // B12 slice 3: one store per account slot, resolved by the
    // active slot at call time. The primary slot keeps the cache
    // dir itself; later slots use their own subdirectory
    // (AccountSlotPolicy.chatCacheDirName), so switching accounts
    // can never restore or overwrite another account's chats.
    // Resolved fresh on every access, never cached: the factory
    // reads StorageManager.getCacheDirectory, so a cached store
    // kept writing to the volume selected at first use after Joe
    // switched storage (Dec 24 2026: SD -> internal at 01:57, the
    // snapshot still hit the full SD at 02:15 and filed ENOSPC).
    // The store is a stateless wrapper around its root dir, so
    // re-resolving is cheap and follows the switch.
    private fun chatCacheStore(slot: Int): ChatCacheStore = chatCacheStoreFactory(context, slot)

    fun activeChatCacheStore(): ChatCacheStore = chatCacheStore(com.teleflip.app.storage.AccountSlots.activeSlot(context))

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
    private var lastSavedChatListFingerprint: ChatListSnapshotFingerprint? = null
    private var lastSavedMessageFingerprints: Map<Long, LiveMessageRetentionPolicy.MessageSnapshotFingerprint> = emptyMap()
    private val chatSnapshotLock = Any()
    private var chatSnapshotJob: Job? = null
    private var chatSnapshotDirty = false

    @Volatile
    private var lastChatSnapshotAtMs: Long = 0L

    // Storage-full snapshot backoff (Dec 24 2026 ENOSPC pair): both
    // writers share this state, so one full volume produces one
    // report and spaced retries instead of a report per emission.
    @Volatile
    private var lastStorageFullFailureAtMs: Long = 0L

    @Volatile
    private var lastStorageFullReportAtMs: Long = 0L

    private fun snapshotAttemptAllowed(): Boolean =
        com.teleflip.app.storage.StorageManager.canWriteChatCache(context) &&
            ChatCacheSnapshotFailurePolicy.shouldAttempt(lastStorageFullFailureAtMs, clockMs())

    private fun onSnapshotSuccess() {
        lastStorageFullFailureAtMs = 0L
        lastStorageFullReportAtMs = 0L
    }

    private fun onSnapshotFailure(e: Exception) {
        // Classify on the whole cause chain and report the chain:
        // the errno text can ride on a wrapped cause, and a bare
        // "(I/O error)" top message hid the full-volume condition
        // from both the backoff and triage (Dec 24 2026, 20:19 CST).
        val detail = ChatCacheSnapshotFailurePolicy.failureDetail(e)
        if (!ChatCacheSnapshotFailurePolicy.isStorageFull(e)) {
            com.teleflip.app.report.AdbReporter.reportError(tag, "Chat cache snapshot failed: $detail")
            return
        }
        val now = clockMs()
        lastStorageFullFailureAtMs = now
        if (ChatCacheSnapshotFailurePolicy.shouldReport(lastStorageFullReportAtMs, now)) {
            lastStorageFullReportAtMs = now
            com.teleflip.app.report.AdbReporter.reportError(tag, "Chat cache snapshot failed: $detail")
        }
    }

    @androidx.annotation.VisibleForTesting
    internal fun restoreChatCache() {
        if (chatCacheRestored) return
        // B12 slice 3: restore the active slot's own cache. The
        // slot is captured up front and re-checked before anything
        // is applied, so a switch mid-load cannot land the old
        // account's chats under the new one.
        val slot = com.teleflip.app.storage.AccountSlots.activeSlot(context)
        val store = chatCacheStore(slot)
        if (chatMap.isEmpty() && chats.value.isEmpty()) {
            val cachedChats = store.loadChats()
            if (cachedChats.isNotEmpty() &&
                com.teleflip.app.storage.AccountSlots.activeSlot(context) == slot
            ) {
                // Emit pinned-first like the live flush: the cache
                // file order is whatever the last snapshot wrote,
                // and restoring it raw put pinned chats wherever
                // they happened to sit until live sync re-sorted.
                val models = sortChatsPinnedFirst(cachedChats.map { it.toModel() })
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
                    fileReferenceIndex.indexChats(models)
                    chats.value = synchronized(chatMap) { chatMap.values.toList() }
                    // Bounded restore (Joe-reported 1.1.6 startup,
                    // Dec 12 2026): this used to load EVERY cached
                    // chat's messages into messages, where they
                    // stayed retained for the whole process on a
                    // 48 MiB heap — minutes of sync later the heap
                    // was pinned and few-KB allocations OOM'd
                    // (fingerprints 57a137c2 / 9d3e0035). Only the
                    // most recent chats get their tail restored;
                    // the rest load from TDLib when opened, and
                    // their cache files stay on disk untouched.
                    val restoredMessages = restoreBoundedMessages(store, models)
                    if (restoredMessages.isNotEmpty() && messages.value.isEmpty()) {
                        fileReferenceIndex.indexAllMessages(restoredMessages)
                        messages.value = restoredMessages
                        synchronized(recentMessageChatOrder) {
                            recentMessageChatOrder.clear()
                            for (chatId in restoredMessages.keys.reversed()) {
                                recentMessageChatOrder.add(chatId)
                            }
                        }
                    }
                    lastSavedChatListFingerprint = ChatListSnapshotFingerprint.of(models)
                    lastSavedMessageFingerprints =
                        restoredMessages.mapValues { (_, list) -> LiveMessageRetentionPolicy.fingerprintOf(list) }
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
            for (chat in models.take(LiveMessageRetentionPolicy.MAX_RESIDENT_CHATS)) {
                val cached = store.loadMessagesTail(chat.id, LiveMessageRetentionPolicy.INACTIVE_CHAT_MESSAGE_LIMIT)
                if (cached.isNotEmpty()) {
                    restoredMessages[chat.id] = cached.map { it.toModel() }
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
            chats.collect { list ->
                if (list.isNotEmpty()) {
                    scheduleChatListSnapshot()
                }
            }
        }
        scope.launch {
            messages.collectLatest {
                delay(chatCacheSnapshotDelayMs)
                snapshotMessages()
            }
        }
    }

    private fun scheduleChatListSnapshot() {
        synchronized(chatSnapshotLock) {
            chatSnapshotDirty = true
            if (chatSnapshotJob?.isActive == true) return
            chatSnapshotJob =
                scope.launch {
                    runChatSnapshotLoop()
                }
        }
    }

    private suspend fun runChatSnapshotLoop() {
        while (true) {
            val waitMs = nextChatSnapshotDelayMs()
            if (waitMs > 0L) {
                delay(waitMs)
            }
            synchronized(chatSnapshotLock) {
                chatSnapshotDirty = false
            }
            snapshotChats()
            val shouldExit =
                synchronized(chatSnapshotLock) {
                    if (!chatSnapshotDirty) {
                        chatSnapshotJob = null
                        true
                    } else {
                        false
                    }
                }
            if (shouldExit) return
        }
    }

    private fun nextChatSnapshotDelayMs(): Long {
        val debounce = chatListSnapshotDebounceMs.coerceAtLeast(0L)
        val lastWrite = lastChatSnapshotAtMs
        if (lastWrite == 0L) return debounce
        val elapsed = (clockMs() - lastWrite).coerceAtLeast(0L)
        val remainingThrottle = (chatListSnapshotThrottleMs - elapsed).coerceAtLeast(0L)
        return maxOf(debounce, remainingThrottle)
    }

    private fun cancelPendingChatSnapshot() {
        synchronized(chatSnapshotLock) {
            chatSnapshotDirty = false
            chatSnapshotJob?.cancel()
            chatSnapshotJob = null
        }
    }

    internal fun snapshotChats() {
        if (!snapshotAttemptAllowed()) return
        // B12 slice 3: snapshot into the active slot's own cache.
        // Slot and chats are captured together and the slot is
        // re-checked before writing, so a switch in between cannot
        // persist the old account's list as the new account's.
        val slot = com.teleflip.app.storage.AccountSlots.activeSlot(context)
        val currentChats = chats.value
        val fingerprint = ChatListSnapshotFingerprint.of(currentChats)
        val shouldWrite =
            currentChats.isNotEmpty() &&
                fingerprint != lastSavedChatListFingerprint &&
                com.teleflip.app.storage.AccountSlots.activeSlot(context) == slot
        if (!shouldWrite) return
        try {
            val store = chatCacheStore(slot)
            store.saveChats(currentChats.asSequence().map { CachedChat.fromModel(it) })
            onSnapshotSuccess()
            if (com.teleflip.app.storage.AccountSlots.activeSlot(context) == slot) {
                lastSavedChatListFingerprint = fingerprint
                lastChatSnapshotAtMs = clockMs()
            }
        } catch (_: OutOfMemoryError) {
            // Dec 9 OOM pair: this snapshot OOM'd in CachedChat.fromModel
            // on the Schok's 48 MiB heap and, OutOfMemoryError not being
            // an Exception, escaped as a crash. The cache is a cold-start
            // convenience — skip this snapshot, drop it (no retry until
            // the list changes again), and do not report: building a
            // report allocates too.
            if (com.teleflip.app.storage.AccountSlots.activeSlot(context) == slot) {
                lastSavedChatListFingerprint = fingerprint
            }
        } catch (e: Exception) {
            onSnapshotFailure(e)
        }
    }

    fun snapshotMessages() {
        if (!snapshotAttemptAllowed()) return
        // Same slot-capture guard as snapshotChats (B12 slice 3).
        val slot = com.teleflip.app.storage.AccountSlots.activeSlot(context)
        val current = messages.value
        if (com.teleflip.app.storage.AccountSlots.activeSlot(context) != slot) return
        val nextFingerprints = HashMap<Long, LiveMessageRetentionPolicy.MessageSnapshotFingerprint>(current.size)
        try {
            val store = chatCacheStore(slot)
            if (writeChangedMessageSnapshots(store, current, nextFingerprints)) {
                store.enforceLimit()
            }
            onSnapshotSuccess()
            if (com.teleflip.app.storage.AccountSlots.activeSlot(context) == slot) {
                lastSavedMessageFingerprints = nextFingerprints
            }
        } catch (_: OutOfMemoryError) {
            // Same Dec 9 OOM class as snapshotChats: skip, drop, no report.
            if (com.teleflip.app.storage.AccountSlots.activeSlot(context) == slot) {
                lastSavedMessageFingerprints = nextFingerprints
            }
        } catch (e: Exception) {
            onSnapshotFailure(e)
        }
    }

    /**
     * Write each chat whose message fingerprint changed since the
     * last snapshot, recording every current fingerprint into
     * [nextFingerprints] as it goes (so an OOM mid-loop still
     * drops the chats already seen). Returns true when anything
     * was written, so the caller enforces the size limit once.
     */
    private fun writeChangedMessageSnapshots(
        store: ChatCacheStore,
        current: Map<Long, List<MessageModel>>,
        nextFingerprints: MutableMap<Long, LiveMessageRetentionPolicy.MessageSnapshotFingerprint>,
    ): Boolean {
        var wroteAny = false
        for ((chatId, chatMessages) in current) {
            val priorFingerprint = lastSavedMessageFingerprints[chatId]
            if (chatMessages.isEmpty() && priorFingerprint == null) continue
            val fingerprint = LiveMessageRetentionPolicy.fingerprintOf(chatMessages)
            nextFingerprints[chatId] = fingerprint
            if (fingerprint == priorFingerprint) continue
            store.saveMessages(chatId, chatMessages.asSequence().map { CachedMessage.fromModel(it) })
            if (chatMessages.isNotEmpty()) store.touchChat(chatId)
            wroteAny = true
        }
        return wroteAny
    }

    /** Memory trim: drop any pending scheduled chat snapshot without retaining model lists. */
    fun onTrimMemory(level: Int) {
        if (!MemoryTrimPolicy.shouldClearHeavyCaches(level)) return
        cancelPendingChatSnapshot()
    }

    /** Account switch: forget what was saved so the new slot restores its own cache. */
    fun resetSavedState() {
        cancelPendingChatSnapshot()
        lastSavedChatListFingerprint = null
        lastChatSnapshotAtMs = 0L
        lastSavedMessageFingerprints = emptyMap()
        chatCacheRestored = false
        onSnapshotSuccess()
    }

    /** Retention pruning: drop saved fingerprints for chats no longer resident. */
    fun retainSavedFingerprints(keys: Set<Long>) {
        lastSavedMessageFingerprints = lastSavedMessageFingerprints.filterKeys { it in keys }
    }

    companion object {
        const val DEFAULT_MESSAGE_SNAPSHOT_DELAY_MS: Long = 2_000L
        const val DEFAULT_CHAT_LIST_SNAPSHOT_DEBOUNCE_MS: Long = 3_000L
        const val DEFAULT_CHAT_LIST_SNAPSHOT_THROTTLE_MS: Long = 15_000L
    }
}
