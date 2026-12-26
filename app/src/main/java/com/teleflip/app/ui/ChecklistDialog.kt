// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.widget.doAfterTextChanged
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilitySemantics
import com.teleflip.app.input.KeypadInputEngine
import com.teleflip.app.model.ChecklistPolicy

class ChecklistDialog(
    context: Context,
    private val timeoutMs: Long = KeypadInputEngine.readTimeoutMs(context),
    private val onCreateChecklist: (
        title: String,
        tasks: List<String>,
        othersCanAddTasks: Boolean,
        othersCanMarkTasksAsDone: Boolean,
    ) -> Unit,
) : BaseDialog(context) {
    private val engines = mutableMapOf<Int, KeypadInputEngine>()
    private var othersCanMarkTasksAsDone = true
    private var othersCanAddTasks = true
    private var currentStep = 1
    private var tvError: TextView? = null

    override fun getErrorTextView(): TextView? = tvError

    override fun onStart() {
        super.onStart()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_create_checklist)
        setupDismissKeys()

        tvError = findViewById(R.id.tv_checklist_error)

        val livTitle = findViewById<LabeledInputView>(R.id.liv_checklist_title)
        val livTask1 = findViewById<LabeledInputView>(R.id.liv_checklist_task1)
        val livTask2 = findViewById<LabeledInputView>(R.id.liv_checklist_task2)
        val livTask3 = findViewById<LabeledInputView>(R.id.liv_checklist_task3)
        val livTask4 = findViewById<LabeledInputView>(R.id.liv_checklist_task4)

        val etTitle = livTitle?.editText

        val btnNext = findViewById<Button>(R.id.btn_checklist_next)
        val btnCancel = findViewById<Button>(R.id.btn_checklist_cancel)
        val btnOthersMark = findViewById<Button>(R.id.btn_checklist_others_mark_toggle)
        val btnOthersAdd = findViewById<Button>(R.id.btn_checklist_others_add_toggle)
        val btnSubmit = findViewById<Button>(R.id.btn_checklist_submit)
        val btnBack = findViewById<Button>(R.id.btn_checklist_back)

        val focusChangeListener = View.OnFocusChangeListener { _, _ -> updateSoftkeys() }

        bindInputEngines(
            listOfNotNull(livTitle, livTask1, livTask2, livTask3, livTask4),
            focusChangeListener,
        )

        listOfNotNull(btnNext, btnCancel, btnOthersMark, btnOthersAdd, btnSubmit, btnBack).forEach {
            it.onFocusChangeListener = focusChangeListener
        }

        window?.decorView?.viewTreeObserver?.addOnGlobalFocusChangeListener { _, _ ->
            updateSoftkeys()
        }

        btnNext?.setOnClickListener { handleNextStep() }
        btnCancel?.setOnClickListener {
            commitAllKeypadEngines()
            dismiss()
        }
        updatePermissionToggles(btnOthersMark, btnOthersAdd)
        btnOthersMark?.setOnClickListener {
            othersCanMarkTasksAsDone = !othersCanMarkTasksAsDone
            updatePermissionToggles(btnOthersMark, btnOthersAdd)
        }
        btnOthersAdd?.setOnClickListener {
            othersCanAddTasks = !othersCanAddTasks
            updatePermissionToggles(btnOthersMark, btnOthersAdd)
        }
        btnBack?.setOnClickListener { handleBackOrCancel() }
        btnSubmit?.setOnClickListener { handleSubmit() }

        updateStepViews()
        etTitle?.requestFocus()
        updateSoftkeys()
    }

    private fun updatePermissionToggles(
        btnOthersMark: Button?,
        btnOthersAdd: Button?,
    ) {
        btnOthersMark?.text =
            if (othersCanMarkTasksAsDone) {
                "☑ Others Can Mark Done: ON"
            } else {
                "☐ Others Can Mark Done: OFF"
            }
        AccessibilitySemantics.applyToggle(
            view = btnOthersMark,
            checked = othersCanMarkTasksAsDone,
            role = AccessibilitySemantics.ToggleRole.CHECK_BOX,
            label = "Others Can Mark Done",
        )
        btnOthersAdd?.text =
            if (othersCanAddTasks) {
                "☑ Others Can Add Tasks: ON"
            } else {
                "☐ Others Can Add Tasks: OFF"
            }
        AccessibilitySemantics.applyToggle(
            view = btnOthersAdd,
            checked = othersCanAddTasks,
            role = AccessibilitySemantics.ToggleRole.CHECK_BOX,
            label = "Others Can Add Tasks",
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
            findViewById<Button>(R.id.btn_checklist_others_mark_toggle)?.requestFocus()
            updateSoftkeys()
        }
    }

    private fun handleSubmit() {
        commitAllKeypadEngines()
        if (!validateStep1Inputs()) {
            return
        }
        clearDialogError()
        val title = findViewById<LabeledInputView>(R.id.liv_checklist_title)?.editText?.text?.toString()?.trim().orEmpty()
        val tasks = getValidTasks()
        dismiss()
        onCreateChecklist(title, tasks, othersCanAddTasks, othersCanMarkTasksAsDone)
    }

    private fun validateStep1Inputs(): Boolean {
        val etTitle = findViewById<LabeledInputView>(R.id.liv_checklist_title)?.editText
        val etTask1 = findViewById<LabeledInputView>(R.id.liv_checklist_task1)?.editText

        clearDialogError()
        etTitle?.error = null
        etTask1?.error = null

        val title = etTitle?.text?.toString()?.trim().orEmpty()
        val tasks = getValidTasks()
        val errorMsg = ChecklistPolicy.validateCreation(title, tasks)
        if (errorMsg != null) {
            val targetField = if (title.isEmpty()) etTitle else etTask1
            targetField?.error = errorMsg
            showDialogError(errorMsg, targetField)
            Toast.makeText(context, errorMsg, Toast.LENGTH_SHORT).show()
            return false
        }
        clearDialogError()
        return true
    }

    private fun getValidTasks(): List<String> =
        listOfNotNull(
            findViewById<LabeledInputView>(R.id.liv_checklist_task1)?.editText?.text?.toString()?.trim(),
            findViewById<LabeledInputView>(R.id.liv_checklist_task2)?.editText?.text?.toString()?.trim(),
            findViewById<LabeledInputView>(R.id.liv_checklist_task3)?.editText?.text?.toString()?.trim(),
            findViewById<LabeledInputView>(R.id.liv_checklist_task4)?.editText?.text?.toString()?.trim(),
        ).filter { it.isNotBlank() }

    private fun updateStepViews() {
        val layoutStep1 = findViewById<LinearLayout>(R.id.layout_checklist_step1)
        val layoutStep2 = findViewById<LinearLayout>(R.id.layout_checklist_step2)
        val tvStepTitle = findViewById<TextView>(R.id.tv_checklist_step_title)
        val tvSummary = findViewById<TextView>(R.id.tv_checklist_step2_summary)
        val etTitle = findViewById<LabeledInputView>(R.id.liv_checklist_title)?.editText

        if (currentStep == 1) {
            layoutStep1?.visibility = View.VISIBLE
            layoutStep2?.visibility = View.GONE
            tvStepTitle?.setText(R.string.ui_checklistdialog_create_checklist_step_1_2)
        } else {
            layoutStep1?.visibility = View.GONE
            layoutStep2?.visibility = View.VISIBLE
            tvStepTitle?.setText(R.string.ui_checklistdialog_checklist_permissions_step_2_2)
            val title = etTitle?.text?.toString()?.trim().orEmpty()
            val taskCount = getValidTasks().size
            val taskLabel = context.resources.getQuantityString(R.plurals.ui_checklist_tasks, taskCount, taskCount)
            tvSummary?.text = context.getString(R.string.ui_checklist_summary, title, taskLabel)
        }
        findViewById<ScrollView>(R.id.scroll_checklist_content)?.scrollTo(0, 0)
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
                        findViewById<Button>(R.id.btn_checklist_next)?.performClick()
                    } else {
                        findViewById<Button>(R.id.btn_checklist_submit)?.performClick()
                    }
                    Unit
                },
                onRight = { handleBackOrCancel() },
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
                        findViewById<Button>(R.id.btn_checklist_next)?.performClick()
                    } else {
                        findViewById<Button>(R.id.btn_checklist_submit)?.performClick()
                    }
                    Unit
                },
                onRight = { handleBackOrCancel() },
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
            findViewById<LabeledInputView>(R.id.liv_checklist_title)?.editText?.requestFocus()
            updateSoftkeys()
        } else {
            dismiss()
        }
    }
}
