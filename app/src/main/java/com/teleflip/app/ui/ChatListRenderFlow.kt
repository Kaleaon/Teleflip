package com.teleflip.app.ui

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.TelegramManager

/** Live screen/chat state for [ChatListRenderFlow], as providers. */
class ChatListRenderState(
    val currentScreen: () -> Screen,
    val setCurrentScreen: (Screen) -> Unit,
    val activeChat: () -> ChatModel?,
    val setActiveChat: (ChatModel?) -> Unit,
    val activeEditMessage: () -> MessageModel?,
    val setActiveEditMessage: (MessageModel?) -> Unit,
    val setActiveReplyMessage: (MessageModel?) -> Unit,
    val focusedChatId: () -> Long?,
    val setFocusedChatId: (Long?) -> Unit,
)

/** Live views for [ChatListRenderFlow], as providers. */
class ChatListRenderViews(
    val mainContainer: () -> FrameLayout,
    val swapScreenBinding: (ChatListBinding) -> Unit,
)

/** MainActivity actions [ChatListRenderFlow] still delegates to. */
interface ChatListRenderHost {
    fun commitActiveInputEngines()

    fun cancelStatusUpdates()

    fun cancelActiveVoiceOperations()

    fun openConversation(chat: ChatModel)

    fun handleChatAccessibilityAction(
        actionId: Int,
        chat: ChatModel,
    ): Boolean

    fun loadMoreChatsForActiveTab()

    fun focusChatAt(position: Int)

    fun updateActiveCallOverlay()

    fun lockAppNow() {}
}

/** Tab/filter/softkey wiring [ChatListRenderFlow] still delegates to. */
interface ChatListRenderTabs {
    fun setupTabs(rootView: View)

    fun renderChatFolderTabs(rootView: View)

    fun applyChatListSoftkeys()

    fun applyChatFilterAndDebounce()

    fun focusSelectedTabView(): Boolean = false
}

/**
 * Chat-list screen render: leaving-conversation teardown (draft
 * save, close chat), list/adapter setup with D-pad focus restore,
 * pagination listener, tab + softkey + filter wiring. Extracted
 * verbatim from `MainActivity` (CODE-01 slice 48); the delegating
 * stub there keeps every call site unchanged, and live state and
 * views arrive as providers so constructing this holder forces
 * nothing early.
 */
class ChatListRenderFlow(
    private val activity: Activity,
    private val telegramManager: () -> TelegramManager,
    private val state: ChatListRenderState,
    private val views: ChatListRenderViews,
    private val host: ChatListRenderHost,
    private val tabs: ChatListRenderTabs,
    private val selectionFlow: () -> ChatListSelectionFlow? = { null },
) {
    fun renderChatListScreen() {
        val view = LayoutInflater.from(activity).inflate(R.layout.view_chat_list, views.mainContainer(), false)
        val binding = ChatListBinding(view)
        views.swapScreenBinding(binding)
        host.cancelStatusUpdates()
        state.setActiveReplyMessage(null)
        state.setActiveEditMessage(null)
        state.setCurrentScreen(Screen.CHAT_LIST)
        state.activeChat()?.let { telegramManager().closeChat(it.id) }
        state.setActiveChat(null)
        host.cancelActiveVoiceOperations()

        bindHeaderControls(view)

        val rvChats = binding.rvChats
        rvChats?.layoutManager = LinearLayoutManager(activity)
        rvChats?.itemAnimator = null
        val adapter =
            ChatListAdapter(
                onChatFocused = { chat ->
                    state.setFocusedChatId(chat.id)
                },
                onChatSelected = { chat ->
                    state.setFocusedChatId(chat.id)
                    val selection = selectionFlow()
                    if (selection?.isSelectionMode == true) {
                        selection.toggleChatSelection(chat)
                    } else {
                        host.openConversation(chat)
                    }
                },
                onChatAction = { actionId, chat ->
                    host.handleChatAccessibilityAction(actionId, chat)
                },
                onChatLongPressed = { chat ->
                    state.setFocusedChatId(chat.id)
                    val selection = selectionFlow()
                    if (selection != null) {
                        if (selection.isSelectionMode) {
                            selection.toggleChatSelection(chat)
                        } else {
                            selection.enterSelectionMode(chat)
                        }
                    }
                },
            )
        selectionFlow()?.let { selection ->
            adapter.setSelectionState(selection.isSelectionMode, selection.selectedChatIds)
        }
        binding.chatListAdapter = adapter
        rvChats?.adapter = adapter

        // Lazy loading / pagination on scroll
        rvChats?.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrolled(
                    recyclerView: RecyclerView,
                    dx: Int,
                    dy: Int,
                ) {
                    if (dy > 0) {
                        val lm = recyclerView.layoutManager as? LinearLayoutManager ?: return
                        val visibleItemCount = lm.childCount
                        val totalItemCount = lm.itemCount
                        val firstVisibleItem = lm.findFirstVisibleItemPosition()
                        if ((visibleItemCount + firstVisibleItem) >= totalItemCount - 2 && totalItemCount >= 10) {
                            host.loadMoreChatsForActiveTab()
                        }
                    }
                }
            },
        )

        tabs.setupTabs(view)
        tabs.renderChatFolderTabs(view)

        tabs.applyChatListSoftkeys()

        tabs.applyChatFilterAndDebounce()

        rvChats?.post {
            val count = binding.chatListAdapter?.itemCount ?: 0
            if (count > 0) {
                val targetPos =
                    state.focusedChatId()?.let { id ->
                        binding.chatListAdapter?.getPositionForChatId(id)?.takeIf { it in 0 until count }
                    } ?: 0
                host.focusChatAt(targetPos)
            } else if (!tabs.focusSelectedTabView()) {
                view.findViewById<View>(R.id.tab_all)?.requestFocus()
            }
        }
        host.updateActiveCallOverlay()
    }

    private fun bindHeaderControls(view: View) {
        val headerFocusListener =
            View.OnFocusChangeListener { _, _ ->
                if (state.currentScreen() == Screen.CHAT_LIST &&
                    activity.findViewById<View>(R.id.layout_active_call_overlay)?.hasFocus() != true &&
                    activity.findViewById<View>(R.id.layout_audio_mini_player)?.hasFocus() != true
                ) {
                    tabs.applyChatListSoftkeys()
                }
            }

        val btnQuickLock = view.findViewById<View>(R.id.btn_quick_lock)
        btnQuickLock?.visibility = if (PasscodeManager.isEnabled(activity)) View.VISIBLE else View.GONE
        btnQuickLock?.setOnClickListener {
            host.lockAppNow()
        }
        btnQuickLock?.onFocusChangeListener = headerFocusListener

        val tvConnectionStatus = view.findViewById<TextView>(R.id.tv_connection_status)
        tvConnectionStatus?.text = telegramManager().connectionState.value
        tvConnectionStatus?.setOnClickListener {
            ConnectionStatusPolicy.showConnectionRecoveryMenu(
                context = activity,
                telegramManager = telegramManager(),
            )
        }
        tvConnectionStatus?.onFocusChangeListener = headerFocusListener
    }
}
