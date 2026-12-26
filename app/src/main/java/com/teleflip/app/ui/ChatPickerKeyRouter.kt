// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.view.KeyEvent
import com.teleflip.app.input.KeypadInputEngine

/**
 * Handles 5-way D-pad, 12-key multi-tap, and softkey routing for [ChatPickerDialog].
 */
internal class ChatPickerKeyRouter(
    private val dialog: ChatPickerDialog,
) {
    fun resolveKeypadEngine(
        event: KeyEvent,
        isKeypadKey: Boolean,
    ): KeypadInputEngine? {
        val engine = dialog.keypadEngine
        return when {
            engine == null -> null
            dialog.etSearchInput.hasFocus() -> engine
            !isKeypadKey -> null
            else -> {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    dialog.etSearchInput.requestFocus()
                }
                engine
            }
        }
    }

    fun handleKeyDown(
        keyCode: Int,
        event: KeyEvent,
        superCall: () -> Boolean,
    ): Boolean =
        when {
            SoftkeyUtils.isBackOrSoftRightKey(keyCode) -> {
                dialog.handleBackOrClear()
                true
            }
            SoftkeyUtils.isSoftLeftKey(keyCode) -> {
                dialog.handleConfirmPress()
                true
            }
            dialog.etSearchInput.hasFocus() -> handleInputFocusedKey(keyCode, event, superCall)
            else -> handleNonInputFocusedKey(keyCode, superCall)
        }

    private fun handleInputFocusedKey(
        keyCode: Int,
        event: KeyEvent,
        superCall: () -> Boolean,
    ): Boolean =
        when {
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ->
                handleInputHorizontalDpad(keyCode, event, superCall)
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> {
                dialog.keypadEngine?.commitCurrentChar()
                moveDownFromInput()
                true
            }
            SoftkeyUtils.isCenterKey(keyCode) -> {
                dialog.keypadEngine?.commitCurrentChar()
                if ((dialog.rvChats.adapter?.itemCount ?: 0) > 0) {
                    focusRowAt(0)
                    true
                } else {
                    superCall()
                }
            }
            else -> superCall()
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
        return if (canMove) {
            superCall()
        } else {
            keypad?.commitCurrentChar()
            dialog.cycleCategoryTab(if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1)
            true
        }
    }

    private fun moveDownFromInput() {
        if ((dialog.rvChats.adapter?.itemCount ?: 0) > 0) {
            focusRowAt(0)
        } else {
            dialog.focusActiveTab()
        }
    }

    private fun handleNonInputFocusedKey(
        keyCode: Int,
        superCall: () -> Boolean,
    ): Boolean =
        when {
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> {
                val delta = if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1
                dialog.cycleCategoryTab(delta)
                if (dialog.isTabView(dialog.focusedView())) {
                    dialog.focusActiveTab()
                }
                true
            }
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> {
                handleNonInputDpadDown()
                true
            }
            keyCode == KeyEvent.KEYCODE_DPAD_UP -> {
                handleNonInputDpadUp()
                true
            }
            SoftkeyUtils.isCenterKey(keyCode) && dialog.handleCenterPress() -> true
            else -> superCall()
        }

    private fun handleNonInputDpadDown() {
        val focused = dialog.focusedView()
        val total = dialog.rvChats.adapter?.itemCount ?: 0
        if (dialog.isTabView(focused)) {
            if (total > 0) focusRowAt(0)
            return
        }
        val vh = focused?.let { dialog.rvChats.findContainingViewHolder(it) }
        if (vh != null) {
            val pos = vh.bindingAdapterPosition
            if (pos in 0 until (total - 1)) {
                focusRowAt(pos + 1)
            }
        } else if (total > 0) {
            focusRowAt(0)
        }
    }

    private fun handleNonInputDpadUp() {
        val focused = dialog.focusedView()
        if (dialog.isTabView(focused)) {
            dialog.etSearchInput.requestFocus()
            return
        }
        val vh = focused?.let { dialog.rvChats.findContainingViewHolder(it) }
        val pos = vh?.bindingAdapterPosition ?: -1
        when {
            pos > 0 -> focusRowAt(pos - 1)
            pos == 0 -> dialog.focusActiveTab()
            else -> dialog.etSearchInput.requestFocus()
        }
    }

    fun focusRowAt(position: Int) {
        val total = dialog.rvChats.adapter?.itemCount ?: 0
        if (position !in 0 until total) return
        val existing = dialog.rvChats.findViewHolderForAdapterPosition(position)
        dialog.rvChats.scrollToPosition(position)
        if (existing != null) {
            existing.itemView.requestFocus()
        } else {
            dialog.rvChats.post {
                dialog.rvChats.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
            }
        }
    }
}
