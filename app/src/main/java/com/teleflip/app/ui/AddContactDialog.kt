package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.input.InputMode
import com.teleflip.app.input.KeypadInputEngine

/**
 * Dialog for adding a new Telegram contact with 12-key multi-tap input
 * ([KeypadInputEngine]) and standard softkey bar controls ([SoftkeyManager]).
 */
class AddContactDialog(
    context: Context,
    private val timeoutMs: Long = KeypadInputEngine.readTimeoutMs(context),
    private val onSave: (firstName: String, lastName: String, phone: String) -> Unit,
) : BaseDialog(context) {
    private val engines = mutableMapOf<Int, KeypadInputEngine>()
    private var tvError: TextView? = null
    private var etFirstName: EditText? = null
    private var etLastName: EditText? = null
    private var etPhone: EditText? = null
    private var btnSave: Button? = null
    private var btnCancel: Button? = null

    override fun getErrorTextView(): TextView? = tvError

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_add_contact)
        setupDismissKeys { dismiss() }

        tvError = findViewById(R.id.tv_add_contact_error)
        val tvMode = findViewById<TextView>(R.id.tv_add_contact_input_mode)
        val livFirstName = findViewById<LabeledInputView>(R.id.liv_contact_first_name)
        val livLastName = findViewById<LabeledInputView>(R.id.liv_contact_last_name)
        val livPhone = findViewById<LabeledInputView>(R.id.liv_contact_phone)

        etFirstName = livFirstName?.editText
        etLastName = livLastName?.editText
        etPhone = livPhone?.editText
        btnSave = findViewById(R.id.btn_contact_save)
        btnCancel = findViewById(R.id.btn_contact_cancel)

        val focusChangeListener =
            View.OnFocusChangeListener { _, _ ->
                updateSoftkeys()
            }

        val editTexts = listOfNotNull(etFirstName, etLastName, etPhone)
        editTexts.forEach { field ->
            field.onFocusChangeListener = focusChangeListener
            val engine =
                KeypadInputEngine(
                    editText = field,
                    modeIndicator = tvMode,
                    timeoutMs = timeoutMs,
                    onSymbolRequested = {
                        SymbolsDialog(context) { sym -> engines[field.id]?.insertSymbol(sym) }.show()
                    },
                )
            engines[field.id] = engine
            registerKeypadInput(field, engine)
        }
        etPhone?.id?.let { phoneId ->
            engines[phoneId]?.apply {
                isModeSwitchingEnabled = false
                setMode(InputMode.NUMERIC)
            }
        }

        listOfNotNull(btnSave, btnCancel).forEach {
            it.onFocusChangeListener = focusChangeListener
        }

        window?.decorView?.viewTreeObserver?.addOnGlobalFocusChangeListener { _, _ ->
            updateSoftkeys()
        }

        wireFocusOrder()

        btnSave?.setOnClickListener { submitContact() }
        btnCancel?.setOnClickListener { dismiss() }

        etFirstName?.requestFocus()
        // Sync mode indicator to the initially focused first-name field.
        etFirstName?.id?.let { firstId ->
            engines[firstId]?.setMode(InputMode.CAP_FIRST)
        }
        updateSoftkeys()
    }

    private fun wireFocusOrder() {
        etFirstName?.nextFocusUpId = R.id.btn_contact_cancel
        etFirstName?.nextFocusDownId = R.id.liv_contact_last_name
        etLastName?.nextFocusUpId = R.id.liv_contact_first_name
        etLastName?.nextFocusDownId = R.id.liv_contact_phone
        etPhone?.nextFocusUpId = R.id.liv_contact_last_name
        etPhone?.nextFocusDownId = R.id.btn_contact_save
        btnSave?.nextFocusUpId = R.id.liv_contact_phone
        btnSave?.nextFocusDownId = R.id.btn_contact_cancel
        btnCancel?.nextFocusUpId = R.id.btn_contact_save
        btnCancel?.nextFocusDownId = R.id.liv_contact_first_name
    }

    private fun submitContact() {
        commitAllKeypadEngines()
        val first = etFirstName?.text?.toString()?.trim().orEmpty()
        val last = etLastName?.text?.toString()?.trim().orEmpty()
        val phone = etPhone?.text?.toString()?.trim().orEmpty()

        when {
            first.isBlank() && phone.isBlank() -> {
                showDialogError("First name and phone number required", etFirstName)
            }
            first.isBlank() -> {
                showDialogError("First name is required", etFirstName)
            }
            phone.isBlank() -> {
                showDialogError("Phone number is required", etPhone)
            }
            else -> {
                clearDialogError()
                dismiss()
                onSave(first, last, phone)
            }
        }
    }

    internal fun hasPendingKeypadInput(): Boolean = engines.values.any { it.hasPendingInput }

    private fun updateSoftkeys() {
        val focused = currentFocus
        if (focused is EditText) {
            setupSoftkeys(
                left = "Clear",
                center = "Save",
                right = "Cancel",
                onLeft = {
                    engines[focused.id]?.commitCurrentChar()
                    focused.setText("")
                },
                onCenter = { submitContact() },
                onRight = { dismiss() },
            )
        } else {
            setupSoftkeys(
                left = "",
                center = "Select",
                right = "Cancel",
                onLeft = null,
                onCenter = {
                    commitAllKeypadEngines()
                    val current = currentFocus
                    if (current is Button) {
                        current.performClick()
                    } else {
                        submitContact()
                    }
                },
                onRight = { dismiss() },
            )
        }
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (softkeyManager?.handleKeyEvent(keyCode, event) == true) {
            return true
        }

        if (isBackOrRightSoftKey(keyCode)) {
            dismiss()
            return true
        }

        val focusedEdit = currentFocus as? EditText
        if (focusedEdit != null && SoftkeyUtils.isSoftLeftKey(keyCode)) {
            engines[focusedEdit.id]?.commitCurrentChar()
            focusedEdit.setText("")
            return true
        }

        return super.onKeyDown(keyCode, event)
    }
}
