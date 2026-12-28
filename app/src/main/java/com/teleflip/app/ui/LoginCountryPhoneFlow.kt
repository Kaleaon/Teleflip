package com.teleflip.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.teleflip.app.R
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.input.PhoneNumberNormalizer
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.TelegramManager

/**
 * Live login views for [LoginCountryPhoneFlow]; getters
 * because `MainActivity` rebinds the login input on every
 * render.
 */
class LoginCountryPhoneViews(
    val etLoginInput: () -> EditText?,
    val loginInputEngine: () -> KeypadInputEngine?,
)

/**
 * Country picker + phone prefill step of login: country
 * catalog load and default resolution, SIM-number prefill,
 * calling-code prefix sync, and the country-picker button.
 * Extracted verbatim from `MainActivity` (CODE-01 slice 36);
 * the selected country and catalog live here behind
 * delegating properties in `MainActivity`, whose phone-submit
 * path still reads them.
 */
class LoginCountryPhoneFlow(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val devicePhoneHelpers: DevicePhoneHelpers,
    private val views: LoginCountryPhoneViews,
) {
    var selectedLoginCountry: CountryEntry? = null
    var loginCountryCatalog: List<CountryEntry> = emptyList()

    fun requestSimPhonePrefill(
        requestCode: Int,
        showToast: (String, Boolean) -> Unit,
    ) {
        if (telegramManager.authState.value !is AuthState.WaitPhoneNumber) {
            telegramManager.showPhoneNumberLogin()
        }
        val missingPerms = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            missingPerms.add(Manifest.permission.READ_PHONE_STATE)
        }
        if (ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_PHONE_NUMBERS) != PackageManager.PERMISSION_GRANTED) {
            missingPerms.add(Manifest.permission.READ_PHONE_NUMBERS)
        }
        if (missingPerms.isNotEmpty()) {
            ActivityCompat.requestPermissions(activity, missingPerms.toTypedArray(), requestCode)
            return
        }
        val detected = devicePhoneHelpers.getDevicePhoneNumber()
        if (!detected.isNullOrBlank()) {
            val formatted = PhoneNumberNormalizer.formatForDisplay(detected)
            views.etLoginInput()?.setText(formatted)
            views.etLoginInput()?.setSelection(views.etLoginInput()?.text?.length ?: 0)
            CountryCatalog.matchPrefix(
                loginCountryCatalog,
                formatted,
                selectedLoginCountry,
            )?.let { matched ->
                selectedLoginCountry = matched
                activity.findViewById<Button>(R.id.btn_login_country)?.text = matched.buttonLabel
                views.etLoginInput()?.hint = matched.exampleHint
            }
            activity.findViewById<TextView>(R.id.tv_login_status)?.let { tvStatus ->
                tvStatus.setText(R.string.ui_logincountryphoneflow_detected_sim_phone_number)
                tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfFocusGold))
            }
            activity.findViewById<Button>(R.id.btn_login_submit)?.requestFocus()
        } else {
            showToast("No SIM phone number available", true)
        }
    }

    fun setupLoginCountryPicker(
        btnCountry: Button?,
        btnUseSim: Button?,
        btnSubmit: Button,
        tvStatus: TextView,
        state: AuthState.WaitPhoneNumber,
    ) {
        loginCountryCatalog = CountryCatalog.loadFromAssets(activity)
        if (selectedLoginCountry == null) {
            selectedLoginCountry =
                CountryCatalog.resolveDefaultCountry(
                    entries = loginCountryCatalog,
                    simCountryIso = devicePhoneHelpers.getSimCountryIso(),
                    phoneFormatDefaultCountry = devicePhoneHelpers.getPhoneFormatDefaultCountry(),
                    localeCountry = java.util.Locale.getDefault().country,
                )
        }

        val applyCountryUi: (CountryEntry?) -> Unit = { country ->
            btnCountry?.text = country?.buttonLabel ?: "Select Country"
            views.etLoginInput()?.hint = country?.exampleHint ?: "+1 555 123 4567"
        }

        btnCountry?.visibility = View.VISIBLE
        applyCountryUi(selectedLoginCountry)

        if (state.initialPhoneNumber.isNotBlank()) {
            views.etLoginInput()?.setText(state.initialPhoneNumber)
            views.etLoginInput()?.setSelection(views.etLoginInput()?.text?.length ?: 0)
            CountryCatalog.matchPrefix(
                loginCountryCatalog,
                state.initialPhoneNumber,
                selectedLoginCountry,
            )?.let {
                selectedLoginCountry = it
                applyCountryUi(it)
            }
        }

        val detected = devicePhoneHelpers.getDevicePhoneNumber()
        applyInitialLoginPhonePrefill(detected, btnUseSim, btnSubmit, applyCountryUi)
        attachLoginPhonePrefixSync(applyCountryUi)
        wireLoginCountryButton(btnCountry, applyCountryUi)

        if (state.errorMessage != null) {
            val errorMessage = com.teleflip.app.model.TdlibErrorPolicy.formatUserError(0, state.errorMessage)
            tvStatus.contentDescription = null
            tvStatus.text = errorMessage
            tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextError))
        } else if (!detected.isNullOrBlank()) {
            tvStatus.contentDescription = null
            tvStatus.setText(R.string.ui_logincountryphoneflow_detected_sim_phone_number)
            tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfFocusGold))
        } else {
            tvStatus.contentDescription = null
            tvStatus.setText(R.string.ui_logincountryphoneflow_enter_phone_number_linked_to_telegram)
            tvStatus.setTextColor(ThemeApplier.resolveColor(activity, R.attr.tfTextPrimary))
        }
    }

    private fun applyInitialLoginPhonePrefill(
        detected: String?,
        btnUseSim: Button?,
        btnSubmit: Button,
        applyCountryUi: (CountryEntry?) -> Unit,
    ) {
        if (!detected.isNullOrBlank()) {
            val formatted = PhoneNumberNormalizer.formatForDisplay(detected)
            if (views.etLoginInput()?.text.isNullOrEmpty()) {
                CountryCatalog.matchPrefix(
                    loginCountryCatalog,
                    formatted,
                    selectedLoginCountry,
                )?.let {
                    selectedLoginCountry = it
                    applyCountryUi(it)
                }
                views.etLoginInput()?.setText(formatted)
                views.etLoginInput()?.setSelection(views.etLoginInput()?.text?.length ?: 0)
            }
            btnUseSim?.visibility = View.VISIBLE
            btnUseSim?.let { it.text = it.context.getString(R.string.ui_logincountryphoneflow_use_sim, formatted) }
            btnUseSim?.setOnClickListener {
                views.etLoginInput()?.setText(formatted)
                views.etLoginInput()?.setSelection(views.etLoginInput()?.text?.length ?: 0)
                CountryCatalog.matchPrefix(
                    loginCountryCatalog,
                    formatted,
                    selectedLoginCountry,
                )?.let {
                    selectedLoginCountry = it
                    applyCountryUi(it)
                }
                btnSubmit.requestFocus()
            }
        } else {
            btnUseSim?.visibility = View.GONE
            if (views.etLoginInput()?.text.isNullOrEmpty()) {
                selectedLoginCountry?.let { country ->
                    views.etLoginInput()?.setText(country.formattedCallingCode)
                    views.etLoginInput()?.setSelection(views.etLoginInput()?.text?.length ?: 0)
                }
            }
        }
    }

    private fun attachLoginPhonePrefixSync(applyCountryUi: (CountryEntry?) -> Unit) {
        views.etLoginInput()?.addTextChangedListener(
            object : android.text.TextWatcher {
                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int,
                ) {}

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int,
                ) {}

                override fun afterTextChanged(s: android.text.Editable?) {
                    val current = s?.toString().orEmpty()
                    val matched =
                        CountryCatalog.matchPrefix(
                            loginCountryCatalog,
                            current,
                            selectedLoginCountry,
                        )
                    if (matched != null && matched != selectedLoginCountry) {
                        selectedLoginCountry = matched
                        applyCountryUi(matched)
                    }
                }
            },
        )
    }

    private fun wireLoginCountryButton(
        btnCountry: Button?,
        applyCountryUi: (CountryEntry?) -> Unit,
    ) {
        btnCountry?.setOnClickListener {
            views.loginInputEngine()?.commitCurrentChar()
            CountrySelectDialog(
                context = activity,
                countries = loginCountryCatalog,
                selectedCountry = selectedLoginCountry,
                keypadTimeoutMs = telegramManager.keypadTimeoutMs,
            ) { picked ->
                val prev = selectedLoginCountry
                selectedLoginCountry = picked
                applyCountryUi(picked)
                val replaced =
                    CountryCatalog.replaceCallingCodePrefix(
                        currentInput = views.etLoginInput()?.text?.toString().orEmpty(),
                        previousCountry = prev,
                        newCountry = picked,
                        entries = loginCountryCatalog,
                    )
                val formatted = PhoneNumberNormalizer.formatForDisplay(replaced)
                views.etLoginInput()?.setText(formatted)
                views.etLoginInput()?.setSelection(views.etLoginInput()?.text?.length ?: 0)
                views.etLoginInput()?.requestFocus()
            }.show()
        }
    }
}
