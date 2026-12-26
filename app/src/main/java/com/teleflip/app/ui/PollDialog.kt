package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilitySemantics
import com.teleflip.app.input.KeypadInputEngine

class PollDialog(
    context: Context,
    private val timeoutMs: Long = KeypadInputEngine.readTimeoutMs(context),
    // C10 request-poll buttons: true forces a quiz, false forces
    // a regular poll, null lets the user toggle as before.
    private val forcedQuiz: Boolean? = null,
    private val onCreatePoll: (
        question: String,
        options: List<String>,
        isAnonymous: Boolean,
        isQuiz: Boolean,
        correctOptionIndex: Int,
        explanation: String,
        allowsMultipleAnswers: Boolean,
        allowAddingOptions: Boolean,
    ) -> Unit,
) : BaseDialog(context) {
    constructor(
        context: Context,
        timeoutMs: Long = KeypadInputEngine.readTimeoutMs(context),
        onCreatePoll: (question: String, options: List<String>, isAnonymous: Boolean) -> Unit,
    ) : this(
        context = context,
        timeoutMs = timeoutMs,
        onCreatePoll = { question, options, isAnonymous, _, _, _, _, _ ->
            onCreatePoll(question, options, isAnonymous)
        },
    )

    private val engines = mutableMapOf<Int, KeypadInputEngine>()
    private var isAnonymous = true
    private var isQuiz = forcedQuiz ?: false
    private var correctOptionIndex = 0
    private var allowsMultipleAnswers = false
    private var allowAddingOptions = false
    private var currentStep = 1
    private var tvError: TextView? = null

    override fun getErrorTextView(): TextView? = tvError

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_create_poll)
        setupDismissKeys()

        tvError = findViewById(R.id.tv_poll_error)

        val livQuestion = findViewById<LabeledInputView>(R.id.liv_poll_question)
        val livOpt1 = findViewById<LabeledInputView>(R.id.liv_poll_opt1)
        val livOpt2 = findViewById<LabeledInputView>(R.id.liv_poll_opt2)
        val livOpt3 = findViewById<LabeledInputView>(R.id.liv_poll_opt3)
        val livOpt4 = findViewById<LabeledInputView>(R.id.liv_poll_opt4)
        val livExplanation = findViewById<LabeledInputView>(R.id.liv_poll_explanation)

        val etQuestion = livQuestion?.editText

        val btnNext = findViewById<Button>(R.id.btn_poll_next)
        val btnCancel = findViewById<Button>(R.id.btn_poll_cancel)

        val btnAnon = findViewById<Button>(R.id.btn_poll_anonymous_toggle)
        val btnModeToggle = findViewById<Button>(R.id.btn_poll_mode_toggle)
        val btnCorrectChoice = findViewById<Button>(R.id.btn_poll_correct_choice)
        val btnMultipleAnswersToggle = findViewById<Button>(R.id.btn_poll_multiple_answers_toggle)
        val btnAddOptionsToggle = findViewById<Button>(R.id.btn_poll_add_options_toggle)
        val btnSubmit = findViewById<Button>(R.id.btn_poll_submit)
        val btnBack = findViewById<Button>(R.id.btn_poll_back)

        val focusChangeListener =
            View.OnFocusChangeListener { _, _ ->
                updateSoftkeys()
            }

        val labeledInputs = listOfNotNull(livQuestion, livOpt1, livOpt2, livOpt3, livOpt4, livExplanation)
        bindInputEngines(labeledInputs, focusChangeListener)

        listOfNotNull(
            btnNext,
            btnCancel,
            btnAnon,
            btnModeToggle,
            btnCorrectChoice,
            btnMultipleAnswersToggle,
            btnAddOptionsToggle,
            btnSubmit,
            btnBack,
        ).forEach {
            it.onFocusChangeListener = focusChangeListener
        }

        window?.decorView?.viewTreeObserver?.addOnGlobalFocusChangeListener { _, _ ->
            updateSoftkeys()
        }

        btnNext?.setOnClickListener {
            handleNextStep()
        }

        btnCancel?.setOnClickListener {
            commitAllKeypadEngines()
            dismiss()
        }

        updatePollOptionToggles(btnAnon, btnModeToggle, btnMultipleAnswersToggle, btnAddOptionsToggle)

        btnAnon?.setOnClickListener {
            isAnonymous = !isAnonymous
            updatePollOptionToggles(btnAnon, btnModeToggle, btnMultipleAnswersToggle, btnAddOptionsToggle)
        }

        if (forcedQuiz != null) {
            btnModeToggle?.isEnabled = false
            btnModeToggle?.isFocusable = false
        }
        btnModeToggle?.setOnClickListener {
            if (forcedQuiz != null) return@setOnClickListener
            isQuiz = !isQuiz
            updatePollOptionToggles(btnAnon, btnModeToggle, btnMultipleAnswersToggle, btnAddOptionsToggle)
            updateStepViews()
        }

        btnCorrectChoice?.setOnClickListener {
            val opts = getValidOptions()
            if (opts.isNotEmpty()) {
                correctOptionIndex = (correctOptionIndex + 1) % opts.size
                updateCorrectChoiceButtonText()
            }
        }

        btnMultipleAnswersToggle?.setOnClickListener {
            allowsMultipleAnswers = !allowsMultipleAnswers
            updatePollOptionToggles(btnAnon, btnModeToggle, btnMultipleAnswersToggle, btnAddOptionsToggle)
        }

        btnAddOptionsToggle?.setOnClickListener {
            allowAddingOptions = !allowAddingOptions
            updatePollOptionToggles(btnAnon, btnModeToggle, btnMultipleAnswersToggle, btnAddOptionsToggle)
        }

        btnBack?.setOnClickListener {
            handleBackOrCancel()
        }

        btnSubmit?.setOnClickListener {
            handleSubmit()
        }

        updateStepViews()
        etQuestion?.requestFocus()
        updateSoftkeys()
    }

    private fun updatePollOptionToggles(
        btnAnon: Button?,
        btnModeToggle: Button?,
        btnMultipleAnswersToggle: Button?,
        btnAddOptionsToggle: Button?,
    ) {
        btnAnon?.text = if (isAnonymous) "☑ Anonymous Voting: ON" else "☐ Anonymous Voting: OFF"
        AccessibilitySemantics.applyToggle(
            view = btnAnon,
            checked = isAnonymous,
            role = AccessibilitySemantics.ToggleRole.CHECK_BOX,
            label = "Anonymous Voting",
        )

        btnModeToggle?.text =
            if (forcedQuiz != null) {
                if (isQuiz) "Poll Type: 💡 Trivia Quiz (bot request)" else "Poll Type: 📊 Regular Survey (bot request)"
            } else {
                if (isQuiz) "Poll Type: 💡 Trivia Quiz" else "Poll Type: 📊 Regular Survey"
            }
        AccessibilitySemantics.applyToggle(
            view = btnModeToggle,
            checked = isQuiz,
            role = AccessibilitySemantics.ToggleRole.SWITCH,
            label = "Poll Type",
            stateDescription = if (isQuiz) "Trivia Quiz" else "Regular Survey",
        )

        btnMultipleAnswersToggle?.text =
            if (allowsMultipleAnswers) "☑ Multiple Answers: ON" else "☐ Multiple Answers: OFF"
        AccessibilitySemantics.applyToggle(
            view = btnMultipleAnswersToggle,
            checked = allowsMultipleAnswers,
            role = AccessibilitySemantics.ToggleRole.CHECK_BOX,
            label = "Multiple Answers",
        )

        btnAddOptionsToggle?.text =
            if (allowAddingOptions) "☑ Others Can Add Options: ON" else "☐ Others Can Add Options: OFF"
        AccessibilitySemantics.applyToggle(
            view = btnAddOptionsToggle,
            checked = allowAddingOptions,
            role = AccessibilitySemantics.ToggleRole.CHECK_BOX,
            label = "Others Can Add Options",
        )
    }

    private fun bindInputEngines(
        labeledInputs: List<LabeledInputView>,
        focusChangeListener: View.OnFocusChangeListener,
    ) {
        labeledInputs.forEach { liv ->
            val field = liv.editText
            field.onFocusChangeListener = focusChangeListener
            field.doAfterTextChanged {
                if (field.error != null) {
                    field.error = null
                }
            }
            val engine =
                KeypadInputEngine(
                    editText = field,
                    modeIndicator = liv.modeView,
                    timeoutMs = timeoutMs,
                    onSymbolRequested = {
                        SymbolsDialog(context) { sym -> engines[field.id]?.insertSymbol(sym) }.show()
                    },
                    showModeIndicatorOnlyWhenFocused = true,
                )
            engines[field.id] = engine
            registerKeypadInput(field, engine)
        }
    }

    private fun handleNextStep() {
        commitAllKeypadEngines()
        if (validateStep1Inputs()) {
            clearDialogError()
            currentStep = 2
            updateStepViews()
            if (forcedQuiz == null) {
                findViewById<Button>(R.id.btn_poll_mode_toggle)?.requestFocus()
            } else if (isQuiz) {
                findViewById<Button>(R.id.btn_poll_correct_choice)?.requestFocus()
            } else {
                findViewById<Button>(R.id.btn_poll_multiple_answers_toggle)?.requestFocus()
            }
            updateSoftkeys()
        }
    }

    private fun handleSubmit() {
        commitAllKeypadEngines()
        if (!validateStep1Inputs()) {
            return
        }
        clearDialogError()
        val question =
            findViewById<LabeledInputView>(R.id.liv_poll_question)?.editText?.text?.toString()?.trim().orEmpty()
        val opts = getValidOptions()
        val explanation =
            findViewById<LabeledInputView>(R.id.liv_poll_explanation)?.editText?.text?.toString()?.trim().orEmpty()

        dismiss()
        val safeCorrectIndex =
            if (isQuiz && opts.isNotEmpty()) {
                correctOptionIndex.coerceIn(0, opts.size - 1)
            } else {
                -1
            }
        onCreatePoll(
            question,
            opts,
            isAnonymous,
            isQuiz,
            safeCorrectIndex,
            if (isQuiz) explanation else "",
            if (!isQuiz) allowsMultipleAnswers else false,
            if (!isQuiz) allowAddingOptions else false,
        )
    }

    private fun validateStep1Inputs(): Boolean {
        val etQuestion = findViewById<LabeledInputView>(R.id.liv_poll_question)?.editText
        val etOpt1 = findViewById<LabeledInputView>(R.id.liv_poll_opt1)?.editText
        val etOpt2 = findViewById<LabeledInputView>(R.id.liv_poll_opt2)?.editText
        val etOpt3 = findViewById<LabeledInputView>(R.id.liv_poll_opt3)?.editText
        val etOpt4 = findViewById<LabeledInputView>(R.id.liv_poll_opt4)?.editText

        clearDialogError()
        etQuestion?.error = null
        etOpt1?.error = null
        etOpt2?.error = null
        etOpt3?.error = null
        etOpt4?.error = null

        val question = etQuestion?.text?.toString()?.trim().orEmpty()
        val opt1 = etOpt1?.text?.toString()?.trim().orEmpty()
        val opt2 = etOpt2?.text?.toString()?.trim().orEmpty()
        val opts = getValidOptions()

        val isValid =
            when {
                question.isBlank() -> {
                    val errorMsg = "Question cannot be empty"
                    etQuestion?.error = errorMsg
                    showDialogError("Please enter a poll question", etQuestion)
                    Toast.makeText(context, errorMsg, Toast.LENGTH_SHORT).show()
                    false
                }
                opts.size < 2 -> {
                    val errorMsg = "At least 2 options required"
                    val targetField =
                        when {
                            opt1.isBlank() -> etOpt1
                            opt2.isBlank() -> etOpt2
                            else -> etOpt1
                        }
                    targetField?.error = errorMsg
                    showDialogError("Please enter at least 2 poll options", targetField ?: etOpt1)
                    Toast.makeText(context, errorMsg, Toast.LENGTH_SHORT).show()
                    false
                }
                else -> {
                    clearDialogError()
                    true
                }
            }

        return isValid
    }

    private fun getValidOptions(): List<String> {
        return listOfNotNull(
            findViewById<LabeledInputView>(R.id.liv_poll_opt1)?.editText?.text?.toString()?.trim(),
            findViewById<LabeledInputView>(R.id.liv_poll_opt2)?.editText?.text?.toString()?.trim(),
            findViewById<LabeledInputView>(R.id.liv_poll_opt3)?.editText?.text?.toString()?.trim(),
            findViewById<LabeledInputView>(R.id.liv_poll_opt4)?.editText?.text?.toString()?.trim(),
        ).filter { it.isNotBlank() }
    }

    private fun updateCorrectChoiceButtonText() {
        val opts = getValidOptions()
        if (opts.isEmpty()) return
        if (correctOptionIndex !in opts.indices) {
            correctOptionIndex = 0
        }
        findViewById<Button>(R.id.btn_poll_correct_choice)?.text =
            context.getString(R.string.ui_poll_correct_answer, correctOptionIndex + 1, opts[correctOptionIndex])
    }

    private fun updateStepViews() {
        val layoutStep1 = findViewById<LinearLayout>(R.id.layout_step1)
        val layoutStep2 = findViewById<LinearLayout>(R.id.layout_step2)
        val tvStepTitle = findViewById<TextView>(R.id.tv_poll_step_title)
        val tvQuestionSummary = findViewById<TextView>(R.id.tv_poll_step2_question_summary)
        val layoutQuizSettings = findViewById<LinearLayout>(R.id.layout_quiz_settings)
        val layoutRegularSettings = findViewById<LinearLayout>(R.id.layout_regular_settings)
        val btnModeToggle = findViewById<Button>(R.id.btn_poll_mode_toggle)
        val btnSubmit = findViewById<Button>(R.id.btn_poll_submit)
        val etQuestion = findViewById<LabeledInputView>(R.id.liv_poll_question)?.editText

        if (currentStep == 1) {
            layoutStep1?.visibility = View.VISIBLE
            layoutStep2?.visibility = View.GONE
            tvStepTitle?.setText(R.string.ui_polldialog_create_poll_step_1_2)
        } else {
            layoutStep1?.visibility = View.GONE
            layoutStep2?.visibility = View.VISIBLE
            tvStepTitle?.setText(R.string.ui_polldialog_poll_settings_step_2_2)

            val q = etQuestion?.text?.toString()?.trim().orEmpty()
            tvQuestionSummary?.let { it.text = it.context.getString(R.string.ui_polldialog_q, q) }

            updateCorrectChoiceButtonText()

            if (isQuiz) {
                layoutQuizSettings?.visibility = View.VISIBLE
                layoutRegularSettings?.visibility = View.GONE
                btnModeToggle?.nextFocusDownId = R.id.btn_poll_correct_choice
                btnSubmit?.nextFocusUpId = R.id.liv_poll_explanation
            } else {
                layoutQuizSettings?.visibility = View.GONE
                layoutRegularSettings?.visibility = View.VISIBLE
                btnModeToggle?.nextFocusDownId = R.id.btn_poll_multiple_answers_toggle
                btnSubmit?.nextFocusUpId = R.id.btn_poll_add_options_toggle
            }
            if (forcedQuiz != null) {
                // The mode toggle is disabled; route D-pad focus
                // around it so no press lands on a dead row.
                val belowToggle = if (isQuiz) R.id.btn_poll_correct_choice else R.id.btn_poll_multiple_answers_toggle
                findViewById<Button>(R.id.btn_poll_anonymous_toggle)?.nextFocusDownId = belowToggle
                findViewById<Button>(belowToggle)?.nextFocusUpId = R.id.btn_poll_anonymous_toggle
            }
        }
        updateSoftkeys()
    }

    private fun updateSoftkeys() {
        val isFirstStep = currentStep == 1
        val rightLabel = if (isFirstStep) "Cancel" else "Back"
        val focused = currentFocus
        if (focused is EditText) {
            setupSoftkeys(
                left = "Clear",
                center = if (isFirstStep) "Next" else "Submit",
                right = rightLabel,
                onLeft = {
                    engines[focused.id]?.commitCurrentChar()
                    focused.setText("")
                },
                onCenter = {
                    commitAllKeypadEngines()
                    if (isFirstStep) {
                        findViewById<Button>(R.id.btn_poll_next)?.performClick()
                    } else {
                        findViewById<Button>(R.id.btn_poll_submit)?.performClick()
                    }
                    Unit
                },
                onRight = {
                    handleBackOrCancel()
                },
            )
        } else {
            setupSoftkeys(
                left = "",
                center = "Select",
                right = rightLabel,
                onLeft = null,
                onCenter = {
                    commitAllKeypadEngines()
                    val current = currentFocus
                    if (current is Button) {
                        current.performClick()
                    } else if (isFirstStep) {
                        findViewById<Button>(R.id.btn_poll_next)?.performClick()
                    } else {
                        findViewById<Button>(R.id.btn_poll_submit)?.performClick()
                    }
                    Unit
                },
                onRight = {
                    handleBackOrCancel()
                },
            )
        }
    }

    override fun onBackPressed() {
        handleBackOrCancel()
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (softkeyManager?.handleKeyEvent(keyCode, event) == true) {
            return true
        }

        if (isBackOrRightSoftKey(keyCode)) {
            handleBackOrCancel()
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

    private fun handleBackOrCancel() {
        commitAllKeypadEngines()
        if (currentStep == 2) {
            currentStep = 1
            updateStepViews()
            findViewById<LabeledInputView>(R.id.liv_poll_question)?.editText?.requestFocus()
            updateSoftkeys()
        } else {
            dismiss()
        }
    }
}
