// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Intent
import android.net.Uri
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.accessibility.AccessibilitySemantics
import com.teleflip.app.calls.CallLogEntry
import com.teleflip.app.calls.CallLogPage
import com.teleflip.app.calls.CallLogPagination
import com.teleflip.app.input.KeypadShortcutPolicy
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.ChatType
import com.teleflip.app.model.ContactModel
import com.teleflip.app.model.ListLoadErrorReason
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramManager

/** Host seams back into `MainActivity` for [CallsScreen]. */
interface CallsScreenHost {
    fun navigateToCalls(render: () -> Unit)

    fun setCurrentScreen(screen: Screen)

    fun mainContainer(): FrameLayout

    fun showChatList()

    fun openConversation(chat: ChatModel)

    fun showProfile(chat: ChatModel)

    fun initiateAudioCall(userId: Long)

    fun activeCallsBinding(): CallsBinding?

    fun swapScreenBinding(binding: CallsBinding)
}

/**
 * Dedicated keypad-first call history screen (`Screen.CALLS`) with All and
 * Missed tabs, cursor-paginated `SearchCallMessages`, one-key redial, and
 * Left-softkey row actions.
 *
 * Follows the `TabCycle` focus guard: tab switches happen only on explicit
 * actions (D-pad Left/Right, `*`/`#`, or click), never in an
 * `OnFocusChangeListener`.
 */
