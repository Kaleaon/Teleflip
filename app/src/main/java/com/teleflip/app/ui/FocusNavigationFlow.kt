package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatType

/**
 * Call-overlay D-pad routing and list/tab focus navigation for the
 * keypad UI: moving focus between the active-call overlay and the
 * top control of the profile/settings screens, focusing a chat or
 * message row (scrolling it into the viewport first), focusing the
 * selected folder tab, and cycling folder tabs left/right.
 * Extracted verbatim from `MainActivity` (CODE-01 slice 52); the
 * delegating stubs there keep every call site unchanged, and live
 * views, state and actions arrive as providers so constructing
 * this holder forces nothing early.
 */
class FocusNavigationViews(
    val rvChats: () -> RecyclerView?,
    val chatListAdapter: () -> ChatListAdapter?,
    val rvMessages: () -> RecyclerView?,
    val messageAdapter: () -> MessageAdapter?,
    val profileFocusControls: () -> List<View>,
    val settingsFocusControls: () -> List<View>,
    val selectedTabView: () -> View?,
    val decorFindFocus: () -> View?,
    val currentFocus: () -> View?,
)

class FocusNavigationState(
    val currentScreen: () -> Screen,
    val setFocusedChatId: (Long?) -> Unit,
    val setFocusedMessageId: (Long?) -> Unit,
    val currentChatTypeFilter: () -> ChatType?,
    val isArchivedTabSelected: () -> Boolean,
    val isFoldersTabSelected: () -> Boolean,
    val activeFolderId: () -> Int?,
    val setActiveFolder: (Int?, String?) -> Unit,
    val visibleChatFolders: () -> List<ChatFolderModel>,
)

class AudioMiniPlayerDpadActions(
    val isFocused: () -> Boolean = { false },
    val focusIfVisible: () -> Boolean = { false },
    val seekActiveAudio: (Int) -> Boolean = { false },
    val cycleActiveAudioSpeed: () -> Boolean = { false },
    val toggleActiveAudioRoute: () -> Boolean = { false },
    val isSingleKeyShortcutsEnabled: () -> Boolean = { true },
)

class FocusNavigationActions(
    val isActiveCallOverlayFocused: () -> Boolean,
    val focusCurrentScreenTopTarget: () -> Unit,
    val syncCurrentScreenSoftkeys: () -> Unit,
    val focusActiveCallOverlayIfVisible: () -> Boolean,
    val loadFolderChats: (Int) -> Unit,
    val applyChatFilterAndDebounce: (ChatType?, Boolean, Boolean, Boolean) -> Unit,
    val audioMiniPlayer: AudioMiniPlayerDpadActions = AudioMiniPlayerDpadActions(),
)

