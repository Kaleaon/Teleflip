package com.teleflip.app.ui

import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager

/**
 * Live views for [RegistrationFlow]; getters because
 * `MainActivity` rebinds the register fields on every render.
 */
class RegistrationViews(
    val etRegisterFirstName: () -> EditText?,
    val etRegisterLastName: () -> EditText?,
)

/**
 * New-number registration on the login screen: register-view
 * configuration (name fields, terms notice, status), submit
 * validation, the terms-of-service prompt, and dispatch to
 * TDLib. Extracted verbatim from `MainActivity` (CODE-01
 * slice 34); the pending-name state lives here behind
 * delegating properties in `MainActivity`, which still owns
 * the fields and clears the pending names on auth resets.
 */
class RegistrationFlow(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val views: RegistrationViews,
    private val updateLoginFocusChain: () -> Unit = {},
) {
    var pendingFirstName: String = ""

    var pendingLastName: String = ""

    fun configureRegistrationLoginViews(
        view: View,
        state: AuthState.WaitRegistration,
    ) {
        view.findViewById<LabeledInputView>(R.id.liv_login_input)?.let { liv ->
            liv.visibility = View.GONE
            liv.setAutofillPurpose(null)
        }
        view.findViewById<View>(R.id.layout_qr_container)?.visibility = View.GONE
        view.findViewById<View>(R.id.layout_registration_container)?.visibility = View.VISIBLE
        view.findViewById<Button>(R.id.btn_login_submit)?.apply {
            visibility = View.VISIBLE
            setText(R.string.ui_registrationflow_register)
        }
        view.findViewById<View>(R.id.btn_use_sim_number)?.visibility = View.GONE
        view.findViewById<View>(R.id.btn_qr_login)?.visibility = View.GONE

        view.findViewById<LabeledInputView>(R.id.liv_register_first_name)?.let { liv ->
            liv.modeView.visibility = View.VISIBLE
            liv.setAutofillPurpose(AutofillPurpose.GIVEN_NAME)
            liv.setError(null)
            if (pendingFirstName.isNotEmpty() && liv.text.isEmpty()) {
                liv.text = pendingFirstName
                liv.setSelection(pendingFirstName.length)
            }
        }
        view.findViewById<LabeledInputView>(R.id.liv_register_last_name)?.let { liv ->
            liv.modeView.visibility = View.VISIBLE
            liv.setAutofillPurpose(AutofillPurpose.FAMILY_NAME)
            liv.setError(null)
            if (pendingLastName.isNotEmpty() && liv.text.isEmpty()) {
                liv.text = pendingLastName
                liv.setSelection(pendingLastName.length)
            }
        }

        val tvRegisterTerms = view.findViewById<TextView>(R.id.tv_register_terms)
        val termsNotice = com.teleflip.app.model.RegistrationPolicy.formatTermsNotice(state.termsOfServiceText, state.minUserAge)
        if (termsNotice.isNotEmpty()) {
            tvRegisterTerms?.text = termsNotice
            tvRegisterTerms?.visibility = View.VISIBLE
        } else {
            tvRegisterTerms?.visibility = View.GONE
        }

        val tvStatus = view.findViewById<TextView>(R.id.tv_login_status) ?: return
        if (state.errorMessage != null) {
            val errorMessage = com.teleflip.app.model.TdlibErrorPolicy.formatUserError(0, state.errorMessage)
            tvStatus.contentDescription = null
            tvStatus.text = errorMessage
            tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextError))
        } else {
            tvStatus.contentDescription = null
            tvStatus.setText(R.string.ui_registrationflow_new_number_enter_your_name_to_create_you)
            tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextPrimary))
        }
    }

    fun handleRegistrationSubmit(
        livRegisterFirstName: LabeledInputView?,
        livRegisterLastName: LabeledInputView?,
        tvStatus: TextView,
        btnSubmit: Button,
        progressLogin: View?,
    ) {
        if (telegramManager.isAuthQueryInProgress) {
            com.teleflip.app.report.AdbReporter.reportInfo("Login", "Registration submit ignored: authorization query already in flight")
            return
        }
        val firstName = views.etRegisterFirstName()?.text?.toString().orEmpty()
        val lastName = views.etRegisterLastName()?.text?.toString().orEmpty()
        livRegisterFirstName?.setError(null)
        livRegisterLastName?.setError(null)

        when (val result = com.teleflip.app.model.RegistrationPolicy.validate(firstName, lastName)) {
            is com.teleflip.app.model.RegistrationPolicy.ValidationResult.Invalid -> {
                val warning = "⚠️ ${result.message}"
                if (result.isFirstNameError) {
                    livRegisterFirstName?.setError(result.message)
                    views.etRegisterFirstName()?.requestFocus()
                } else {
                    livRegisterLastName?.setError(result.message)
                    views.etRegisterLastName()?.requestFocus()
                }
                tvStatus.contentDescription = null
                tvStatus.text = warning
                tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextError))
                notify(result.message, true)
            }
            is com.teleflip.app.model.RegistrationPolicy.ValidationResult.Valid -> {
                pendingFirstName = result.firstName
                pendingLastName = result.lastName
                val currentAuth = telegramManager.authState.value as? AuthState.WaitRegistration
                val shouldPromptTerms =
                    currentAuth != null &&
                        currentAuth.showTermsPopup &&
                        (currentAuth.termsOfServiceText.isNotBlank() || currentAuth.minUserAge > 0)
                if (shouldPromptTerms && currentAuth != null) {
                    showRegistrationTermsDialog(currentAuth, result.firstName, result.lastName, tvStatus, btnSubmit, progressLogin)
                } else {
                    dispatchRegistration(result.firstName, result.lastName, tvStatus, btnSubmit, progressLogin)
                }
            }
        }
    }

    private fun showRegistrationTermsDialog(
        state: AuthState.WaitRegistration,
        firstName: String,
        lastName: String,
        tvStatus: TextView,
        btnSubmit: Button,
        progressLogin: View?,
    ) {
        val message = com.teleflip.app.model.RegistrationPolicy.formatTermsNotice(state.termsOfServiceText, state.minUserAge)
        PromptDialog(
            activity,
            PromptSpec(
                title = "Terms of Service",
                message = message,
                positive =
                    PromptAction("Accept & Register") {
                        dispatchRegistration(firstName, lastName, tvStatus, btnSubmit, progressLogin)
                    },
                negative = PromptAction("Cancel"),
            ),
        ).show()
    }

    private fun dispatchRegistration(
        firstName: String,
        lastName: String,
        tvStatus: TextView,
        btnSubmit: Button,
        progressLogin: View?,
    ) {
        if (telegramManager.isAuthQueryInProgress) {
            return
        }
        btnSubmit.isEnabled = false
        updateLoginFocusChain()
        btnSubmit.setText(R.string.ui_registrationflow_registering)
        tvStatus.setText(R.string.ui_registrationflow_creating_your_telegram_account)
        tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfFocusGold))
        progressLogin?.visibility = View.VISIBLE
        com.teleflip.app.report.AdbReporter.reportInfo("Login", "Submitting registration details")
        telegramManager.registerUser(firstName = firstName, lastName = lastName)
    }
}
