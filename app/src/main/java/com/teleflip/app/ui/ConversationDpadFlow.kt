package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R

/**
 * Conversation D-pad routing for the keypad UI: which zone owns the
 * focused view (compose, send, reply bar, pinned banner, jump-to-
 * bottom, inline-bot drawer, or a message row) and where Up/Down/
 * Left/Right move from there, including tall-message scrolling and
 * inline-control stepping inside a row. Extracted verbatim from
 * `MainActivity` (CODE-01 slice 49); the delegating stub there keeps
 * the `dispatchKeyEvent` call site unchanged, and live views and
 * focus actions arrive as providers so constructing this holder
 * forces nothing early.
 */
@Suppress("LongParameterList")
class ConversationDpadViews(
    val rvMessages: () -> RecyclerView?,
    val etComposeInput: () -> EditText?,
    val btnSendMessage: () -> Button?,
    val btnCancelReplyEdit: () -> Button?,
    val layoutReplyEditBar: () -> View?,
    val layoutPinnedBanner: () -> View?,
    val btnJumpBack: () -> Button? = { null },
    val actionBannerButtons: () -> List<Button> = { emptyList() },
    val layoutTranslationBanner: () -> View? = { null },
    val btnJumpUnreadMention: () -> Button? = { null },
    val btnJumpUnreadReaction: () -> Button? = { null },
    val layoutSavedFilterBanner: () -> View? = { null },
    val btnJumpToBottom: () -> Button? = { null },
)

@Suppress("LongParameterList")
class ConversationDpadActions(
    val messageCount: () -> Int,
    val composeHasPendingInput: () -> Boolean,
    val focusActiveCallOverlayIfVisible: () -> Boolean,
    val focusMessageAt: (Int, Int) -> Unit,
    val focusConversationZoneBelowMessages: () -> Boolean,
    val focusConversationZoneAboveCompose: (Int, Boolean, Boolean, Boolean) -> Boolean,
    val requestOlderMessagesFromTop: () -> Unit,
    val clearFocusedMessageId: () -> Unit,
    val focusActionBannerIfVisible: () -> Boolean = { false },
    val focusConversationZoneAboveUnreadJumpBar: (Int) -> Boolean = { count ->
        focusConversationZoneAboveCompose(count, false, true, false)
    },
)

