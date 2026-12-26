package com.teleflip.app.ui

import android.view.KeyEvent
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel

/**
 * Conversation keypad + softkey routing for the keypad UI: digit /
 * star / pound keys (with the 4/6 voice-seek shortcut and the
 * voice-capture guard) feeding the compose T9 engine, the right
 * softkey's Close/Cancel/Back label, and the compose / inline-
 * control softkey sets. Extracted verbatim from `MainActivity`
 * (CODE-01 slice 50); the delegating stubs there keep every call
 * site unchanged, and live state and actions arrive as providers
 * so constructing this holder forces nothing early.
 */
class ConversationKeypadState(
    val audioCaptureMode: () -> AudioCaptureMode,
    val etComposeInput: () -> EditText?,
    val composeInputEngine: () -> KeypadInputEngine?,
    val inlineDrawerVisible: () -> Boolean,
    val replyOrEditActive: () -> Boolean,
    val hasJumpBackHistory: () -> Boolean = { false },
    val isMediaCaptionEditActive: () -> Boolean = { false },
    val isJumpToBottomVisible: () -> Boolean = { false },
    val isInChatSearchActive: () -> Boolean = { false },
)

@Suppress("LongParameterList")
class ConversationKeypadActions(
    val seekFocusedVoiceMessage: (Int) -> Boolean,
    val softkeyManager: () -> SoftkeyManager,
    val showAttachMenu: (ChatModel) -> Unit,
    val dispatchOutbound: (ChatModel) -> Unit,
    val jumpToQuotedMessage: (Long) -> Boolean,
    val handleTranscribeVoiceMessage: (MessageModel) -> Unit,
    val showReactionPickerDialog: (MessageModel) -> Unit,
    val showMessageOptionsMenu: (MessageModel) -> Unit,
    val showQuickReplies: (ChatModel) -> Unit = {},
    val jumpToBottom: () -> Boolean = { false },
    val toggleFocusedVoiceMessage: () -> Boolean = { false },
    val stepInChatSearchPrevious: () -> Boolean = { false },
    val stepInChatSearchNext: () -> Boolean = { false },
    val clearInChatSearch: () -> Boolean = { false },
    val quickReactFocusedMessage: () -> Boolean = { false },
)

