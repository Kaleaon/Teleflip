// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View

/**
 * Handles 5-way D-pad, 12-key multi-tap, and softkey routing for [SearchDialog].
 * Kept separate so [SearchDialog] stays concise and under Detekt complexity limits.
 */
internal class SearchDialogKeyRouter(
    private val dialog: SearchDialog,
) {
    private fun isKeypadCharKey(keyCode: Int): Boolean {
        return (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) ||
            keyCode == KeyEvent.KEYCODE_STAR ||
            keyCode == KeyEvent.KEYCODE_POUND ||
            keyCode == KeyEvent.KEYCODE_DEL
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
            handleNonInputFocusedKey(keyCode, event, superCall)
        }
    }

    private fun handleInputFocusedKey(
        keyCode: Int,
        event: KeyEvent,
        superCall: () -> Boolean,
    ): Boolean {
        val keypad = dialog.keypadEngine
        if (isKeypadCharKey(keyCode) && keypad?.handleKeyEvent(keyCode, event) == true) {
            return true
        }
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
        val count = dialog.rvResults.adapter?.itemCount ?: 0
        if (count > 0) {
            focusResultAt(0)
        } else {
            dialog.focusActiveTab()
        }
    }

    private fun handleNonInputFocusedKey(
        keyCode: Int,
        event: KeyEvent,
        superCall: () -> Boolean,
    ): Boolean {
        if (isKeypadCharKey(keyCode)) {
            dialog.etSearchInput.requestFocus()
            if (dialog.keypadEngine?.handleKeyEvent(keyCode, event) == true) {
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
            val filters = dialog.visibleFilterViews()
            val idx = filters.indexOf(focused)
            if (idx >= 0 && filters.isNotEmpty()) {
                filters[(idx + delta + filters.size) % filters.size].requestFocus()
            }
            return true
        }
        if (!dialog.isChatScoped) {
            cycleGlobalTab(delta)
            if (dialog.isTabView(dialog.currentFocus)) {
                dialog.focusActiveTab()
            }
        }
        return true
    }

    private fun handleNonInputDpadDown() {
        val focused = dialog.currentFocus
        val filters = dialog.visibleFilterViews()
        val total = dialog.rvResults.adapter?.itemCount ?: 0
        when {
            dialog.isTabView(focused) && dialog.currentTab == SearchDialog.SearchTab.MESSAGES && filters.isNotEmpty() ->
                filters.first().requestFocus()
            dialog.isTabView(focused) || dialog.isFilterView(focused) -> if (total > 0) focusResultAt(0)
            else -> moveDownInResults(focused, total)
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
        val existing = dialog.rvResults.findViewHolderForAdapterPosition(position)
        if (existing != null) {
            dialog.rvResults.scrollToPosition(position)
            existing.itemView.requestFocus()
        } else {
            dialog.rvResults.scrollToPosition(position)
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
            else -> moveUpInResults(focused)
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
        } else {
            val filters = dialog.visibleFilterViews()
            if (filters.isNotEmpty()) {
                filters.first().requestFocus()
            } else {
                dialog.focusActiveTab()
            }
        }
    }
}
