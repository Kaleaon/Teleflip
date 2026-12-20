package com.teleflip.app.telegram

import android.content.Context
import android.content.SharedPreferences
import android.os.Looper
import com.teleflip.app.model.AccountSlotPolicy
import com.teleflip.app.storage.AccountSlots
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.drinkless.tdlib.TdApi

private data class ScopeUpdateTarget(
    val previousMuted: Boolean,
    val previousShowPreview: Boolean,
    val mutedKey: String,
    val previewKey: String,
)

private data class MutePrefsSnapshot(
    val slot: Int,
    val mutedChats: Set<String>?,
    val mutedSoundChats: Set<String>?,
    val writeScopeFlags: Boolean,
    val privateMuted: Boolean,
    val groupMuted: Boolean,
    val channelMuted: Boolean,
    val privateShowPreview: Boolean,
    val groupShowPreview: Boolean,
    val channelShowPreview: Boolean,
    val soundUris: Map<Long, String?>,
)

private data class DiskMuteState(
    val mutedChats: Set<String>,
    val mutedSoundChats: Set<String>,
    val privateMuted: Boolean,
    val groupMuted: Boolean,
    val channelMuted: Boolean,
    val privateShowPreview: Boolean,
    val groupShowPreview: Boolean,
    val channelShowPreview: Boolean,
    val soundUris: Map<Long, String>,
)

private fun containsPrefSafe(
    prefs: SharedPreferences,
    key: String,
): Boolean =
    try {
        prefs.contains(key)
    } catch (_: Exception) {
        false
    }

private fun readBooleanPrefSafe(
    prefs: SharedPreferences,
    key: String,
    defaultValue: Boolean,
): Boolean =
    try {
        if (prefs.contains(key)) prefs.getBoolean(key, defaultValue) else defaultValue
    } catch (_: Exception) {
        defaultValue
    }

private fun readNullableStringSetPrefSafe(
    prefs: SharedPreferences,
    key: String,
): Set<String>? =
    try {
        prefs.getStringSet(key, null)
    } catch (_: Exception) {
        null
    }

private fun readStringSetPrefSafe(
    prefs: SharedPreferences,
    key: String,
): Set<String> = readNullableStringSetPrefSafe(prefs, key) ?: emptySet()

private fun readLegacyScopeFlags(prefs: SharedPreferences): Map<String, Boolean> {
    val result = HashMap<String, Boolean>()
    for ((key, defaultVal) in NotificationMuteStore.SCOPE_BOOLEAN_KEYS) {
        if (containsPrefSafe(prefs, key)) {
            result[key] = readBooleanPrefSafe(prefs, key, defaultVal)
        }
    }
    return result
}

private fun readSoundUrisPrefSafe(prefs: SharedPreferences): Map<Long, String> {
    val allEntries =
        try {
            prefs.all
        } catch (_: Exception) {
            null
        } ?: return emptyMap()
    val result = HashMap<Long, String>()
    for ((key, value) in allEntries) {
        if (key.startsWith(NotificationMuteStore.PREF_CHAT_SOUND_URI_PREFIX) && value is String && value.isNotBlank()) {
            val chatId = key.removePrefix(NotificationMuteStore.PREF_CHAT_SOUND_URI_PREFIX).toLongOrNull()
            if (chatId != null) {
                result[chatId] = value
            }
        }
    }
    return result
}

private fun readDiskMuteState(slotPrefs: SharedPreferences): DiskMuteState =
    DiskMuteState(
        mutedChats = readStringSetPrefSafe(slotPrefs, NotificationMuteStore.PREF_MUTED_CHATS),
        mutedSoundChats = readStringSetPrefSafe(slotPrefs, NotificationMuteStore.PREF_MUTED_SOUND_CHATS),
        privateMuted = readBooleanPrefSafe(slotPrefs, NotificationMuteStore.PREF_SCOPE_PRIVATE_MUTED, false),
        groupMuted = readBooleanPrefSafe(slotPrefs, NotificationMuteStore.PREF_SCOPE_GROUP_MUTED, false),
        channelMuted = readBooleanPrefSafe(slotPrefs, NotificationMuteStore.PREF_SCOPE_CHANNEL_MUTED, false),
        privateShowPreview = readBooleanPrefSafe(slotPrefs, NotificationMuteStore.PREF_SCOPE_PRIVATE_SHOW_PREVIEW, true),
        groupShowPreview = readBooleanPrefSafe(slotPrefs, NotificationMuteStore.PREF_SCOPE_GROUP_SHOW_PREVIEW, true),
        channelShowPreview = readBooleanPrefSafe(slotPrefs, NotificationMuteStore.PREF_SCOPE_CHANNEL_SHOW_PREVIEW, true),
        soundUris = readSoundUrisPrefSafe(slotPrefs),
    )

