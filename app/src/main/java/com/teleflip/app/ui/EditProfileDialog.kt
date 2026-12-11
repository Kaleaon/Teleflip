// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.telegram.TelegramManager

/**
 * Dedicated profile editor dialog built on [BaseDialog] with
 * [KeypadInputEngine] multi-tap bindings for all four profile fields and
 * [SoftkeyManager] hardware softkey controls.
 */
class EditProfileDialog(
    context: Context,
    private val telegramManager: TelegramManager,
    private val timeoutMs: Long = DEFAULT_KEYPAD_TIMEOUT_MS,
    private val onProfileUpdated: (() -> Unit)? = null,
) : BaseDialog(context) {
    private val engines = mutableMapOf<Int, KeypadInputEngine>()
    private var tvError: TextView? = null
    private var etFirstName: EditText? = null
    private var etLastName: EditText? = null
    private var etUsername: EditText? = null
    private var etBio: EditText? = null
    private var btnSave: Button? = null
    private var btnCancel: Button? = null
    private var isSubmitting = false

    override fun getErrorTextView(): TextView? = tvError

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_edit_profile)
        setupDismissKeys()

        tvError = findViewById(R.id.tv_edit_profile_error)
        val tvMode = findViewById<TextView>(R.id.tv_edit_profile_input_mode)
        etFirstName = findViewById<LabeledInputView>(R.id.liv_edit_profile_first_name)?.editText
        etLastName = findViewById<LabeledInputView>(R.id.liv_edit_profile_last_name)?.editText
        etUsername = findViewById<LabeledInputView>(R.id.liv_edit_profile_username)?.editText
        etBio = findViewById<LabeledInputView>(R.id.liv_edit_profile_bio)?.editText
        btnSave = findViewById(R.id.btn_edit_profile_save)
        btnCancel = findViewById(R.id.btn_edit_profile_cancel)

        val focusChangeListener =
            View.OnFocusChangeListener { _, _ ->
                updateSoftkeys()
            }

        bindInputEngines(tvMode, focusChangeListener)
        listOfNotNull(btnSave, btnCancel).forEach {
            it.onFocusChangeListener = focusChangeListener
        }

        window?.decorView?.viewTreeObserver?.addOnGlobalFocusChangeListener { _, _ ->
            updateSoftkeys()
        }

        wireFocusOrder()
        populateInitialProfile()

        btnSave?.setOnClickListener { submitProfile() }
        btnCancel?.setOnClickListener {
            commitAllEngines()
            dismiss()
        }

        etFirstName?.requestFocus()
        updateSoftkeys()
    }

    private fun bindInputEngines(
        tvMode: TextView?,
        focusChangeListener: View.OnFocusChangeListener,
    ) {
        val editTexts = listOfNotNull(etFirstName, etLastName, etUsername, etBio)
        editTexts.forEach { field ->
            field.onFocusChangeListener = focusChangeListener
            engines[field.id] =
                KeypadInputEngine(
                    editText = field,
                    modeIndicator = tvMode,
                    timeoutMs = timeoutMs,
                    onSymbolRequested = {
                        SymbolsDialog(context) { sym ->
                            engines[field.id]?.insertSymbol(sym)
                        }.show()
                    },
                )
        }
    }

    private fun wireFocusOrder() {
        etFirstName?.nextFocusUpId = R.id.btn_edit_profile_cancel
        etFirstName?.nextFocusDownId = R.id.liv_edit_profile_last_name
        etLastName?.nextFocusUpId = R.id.liv_edit_profile_first_name
        etLastName?.nextFocusDownId = R.id.liv_edit_profile_username
        etUsername?.nextFocusUpId = R.id.liv_edit_profile_last_name
        etUsername?.nextFocusDownId = R.id.liv_edit_profile_bio
        etBio?.nextFocusUpId = R.id.liv_edit_profile_username
        etBio?.nextFocusDownId = R.id.btn_edit_profile_save
        btnSave?.nextFocusUpId = R.id.liv_edit_profile_bio
        btnSave?.nextFocusDownId = R.id.btn_edit_profile_cancel
        btnCancel?.nextFocusUpId = R.id.btn_edit_profile_save
        btnCancel?.nextFocusDownId = R.id.liv_edit_profile_first_name
    }

    private fun populateInitialProfile() {
        val current = telegramManager.currentUser.value
        etFirstName?.setText(current?.firstName.orEmpty())
        etLastName?.setText(current?.lastName.orEmpty())
        etUsername?.setText(current?.username.orEmpty())
        etBio?.setText(current?.bio.orEmpty())
    }

    private fun submitProfile() {
        if (isSubmitting) return
        commitAllEngines()
        isSubmitting = true
        btnSave?.isEnabled = false
        clearDialogError()

        val firstName = etFirstName?.text?.toString()?.trim().orEmpty()
        val lastName = etLastName?.text?.toString()?.trim().orEmpty()
        val username = etUsername?.text?.toString()?.trim().orEmpty()
        val bio = etBio?.text?.toString()?.trim().orEmpty()

        telegramManager.updateProfile(firstName, lastName, bio, username) { success, err ->
            isSubmitting = false
            btnSave?.isEnabled = true
            if (success) {
                StatusMessageDispatcher.showStatus(context, "Profile updated!", isError = false)
                onProfileUpdated?.invoke()
                if (isShowing) {
                    dismiss()
                }
            } else {
                showDialogError("Profile update error: ${err ?: "Failed"}", etFirstName)
            }
        }
    }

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
                onCenter = { submitProfile() },
                onRight = {
                    commitAllEngines()
                    dismiss()
                },
            )
        } else {
            setupSoftkeys(
                left = "",
                center = "Select",
                right = "Cancel",
                onLeft = null,
                onCenter = {
                    commitAllEngines()
                    val current = currentFocus
                    if (current is Button) {
                        current.performClick()
                    } else {
                        submitProfile()
                    }
                },
                onRight = {
                    commitAllEngines()
                    dismiss()
                },
            )
        }
    }

    private fun commitAllEngines() {
        engines.values.forEach { it.commitCurrentChar() }
    }

    override fun dismiss() {
        commitAllEngines()
        super.dismiss()
    }

    override fun onBackPressed() {
        commitAllEngines()
        dismiss()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && isDpadNavigationKey(event.keyCode)) {
            commitAllEngines()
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
            commitAllEngines()
            dismiss()
            return true
        }

        if (isDpadNavigationKey(keyCode)) {
            commitAllEngines()
        }

        val focusedEdit = currentFocus as? EditText
        if (focusedEdit != null && handleFocusedEditKeyDown(focusedEdit, keyCode, event)) {
            return true
        }

        return super.onKeyDown(keyCode, event)
    }

    private fun handleFocusedEditKeyDown(
        focusedEdit: EditText,
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (SoftkeyUtils.isSoftLeftKey(keyCode)) {
            engines[focusedEdit.id]?.commitCurrentChar()
            focusedEdit.setText("")
            return true
        }
        val isInputKey =
            (keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) ||
                keyCode == KeyEvent.KEYCODE_STAR ||
                keyCode == KeyEvent.KEYCODE_POUND ||
                keyCode == KeyEvent.KEYCODE_DEL
        return isInputKey && engines[focusedEdit.id]?.handleKeyEvent(keyCode, event) == true
    }

    private fun isDpadNavigationKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_DPAD_UP ||
            keyCode == KeyEvent.KEYCODE_DPAD_DOWN ||
            keyCode == KeyEvent.KEYCODE_DPAD_LEFT ||
            keyCode == KeyEvent.KEYCODE_DPAD_RIGHT

    companion object {
        private const val DEFAULT_KEYPAD_TIMEOUT_MS = 500L
    }
}
