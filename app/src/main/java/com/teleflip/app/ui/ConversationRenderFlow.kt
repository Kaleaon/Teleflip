package com.teleflip.app.ui

import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.model.ChatDraft
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.DirectMessagesPolicy
import com.teleflip.app.model.ForumTopicNavPolicy
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.QuoteChunk
import com.teleflip.app.model.SavedMessagesPolicy
import com.teleflip.app.model.UnreadDividerPolicy
import com.teleflip.app.telegram.LoadState
import com.teleflip.app.telegram.TelegramManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Live MainActivity state the conversation render reads/writes. */
@Suppress("LongParameterList")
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
    val setSessionUnreadAnchor: (Long, Int) -> Unit = { _, _ -> },
    val setPendingUnreadAnchorFetch: (Boolean) -> Unit = {},
)

/** Compose/recording state the conversation render reads/writes. */
class ConversationRenderComposeState(
    val activeReplyMessage: () -> MessageModel?,
    val setActiveReplyMessage: (MessageModel?) -> Unit,
    val activeEditMessage: () -> MessageModel?,
    val setActiveEditMessage: (MessageModel?) -> Unit,
    val draftSyncJob: () -> Job?,
    val setDraftSyncJob: (Job?) -> Unit,
    val audioCaptureMode: () -> AudioCaptureMode,
    val setComposeInputEngine: (KeypadInputEngine?) -> Unit,
    val activeReplyQuote: () -> QuoteChunk? = { null },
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
@Suppress("LongParameterList")
class ConversationRenderActions(
    val commitActiveInputEngines: () -> Unit,
    val showProfileScreen: (ChatModel) -> Unit,
    val focusMessageAt: (Int) -> Unit,
    val showToast: (String) -> Unit,
    val dispatchOutboundMessageWithOptions: (ChatModel) -> Unit,
    val jumpToQuotedMessage: (Long) -> Boolean,
    val popJumpBackPosition: () -> Boolean = { false },
    val updateJumpBackUi: () -> Unit = {},
    val onComposeCharCommitted: (ChatModel) -> Unit = {},
    val onComposeTextChanged: (Int, Int, Int, CharSequence?) -> Unit = { _, _, _, _ -> },
    val onComposeAfterTextChanged: (ChatModel) -> Unit = {},
    val updatePaidMessageBanner: (Long) -> Unit = {},
    val updateChatActionBanner: (ChatModel) -> Unit = {},
    val translationResolver: (MessageModel) -> Pair<String, String>? = { null },
    val updateTranslationBanner: (ChatModel) -> Unit = {},
    val onConversationScrolledForTranslation: (ChatModel) -> Unit = {},
    val syncActivePlaybackToAdapter: (Long, MessageAdapter) -> Unit = { _, _ -> },
    val showEmojiPicker: (ChatModel) -> Unit = {},
    val jumpToForwardedSource: (MessageModel) -> Unit = {},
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
@Suppress("LongParameterList")
class ConversationRenderSiblingsB(
    val inlineBotDrawerController: () -> InlineBotDrawerController,
    val smallDialogsFlow: () -> SmallDialogsFlow,
    val conversationKeypadSoftkeyFlow: () -> ConversationKeypadSoftkeyFlow,
    val conversationFocusFlow: () -> ConversationFocusFlow,
    val attachMenuDialogs: () -> AttachMenuDialogs,
    val overlaySoftkeySync: () -> OverlaySoftkeySync,
    val starsTopUpRecovery: () -> StarsTopUpRecoveryCoordinator,
    val softkeyManager: () -> SoftkeyManager,
    val swapScreenBinding: (ConversationBinding) -> Unit = {},
    val unreadJumpBarFlow: () -> UnreadJumpBarFlow,
    val savedMessagesDialogs: () -> SavedMessagesDialogs? = { null },
    val bannerCoordinator: () -> ConversationBannerCoordinator? = { null },
    val inChatSearchController: () -> InChatSearchSessionController? = { null },
    val updateVoiceChatBanner: (ChatModel) -> Unit = {},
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
        val view = LayoutInflater.from(activity).inflate(R.layout.view_chat_conversation, viewsA.mainContainer(), false)
        val binding =
            ConversationBinding(
                rootView = view,
                chatId = chat.id,
                onClearWallpaperState = { siblingsA.chatFolderAppearanceDialogs().clearWallpaperState() },
                onUnbindInlineDrawer = { siblingsB.inlineBotDrawerController().unbind() },
            )
        siblingsB.swapScreenBinding(binding)
        siblingsB.bannerCoordinator()?.reset()
        siblingsB.inChatSearchController()?.clearIfDifferentChat(chat.id)
        siblingsB.inChatSearchController()?.bindBannerViews()
        binding.tvTopBannerCounter?.setOnClickListener {
            siblingsB.bannerCoordinator()?.cycleTopBanner(1)
        }
        siblingsB.updateVoiceChatBanner(chat)
        state.setActiveChat(chat)
        state.setPendingTargetMessageId(targetMessageId)
        state.setCurrentScreen(Screen.CONVERSATION)
        state.telegramManager().openChat(chat.id)
        if (chat.chatType == ChatType.CHANNEL) {
            state.telegramManager().loadSponsoredMessages(chat.id)
        }

        val tvConvTitle = view.findViewById<TextView>(R.id.tv_conv_title)
        tvConvTitle.text = chat.title
        val tvConvStarBadge = view.findViewById<TextView>(R.id.tv_conv_star_badge)
        tvConvStarBadge?.visibility = if (chat.isPremium) View.VISIBLE else View.GONE
        val subtitle = binding.tvConvSubtitle
        subtitle?.text = siblingsA.conversationPresenceReadFlow().conversationHeaderSubtitle(chat)
        siblingsA.conversationPresenceReadFlow().startConversationStatusUpdates(chat)

        val ivConvAvatar = binding.ivConvAvatar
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
        binding.rvMessages?.layoutManager = layoutManager
        binding.rvMessages?.itemAnimator = null
        siblingsA.chatFolderAppearanceDialogs().applyChatWallpaper(chat.id)

        binding.layoutReplyEditBar?.isFocusable = true
        binding.layoutReplyEditBar?.isClickable = true
        binding.layoutReplyEditBar?.setOnClickListener {
            val targetId = composeState.activeReplyMessage()?.id ?: composeState.activeEditMessage()?.id
            if (targetId != null) {
                actions.jumpToQuotedMessage(targetId)
            }
        }
        binding.layoutPinnedBanner?.isFocusable = true
        binding.layoutPinnedBanner?.isClickable = true
        binding.layoutSavedFilterBanner?.isFocusable = true
        binding.layoutSavedFilterBanner?.isClickable = true
        binding.layoutSavedFilterBanner?.setOnClickListener {
            siblingsB.savedMessagesDialogs()?.showActiveFilterBannerMenu(chat)
        }
        updateSavedFilterBanner(binding, chat)
        siblingsA.slowModeResendFlow().startSlowModeTicker(chat.id)
        binding.btnCancelReplyEdit?.setOnClickListener {
            siblingsA.replyEditComposeFlow().clearReplyOrEditMode()
        }
        binding.btnJumpBack?.setOnClickListener {
            actions.popJumpBackPosition()
        }
        binding.btnJumpToBottom?.setOnClickListener {
            handleJumpToBottomClick(state.activeChat() ?: chat)
        }
        composeState.setActiveReplyMessage(null)
        composeState.setActiveEditMessage(null)

        val adapter =
            MessageAdapter(
                onMessageFocused = { focusedMsg ->
                    state.setFocusedMessageId(focusedMsg.id)
                    siblingsA.focusedMessageSoftkeys().updateSoftkeysForFocusedMessage(chat, focusedMsg)
                    siblingsA.conversationPresenceReadFlow().markVisibleConversationRead()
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
                onReactionsClick = { rxnMsg ->
                    siblingsA.conversationMenus().showReactionPickerDialog(rxnMsg)
                },
                onInlineControlFocused = { focusedMsg, controlId ->
                    state.setFocusedMessageId(focusedMsg.id)
                    siblingsB.conversationKeypadSoftkeyFlow().updateSoftkeysForInlineControl(focusedMsg, controlId)
                    siblingsA.conversationPresenceReadFlow().markVisibleConversationRead()
                },
                onForwardHeaderClick = { forwardedMsg ->
                    actions.jumpToForwardedSource(forwardedMsg)
                },
            )
        adapter.translationResolver = actions.translationResolver
        viewsC.setMessageAdapter(adapter)
        viewsA.rvMessages()?.adapter = adapter
        actions.syncActivePlaybackToAdapter(chat.id, adapter)

        val shouldAnchorUnread =
            UnreadDividerPolicy.shouldAnchorToUnread(
                unreadCount = chat.unreadCount,
                lastReadInboxMessageId = chat.lastReadInboxMessageId,
                targetMessageId = targetMessageId,
                activeTopicId = chat.activeTopicId,
            )
        val sessionLastReadId = if (shouldAnchorUnread) chat.lastReadInboxMessageId else 0L
        val sessionUnreadCount = if (shouldAnchorUnread) chat.unreadCount else 0
        state.setSessionUnreadAnchor(sessionLastReadId, sessionUnreadCount)
        state.setPendingUnreadAnchorFetch(false)
        adapter.setUnreadDividerAnchor(sessionLastReadId, sessionUnreadCount)

        val currentMsgs =
            siblingsA.conversationPresenceReadFlow().visibleTopicMessages(chat, state.telegramManager().messages.value[chat.id] ?: emptyList())
        viewsC.messageAdapter()?.submitList(currentMsgs)
        actions.updateChatActionBanner(chat)
        actions.updateTranslationBanner(chat)
        siblingsA.pinnedBannerFlow().updatePinnedMessageBanner(chat, currentMsgs)
        siblingsB.unreadJumpBarFlow().bindClickListeners(chat)
        siblingsB.unreadJumpBarFlow().updateUnreadJumpBar(chat)
        // Fresh open: forget the watermark so a chat Joe marked
        // unread by hand can be marked read again once visible.
        siblingsA.conversationPresenceReadFlow().resetReadMark()
        anchorAndLoadInitialMessages(
            chat = chat,
            targetMessageId = targetMessageId,
            currentMsgs = currentMsgs,
            shouldAnchorUnread = shouldAnchorUnread,
            sessionLastReadId = sessionLastReadId,
            sessionUnreadCount = sessionUnreadCount,
        )
        updateConversationLoadStateUi(view, chat, currentMsgs)

        // Lazy load older/newer messages and mark visible messages read on scroll settle
        viewsA.rvMessages()?.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(
                    recyclerView: RecyclerView,
                    newState: Int,
                ) {
                    if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                        siblingsA.conversationPresenceReadFlow().markVisibleConversationRead()
                        updateJumpToBottomButton(state.activeChat() ?: chat)
                        siblingsB.overlaySoftkeySync().updateAudioMiniPlayerOverlay()
                    }
                }

                override fun onScrolled(
                    recyclerView: RecyclerView,
                    dx: Int,
                    dy: Int,
                ) {
                    val active = state.activeChat() ?: chat
                    updateJumpToBottomButton(active)
                    val lm = recyclerView.layoutManager as? LinearLayoutManager ?: return
                    if (dy < 0) {
                        val firstVisible = lm.findFirstVisibleItemPosition()
                        if (firstVisible <= 1) {
                            val msgs =
                                siblingsA.conversationPresenceReadFlow().visibleTopicMessages(
                                    active,
                                    state.telegramManager().messages.value[active.id] ?: emptyList(),
                                )
                            if (msgs.isNotEmpty()) {
                                if (isSavedMessagesScoped(active)) {
                                    state.telegramManager().loadOlderSavedMessagesScoped(msgs.first().id)
                                } else {
                                    state.telegramManager().loadMessages(active.id, fromMessageId = msgs.first().id)
                                }
                            }
                        }
                    } else if (dy > 0 && !isSavedMessagesScoped(active)) {
                        val lastVisible = lm.findLastVisibleItemPosition()
                        val totalCount = lm.itemCount
                        if (totalCount > 0 && lastVisible >= totalCount - 2) {
                            val msgs =
                                siblingsA.conversationPresenceReadFlow().visibleTopicMessages(
                                    active,
                                    state.telegramManager().messages.value[active.id] ?: emptyList(),
                                )
                            val newestLoadedId = msgs.lastOrNull()?.id ?: 0L
                            if (active.lastMessageId > 0L && newestLoadedId in 1L until active.lastMessageId) {
                                state.telegramManager().loadMessages(
                                    active.id,
                                    fromMessageId = newestLoadedId,
                                    limit = 30,
                                    offset = -30,
                                )
                            }
                        }
                    }
                    actions.onConversationScrolledForTranslation(chat)
                }
            },
        )

        siblingsB.inlineBotDrawerController().bind(view, binding.etComposeInput)
        val tvMode = view.findViewById<TextView>(R.id.tv_input_mode)

        val engine =
            KeypadInputEngine(
                editText = binding.etComposeInput!!,
                modeIndicator = tvMode,
                timeoutMs = state.telegramManager().keypadTimeoutMs,
                onSymbolRequested = {
                    siblingsB.smallDialogsFlow().showSymbolsDialog(
                        onOpenEmojiPicker = { actions.showEmojiPicker(chat) },
                    ) { symbol ->
                        binding.composeInputEngine?.insertSymbol(symbol)
                    }
                },
                onCharCommitted = { actions.onComposeCharCommitted(chat) },
            )
        binding.composeInputEngine = engine

        val savedDraftState = state.telegramManager().getChatDraftState(chat.id)
        val savedDraft = savedDraftState?.text ?: state.telegramManager().getChatDraft(chat.id)
        binding.restoredDraftText = savedDraft
        binding.openedAtMs = System.currentTimeMillis()
        binding.composeEditedSinceRestore = false
        binding.draftSendGuardArmed = savedDraft.isNotBlank()
        if (savedDraft.isNotBlank()) {
            viewsC.etComposeInput()?.setText(savedDraft)
            viewsC.etComposeInput()?.setSelection(savedDraft.length)
        }
        restoreSavedReplyDraft(chat, savedDraftState)

        val doSend = {
            actions.dispatchOutboundMessageWithOptions(chat)
        }

        viewsC.btnSendMessage()?.setOnClickListener { doSend() }
        actions.updatePaidMessageBanner(chat.id)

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
                    if (viewsC.etComposeInput()?.hasFocus() == true && composeState.audioCaptureMode() == AudioCaptureMode.NONE) {
                        siblingsB.conversationKeypadSoftkeyFlow().updateComposeSoftkeys(chat)
                    }
                }

                override fun afterTextChanged(s: android.text.Editable?) {
                    if (s?.toString().orEmpty().trim() != binding.restoredDraftText.trim()) {
                        binding.composeEditedSinceRestore = true
                    }
                    siblingsB.inlineBotDrawerController().onComposeTextChanged(s?.toString().orEmpty())
                    composeState.draftSyncJob()?.cancel()
                    if (composeState.activeEditMessage() == null) {
                        // Capture the text now: s is the live Editable,
                        // and reading it after the delay could see a
                        // cleared/replaced compose box and overwrite
                        // the saved draft with the wrong text.
                        val capturedText = s?.toString()?.trim().orEmpty()
                        composeState.setDraftSyncJob(
                            activity.lifecycleScope.launch {
                                delay(500L)
                                if (composeState.activeEditMessage() != null) return@launch
                                val text = capturedText
                                val replyMsg = composeState.activeReplyMessage()
                                val replyQuote = if (replyMsg != null) composeState.activeReplyQuote() else null
                                state.telegramManager().saveChatDraft(
                                    chatId = chat.id,
                                    draftText = text,
                                    replyToMessageId = replyMsg?.id ?: 0L,
                                    quoteText = replyQuote?.text,
                                    quotePosition = replyQuote?.position ?: 0,
                                )
                            },
                        )
                    }
                    actions.onComposeAfterTextChanged(chat)
                }
            },
        )

        viewsC.etComposeInput()?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) {
                state.setFocusedMessageId(null)
            }
            siblingsB.bannerCoordinator()?.onComposeFocusChanged(hasFocus)
            if (hasFocus && composeState.audioCaptureMode() == AudioCaptureMode.NONE) {
                siblingsB.conversationKeypadSoftkeyFlow().updateComposeSoftkeys(chat)
            } else if (!hasFocus) {
                viewsC.composeInputEngine()?.commitCurrentChar()
            }
        }

        siblingsB.conversationFocusFlow().bindConversationControlFocusListeners(chat)
        actions.updateJumpBackUi()

        // Default softkeys
        val useQuickReplies = siblingsB.conversationKeypadSoftkeyFlow().isQuickReplyShortcutActive()
        siblingsB.softkeyManager().update(
            left = "Attach",
            center = if (useQuickReplies) "Quick" else "Send",
            right = siblingsB.conversationKeypadSoftkeyFlow().conversationRightSoftkeyLabel(),
            onLeft = { siblingsB.attachMenuDialogs().showAttachMenu(chat) },
            onCenter = {
                if (viewsC.etComposeInput()?.hasFocus() == true) {
                    if (siblingsB.conversationKeypadSoftkeyFlow().isQuickReplyShortcutActive()) {
                        if (composeState.audioCaptureMode() == AudioCaptureMode.NONE) {
                            siblingsB.smallDialogsFlow().showQuickRepliesMenu(chat)
                        }
                    } else {
                        doSend()
                    }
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

    fun updateJumpToBottomButton(chat: ChatModel? = state.activeChat()) {
        val active = chat ?: return
        val rv = viewsA.rvMessages() ?: return
        val lm = rv.layoutManager as? LinearLayoutManager ?: return
        val totalCount = lm.itemCount
        val lastVisible = lm.findLastVisibleItemPosition()
        val lastLoadedId = viewsC.messageAdapter()?.getItemAt(totalCount - 1)?.id ?: 0L
        val hasUnloadedNewer =
            !isSavedMessagesScoped(active) &&
                active.lastMessageId > 0L &&
                lastLoadedId in 1L until active.lastMessageId
        val scrolledAboveBottom = totalCount > 0 && lastVisible >= 0 && lastVisible < totalCount - 2
        val btn = viewsC.btnJumpToBottom() ?: return
        val activeJump = scrolledAboveBottom || hasUnloadedNewer
        val coordinator = siblingsB.bannerCoordinator()
        if (coordinator != null) {
            val label = if (activeJump) UnreadDividerPolicy.jumpToBottomLabel(active.unreadCount) else ""
            coordinator.setJumpToBottomActive(activeJump, label)
            return
        }
        applyJumpToBottomFallback(btn, activeJump, active.unreadCount)
    }

    private fun applyJumpToBottomFallback(
        btn: Button,
        activeJump: Boolean,
        unreadCount: Int,
    ) {
        if (activeJump) {
            btn.text = UnreadDividerPolicy.jumpToBottomLabel(unreadCount)
            btn.visibility = View.VISIBLE
        } else {
            val hadFocus = btn.hasFocus()
            btn.visibility = View.GONE
            if (hadFocus) {
                siblingsB.conversationFocusFlow().restoreFocusAfterConversationControlHidden(preferTopMessage = false)
            }
        }
    }

    private fun handleJumpToBottomClick(chat: ChatModel) {
        val adapter = viewsC.messageAdapter()
        val count = adapter?.itemCount ?: 0
        val lastLoadedId = if (count > 0) adapter?.getItemAt(count - 1)?.id ?: 0L else 0L
        val hasUnloadedNewer =
            !isSavedMessagesScoped(chat) &&
                chat.lastMessageId > 0L &&
                lastLoadedId in 1L until chat.lastMessageId
        if (hasUnloadedNewer) {
            state.setFocusedMessageId(null)
            state.setPendingUnreadAnchorFetch(false)
            state.setInitialConversationScrollDone(false)
            state.telegramManager().loadMessages(chat.id, fromMessageId = 0L)
        } else if (count > 0) {
            viewsA.rvMessages()?.smoothScrollToPosition(count - 1)
            actions.focusMessageAt(count - 1)
            siblingsA.conversationPresenceReadFlow().markVisibleConversationReadToBottom()
            updateJumpToBottomButton(chat)
        }
    }

    @Suppress("LongParameterList")
    private fun anchorAndLoadInitialMessages(
        chat: ChatModel,
        targetMessageId: Long?,
        currentMsgs: List<MessageModel>,
        shouldAnchorUnread: Boolean,
        sessionLastReadId: Long,
        sessionUnreadCount: Int,
    ) {
        val isSavedScoped = isSavedMessagesScoped(chat)
        if (targetMessageId != null) {
            anchorToTargetMessage(chat, targetMessageId, isSavedScoped)
            return
        }
        if (shouldAnchorUnread && !isSavedScoped) {
            anchorToUnreadMessage(chat, currentMsgs, sessionLastReadId, sessionUnreadCount)
            return
        }
        if (currentMsgs.isNotEmpty()) {
            viewsA.rvMessages()?.scrollToPosition(currentMsgs.size - 1)
            state.setInitialConversationScrollDone(true)
            postViewportSync(chat)
        }
        if (!isSavedScoped) {
            state.telegramManager().loadMessages(chat.id)
        }
    }

    private fun updateConversationLoadStateUi(
        rootView: View,
        chat: ChatModel,
        visibleMessages: List<MessageModel>,
    ) {
        val progressView = rootView.findViewById<View>(R.id.progress_messages)
        val emptyView = rootView.findViewById<View>(R.id.layout_messages_empty)
        if (visibleMessages.isNotEmpty()) {
            progressView?.visibility = View.GONE
            emptyView?.visibility = View.GONE
            return
        }
        val topicId =
            if (chat.isAdministeredDirectMessagesGroup) {
                DirectMessagesPolicy.historyTopicId(
                    isAdministeredDirectMessagesGroup = true,
                    activeTopicId = chat.activeTopicId,
                )
            } else {
                ForumTopicNavPolicy.historyTopicId(
                    isForum = chat.isForum,
                    activeTopicId = chat.activeTopicId,
                )
            }
        val isLoading =
            !isSavedMessagesScoped(chat) &&
                state.telegramManager().messageLoadStateFor(chat.id, topicId) == LoadState.LOADING
        progressView?.visibility = if (isLoading) View.VISIBLE else View.GONE
        emptyView?.visibility = if (isLoading) View.GONE else View.VISIBLE
    }

    private fun anchorToTargetMessage(
        chat: ChatModel,
        targetMessageId: Long,
        isSavedScoped: Boolean,
    ) {
        val pos = viewsC.messageAdapter()?.getPositionForMessageId(targetMessageId) ?: -1
        if (pos != -1) {
            viewsA.rvMessages()?.scrollToPosition(pos)
            postFocusAndViewportSync(chat, pos)
            state.setPendingTargetMessageId(null)
            state.setInitialConversationScrollDone(true)
            if (!isSavedScoped) {
                state.telegramManager().loadMessages(chat.id)
            }
        } else {
            state.setPendingTargetMessageId(targetMessageId)
            state.setInitialConversationScrollDone(true)
            state.telegramManager().jumpToMessage(chat.id, targetMessageId) { found ->
                if (!found && state.activeChat()?.id == chat.id && state.currentScreen() == Screen.CONVERSATION) {
                    actions.showToast("Original message is unavailable")
                    state.telegramManager().loadMessages(chat.id)
                }
            }
        }
    }

    private fun anchorToUnreadMessage(
        chat: ChatModel,
        currentMsgs: List<MessageModel>,
        sessionLastReadId: Long,
        sessionUnreadCount: Int,
    ) {
        val boundaryLoaded = UnreadDividerPolicy.hasLoadedUnreadBoundary(currentMsgs, sessionLastReadId)
        val firstUnreadPos =
            if (boundaryLoaded) {
                UnreadDividerPolicy.firstUnreadIndex(currentMsgs, sessionLastReadId, sessionUnreadCount)
            } else {
                -1
            }
        if (firstUnreadPos != -1) {
            state.setFocusedMessageId(currentMsgs[firstUnreadPos].id)
            viewsA.rvMessages()?.scrollToPosition(firstUnreadPos)
            postFocusAndViewportSync(chat, firstUnreadPos)
            state.setInitialConversationScrollDone(true)
            state.telegramManager().loadMessages(chat.id)
        } else {
            state.setPendingUnreadAnchorFetch(true)
            state.telegramManager().loadUnreadWindow(chat.id, sessionLastReadId) { found ->
                if (!found && state.activeChat()?.id == chat.id && state.currentScreen() == Screen.CONVERSATION) {
                    state.setPendingUnreadAnchorFetch(false)
                    state.telegramManager().loadMessages(chat.id)
                }
            }
        }
    }

    private fun postFocusAndViewportSync(
        chat: ChatModel,
        position: Int,
    ) {
        viewsA.rvMessages()?.post {
            viewsA.rvMessages()?.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
            updateJumpToBottomButton(state.activeChat() ?: chat)
            siblingsA.conversationPresenceReadFlow().markVisibleConversationRead()
        }
    }

    private fun postViewportSync(chat: ChatModel) {
        viewsA.rvMessages()?.post {
            updateJumpToBottomButton(state.activeChat() ?: chat)
            siblingsA.conversationPresenceReadFlow().markVisibleConversationRead()
        }
    }

    private fun restoreSavedReplyDraft(
        chat: ChatModel,
        savedDraft: ChatDraft?,
    ) {
        val replyToId = savedDraft?.replyToMessageId ?: 0L
        if (replyToId == 0L) return
        val restoredQuote =
            savedDraft?.quoteText?.takeIf { it.isNotEmpty() }?.let {
                QuoteChunk(it, savedDraft.quotePosition)
            }
        val cached =
            state.telegramManager().messages.value[chat.id]
                .orEmpty()
                .find { it.id == replyToId }
        if (cached != null) {
            siblingsA.replyEditComposeFlow().startReplyToMessage(cached, restoredQuote, persistDraft = false)
            return
        }
        state.telegramManager().fetchMessage(chat.id, replyToId) { fetched ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (state.activeChat()?.id != chat.id) return@runOnUiThread
                if (composeState.activeEditMessage() != null) return@runOnUiThread
                if (composeState.activeReplyMessage() != null) return@runOnUiThread
                if (fetched != null) {
                    siblingsA.replyEditComposeFlow().startReplyToMessage(fetched, restoredQuote, persistDraft = false)
                } else {
                    val currentText = viewsC.etComposeInput()?.text?.toString()?.trim().orEmpty()
                    state.telegramManager().saveChatDraft(chat.id, currentText)
                }
            }
        }
    }

    private fun isSavedMessagesScoped(chat: ChatModel): Boolean =
        (chat.isSavedMessages || state.telegramManager().isSavedMessagesChat(chat.id)) &&
            state.telegramManager().activeSavedMessagesFilter.value.isActive

    private fun updateSavedFilterBanner(
        binding: ConversationBinding,
        chat: ChatModel,
    ) {
        val isSaved = chat.isSavedMessages || state.telegramManager().isSavedMessagesChat(chat.id)
        val bannerText =
            if (isSaved) {
                SavedMessagesPolicy.filterBannerText(state.telegramManager().activeSavedMessagesFilter.value)
            } else {
                null
            }
        val coordinator = siblingsB.bannerCoordinator()
        if (bannerText != null) {
            binding.tvSavedFilterBannerText?.text = bannerText
            if (coordinator != null) {
                coordinator.setTopBannerActive(TopBannerSlot.SAVED_FILTER, true)
            } else {
                binding.layoutSavedFilterBanner?.visibility = View.VISIBLE
            }
        } else {
            if (coordinator != null) {
                coordinator.setTopBannerActive(TopBannerSlot.SAVED_FILTER, false)
            } else {
                binding.layoutSavedFilterBanner?.visibility = View.GONE
            }
        }
    }
}
