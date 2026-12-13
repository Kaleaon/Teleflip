package com.teleflip.app.ui

import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.media.VoiceRecorder
import com.teleflip.app.media.VoiceRecording
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Live MainActivity state the conversation render reads/writes. */
class ConversationRenderState(
    val telegramManager: () -> TelegramManager,
    val activeChat: () -> ChatModel?,
    val setActiveChat: (ChatModel?) -> Unit,
    val setPendingTargetMessageId: (Long?) -> Unit,
    val currentScreen: () -> Screen,
    val setCurrentScreen: (Screen) -> Unit,
    val setFocusedMessageId: (Long?) -> Unit,
    val setInitialConversationScrollDone: (Boolean) -> Unit,
    val setLastAutoLoadedOldestMsgId: (Long) -> Unit,
)

/** Compose/recording state the conversation render reads/writes. */
class ConversationRenderComposeState(
    val activeReplyMessage: () -> MessageModel?,
    val setActiveReplyMessage: (MessageModel?) -> Unit,
    val activeEditMessage: () -> MessageModel?,
    val setActiveEditMessage: (MessageModel?) -> Unit,
    val draftSyncJob: () -> Job?,
    val setDraftSyncJob: (Job?) -> Unit,
    val pendingVoiceRecording: () -> VoiceRecording?,
    val voiceRecorder: () -> VoiceRecorder,
    val setComposeInputEngine: (KeypadInputEngine?) -> Unit,
)

/** Conversation views (header, message list, recording bar). */
class ConversationRenderViewsA(
    val mainContainer: () -> FrameLayout,
    val setTvConvSubtitle: (TextView?) -> Unit,
    val rvMessages: () -> RecyclerView?,
    val setRvMessages: (RecyclerView?) -> Unit,
    val setLayoutVoiceRecording: (LinearLayout?) -> Unit,
    val setLayoutCompose: (LinearLayout?) -> Unit,
    val setTvRecordTimer: (TextView?) -> Unit,
    val setTvRecordStatus: (TextView?) -> Unit,
    val layoutReplyEditBar: () -> View?,
)

/** Conversation views (reply bar, pinned/slow-mode banners). */
class ConversationRenderViewsB(
    val setLayoutReplyEditBar: (View?) -> Unit,
    val setTvReplyEditPreview: (TextView?) -> Unit,
    val layoutPinnedBanner: () -> View?,
    val setLayoutPinnedBanner: (View?) -> Unit,
    val setTvPinnedBannerText: (TextView?) -> Unit,
    val setLayoutSlowModeBanner: (View?) -> Unit,
    val setTvSlowModeBannerText: (TextView?) -> Unit,
    val btnCancelReplyEdit: () -> Button?,
    val setBtnCancelReplyEdit: (Button?) -> Unit,
)

/** Conversation views (jump button, adapter, compose row). */
class ConversationRenderViewsC(
    val btnJumpToBottom: () -> Button?,
    val setBtnJumpToBottom: (Button?) -> Unit,
    val messageAdapter: () -> MessageAdapter?,
    val setMessageAdapter: (MessageAdapter?) -> Unit,
    val etComposeInput: () -> EditText?,
    val setEtComposeInput: (EditText?) -> Unit,
    val btnSendMessage: () -> Button?,
    val setBtnSendMessage: (Button?) -> Unit,
    val composeInputEngine: () -> KeypadInputEngine?,
)

/** MainActivity actions the conversation render calls back into. */
class ConversationRenderActions(
    val commitActiveInputEngines: () -> Unit,
    val showProfileScreen: (ChatModel) -> Unit,
    val focusMessageAt: (Int) -> Unit,
    val showToast: (String) -> Unit,
    val dispatchOutboundMessageWithOptions: (ChatModel) -> Unit,
    val jumpToQuotedMessage: (Long) -> Boolean,
    val onComposeCharCommitted: (ChatModel) -> Unit = {},
    val onComposeTextChanged: (Int, Int, Int, CharSequence?) -> Unit = { _, _, _, _ -> },
    val onComposeAfterTextChanged: (ChatModel) -> Unit = {},
)