private fun copyLegacyKeysToSlot1(
    slot1Prefs: SharedPreferences,
    legacyMuted: Set<String>?,
    legacySoundMuted: Set<String>?,
    legacyScopeFlags: Map<String, Boolean>,
    legacySoundUris: Map<Long, String>,
): Boolean {
    val targetEditor = slot1Prefs.edit() ?: return false
    if (legacyMuted != null && !containsPrefSafe(slot1Prefs, NotificationMuteStore.PREF_MUTED_CHATS)) {
        targetEditor.putStringSet(NotificationMuteStore.PREF_MUTED_CHATS, HashSet(legacyMuted))
    }
    if (legacySoundMuted != null && !containsPrefSafe(slot1Prefs, NotificationMuteStore.PREF_MUTED_SOUND_CHATS)) {
        targetEditor.putStringSet(NotificationMuteStore.PREF_MUTED_SOUND_CHATS, HashSet(legacySoundMuted))
    }
    legacyScopeFlags.forEach { (key, value) ->
        if (!containsPrefSafe(slot1Prefs, key)) {
            targetEditor.putBoolean(key, value)
        }
    }
    legacySoundUris.forEach { (chatId, uri) ->
        val key = NotificationMuteStore.PREF_CHAT_SOUND_URI_PREFIX + chatId
        if (!containsPrefSafe(slot1Prefs, key)) {
            targetEditor.putString(key, uri)
        }
    }
    targetEditor.putBoolean(NotificationMuteStore.PREF_MIGRATED_V1, true)
    targetEditor.apply()
    return true
}

private fun removeLegacyKeysFromPrefs(
    legacyPrefs: SharedPreferences,
    scopeFlagKeys: Set<String>,
    soundUriChatIds: Set<Long>,
) {
    val legacyEditor = legacyPrefs.edit() ?: return
    legacyEditor.remove(NotificationMuteStore.PREF_MUTED_CHATS)
    legacyEditor.remove(NotificationMuteStore.PREF_MUTED_SOUND_CHATS)
    scopeFlagKeys.forEach { legacyEditor.remove(it) }
    soundUriChatIds.forEach { legacyEditor.remove(NotificationMuteStore.PREF_CHAT_SOUND_URI_PREFIX + it) }
    legacyEditor.apply()
}

private fun migrateLegacyMuteKeysIfNeeded(
    legacyPrefs: SharedPreferences,
    slot1Prefs: SharedPreferences,
) {
    if (readBooleanPrefSafe(slot1Prefs, NotificationMuteStore.PREF_MIGRATED_V1, false)) return
    if (legacyPrefs == slot1Prefs) return

    val legacyMuted = readNullableStringSetPrefSafe(legacyPrefs, NotificationMuteStore.PREF_MUTED_CHATS)
    val legacySoundMuted = readNullableStringSetPrefSafe(legacyPrefs, NotificationMuteStore.PREF_MUTED_SOUND_CHATS)
    val legacyScopeFlags = readLegacyScopeFlags(legacyPrefs)
    val legacySoundUris = readSoundUrisPrefSafe(legacyPrefs)

    val hasLegacyData =
        legacyMuted != null ||
            legacySoundMuted != null ||
            legacyScopeFlags.isNotEmpty() ||
            legacySoundUris.isNotEmpty()
    if (!hasLegacyData) return

    if (copyLegacyKeysToSlot1(slot1Prefs, legacyMuted, legacySoundMuted, legacyScopeFlags, legacySoundUris)) {
        removeLegacyKeysFromPrefs(legacyPrefs, legacyScopeFlags.keys, legacySoundUris.keys)
    }
}

