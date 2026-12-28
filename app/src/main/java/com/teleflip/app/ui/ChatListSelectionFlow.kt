package com.teleflip.app.ui

import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.model.ChatModel

/**
 * Live state and UI synchronization for inline chat-list multi-select mode.
 * Coordinates selection membership, adapter partial updates, top bar/hint/softkey
 * refresh, accessibility announcements, and TDLib list-update pruning.
 */
class ChatListSelectionFlow(
    private val chatListAdapter: () -> ChatListAdapter?,
    private val rvChats: () -> RecyclerView?,
    private val applyChatListSoftkeys: () -> Unit,
) {
    var isSelectionMode: Boolean = false
        private set

    private val _selectedChatIds = linkedSetOf<Long>()

    val selectedChatIds: Set<Long>
        get() = _selectedChatIds.toSet()

    val selectedCount: Int
        get() = _selectedChatIds.size

    fun enterSelectionMode(initialChat: ChatModel? = null) {
        isSelectionMode = true
        _selectedChatIds.clear()
        if (initialChat != null) {
            _selectedChatIds.add(initialChat.id)
        }
        syncUi()
        if (initialChat != null) {
            announce(
                ChatListSelectionPolicy.toggleAnnouncement(
                    chatTitle = initialChat.title,
                    isNowSelected = true,
                    totalSelected = _selectedChatIds.size,
                ),
            )
        }
    }

    fun exitSelectionMode(): Boolean {
        if (!isSelectionMode && _selectedChatIds.isEmpty()) return false
        isSelectionMode = false
        _selectedChatIds.clear()
        syncUi()
        return true
    }

    fun toggleChatSelection(chat: ChatModel): Boolean {
        if (!isSelectionMode) {
            enterSelectionMode(chat)
            return true
        }
        val isNowSelected =
            if (_selectedChatIds.contains(chat.id)) {
                _selectedChatIds.remove(chat.id)
                false
            } else {
                _selectedChatIds.add(chat.id)
                true
            }
        syncUi()
        announce(
            ChatListSelectionPolicy.toggleAnnouncement(
                chatTitle = chat.title,
                isNowSelected = isNowSelected,
                totalSelected = _selectedChatIds.size,
            ),
        )
        return isNowSelected
    }

    fun pruneSelection(visibleChats: List<ChatModel>) {
        if (!isSelectionMode || _selectedChatIds.isEmpty()) return
        val pruned = ChatListSelectionPolicy.pruneSelection(_selectedChatIds, visibleChats)
        if (pruned.size != _selectedChatIds.size) {
            _selectedChatIds.clear()
            _selectedChatIds.addAll(pruned)
            syncUi()
        }
    }

    fun selectedChatsIn(visibleChats: List<ChatModel>): List<ChatModel> {
        if (_selectedChatIds.isEmpty()) return emptyList()
        return visibleChats.filter { it.id in _selectedChatIds }
    }

    fun syncAdapterState() {
        chatListAdapter()?.setSelectionState(isSelectionMode, _selectedChatIds)
    }

    private fun syncUi() {
        syncAdapterState()
        applyChatListSoftkeys()
    }

    private fun announce(message: String) {
        rvChats()?.announceForAccessibility(message)
    }
}
