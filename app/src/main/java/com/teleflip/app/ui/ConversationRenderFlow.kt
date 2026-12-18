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
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.QuoteChunk
import com.teleflip.app.model.SavedMessagesPolicy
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
    val onComposeCharCommitted: (ChatModel) -> Unit = {},
    val onComposeTextChanged: (Int, Int, Int, CharSequence?) -> Unit = { _, _, _, _ -> },
    val onComposeAfterTextChanged: (ChatModel) -> Unit = {},
    val updatePaidMessageBanner: (Long) -> Unit = {},
    val updateChatActionBanner: (ChatModel) -> Unit = {},
    val translationResolver: (MessageModel) -> Pair<String, String>? = { null },
    val updateTranslationBanner: (ChatModel) -> Unit = {},
    val onConversationScrolledForTranslation: (ChatModel) -> Unit = {},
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
                val pos = binding.messageAdapter?.getPositionForMessageId(targetId) ?: -1
                if (pos >= 0) {
                    actions.focusMessageAt(pos)
                } else {
                    actions.showToast("Quoted message not found")
                }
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
        binding.btnJumpToBottom?.setOnClickListener {
            val count = binding.messageAdapter?.itemCount ?: 0
            if (count > 0) {
                binding.rvMessages?.smoothScrollToPosition(count - 1)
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
        adapter.translationResolver = actions.translationResolver
        viewsC.setMessageAdapter(adapter)
        viewsA.rvMessages()?.adapter = adapter

        val currentMsgs =
            siblingsA.conversationPresenceReadFlow().visibleTopicMessages(chat, state.telegramManager().messages.value[chat.id] ?: emptyList())
        viewsC.messageAdapter()?.submitList(currentMsgs)
        actions.updateChatActionBanner(chat)
        actions.updateTranslationBanner(chat)
        siblingsA.pinnedBannerFlow().updatePinnedMessageBanner(chat, currentMsgs)
        siblingsB.unreadJumpBarFlow().bindClickListeners(chat)
        siblingsB.unreadJumpBarFlow().updateUnreadJumpBar(chat)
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
        val isSavedScoped = isSavedMessagesScoped(chat)
        if (needsTargetHistoryFetch && targetMessageId != null) {
            state.telegramManager().jumpToMessage(chat.id, targetMessageId) { found ->
                if (!found && state.activeChat()?.id == chat.id && state.currentScreen() == Screen.CONVERSATION) {
                    state.telegramManager().loadMessages(chat.id)
                }
            }
        } else if (!isSavedScoped) {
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
                                if (isSavedMessagesScoped(chat)) {
                                    state.telegramManager().loadOlderSavedMessagesScoped(msgs.first().id)
                                } else {
                                    state.telegramManager().loadMessages(chat.id, fromMessageId = msgs.first().id)
                                }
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
                onSymbolRequested = { siblingsB.smallDialogsFlow().showSymbolsDialog { symbol -> binding.composeInputEngine?.insertSymbol(symbol) } },
                onCharCommitted = { actions.onComposeCharCommitted(chat) },
            )
        binding.composeInputEngine = engine

        val savedDraftState = state.telegramManager().getChatDraftState(chat.id)
        val savedDraft = savedDraftState?.text ?: state.telegramManager().getChatDraft(chat.id)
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
                    siblingsB.inlineBotDrawerController().onComposeTextChanged(s?.toString().orEmpty())
                    composeState.draftSyncJob()?.cancel()
                    if (composeState.activeEditMessage() == null) {
                        composeState.setDraftSyncJob(
                            activity.lifecycleScope.launch {
                                delay(500L)
                                if (composeState.activeEditMessage() != null) return@launch
                                val text = s?.toString()?.trim().orEmpty()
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
            if (hasFocus && composeState.audioCaptureMode() == AudioCaptureMode.NONE) {
                siblingsB.conversationKeypadSoftkeyFlow().updateComposeSoftkeys(chat)
            } else if (!hasFocus) {
                viewsC.composeInputEngine()?.commitCurrentChar()
            }
        }

        siblingsB.conversationFocusFlow().bindConversationControlFocusListeners(chat)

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
        if (bannerText != null) {
            binding.tvSavedFilterBannerText?.text = bannerText
            binding.layoutSavedFilterBanner?.visibility = View.VISIBLE
        } else {
            binding.layoutSavedFilterBanner?.visibility = View.GONE
        }
    }
}
