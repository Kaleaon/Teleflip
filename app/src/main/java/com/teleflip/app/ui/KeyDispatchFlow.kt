package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.Screen
import com.teleflip.app.input.KeypadInputEngine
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

class KeyDispatchFlows(
    val telegramManager: () -> TelegramManager,
    val inCallScreen: () -> InCallScreen,
    val focusNavigationFlow: () -> FocusNavigationFlow,
    val conversationDpadFlow: () -> ConversationDpadFlow,
    val conversationKeypadSoftkeyFlow: () -> ConversationKeypadSoftkeyFlow,
    val conversationFocusFlow: () -> ConversationFocusFlow,
    val overlaySoftkeySync: () -> OverlaySoftkeySync,
    val chatListTabFilter: () -> ChatListTabFilter,
)

class KeyDispatchActions(
    val handlePasscodeLockKeyDown: (Int, KeyEvent) -> Boolean,
    val stopRecordingFlow: (ChatModel) -> Unit,
    val sendPendingVoiceRecording: (ChatModel) -> Unit,
    val togglePendingVoicePlayback: (ChatModel) -> Unit,
    val initiateCallFlow: (ChatModel) -> Unit,
    val startVoiceRecordingFlow: (ChatModel) -> Unit,
    val showSettingsScreen: () -> Unit,
    val openConversation: (ChatModel) -> Unit,
    val superDispatch: (KeyEvent) -> Boolean,
)

class KeyDispatchFlow(
    private val views: KeyDispatchViews,
    private val state: KeyDispatchState,
    private val flows: KeyDispatchFlows,
    private val actions: KeyDispatchActions,
    private val callsScreen: () -> CallsScreen,
    private val showCallsScreen: (Boolean) -> Unit,
) {
    fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        if (keyCode == KeyEvent.KEYCODE_CALL && event.action == KeyEvent.ACTION_UP) return true
        if (keyCode == KeyEvent.KEYCODE_CALL && event.repeatCount > 0) return true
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
            event.action == KeyEvent.ACTION_DOWN &&
            actions.handlePasscodeLockKeyDown(keyCode, event)
        ) {
            return true
        }

        // Dedicated Call button: Start call in direct chat or accept if incoming call
        if (keyCode == KeyEvent.KEYCODE_CALL && event.action == KeyEvent.ACTION_DOWN) {
            val call = flows.telegramManager().activeCall.value
            if (call != null && call.state != CallState.DISCARDED && call.state != CallState.ERROR) {
                if (!call.isOutgoing && call.state == CallState.PENDING) {
                    flows.inCallScreen().acceptAudioCall(call.callId)
                    return true
                } else if (state.currentScreen() != Screen.IN_CALL) {
                    flows.inCallScreen().returnToCall()
                    return true
                }
                return true
            }
            if (state.currentScreen() == Screen.PROFILE) {
                state.activeChat()?.let { chat ->
                    if (chat.chatType == ChatType.DIRECT) {
                        val userId = flows.telegramManager().getDirectChatUserId(chat.id) ?: chat.id
                        flows.inCallScreen().initiateAudioCall(userId)
                        return true
                    }
                }
            } else if (state.currentScreen() == Screen.CONVERSATION) {
                state.activeChat()?.let { chat ->
                    when (state.audioCaptureMode()) {
                        AudioCaptureMode.VOICE_RECORDING,
                        AudioCaptureMode.DICTATION_RECORDING,
                        -> actions.stopRecordingFlow(chat)
                        AudioCaptureMode.VOICE_REVIEW -> actions.sendPendingVoiceRecording(chat)
                        AudioCaptureMode.NONE -> {
                            if (chat.chatType == ChatType.DIRECT) {
                                actions.initiateCallFlow(chat)
                            } else {
                                actions.startVoiceRecordingFlow(chat)
                            }
                        }
                    }
                }
                return true
            } else if (state.currentScreen() == Screen.CHAT_LIST) {
                showCallsScreen(false)
                return true
            } else if (state.currentScreen() == Screen.CALLS) {
                callsScreen().redialFocusedCall()
                return true
            } else if (state.currentScreen() == Screen.LOGIN && state.softkeyManager().handleKeyEvent(keyCode, event)) {
                return true
            }
        }

        // Dedicated End Call button
        if (keyCode == KeyEvent.KEYCODE_ENDCALL && event.action == KeyEvent.ACTION_DOWN) {
            if (flows.telegramManager().hasOngoingCall) {
                flows.telegramManager().endCurrentCall()
                return true
            }
        }

        // D-Pad Center / Enter Key
        if (SoftkeyUtils.isCenterKey(keyCode) && event.action == KeyEvent.ACTION_DOWN) {
            // A held Center key repeats DOWN events, and each repeat would
            // re-run the softkey action — for a play/pause toggle that means
            // one long press looks like two taps (play, then stop). Only the
            // first DOWN of a press acts; repeats are swallowed. Same guard
            // the Call key already has at the top of this function.
            if (event.repeatCount > 0) return true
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
            if (state.softkeyManager().handleKeyEvent(keyCode, event)) {
                return true
            }
        }

        if (flows.focusNavigationFlow().handleCallOverlayDpad(keyCode, event)) {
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
        if (state.currentScreen() == Screen.LOGIN) {
            val isInputKey =
                (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) ||
                    keyCode == KeyEvent.KEYCODE_STAR ||
                    keyCode == KeyEvent.KEYCODE_POUND ||
                    keyCode == KeyEvent.KEYCODE_DEL ||
                    keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
            if (isInputKey && views.etRegisterFirstName()?.isShown == true) {
                val handled =
                    if (views.etRegisterLastName()?.hasFocus() == true) {
                        state.registerLastNameEngine()?.handleKeyEvent(keyCode, event) == true
                    } else {
                        if (views.etRegisterFirstName()?.hasFocus() != true) {
                            views.etRegisterFirstName()?.requestFocus()
                        }
                        state.registerFirstNameEngine()?.handleKeyEvent(keyCode, event) == true
                    }
                if (handled) {
                    return true
                }
            } else if (isInputKey && views.etLoginInput()?.isShown == true) {
                if (views.etLoginInput()?.hasFocus() != true) {
                    views.etLoginInput()?.requestFocus()
                }
                if (state.loginInputEngine()?.handleKeyEvent(keyCode, event) == true) {
                    return true
                }
            }
        }

        // In Settings: Route keypad keys to settings input engine matching focused field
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
        }

        // In Chat List: Keypad 0 opens Settings, numbers 1-9 directly open chat 1-9!
        if (state.currentScreen() == Screen.CHAT_LIST && event.action == KeyEvent.ACTION_DOWN) {
            if (keyCode == KeyEvent.KEYCODE_0) {
                actions.showSettingsScreen()
                return true
            }
            if (keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9) {
                val index = keyCode - KeyEvent.KEYCODE_1
                val target = state.chatListAdapter()?.getItemAt(index)
                if (target != null) {
                    actions.openConversation(target)
                    return true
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
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP && flows.overlaySoftkeySync().focusActiveCallOverlayIfVisible()) {
                    return true
                }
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
                    } else if (flows.overlaySoftkeySync().focusActiveCallOverlayIfVisible()) {
                        return true
                    }
                }
            }
        }

        if (flows.focusNavigationFlow().handleTopControlUpToCallOverlay(keyCode, event)) {
            return true
        }

        return actions.superDispatch(event)
    }

    private fun isDpadDirectionKey(keyCode: Int): Boolean =
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            -> true
            else -> false
        }
}