/** Sibling flows the conversation render reaches (first group). */
class ConversationRenderSiblingsA(
    val conversationPresenceReadFlow: () -> ConversationPresenceReadFlow,
    val chatFolderAppearanceDialogs: () -> ChatFolderAppearanceDialogs,
    val slowModeResendFlow: () -> SlowModeResendFlow,
    val replyEditComposeFlow: () -> ReplyEditComposeFlow,
    val focusedMessageSoftkeys: () -> FocusedMessageSoftkeys,
    val mediaMessageActions: () -> MediaMessageActions,
    val accessibilityActions: () -> AccessibilityActions,
    val conversationMenus: () -> ConversationMenus,
    val pinnedBannerFlow: () -> PinnedBannerFlow,
)

/** Sibling flows the conversation render reaches (second group). */
class ConversationRenderSiblingsB(
    val inlineBotDrawerController: () -> InlineBotDrawerController,
    val smallDialogsFlow: () -> SmallDialogsFlow,
    val conversationKeypadSoftkeyFlow: () -> ConversationKeypadSoftkeyFlow,
    val conversationFocusFlow: () -> ConversationFocusFlow,
    val attachMenuDialogs: () -> AttachMenuDialogs,
    val overlaySoftkeySync: () -> OverlaySoftkeySync,
    val starsTopUpRecovery: () -> StarsTopUpRecoveryCoordinator,
    val softkeyManager: () -> SoftkeyManager,
)

/**
 * Conversation screen render (header, message list, compose row,
 * softkeys) verbatim. Extracted from `MainActivity` (CODE-01
 * slice 65); the delegating stub there keeps call sites and the
 * reflection test unchanged, and live state/views/sibling flows
 * arrive as providers so constructing this holder forces nothing
 * early.
 */
