package com.teleflip.app.ui

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Job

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
    val rvChats: () -> RecyclerView?,
    val setRvChats: (RecyclerView?) -> Unit,
    val chatListAdapter: () -> ChatListAdapter?,
    val setChatListAdapter: (ChatListAdapter?) -> Unit,
    val etComposeInput: () -> EditText?,
    val setTvConvSubtitle: (TextView?) -> Unit,
    val draftSyncJob: () -> Job?,
    val setDraftSyncJob: (Job?) -> Unit,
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
}

/** Tab/filter/softkey wiring [ChatListRenderFlow] still delegates to. */
interface ChatListRenderTabs {
    fun setupTabs(rootView: View)

    fun renderChatFolderTabs(rootView: View)

    fun applyChatListSoftkeys()

    fun applyChatFilterAndDebounce()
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
) {
    fun renderChatListScreen() {
        host.commitActiveInputEngines()
        views.draftSyncJob()?.cancel()
        views.setDraftSyncJob(null)
        host.cancelStatusUpdates()
        views.setTvConvSubtitle(null)
        if (state.currentScreen() == Screen.CONVERSATION && state.activeEditMessage() == null) {
            state.activeChat()?.let { chat ->
                val currentDraft =
                    views
                        .etComposeInput()
                        ?.text
                        ?.toString()
                        ?.trim()
                        .orEmpty()
                telegramManager().saveChatDraft(chat.id, currentDraft)
            }
        }
        state.setActiveReplyMessage(null)
        state.setActiveEditMessage(null)
        state.setCurrentScreen(Screen.CHAT_LIST)
        state.activeChat()?.let { telegramManager().closeChat(it.id) }
        state.setActiveChat(null)
        host.cancelActiveVoiceOperations()
        views.mainContainer().removeAllViews()

        val view = LayoutInflater.from(activity).inflate(R.layout.view_chat_list, views.mainContainer(), true)
        activity.findViewById<TextView>(R.id.tv_connection_status)?.text =
            telegramManager().connectionState.value

        views.setRvChats(view.findViewById(R.id.rv_chats))
        views.rvChats()?.layoutManager = LinearLayoutManager(activity)
        views.rvChats()?.itemAnimator = null
        views.setChatListAdapter(
            ChatListAdapter(
                onChatFocused = { chat ->
                    state.setFocusedChatId(chat.id)
                },
                onChatSelected = { chat ->
                    state.setFocusedChatId(chat.id)
                    host.openConversation(chat)
                },
                onChatAction = { actionId, chat ->
                    host.handleChatAccessibilityAction(actionId, chat)
                },
            ),
        )
        views.rvChats()?.adapter = views.chatListAdapter()

        // Lazy loading / pagination on scroll
        views.rvChats()?.addOnScrollListener(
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

        views.rvChats()?.post {
            val count = views.chatListAdapter()?.itemCount ?: 0
            if (count > 0) {
                val targetPos =
                    state.focusedChatId()?.let { id ->
                        views.chatListAdapter()?.getPositionForChatId(id)?.takeIf { it in 0 until count }
                    } ?: 0
                host.focusChatAt(targetPos)
            } else {
                view.findViewById<View>(R.id.tab_all)?.requestFocus()
            }
        }
        host.updateActiveCallOverlay()
    }
}
