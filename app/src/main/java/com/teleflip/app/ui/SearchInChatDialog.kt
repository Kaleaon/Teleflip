package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine

class SearchInChatDialog(
    context: Context,
    private val chatTitle: String,
    private val timeoutMs: Long = KeypadInputEngine.readTimeoutMs(context),
    private val onSearch: (String) -> Unit,
) : BaseDialog(context) {
    private var etSearch: EditText? = null
    private var tvMode: TextView? = null
    private var tvError: TextView? = null
    private var keypadEngine: KeypadInputEngine? = null
    private var isSubmitted = false

    override fun getErrorTextView(): TextView? = tvError

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_search_in_chat)
        window?.setLayout(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        window?.setGravity(Gravity.CENTER)

        val tvTitle = findViewById<TextView>(R.id.tv_search_in_chat_title)
        tvTitle?.text = "🔍 Search in $chatTitle"

        val livInput = findViewById<LabeledInputView>(R.id.liv_search_in_chat_input)
        val input = livInput?.editText
        val modeIndicator = livInput?.modeView
        tvError = livInput?.errorView
        etSearch = input
        tvMode = modeIndicator

        modeIndicator?.visibility = View.VISIBLE

        if (input != null) {
            keypadEngine =
                KeypadInputEngine(
                    editText = input,
                    modeIndicator = modeIndicator,
                    timeoutMs = timeoutMs,
                    onSymbolRequested = {
                        SymbolsDialog(context) { sym -> keypadEngine?.insertSymbol(sym) }.show()
                    },
                )
            input.doAfterTextChanged {
                clearDialogError()
            }
        }

        setupSoftkeys(
            left = "Clear",
            center = "Search",
            right = "Cancel",
            onLeft = {
                clearInput()
            },
            onCenter = {
                executeSearch()
            },
            onRight = {
                keypadEngine?.commitCurrentChar()
                dismiss()
            },
        )

        input?.requestFocus()
    }

    private fun clearInput() {
        keypadEngine?.commitCurrentChar()
        etSearch?.setText("")
        clearDialogError()
        etSearch?.requestFocus()
    }

    private fun executeSearch() {
        if (isSubmitted) return
        keypadEngine?.commitCurrentChar()
        val query = etSearch?.text?.toString()?.trim().orEmpty()
        if (query.isEmpty()) {
            showDialogError("Enter a search keyword", etSearch)
            return
        }
        isSubmitted = true
        clearDialogError()
        dismiss()
        onSearch(query)
    }

    override fun dismiss() {
        keypadEngine?.commitCurrentChar()
        super.dismiss()
    }

    override fun onBackPressed() {
        keypadEngine?.commitCurrentChar()
        dismiss()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (softkeyManager?.handleKeyEvent(event.keyCode, event) == true) {
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_BACK) {
            onBackPressed()
            return true
        }
        if (handleKeypadInputEvent(event.keyCode, event)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (softkeyManager?.handleKeyEvent(keyCode, event) == true) {
            return true
        }
        if (isBackOrRightSoftKey(keyCode)) {
            keypadEngine?.commitCurrentChar()
            dismiss()
            return true
        }
        if (handleKeypadInputEvent(keyCode, event)) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun handleKeypadInputEvent(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        val input = etSearch ?: return false
        if (!input.hasFocus()) return false
        return keypadEngine?.handleKeyEvent(keyCode, event) == true
    }
}
