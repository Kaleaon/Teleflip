package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.model.CallKeyPolicy
import com.teleflip.app.model.CallState
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.telegram.TelegramManager

/**
 * Top-level hardware key routing for the keypad UI: call/end-call
 * and headset-hook keys, hardware softkeys, passcode-screen keys,
 * D-pad center (with the held-key repeat guard), call-overlay and
 * conversation D-pad/keypad routing, login and settings keypad
 * routing into the focused field's input engine, and chat-list
 * number shortcuts plus tab/list D-pad navigation. Extracted
 * verbatim from `MainActivity.dispatchKeyEvent` (CODE-01
 * slice 53); the override there delegates here, and live views,
 * state, sibling flows and actions arrive as providers so
 * constructing this holder forces nothing early.
 */
class KeyDispatchViews(
    val currentFocus: () -> View?,
    val decorFindFocus: () -> View?,
    val etLoginInput: () -> EditText?,
    val etRegisterFirstName: () -> EditText?,
    val etRegisterLastName: () -> EditText?,
    val rvChats: () -> RecyclerView?,
    val viewById: (Int) -> View?,
)

class KeyDispatchState(
    val currentScreen: () -> Screen,
    val activeChat: () -> ChatModel?,
    val chatListAdapter: () -> ChatListAdapter?,
    val settingsInputEngines: () -> Map<Int, KeypadInputEngine>,
    val loginInputEngine: () -> KeypadInputEngine?,
    val registerFirstNameEngine: () -> KeypadInputEngine?,
    val registerLastNameEngine: () -> KeypadInputEngine?,
    val audioCaptureMode: () -> AudioCaptureMode,
    val softkeyManager: () -> SoftkeyManager,
)

@Suppress("LongParameterList")
class KeyDispatchFlows(
    val telegramManager: () -> TelegramManager,
    val inCallScreen: () -> InCallScreen,
    val groupVoiceChatScreen: (() -> GroupVoiceChatScreen)? = null,
    val focusNavigationFlow: () -> FocusNavigationFlow,
    val conversationDpadFlow: () -> ConversationDpadFlow,
    val conversationKeypadSoftkeyFlow: () -> ConversationKeypadSoftkeyFlow,
    val conversationFocusFlow: () -> ConversationFocusFlow,
    val overlaySoftkeySync: () -> OverlaySoftkeySync,
    val chatListTabFilter: () -> ChatListTabFilter,
    val chatListSelectionFlow: () -> ChatListSelectionFlow? = { null },
)

class KeyDispatchActions(
    val handlePasscodeLockKeyDown: (Int, KeyEvent) -> Boolean,
    val stopRecordingFlow: (ChatModel) -> Unit,
    val sendPendingVoiceRecording: (ChatModel) -> Unit,
    val togglePendingVoicePlayback: (ChatModel) -> Unit,
    val startDictationFlow: (ChatModel) -> Unit = {},
    val showSettingsScreen: () -> Unit,
    val openConversation: (ChatModel) -> Unit,
    val superDispatch: (KeyEvent) -> Boolean,
    val openGlobalSearchDialog: () -> Unit = {},
)

