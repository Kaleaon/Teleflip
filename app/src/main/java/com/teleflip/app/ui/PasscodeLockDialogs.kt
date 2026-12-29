package com.teleflip.app.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.teleflip.app.R
import com.teleflip.app.Screen
import com.teleflip.app.model.UiText
import com.teleflip.app.report.CoroutineFailureHandler
import com.teleflip.app.security.PasscodeManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Passcode lock dialogs + unlock screen.
 *
 * CODE-01 slice 3 (standards gap list §5): the third extraction out
 * of `MainActivity` — the passcode unlock screen, the dots display,
 * the unlock attempt, and the passcode settings dialogs.
 * `MainActivity` keeps the passcode entry field and the unlock method
 * itself (the `NavigationInterceptorTest` Robolectric suite reaches
 * both by reflection), the post-unlock continuation, and the host
 * behaviours behind [PasscodeLockHost]; the entry value and the PIN
 * length arrive as lambdas / a value, and the toasts go through
 * [notify].
 */
interface PasscodeLockHost {
    fun navigateToPasscode(render: () -> Unit)

    fun setCurrentScreen(screen: Screen)

    fun showMainOrLogin()

    fun onPasscodeReset()

    fun onUnlocked()

    fun activePasscodeLockBinding(): PasscodeLockBinding?

    fun swapScreenBinding(binding: PasscodeLockBinding)
}

internal fun buildPasscodeResetSpec(): DeletionPromptSpec =
    DeletionPromptSpec(
        title = "Forgot Passcode?",
        message =
            "To reset your passcode, you will need to log out and sign in again. " +
                "All local passcode settings will be cleared.",
        confirmLabel = "Log Out & Reset",
        cancelLabel = "Cancel",
        scopes =
            listOf(
                DeletionScopeOption(
                    label = "Log out and reset passcode",
                    description = "",
                    revoke = false,
                ),
            ),
        defaultScopeIndex = 0,
    )