class ConversationDpadFlow(
    private val activity: AppCompatActivity,
    private val inlineBotDrawerController: () -> InlineBotDrawerController,
    private val views: ConversationDpadViews,
    private val actions: ConversationDpadActions,
) {
    private fun isViewVisible(view: View?): Boolean = view != null && view.visibility == View.VISIBLE

    fun handleConversationDpadKey(keyCode: Int): Boolean {
        val count = actions.messageCount()
        val focused = activity.currentFocus ?: activity.window?.decorView?.findFocus()
        return handleConversationControlDpad(keyCode, focused, count)
            ?: when {
                inlineBotDrawerController().handleDpadKey(keyCode, focused) -> true
                else -> {
                    val vh = focused?.let { views.rvMessages()?.findContainingViewHolder(it) }
                    if (vh != null) handleConversationMessageListDpad(keyCode, vh, count) else false
                }
            }
    }

    private fun handleConversationControlDpad(
        keyCode: Int,
        focused: View?,
        count: Int,
    ): Boolean? =
        when (val focusedId = focused?.id) {
            R.id.et_message_input -> handleConversationComposeDpad(keyCode, count)
            R.id.btn_send -> handleConversationSendButtonDpad(keyCode, count)
            R.id.btn_cancel_reply_edit -> handleConversationCancelReplyDpad(keyCode, count)
            R.id.layout_reply_edit_bar -> handleConversationReplyBarDpad(keyCode, count)
            R.id.btn_jump_back -> handleConversationJumpBackDpad(keyCode, count)
            R.id.btn_jump_to_bottom -> handleConversationJumpToBottomDpad(keyCode, count)
            R.id.btn_jump_unread_mention,
            R.id.btn_jump_unread_reaction,
            -> handleConversationUnreadJumpDpad(keyCode, focusedId, count)
            R.id.layout_translation_banner -> handleConversationTranslationBannerDpad(keyCode, count)
            R.id.layout_pinned_banner -> handleConversationPinnedBannerDpad(keyCode, count)
            R.id.layout_chat_action_banner,
            R.id.btn_action_banner_primary,
            R.id.btn_action_banner_secondary,
            R.id.btn_action_banner_dismiss,
            -> handleConversationActionBannerDpad(keyCode, focused, count)
            R.id.layout_saved_filter_banner -> handleConversationSavedFilterBannerDpad(keyCode, count)
            else -> null
        }

    private fun handleConversationActionBannerDpad(
        keyCode: Int,
        focused: View?,
        count: Int,
    ): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val buttons = views.actionBannerButtons()
                if (buttons.isEmpty()) return true
                val idx = buttons.indexOfFirst { it === focused }
                val delta = if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1
                val target =
                    if (idx == -1) {
                        buttons.first()
                    } else {
                        buttons[(idx + delta).coerceIn(0, buttons.lastIndex)]
                    }
                if (!target.requestFocus()) {
                    target.requestFocusFromTouch()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                actions.focusActiveCallOverlayIfVisible()
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                when {
                    isViewVisible(views.layoutTranslationBanner()) -> {
                        actions.clearFocusedMessageId()
                        views.layoutTranslationBanner()?.requestFocus()
                        true
                    }
                    isViewVisible(views.layoutSavedFilterBanner()) -> {
                        actions.clearFocusedMessageId()
                        views.layoutSavedFilterBanner()?.requestFocus()
                        true
                    }
                    isViewVisible(views.layoutPinnedBanner()) -> {
                        actions.clearFocusedMessageId()
                        views.layoutPinnedBanner()?.requestFocus()
                        true
                    }
                    count > 0 -> {
                        actions.focusMessageAt(0, 1)
                        true
                    }
                    else -> actions.focusConversationZoneBelowMessages()
                }
            }
            else -> false
        }
    }

    private fun handleConversationTranslationBannerDpad(
        keyCode: Int,
        count: Int,
    ): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (!actions.focusActionBannerIfVisible()) {
                    actions.focusActiveCallOverlayIfVisible()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                when {
                    isViewVisible(views.layoutSavedFilterBanner()) -> {
                        actions.clearFocusedMessageId()
                        views.layoutSavedFilterBanner()?.requestFocus()
                        true
                    }
                    isViewVisible(views.layoutPinnedBanner()) -> {
                        actions.clearFocusedMessageId()
                        views.layoutPinnedBanner()?.requestFocus()
                        true
                    }
                    count > 0 -> {
                        actions.focusMessageAt(0, 1)
                        true
                    }
                    else -> actions.focusConversationZoneBelowMessages()
                }
            }
            else -> false
        }
    }

    private fun handleConversationSavedFilterBannerDpad(
        keyCode: Int,
        count: Int,
    ): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                when {
                    isViewVisible(views.layoutTranslationBanner()) -> {
                        views.layoutTranslationBanner()?.requestFocus()
                    }
                    !actions.focusActionBannerIfVisible() -> {
                        actions.focusActiveCallOverlayIfVisible()
                    }
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                when {
                    isViewVisible(views.layoutPinnedBanner()) -> {
                        views.layoutPinnedBanner()?.requestFocus()
                        true
                    }
                    count > 0 -> {
                        actions.focusMessageAt(0, 1)
                        true
                    }
                    else -> actions.focusConversationZoneBelowMessages()
                }
            }
            else -> false
        }
    }

    private fun handleConversationPinnedBannerDpad(
        keyCode: Int,
        count: Int,
    ): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                when {
                    isViewVisible(views.layoutSavedFilterBanner()) -> {
                        views.layoutSavedFilterBanner()?.requestFocus()
                    }
                    isViewVisible(views.layoutTranslationBanner()) -> {
                        views.layoutTranslationBanner()?.requestFocus()
                    }
                    !actions.focusActionBannerIfVisible() -> {
                        actions.focusActiveCallOverlayIfVisible()
                    }
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (count > 0) {
                    actions.focusMessageAt(0, 1)
                    true
                } else {
                    actions.focusConversationZoneBelowMessages()
                }
            }
            else -> false
        }
    }

    private fun focusFirstVisibleUnreadJumpPill(): Boolean {
        val target =
            when {
                isViewVisible(views.btnJumpUnreadMention()) -> views.btnJumpUnreadMention()
                isViewVisible(views.btnJumpUnreadReaction()) -> views.btnJumpUnreadReaction()
                else -> null
            }
        target?.requestFocus()
        return target != null
    }

    private fun handleConversationJumpBackDpad(
        keyCode: Int,
        count: Int,
    ): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_LEFT,
            -> {
                actions.focusConversationZoneAboveCompose(count, false, false, false)
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                when {
                    isViewVisible(views.btnJumpToBottom()) -> views.btnJumpToBottom()?.requestFocus()
                    focusFirstVisibleUnreadJumpPill() -> Unit
                    isViewVisible(views.layoutReplyEditBar()) -> views.layoutReplyEditBar()?.requestFocus()
                    inlineBotDrawerController().focusFromAbove() -> Unit
                    else -> views.etComposeInput()?.requestFocus()
                }
                true
            }
            else -> false
        }
    }

    private fun handleConversationJumpToBottomDpad(
        keyCode: Int,
        count: Int,
    ): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (isViewVisible(views.btnJumpBack())) {
                    actions.clearFocusedMessageId()
                    views.btnJumpBack()?.requestFocus()
                } else {
                    actions.focusConversationZoneAboveCompose(count, false, false, false)
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                actions.focusConversationZoneAboveCompose(count, false, false, false)
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                when {
                    focusFirstVisibleUnreadJumpPill() -> Unit
                    isViewVisible(views.layoutReplyEditBar()) -> views.layoutReplyEditBar()?.requestFocus()
                    inlineBotDrawerController().focusFromAbove() -> Unit
                    else -> views.etComposeInput()?.requestFocus()
                }
                true
            }
            else -> false
        }
    }

    private fun handleConversationUnreadJumpDpad(
        keyCode: Int,
        focusedId: Int,
        count: Int,
    ): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                actions.focusConversationZoneAboveUnreadJumpBar(count)
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                when {
                    isViewVisible(views.layoutReplyEditBar()) -> views.layoutReplyEditBar()?.requestFocus()
                    inlineBotDrawerController().focusFromAbove() -> Unit
                    else -> views.etComposeInput()?.requestFocus()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (focusedId == R.id.btn_jump_unread_mention && isViewVisible(views.btnJumpUnreadReaction())) {
                    views.btnJumpUnreadReaction()?.requestFocus()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (focusedId == R.id.btn_jump_unread_reaction && isViewVisible(views.btnJumpUnreadMention())) {
                    views.btnJumpUnreadMention()?.requestFocus()
                }
                true
            }
            else -> false
        }
    }

    private fun handleConversationReplyBarDpad(
        keyCode: Int,
        count: Int,
    ): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                actions.focusConversationZoneAboveCompose(count, false, true, false)
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (!inlineBotDrawerController().focusFromAbove()) {
                    views.etComposeInput()?.requestFocus()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (isViewVisible(views.btnCancelReplyEdit())) {
                    views.btnCancelReplyEdit()?.requestFocus()
                }
                true
            }
            else -> false
        }
    }

    private fun handleConversationCancelReplyDpad(
        keyCode: Int,
        count: Int,
    ): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                views.layoutReplyEditBar()?.requestFocus()
                true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                actions.focusConversationZoneAboveCompose(count, false, true, false)
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (!inlineBotDrawerController().focusFromAbove()) {
                    views.etComposeInput()?.requestFocus()
                }
                true
            }
            else -> false
        }
    }

    private fun isComposeCursorOnTopLine(editText: EditText): Boolean {
        val cursor = editText.selectionStart.coerceAtLeast(0)
        return (editText.layout?.getLineForOffset(cursor) ?: 0) == 0
    }

    private fun isComposeCursorOnLastLine(editText: EditText): Boolean {
        val cursor = editText.selectionStart.coerceAtLeast(0)
        val layout = editText.layout
        val line = layout?.getLineForOffset(cursor) ?: 0
        val lastLine = ((layout?.lineCount ?: 1) - 1).coerceAtLeast(0)
        return line >= lastLine
    }

    private fun canStepRightFromComposeToSend(editText: EditText): Boolean {
        val textLen = editText.text?.length ?: 0
        val atEnd = editText.selectionStart == editText.selectionEnd && (textLen == 0 || editText.selectionEnd >= textLen)
        return !actions.composeHasPendingInput() && atEnd && isViewVisible(views.btnSendMessage())
    }

    private fun handleConversationComposeDpad(
        keyCode: Int,
        count: Int,
    ): Boolean {
        val editText = views.etComposeInput() ?: return false
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (isComposeCursorOnTopLine(editText)) {
                    actions.focusConversationZoneAboveCompose(count, true, true, true)
                } else {
                    false
                }
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> isComposeCursorOnLastLine(editText)
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (canStepRightFromComposeToSend(editText)) {
                    views.btnSendMessage()?.requestFocus()
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }

    private fun handleConversationSendButtonDpad(
        keyCode: Int,
        count: Int,
    ): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                views.etComposeInput()?.requestFocus()
                true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                actions.focusConversationZoneAboveCompose(count, true, true, true)
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> true
            else -> false
        }
    }

    private fun messageInlineFocusTargets(vh: RecyclerView.ViewHolder): List<View> =
        buildList {
            add(vh.itemView)
            listOf(R.id.tv_reply_quote, R.id.btn_transcribe, R.id.tv_reactions).forEach { id ->
                val child = vh.itemView.findViewById<View>(id)
                if (isViewVisible(child) && child?.isFocusable == true) {
                    add(child)
                }
            }
        }

    private fun handleConversationMessageHorizontalDpad(
        keyCode: Int,
        vh: RecyclerView.ViewHolder,
    ): Boolean {
        val targets = messageInlineFocusTargets(vh)
        val focused = activity.currentFocus ?: activity.window?.decorView?.findFocus()
        val currentIndex = targets.indexOf(focused)
        val jumpButton = views.btnJumpToBottom()
        if (
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT &&
            currentIndex == targets.lastIndex &&
            isViewVisible(jumpButton)
        ) {
            actions.clearFocusedMessageId()
            if (jumpButton != null && !jumpButton.requestFocus()) {
                jumpButton.requestFocusFromTouch()
            }
            return true
        }
        val target =
            if (currentIndex == -1) {
                vh.itemView
            } else {
                val delta = if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1
                targets[(currentIndex + delta).coerceIn(0, targets.lastIndex)]
            }
        if (!target.requestFocus()) {
            target.requestFocusFromTouch()
        }
        return true
    }

    private fun handleConversationMessageListDpad(
        keyCode: Int,
        vh: RecyclerView.ViewHolder,
        count: Int,
    ): Boolean {
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            return handleConversationMessageHorizontalDpad(keyCode, vh)
        }
        val rv = views.rvMessages() ?: return false
        val pos = vh.adapterPosition
        val portTop = rv.paddingTop
        val portBottom = rv.height - rv.paddingBottom
        val portHeight = (portBottom - portTop).coerceAtLeast(1)

        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            if (vh.itemView.top < portTop) {
                val delta = maxOf(vh.itemView.top - portTop, -(portHeight * 2 / 3))
                rv.scrollBy(0, delta)
                return true
            }
            if (pos > 0) {
                if (pos - 1 <= 3) {
                    actions.requestOlderMessagesFromTop()
                }
                actions.focusMessageAt(pos - 1, -1)
                return true
            }
            actions.requestOlderMessagesFromTop()
            focusZoneAboveTopMessage(vh)
            return true
        }

        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (vh.itemView.bottom > portBottom) {
                val delta = minOf(vh.itemView.bottom - portBottom, portHeight * 2 / 3)
                rv.scrollBy(0, delta)
                return true
            }
            if (pos in 0 until (count - 1)) {
                actions.focusMessageAt(pos + 1, 1)
                return true
            }
            return actions.focusConversationZoneBelowMessages()
        }

        return false
    }

    private fun focusZoneAboveTopMessage(vh: RecyclerView.ViewHolder) {
        when {
            isViewVisible(views.layoutPinnedBanner()) -> {
                actions.clearFocusedMessageId()
                views.layoutPinnedBanner()?.requestFocus()
            }
            isViewVisible(views.layoutSavedFilterBanner()) -> {
                actions.clearFocusedMessageId()
                views.layoutSavedFilterBanner()?.requestFocus()
            }
            isViewVisible(views.layoutTranslationBanner()) -> {
                actions.clearFocusedMessageId()
                views.layoutTranslationBanner()?.requestFocus()
            }
            actions.focusActionBannerIfVisible() -> {
                actions.clearFocusedMessageId()
            }
            actions.focusActiveCallOverlayIfVisible() -> {
                actions.clearFocusedMessageId()
            }
            else -> vh.itemView.requestFocus()
        }
    }
}
