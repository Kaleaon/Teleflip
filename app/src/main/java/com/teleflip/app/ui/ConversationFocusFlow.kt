package com.teleflip.app.ui

import android.view.View
import android.widget.Button
import android.widget.EditText
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel

/**
 * Conversation focus-zone helpers for the keypad UI: which views
 * count as center-clickable / conversation controls, the focus
 * listeners that set softkeys when a banner or compose control
 * takes focus, and D-pad focus movement between the message list
 * and the zones below it / above the compose box. Extracted
 * verbatim from `MainActivity` (CODE-01 slice 51); the delegating
 * stubs there keep every call site unchanged, and live views,
 * state and actions arrive as providers so constructing this
 * holder forces nothing early.
 */
class ConversationTopBannerViews(
    val layoutTranslationBanner: () -> View? = { null },
    val layoutSavedFilterBanner: () -> View? = { null },
    val btnInChatSearchPrev: () -> Button? = { null },
    val btnInChatSearchNext: () -> Button? = { null },
    val btnInChatSearchList: () -> Button? = { null },
    val btnInChatSearchClose: () -> Button? = { null },
)

@Suppress("LongParameterList")
class ConversationFocusViews(
    val layoutPinnedBanner: () -> View?,
    val btnJumpToBottom: () -> Button?,
    val layoutReplyEditBar: () -> View?,
    val btnCancelReplyEdit: () -> Button?,
    val btnSendMessage: () -> Button?,
    val etComposeInput: () -> EditText?,
    val rvMessages: () -> RecyclerView?,
    val messageAdapter: () -> MessageAdapter?,
    val btnJumpBack: () -> Button? = { null },
    val btnJumpUnreadMention: () -> Button? = { null },
    val btnJumpUnreadReaction: () -> Button? = { null },
    val topBanners: ConversationTopBannerViews = ConversationTopBannerViews(),
)

class ConversationFocusState(
    val audioCaptureMode: () -> AudioCaptureMode,
    val isTabView: (View) -> Boolean,
    val isViewInsideDrawer: (View?) -> Boolean,
    val drawerFocusFromAbove: () -> Boolean,
    val drawerFocusFromCompose: () -> Boolean,
    val currentFocus: () -> View?,
    val clearFocusedMessageId: () -> Unit,
)

@Suppress("LongParameterList")
class ConversationFocusActions(
    val softkeyManager: () -> SoftkeyManager,
    val conversationRightSoftkeyLabel: () -> String,
    val handleConversationRightSoftkey: () -> Unit,
    val showAttachMenu: (ChatModel) -> Unit,
    val focusMessageAt: (Int, Int) -> Unit,
    val focusActiveCallOverlayIfVisible: () -> Boolean,
    val focusActionBannerIfVisible: () -> Boolean = { false },
    val isChatTranslationActive: (Long) -> Boolean = { false },
    val showTranslationOptionsMenu: (ChatModel) -> Unit = {},
    val clearAllUnreadMentions: (ChatModel) -> Unit = {},
    val clearAllUnreadReactions: (ChatModel) -> Unit = {},
    val clearSavedMessagesFilter: (ChatModel) -> Unit = {},
    val focusDisplayedTopBanner: () -> Boolean = { false },
    val expandTopBannerAndFocus: () -> Boolean = { false },
    val showPinnedMessagesDialog: (ChatModel) -> Unit = {},
)

