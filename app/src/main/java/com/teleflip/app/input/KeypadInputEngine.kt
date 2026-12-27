package com.teleflip.app.input

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.widget.EditText
import android.widget.TextView
import com.teleflip.app.R

enum class InputMode(val label: String) {
    CAP_FIRST("Abc"),
    LOWER("abc"),
    UPPER("ABC"),
    NUMERIC("123"),
    ;

    fun next(): InputMode =
        when (this) {
            CAP_FIRST -> LOWER
            LOWER -> UPPER
            UPPER -> NUMERIC
            NUMERIC -> CAP_FIRST
        }
}

class KeypadInputEngine(
    private val editText: EditText,
    private val modeIndicator: TextView? = null,
    var timeoutMs: Long = readTimeoutMs(editText.context),
    private val onSymbolRequested: (() -> Unit)? = null,
    private val showModeIndicatorOnlyWhenFocused: Boolean = false,
    private val onCharCommitted: (() -> Unit)? = null,
) {
    var currentMode = InputMode.CAP_FIRST
        private set

    var isModeSwitchingEnabled: Boolean = true
        set(value) {
            field = value
            updateModeIndicatorVisibility()
        }
    var isSymbolPickerEnabled: Boolean = true
    var isPhonePlusEnabled: Boolean = false

    private val phoneZeroChars = listOf("0", "+")

    private val focusChangeListeners = mutableListOf<View.OnFocusChangeListener>()

    private var lastKeyCode = -1

    val hasPendingInput: Boolean
        get() = lastKeyCode != -1
    private var charIndex = 0
    private var lastKeyTime = 0L
    private var expectedSelection = -1
    private val handler = Handler(Looper.getMainLooper())
    private val commitRunnable = Runnable { commitCurrentChar(notifyCommitted = true) }

    private val keyMap =
        mapOf(
            KeyEvent.KEYCODE_1 to listOf(".", ",", "?", "!", "@", "-", "_", "/", ":", ";", "'", "\"", "+", "=", "1"),
            KeyEvent.KEYCODE_2 to listOf("a", "b", "c", "2"),
            KeyEvent.KEYCODE_3 to listOf("d", "e", "f", "3"),
            KeyEvent.KEYCODE_4 to listOf("g", "h", "i", "4"),
            KeyEvent.KEYCODE_5 to listOf("j", "k", "l", "5"),
            KeyEvent.KEYCODE_6 to listOf("m", "n", "o", "6"),
            KeyEvent.KEYCODE_7 to listOf("p", "q", "r", "s", "7"),
            KeyEvent.KEYCODE_8 to listOf("t", "u", "v", "8"),
            KeyEvent.KEYCODE_9 to listOf("w", "x", "y", "z", "9"),
            KeyEvent.KEYCODE_0 to listOf(" ", "0", "+"),
        )

    init {
        modeIndicator?.accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        when {
            isNumericOnlyInputType() -> currentMode = InputMode.NUMERIC
            isLowercaseDefaultInputType() -> currentMode = InputMode.LOWER
        }
        updateModeIndicator()

        val externalFocusListener = editText.onFocusChangeListener
        editText.onFocusChangeListener =
            View.OnFocusChangeListener { v, hasFocus ->
                if (hasFocus) {
                    updateModeIndicator(isFocused = true)
                } else {
                    commitCurrentChar()
                    if (showModeIndicatorOnlyWhenFocused) {
                        modeIndicator?.visibility = View.GONE
                    }
                }
                externalFocusListener?.onFocusChange(v, hasFocus)
                focusChangeListeners.toList().forEach { it.onFocusChange(v, hasFocus) }
            }

        editText.addOnAttachStateChangeListener(
            object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {}

                override fun onViewDetachedFromWindow(v: View) {
                    commitCurrentChar()
                }
            },
        )

        val externalAccessibilityDelegate =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                editText.accessibilityDelegate
            } else {
                null
            }
        editText.accessibilityDelegate =
            object : View.AccessibilityDelegate() {
                override fun sendAccessibilityEvent(
                    host: View,
                    eventType: Int,
                ) {
                    super.sendAccessibilityEvent(host, eventType)
                    externalAccessibilityDelegate?.sendAccessibilityEvent(host, eventType)
                    if (eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED) {
                        if (lastKeyCode != -1) {
                            val curStart = editText.selectionStart
                            val curEnd = editText.selectionEnd
                            if (curStart != expectedSelection || curEnd != curStart) {
                                commitCurrentChar()
                            }
                        }
                    }
                }
            }
    }

    fun setMode(mode: InputMode) {
        commitCurrentChar()
        currentMode = mode
        updateModeIndicator()
    }

    fun handleKeyEvent(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (dpadRightFallsThrough(keyCode)) {
            return false
        }

        commitIfSelectionDrifted()
        commitForDpadKey(keyCode, event)

        if (!isHandledKey(keyCode)) return false

        // Always consume ACTION_UP for our handled keys so system IME doesn't process them
        if (event.action == KeyEvent.ACTION_UP) {
            return true
        }

        if (event.action != KeyEvent.ACTION_DOWN) return false

        if (event.repeatCount > 0 && keyCode != KeyEvent.KEYCODE_DEL) {
            return true
        }

        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                commitCurrentChar(notifyCommitted = true)
                true
            }
            KeyEvent.KEYCODE_STAR -> {
                commitCurrentChar()
                if (isSymbolPickerEnabled) {
                    onSymbolRequested?.invoke()
                }
                true
            }
            KeyEvent.KEYCODE_POUND -> {
                commitCurrentChar()
                if (canSwitchMode()) {
                    currentMode = currentMode.next()
                    updateModeIndicator()
                }
                true
            }
            KeyEvent.KEYCODE_DEL -> handleDeleteKey()
            else -> handleDigitKey(keyCode)
        }
    }

    private fun isHandledKey(keyCode: Int): Boolean =
        when (keyCode) {
            KeyEvent.KEYCODE_STAR,
            KeyEvent.KEYCODE_POUND,
            KeyEvent.KEYCODE_DEL,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            -> true
            else -> keyCode in keyMap.keys
        }

    private fun commitIfSelectionDrifted() {
        if (lastKeyCode == -1) return
        val curStart = editText.selectionStart
        val curEnd = editText.selectionEnd
        if (curStart != expectedSelection || curEnd != curStart) {
            commitCurrentChar()
        }
    }

    private fun handleDeleteKey(): Boolean {
        commitCurrentChar()
        val start = editText.selectionStart
        val end = editText.selectionEnd
        if (start > 0 && start == end) {
            editText.text.delete(start - 1, start)
            editText.setSelection(start - 1)
            return true
        } else if (start != end) {
            editText.text.delete(Math.min(start, end), Math.max(start, end))
            editText.setSelection(Math.min(start, end))
            return true
        }
        return false
    }

    private fun handleDigitKey(keyCode: Int): Boolean {
        if (keyCode !in keyMap.keys) return false
        if (currentMode == InputMode.NUMERIC) {
            if (isPhonePlusEnabled && keyCode == KeyEvent.KEYCODE_0) {
                handleMultiTapKey(keyCode, phoneZeroChars)
                return true
            }
            commitCurrentChar()
            insertString(numericCharFor(keyCode))
            return true
        }
        val chars = keyMap[keyCode] ?: return false
        handleMultiTapKey(keyCode, chars)
        return true
    }

    private fun numericCharFor(keyCode: Int): String =
        when (keyCode) {
            KeyEvent.KEYCODE_0 -> "0"
            KeyEvent.KEYCODE_1 -> "1"
            KeyEvent.KEYCODE_2 -> "2"
            KeyEvent.KEYCODE_3 -> "3"
            KeyEvent.KEYCODE_4 -> "4"
            KeyEvent.KEYCODE_5 -> "5"
            KeyEvent.KEYCODE_6 -> "6"
            KeyEvent.KEYCODE_7 -> "7"
            KeyEvent.KEYCODE_8 -> "8"
            KeyEvent.KEYCODE_9 -> "9"
            else -> ""
        }

    private fun handleMultiTapKey(
        keyCode: Int,
        chars: List<String>,
    ) {
        val now = System.currentTimeMillis()
        handler.removeCallbacks(commitRunnable)

        if (keyCode == lastKeyCode && (now - lastKeyTime) < timeoutMs) {
            // Cycle to next character on same key
            charIndex = (charIndex + 1) % chars.size
            val rawChar = chars[charIndex]
            val formattedChar = formatChar(rawChar, isReplacement = true)
            replaceLastChar(formattedChar)
        } else {
            // New key pressed
            commitCurrentChar()
            lastKeyCode = keyCode
            charIndex = 0
            val rawChar = chars[0]
            val formattedChar = formatChar(rawChar, isReplacement = false)
            insertString(formattedChar)
        }

        lastKeyTime = now
        handler.postDelayed(commitRunnable, timeoutMs)
    }

    fun commitCurrentChar(notifyCommitted: Boolean = false) {
        val hadPending = lastKeyCode != -1
        lastKeyCode = -1
        charIndex = 0
        expectedSelection = -1
        handler.removeCallbacks(commitRunnable)
        if (notifyCommitted && hadPending) {
            onCharCommitted?.invoke()
        }
    }

    /** Commit any pending character, drop handler callbacks, and detach view listeners on screen exit. */
    fun release() {
        commitCurrentChar()
        handler.removeCallbacksAndMessages(null)
        focusChangeListeners.clear()
        editText.onFocusChangeListener = null
        editText.accessibilityDelegate = null
    }

    // D-Pad Right doubles as the multi-tap commit key, but only while a
    // multi-tap character is actually pending. With nothing pending it must
    // fall through untouched so the EditText can move the cursor right —
    // consuming it unconditionally made rightward cursor movement impossible
    // after navigating left.
    private fun dpadRightFallsThrough(keyCode: Int): Boolean = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && lastKeyCode == -1

    private fun commitForDpadKey(
        keyCode: Int,
        event: KeyEvent,
    ) {
        if (event.action != KeyEvent.ACTION_DOWN) return
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            -> commitCurrentChar()
        }
    }

    private fun isSentenceBoundary(
        text: CharSequence,
        targetIndex: Int,
    ): Boolean {
        if (targetIndex <= 0) return true
        var idx = targetIndex - 1
        while (idx >= 0 && text[idx] == ' ') {
            idx--
        }
        if (idx < 0) return true
        val c = text[idx]
        return c == '.' || c == '?' || c == '!' || c == '\n'
    }

    private fun formatChar(
        charStr: String,
        isReplacement: Boolean,
    ): String {
        return when (currentMode) {
            InputMode.UPPER -> charStr.uppercase()
            InputMode.LOWER -> charStr.lowercase()
            InputMode.CAP_FIRST -> {
                val rawStart = editText.selectionStart.coerceIn(0, editText.text.length)
                val targetIndex = if (isReplacement) rawStart - 1 else rawStart
                if (isSentenceBoundary(editText.text, targetIndex)) {
                    charStr.uppercase()
                } else {
                    charStr.lowercase()
                }
            }
            InputMode.NUMERIC -> charStr
        }
    }

    private fun insertString(str: String) {
        val len = editText.text.length
        val start = editText.selectionStart.coerceIn(0, len)
        val end = editText.selectionEnd.coerceIn(0, len)
        val selMin = Math.min(start, end)
        val selMax = Math.max(start, end)
        val newPos = selMin + str.length
        expectedSelection = newPos
        editText.text.replace(selMin, selMax, str, 0, str.length)
        editText.setSelection(newPos.coerceIn(0, editText.text.length))
    }

    private fun replaceLastChar(newChar: String) {
        val len = editText.text.length
        val pos = editText.selectionStart.coerceIn(0, len)
        if (pos > 0) {
            expectedSelection = pos
            editText.text.replace(pos - 1, pos, newChar)
            editText.setSelection(pos.coerceIn(0, editText.text.length))
        } else {
            insertString(newChar)
        }
    }

    /** Insert arbitrary text at the cursor (dictation), committing any pending multi-tap char first. */
    fun insertText(text: String) {
        commitCurrentChar()
        insertString(text)
    }

    fun insertSymbol(symbol: String) {
        insertText(symbol)
    }

    fun addOnFocusChangeListener(listener: View.OnFocusChangeListener) {
        if (!focusChangeListeners.contains(listener)) {
            focusChangeListeners.add(listener)
        }
    }

    fun removeOnFocusChangeListener(listener: View.OnFocusChangeListener) {
        focusChangeListeners.remove(listener)
    }

    private fun isNumericOnlyInputType(): Boolean {
        val inputClass = editText.inputType and InputType.TYPE_MASK_CLASS
        return inputClass == InputType.TYPE_CLASS_NUMBER || inputClass == InputType.TYPE_CLASS_PHONE
    }

    private fun isLowercaseDefaultInputType(): Boolean {
        val inputType = editText.inputType
        val inputClass = inputType and InputType.TYPE_MASK_CLASS
        if (inputClass != InputType.TYPE_CLASS_TEXT) return false
        return when (inputType and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_URI,
            -> true
            else -> false
        }
    }

    private fun canSwitchMode(): Boolean = isModeSwitchingEnabled && !isNumericOnlyInputType()

    private fun shouldShowModeIndicator(isFocused: Boolean = editText.hasFocus()): Boolean {
        return canSwitchMode() && (!showModeIndicatorOnlyWhenFocused || isFocused)
    }

    private fun updateModeIndicatorVisibility(isFocused: Boolean = editText.hasFocus()) {
        modeIndicator?.visibility = if (shouldShowModeIndicator(isFocused)) View.VISIBLE else View.GONE
    }

    private fun updateModeIndicator(isFocused: Boolean = editText.hasFocus()) {
        if (showModeIndicatorOnlyWhenFocused && !isFocused) {
            modeIndicator?.visibility = View.GONE
            return
        }
        updateModeIndicatorVisibility(isFocused)
        modeIndicator?.let { tv ->
            val labelText =
                tv.context?.getString(R.string.ui_keypadinputengine_text, currentMode.label)
                    ?: "[#] ${currentMode.label}"
            tv.text = labelText
        }
        if (canSwitchMode()) {
            modeIndicator?.contentDescription = "Input mode ${currentMode.label}"
        }
    }

    companion object {
        private const val PREFS_NAME = "teleflip_prefs"
        private const val KEY_KEYPAD_TIMEOUT_MS = "keypad_timeout_ms"
        const val DEFAULT_TIMEOUT_MS = 500L
        private val VALID_TIMEOUTS_MS = setOf(300L, DEFAULT_TIMEOUT_MS, 900L)

        fun readTimeoutMs(context: Context?): Long {
            val prefs =
                try {
                    context?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                } catch (_: Exception) {
                    null
                } ?: return DEFAULT_TIMEOUT_MS
            val raw =
                try {
                    prefs.getLong(KEY_KEYPAD_TIMEOUT_MS, DEFAULT_TIMEOUT_MS)
                } catch (_: Exception) {
                    try {
                        prefs.getInt(KEY_KEYPAD_TIMEOUT_MS, DEFAULT_TIMEOUT_MS.toInt()).toLong()
                    } catch (_: Exception) {
                        DEFAULT_TIMEOUT_MS
                    }
                }
            return if (raw in VALID_TIMEOUTS_MS) raw else DEFAULT_TIMEOUT_MS
        }
    }
}
