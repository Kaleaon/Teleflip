package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.input.InputMode
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.model.ScheduleSendPolicy
import org.drinkless.tdlib.TdApi
import java.util.TimeZone

/**
 * Compact D-pad and physical keypad dialog for entering an exact
 * future calendar date (`YYYYMMDD`) and 24-hour clock time (`HHMM`)
 * with live formatted schedule preview.
 */
@Suppress("LongParameterList")
class ScheduleDateTimeDialog(
    context: Context,
    private val timeoutMs: Long = KeypadInputEngine.readTimeoutMs(context),
    private val nowMillisProvider: () -> Long = { System.currentTimeMillis() },
    private val timeZoneProvider: () -> TimeZone = { TimeZone.getDefault() },
    private val onError: (String) -> Unit,
    private val onCancel: (() -> Unit)? = null,
    private val onScheduleSelected: (TdApi.MessageSchedulingState) -> Unit,
) : BaseDialog(context) {
    private lateinit var tvPreview: TextView
    private lateinit var livDate: LabeledInputView
    private lateinit var livTime: LabeledInputView
    private lateinit var dateInput: EditText
    private lateinit var timeInput: EditText
    private lateinit var btnOk: Button
    private lateinit var btnCancel: Button
    internal var dateEngine: KeypadInputEngine? = null
        private set
    internal var timeEngine: KeypadInputEngine? = null
        private set
    private var completed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_schedule_datetime)

        tvPreview = findViewById(R.id.tv_schedule_preview)
        livDate = findViewById(R.id.liv_schedule_date)
        livTime = findViewById(R.id.liv_schedule_time)
        dateInput = livDate.editText
        timeInput = livTime.editText
        btnOk = findViewById(R.id.btn_schedule_ok)
        btnCancel = findViewById(R.id.btn_schedule_cancel)

        configureInputs()
        configureFocusNavigation()
        configureEngines()

        btnOk.setOnClickListener { submit() }
        btnCancel.setOnClickListener { dismiss() }

        updatePreview()
        dateInput.requestFocus()
        updateSoftkeys()
    }

    private fun configureInputs() {
        val (defaultDate, defaultTime) =
            ScheduleSendPolicy.defaultDateTimeInputs(nowMillisProvider(), timeZoneProvider())

        livDate.labelText = "Date (YYYYMMDD)"
        livDate.inputModeText = "123"
        dateInput.inputType = InputType.TYPE_CLASS_NUMBER
        dateInput.isSingleLine = true
        dateInput.maxLines = 1
        dateInput.filters = arrayOf(InputFilter.LengthFilter(DATE_MAX_LENGTH))
        dateInput.contentDescription = "Date (YYYYMMDD)"
        dateInput.setText(defaultDate)
        dateInput.setSelection(dateInput.text.length)

        livTime.labelText = "Time (HHMM, 24h)"
        livTime.inputModeText = "123"
        timeInput.inputType = InputType.TYPE_CLASS_NUMBER
        timeInput.isSingleLine = true
        timeInput.maxLines = 1
        timeInput.filters = arrayOf(InputFilter.LengthFilter(TIME_MAX_LENGTH))
        timeInput.contentDescription = "Time (HHMM, 24h)"
        timeInput.setText(defaultTime)
        timeInput.setSelection(timeInput.text.length)

        val previewWatcher =
            object : TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) = Unit

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int,
                ) = Unit

                override fun afterTextChanged(s: Editable?) {
                    updatePreview()
                }
            }
        dateInput.addTextChangedListener(previewWatcher)
        timeInput.addTextChangedListener(previewWatcher)
    }

    private fun configureFocusNavigation() {
        val focusListener =
            View.OnFocusChangeListener { _, _ ->
                updateSoftkeys()
            }
        livDate.addOnFocusChangeListener(focusListener)
        livTime.addOnFocusChangeListener(focusListener)
        btnOk.onFocusChangeListener = focusListener
        btnCancel.onFocusChangeListener = focusListener

        window?.decorView?.viewTreeObserver?.addOnGlobalFocusChangeListener { _, _ ->
            updateSoftkeys()
        }

        dateInput.nextFocusUpId = btnCancel.id
        dateInput.nextFocusDownId = timeInput.id
        timeInput.nextFocusUpId = dateInput.id
        timeInput.nextFocusDownId = btnOk.id
        btnOk.nextFocusUpId = timeInput.id
        btnOk.nextFocusDownId = btnCancel.id
        btnCancel.nextFocusUpId = btnOk.id
        btnCancel.nextFocusDownId = dateInput.id
    }

    private fun configureEngines() {
        dateEngine =
            KeypadInputEngine(
                editText = dateInput,
                modeIndicator = null,
                timeoutMs = timeoutMs,
                onSymbolRequested = null,
            ).apply {
                setMode(InputMode.NUMERIC)
                isModeSwitchingEnabled = false
                isSymbolPickerEnabled = false
            }
        timeEngine =
            KeypadInputEngine(
                editText = timeInput,
                modeIndicator = null,
                timeoutMs = timeoutMs,
                onSymbolRequested = null,
            ).apply {
                setMode(InputMode.NUMERIC)
                isModeSwitchingEnabled = false
                isSymbolPickerEnabled = false
            }
        registerKeypadInput(dateInput, dateEngine!!)
        registerKeypadInput(timeInput, timeEngine!!)
    }

    private fun updatePreview() {
        if (!::tvPreview.isInitialized) return
        tvPreview.text =
            ScheduleSendPolicy.formatPreview(
                dateInput = dateInput.text?.toString().orEmpty(),
                timeInput = timeInput.text?.toString().orEmpty(),
                timeZone = timeZoneProvider(),
            )
    }

    private fun updateSoftkeys() {
        if (!::btnCancel.isInitialized) return
        when {
            btnCancel.hasFocus() ->
                setupSoftkeys(
                    left = "",
                    center = "Cancel",
                    right = "Back",
                    onLeft = null,
                    onCenter = { dismiss() },
                    onRight = { dismiss() },
                )
            btnOk.hasFocus() ->
                setupSoftkeys(
                    left = "OK",
                    center = "OK",
                    right = "Back",
                    onLeft = { submit() },
                    onCenter = { submit() },
                    onRight = { dismiss() },
                )
            dateInput.hasFocus() ->
                setupSoftkeys(
                    left = "OK",
                    center = "Select",
                    right = "Back",
                    onLeft = { submit() },
                    onCenter = { timeInput.requestFocus() },
                    onRight = { dismiss() },
                )
            else ->
                setupSoftkeys(
                    left = "OK",
                    center = "Select",
                    right = "Back",
                    onLeft = { submit() },
                    onCenter = { submit() },
                    onRight = { dismiss() },
                )
        }
    }

    private fun submit() {
        if (completed) return
        commitAllKeypadEngines()
        val result =
            ScheduleSendPolicy.parseDateTime(
                dateInput = dateInput.text?.toString().orEmpty(),
                timeInput = timeInput.text?.toString().orEmpty(),
                nowMillis = nowMillisProvider(),
                timeZone = timeZoneProvider(),
            )
        when (result) {
            is ScheduleSendPolicy.DateTimeParseResult.Invalid -> {
                onError(result.message)
                val target =
                    if (result.field == ScheduleSendPolicy.InvalidField.TIME) {
                        timeInput
                    } else {
                        dateInput
                    }
                target.requestFocus()
                target.setSelection(target.text.length)
            }
            is ScheduleSendPolicy.DateTimeParseResult.Valid -> {
                completed = true
                dismiss()
                onScheduleSelected(TdApi.MessageSchedulingStateSendAtDate(result.epochSec, 0))
            }
        }
    }

    override fun dismiss() {
        commitAllKeypadEngines()
        super.dismiss()
        if (!completed) onCancel?.invoke()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (handleFocusedKeypadKey(code, event)) return true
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
        if (handleFocusedKeypadKey(keyCode, event)) return true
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

    private fun handleFocusedKeypadKey(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (::dateInput.isInitialized && dateInput.hasFocus()) {
            return dateEngine?.handleKeyEvent(keyCode, event) == true
        }
        if (::timeInput.isInitialized && timeInput.hasFocus()) {
            return timeEngine?.handleKeyEvent(keyCode, event) == true
        }
        return false
    }

    private fun isSoftkeyCode(keyCode: Int): Boolean =
        isSoftLeftKey(keyCode) ||
            isSoftRightKey(keyCode) ||
            isCenterKey(keyCode) ||
            keyCode == KeyEvent.KEYCODE_CALL

    companion object {
        private const val DATE_MAX_LENGTH = 8
        private const val TIME_MAX_LENGTH = 4
    }
}
