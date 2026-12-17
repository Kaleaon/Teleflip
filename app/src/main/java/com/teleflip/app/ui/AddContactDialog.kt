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

enum class ContactDialogMode(
    val title: String,
    val saveLabel: String,
    val phoneLabel: String,
    val phoneHint: String,
    val requirePhone: Boolean,
) {
    ADD_BY_PHONE(
        title = "➕ Add New Contact",
        saveLabel = "Save Contact",
        phoneLabel = "Phone Number:",
        phoneHint = "Phone Number (+15551234567)",
        requirePhone = true,
    ),
    ADD_FROM_PROFILE(
        title = "➕ Add to Contacts",
        saveLabel = "Add Contact",
        phoneLabel = "Phone Number (Optional):",
        phoneHint = "Phone Number (Optional)",
        requirePhone = false,
    ),
    EDIT_CONTACT(
        title = "✏️ Edit Contact",
        saveLabel = "Save Changes",
        phoneLabel = "Phone Number (Optional):",
        phoneHint = "Phone Number (Optional)",
        requirePhone = false,
    ),
}

/**
 * Dialog for adding or editing a Telegram contact with 12-key multi-tap input
 * ([KeypadInputEngine]) and standard softkey bar controls ([SoftkeyManager]).
 */
class AddContactDialog(
    context: Context,
    private val timeoutMs: Long = KeypadInputEngine.readTimeoutMs(context),
    private val mode: ContactDialogMode = ContactDialogMode.ADD_BY_PHONE,
    private val initialFirstName: String = "",
    private val initialLastName: String = "",
    private val initialPhoneNumber: String = "",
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
        val tvTitle = findViewById<TextView>(R.id.tv_add_contact_title)
        val tvMode = findViewById<TextView>(R.id.tv_add_contact_input_mode)
        val livFirstName = findViewById<LabeledInputView>(R.id.liv_contact_first_name)
        val livLastName = findViewById<LabeledInputView>(R.id.liv_contact_last_name)
        val livPhone = findViewById<LabeledInputView>(R.id.liv_contact_phone)

        etFirstName = livFirstName?.editText
        etLastName = livLastName?.editText
        etPhone = livPhone?.editText
        btnSave = findViewById(R.id.btn_contact_save)
        btnCancel = findViewById(R.id.btn_contact_cancel)

        tvTitle?.text = mode.title
        btnSave?.text = mode.saveLabel
        livPhone?.labelText = mode.phoneLabel
        etPhone?.hint = mode.phoneHint

        if (initialFirstName.isNotEmpty()) {
            etFirstName?.setText(initialFirstName)
            etFirstName?.setSelection(initialFirstName.length)
        }
        if (initialLastName.isNotEmpty()) {
            etLastName?.setText(initialLastName)
            etLastName?.setSelection(initialLastName.length)
        }
        if (initialPhoneNumber.isNotEmpty()) {
            etPhone?.setText(initialPhoneNumber)
            etPhone?.setSelection(initialPhoneNumber.length)
        }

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

        val error = validateContactInput(first, phone, mode.requirePhone)
        if (error != null) {
            val focusTarget = if (first.isBlank()) etFirstName else etPhone
            showDialogError(error, focusTarget)
            return
        }

        clearDialogError()
        dismiss()
        onSave(first, last, phone)
    }

    internal companion object {
        fun validateContactInput(
            firstName: String,
            phone: String,
            requirePhone: Boolean,
        ): String? =
            when {
                requirePhone && firstName.isBlank() && phone.isBlank() -> "First name and phone number required"
                firstName.isBlank() -> "First name is required"
                requirePhone && phone.isBlank() -> "Phone number is required"
                else -> null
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