private fun writeMuteSnapshotToPrefs(
    slotPrefs: SharedPreferences,
    snapshot: MutePrefsSnapshot,
) {
    val editor = slotPrefs.edit() ?: return
    snapshot.mutedChats?.let { editor.putStringSet(NotificationMuteStore.PREF_MUTED_CHATS, it) }
    snapshot.mutedSoundChats?.let { editor.putStringSet(NotificationMuteStore.PREF_MUTED_SOUND_CHATS, it) }
    if (snapshot.writeScopeFlags) {
        editor.putBoolean(NotificationMuteStore.PREF_SCOPE_PRIVATE_MUTED, snapshot.privateMuted)
        editor.putBoolean(NotificationMuteStore.PREF_SCOPE_GROUP_MUTED, snapshot.groupMuted)
        editor.putBoolean(NotificationMuteStore.PREF_SCOPE_CHANNEL_MUTED, snapshot.channelMuted)
        editor.putBoolean(NotificationMuteStore.PREF_SCOPE_PRIVATE_SHOW_PREVIEW, snapshot.privateShowPreview)
        editor.putBoolean(NotificationMuteStore.PREF_SCOPE_GROUP_SHOW_PREVIEW, snapshot.groupShowPreview)
        editor.putBoolean(NotificationMuteStore.PREF_SCOPE_CHANNEL_SHOW_PREVIEW, snapshot.channelShowPreview)
    }
    snapshot.soundUris.forEach { (chatId, uri) ->
        val key = NotificationMuteStore.PREF_CHAT_SOUND_URI_PREFIX + chatId
        if (uri == null) editor.remove(key) else editor.putString(key, uri)
    }
    if (snapshot.slot == AccountSlotPolicy.PRIMARY_SLOT) {
        editor.putBoolean(NotificationMuteStore.PREF_MIGRATED_V1, true)
    }
    editor.apply()
}

private fun isRunningOnMainThread(): Boolean {
    val mainLooper =
        try {
            Looper.getMainLooper()
        } catch (_: Throwable) {
            null
        }
    return mainLooper != null && Looper.myLooper() == mainLooper
}

/**
 * In-memory cache and debounced per-account persistence store for
 * notification mute sets, sound-mute sets, custom sound URIs, and
 * scope notification flags.
 *
 * Isolates all mute writes into a dedicated per-account preferences
 * file (`teleflip_mute_prefs_acct<slot>`) so chat sync never
 * re-serializes the shared `teleflip_prefs` file, coalesces burst
 * updates behind a background debounce on [ioDispatcher], and migrates
 * legacy keys from `teleflip_prefs` into slot 1 once on first load.
 */