class ConversationRenderFlow(
    private val activity: AppCompatActivity,
    private val state: ConversationRenderState,
    private val composeState: ConversationRenderComposeState,
    private val viewsA: ConversationRenderViewsA,
    private val viewsB: ConversationRenderViewsB,
    private val viewsC: ConversationRenderViewsC,
    private val actions: ConversationRenderActions,
    private val siblingsA: ConversationRenderSiblingsA,
    private val siblingsB: ConversationRenderSiblingsB,
) {
    fun renderConversation(
        chat: ChatModel,
        targetMessageId: Long? = null,
    ) {
        actions.commitActiveInputEngines()
        state.setActiveChat(chat)
        state.setPendingTargetMessageId(targetMessageId)
        state.setCurrentScreen(Screen.CONVERSATION)
        state.telegramManager().openChat(chat.id)
        if (chat.chatType == ChatType.CHANNEL) {
            state.telegramManager().loadSponsoredMessages(chat.id)
        }
        viewsA.mainContainer().removeAllViews()

        val view = LayoutInflater.from(activity).inflate(R.layout.view_chat_conversation, viewsA.mainContainer(), true)

        val tvConvTitle = view.findViewById<TextView>(R.id.tv_conv_title)
        tvConvTitle.text = chat.title
        val tvConvStarBadge = view.findViewById<TextView>(R.id.tv_conv_star_badge)
        tvConvStarBadge?.visibility = if (chat.isPremium) View.VISIBLE else View.GONE
        val subtitle = view.findViewById<TextView>(R.id.tv_conv_subtitle)
        viewsA.setTvConvSubtitle(subtitle)
        subtitle.text = siblingsA.conversationPresenceReadFlow().conversationHeaderSubtitle(chat)
        siblingsA.conversationPresenceReadFlow().startConversationStatusUpdates(chat)

        val ivConvAvatar = view.findViewById<ImageView>(R.id.iv_conv_avatar)
        val tvConvAvatar = view.findViewById<TextView>(R.id.tv_conv_avatar)
        ivConvAvatar?.contentDescription = ContentDescriptionFormatter.getAvatarDescription(activity, chat.title)
        ivConvAvatar?.loadCircularAvatarOrFallback(chat.avatarPath, chat.avatarLetters, tvConvAvatar)

        val openProfileListener = View.OnClickListener { actions.showProfileScreen(chat) }
        tvConvTitle.setOnClickListener(openProfileListener)
        tvConvTitle.isFocusable = false
        ivConvAvatar?.setOnClickListener(openProfileListener)
        ivConvAvatar?.isFocusable = false
        tvConvAvatar?.setOnClickListener(openProfileListener)
        tvConvAvatar?.isFocusable = false

        state.setFocusedMessageId(null)
        state.setInitialConversationScrollDone(false)
        state.setLastAutoLoadedOldestMsgId(0L)

        viewsA.setRvMessages(view.findViewById(R.id.rv_messages))
        val layoutManager =
            object : LinearLayoutManager(activity) {
                init {
                    stackFromEnd = true
                }

                override fun onRequestChildFocus(
                    parent: RecyclerView,
                    state: RecyclerView.State,
                    child: View,
                    focused: View?,
                ): Boolean {
                    // Prevent RecyclerView from performing unexpected jump-scrolls on tall messages
                    // when focus is managed deterministically via D-Pad in dispatchKeyEvent.
                    return true
                }
            }
        viewsA.rvMessages()?.layoutManager = layoutManager
        viewsA.rvMessages()?.itemAnimator = null
        siblingsA.chatFolderAppearanceDialogs().applyChatWallpaper(chat.id)

        viewsA.setLayoutVoiceRecording(view.findViewById(R.id.layout_voice_recording))
        viewsA.setLayoutCompose(view.findViewById(R.id.layout_compose))
        viewsA.setTvRecordTimer(view.findViewById(R.id.tv_record_timer))
        viewsA.setTvRecordStatus(view.findViewById(R.id.tv_record_status))
        viewsB.setLayoutReplyEditBar(view.findViewById(R.id.layout_reply_edit_bar))
        viewsA.layoutReplyEditBar()?.isFocusable = true
        viewsA.layoutReplyEditBar()?.isClickable = true
        viewsA.layoutReplyEditBar()?.setOnClickListener {
            val targetId = composeState.activeReplyMessage()?.id ?: composeState.activeEditMessage()?.id
            if (targetId != null) {
                val pos = viewsC.messageAdapter()?.getPositionForMessageId(targetId) ?: -1
                if (pos >= 0) {
                    actions.focusMessageAt(pos)
                } else {
                    actions.showToast("Quoted message not found")
                }
            }
        }
        viewsB.setTvReplyEditPreview(view.findViewById(R.id.tv_reply_edit_preview))
        viewsB.setLayoutPinnedBanner(view.findViewById(R.id.layout_pinned_banner))
        viewsB.layoutPinnedBanner()?.isFocusable = true
        viewsB.layoutPinnedBanner()?.isClickable = true
        viewsB.setTvPinnedBannerText(view.findViewById(R.id.tv_pinned_banner_text))
        viewsB.setLayoutSlowModeBanner(view.findViewById(R.id.layout_slow_mode_banner))
        viewsB.setTvSlowModeBannerText(view.findViewById(R.id.tv_slow_mode_banner_text))
        siblingsA.slowModeResendFlow().startSlowModeTicker(chat.id)
        viewsB.setBtnCancelReplyEdit(view.findViewById(R.id.btn_cancel_reply_edit))
        viewsB.btnCancelReplyEdit()?.setOnClickListener {
            siblingsA.replyEditComposeFlow().clearReplyOrEditMode()
        }
        viewsC.setBtnJumpToBottom(view.findViewById(R.id.btn_jump_to_bottom))
        viewsC.btnJumpToBottom()?.setOnClickListener {
            val count = viewsC.messageAdapter()?.itemCount ?: 0
            if (count > 0) {
                viewsA.rvMessages()?.smoothScrollToPosition(count - 1)
                actions.focusMessageAt(count - 1)
            }
        }
        composeState.setActiveReplyMessage(null)
        composeState.setActiveEditMessage(null)

        val adapter =
            MessageAdapter(
                onMessageFocused = { focusedMsg ->
                    state.setFocusedMessageId(focusedMsg.id)
                    siblingsA.focusedMessageSoftkeys().updateSoftkeysForFocusedMessage(chat, focusedMsg)
                },
                onMessageAction = { clickedMsg ->
                    siblingsA.focusedMessageSoftkeys().handleMessageActionClick(clickedMsg)
                },
                onTranscribeClick = { msg ->
                    siblingsA.mediaMessageActions().handleTranscribeVoiceMessage(msg)
                },
                customEmojiResolver = { key ->
                    state.telegramManager().getCustomEmojiFilePath(key)
                },
                onMessageAccessibilityAction = { actionId, msg ->
                    siblingsA.accessibilityActions().handleMessageAccessibilityAction(actionId, msg)
                },
                onQuoteClick = { quotedMessageId ->
                    actions.jumpToQuotedMessage(quotedMessageId)
                },
                onReplyQuoteClick = { quoteMsg ->
                    actions.jumpToQuotedMessage(quoteMsg.replyToMessageId)
                },
                onReactionsClick = { rxnMsg ->
                    siblingsA.conversationMenus().showReactionPickerDialog(rxnMsg)
                },
                onInlineControlFocused = { focusedMsg, controlId ->
                    state.setFocusedMessageId(focusedMsg.id)
                    siblingsB.conversationKeypadSoftkeyFlow().updateSoftkeysForInlineControl(focusedMsg, controlId)
                },
            )
        viewsC.setMessageAdapter(adapter)
        viewsA.rvMessages()?.adapter = adapter

        val currentMsgs =
            siblingsA.conversationPresenceReadFlow().visibleTopicMessages(chat, state.telegramManager().messages.value[chat.id] ?: emptyList())
        viewsC.messageAdapter()?.submitList(currentMsgs)
        siblingsA.pinnedBannerFlow().updatePinnedMessageBanner(chat, currentMsgs)
        // Fresh open: forget the watermark so a chat Joe marked
        // unread by hand is marked read again on opening.
        siblingsA.conversationPresenceReadFlow().resetReadMark()
        siblingsA.conversationPresenceReadFlow().markReadBounded(chat.id, currentMsgs, chat.activeTopicId)
        var needsTargetHistoryFetch = false
        if (targetMessageId != null) {
            val pos = viewsC.messageAdapter()?.getPositionForMessageId(targetMessageId) ?: -1
            if (pos != -1) {
                viewsA.rvMessages()?.scrollToPosition(pos)
                viewsA.rvMessages()?.post {
                    viewsA.rvMessages()?.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus()
                }
                state.setPendingTargetMessageId(null)
                state.setInitialConversationScrollDone(true)
            } else {
                state.setPendingTargetMessageId(targetMessageId)
                state.setInitialConversationScrollDone(true)
                needsTargetHistoryFetch = true
            }
        } else if (currentMsgs.isNotEmpty()) {
            viewsA.rvMessages()?.scrollToPosition(currentMsgs.size - 1)
            state.setInitialConversationScrollDone(true)
        }

        // Fetch live chat history from TDLib (or surrounding window when jumping to an uncached message)
        if (needsTargetHistoryFetch && targetMessageId != null) {
            state.telegramManager().jumpToMessage(chat.id, targetMessageId) { found ->
                if (!found && state.activeChat()?.id == chat.id && state.currentScreen() == Screen.CONVERSATION) {
                    state.telegramManager().loadMessages(chat.id)
                }
            }
        } else {
            state.telegramManager().loadMessages(chat.id)
        }

        // Lazy load older messages when scrolling up to the top
        viewsA.rvMessages()?.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrolled(
                    recyclerView: RecyclerView,
                    dx: Int,
                    dy: Int,
                ) {
                    val lm = recyclerView.layoutManager as? LinearLayoutManager ?: return
                    val lastVisible = lm.findLastVisibleItemPosition()
                    val totalCount = lm.itemCount
                    if (totalCount > 0 && lastVisible < totalCount - 2) {
                        viewsC.btnJumpToBottom()?.visibility = View.VISIBLE
                    } else {
                        val hadFocus = viewsC.btnJumpToBottom()?.hasFocus() == true
                        viewsC.btnJumpToBottom()?.visibility = View.GONE
                        if (hadFocus) {
                            siblingsB.conversationFocusFlow().restoreFocusAfterConversationControlHidden(preferTopMessage = false)
                        }
                    }

                    if (dy < 0) {
                        val firstVisible = lm.findFirstVisibleItemPosition()
                        if (firstVisible <= 1) {
                            val msgs =
                                siblingsA.conversationPresenceReadFlow().visibleTopicMessages(
                                    chat,
                                    state.telegramManager().messages.value[chat.id] ?: emptyList(),
                                )
                            if (msgs.isNotEmpty()) {
                                state.telegramManager().loadMessages(chat.id, fromMessageId = msgs.first().id)
                            }
                        }
                    }
                }
            },
        )

        viewsC.setEtComposeInput(view.findViewById(R.id.et_message_input))
        siblingsB.inlineBotDrawerController().bind(view, viewsC.etComposeInput())
        val tvMode = view.findViewById<TextView>(R.id.tv_input_mode)
        viewsC.setBtnSendMessage(view.findViewById(R.id.btn_send))

        val engine =
            KeypadInputEngine(
                editText = viewsC.etComposeInput()!!,
                modeIndicator = tvMode,
                timeoutMs = state.telegramManager().keypadTimeoutMs,
                onSymbolRequested = { siblingsB.smallDialogsFlow().showSymbolsDialog { symbol -> viewsC.composeInputEngine()?.insertSymbol(symbol) } },
                onCharCommitted = { actions.onComposeCharCommitted(chat) },
            )
        composeState.setComposeInputEngine(engine)

        val savedDraft = state.telegramManager().getChatDraft(chat.id)
        if (savedDraft.isNotBlank()) {
            viewsC.etComposeInput()?.setText(savedDraft)
            viewsC.etComposeInput()?.setSelection(savedDraft.length)
        }

        val doSend = {
            actions.dispatchOutboundMessageWithOptions(chat)
        }

        viewsC.btnSendMessage()?.setOnClickListener { doSend() }

        viewsC.etComposeInput()?.addTextChangedListener(
            object : android.text.TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) {}

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int,
                ) {
                    actions.onComposeTextChanged(start, before, count, s)
                    if (!s.isNullOrEmpty()) {
                        state.telegramManager().sendTypingAction(chat.id, chat.activeTopicId)
                    } else if (before > 0) {
                        state.telegramManager().cancelTypingAction(chat.id, chat.activeTopicId)
                    }
                }

                override fun afterTextChanged(s: android.text.Editable?) {
                    siblingsB.inlineBotDrawerController().onComposeTextChanged(s?.toString().orEmpty())
                    composeState.draftSyncJob()?.cancel()
                    composeState.setDraftSyncJob(
                        activity.lifecycleScope.launch {
                            delay(500L)
                            val text = s?.toString()?.trim().orEmpty()
                            state.telegramManager().saveChatDraft(chat.id, text)
                        },
                    )
                    actions.onComposeAfterTextChanged(chat)
                }
            },
        )

        viewsC.etComposeInput()?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                state.setFocusedMessageId(null)
            }
            if (hasFocus && !composeState.voiceRecorder().isRecording() && composeState.pendingVoiceRecording() == null) {
                siblingsB.conversationKeypadSoftkeyFlow().updateComposeSoftkeys(chat)
            } else if (!hasFocus) {
                viewsC.composeInputEngine()?.commitCurrentChar()
            }
        }

        siblingsB.conversationFocusFlow().bindConversationControlFocusListeners(chat)

        // Default softkeys
        siblingsB.softkeyManager().update(
            left = "Attach",
            center = "Send",
            right = siblingsB.conversationKeypadSoftkeyFlow().conversationRightSoftkeyLabel(),
            onLeft = { siblingsB.attachMenuDialogs().showAttachMenu(chat) },
            onCenter = {
                if (viewsC.etComposeInput()?.hasFocus() == true) {
                    doSend()
                } else {
                    viewsC.etComposeInput()?.requestFocus()
                }
            },
            onRight = { siblingsB.conversationKeypadSoftkeyFlow().handleConversationRightSoftkey() },
        )

        viewsC.etComposeInput()?.requestFocus()
        siblingsB.overlaySoftkeySync().updateActiveCallOverlay()
        siblingsB.starsTopUpRecovery().maybePromptRetry(chat)
    }
}
