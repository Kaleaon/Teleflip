package com.teleflip.app.telegram

import android.content.Context
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.BoundedSet
import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatThemeOption
import com.teleflip.app.model.FolderUnreadCount
import com.teleflip.app.model.ForumTopicModel
import com.teleflip.app.model.GroupMember
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.UserProfileModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.drinkless.tdlib.TdApi
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Account-slot switching and the account-scoped state reset:
 * switchAccountSlot (registry flip, old-account state drop,
 * client restart onto the new slot) and clearAccountScopedState
 * (every per-account chat/message/folder/contact/story/cache
 * cleared so nothing of the old account renders or snapshots
 * under the new one). Extracted verbatim from TelegramManager
 * (CODE-01 slice 127); TelegramManager keeps delegating stubs
 * with the original signatures (the clearAccountScopedState
 * stub is reflection-invoked by TelegramManagerCacheBoundsTest).
 * All state stays owned by TelegramManager and arrives by
 * reference; sibling flows' clear/reset entry points and the
 * scalar setters arrive as lambdas.
 */
@Suppress("LongParameterList")
class AccountSwitchFlow(
    private val context: Context,
    private val authState: MutableStateFlow<AuthState>,
    private val chats: MutableStateFlow<List<ChatModel>>,
    private val messages: MutableStateFlow<Map<Long, List<MessageModel>>>,
    private val currentUser: MutableStateFlow<UserProfileModel?>,
    private val chatFolders: MutableStateFlow<List<ChatFolderModel>>,
    private val folderChatIds: MutableStateFlow<Map<Int, List<Long>>>,
    private val folderUnreadCounts: MutableStateFlow<Map<Int, FolderUnreadCount>>,
    private val activeLiveShares: MutableStateFlow<List<com.teleflip.app.model.ActiveLiveShare>>,
    private val emojiChatThemes: MutableStateFlow<List<ChatThemeOption>>,
    private val downloadProgress: MutableStateFlow<Map<Int, DownloadProgress>>,
    private val downloadProgressSizes: MutableMap<Int, Long>,
    private val lastProgressEmittedAtMs: MutableMap<Int, Long>,
    private val lastProgressEmittedPercent: MutableMap<Int, Int>,
    private val pausedDownloadIds: MutableSet<Int>,
    private val avatarDownloadsInFlight: MutableSet<Int>,
    private val fileDownloadWaiters: MutableMap<Int, CopyOnWriteArrayList<CompletableDeferred<String?>>>,
    private val missedNotifiedCallIds: BoundedSet<Int>,
    private val chatDrafts: MutableMap<Long, com.teleflip.app.model.ChatDraft>,
    private val chatIdToUserId: BoundedCache<Long, Long>,
    private val availableMessageEffectIds: MutableStateFlow<List<Long>>,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val pendingChats: MutableMap<Long, ChatModel>,
    private val folderLoadsInFlight: MutableSet<Int>,
    private val userCache: BoundedCache<Long, TdApi.User>,
    private val userPhoneCache: BoundedCache<Long, String>,
    private val subscriberCache: BoundedCache<Long, Boolean>,
    private val forumTopicsCache: BoundedCache<Long, List<ForumTopicModel>>,
    private val forumManageRightsCache: BoundedCache<Long, Boolean>,
    private val forumDeleteRightsCache: BoundedCache<Long, Boolean>,
    private val messageEffectCache: BoundedCache<Long, Pair<String, Boolean>>,
    private val messageEffectPending: MutableSet<Long>,
    private val groupMembersCache: BoundedCache<Long, List<GroupMember>>,
    private val chatNotificationSettingsCache: BoundedCache<Long, TdApi.ChatNotificationSettings>,
    private val supergroupToChatIdMap: BoundedCache<Long, Long>,
    private val forumCheckedSupergroups: BoundedSet<Long>,
    private val downloadedFilePaths: BoundedCache<Int, String>,
    private val clearCustomEmojiCache: () -> Unit,
    private val clearFileReferenceIndex: () -> Unit,
    private val lastReadOutboxIds: BoundedCache<Long, Long>,
    private val replacedMessageIds: BoundedCache<Pair<Long, Long>, Long>,
    private val pollMessageIds: BoundedCache<Pair<Long, Long>, Long>,
    private val pollTargetsByPollId: MutableMap<Long, MutableSet<Pair<Long, Long>>>,
    private val recentMessageChatOrder: MutableSet<Long>,
    private val setMainChatListPosition: (Int) -> Unit,
    private val setCurrentUserIsPremium: (Boolean) -> Unit,
    private val clearCallSession: () -> Unit,
    private val retryConnection: () -> Unit,
    private val clearDeadChatIds: () -> Unit,
    private val clearContactsAndUserStatuses: () -> Unit,
    private val clearStoryPosters: () -> Unit,
    private val clearChatWallpapers: () -> Unit,
    private val clearChatThemes: () -> Unit,
    private val clearAllChatActions: () -> Unit,
    private val clearSlowModeStates: () -> Unit,
    private val clearRequestedReplyPreviews: () -> Unit,
    private val clearPinnedSeedRequested: () -> Unit,
    private val clearPendingSenderRefs: () -> Unit,
    private val resetChatCacheSavedState: () -> Unit,
    private val clearSavedMessages: () -> Unit = {},
    private val resetChatListLoadState: () -> Unit = {},
    private val clearMessageLoadStates: () -> Unit = {},
    private val resetNotificationMuteState: () -> Unit = {},
    private val clearUserChatIndex: () -> Unit = {},
    private val resetFolderSyncState: () -> Unit = {},
) {
    /**
     * Switch the active account slot (parity B12 slice 2). The
     * registry is set first, the old account's in-memory state is
     * cleared so nothing of it renders (or snapshots into the
     * primary chat cache) under the new account, then TDLib is
     * closed and restarted — the auth handler resolves the new
     * slot's database/files/key on the fresh client, and a free
     * slot lands in the normal login flow. A free slot is not
     * marked occupied until login succeeds (AuthorizationStateReady),
     * so cancelling an incomplete login leaves the slot free.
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
        clearCallSession()
        clearAccountScopedState()
        authState.value = AuthState.Initial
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
    fun clearAccountScopedState() {
        synchronized(chatMap) { chatMap.clear() }
        synchronized(pendingChats) { pendingChats.clear() }
        clearFileReferenceIndex()
        clearDeadChatIds()
        chats.value = emptyList()
        messages.value = emptyMap()
        resetChatListLoadState()
        clearMessageLoadStates()
        currentUser.value = null
        chatFolders.value = emptyList()
        folderChatIds.value = emptyMap()
        folderUnreadCounts.value = emptyMap()
        setMainChatListPosition(0)
        folderLoadsInFlight.clear()
        resetFolderSyncState()
        clearContactsAndUserStatuses()
        clearStoryPosters()
        activeLiveShares.value = emptyList()
        clearChatWallpapers()
        emojiChatThemes.value = emptyList()
        clearChatThemes()
        clearAllChatActions()
        clearSlowModeStates()
        downloadProgress.value = emptyMap()
        downloadProgressSizes.clear()
        lastProgressEmittedAtMs.clear()
        lastProgressEmittedPercent.clear()
        pausedDownloadIds.clear()
        avatarDownloadsInFlight.clear()
        val waiterFileIds = fileDownloadWaiters.keys.toList()
        for (fileId in waiterFileIds) {
            fileDownloadWaiters.remove(fileId)?.forEach { it.complete(null) }
        }
        missedNotifiedCallIds.clear()
        chatDrafts.clear()
        chatIdToUserId.clear()
        clearUserChatIndex()
        userCache.clear()
        userPhoneCache.clear()
        subscriberCache.clear()
        forumTopicsCache.clear()
        forumManageRightsCache.clear()
        forumDeleteRightsCache.clear()
        messageEffectCache.clear()
        messageEffectPending.clear()
        availableMessageEffectIds.value = emptyList()
        setCurrentUserIsPremium(false)
        groupMembersCache.clear()
        chatNotificationSettingsCache.clear()
        resetNotificationMuteState()
        supergroupToChatIdMap.clear()
        forumCheckedSupergroups.clear()
        downloadedFilePaths.clear()
        clearCustomEmojiCache()
        clearRequestedReplyPreviews()
        clearPinnedSeedRequested()
        clearPendingSenderRefs()
        clearSavedMessages()
        lastReadOutboxIds.clear()
        replacedMessageIds.clear()
        pollMessageIds.clear()
        synchronized(pollTargetsByPollId) { pollTargetsByPollId.clear() }
        synchronized(recentMessageChatOrder) { recentMessageChatOrder.clear() }
        resetChatCacheSavedState()
    }
}