class CallsScreen(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val softkeyManager: () -> SoftkeyManager,
    private val host: CallsScreenHost,
    private val activeDialogCount: () -> Int = { 0 },
) {
    private companion object {
        const val PAGE_SIZE = 30
        const val PREFETCH_THRESHOLD = 4
    }

    var isOnlyMissedTab: Boolean = false
        private set

    private val binding: CallsBinding?
        get() = host.activeCallsBinding()
    private val rvCalls: RecyclerView?
        get() = binding?.rvCalls
    private val tabAll: TextView?
        get() = binding?.tabAll
    private val tabMissed: TextView?
        get() = binding?.tabMissed
    private val emptyLayout: View?
        get() = binding?.emptyLayout
    private val emptyTitle: TextView?
        get() = binding?.emptyTitle
    private val emptySubtitle: TextView?
        get() = binding?.emptySubtitle
    private val btnRetry: View?
        get() = binding?.btnRetry
    private val progressView: ProgressBar?
        get() = binding?.progressView
    private val adapter: CallLogAdapter?
        get() = binding?.adapter

    private var loadedEntries: List<CallLogEntry> = emptyList()
    private var loadError: ListLoadErrorReason? = null
    private var nextOffset: String = ""
    private var hasMorePages: Boolean = true
    private var isLoadingPage: Boolean = false
    private var requestGeneration: Int = 0
    private var focusedMessageId: Long? = null

    fun showCallsScreen(onlyMissed: Boolean = false) {
        host.navigateToCalls {
            renderCallsScreen(onlyMissed)
        }
    }

    fun renderCallsScreen(onlyMissed: Boolean = false) {
        val container = host.mainContainer()
        val view = LayoutInflater.from(activity).inflate(R.layout.view_calls, container, false)
        val callsBinding = CallsBinding(view)
        host.swapScreenBinding(callsBinding)
        host.setCurrentScreen(Screen.CALLS)
        isOnlyMissedTab = onlyMissed
        loadedEntries = emptyList()
        loadError = null
        nextOffset = ""
        hasMorePages = true
        isLoadingPage = false
        focusedMessageId = null

        telegramManager.clearMissedCallCount()

        // Explicit click only — focus listener updates softkeys and never switches tabs.
        callsBinding.tabAll?.setOnClickListener { switchTab(onlyMissed = false) }
        callsBinding.tabMissed?.setOnClickListener { switchTab(onlyMissed = true) }
        callsBinding.btnRetry?.setOnClickListener { loadCallsPage(reset = true) }
        val focusListener =
            View.OnFocusChangeListener { _, _ ->
                if (!isActiveCallOverlayFocused()) {
                    applySoftkeys()
                }
            }
        callsBinding.tabAll?.onFocusChangeListener = focusListener
        callsBinding.tabMissed?.onFocusChangeListener = focusListener
        callsBinding.btnRetry?.onFocusChangeListener = focusListener
        updateTabHighlight()

        val rv = callsBinding.rvCalls
        rv?.layoutManager = LinearLayoutManager(activity)
        rv?.itemAnimator = null
        val callAdapter =
            CallLogAdapter(
                onCallFocused = { entry ->
                    focusedMessageId = entry.messageId
                    applySoftkeys()
                },
                onCallFocusLost = {
                    applySoftkeys()
                },
                onCallSelected = { entry -> redialEntry(entry) },
            )
        callsBinding.adapter = callAdapter
        rv?.adapter = callAdapter

        rv?.addOnScrollListener(
            object : RecyclerView.OnScrollListener() {
                override fun onScrolled(
                    recyclerView: RecyclerView,
                    dx: Int,
                    dy: Int,
                ) {
                    if (dy <= 0) return
                    val lm = recyclerView.layoutManager as? LinearLayoutManager ?: return
                    val visible = lm.childCount
                    val total = lm.itemCount
                    val first = lm.findFirstVisibleItemPosition()
                    if (total > 0 && (visible + first) >= total - PREFETCH_THRESHOLD) {
                        loadNextPageIfNeeded()
                    }
                }
            },
        )

        applySoftkeys()
        loadCallsPage(reset = true)
    }

    fun applySoftkeys() {
        if (binding == null || isActiveCallOverlayFocused()) return
        val (centerLabel, onCenterAction) = resolveCenterSoftkey()
        softkeyManager().update(
            left = "Options",
            center = centerLabel,
            right = "Back",
            onLeft = { showFocusedCallOptions() },
            onCenter = onCenterAction,
            onRight = { host.showChatList() },
        )
    }

    private fun resolveCenterSoftkey(): Pair<String, (() -> Unit)?> {
        val focusedTab = focusedTabView()
        val isRetryState = loadError != null && loadedEntries.isEmpty()
        val retryFocused = btnRetry?.hasFocus() == true
        return when {
            retryFocused || (isRetryState && focusedTab == null) -> "Retry" to { loadCallsPage(reset = true) }
            focusedTab != null -> "Select" to { focusedTabView()?.performClick() }
            focusedCallEntry() != null -> "Call" to { redialFocusedCall() }
            else -> "" to null
        }
    }

    fun switchTab(onlyMissed: Boolean) {
        if (isOnlyMissedTab == onlyMissed && loadedEntries.isNotEmpty()) return
        val hadTabFocus = isTabFocused()
        isOnlyMissedTab = onlyMissed
        if (onlyMissed) {
            telegramManager.clearMissedCallCount()
        }
        loadedEntries = emptyList()
        loadError = null
        nextOffset = ""
        hasMorePages = true
        isLoadingPage = false
        focusedMessageId = null
        updateTabHighlight()
        if (hadTabFocus) {
            focusSelectedTab()
        }
        loadCallsPage(reset = true)
    }

    fun toggleTab() {
        switchTab(!isOnlyMissedTab)
    }

    fun handleKeyDown(keyCode: Int): Boolean =
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            -> {
                toggleTab()
                true
            }
            KeyEvent.KEYCODE_STAR,
            KeyEvent.KEYCODE_POUND,
            ->
                if (KeypadShortcutPolicy.isEnabled(activity)) {
                    toggleTab()
                    true
                } else {
                    false
                }
            KeyEvent.KEYCODE_DPAD_DOWN -> handleDpadDown()
            KeyEvent.KEYCODE_DPAD_UP -> handleDpadUp()
            else -> false
        }

    fun focusTopTarget() {
        focusSelectedTab()
        if (!isTabFocused()) {
            restoreFocusIfNeeded()
        }
    }

    fun restoreFocusIfNeeded() {
        val rv = rvCalls ?: return
        if (isTabFocused()) return
        val focused = activity.currentFocus ?: activity.window?.decorView?.findFocus()
        val hasRowFocus = focused?.let { rv.findContainingViewHolder(it) } != null
        val count = adapter?.itemCount ?: 0
        if (!hasRowFocus && count > 0) {
            val pos =
                focusedMessageId?.let { id ->
                    adapter?.getPositionForMessageId(id)?.takeIf { it in 0 until count }
                } ?: 0
            focusCallAt(pos)
        }
    }

    fun redialFocusedCall() {
        val entry = focusedOrTopCall()
        if (entry == null) {
            notify("No call selected", false)
            return
        }
        redialEntry(entry)
    }

    fun showFocusedCallOptions() {
        val entry = focusedOrTopCall()
        if (entry == null) {
            val emptyOptions =
                listOf(
                    MenuOption(1, UiText.resource(R.string.menu_calls_screen_new_call)) {
                        showNewCallContactPicker()
                    },
                    MenuOption(2, UiText.resource(R.string.menu_calls_screen_refresh_calls)) {
                        loadCallsPage(reset = true)
                    },
                )
            OptionsMenuDialog(activity, "Call Options", emptyOptions).show()
            return
        }
        val phoneNumber = telegramManager.getUserPhoneNumber(entry.userId)
        val dialerLabel =
            if (!phoneNumber.isNullOrBlank()) {
                "📞 Cellular Dialer ($phoneNumber)"
            } else {
                "📞 Cellular Dialer"
            }
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_calls_screen_telegram_call)) {
                    redialEntry(entry)
                },
                MenuOption(2, dialerLabel) {
                    launchCellularDialer(phoneNumber)
                },
                MenuOption(3, UiText.resource(R.string.menu_calls_screen_open_chat)) {
                    host.openConversation(resolveChatModel(entry))
                },
                MenuOption(4, UiText.resource(R.string.menu_calls_screen_view_profile)) {
                    host.showProfile(resolveChatModel(entry))
                },
                MenuOption(5, UiText.resource(R.string.menu_calls_screen_new_call)) {
                    showNewCallContactPicker()
                },
                MenuOption(6, UiText.resource(R.string.menu_calls_screen_delete_call), isDestructive = true) {
                    confirmDeleteCall(entry)
                },
                MenuOption(7, UiText.resource(R.string.menu_calls_screen_clear_call_history), isDestructive = true) {
                    confirmClearCallHistory()
                },
                MenuOption(8, UiText.resource(R.string.menu_calls_screen_refresh_calls)) {
                    loadCallsPage(reset = true)
                },
            )
        OptionsMenuDialog(activity, entry.peerName, options).show()
    }

    private fun showNewCallContactPicker() {
        telegramManager.loadContacts { contacts ->
            if (binding == null) return@loadContacts
            if (contacts.isEmpty()) {
                notify("No Telegram contacts available to call", true)
                return@loadContacts
            }
            val options =
                contacts.mapIndexed { idx, contact ->
                    val name = formatContactDisplayName(contact)
                    MenuOption(idx + 1, formatContactPickerLabel(contact, name), centerSoftkeyLabel = "Call") {
                        notify("Calling $name...", false)
                        host.initiateAudioCall(contact.userId)
                    }
                }
            OptionsMenuDialog(activity, "📞 New Call (${contacts.size})", options).show()
        }
    }

    private fun confirmDeleteCall(entry: CallLogEntry) {
        val spec = ChatDeletionPolicy.buildDeleteCallSpec(entry.peerName)
        DestructiveActionDialog(
            context = activity,
            spec = spec,
            onConfirm = { scope ->
                telegramManager.deleteCallMessage(entry.chatId, entry.messageId, scope.revoke) { success, err ->
                    if (success) {
                        removeDeletedCallEntry(entry.messageId)
                        notify("Call deleted", false)
                    } else {
                        notify(err ?: "Could not delete call", true)
                    }
                }
            },
            onCancel = { restoreFocusIfNeeded() },
        ).show()
    }

    private fun removeDeletedCallEntry(messageId: Long) {
        if (binding == null) return
        val removedIndex = loadedEntries.indexOfFirst { it.messageId == messageId }
        loadedEntries = loadedEntries.filterNot { it.messageId == messageId }
        if (loadedEntries.isEmpty()) {
            focusedMessageId = null
            adapter?.submitList(emptyList())
            updateEmptyState()
            return
        }
        val nextIndex = if (removedIndex >= 0) removedIndex.coerceAtMost(loadedEntries.lastIndex) else 0
        focusedMessageId = loadedEntries[nextIndex].messageId
        adapter?.submitList(loadedEntries) {
            if (!isOverlayOrDialogActive()) {
                focusCallAt(nextIndex)
            }
            applySoftkeys()
        }
        updateEmptyState()
    }

    private fun confirmClearCallHistory() {
        val spec = ChatDeletionPolicy.buildClearCallHistorySpec()
        DestructiveActionDialog(
            context = activity,
            spec = spec,
            onConfirm = { scope ->
                telegramManager.deleteAllCallMessages(scope.revoke) { success, err ->
                    if (success) {
                        telegramManager.clearMissedCallCount()
                        clearAllLoadedCalls()
                        notify("Call history cleared", false)
                    } else {
                        notify(err ?: "Could not clear call history", true)
                    }
                }
            },
            onCancel = { restoreFocusIfNeeded() },
        ).show()
    }

    private fun clearAllLoadedCalls() {
        if (binding == null) return
        requestGeneration += 1
        loadedEntries = emptyList()
        nextOffset = ""
        hasMorePages = false
        isLoadingPage = false
        focusedMessageId = null
        adapter?.submitList(emptyList())
        updateEmptyState()
    }

    internal fun focusedOrTopCall(): CallLogEntry? {
        val rv = rvCalls
        val currentAdapter = adapter ?: return null
        val focused = activity.currentFocus ?: activity.window?.decorView?.findFocus()
        val vh = if (rv != null && focused != null) rv.findContainingViewHolder(focused) else null
        val focusedEntry = vh?.adapterPosition?.let { currentAdapter.getItemAt(it) }
        val byId =
            focusedMessageId?.let { id ->
                val pos = currentAdapter.getPositionForMessageId(id)
                if (pos >= 0) currentAdapter.getItemAt(pos) else null
            }
        return focusedEntry ?: byId ?: currentAdapter.getItemAt(0)
    }

    private fun focusFirstCallOrRetry(total: Int) {
        if (total > 0) {
            focusCallAt(0)
        } else if (btnRetry?.visibility == View.VISIBLE) {
            btnRetry?.let { it.requestFocus() || it.requestFocusFromTouch() }
        }
    }

    private fun handleDpadDown(): Boolean {
        val total = adapter?.itemCount ?: 0
        if (isTabFocused()) {
            focusFirstCallOrRetry(total)
            return true
        }
        val rv = rvCalls ?: return false
        val focused = activity.currentFocus ?: activity.window?.decorView?.findFocus()
        val pos = focused?.let { rv.findContainingViewHolder(it) }?.adapterPosition ?: -1
        if (pos in 0 until (total - 1)) {
            if (pos + 1 >= total - PREFETCH_THRESHOLD) loadNextPageIfNeeded()
            focusCallAt(pos + 1)
            return true
        }
        if (pos >= total - 1 && total > 0) {
            loadNextPageIfNeeded()
            return true
        }
        if (total > 0) {
            focusCallAt(0)
            return true
        }
        return false
    }

    private fun handleDpadUp(): Boolean {
        if (isTabFocused()) return false
        if (btnRetry?.hasFocus() == true) {
            focusSelectedTab()
            return true
        }
        val rv = rvCalls ?: return false
        val focused = activity.currentFocus ?: activity.window?.decorView?.findFocus()
        val vh = focused?.let { rv.findContainingViewHolder(it) }
        val pos = vh?.adapterPosition ?: -1
        if (pos > 0) {
            focusCallAt(pos - 1)
            return true
        }
        if (pos == 0) {
            focusSelectedTab()
            return true
        }
        return false
    }

    private fun focusedTabView(): View? =
        when {
            tabAll?.hasFocus() == true -> tabAll
            tabMissed?.hasFocus() == true -> tabMissed
            else -> null
        }

    private fun isTabFocused(): Boolean = focusedTabView() != null

    private fun focusedCallEntry(): CallLogEntry? {
        val rv = rvCalls ?: return null
        if (rv.visibility != View.VISIBLE) return null
        val currentAdapter = adapter ?: return null
        val focused = activity.currentFocus ?: activity.window?.decorView?.findFocus() ?: return null
        val vh = rv.findContainingViewHolder(focused) ?: return null
        val pos = vh.adapterPosition
        if (pos == RecyclerView.NO_POSITION) return null
        return currentAdapter.getItemAt(pos)
    }

    private fun isActiveCallOverlayFocused(): Boolean =
        activity.findViewById<View>(R.id.layout_active_call_overlay)?.hasFocus() == true ||
            activity.findViewById<View>(R.id.layout_audio_mini_player)?.hasFocus() == true

    private fun hasOpenDialog(): Boolean = activeDialogCount() > 0

    private fun shouldAutoFocusFirstCall(reset: Boolean): Boolean = reset && loadedEntries.isNotEmpty() && !isTabFocused() && !isOverlayOrDialogActive()

    private fun isOverlayOrDialogActive(): Boolean = isActiveCallOverlayFocused() || hasOpenDialog()

    private fun focusSelectedTab() {
        val tab = if (isOnlyMissedTab) tabMissed else tabAll
        tab?.let { it.requestFocus() || it.requestFocusFromTouch() }
    }

    private fun updateTabHighlight() {
        AccessibilitySemantics.applyTabContainer(binding?.layoutTabs, 2)
        AccessibilitySemantics.applyTabSelection(tabAll, !isOnlyMissedTab)
        AccessibilitySemantics.applyTabSelection(tabMissed, isOnlyMissedTab)
        AccessibilitySemantics.applyTabRole(tabAll, selected = !isOnlyMissedTab, index = 0)
        AccessibilitySemantics.applyTabRole(tabMissed, selected = isOnlyMissedTab, index = 1)
    }

    private fun loadNextPageIfNeeded() {
        if (isLoadingPage || !hasMorePages || nextOffset.isBlank()) return
        loadCallsPage(reset = false)
    }

    private fun loadCallsPage(reset: Boolean) {
        if (!reset && (isLoadingPage || !hasMorePages)) return
        if (reset) {
            requestGeneration += 1
            loadError = null
        }
        val generation = requestGeneration
        isLoadingPage = true
        if (reset && loadedEntries.isEmpty()) {
            progressView?.visibility = View.VISIBLE
            emptyLayout?.visibility = View.GONE
            btnRetry?.visibility = View.GONE
        }

        val offsetToRequest = if (reset) "" else nextOffset
        telegramManager.searchCallMessages(
            offset = offsetToRequest,
            limit = PAGE_SIZE,
            onlyMissed = isOnlyMissedTab,
        ) { page, error ->
            if (generation != requestGeneration) return@searchCallMessages
            handlePageResult(page, error, reset)
        }
    }

    private fun handlePageResult(
        page: CallLogPage?,
        error: String?,
        reset: Boolean,
    ) {
        isLoadingPage = false
        progressView?.visibility = View.GONE
        if (binding == null) return

        if (page == null) {
            val reason = ListLoadErrorReason.fromErrorMessage(error)
            if (loadedEntries.isNotEmpty()) {
                notify("${reason.title}. ${reason.detail}", true)
                return
            }
            loadError = reason
            updateEmptyState()
            return
        }

        loadError = null
        loadedEntries =
            if (reset) {
                page.entries.distinctBy { it.messageId }
            } else {
                CallLogPagination.mergePage(loadedEntries, page.entries)
            }
        nextOffset = page.nextOffset
        hasMorePages = page.nextOffset.isNotBlank() && page.entries.isNotEmpty()

        adapter?.submitList(loadedEntries) {
            if (shouldAutoFocusFirstCall(reset)) {
                focusedMessageId = loadedEntries.first().messageId
                focusCallAt(0)
            }
            applySoftkeys()
        }
        updateEmptyState()
    }

    private fun updateEmptyState() {
        val isEmpty = loadedEntries.isEmpty()
        val errorReason = loadError
        emptyLayout?.visibility = if (isEmpty) View.VISIBLE else View.GONE
        rvCalls?.visibility = if (isEmpty) View.GONE else View.VISIBLE
        if (isEmpty && errorReason != null) {
            emptyTitle?.text = errorReason.title
            emptySubtitle?.text = errorReason.detail
            btnRetry?.visibility = View.VISIBLE
            // Keep tab focus when the user just switched tabs with D-pad
            // left/right; only auto-focus Retry when nothing tab-like holds
            // focus (initial render / dialog restore onto the empty state).
            if (!isOverlayOrDialogActive() && !isTabFocused()) {
                btnRetry?.let { it.requestFocus() || it.requestFocusFromTouch() }
            }
        } else {
            emptyTitle?.text = if (isOnlyMissedTab) "No missed calls" else "No calls yet"
            emptySubtitle?.setText(R.string.layout_view_calls_press_left_right_or_to)
            btnRetry?.visibility = View.GONE
            if (isEmpty && !isOverlayOrDialogActive()) {
                focusSelectedTab()
            }
        }
        applySoftkeys()
    }

    private fun focusCallAt(position: Int) {
        val rv = rvCalls ?: return
        val count = adapter?.itemCount ?: 0
        if (position !in 0 until count) return
        rv.scrollToPosition(position)
        val vh = rv.findViewHolderForAdapterPosition(position)
        if (vh != null) {
            vh.itemView.requestFocus() || vh.itemView.requestFocusFromTouch()
            return
        }
        rv.post {
            if (isOverlayOrDialogActive()) return@post
            val delayedVh = rv.findViewHolderForAdapterPosition(position)
            if (delayedVh != null) {
                delayedVh.itemView.requestFocus() || delayedVh.itemView.requestFocusFromTouch()
            }
        }
    }

    private fun redialEntry(entry: CallLogEntry) {
        notify("Calling ${entry.peerName}...", false)
        host.initiateAudioCall(entry.userId)
    }

    private fun launchCellularDialer(phoneNumber: String?) {
        val dialIntent =
            if (!phoneNumber.isNullOrBlank()) {
                Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phoneNumber"))
            } else {
                Intent(Intent.ACTION_DIAL)
            }
        try {
            activity.startActivity(dialIntent)
        } catch (e: Exception) {
            notify(
                com.teleflip.app.model.UserErrorFormatter.formatException(e, "Could not open phone dialer."),
                true,
            )
        }
    }

    private fun resolveChatModel(entry: CallLogEntry): ChatModel =
        telegramManager.chats.value.find { it.id == entry.chatId }
            ?: ChatModel(
                id = entry.chatId,
                title = entry.peerName,
                lastMessage = "",
                time = entry.timeLabel,
                unreadCount = 0,
                chatType = ChatType.DIRECT,
                avatarLetters = entry.avatarLetters,
                avatarPath = entry.avatarFilePath,
            )
}

private fun formatContactDisplayName(contact: ContactModel): String =
    "${contact.firstName} ${contact.lastName}".trim().ifBlank {
        contact.phoneNumber.ifBlank { "User #${contact.userId}" }
    }

private fun formatContactPickerLabel(
    contact: ContactModel,
    displayName: String,
): String {
    val statusIcon = if (contact.isOnline) "🟢" else "👤"
    val phoneSnippet = if (contact.phoneNumber.isNotBlank()) " (${contact.phoneNumber})" else ""
    return "$statusIcon $displayName$phoneSnippet"
}
