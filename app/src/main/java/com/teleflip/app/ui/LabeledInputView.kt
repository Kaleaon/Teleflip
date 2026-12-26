package com.teleflip.app.ui

import android.content.Context
import android.graphics.Rect
import android.text.TextWatcher
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.autofill.AutofillManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.teleflip.app.R

class LabeledInputView
    @JvmOverloads
    constructor(
        context: Context,
        attrs: AttributeSet? = null,
        defStyleAttr: Int = 0,
    ) : LinearLayout(context, attrs, defStyleAttr) {
        val labelView: TextView
        val modeView: TextView
        val editText: EditText
        val errorView: TextView

        val inputView: EditText
            get() = editText

        val modeIndicatorView: TextView
            get() = modeView

        var text: String
            get() = editText.text?.toString() ?: ""
            set(value) {
                editText.setText(value)
            }

        var labelText: CharSequence?
            get() = labelView.text
            set(value) {
                labelView.text = value
                labelView.visibility = if (value.isNullOrEmpty()) View.GONE else View.VISIBLE
            }

        var errorText: CharSequence?
            get() = errorView.text
            set(value) {
                errorView.text = value
                errorView.visibility = if (value.isNullOrEmpty()) View.GONE else View.VISIBLE
            }

        var inputModeText: CharSequence?
            get() = modeView.text
            set(value) {
                modeView.text = value
                modeView.visibility = if (value.isNullOrEmpty()) View.GONE else View.VISIBLE
            }

        private var isEditTextInitialized = false
        private var currentAutofillPurpose: AutofillPurpose? = null
        private val focusChangeListeners = mutableListOf<OnFocusChangeListener>()

        init {
            orientation = VERTICAL
            descendantFocusability = FOCUS_AFTER_DESCENDANTS
            isFocusable = true
            isFocusableInTouchMode = true
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            LayoutInflater.from(context).inflate(R.layout.view_labeled_input, this, true)

            labelView = findViewById(R.id.tv_labeled_input_label)
            modeView = findViewById(R.id.tv_labeled_input_mode)
            editText = findViewById(R.id.et_labeled_input_field)
            errorView = findViewById(R.id.tv_labeled_input_error)
            isEditTextInitialized = true

            if (labelView.id == View.NO_ID || labelView.id == R.id.tv_labeled_input_label) {
                labelView.id = View.generateViewId()
            }
            if (editText.id == View.NO_ID || editText.id == R.id.et_labeled_input_field) {
                editText.id = View.generateViewId()
            }

            labelView.labelFor = editText.id

            editText.nextFocusUpId = nextFocusUpId
            editText.nextFocusDownId = nextFocusDownId
            editText.nextFocusLeftId = nextFocusLeftId
            editText.nextFocusRightId = nextFocusRightId
            editText.nextFocusForwardId = nextFocusForwardId

            editText.onFocusChangeListener =
                OnFocusChangeListener { v, hasFocus ->
                    focusChangeListeners.toList().forEach { it.onFocusChange(v, hasFocus) }
                }

            if (attrs != null) {
                val a = context.theme.obtainStyledAttributes(attrs, R.styleable.LabeledInputView, defStyleAttr, 0)
                try {
                    labelText = a.getString(R.styleable.LabeledInputView_inputLabel)
                    val hint = a.getString(R.styleable.LabeledInputView_inputHint)
                    if (!hint.isNullOrEmpty()) {
                        editText.hint = hint
                    }
                    val type = a.getInt(R.styleable.LabeledInputView_inputType, -1)
                    if (type != -1) {
                        editText.inputType = type
                    }
                    if (a.hasValue(R.styleable.LabeledInputView_inputSingleLine)) {
                        editText.isSingleLine = a.getBoolean(R.styleable.LabeledInputView_inputSingleLine, false)
                    }
                    val maxLines = a.getInt(R.styleable.LabeledInputView_inputMaxLines, -1)
                    if (maxLines != -1) {
                        editText.maxLines = maxLines
                    }
                    if (a.hasValue(R.styleable.LabeledInputView_inputAutofillHint)) {
                        val autofillHintValue = a.getInt(R.styleable.LabeledInputView_inputAutofillHint, 0)
                        setAutofillPurpose(AutofillPurpose.fromAttrValue(autofillHintValue))
                    }
                } finally {
                    a.recycle()
                }
            }
        }

        override fun setNextFocusUpId(nextFocusUpId: Int) {
            super.setNextFocusUpId(nextFocusUpId)
            if (isEditTextInitialized) {
                editText.nextFocusUpId = nextFocusUpId
            }
        }

        override fun setNextFocusDownId(nextFocusDownId: Int) {
            super.setNextFocusDownId(nextFocusDownId)
            if (isEditTextInitialized) {
                editText.nextFocusDownId = nextFocusDownId
            }
        }

        override fun setNextFocusLeftId(nextFocusLeftId: Int) {
            super.setNextFocusLeftId(nextFocusLeftId)
            if (isEditTextInitialized) {
                editText.nextFocusLeftId = nextFocusLeftId
            }
        }

        override fun setNextFocusRightId(nextFocusRightId: Int) {
            super.setNextFocusRightId(nextFocusRightId)
            if (isEditTextInitialized) {
                editText.nextFocusRightId = nextFocusRightId
            }
        }

        override fun setNextFocusForwardId(nextFocusForwardId: Int) {
            super.setNextFocusForwardId(nextFocusForwardId)
            if (isEditTextInitialized) {
                editText.nextFocusForwardId = nextFocusForwardId
            }
        }

        override fun requestFocus(
            direction: Int,
            previouslyFocusedRect: Rect?,
        ): Boolean {
            return editText.requestFocus(direction, previouslyFocusedRect)
        }

        override fun hasFocus(): Boolean {
            return editText.hasFocus() || super.hasFocus()
        }

        fun addOnFocusChangeListener(listener: OnFocusChangeListener) {
            if (!focusChangeListeners.contains(listener)) {
                focusChangeListeners.add(listener)
            }
        }

        fun removeOnFocusChangeListener(listener: OnFocusChangeListener) {
            focusChangeListeners.remove(listener)
        }

        fun addTextChangedListener(watcher: TextWatcher) {
            editText.addTextChangedListener(watcher)
        }

        fun setSelection(index: Int) {
            editText.setSelection(index)
        }

        fun setError(error: CharSequence?) {
            errorText = error
        }

        fun setAutofillPurpose(purpose: AutofillPurpose?) {
            val previousPurpose = currentAutofillPurpose
            currentAutofillPurpose = purpose
            if (purpose != null) {
                editText.setAutofillHints(purpose.hint)
                editText.importantForAutofill = IMPORTANT_FOR_AUTOFILL_YES
            } else {
                editText.setAutofillHints()
                editText.importantForAutofill = IMPORTANT_FOR_AUTOFILL_AUTO
            }
            if (previousPurpose != purpose && editText.isAttachedToWindow) {
                notifyAutofillPurposeChanged(purpose)
            }
        }

        private fun notifyAutofillPurposeChanged(purpose: AutofillPurpose?) {
            val autofillManager = context.getSystemService(AutofillManager::class.java) ?: return
            if (!autofillManager.isEnabled) return
            autofillManager.cancel()
            if (purpose != null && editText.hasFocus()) {
                autofillManager.notifyViewEntered(editText)
            }
        }
    }