class ConversationFocusFlow(
    private val views: ConversationFocusViews,
    private val state: ConversationFocusState,
    private val actions: ConversationFocusActions,
) {
    fun isCenterClickableView(view: View): Boolean =
        when {
            view is Button -> true
            isConversationBannerView(view) -> true
            isMessageInlineControlView(view) -> true
            isCallsTabView(view) -> true
            state.isViewInsideDrawer(view) -> true
            else -> state.isTabView(view)
        }

    private fun isCallsTabView(view: View): Boolean = view.id == R.id.tab_calls_all || view.id == R.id.tab_calls_missed

    private fun isConversationBannerView(view: View): Boolean =
        view.id == R.id.layout_voice_chat_banner ||
            view.id == R.id.layout_chat_action_banner ||
            view.id == R.id.layout_translation_banner ||
            view.id == R.id.layout_saved_filter_banner ||
            view.id == R.id.layout_pinned_banner ||
            view.id == R.id.layout_reply_edit_bar

    private fun isMessageInlineControlView(view: View): Boolean =
        when (view.id) {
            R.id.tv_forwarded_header,
            R.id.tv_reply_quote,
            R.id.btn_transcribe,
            R.id.tv_reactions,
            -> true
            else -> false
        }

    fun isConversationControlFocused(view: View? = state.currentFocus()): Boolean =
        when (view?.id) {
            R.id.btn_in_chat_search_prev,
            R.id.btn_in_chat_search_next,
            R.id.btn_in_chat_search_list,
            R.id.btn_in_chat_search_close,
            R.id.layout_voice_chat_banner,
            R.id.layout_chat_action_banner,
            R.id.btn_action_banner_primary,
            R.id.btn_action_banner_secondary,
            R.id.btn_action_banner_dismiss,
            R.id.layout_translation_banner,
            R.id.layout_saved_filter_banner,
            R.id.layout_pinned_banner,
            R.id.btn_jump_back,
            R.id.btn_jump_to_bottom,
            R.id.btn_jump_unread_mention,
            R.id.btn_jump_unread_reaction,
            R.id.layout_reply_edit_bar,
            R.id.btn_cancel_reply_edit,
            R.id.btn_send,
            -> true
            else -> state.isViewInsideDrawer(view)
        }

    fun updateTranslationBannerSoftkeys(chat: ChatModel) {
        if (state.audioCaptureMode() != AudioCaptureMode.NONE) return
        val centerLabel = if (actions.isChatTranslationActive(chat.id)) "Original" else "Translate"
        actions.softkeyManager().update(
            left = "Options",
            center = centerLabel,
            right = actions.conversationRightSoftkeyLabel(),
            onLeft = { actions.showTranslationOptionsMenu(chat) },
            onCenter = {
                views.topBanners.layoutTranslationBanner()?.performClick()
                Unit
            },
            onRight = { actions.handleConversationRightSoftkey() },
        )
    }

    private fun bindControlFocusSoftkeys(
        view: View?,
        centerLabel: String,
        leftLabel: String = "",
        onLeft: (() -> Unit)? = null,
    ) {
        view?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && state.audioCaptureMode() == AudioCaptureMode.NONE) {
                state.clearFocusedMessageId()
                actions.softkeyManager().update(
                    left = leftLabel,
                    center = centerLabel,
                    right = actions.conversationRightSoftkeyLabel(),
                    onLeft = onLeft,
                    onCenter = {
                        view.performClick()
                        Unit
                    },
                    onRight = { actions.handleConversationRightSoftkey() },
                )
            }
        }
    }

    fun bindConversationControlFocusListeners(chat: ChatModel) {
        views.topBanners.layoutTranslationBanner()?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && state.audioCaptureMode() == AudioCaptureMode.NONE) {
                state.clearFocusedMessageId()
                updateTranslationBannerSoftkeys(chat)
            }
        }
        bindControlFocusSoftkeys(
            view = views.topBanners.layoutSavedFilterBanner(),
            centerLabel = "Filter",
            leftLabel = "Clear",
            onLeft = { actions.clearSavedMessagesFilter(chat) },
        )
        bindControlFocusSoftkeys(views.topBanners.btnInChatSearchPrev(), centerLabel = "Prev")
        bindControlFocusSoftkeys(views.topBanners.btnInChatSearchNext(), centerLabel = "Next")
        bindControlFocusSoftkeys(views.topBanners.btnInChatSearchList(), centerLabel = "List")
        bindControlFocusSoftkeys(views.topBanners.btnInChatSearchClose(), centerLabel = "Close")
        bindControlFocusSoftkeys(
            view = views.layoutPinnedBanner(),
            centerLabel = "Jump",
            leftLabel = "List",
            onLeft = { actions.showPinnedMessagesDialog(chat) },
        )
        bindControlFocusSoftkeys(views.btnJumpBack(), centerLabel = "Return")
        bindControlFocusSoftkeys(views.btnJumpToBottom(), centerLabel = "Bottom")
        bindControlFocusSoftkeys(views.layoutReplyEditBar(), centerLabel = "Jump")
        bindControlFocusSoftkeys(views.btnCancelReplyEdit(), centerLabel = "Cancel")
        bindControlFocusSoftkeys(
            view = views.btnSendMessage(),
            centerLabel = "Send",
            leftLabel = "Attach",
            onLeft = { actions.showAttachMenu(chat) },
        )
        bindControlFocusSoftkeys(
            view = views.btnJumpUnreadMention(),
            centerLabel = "Jump",
            leftLabel = "Clear all",
            onLeft = { actions.clearAllUnreadMentions(chat) },
        )
        bindControlFocusSoftkeys(
            view = views.btnJumpUnreadReaction(),
            centerLabel = "Jump",
            leftLabel = "Clear all",
            onLeft = { actions.clearAllUnreadReactions(chat) },
        )
    }

    fun restoreFocusAfterConversationControlHidden(preferTopMessage: Boolean) {
        if (preferTopMessage && (actions.focusDisplayedTopBanner() || isViewVisible(views.layoutPinnedBanner()))) {
            if (!actions.focusDisplayedTopBanner()) {
                state.clearFocusedMessageId()
                views.layoutPinnedBanner()?.requestFocus()
            }
            return
        }
        val count = views.messageAdapter()?.itemCount ?: 0
        if (count > 0) {
            if (preferTopMessage) {
                actions.focusMessageAt(0, 1)
            } else {
                focusLastVisibleOrBottomMessage(count)
            }
        } else {
            views.etComposeInput()?.requestFocus()
        }
    }

    fun isViewVisible(view: View?): Boolean = view != null && view.visibility == View.VISIBLE

    private fun focusLastVisibleOrBottomMessage(count: Int): Boolean {
        if (count <= 0) return false
        val lm = views.rvMessages()?.layoutManager as? LinearLayoutManager
        val lastVisible = lm?.findLastVisibleItemPosition() ?: -1
        val targetPos = if (lastVisible in 0 until count) lastVisible else count - 1
        actions.focusMessageAt(targetPos, -1)
        return true
    }

    fun focusFirstVisibleUnreadJumpPill(): Boolean {
        val target =
            when {
                isViewVisible(views.btnJumpUnreadMention()) -> views.btnJumpUnreadMention()
                isViewVisible(views.btnJumpUnreadReaction()) -> views.btnJumpUnreadReaction()
                else -> null
            }
        target?.requestFocus()
        return target != null
    }

    fun focusFirstVisibleJumpStripPill(): Boolean {
        val target =
            when {
                isViewVisible(views.btnJumpBack()) -> views.btnJumpBack()
                isViewVisible(views.btnJumpUnreadMention()) -> views.btnJumpUnreadMention()
                isViewVisible(views.btnJumpUnreadReaction()) -> views.btnJumpUnreadReaction()
                isViewVisible(views.btnJumpToBottom()) -> views.btnJumpToBottom()
                else -> null
            }
        target?.requestFocus()
        return target != null
    }

    fun focusConversationZoneBelowMessages(): Boolean {
        state.clearFocusedMessageId()
        return when {
            focusFirstVisibleJumpStripPill() -> true
            isViewVisible(views.layoutReplyEditBar()) -> {
                views.layoutReplyEditBar()?.requestFocus()
                true
            }
            state.drawerFocusFromAbove() -> true
            else -> {
                views.etComposeInput()?.requestFocus()
                true
            }
        }
    }

    fun focusConversationZoneAboveCompose(
        count: Int,
        includeReplyEditBar: Boolean,
        includeJumpToBottom: Boolean,
        includeInlineDrawer: Boolean = false,
        includeUnreadJumpBar: Boolean = includeJumpToBottom,
    ): Boolean {
        val includeJumpStrip = includeJumpToBottom || includeUnreadJumpBar
        return when {
            includeInlineDrawer && state.drawerFocusFromCompose() -> {
                state.clearFocusedMessageId()
                true
            }
            includeReplyEditBar && isViewVisible(views.layoutReplyEditBar()) -> {
                state.clearFocusedMessageId()
                views.layoutReplyEditBar()?.requestFocus()
                true
            }
            includeJumpStrip && focusFirstVisibleJumpStripPill() -> {
                state.clearFocusedMessageId()
                true
            }
            count > 0 -> focusLastVisibleOrBottomMessage(count)
            else -> focusTopConversationBannerOrCallOverlay()
        }
    }

    private fun focusTopConversationBannerOrCallOverlay(): Boolean {
        if (actions.expandTopBannerAndFocus()) {
            state.clearFocusedMessageId()
            return true
        }
        val target =
            when {
                isViewVisible(views.layoutPinnedBanner()) -> views.layoutPinnedBanner()
                isViewVisible(views.topBanners.layoutSavedFilterBanner()) -> views.topBanners.layoutSavedFilterBanner()
                isViewVisible(views.topBanners.layoutTranslationBanner()) -> views.topBanners.layoutTranslationBanner()
                else -> null
            }
        return when {
            target != null -> {
                state.clearFocusedMessageId()
                target.requestFocus()
                true
            }
            actions.focusActionBannerIfVisible() || actions.focusActiveCallOverlayIfVisible() -> {
                state.clearFocusedMessageId()
                true
            }
            else -> false
        }
    }
}
