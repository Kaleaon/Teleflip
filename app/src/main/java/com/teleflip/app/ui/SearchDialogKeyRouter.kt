// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.input.KeypadShortcutPolicy

/**
 * Handles 5-way D-pad, 12-key multi-tap, and softkey routing for [SearchDialog].
 * Kept separate so [SearchDialog] stays concise and under Detekt complexity limits.
 */
internal class SearchDialogKeyRouter(
    private val dialog: SearchDialog,
) {
    internal enum class TabSwitchFocusTarget {
        NONE,
        INPUT,
        ACTIVE_TAB,
    }

    private data class PendingPaginationRetry(
        val requestId: Long,
        val previousCount: Int,
        val parkedOnInput: Boolean,
    )

    private var pendingInlineRetrySequence: Long? = null
    private var pendingPaginationRetry: PendingPaginationRetry? = null

    fun resolveKeypadEngine(
        event: KeyEvent,
        isKeypadKey: Boolean,
    ): KeypadInputEngine? {
        val engine = dialog.keypadEngine
        val shortcutsEnabled = KeypadShortcutPolicy.isEnabled(dialog.context)
        return when {
            engine == null -> null
            dialog.etSearchInput.hasFocus() -> engine
            !shortcutsEnabled -> null
            isResultShortcutKey(event.keyCode) && isFocusInsideResults() -> null
            !isKeypadKey -> null
            else -> {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    dialog.etSearchInput.requestFocus()
                }
                engine
            }
        }
    }

    private fun isResultShortcutKey(keyCode: Int): Boolean = keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9

    private fun isFocusInsideResults(): Boolean = isViewInsideResults(dialog.currentFocus)

    private fun isViewInsideResults(view: View?): Boolean = view != null && dialog.rvResults.findContainingItemView(view) != null

    fun prepareForSearchStart() {
        val focused = dialog.currentFocus
        if (dialog.recentsHelper.isRecentControlView(focused) || dialog.errorHelper.isActionableErrorView(focused)) {
            dialog.etSearchInput.requestFocus()
        }
    }

    fun captureTabSwitchFocusTarget(prevFocused: View?): TabSwitchFocusTarget =
        when {
            prevFocused == null -> TabSwitchFocusTarget.NONE
            prevFocused == dialog.etSearchInput -> TabSwitchFocusTarget.INPUT
            dialog.isTabView(prevFocused) || isViewInsideResults(prevFocused) -> TabSwitchFocusTarget.ACTIVE_TAB
            dialog.isFilterView(prevFocused) || dialog.recentsHelper.isRecentControlView(prevFocused) -> TabSwitchFocusTarget.ACTIVE_TAB
            dialog.errorHelper.isActionableErrorView(prevFocused) -> TabSwitchFocusTarget.ACTIVE_TAB
            else -> TabSwitchFocusTarget.NONE
        }

    fun restoreTabSwitchFocus(target: TabSwitchFocusTarget) {
        when (target) {
            TabSwitchFocusTarget.NONE -> Unit
            TabSwitchFocusTarget.INPUT -> dialog.etSearchInput.requestFocus()
            TabSwitchFocusTarget.ACTIVE_TAB -> {
                if (dialog.isChatScoped) {
                    dialog.etSearchInput.requestFocus()
                } else {
                    dialog.focusActiveTab()
                }
            }
        }
    }

    fun onInlineRetryTriggered(nextSequence: Long) {
        pendingInlineRetrySequence = nextSequence
        if (dialog.errorHelper.isActionableErrorView(dialog.currentFocus)) {
            dialog.etSearchInput.requestFocus()
        }
    }

    fun restoreFocusAfterSearchResults(
        focusedBefore: View?,
        requestId: Long,
    ) {
        val isInlineRetry = pendingInlineRetrySequence == requestId
        if (isInlineRetry) {
            pendingInlineRetrySequence = null
        }
        val canFocusRetryResult =
            focusedBefore == null ||
                focusedBefore == dialog.etSearchInput ||
                dialog.errorHelper.isActionableErrorView(focusedBefore)
        if (isInlineRetry && canFocusRetryResult) {
            if ((dialog.rvResults.adapter?.itemCount ?: 0) > 0) {
                focusResultAt(0)
            } else {
                dialog.etSearchInput.requestFocus()
            }
            return
        }
        if (focusedBefore == dialog.etSearchInput) {
            dialog.etSearchInput.requestFocus()
        } else if (dialog.isTabView(focusedBefore) || dialog.isFilterView(focusedBefore)) {
            focusedBefore?.requestFocus()
        }
    }

    fun prepareForPaginationRetry(requestId: Long) {
        if (!isRetryFooterFocused()) {
            pendingPaginationRetry = null
            return
        }
        val previousCount = dialog.messageSearchAdapter?.resultCount ?: 0
        if (previousCount > 0) {
            focusResultAt(previousCount - 1)
            pendingPaginationRetry = PendingPaginationRetry(requestId, previousCount, parkedOnInput = false)
        } else {
            dialog.etSearchInput.requestFocus()
            pendingPaginationRetry = PendingPaginationRetry(requestId, 0, parkedOnInput = true)
        }
    }

    fun clearPendingPaginationRetry() {
        pendingPaginationRetry = null
    }

    fun restoreFocusAfterPagination(
        requestId: Long,
        appendedItems: Boolean,
        retryFooterVisible: Boolean,
    ) {
        val pending = pendingPaginationRetry ?: return
        pendingPaginationRetry = null
        if (pending.requestId != requestId || hasUserNavigatedAwayFromPagination(pending)) return
        when {
            appendedItems || retryFooterVisible -> focusResultAt(pending.previousCount)
            pending.previousCount > 0 -> focusResultAt(pending.previousCount - 1)
            else -> dialog.etSearchInput.requestFocus()
        }
    }

    private fun isRetryFooterFocused(): Boolean {
        val focused = dialog.currentFocus ?: return false
        val itemView = dialog.rvResults.findContainingItemView(focused) ?: return false
        val pos = dialog.rvResults.getChildAdapterPosition(itemView)
        return pos != RecyclerView.NO_POSITION && dialog.messageSearchAdapter?.isRetryFooterPosition(pos) == true
    }

    private fun hasUserNavigatedAwayFromPagination(pending: PendingPaginationRetry): Boolean {
        val focused = dialog.currentFocus ?: return false
        val movedToHeader =
            dialog.isTabView(focused) ||
                dialog.isFilterView(focused) ||
                dialog.recentsHelper.isRecentControlView(focused)
        val movedToInput = !pending.parkedOnInput && focused == dialog.etSearchInput
        return movedToHeader || movedToInput || dialog.errorHelper.isActionableErrorView(focused)
    }

    fun handleKeyDown(
        keyCode: Int,
        event: KeyEvent,
        superCall: () -> Boolean,
    ): Boolean {
        if (SoftkeyUtils.isBackOrSoftRightKey(keyCode)) {
            dialog.keypadEngine?.commitCurrentChar()
            dialog.dismiss()
            return true
        }
        if (SoftkeyUtils.isSoftLeftKey(keyCode)) {
            dialog.handleClearPress()
            return true
        }
        return if (dialog.etSearchInput.hasFocus()) {
            handleInputFocusedKey(keyCode, event, superCall)
        } else {
            handleNonInputFocusedKey(keyCode, superCall)
        }
    }

    private fun handleInputFocusedKey(
        keyCode: Int,
        event: KeyEvent,
        superCall: () -> Boolean,
    ): Boolean {
        val keypad = dialog.keypadEngine
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            return handleInputHorizontalDpad(keyCode, event, superCall)
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            keypad?.commitCurrentChar()
            moveFocusDownFromInput()
            return true
        }
        if (SoftkeyUtils.isCenterKey(keyCode)) {
            keypad?.commitCurrentChar()
            if (dialog.errorHelper.isRetryButtonVisible()) {
                dialog.errorHelper.btnSearchRetry.performClick()
                return true
            }
            if ((dialog.rvResults.adapter?.itemCount ?: 0) > 0) {
                focusResultAt(0)
                return true
            }
        }
        return superCall()
    }

    private fun handleInputHorizontalDpad(
        keyCode: Int,
        event: KeyEvent,
        superCall: () -> Boolean,
    ): Boolean {
        val keypad = dialog.keypadEngine
        if (keypad?.hasPendingInput == true) {
            keypad.handleKeyEvent(keyCode, event)
            return true
        }
        val selStart = dialog.etSearchInput.selectionStart
        val selEnd = dialog.etSearchInput.selectionEnd
        val textLen = dialog.etSearchInput.text?.length ?: 0
        val canMove =
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                selStart > 0 || selEnd > 0
            } else {
                selStart < textLen || selEnd < textLen
            }
        if (canMove) {
            return superCall()
        }
        keypad?.commitCurrentChar()
        if (!dialog.isChatScoped) {
            cycleGlobalTab(if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1)
        }
        return true
    }

    private fun moveFocusDownFromInput() {
        val filters = dialog.visibleFilterViews()
        if ((dialog.isChatScoped || dialog.currentTab == SearchDialog.SearchTab.MESSAGES) && filters.isNotEmpty()) {
            filters.first().requestFocus()
            return
        }
        val recentQueries = dialog.recentsHelper.visibleChipViews()
        if (recentQueries.isNotEmpty()) {
            recentQueries.first().requestFocus()
            return
        }
        if (dialog.recentsHelper.isClearRecentChatsVisible()) {
            dialog.recentsHelper.btnClearRecentChats.requestFocus()
            return
        }
        if (focusContentStart()) return
        if (!dialog.isChatScoped) {
            dialog.focusActiveTab()
        }
    }

    private fun focusContentStart(): Boolean {
        val count = dialog.rvResults.adapter?.itemCount ?: 0
        return when {
            dialog.errorHelper.isPartialBannerVisible() -> {
                dialog.errorHelper.bannerPartialError.requestFocus()
                true
            }
            dialog.errorHelper.isRetryButtonVisible() -> {
                dialog.errorHelper.btnSearchRetry.requestFocus()
                true
            }
            count > 0 -> {
                focusResultAt(0)
                true
            }
            else -> false
        }
    }

    private fun handleNonInputFocusedKey(
        keyCode: Int,
        superCall: () -> Boolean,
    ): Boolean {
        if (KeypadShortcutPolicy.isEnabled(dialog.context) && isResultShortcutKey(keyCode) && isFocusInsideResults()) {
            val index = keyCode - KeyEvent.KEYCODE_1
            if (dialog.openResultAt(index)) {
                return true
            }
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            return handleNonInputHorizontalDpad(if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1)
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            handleNonInputDpadDown()
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            handleNonInputDpadUp()
            return true
        }
        if (SoftkeyUtils.isCenterKey(keyCode) && dialog.handleCenterPress()) {
            return true
        }
        return superCall()
    }

    private fun handleNonInputHorizontalDpad(delta: Int): Boolean {
        val focused = dialog.currentFocus
        if (dialog.isFilterView(focused)) {
            moveWithinRow(dialog.visibleFilterViews(), focused, delta)
            return true
        }
        if (dialog.recentsHelper.isChipView(focused) || dialog.recentsHelper.isClearQueriesButton(focused)) {
            moveWithinRow(dialog.recentsHelper.visibleQueryRowFocusables(), focused, delta)
            return true
        }
        if (!dialog.isChatScoped) {
            cycleGlobalTab(delta)
        }
        return true
    }

    private fun moveWithinRow(
        views: List<View>,
        focused: View?,
        delta: Int,
    ) {
        val idx = views.indexOf(focused)
        if (idx >= 0 && views.isNotEmpty()) {
            views[(idx + delta + views.size) % views.size].requestFocus()
        }
    }

    private fun handleNonInputDpadDown() {
        val focused = dialog.currentFocus
        val total = dialog.rvResults.adapter?.itemCount ?: 0
        when {
            dialog.isTabView(focused) -> moveDownFromTab()
            dialog.isFilterView(focused) -> focusContentStart()
            dialog.recentsHelper.isChipView(focused) || dialog.recentsHelper.isClearQueriesButton(focused) -> {
                if (dialog.recentsHelper.isClearRecentChatsVisible()) {
                    dialog.recentsHelper.btnClearRecentChats.requestFocus()
                } else {
                    focusContentStart()
                }
            }
            dialog.recentsHelper.isClearChatsButton(focused) -> focusContentStart()
            dialog.errorHelper.isPartialBannerView(focused) -> moveDownFromBanner(total)
            dialog.errorHelper.isRetryButtonView(focused) -> Unit
            else -> moveDownInResults(focused, total)
        }
    }

    private fun moveDownFromTab() {
        val filters = dialog.visibleFilterViews()
        val recentQueries = dialog.recentsHelper.visibleChipViews()
        when {
            dialog.currentTab == SearchDialog.SearchTab.MESSAGES && filters.isNotEmpty() ->
                filters.first().requestFocus()
            recentQueries.isNotEmpty() ->
                recentQueries.first().requestFocus()
            dialog.recentsHelper.isClearRecentChatsVisible() ->
                dialog.recentsHelper.btnClearRecentChats.requestFocus()
            else -> focusContentStart()
        }
    }

    private fun moveDownFromBanner(total: Int) {
        if (total > 0) {
            focusResultAt(0)
        } else if (dialog.errorHelper.isRetryButtonVisible()) {
            dialog.errorHelper.btnSearchRetry.requestFocus()
        }
    }

    private fun moveDownInResults(
        focused: View?,
        total: Int,
    ) {
        val vh = focused?.let { dialog.rvResults.findContainingViewHolder(it) }
        if (vh != null) {
            val pos = vh.bindingAdapterPosition
            if (pos in 0 until (total - 1)) {
                val nextPos = pos + 1
                if (dialog.currentTab == SearchDialog.SearchTab.MESSAGES && nextPos >= total - 3) {
                    dialog.loadMoreMessageResults()
                }
                focusResultAt(nextPos)
            }
        } else if (total > 0) {
            focusResultAt(0)
        }
    }

    fun focusResultAt(position: Int) {
        val total = dialog.rvResults.adapter?.itemCount ?: 0
        if (position !in 0 until total) return
        dialog.rvResults.scrollToPosition(position)
        val existing = dialog.rvResults.findViewHolderForAdapterPosition(position)
        if (existing == null || !existing.itemView.requestFocus()) {
            dialog.rvResults.post {
                dialog.rvResults.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
            }
        }
    }

    private fun cycleGlobalTab(delta: Int) {
        val tabs = SearchDialog.SearchTab.values()
        val nextIndex = (dialog.currentTab.ordinal + delta + tabs.size) % tabs.size
        dialog.selectTab(tabs[nextIndex])
    }

    private fun handleNonInputDpadUp() {
        val focused = dialog.currentFocus
        when {
            dialog.isTabView(focused) -> dialog.etSearchInput.requestFocus()
            dialog.isFilterView(focused) -> if (dialog.isChatScoped) dialog.etSearchInput.requestFocus() else dialog.focusActiveTab()
            dialog.recentsHelper.isChipView(focused) || dialog.recentsHelper.isClearQueriesButton(focused) -> dialog.focusActiveTab()
            dialog.recentsHelper.isClearChatsButton(focused) -> {
                val recentQueries = dialog.recentsHelper.visibleChipViews()
                if (recentQueries.isNotEmpty()) {
                    recentQueries.first().requestFocus()
                } else {
                    dialog.focusActiveTab()
                }
            }
            dialog.errorHelper.isActionableErrorView(focused) -> focusHeaderAboveContent()
            else -> moveUpInResults(focused)
        }
    }

    private fun focusHeaderAboveContent() {
        val filters = dialog.visibleFilterViews()
        val recentQueries = dialog.recentsHelper.visibleChipViews()
        when {
            filters.isNotEmpty() -> filters.first().requestFocus()
            dialog.recentsHelper.isClearRecentChatsVisible() -> dialog.recentsHelper.btnClearRecentChats.requestFocus()
            recentQueries.isNotEmpty() -> recentQueries.first().requestFocus()
            dialog.isChatScoped -> dialog.etSearchInput.requestFocus()
            else -> dialog.focusActiveTab()
        }
    }

    private fun moveUpInResults(focused: View?) {
        val vh = focused?.let { dialog.rvResults.findContainingViewHolder(it) }
        if (vh == null) {
            dialog.etSearchInput.requestFocus()
            return
        }
        val pos = vh.bindingAdapterPosition
        if (pos > 0) {
            focusResultAt(pos - 1)
        } else if (dialog.errorHelper.isPartialBannerVisible()) {
            dialog.errorHelper.bannerPartialError.requestFocus()
        } else {
            focusHeaderAboveContent()
        }
    }
}