class PasscodeLockDialogs(
    private val activity: AppCompatActivity,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val host: PasscodeLockHost,
    private val mainContainer: FrameLayout,
    private val softkeyManager: SoftkeyManager,
    private val getPasscodeEntry: () -> String,
    private val setPasscodeEntry: (String) -> Unit,
    private val passcodePinLength: Int,
) {
    private val binding: PasscodeLockBinding?
        get() = host.activePasscodeLockBinding()
    private val tvPasscodeDots: TextView?
        get() = binding?.tvPasscodeDots
    private val tvPasscodeError: TextView?
        get() = binding?.tvPasscodeError
    private val btnPasscodeForgot: Button?
        get() = binding?.btnPasscodeForgot
    private var isUnlockInFlight: Boolean = false
    private var isPasscodeUpdateInFlight: Boolean = false
    private var canUseBiometric: Boolean = false

    internal var mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate
    internal var validationDispatcher: CoroutineDispatcher = Dispatchers.Default
    internal var canAuthenticateBiometric: (Context) -> Boolean = PasscodeManager::canAuthenticate
    internal var promptBiometricUnlock: (AppCompatActivity, () -> Unit, (String) -> Unit) -> Unit =
        { targetActivity, onSuccess, onError ->
            PasscodeManager.promptBiometricUnlock(
                activity = targetActivity,
                onSuccess = onSuccess,
                onError = onError,
            )
        }

    fun showPasscodeUnlockScreen() {
        host.navigateToPasscode {
            renderPasscodeUnlockScreen()
        }
    }

    fun renderPasscodeUnlockScreen() {
        isUnlockInFlight = false
        val view = LayoutInflater.from(activity).inflate(R.layout.view_passcode_lock, mainContainer, false)
        val lockBinding = PasscodeLockBinding(view)
        host.swapScreenBinding(lockBinding)
        host.setCurrentScreen(Screen.PASSCODE_LOCK)
        activity.findViewById<View>(R.id.layout_audio_mini_player)?.visibility = View.GONE

        setPasscodeEntry("")

        val btnForgot = lockBinding.btnPasscodeForgot
        btnForgot?.setOnClickListener { showForgotPasscodeDialog() }
        btnForgot?.setOnFocusChangeListener { _, _ -> updateLockScreenSoftkeys() }

        canUseBiometric = canAuthenticateBiometric(activity)
        bindLockScreenKeypad(view, canUseBiometric)
        updatePasscodeDotsDisplay()
        focusPasscodeDots()

        if (canUseBiometric) {
            triggerBiometricUnlock()
        }
    }

    private fun bindLockScreenKeypad(
        view: View,
        canUseBiometric: Boolean,
    ) {
        val digitButtonIds =
            listOf(
                R.id.btn_pin_0 to "0",
                R.id.btn_pin_1 to "1",
                R.id.btn_pin_2 to "2",
                R.id.btn_pin_3 to "3",
                R.id.btn_pin_4 to "4",
                R.id.btn_pin_5 to "5",
                R.id.btn_pin_6 to "6",
                R.id.btn_pin_7 to "7",
                R.id.btn_pin_8 to "8",
                R.id.btn_pin_9 to "9",
            )
        for ((buttonId, digit) in digitButtonIds) {
            view.findViewById<Button>(buttonId)?.apply {
                isFocusable = false
                setOnClickListener { onDigitPressed(digit) }
            }
        }
        view.findViewById<Button>(R.id.btn_pin_clear)?.apply {
            isFocusable = false
            setOnClickListener { onBackspacePressed() }
        }
        view.findViewById<Button>(R.id.btn_pin_biometric)?.apply {
            isFocusable = false
            visibility = if (canUseBiometric) View.VISIBLE else View.INVISIBLE
            setOnClickListener { triggerBiometricUnlock() }
        }
    }

    fun isBiometricAvailable(): Boolean = canUseBiometric

    fun triggerBiometricUnlock() {
        if (isUnlockInFlight || !canUseBiometric) return
        promptBiometricUnlock(
            activity,
            {
                tvPasscodeError?.text = ""
                host.showMainOrLogin()
            },
            { err ->
                if (err.isNotBlank()) {
                    tvPasscodeError?.text = err
                }
            },
        )
    }

    private fun showForgotPasscodeDialog() {
        var confirmed = false
        DestructiveActionDialog(
            context = activity,
            spec = buildPasscodeResetSpec(),
            onConfirm = {
                confirmed = true
                host.onPasscodeReset()
            },
        ).apply {
            setOnDismissListener {
                if (!confirmed) {
                    focusPasscodeDots()
                }
            }
            show()
        }
    }

    private fun updateLockScreenSoftkeys() {
        val isForgotFocused = isForgotButtonFocused()
        val entryLength = getPasscodeEntry().length
        val centerLabel =
            when {
                isForgotFocused -> "Log Out"
                entryLength == passcodePinLength -> "Unlock"
                canUseBiometric && entryLength == 0 -> "Bio"
                else -> ""
            }
        softkeyManager.update(
            left = "Forgot",
            center = centerLabel,
            right = "Clear",
            onLeft = { showForgotPasscodeDialog() },
            onCenter = {
                when {
                    isUnlockInFlight -> Unit
                    isForgotButtonFocused() -> performForgotClick()
                    getPasscodeEntry().length == passcodePinLength -> attemptPasscodeUnlock()
                    canUseBiometric && getPasscodeEntry().isEmpty() -> triggerBiometricUnlock()
                }
            },
            onRight = { onBackspacePressed() },
        )
    }

    fun onDigitPressed(digit: String) {
        if (isUnlockInFlight) return
        val current = getPasscodeEntry()
        if (current.length < passcodePinLength) {
            val next = current + digit
            setPasscodeEntry(next)
            updatePasscodeDotsDisplay()
            if (next.length == passcodePinLength) {
                attemptPasscodeUnlock()
            }
        }
    }

    fun onBackspacePressed() {
        if (isUnlockInFlight) return
        val current = getPasscodeEntry()
        if (current.isNotEmpty()) {
            setPasscodeEntry(current.dropLast(1))
            updatePasscodeDotsDisplay()
        }
    }

    fun focusPasscodeDots() {
        tvPasscodeDots?.requestFocus()
        updateLockScreenSoftkeys()
    }

    fun focusForgotButton() {
        btnPasscodeForgot?.requestFocus()
        updateLockScreenSoftkeys()
    }

    fun isForgotButtonFocused(): Boolean {
        return btnPasscodeForgot?.hasFocus() == true
    }

    fun performForgotClick() {
        btnPasscodeForgot?.performClick()
    }

    fun updatePasscodeDotsDisplay() {
        val entry = getPasscodeEntry()
        val dots = StringBuilder()
        for (i in 0 until passcodePinLength) {
            if (i > 0) dots.append("   ")
            if (i < entry.length) {
                dots.append("●")
            } else {
                dots.append("○")
            }
        }
        tvPasscodeDots?.text = dots.toString()
        val enteredCount = entry.length
        tvPasscodeDots?.contentDescription = "$enteredCount of $passcodePinLength digits entered"
        if (entry.isEmpty()) {
            tvPasscodeError?.text = ""
        }
        updateLockScreenSoftkeys()
    }

    fun attemptPasscodeUnlock() {
        if (isUnlockInFlight) return
        val candidatePin = getPasscodeEntry()
        val currentBinding = binding
        isUnlockInFlight = true
        val job =
            activity.lifecycleScope.launch(mainDispatcher + CoroutineFailureHandler.handler("PasscodeLockDialogs")) {
                try {
                    val unlocked = PasscodeManager.unlockAsync(activity, candidatePin)
                    if (activity.isFinishing || activity.isDestroyed) return@launch
                    setPasscodeEntry("")
                    if (unlocked) {
                        tvPasscodeError?.text = ""
                        host.onUnlocked()
                    } else {
                        updatePasscodeDotsDisplay()
                        val errorMsg = "Incorrect PIN. Try again."
                        if (tvPasscodeError?.text?.toString() == errorMsg) {
                            tvPasscodeError?.text = ""
                        }
                        tvPasscodeError?.text = errorMsg
                    }
                } finally {
                    isUnlockInFlight = false
                    currentBinding?.unlockJob = null
                }
            }
        currentBinding?.unlockJob = job
    }

    private fun launchSetPasscode(
        pin: String,
        successMessage: String,
        onChanged: () -> Unit,
    ) {
        if (isPasscodeUpdateInFlight) return
        isPasscodeUpdateInFlight = true
        activity.lifecycleScope.launch(mainDispatcher + CoroutineFailureHandler.handler("PasscodeLockDialogs")) {
            try {
                PasscodeManager.setPasscodeAsync(activity, pin)
                if (activity.isFinishing || activity.isDestroyed) return@launch
                notify(successMessage, false)
                onChanged()
            } finally {
                isPasscodeUpdateInFlight = false
            }
        }
    }

    fun showPasscodeSettingsDialog(onChanged: () -> Unit) {
        commitInputEngines()
        val isEnabled = PasscodeManager.isEnabled(activity)
        val options = mutableListOf<MenuOption>()
        if (!isEnabled) {
            options.add(
                MenuOption(1, UiText.resource(R.string.menu_passcode_lock_dialogs_enable_4_digit_passcode)) {
                    promptNewPasscode { pin ->
                        launchSetPasscode(pin, "Passcode lock enabled", onChanged)
                    }
                },
            )
        } else {
            options.add(
                MenuOption(1, UiText.resource(R.string.menu_passcode_lock_dialogs_lock_now)) {
                    if (PasscodeManager.isEnabled(activity)) {
                        PasscodeManager.lock()
                        showPasscodeUnlockScreen()
                    }
                },
            )
            options.add(
                MenuOption(2, UiText.resource(R.string.menu_passcode_lock_dialogs_change_passcode)) {
                    promptVerifyCurrentPasscode {
                        promptNewPasscode { pin ->
                            launchSetPasscode(pin, "Passcode updated successfully", onChanged)
                        }
                    }
                },
            )
            val timeoutLabel = PasscodeManager.getAutoLockLabel(activity)
            options.add(
                MenuOption(3, UiText.resource(R.string.menu_passcode_lock_dialogs_auto_lock, timeoutLabel)) {
                    showAutoLockTimeoutDialog {
                        onChanged()
                    }
                },
            )
            options.add(
                MenuOption(4, UiText.resource(R.string.menu_passcode_lock_dialogs_turn_off_passcode_lock)) {
                    promptVerifyCurrentPasscode {
                        PasscodeManager.disablePasscode(activity)
                        notify("Passcode lock disabled", false)
                        onChanged()
                    }
                },
            )
        }
        OptionsMenuDialog(activity, "🔒 Passcode Lock Settings", options).show()
    }

    private fun showAutoLockTimeoutDialog(onChanged: () -> Unit) {
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_passcode_lock_dialogs_immediately)) {
                    PasscodeManager.setAutoLockTimeoutSeconds(activity, PasscodeManager.TIMEOUT_IMMEDIATE)
                    notify("Auto-lock set to Immediately", false)
                    onChanged()
                },
                MenuOption(2, UiText.resource(R.string.menu_passcode_lock_dialogs_after_1_minute)) {
                    PasscodeManager.setAutoLockTimeoutSeconds(activity, PasscodeManager.TIMEOUT_1_MIN)
                    notify("Auto-lock set to 1 minute", false)
                    onChanged()
                },
                MenuOption(3, UiText.resource(R.string.menu_passcode_lock_dialogs_after_5_minutes)) {
                    PasscodeManager.setAutoLockTimeoutSeconds(activity, PasscodeManager.TIMEOUT_5_MIN)
                    notify("Auto-lock set to 5 minutes", false)
                    onChanged()
                },
            )
        OptionsMenuDialog(activity, "⏱️ Auto-Lock Timeout", options).show()
    }

    private fun promptVerifyCurrentPasscode(onSuccess: () -> Unit) {
        PasscodeDialog(
            context = activity,
            title = "Enter Current Passcode",
            subtitle = "Enter your current 4-digit PIN",
            confirmLabel = "Verify",
            pinLength = passcodePinLength,
            validateAsync = { pin ->
                if (PasscodeManager.verifyPasscodeAsync(activity, pin)) null else "Incorrect passcode"
            },
            validationDispatcher = validationDispatcher,
            onConfirmed = { onSuccess() },
        ).show()
    }

    private fun promptNewPasscode(onSuccess: (String) -> Unit) {
        PasscodeDialog(
            context = activity,
            title = "Set 4-Digit Passcode",
            subtitle = "Enter a new 4-digit PIN",
            confirmLabel = "Next",
            pinLength = passcodePinLength,
            onConfirmed = { pin ->
                promptConfirmPasscode(pin, onSuccess)
            },
        ).show()
    }

    private fun promptConfirmPasscode(
        expectedPin: String,
        onSuccess: (String) -> Unit,
    ) {
        PasscodeDialog(
            context = activity,
            title = "Confirm Passcode",
            subtitle = "Re-enter your 4-digit PIN",
            confirmLabel = "Confirm",
            pinLength = passcodePinLength,
            validate = { confirmPin ->
                if (confirmPin == expectedPin) null else "Passcodes do not match"
            },
            onConfirmed = { onSuccess(expectedPin) },
        ).show()
    }
}