internal class NotificationMuteStore(
    private val context: Context,
    private val legacyPrefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val mutePrefsProvider: (Int) -> SharedPreferences = { slot ->
        context.getSharedPreferences(AccountSlotPolicy.mutePrefsName(slot), Context.MODE_PRIVATE)
    },
    private val activeSlotProvider: () -> Int = { AccountSlots.activeSlot(context) },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val flushDebounceMs: Long = DEFAULT_FLUSH_DEBOUNCE_MS,
) {
    private val lock = Any()
    private val prefsCache = HashMap<Int, SharedPreferences>()

    private var activeSlot: Int = AccountSlotPolicy.normalizeSlot(activeSlotProvider())
    private var loadedSlot: Int? = null

    private val mutedChatIds = HashSet<String>()
    private val mutedSoundChatIds = HashSet<String>()
    private val chatSoundUris = HashMap<Long, String>()

    // Pending mutations recorded if a caller updates state before initial
    // background disk load finishes; replayed onto disk state on load completion.
    private val pendingMutedOverrides = HashMap<String, Boolean>()
    private val pendingSoundMutedOverrides = HashMap<String, Boolean>()
    private val pendingSoundUriOverrides = HashMap<Long, String?>()
    private val pendingScopeOverrides = HashMap<String, Boolean>()

    private var privateMuted = false
    private var groupMuted = false
    private var channelMuted = false
    private var privateShowPreview = true
    private var groupShowPreview = true
    private var channelShowPreview = true

    private var mutedChatsDirty = false
    private var mutedSoundChatsDirty = false
    private var scopeFlagsDirty = false
    private val dirtySoundUriChatIds = HashSet<Long>()
    private var pendingFlushJob: Job? = null

    var scopePrivateChatsMuted: Boolean
        get() = readScopeFlag { privateMuted }
        set(value) = writeScopeFlag(PREF_SCOPE_PRIVATE_MUTED, value) { privateMuted = it }

    var scopeGroupChatsMuted: Boolean
        get() = readScopeFlag { groupMuted }
        set(value) = writeScopeFlag(PREF_SCOPE_GROUP_MUTED, value) { groupMuted = it }

    var scopeChannelChatsMuted: Boolean
        get() = readScopeFlag { channelMuted }
        set(value) = writeScopeFlag(PREF_SCOPE_CHANNEL_MUTED, value) { channelMuted = it }

    var scopePrivateChatsShowPreview: Boolean
        get() = readScopeFlag { privateShowPreview }
        set(value) = writeScopeFlag(PREF_SCOPE_PRIVATE_SHOW_PREVIEW, value) { privateShowPreview = it }

    var scopeGroupChatsShowPreview: Boolean
        get() = readScopeFlag { groupShowPreview }
        set(value) = writeScopeFlag(PREF_SCOPE_GROUP_SHOW_PREVIEW, value) { groupShowPreview = it }

    var scopeChannelChatsShowPreview: Boolean
        get() = readScopeFlag { channelShowPreview }
        set(value) = writeScopeFlag(PREF_SCOPE_CHANNEL_SHOW_PREVIEW, value) { channelShowPreview = it }

    init {
        val initialSlot = activeSlot
        scope.launch(ioDispatcher) {
            loadSlotIntoMemory(initialSlot)
        }
    }

    fun isPersistedChatMuted(chatId: Long): Boolean {
        ensureLoadedIfOffMainThread()
        return synchronized(lock) { mutedChatIds.contains(chatId.toString()) }
    }

    fun getPersistedMutedChatIds(): MutableSet<String> {
        ensureLoadedIfOffMainThread()
        return synchronized(lock) { HashSet(mutedChatIds) }
    }

    fun persistChatMuted(
        chatId: Long,
        isMuted: Boolean,
        immediate: Boolean = false,
    ) {
        ensureLoadedIfOffMainThread()
        val idStr = chatId.toString()
        val shouldFlushImmediately =
            synchronized(lock) {
                val changed = if (isMuted) mutedChatIds.add(idStr) else mutedChatIds.remove(idStr)
                if (loadedSlot != activeSlot) {
                    pendingMutedOverrides[idStr] = isMuted
                }
                if (!changed) {
                    false
                } else {
                    mutedChatsDirty = true
                    if (immediate) true else scheduleDebouncedFlushAndReturnFalseLocked()
                }
            }
        if (shouldFlushImmediately) {
            flushPendingWrites()
        }
    }

    fun isPersistedChatSoundMuted(chatId: Long): Boolean {
        ensureLoadedIfOffMainThread()
        return synchronized(lock) { mutedSoundChatIds.contains(chatId.toString()) }
    }

    fun getPersistedMutedSoundChatIds(): MutableSet<String> {
        ensureLoadedIfOffMainThread()
        return synchronized(lock) { HashSet(mutedSoundChatIds) }
    }

    fun persistChatSoundMuted(
        chatId: Long,
        isMuted: Boolean,
        immediate: Boolean = false,
    ) {
        ensureLoadedIfOffMainThread()
        val idStr = chatId.toString()
        val shouldFlushImmediately =
            synchronized(lock) {
                val changed = if (isMuted) mutedSoundChatIds.add(idStr) else mutedSoundChatIds.remove(idStr)
                if (loadedSlot != activeSlot) {
                    pendingSoundMutedOverrides[idStr] = isMuted
                }
                if (!changed) {
                    false
                } else {
                    mutedSoundChatsDirty = true
                    if (immediate) true else scheduleDebouncedFlushAndReturnFalseLocked()
                }
            }
        if (shouldFlushImmediately) {
            flushPendingWrites()
        }
    }

    fun getChatSoundUri(chatId: Long): String? {
        ensureLoadedIfOffMainThread()
        return synchronized(lock) { chatSoundUris[chatId] }
    }

    fun persistChatSoundUri(
        chatId: Long,
        uri: String?,
        immediate: Boolean = false,
    ) {
        ensureLoadedIfOffMainThread()
        val normalized = uri?.takeIf { it.isNotBlank() }
        val shouldFlushImmediately =
            synchronized(lock) {
                if (chatSoundUris[chatId] == normalized) {
                    false
                } else {
                    if (normalized == null) chatSoundUris.remove(chatId) else chatSoundUris[chatId] = normalized
                    if (loadedSlot != activeSlot) {
                        pendingSoundUriOverrides[chatId] = normalized
                    }
                    dirtySoundUriChatIds.add(chatId)
                    if (immediate) true else scheduleDebouncedFlushAndReturnFalseLocked()
                }
            }
        if (shouldFlushImmediately) {
            flushPendingWrites()
        }
    }

    fun setScopeFlags(
        scopeType: TdApi.NotificationSettingsScope,
        isMuted: Boolean,
        showPreview: Boolean,
        immediate: Boolean = false,
    ) {
        ensureLoadedIfOffMainThread()
        val shouldFlushImmediately =
            synchronized(lock) {
                if (!updateScopeFlagsLocked(scopeType, isMuted, showPreview)) {
                    false
                } else {
                    scopeFlagsDirty = true
                    if (immediate) true else scheduleDebouncedFlushAndReturnFalseLocked()
                }
            }
        if (shouldFlushImmediately) {
            flushPendingWrites()
        }
    }

    fun flushPendingWrites() {
        val snapshot = synchronized(lock) { takeDirtySnapshotLocked() } ?: return
        writeMuteSnapshotToPrefs(mutePrefsForSlot(snapshot.slot), snapshot)
    }

    fun switchToSlot(newSlot: Int) {
        val normalized = AccountSlotPolicy.normalizeSlot(newSlot)
        flushPendingWrites()
        synchronized(lock) {
            pendingFlushJob?.cancel()
            pendingFlushJob = null
            resetInMemoryStateLocked()
            activeSlot = normalized
            loadedSlot = null
        }
        if (isRunningOnMainThread()) {
            scope.launch(ioDispatcher) { loadSlotIntoMemory(normalized) }
        } else {
            loadSlotIntoMemory(normalized)
        }
    }

    fun clearSlotOnLogout(loggedOutSlot: Int) {
        val normalized = AccountSlotPolicy.normalizeSlot(loggedOutSlot)
        synchronized(lock) {
            if (activeSlot == normalized) {
                pendingFlushJob?.cancel()
                pendingFlushJob = null
                resetInMemoryStateLocked()
                loadedSlot = null
            }
        }
        mutePrefsForSlot(normalized).edit()?.clear()?.apply()
    }

    fun clearActiveSlotPreferences() {
        val targetSlot =
            synchronized(lock) {
                pendingFlushJob?.cancel()
                pendingFlushJob = null
                resetInMemoryStateLocked()
                loadedSlot = activeSlot
                activeSlot
            }
        val editor = mutePrefsForSlot(targetSlot).edit() ?: return
        editor.clear()
        if (targetSlot == AccountSlotPolicy.PRIMARY_SLOT) {
            editor.putBoolean(PREF_MIGRATED_V1, true)
        }
        editor.apply()
    }

    private fun readScopeFlag(getter: () -> Boolean): Boolean {
        ensureLoadedIfOffMainThread()
        return synchronized(lock) { getter() }
    }

    private fun writeScopeFlag(
        key: String,
        value: Boolean,
        setter: (Boolean) -> Unit,
    ) {
        synchronized(lock) {
            setter(value)
            if (loadedSlot != activeSlot) {
                pendingScopeOverrides[key] = value
            }
        }
    }

    private fun takeDirtySnapshotLocked(): MutePrefsSnapshot? {
        pendingFlushJob?.cancel()
        pendingFlushJob = null
        val hasDirty =
            mutedChatsDirty ||
                mutedSoundChatsDirty ||
                scopeFlagsDirty ||
                dirtySoundUriChatIds.isNotEmpty()
        if (!hasDirty) return null

        val soundUriSnapshot = HashMap<Long, String?>(dirtySoundUriChatIds.size)
        dirtySoundUriChatIds.forEach { chatId -> soundUriSnapshot[chatId] = chatSoundUris[chatId] }
        val snapshot =
            MutePrefsSnapshot(
                slot = activeSlot,
                mutedChats = if (mutedChatsDirty) HashSet(mutedChatIds) else null,
                mutedSoundChats = if (mutedSoundChatsDirty) HashSet(mutedSoundChatIds) else null,
                writeScopeFlags = scopeFlagsDirty,
                privateMuted = privateMuted,
                groupMuted = groupMuted,
                channelMuted = channelMuted,
                privateShowPreview = privateShowPreview,
                groupShowPreview = groupShowPreview,
                channelShowPreview = channelShowPreview,
                soundUris = soundUriSnapshot,
            )
        mutedChatsDirty = false
        mutedSoundChatsDirty = false
        scopeFlagsDirty = false
        dirtySoundUriChatIds.clear()
        return snapshot
    }

    private fun updateScopeFlagsLocked(
        scopeType: TdApi.NotificationSettingsScope,
        isMuted: Boolean,
        showPreview: Boolean,
    ): Boolean {
        val target =
            when (scopeType.constructor) {
                TdApi.NotificationSettingsScopePrivateChats.CONSTRUCTOR -> {
                    val prev = ScopeUpdateTarget(privateMuted, privateShowPreview, PREF_SCOPE_PRIVATE_MUTED, PREF_SCOPE_PRIVATE_SHOW_PREVIEW)
                    privateMuted = isMuted
                    privateShowPreview = showPreview
                    prev
                }
                TdApi.NotificationSettingsScopeGroupChats.CONSTRUCTOR -> {
                    val prev = ScopeUpdateTarget(groupMuted, groupShowPreview, PREF_SCOPE_GROUP_MUTED, PREF_SCOPE_GROUP_SHOW_PREVIEW)
                    groupMuted = isMuted
                    groupShowPreview = showPreview
                    prev
                }
                TdApi.NotificationSettingsScopeChannelChats.CONSTRUCTOR -> {
                    val prev = ScopeUpdateTarget(channelMuted, channelShowPreview, PREF_SCOPE_CHANNEL_MUTED, PREF_SCOPE_CHANNEL_SHOW_PREVIEW)
                    channelMuted = isMuted
                    channelShowPreview = showPreview
                    prev
                }
                else -> return false
            }
        if (loadedSlot != activeSlot) {
            pendingScopeOverrides[target.mutedKey] = isMuted
            pendingScopeOverrides[target.previewKey] = showPreview
        }
        return target.previousMuted != isMuted || target.previousShowPreview != showPreview
    }

    private fun resetInMemoryStateLocked() {
        mutedChatIds.clear()
        mutedSoundChatIds.clear()
        chatSoundUris.clear()
        pendingMutedOverrides.clear()
        pendingSoundMutedOverrides.clear()
        pendingSoundUriOverrides.clear()
        pendingScopeOverrides.clear()
        privateMuted = false
        groupMuted = false
        channelMuted = false
        privateShowPreview = true
        groupShowPreview = true
        channelShowPreview = true
        mutedChatsDirty = false
        mutedSoundChatsDirty = false
        scopeFlagsDirty = false
        dirtySoundUriChatIds.clear()
    }

    private fun scheduleDebouncedFlushAndReturnFalseLocked(): Boolean {
        pendingFlushJob?.cancel()
        pendingFlushJob =
            scope.launch(ioDispatcher) {
                delay(flushDebounceMs)
                flushPendingWrites()
            }
        return false
    }

    private fun ensureLoadedIfOffMainThread() {
        val targetSlot =
            synchronized(lock) {
                if (loadedSlot == activeSlot) return
                if (loadedSlot == null) {
                    activeSlot = AccountSlotPolicy.normalizeSlot(activeSlotProvider())
                }
                activeSlot
            }
        if (!isRunningOnMainThread()) {
            loadSlotIntoMemory(targetSlot)
        }
    }

    private fun loadSlotIntoMemory(targetSlot: Int) {
        val normalized = AccountSlotPolicy.normalizeSlot(targetSlot)
        val shouldSkip = synchronized(lock) { activeSlot != normalized || loadedSlot == normalized }
        if (shouldSkip) return

        val slotPrefs = mutePrefsForSlot(normalized)
        if (normalized == AccountSlotPolicy.PRIMARY_SLOT) {
            migrateLegacyMuteKeysIfNeeded(legacyPrefs, slotPrefs)
        }
        val diskState = readDiskMuteState(slotPrefs)
        synchronized(lock) {
            if (activeSlot == normalized && loadedSlot != normalized) {
                applyLoadedDiskStateLocked(normalized, diskState)
            }
        }
    }

    private fun applyLoadedDiskStateLocked(
        slot: Int,
        diskState: DiskMuteState,
    ) {
        mutedChatIds.clear()
        mutedChatIds.addAll(diskState.mutedChats)
        pendingMutedOverrides.forEach { (id, isMuted) ->
            if (isMuted) mutedChatIds.add(id) else mutedChatIds.remove(id)
        }
        pendingMutedOverrides.clear()

        mutedSoundChatIds.clear()
        mutedSoundChatIds.addAll(diskState.mutedSoundChats)
        pendingSoundMutedOverrides.forEach { (id, isSoundMuted) ->
            if (isSoundMuted) mutedSoundChatIds.add(id) else mutedSoundChatIds.remove(id)
        }
        pendingSoundMutedOverrides.clear()

        chatSoundUris.clear()
        chatSoundUris.putAll(diskState.soundUris)
        pendingSoundUriOverrides.forEach { (chatId, uri) ->
            if (uri == null) chatSoundUris.remove(chatId) else chatSoundUris[chatId] = uri
        }
        pendingSoundUriOverrides.clear()

        privateMuted = pendingScopeOverrides[PREF_SCOPE_PRIVATE_MUTED] ?: diskState.privateMuted
        groupMuted = pendingScopeOverrides[PREF_SCOPE_GROUP_MUTED] ?: diskState.groupMuted
        channelMuted = pendingScopeOverrides[PREF_SCOPE_CHANNEL_MUTED] ?: diskState.channelMuted
        privateShowPreview = pendingScopeOverrides[PREF_SCOPE_PRIVATE_SHOW_PREVIEW] ?: diskState.privateShowPreview
        groupShowPreview = pendingScopeOverrides[PREF_SCOPE_GROUP_SHOW_PREVIEW] ?: diskState.groupShowPreview
        channelShowPreview = pendingScopeOverrides[PREF_SCOPE_CHANNEL_SHOW_PREVIEW] ?: diskState.channelShowPreview
        pendingScopeOverrides.clear()

        loadedSlot = slot
    }

    private fun mutePrefsForSlot(slot: Int): SharedPreferences {
        val normalized = AccountSlotPolicy.normalizeSlot(slot)
        return synchronized(prefsCache) {
            prefsCache.getOrPut(normalized) { mutePrefsProvider(normalized) }
        }
    }

    companion object {
        const val DEFAULT_FLUSH_DEBOUNCE_MS = 300L
        const val PREF_MUTED_CHATS = "teleflip_muted_chat_ids"
        const val PREF_MUTED_SOUND_CHATS = "teleflip_muted_sound_chat_ids"
        const val PREF_CHAT_SOUND_URI_PREFIX = "teleflip_chat_sound_uri_"
        const val PREF_SCOPE_PRIVATE_MUTED = "teleflip_scope_private_muted"
        const val PREF_SCOPE_GROUP_MUTED = "teleflip_scope_group_muted"
        const val PREF_SCOPE_CHANNEL_MUTED = "teleflip_scope_channel_muted"
        const val PREF_SCOPE_PRIVATE_SHOW_PREVIEW = "teleflip_scope_private_show_preview"
        const val PREF_SCOPE_GROUP_SHOW_PREVIEW = "teleflip_scope_group_show_preview"
        const val PREF_SCOPE_CHANNEL_SHOW_PREVIEW = "teleflip_scope_channel_show_preview"
        const val PREF_MIGRATED_V1 = "teleflip_mute_migrated_v1"

        val SCOPE_BOOLEAN_KEYS =
            listOf(
                PREF_SCOPE_PRIVATE_MUTED to false,
                PREF_SCOPE_GROUP_MUTED to false,
                PREF_SCOPE_CHANNEL_MUTED to false,
                PREF_SCOPE_PRIVATE_SHOW_PREVIEW to true,
                PREF_SCOPE_GROUP_SHOW_PREVIEW to true,
                PREF_SCOPE_CHANNEL_SHOW_PREVIEW to true,
            )
    }
}