class FocusNavigationFlow(
    private val views: FocusNavigationViews,
    private val state: FocusNavigationState,
    private val actions: FocusNavigationActions,
    private val isUnreadTabSelected: () -> Boolean = { false },
) {
    fun handleCallOverlayDpad(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (!actions.isActiveCallOverlayFocused() || event.action != KeyEvent.ACTION_DOWN) return false
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (!actions.audioMiniPlayer.focusIfVisible()) {
                    actions.focusCurrentScreenTopTarget()
                    actions.syncCurrentScreenSoftkeys()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            -> true
            else -> false
        }
    }

    fun handleAudioMiniPlayerDpad(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (!actions.audioMiniPlayer.isFocused() || event.action != KeyEvent.ACTION_DOWN) return false
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                actions.focusActiveCallOverlayIfVisible()
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                actions.focusCurrentScreenTopTarget()
                actions.syncCurrentScreenSoftkeys()
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_4,
            -> {
                actions.audioMiniPlayer.seekActiveAudio(-AUDIO_SEEK_STEP_MS)
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_6,
            -> {
                actions.audioMiniPlayer.seekActiveAudio(AUDIO_SEEK_STEP_MS)
                true
            }
            KeyEvent.KEYCODE_STAR -> {
                if (event.repeatCount == 0) {
                    actions.audioMiniPlayer.cycleActiveAudioSpeed()
                }
                true
            }
            KeyEvent.KEYCODE_POUND -> {
                if (!actions.audioMiniPlayer.isSingleKeyShortcutsEnabled()) return false
                if (event.repeatCount == 0) {
                    actions.audioMiniPlayer.toggleActiveAudioRoute()
                }
                true
            }
            else -> false
        }
    }

    fun handleTopControlUpToCallOverlay(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || keyCode != KeyEvent.KEYCODE_DPAD_UP) return false
        val focused = views.currentFocus() ?: views.decorFindFocus() ?: return false
        val shouldFocusOverlay =
            when (state.currentScreen()) {
                Screen.CALLS -> focused.id == R.id.tab_calls_all || focused.id == R.id.tab_calls_missed
                Screen.PROFILE -> focused == views.profileFocusControls().firstOrNull { it.visibility == View.VISIBLE }
                Screen.SETTINGS -> isSettingsTopControl(focused)
                else -> false
            }
        return shouldFocusOverlay && (actions.audioMiniPlayer.focusIfVisible() || actions.focusActiveCallOverlayIfVisible())
    }

    private fun isSettingsTopControl(focused: View): Boolean {
        if (focused == views.settingsFocusControls().firstOrNull { it.visibility == View.VISIBLE }) return true
        val nextUp = focused.focusSearch(View.FOCUS_UP) ?: return true
        return nextUp.id == R.id.layout_active_call_overlay || nextUp.id == R.id.layout_audio_mini_player
    }

    fun focusSelectedTabView() {
        views.selectedTabView()?.requestFocus()
    }

    fun focusChatAt(position: Int) {
        val rv = views.rvChats() ?: return
        val total = views.chatListAdapter()?.itemCount ?: 0
        if (position !in 0 until total) return
        state.setFocusedChatId(views.chatListAdapter()?.getItemAt(position)?.id)
        val existingVh = rv.findViewHolderForAdapterPosition(position)
        if (existingVh != null) {
            val portTop = rv.paddingTop
            val portBottom = rv.height - rv.paddingBottom
            if (existingVh.itemView.top < portTop) {
                rv.scrollBy(0, existingVh.itemView.top - portTop)
            } else if (existingVh.itemView.bottom > portBottom) {
                rv.scrollBy(0, existingVh.itemView.bottom - portBottom)
            }
            existingVh.itemView.requestFocus()
        } else {
            rv.scrollToPosition(position)
            rv.post {
                val vh = rv.findViewHolderForAdapterPosition(position)
                if (vh != null) {
                    vh.itemView.requestFocus()
                } else {
                    rv.scrollToPosition(position)
                    rv.post {
                        rv.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
                    }
                }
            }
        }
    }

    fun focusMessageAt(
        position: Int,
        fromDirection: Int = 0,
    ) {
        val rv = views.rvMessages() ?: return
        val count = views.messageAdapter()?.itemCount ?: 0
        if (position !in 0 until count) return
        state.setFocusedMessageId(views.messageAdapter()?.getItemAt(position)?.id)
        val portTop = rv.paddingTop
        val portBottom = rv.height - rv.paddingBottom
        val portHeight = (portBottom - portTop).coerceAtLeast(1)
        val existingVh = rv.findViewHolderForAdapterPosition(position)
        if (existingVh != null) {
            val viewTop = existingVh.itemView.top
            val viewBottom = existingVh.itemView.bottom
            val viewHeight = viewBottom - viewTop
            if (viewHeight > portHeight) {
                if (fromDirection < 0) {
                    if (viewBottom > portBottom || viewTop > portTop) {
                        rv.scrollBy(0, viewBottom - portBottom)
                    }
                } else {
                    if (viewTop < portTop || viewBottom < portBottom) {
                        rv.scrollBy(0, viewTop - portTop)
                    }
                }
            } else {
                if (viewTop < portTop) {
                    rv.scrollBy(0, viewTop - portTop)
                } else if (viewBottom > portBottom) {
                    rv.scrollBy(0, viewBottom - portBottom)
                }
            }
            existingVh.itemView.requestFocus()
        } else {
            rv.scrollToPosition(position)
            rv.post {
                val vh = rv.findViewHolderForAdapterPosition(position)
                if (vh != null) {
                    val viewTop = vh.itemView.top
                    val viewBottom = vh.itemView.bottom
                    val viewHeight = viewBottom - viewTop
                    if (viewHeight > portHeight) {
                        if (fromDirection < 0) {
                            rv.scrollBy(0, viewBottom - portBottom)
                        } else {
                            rv.scrollBy(0, viewTop - portTop)
                        }
                    } else if (viewTop < portTop) {
                        rv.scrollBy(0, viewTop - portTop)
                    } else if (viewBottom > portBottom) {
                        rv.scrollBy(0, viewBottom - portBottom)
                    }
                    vh.itemView.requestFocus()
                } else {
                    rv.scrollToPosition(position)
                    rv.post {
                        rv.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
                    }
                }
            }
        }
    }

    fun cycleTabs(direction: Int) {
        val folders = state.visibleChatFolders()
        val currentIndex =
            TabCycle.indexFor(
                state.currentChatTypeFilter(),
                state.isArchivedTabSelected(),
                state.isFoldersTabSelected(),
                state.activeFolderId(),
                folders,
                isUnreadTabSelected(),
            )
        val selection =
            TabCycle.selectionForIndex(
                TabCycle.nextIndex(currentIndex, direction, folders),
                folders,
            )
        state.setActiveFolder(selection.folderId, selection.folderTitle)
        selection.folderId?.let { actions.loadFolderChats(it) }
        actions.applyChatFilterAndDebounce(
            selection.filter,
            selection.archivedMode,
            selection.foldersMode,
            selection.unreadMode,
        )
    }

    companion object {
        private const val AUDIO_SEEK_STEP_MS = 5_000
    }
}
