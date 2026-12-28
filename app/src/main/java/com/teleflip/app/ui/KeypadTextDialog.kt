package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.browser.KeypadInputType
import com.teleflip.app.input.InputMode
import com.teleflip.app.input.KeypadInputEngine

/** A reusable small-screen form: T9 input, LSK submit, OK, and RSK cancel. */
@Suppress("LongParameterList")
class KeypadTextDialog(
    context: Context,
    private val title: String,
    private val initial: String = "",
    private val secret: Boolean = false,
    private val timeoutMs: Long = KeypadInputEngine.readTimeoutMs(context),
    private val submitLabel: String = "OK",
    private val numeric: Boolean = false,
    private val hint: String = "",
    private val numericProfile: KeypadInputType? = null,
    private val initialMode: InputMode? = null,
    private val multiline: Boolean = false,
    private val autofillPurpose: AutofillPurpose? = null,
    private val onCancel: (() -> Unit)? = null,
    private val onSubmit: (String) -> Unit,
) : BaseDialog(context) {
    private val effectiveInputType: KeypadInputType
        get() = numericProfile ?: if (numeric) KeypadInputType.INTEGER else KeypadInputType.TEXT

    private val isNumericMode: Boolean
        get() = effectiveInputType != KeypadInputType.TEXT
    private lateinit var livInput: LabeledInputView
    private lateinit var input: EditText
    private lateinit var btnSubmit: Button
    private lateinit var btnCancel: Button
    private lateinit var tvHint: TextView
    internal var engine: KeypadInputEngine? = null
        private set
    private var completed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_keypad_text)

        findViewById<SectionHeaderView>(R.id.tv_keypad_text_title).text = title
        livInput = findViewById(R.id.liv_keypad_text_input)
        input = livInput.editText
        btnSubmit = findViewById(R.id.btn_keypad_text_submit)
        btnCancel = findViewById(R.id.btn_keypad_text_cancel)
        tvHint = findViewById(R.id.tv_keypad_text_hint)

        configureInput()
        btnSubmit.text = submitLabel
        btnSubmit.setOnClickListener { submit() }
        btnCancel.setOnClickListener { dismiss() }

        configureFocusNavigation()
        configureEngine()

        input.requestFocus()
        updateSoftkeys()
    }

    private fun configureInput() {
        val density = context.resources.displayMetrics.density
        val minFieldHeight = (MIN_INPUT_HEIGHT_DP * density).toInt()
        val verticalPad = (INPUT_VERTICAL_PADDING_DP * density).toInt()

        livInput.labelText =
            when {
                effectiveInputType == KeypadInputType.PHONE -> "Phone"
                isNumericMode -> "Number"
                secret -> "Password"
                else -> "Text"
            }

        input.layoutParams =
            input.layoutParams.apply {
                height = ViewGroup.LayoutParams.WRAP_CONTENT
            }
        input.minHeight = minFieldHeight
        input.setPadding(input.paddingLeft, verticalPad, input.paddingRight, verticalPad)
        input.contentDescription = title
        input.inputType = resolveInputType()
        input.isSingleLine = isNumericMode || secret
        input.maxLines = if (isNumericMode || secret) 1 else MULTI_LINE_MAX_LINES
        if (hint.isNotEmpty()) {
            input.hint = hint
        }
        input.setText(initial)
        input.setSelection(input.text.length)
        livInput.setAutofillPurpose(autofillPurpose)
    }

    private fun resolveInputType(): Int =
        when (effectiveInputType) {
            KeypadInputType.PHONE -> InputType.TYPE_CLASS_PHONE
            KeypadInputType.DECIMAL ->
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            KeypadInputType.INTEGER -> InputType.TYPE_CLASS_NUMBER
            KeypadInputType.TEXT ->
                if (secret) {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                } else {
                    InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                }
        }

    private fun configureFocusNavigation() {
        val focusChangeListener =
            View.OnFocusChangeListener { _, _ ->
                updateSoftkeys()
            }
        input.onFocusChangeListener = focusChangeListener
        btnSubmit.onFocusChangeListener = focusChangeListener
        btnCancel.onFocusChangeListener = focusChangeListener

        window?.decorView?.viewTreeObserver?.addOnGlobalFocusChangeListener { _, _ ->
            updateSoftkeys()
        }

        input.nextFocusUpId = btnCancel.id
        input.nextFocusDownId = btnSubmit.id
        btnSubmit.nextFocusUpId = input.id
        btnSubmit.nextFocusDownId = btnCancel.id
        btnCancel.nextFocusUpId = btnSubmit.id
        btnCancel.nextFocusDownId = input.id
    }

    private fun configureEngine() {
        val openSymbols = { SymbolsDialog(context) { engine?.insertSymbol(it) }.show() }
        if (isNumericMode) {
            val allowSymbols = effectiveInputType == KeypadInputType.PHONE || effectiveInputType == KeypadInputType.DECIMAL
            val allowPhonePlus = effectiveInputType == KeypadInputType.PHONE
            livInput.modeView.visibility = View.GONE
            if (allowSymbols) {
                tvHint.text = if (allowPhonePlus) "0: + • *: Symbols" else "*: Symbols"
                tvHint.visibility = View.VISIBLE
            } else {
                tvHint.visibility = View.GONE
            }
            engine =
                KeypadInputEngine(
                    editText = input,
                    modeIndicator = null,
                    timeoutMs = timeoutMs,
                    onSymbolRequested = if (allowSymbols) openSymbols else null,
                ).apply {
                    setMode(InputMode.NUMERIC)
                    isModeSwitchingEnabled = false
                    isSymbolPickerEnabled = allowSymbols
                    isPhonePlusEnabled = allowPhonePlus
                }
        } else {
            livInput.modeView.visibility = View.VISIBLE
            tvHint.visibility = View.VISIBLE
            val resolvedInitialMode = initialMode ?: if (secret) InputMode.LOWER else InputMode.CAP_FIRST
            engine =
                KeypadInputEngine(
                    editText = input,
                    modeIndicator = livInput.modeView,
                    timeoutMs = timeoutMs,
                    onSymbolRequested = openSymbols,
                ).apply {
                    setMode(resolvedInitialMode)
                }
        }
    }

    private fun updateSoftkeys() {
        if (!::btnCancel.isInitialized) return
        when {
            btnCancel.hasFocus() ->
                setupSoftkeys(
                    left = "",
                    center = "Cancel",
                    right = "Cancel",
                    onLeft = null,
                    onCenter = { dismiss() },
                    onRight = { dismiss() },
                )
            multiline && ::input.isInitialized && input.hasFocus() ->
                setupSoftkeys(
                    left = submitLabel,
                    center = "Newline",
                    right = "Cancel",
                    onLeft = { submit() },
                    onCenter = { engine?.insertText("\n") },
                    onRight = { dismiss() },
                )
            else ->
                setupSoftkeys(
                    left = submitLabel,
                    center = submitLabel,
                    right = "Cancel",
                    onLeft = { submit() },
                    onCenter = { submit() },
                    onRight = { dismiss() },
                )
        }
    }

    private fun submit() {
        if (completed) return
        completed = true
        engine?.commitCurrentChar()
        val value = input.text.toString()
        dismiss()
        onSubmit(value)
    }

    override fun dismiss() {
        engine?.commitCurrentChar()
        super.dismiss()
        // Backing out (Back, RSK, Cancel button) is a
        // cancel; submitting sets completed first, so
        // its dismiss never reports one.
        if (!completed) onCancel?.invoke()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (::input.isInitialized && input.hasFocus() && engine?.handleKeyEvent(code, event) == true) {
            return true
        }
        if (code == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                dismiss()
            }
            return true
        }
        if (isSoftkeyCode(code)) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                softkeyManager?.handleKeyEvent(code, event)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (::input.isInitialized && input.hasFocus() && engine?.handleKeyEvent(keyCode, event) == true) {
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.repeatCount == 0) dismiss()
            return true
        }
        if (isSoftkeyCode(keyCode)) {
            if (event.repeatCount == 0) {
                softkeyManager?.handleKeyEvent(keyCode, event)
            }
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun isSoftkeyCode(keyCode: Int): Boolean =
        isSoftLeftKey(keyCode) ||
            isSoftRightKey(keyCode) ||
            isCenterKey(keyCode) ||
            keyCode == KeyEvent.KEYCODE_CALL

    companion object {
        private const val MIN_INPUT_HEIGHT_DP = 44
        private const val INPUT_VERTICAL_PADDING_DP = 8
        private const val MULTI_LINE_MAX_LINES = 5
    }
}
