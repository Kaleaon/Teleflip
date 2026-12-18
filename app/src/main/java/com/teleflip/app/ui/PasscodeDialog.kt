package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.report.CoroutineFailureHandler
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PasscodeDialog(
    context: Context,
    private val title: String,
    private val subtitle: String,
    private val confirmLabel: String = "OK",
    private val pinLength: Int = DEFAULT_PIN_LENGTH,
    private val validate: (String) -> String? = { null },
    private val onConfirmed: (String) -> Unit,
    private val validateAsync: (suspend (String) -> String?)? = null,
    private val validationDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : BaseDialog(context) {
    private val dialogJob = SupervisorJob()
    private val dialogScope =
        CoroutineScope(
            Dispatchers.Main.immediate + dialogJob +
                CoroutineFailureHandler.handler("PasscodeDialog"),
        )
    private var validationJob: Job? = null
    private var isValidating: Boolean = false
    private var entry: String = ""
    private var tvDots: TextView? = null
    private var tvError: TextView? = null

    override fun onStart() {
        super.onStart()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_passcode)

        findViewById<TextView>(R.id.tv_passcode_dialog_title)?.text = title
        findViewById<TextView>(R.id.tv_passcode_dialog_subtitle)?.text = subtitle
        tvDots = findViewById(R.id.tv_passcode_dialog_dots)
        tvError = findViewById(R.id.tv_passcode_dialog_error)

        bindTouchKeypad()
        updateDots()
    }

    override fun getErrorTextView(): TextView? = tvError

    private fun bindTouchKeypad() {
        val digitButtonIds =
            listOf(
                R.id.btn_dialog_pin_0 to "0",
                R.id.btn_dialog_pin_1 to "1",
                R.id.btn_dialog_pin_2 to "2",
                R.id.btn_dialog_pin_3 to "3",
                R.id.btn_dialog_pin_4 to "4",
                R.id.btn_dialog_pin_5 to "5",
                R.id.btn_dialog_pin_6 to "6",
                R.id.btn_dialog_pin_7 to "7",
                R.id.btn_dialog_pin_8 to "8",
                R.id.btn_dialog_pin_9 to "9",
            )
        for ((buttonId, digit) in digitButtonIds) {
            findViewById<Button>(buttonId)?.apply {
                isFocusable = false
                setOnClickListener { appendDigit(digit) }
            }
        }
        findViewById<Button>(R.id.btn_dialog_pin_clear)?.apply {
            isFocusable = false
            setOnClickListener { deleteLastDigit() }
        }
    }

    private fun appendDigit(digit: String) {
        if (isValidating) return
        if (entry.length < pinLength) {
            if (entry.isEmpty()) {
                clearDialogError()
            }
            entry += digit
            updateDots()
        }
    }

    private fun deleteLastDigit() {
        if (isValidating) return
        if (entry.isNotEmpty()) {
            entry = entry.dropLast(1)
            updateDots()
        }
    }

    private fun updateDots() {
        val dots = StringBuilder()
        for (i in 0 until pinLength) {
            if (i > 0) dots.append("   ")
            dots.append(if (i < entry.length) "●" else "○")
        }
        tvDots?.text = dots.toString()
        tvDots?.contentDescription = "${entry.length} of $pinLength digits entered"
        updateSoftkeys()
    }

    private fun updateSoftkeys() {
        val hasDigits = entry.isNotEmpty()
        setupSoftkeys(
            left = confirmLabel,
            center = confirmLabel,
            right = if (hasDigits) "Clear" else "Cancel",
            onLeft = { attemptConfirm() },
            onCenter = { attemptConfirm() },
            onRight = {
                if (hasDigits) {
                    deleteLastDigit()
                } else {
                    dismiss()
                }
            },
        )
    }

    private fun attemptConfirm() {
        if (isValidating) return
        val asyncValidator = validateAsync
        when {
            entry.length != pinLength -> handleValidationResult(entry, "Passcode must be exactly $pinLength digits")
            asyncValidator == null -> handleValidationResult(entry, validate(entry))
            else -> launchAsyncValidation(entry, asyncValidator)
        }
    }

    private fun launchAsyncValidation(
        candidatePin: String,
        asyncValidator: suspend (String) -> String?,
    ) {
        isValidating = true
        validationJob =
            dialogScope.launch {
                try {
                    val error = withContext(validationDispatcher) { asyncValidator(candidatePin) }
                    if (!isShowing) return@launch
                    isValidating = false
                    validationJob = null
                    handleValidationResult(candidatePin, error)
                } finally {
                    isValidating = false
                    validationJob = null
                }
            }
    }

    private fun handleValidationResult(
        candidatePin: String,
        error: String?,
    ) {
        if (error != null) {
            entry = ""
            updateDots()
            showDialogError(error)
            return
        }
        clearDialogError()
        dismiss()
        onConfirmed(candidatePin)
    }

    override fun onStop() {
        cancelValidation()
        super.onStop()
    }

    override fun dismiss() {
        cancelValidation()
        super.dismiss()
    }

    private fun cancelValidation() {
        validationJob?.cancel()
        validationJob = null
        isValidating = false
        dialogJob.cancelChildren()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val action = event.action
        val keyCode = event.keyCode
        val isDigitOrDelete = keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 || keyCode == KeyEvent.KEYCODE_DEL
        if ((action == KeyEvent.ACTION_DOWN || action == KeyEvent.ACTION_UP) && isDigitOrDelete) {
            if (action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (keyCode == KeyEvent.KEYCODE_DEL) {
                    deleteLastDigit()
                } else {
                    appendDigit((keyCode - KeyEvent.KEYCODE_0).toString())
                }
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        const val DEFAULT_PIN_LENGTH = 4
    }
}