class KeyDispatchFlow(
    private val views: KeyDispatchViews,
    private val state: KeyDispatchState,
    private val flows: KeyDispatchFlows,
    private val actions: KeyDispatchActions,
    private val callsScreen: () -> CallsScreen,
    private val showCallsScreen: (Boolean) -> Unit,
    private val notify: (String, Boolean) -> Unit = { _, _ -> },
    private val handleSettingsKeypadShortcut: (Int) -> Boolean = { false },
) {
    // Call-key press being classified tap-vs-hold (CallKeyPolicy):
    // eventTime of the first DOWN, and whether the hold already
    // fired on a repeat so the release stays silent.
    private var callKeyDownAtMs: Long = 0L
    private var callKeyHoldFired: Boolean = false
    private val consumedCenterKeys: MutableSet<Int> = mutableSetOf()

    fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        if (keyCode == KeyEvent.KEYCODE_CALL && event.action == KeyEvent.ACTION_UP) {
            val press = CallKeyPolicy.onRelease(callKeyDownAtMs, event.eventTime, callKeyHoldFired)
            callKeyDownAtMs = 0L
            callKeyHoldFired = false
            handleCallKeyPress(press)
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_CALL && event.repeatCount > 0) {
            val press = CallKeyPolicy.onRepeat(callKeyDownAtMs, event.eventTime, callKeyHoldFired)
            if (press == CallKeyPolicy.Press.HOLD) {
                callKeyHoldFired = true
                handleCallKeyPress(press)
            }
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_HEADSETHOOK && flows.telegramManager().hasOngoingCall) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                val call = flows.telegramManager().activeCall.value
                if (call != null && !call.isOutgoing && call.state == CallState.PENDING) {
                    flows.inCallScreen().acceptAudioCall(call.callId)
                } else {
                    flows.telegramManager().endCurrentCall()
                }
            }
            return true
        }

        // Top Left hardware softkey always triggers softkey action
        if (SoftkeyUtils.isSoftLeftKey(keyCode)) {
            if (state.softkeyManager().handleKeyEvent(keyCode, event)) return true
        }

        // Top Right hardware softkey handling (isolated from KEYCODE_BACK)
        if (SoftkeyUtils.isSoftRightKey(keyCode)) {
            if (state.softkeyManager().handleKeyEvent(keyCode, event)) return true
        }

        // Passcode Unlock Screen Key Routing
        if (state.currentScreen() == Screen.PASSCODE_LOCK &&
            isDownOrUpAction(event.action) &&
            actions.handlePasscodeLockKeyDown(keyCode, event)
        ) {
            return true
        }

        // Dedicated Call button (Joe, Dec 24 2026): tap toggles
        // voice input, hold starts a Telegram voice call. Cases
        // where waiting for the release would be wrong act on DOWN
        // as before: accepting/returning to a live call, stopping
        // or sending an in-progress recording, and the login
        // softkey. Everything else records the press and lets
        // CallKeyPolicy classify it on repeat/release.
        if (keyCode == KeyEvent.KEYCODE_CALL && event.action == KeyEvent.ACTION_DOWN) {
            if (handleLiveCallKey()) return true
            if (state.currentScreen() == Screen.LOGIN && state.softkeyManager().handleKeyEvent(keyCode, event)) {
                return true
            }
            if (state.currentScreen() == Screen.CONVERSATION && state.audioCaptureMode() != AudioCaptureMode.NONE) {
                state.activeChat()?.let { chat ->
                    when (state.audioCaptureMode()) {
                        AudioCaptureMode.VOICE_RECORDING,
                        AudioCaptureMode.DICTATION_RECORDING,
                        -> actions.stopRecordingFlow(chat)
                        AudioCaptureMode.VOICE_REVIEW -> actions.sendPendingVoiceRecording(chat)
                        AudioCaptureMode.NONE -> Unit
                    }
                }
                return true
            }
            callKeyDownAtMs = event.eventTime
            callKeyHoldFired = false
            return true
        }

        // Dedicated End Call button
        if (keyCode == KeyEvent.KEYCODE_ENDCALL && event.action == KeyEvent.ACTION_DOWN) {
            if (flows.telegramManager().hasOngoingCall) {
                flows.telegramManager().endCurrentCall()
                return true
            }
        }

        // D-Pad Center / Enter Key: consume matching ACTION_UP releases for
        // presses handled here so they never leak to a newly focused view
        // (e.g., auto-clicking Send on a chat opened with a restored draft).
        if (handleCenterKeyEvent(keyCode, event)) {
            return true
        }

        if (flows.focusNavigationFlow().handleCallOverlayDpad(keyCode, event)) {
            return true
        }

        if (flows.focusNavigationFlow().handleAudioMiniPlayerDpad(keyCode, event)) {
            return true
        }

        if (state.currentScreen() == Screen.CALLS && event.action == KeyEvent.ACTION_DOWN && callsScreen().handleKeyDown(keyCode)) {
            return true
        }

        // In Conversation: Block D-pad navigation while audio capture/review is active,
        // otherwise route D-pad across banners, message list, and compose controls.
        if (state.currentScreen() == Screen.CONVERSATION) {
            if (state.audioCaptureMode() != AudioCaptureMode.NONE && isDpadDirectionKey(keyCode)) {
                return true
            }
            if (event.action == KeyEvent.ACTION_DOWN && flows.conversationDpadFlow().handleConversationDpadKey(keyCode)) {
                return true
            }
        }

        // In Conversation: Route voice seek (4/6) and compose keypad keys unless voice capture/review is active
        if (state.currentScreen() == Screen.CONVERSATION && flows.conversationKeypadSoftkeyFlow().handleConversationKeypadEvent(keyCode, event)) {
            return true
        }

        // In Login: Route keypad keys to login input engine
        if (state.currentScreen() == Screen.LOGIN && handleLoginKeypadEvent(keyCode, event)) {
            return true
        }

        // In Settings: Route keypad keys to settings input engine matching focused field,
        // or dispatch 1-9 hub/subview shortcuts when focus is outside credential inputs.
        if (state.currentScreen() == Screen.SETTINGS) {
            val focusedView =
                views.currentFocus()
                    ?: state.settingsInputEngines().keys
                        .mapNotNull { views.viewById(it) }
                        .firstOrNull { it.hasFocus() }
            val focusedId = focusedView?.id
            if (focusedId != null) {
                val engine = state.settingsInputEngines()[focusedId]
                if (engine != null && engine.handleKeyEvent(keyCode, event)) {
                    return true
                }
            }
            if (flows.telegramManager().singleKeyShortcutsEnabled &&
                isSettingsShortcutKey(keyCode, event) &&
                handleSettingsKeypadShortcut(keyCode - KeyEvent.KEYCODE_1 + 1)
            ) {
                return true
            }
        }

        // In Chat List: Keypad 0 opens Settings, * opens global search, # jumps to next unread, numbers 1-9 open chat 1-9!
        if (state.currentScreen() == Screen.CHAT_LIST && event.action == KeyEvent.ACTION_DOWN) {
            if (flows.telegramManager().singleKeyShortcutsEnabled) {
                if (keyCode == KeyEvent.KEYCODE_0) {
                    actions.showSettingsScreen()
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_STAR) {
                    if (event.repeatCount == 0) {
                        actions.openGlobalSearchDialog()
                    }
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_POUND) {
                    if (event.repeatCount == 0) {
                        jumpToNextUnreadChat()
                    }
                    return true
                }
                if (keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9) {
                    val index = keyCode - KeyEvent.KEYCODE_1
                    val target = state.chatListAdapter()?.getItemAt(index)
                    if (target != null) {
                        val selection = flows.chatListSelectionFlow()
                        if (selection?.isSelectionMode == true) {
                            if (event.repeatCount == 0) {
                                selection.toggleChatSelection(target)
                            }
                        } else {
                            actions.openConversation(target)
                        }
                        return true
                    }
                }
            }

            if (flows.chatListTabFilter().isTabViewFocused()) {
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    flows.focusNavigationFlow().cycleTabs(-1)
                    flows.focusNavigationFlow().focusSelectedTabView()
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    flows.focusNavigationFlow().cycleTabs(1)
                    flows.focusNavigationFlow().focusSelectedTabView()
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    val itemCount = state.chatListAdapter()?.itemCount ?: 0
                    if (itemCount > 0) {
                        flows.focusNavigationFlow().focusChatAt(0)
                    }
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP && focusChatListHeaderOrOverlay()) {
                    return true
                }
            } else if ((views.currentFocus() ?: views.decorFindFocus())?.id in
                listOf(R.id.btn_quick_lock, R.id.tv_connection_status)
            ) {
                val focusedId = (views.currentFocus() ?: views.decorFindFocus())?.id
                if (handleChatListHeaderKeyDown(focusedId, keyCode)) return true
            } else {
                // Left/Right D-pad keys cycle filter tabs when list is focused
                if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    flows.focusNavigationFlow().cycleTabs(-1)
                    return true
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    flows.focusNavigationFlow().cycleTabs(1)
                    return true
                }
                val vh = views.currentFocus()?.let { views.rvChats()?.findContainingViewHolder(it) }
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    val total = state.chatListAdapter()?.itemCount ?: 0
                    if (vh != null) {
                        val pos = vh.adapterPosition
                        if (pos in 0 until (total - 1)) {
                            if (pos + 1 >= total - 4 && total >= 10) {
                                flows.chatListTabFilter().loadMoreChatsForActiveTab()
                            }
                            flows.focusNavigationFlow().focusChatAt(pos + 1)
                            return true
                        } else if (pos >= total - 1) {
                            flows.chatListTabFilter().loadMoreChatsForActiveTab()
                            vh.itemView.requestFocus()
                            return true
                        }
                    } else if (total > 0) {
                        flows.focusNavigationFlow().focusChatAt(0)
                        return true
                    }
                }
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
                    if (vh != null) {
                        val pos = vh.adapterPosition
                        if (pos > 0) {
                            flows.focusNavigationFlow().focusChatAt(pos - 1)
                            return true
                        } else if (pos == 0) {
                            flows.focusNavigationFlow().focusSelectedTabView()
                            return true
                        }
                    } else if (flows.overlaySoftkeySync().focusTopOverlayIfVisible()) {
                        return true
                    }
                }
            }
        }

        if (flows.focusNavigationFlow().handleTopControlUpToCallOverlay(keyCode, event)) {
            return true
        }

        return dispatchToFocusedView(event)
    }

    private fun handleCenterKeyEvent(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (!SoftkeyUtils.isCenterKey(keyCode)) return false
        if (event.action == KeyEvent.ACTION_UP) {
            return consumedCenterKeys.remove(keyCode)
        }
        if (event.action != KeyEvent.ACTION_DOWN) return false
        // A held Center key repeats DOWN events, and each repeat would
        // re-run the softkey action — for a play/pause toggle that means
        // one long press looks like two taps (play, then stop). Only the
        // first DOWN of a press acts; repeats are swallowed. Same guard
        // the Call key already has at the top of this function.
        if (event.repeatCount > 0) return true
        consumedCenterKeys.remove(keyCode)
        val handled = handleCenterKeyDown(keyCode, event)
        if (handled) {
            consumedCenterKeys.add(keyCode)
        }
        return handled
    }

    private fun handleCenterKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        when (state.audioCaptureMode()) {
            AudioCaptureMode.VOICE_RECORDING,
            AudioCaptureMode.DICTATION_RECORDING,
            -> {
                state.activeChat()?.let { actions.stopRecordingFlow(it) }
                return true
            }
            AudioCaptureMode.VOICE_REVIEW -> {
                state.activeChat()?.let { actions.togglePendingVoicePlayback(it) }
                return true
            }
            AudioCaptureMode.NONE -> Unit
        }
        val focused = views.currentFocus() ?: views.decorFindFocus()
        if (focused != null && flows.conversationFocusFlow().isCenterClickableView(focused)) {
            focused.performClick()
            return true
        }
        return state.softkeyManager().handleKeyEvent(keyCode, event)
    }

    /**
     * Final fall-through to the focused view. A TAB key-up on an
     * EditText runs Android's focus search, which throws
     * IllegalStateException when the view it finds can no longer
     * take focus (auth-state advance hid/disabled the target
     * between key-down and key-up; 4058G login crash x3,
     * Dec 24 2026). That must never crash the app: log it
     * non-fatally and consume the key. Any other
     * IllegalStateException is a real bug and still propagates.
     */
    private fun dispatchToFocusedView(event: KeyEvent): Boolean = FocusSearchGuard.dispatch(event.keyCode) { actions.superDispatch(event) }

    /**
     * Call key while a call is live: accept an incoming call, or
     * return to the call screen. True when a live call owned the
     * key, so no tap/hold classification starts.
     */
    private fun handleLiveCallKey(): Boolean {
        val call = flows.telegramManager().activeCall.value
        if (call != null && call.state != CallState.DISCARDED && call.state != CallState.ERROR) {
            if (!call.isOutgoing && call.state == CallState.PENDING) {
                flows.inCallScreen().acceptAudioCall(call.callId)
            } else if (state.currentScreen() != Screen.IN_CALL) {
                flows.inCallScreen().returnToCall()
            }
            return true
        }
        val groupCall = flows.telegramManager().activeGroupCall.value
        if (groupCall != null && groupCall.isOngoing) {
            if (state.currentScreen() != Screen.GROUP_VOICE_CHAT) {
                flows.groupVoiceChatScreen?.invoke()?.returnToGroupCall()
            }
            return true
        }
        return false
    }

    /**
     * A classified Call-key press: tap toggles voice input inside
     * a conversation (starting dictation; the next tap stops it
     * through the recording path above), hold starts a Telegram
     * voice call. Screens with no compose box explain the gesture
     * on tap and keep their old Call action on hold.
     */
    private fun handleCallKeyPress(press: CallKeyPolicy.Press) {
        if (press == CallKeyPolicy.Press.NONE) return
        if (handleLiveCallKey()) return
        val tap = press == CallKeyPolicy.Press.TAP
        when (state.currentScreen()) {
            Screen.CONVERSATION, Screen.PROFILE -> handleChatCallKeyPress(tap)
            Screen.CHAT_LIST -> if (tap) notify(CALL_KEY_HINT, false) else showCallsScreen(false)
            Screen.CALLS -> if (tap) notify(CALL_KEY_HINT, false) else callsScreen().redialFocusedCall()
            else -> Unit
        }
    }

    /** Tap/hold inside a conversation or on its profile. */
    private fun handleChatCallKeyPress(tap: Boolean) {
        val chat = state.activeChat() ?: return
        if (tap && state.currentScreen() == Screen.CONVERSATION) {
            actions.startDictationFlow(chat)
        } else if (tap) {
            notify(CALL_KEY_HINT, false)
        } else if (chat.chatType == ChatType.DIRECT) {
            val userId = flows.telegramManager().getDirectChatUserId(chat.id) ?: chat.id
            flows.inCallScreen().initiateAudioCall(userId)
        } else {
            notify("Direct voice calling is only available for 1-on-1 chats", false)
        }
    }

    private fun jumpToNextUnreadChat() {
        val adapter = state.chatListAdapter()
        val chats = adapter?.currentList.orEmpty()
        val focused = views.currentFocus() ?: views.decorFindFocus()
        val currentVh = focused?.let { views.rvChats()?.findContainingViewHolder(it) }
        val currentPos = currentVh?.adapterPosition ?: -1
        val nextIndex = UnreadJumpPolicy.findNextUnreadIndex(chats, currentPos)
        if (nextIndex != null) {
            flows.focusNavigationFlow().focusChatAt(nextIndex)
        } else {
            notify("No unread chats in this tab", false)
        }
    }

    private fun focusChatListHeaderOrOverlay(): Boolean =
        flows.overlaySoftkeySync().focusQuickLockIfVisible() ||
            flows.overlaySoftkeySync().focusConnectionStatusIfVisible() ||
            flows.overlaySoftkeySync().focusTopOverlayIfVisible()

    private fun handleChatListHeaderKeyDown(
        focusedId: Int?,
        keyCode: Int,
    ): Boolean =
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (focusedId == R.id.tv_connection_status) {
                    flows.overlaySoftkeySync().focusQuickLockIfVisible()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (focusedId == R.id.btn_quick_lock) {
                    flows.overlaySoftkeySync().focusConnectionStatusIfVisible()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                flows.focusNavigationFlow().focusSelectedTabView()
                if (!flows.chatListTabFilter().isTabViewFocused() && (state.chatListAdapter()?.itemCount ?: 0) > 0) {
                    flows.focusNavigationFlow().focusChatAt(0)
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                flows.overlaySoftkeySync().focusTopOverlayIfVisible()
                true
            }
            else -> false
        }

    private fun isLoginTypingKey(keyCode: Int): Boolean =
        (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) ||
            keyCode == KeyEvent.KEYCODE_STAR ||
            keyCode == KeyEvent.KEYCODE_POUND

    private fun isLoginEditKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_DEL ||
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT

    private fun handleLoginKeypadEvent(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        val isTypingKey = isLoginTypingKey(keyCode)
        val isEditKey = isLoginEditKey(keyCode)
        if (!isTypingKey && !isEditKey) return false

        val etFirstName = views.etRegisterFirstName()
        if (etFirstName?.isShown == true) {
            return handleRegistrationKeypadEvent(etFirstName, keyCode, event, isTypingKey)
        }

        val etLoginInput = views.etLoginInput()
        if (etLoginInput?.isShown == true) {
            return handleFieldKeypadEvent(etLoginInput, state.loginInputEngine(), keyCode, event, isTypingKey)
        }

        return false
    }

    private fun handleRegistrationKeypadEvent(
        etFirstName: EditText,
        keyCode: Int,
        event: KeyEvent,
        isTypingKey: Boolean,
    ): Boolean =
        if (views.etRegisterLastName()?.hasFocus() == true) {
            state.registerLastNameEngine()?.handleKeyEvent(keyCode, event) == true
        } else {
            handleFieldKeypadEvent(etFirstName, state.registerFirstNameEngine(), keyCode, event, isTypingKey)
        }

    private fun handleFieldKeypadEvent(
        field: EditText,
        engine: KeypadInputEngine?,
        keyCode: Int,
        event: KeyEvent,
        isTypingKey: Boolean,
    ): Boolean {
        if (!isTypingKey && !field.hasFocus()) return false
        if (isTypingKey && event.action != KeyEvent.ACTION_UP && !field.hasFocus()) {
            field.requestFocus()
        }
        return engine?.handleKeyEvent(keyCode, event) == true
    }

    private fun isSettingsShortcutKey(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean =
        event.action == KeyEvent.ACTION_DOWN &&
            event.repeatCount == 0 &&
            keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9

    private fun isDownOrUpAction(action: Int): Boolean = action == KeyEvent.ACTION_DOWN || action == KeyEvent.ACTION_UP

    private fun isDpadDirectionKey(keyCode: Int): Boolean =
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            -> true
            else -> false
        }

    private companion object {
        const val CALL_KEY_HINT = "Tap Call inside a chat for voice input; hold Call to start a voice call"
    }
}
