package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine

class NewChatDialog(
    context: Context,
    private val timeoutMs: Long = 500L,
    private val onStartChatByQuery: (String) -> Unit,
    private val onOpenSavedMessages: () -> Unit,
    private val onCreateGroup: (String) -> Unit,
    private val onCreateChannel: (String) -> Unit,
    private val onStartSecretChat: (String) -> Unit = {},
) : BaseDialog(context) {
    private var etInput: EditText? = null
    private var btnDirect: Button? = null
    private var keypadEngine: KeypadInputEngine? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_new_chat)
        setupSoftkeys(
            left = "Clear",
            center = "Select",
            right = "Back",
            onLeft = {
                keypadEngine?.commitCurrentChar()
                etInput?.setText("")
            },
            onCenter = {
                handleCenterAction()
            },
            onRight = {
                keypadEngine?.commitCurrentChar()
                dismiss()
            },
        )

        val livInput = findViewById<LabeledInputView>(R.id.liv_new_chat_input)
        val input = livInput?.editText
        val tvMode = livInput?.modeView
        val btnDirect = findViewById<Button>(R.id.btn_start_direct_chat)
        val btnSaved = findViewById<Button>(R.id.btn_open_saved_messages)
        val btnGroup = findViewById<Button>(R.id.btn_create_group)
        val btnChannel = findViewById<Button>(R.id.btn_create_channel)
        val btnSecret = findViewById<Button>(R.id.btn_start_secret_chat)
        val btnCancel = findViewById<Button>(R.id.btn_cancel_new_chat)

        val softkeyBar = findViewById<View>(R.id.softkey_bar)
        val tvLeft = findViewById<TextView>(R.id.tv_softkey_left)
        val tvCenter = findViewById<TextView>(R.id.tv_softkey_center)
        val tvRight = findViewById<TextView>(R.id.tv_softkey_right)

        if (tvLeft != null && tvCenter != null && tvRight != null) {
            softkeyManager = SoftkeyManager(softkeyBar, tvLeft, tvCenter, tvRight)
        }

        etInput = input
        this.btnDirect = btnDirect

        if (input != null) {
            keypadEngine =
                KeypadInputEngine(
                    editText = input,
                    modeIndicator = tvMode,
                    timeoutMs = timeoutMs,
                    onSymbolRequested = {
                        SymbolsDialog(context) { sym -> keypadEngine?.insertSymbol(sym) }.show()
                    },
                )
        }

        btnDirect?.setOnClickListener {
            keypadEngine?.commitCurrentChar()
            val query = input?.text?.toString()?.trim().orEmpty()
            dismiss()
            onStartChatByQuery(query)
        }

        btnSaved?.setOnClickListener {
            keypadEngine?.commitCurrentChar()
            dismiss()
            onOpenSavedMessages()
        }

        btnGroup?.setOnClickListener {
            keypadEngine?.commitCurrentChar()
            val title = input?.text?.toString()?.trim().orEmpty()
            dismiss()
            onCreateGroup(title)
        }

        btnChannel?.setOnClickListener {
            keypadEngine?.commitCurrentChar()
            val title = input?.text?.toString()?.trim().orEmpty()
            dismiss()
            onCreateChannel(title)
        }

        btnSecret?.setOnClickListener {
            keypadEngine?.commitCurrentChar()
            val query = input?.text?.toString()?.trim().orEmpty()
            dismiss()
            onStartSecretChat(query)
        }

        btnCancel?.setOnClickListener {
            keypadEngine?.commitCurrentChar()
            dismiss()
        }

        val focusListener = View.OnFocusChangeListener { _, _ -> updateSoftkeys() }
        livInput?.addOnFocusChangeListener(focusListener)
        btnDirect?.onFocusChangeListener = focusListener
        btnSaved?.onFocusChangeListener = focusListener
        btnGroup?.onFocusChangeListener = focusListener
        btnChannel?.onFocusChangeListener = focusListener
        btnSecret?.onFocusChangeListener = focusListener
        btnCancel?.onFocusChangeListener = focusListener

        input?.doAfterTextChanged {
            updateSoftkeys()
        }

        btnDirect?.requestFocus()
        updateSoftkeys()
    }

    private fun handleCenterAction() {
        val focused = window?.decorView?.findFocus() ?: currentFocus
        if (focused is Button) {
            focused.performClick()
        } else {
            btnDirect?.performClick()
        }
    }

    private fun updateSoftkeys() {
        val input = etInput
        if (input?.hasFocus() == true) {
            softkeyManager?.update(
                left = "Clear",
                center = "Start",
                right = "Back",
                onLeft = {
                    keypadEngine?.commitCurrentChar()
                    input.setText("")
                },
                onCenter = {
                    btnDirect?.performClick()
                },
                onRight = {
                    keypadEngine?.commitCurrentChar()
                    dismiss()
                },
            )
        } else {
            val hasText = !input?.text.isNullOrEmpty()
            softkeyManager?.update(
                left = if (hasText) "Clear Input" else "",
                center = "Select",
                right = "Back",
                onLeft = {
                    if (hasText) {
                        keypadEngine?.commitCurrentChar()
                        input?.setText("")
                    }
                },
                onCenter = {
                    handleCenterAction()
                },
                onRight = {
                    keypadEngine?.commitCurrentChar()
                    dismiss()
                },
            )
        }
    }

    override fun dismiss() {
        keypadEngine?.commitCurrentChar()
        super.dismiss()
    }

    override fun onBackPressed() {
        keypadEngine?.commitCurrentChar()
        dismiss()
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

        if (SoftkeyUtils.isSoftLeftKey(keyCode)) {
            keypadEngine?.commitCurrentChar()
            etInput?.setText("")
            return true
        }

        if (SoftkeyUtils.isCenterKey(keyCode) || keyCode == KeyEvent.KEYCODE_CALL) {
            handleCenterAction()
            return true
        }
        val input = etInput
        val isInputKey =
            (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) ||
                keyCode == KeyEvent.KEYCODE_STAR ||
                keyCode == KeyEvent.KEYCODE_POUND ||
                keyCode == KeyEvent.KEYCODE_DEL

        if (input?.hasFocus() == true && isInputKey) {
            if (keypadEngine?.handleKeyEvent(keyCode, event) == true) {
                return true
            }
        } else if (input?.hasFocus() != true && keyCode in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_5) {
            keypadEngine?.commitCurrentChar()
            val query = input?.text?.toString()?.trim().orEmpty()
            dismiss()
            when (keyCode) {
                KeyEvent.KEYCODE_1 -> onStartChatByQuery(query)
                KeyEvent.KEYCODE_2 -> onOpenSavedMessages()
                KeyEvent.KEYCODE_3 -> onCreateGroup(query)
                KeyEvent.KEYCODE_4 -> onCreateChannel(query)
                KeyEvent.KEYCODE_5 -> onStartSecretChat(query)
            }
            return true
        }

        return super.onKeyDown(keyCode, event)
    }
}