class ConversationKeypadSoftkeyFlow(
    private val activity: AppCompatActivity,
    private val state: ConversationKeypadState,
    private val actions: ConversationKeypadActions,
) {
    private val activeVoiceSeekKeys: MutableSet<Int> = mutableSetOf()
    private val activeSearchStepKeys: MutableSet<Int> = mutableSetOf()
    private var activeVoiceToggleKey: Boolean = false
    private var activeJumpToBottomKey: Boolean = false
    private var activeQuickReactionKey: Boolean = false

    private fun isVoiceCaptureOrReviewActive(): Boolean = state.audioCaptureMode() != AudioCaptureMode.NONE

    private fun isConversationKeypadKey(keyCode: Int): Boolean =
        (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) ||
            keyCode == KeyEvent.KEYCODE_STAR ||
            keyCode == KeyEvent.KEYCODE_POUND

    private fun handleVoiceSeekKey(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (keyCode != KeyEvent.KEYCODE_4 && keyCode != KeyEvent.KEYCODE_6) return false
        if (event.action == KeyEvent.ACTION_DOWN) {
            val delta = if (keyCode == KeyEvent.KEYCODE_4) -5000 else 5000
            if (actions.seekFocusedVoiceMessage(delta)) {
                activeVoiceSeekKeys.add(keyCode)
                return true
            }
            return false
        }
        return event.action == KeyEvent.ACTION_UP && activeVoiceSeekKeys.remove(keyCode)
    }

    private fun handleVoiceToggleKey(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (keyCode != KeyEvent.KEYCODE_5) return false
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.repeatCount > 0) return activeVoiceToggleKey
            if (state.etComposeInput()?.hasFocus() != true && actions.toggleFocusedVoiceMessage()) {
                activeVoiceToggleKey = true
                return true
            }
            return false
        }
        val wasActive = event.action == KeyEvent.ACTION_UP && activeVoiceToggleKey
        if (wasActive) {
            activeVoiceToggleKey = false
        }
        return wasActive
    }

    private fun handleJumpToBottomKey(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (keyCode != KeyEvent.KEYCODE_0) return false
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (state.etComposeInput()?.hasFocus() != true && state.isJumpToBottomVisible() && actions.jumpToBottom()) {
                activeJumpToBottomKey = true
                return true
            }
            return false
        }
        val wasActive = event.action == KeyEvent.ACTION_UP && activeJumpToBottomKey
        if (wasActive) {
            activeJumpToBottomKey = false
        }
        return wasActive
    }

    private fun handleInChatSearchKey(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (keyCode !in IN_CHAT_SEARCH_KEYS) return false
        if (event.action == KeyEvent.ACTION_UP) return activeSearchStepKeys.remove(keyCode)
        if (event.action != KeyEvent.ACTION_DOWN || !canDispatchInChatSearchKey()) return false
        if (keyCode == KeyEvent.KEYCODE_9 && event.repeatCount > 0) {
            return keyCode in activeSearchStepKeys
        }
        val handled = dispatchInChatSearchKey(keyCode)
        if (handled) activeSearchStepKeys.add(keyCode)
        return handled
    }

    private fun canDispatchInChatSearchKey(): Boolean = state.etComposeInput()?.hasFocus() != true && state.isInChatSearchActive()

    private fun dispatchInChatSearchKey(keyCode: Int): Boolean =
        when (keyCode) {
            KeyEvent.KEYCODE_4 -> actions.stepInChatSearchPrevious()
            KeyEvent.KEYCODE_6 -> actions.stepInChatSearchNext()
            KeyEvent.KEYCODE_9 -> actions.clearInChatSearch()
            else -> false
        }

    private fun handleQuickReactionKey(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (keyCode != KeyEvent.KEYCODE_STAR) return false
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount > 0) {
                    activeQuickReactionKey
                } else if (state.etComposeInput()?.hasFocus() != true && actions.quickReactFocusedMessage()) {
                    activeQuickReactionKey = true
                    true
                } else {
                    false
                }
            }
            KeyEvent.ACTION_UP -> {
                val wasActive = activeQuickReactionKey
                activeQuickReactionKey = false
                wasActive
            }
            else -> false
        }
    }

    fun handleConversationKeypadEvent(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        val isKeypadKey = isConversationKeypadKey(keyCode)
        if (isVoiceCaptureOrReviewActive()) {
            activeVoiceSeekKeys.clear()
            activeSearchStepKeys.clear()
            activeVoiceToggleKey = false
            activeJumpToBottomKey = false
            activeQuickReactionKey = false
            return isKeypadKey
        }

        // In Conversation: `4`/`6` seek the focused voice/audio row ±5s
        // while it is playing or paused (phase110 step 1). Runs before
        // search stepping and the compose engine below.
        if (handleVoiceSeekKey(keyCode, event)) return true

        // In Conversation: when an in-chat search session is active and
        // compose is unfocused, `4`/`6`/`9` step prev/next or clear search.
        if (handleInChatSearchKey(keyCode, event)) return true

        // In Conversation: `5` pauses or resumes the focused voice/audio row
        // while it is playing or paused and compose is unfocused.
        if (handleVoiceToggleKey(keyCode, event)) return true

        // In Conversation: `0` triggers Jump to Bottom when scrolled up
        // and the compose input is not focused.
        if (handleJumpToBottomKey(keyCode, event)) return true

        // In Conversation: `*` toggles the default quick reaction on the
        // focused message row when compose is unfocused.
        if (handleQuickReactionKey(keyCode, event)) return true

        val isFocusedComposeEditKey =
            state.etComposeInput()?.hasFocus() == true &&
                (keyCode == KeyEvent.KEYCODE_DEL || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)
        if (!isKeypadKey && !isFocusedComposeEditKey) return false
        if (state.etComposeInput()?.isShown != true) return false

        if (event.action != KeyEvent.ACTION_UP && state.etComposeInput()?.hasFocus() != true) {
            state.etComposeInput()?.requestFocus()
        }
        return state.composeInputEngine()?.handleKeyEvent(keyCode, event) == true
    }

    fun conversationRightSoftkeyLabel(): String =
        when {
            state.inlineDrawerVisible() -> "Close"
            state.replyOrEditActive() -> "Cancel"
            state.isInChatSearchActive() -> "Close"
            state.hasJumpBackHistory() -> "Return"
            else -> "Back"
        }

    fun handleConversationRightSoftkey() {
        activity.onBackPressedDispatcher.onBackPressed()
    }

    fun isQuickReplyShortcutActive(): Boolean {
        val composeText = state.etComposeInput()?.text?.toString().orEmpty()
        return composeText.isBlank() && !state.isMediaCaptionEditActive()
    }

    fun updateComposeSoftkeys(chat: ChatModel) {
        if (isVoiceCaptureOrReviewActive()) return
        val useQuickReplies = isQuickReplyShortcutActive()
        actions.softkeyManager().update(
            left = "Attach",
            center = if (useQuickReplies) "Quick" else "Send",
            right = conversationRightSoftkeyLabel(),
            onLeft = { actions.showAttachMenu(chat) },
            onCenter = {
                if (useQuickReplies) {
                    if (!isVoiceCaptureOrReviewActive()) {
                        actions.showQuickReplies(chat)
                    }
                } else {
                    actions.dispatchOutbound(chat)
                }
            },
            onRight = { handleConversationRightSoftkey() },
        )
    }

    fun updateSoftkeysForInlineControl(
        msg: MessageModel,
        controlId: Int,
    ) {
        if (isVoiceCaptureOrReviewActive()) return
        val (centerLabel, onCenter) =
            when (controlId) {
                R.id.tv_reply_quote ->
                    "Jump" to {
                        actions.jumpToQuotedMessage(msg.replyToMessageId)
                        Unit
                    }
                R.id.btn_transcribe ->
                    "Transcribe" to {
                        actions.handleTranscribeVoiceMessage(msg)
                    }
                R.id.tv_reactions ->
                    "React" to {
                        actions.showReactionPickerDialog(msg)
                    }
                else -> return
            }
        actions.softkeyManager().update(
            left = "Options",
            center = centerLabel,
            right = conversationRightSoftkeyLabel(),
            onLeft = { actions.showMessageOptionsMenu(msg) },
            onCenter = onCenter,
            onRight = { handleConversationRightSoftkey() },
        )
    }
}

private val IN_CHAT_SEARCH_KEYS =
    setOf(
        KeyEvent.KEYCODE_4,
        KeyEvent.KEYCODE_6,
        KeyEvent.KEYCODE_9,
    )
