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
class ConversationFocusViews(
    val layoutPinnedBanner: () -> View?,
    val btnJumpToBottom: () -> Button?,
    val layoutReplyEditBar: () -> View?,
    val btnCancelReplyEdit: () -> Button?,
    val btnSendMessage: () -> Button?,
    val etComposeInput: () -> EditText?,
    val rvMessages: () -> RecyclerView?,
    val messageAdapter: () -> MessageAdapter?,
    val layoutTranslationBanner: () -> View? = { null },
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

class ConversationFocusActions(
    val softkeyManager: () -> SoftkeyManager,
    val conversationRightSoftkeyLabel: () -> String,
    val handleConversationRightSoftkey: () -> Unit,
    val showAttachMenu: (ChatModel) -> Unit,
    val focusMessageAt: (Int, Int) -> Unit,
    val focusActiveCallOverlayIfVisible: () -> Boolean,
    val isChatTranslationActive: (Long) -> Boolean = { false },
    val showTranslationOptionsMenu: (ChatModel) -> Unit = {},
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
        view.id == R.id.layout_translation_banner ||
            view.id == R.id.layout_pinned_banner ||
            view.id == R.id.layout_reply_edit_bar

    private fun isMessageInlineControlView(view: View): Boolean =
        when (view.id) {
            R.id.tv_reply_quote,
            R.id.btn_transcribe,
            R.id.tv_reactions,
            -> true
            else -> false
        }

    fun isConversationControlFocused(view: View? = state.currentFocus()): Boolean =
        when (view?.id) {
            R.id.layout_translation_banner,
            R.id.layout_pinned_banner,
            R.id.btn_jump_to_bottom,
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
                views.layoutTranslationBanner()?.performClick()
                Unit
            },
            onRight = { actions.handleConversationRightSoftkey() },
        )
    }

    fun bindConversationControlFocusListeners(chat: ChatModel) {
        views.layoutTranslationBanner()?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && state.audioCaptureMode() == AudioCaptureMode.NONE) {
                state.clearFocusedMessageId()
                updateTranslationBannerSoftkeys(chat)
            }
        }
        views.layoutPinnedBanner()?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && state.audioCaptureMode() == AudioCaptureMode.NONE) {
                state.clearFocusedMessageId()
                actions.softkeyManager().update(
                    left = "",
                    center = "Jump",
                    right = actions.conversationRightSoftkeyLabel(),
                    onCenter = {
                        views.layoutPinnedBanner()?.performClick()
                        Unit
                    },
                    onRight = { actions.handleConversationRightSoftkey() },
                )
            }
        }
        views.btnJumpToBottom()?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && state.audioCaptureMode() == AudioCaptureMode.NONE) {
                state.clearFocusedMessageId()
                actions.softkeyManager().update(
                    left = "",
                    center = "Bottom",
                    right = actions.conversationRightSoftkeyLabel(),
                    onCenter = {
                        views.btnJumpToBottom()?.performClick()
                        Unit
                    },
                    onRight = { actions.handleConversationRightSoftkey() },
                )
            }
        }
        views.layoutReplyEditBar()?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && state.audioCaptureMode() == AudioCaptureMode.NONE) {
                state.clearFocusedMessageId()
                actions.softkeyManager().update(
                    left = "",
                    center = "Jump",
                    right = actions.conversationRightSoftkeyLabel(),
                    onCenter = {
                        views.layoutReplyEditBar()?.performClick()
                        Unit
                    },
                    onRight = { actions.handleConversationRightSoftkey() },
                )
            }
        }
        views.btnCancelReplyEdit()?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && state.audioCaptureMode() == AudioCaptureMode.NONE) {
                state.clearFocusedMessageId()
                actions.softkeyManager().update(
                    left = "",
                    center = "Cancel",
                    right = actions.conversationRightSoftkeyLabel(),
                    onCenter = {
                        views.btnCancelReplyEdit()?.performClick()
                        Unit
                    },
                    onRight = { actions.handleConversationRightSoftkey() },
                )
            }
        }
        views.btnSendMessage()?.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus && state.audioCaptureMode() == AudioCaptureMode.NONE) {
                state.clearFocusedMessageId()
                actions.softkeyManager().update(
                    left = "Attach",
                    center = "Send",
                    right = actions.conversationRightSoftkeyLabel(),
                    onLeft = { actions.showAttachMenu(chat) },
                    onCenter = {
                        views.btnSendMessage()?.performClick()
                        Unit
                    },
                    onRight = { actions.handleConversationRightSoftkey() },
                )
            }
        }
    }

    fun restoreFocusAfterConversationControlHidden(preferTopMessage: Boolean) {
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

    fun focusConversationZoneBelowMessages(): Boolean {
        state.clearFocusedMessageId()
        return when {
            isViewVisible(views.btnJumpToBottom()) -> {
                views.btnJumpToBottom()?.requestFocus()
                true
            }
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
    ): Boolean {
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
            includeJumpToBottom && isViewVisible(views.btnJumpToBottom()) -> {
                state.clearFocusedMessageId()
                views.btnJumpToBottom()?.requestFocus()
                true
            }
            count > 0 -> {
                focusLastVisibleOrBottomMessage(count)
            }
            isViewVisible(views.layoutPinnedBanner()) -> {
                state.clearFocusedMessageId()
                views.layoutPinnedBanner()?.requestFocus()
                true
            }
            isViewVisible(views.layoutTranslationBanner()) -> {
                state.clearFocusedMessageId()
                views.layoutTranslationBanner()?.requestFocus()
                true
            }
            actions.focusActiveCallOverlayIfVisible() -> {
                state.clearFocusedMessageId()
                true
            }
            else -> false
        }
    }
}
