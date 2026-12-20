package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi

/**
 * Chat-list loading and pagination (loadChats / loadMoreChats /
 * the TdApi.Chats result chaining), extracted verbatim from
 * TelegramManager (CODE-01 slice 110). TelegramManager keeps
 * delegating stubs with the original signatures and defaults,
 * plus the test-visible knownChatListTotal property delegating
 * here; the coroutine scope, TDLib client provider, result
 * handler, shared chat map and batch-fetch callback arrive as
 * seams so behaviour is unchanged. A failed GetChats clears the
 * in-flight flag through clearLoadInFlight.
 */
class ChatLoadFlow(
    private val scope: CoroutineScope,
    private val tdClient: () -> Client?,
    private val resultHandler: Client.ResultHandler,
    private val chatMap: MutableMap<Long, ChatModel>,
    private val dispatchChatBatches: (LongArray, Boolean) -> Unit,
) {
    private val _chatListLoadState = MutableStateFlow(LoadState.IDLE)
    val chatListLoadState: StateFlow<LoadState> = _chatListLoadState.asStateFlow()

    fun loadChats(limit: Int = 30) {
        val client = tdClient() ?: return
        chatsLoadInFlight = true
        lastChatsRequestedLimit = limit
        _chatListLoadState.value = LoadState.LOADING
        client.send(TdApi.GetChats(TdApi.ChatListMain(), limit), resultHandler)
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
        val client = tdClient() ?: return
        chatsLoadInFlight = true
        if (_chatListLoadState.value != LoadState.LOADED) {
            _chatListLoadState.value = LoadState.LOADING
        }
        val limit = currentCount + step
        lastChatsRequestedLimit = limit
        client.send(TdApi.GetChats(TdApi.ChatListMain(), limit), resultHandler)
    }

    fun handleChatsResult(chatsResult: TdApi.Chats) {
        knownChatListTotal = chatsResult.totalCount
        chatsLoadInFlight = false
        _chatListLoadState.value = LoadState.LOADED
        val mapSizeBefore = synchronized(chatMap) { chatMap.size }
        dispatchChatBatches(chatsResult.chatIds, true)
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

    /** A failed GetChats must not wedge pagination (see Error branch). */
    fun clearLoadInFlight() {
        val wasInFlight = chatsLoadInFlight
        chatsLoadInFlight = false
        if (wasInFlight || _chatListLoadState.value == LoadState.LOADING) {
            _chatListLoadState.value = LoadState.ERROR
        }
    }

    /** Reset chat-list pagination and load state on account switch. */
    fun resetLoadState() {
        knownChatListTotal = -1
        chatsLoadInFlight = false
        lastChatsRequestedLimit = 0
        chatsLoadNoGrowthChains = 0
        _chatListLoadState.value = LoadState.IDLE
    }
}
