package com.teleflip.app.ui

import android.content.Context
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilityAnnouncer

class DestructiveActionDialog(
    context: Context,
    private val spec: DeletionPromptSpec,
    private val onConfirm: (DeletionScopeOption) -> Unit,
    private val onCancel: (() -> Unit)? = null,
) : BaseDialog(context) {
    internal var selectedScopeIndex: Int = spec.defaultScopeIndex.coerceIn(0, (spec.scopes.size - 1).coerceAtLeast(0))
        private set

    override fun onStart() {
        super.onStart()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_destructive_action)

        val tvTitle = findViewById<TextView>(R.id.tv_destructive_title)
        val scrollMessage = findViewById<ScrollView>(R.id.scroll_destructive_message)
        val tvMessage = findViewById<TextView>(R.id.tv_destructive_message)
        val rgScopes = findViewById<RadioGroup>(R.id.rg_destructive_scopes)
        val tvScopeDesc = findViewById<TextView>(R.id.tv_destructive_scope_desc)
        val btnCancel = findViewById<Button>(R.id.btn_destructive_cancel)
        val btnConfirm = findViewById<Button>(R.id.btn_destructive_confirm)

        tvTitle?.text = spec.title
        tvMessage?.text = spec.message
        btnCancel?.text = spec.cancelLabel
        btnConfirm?.text = spec.confirmLabel

        setupScopeSelector(rgScopes, tvScopeDesc)
        configureInteractiveFocusNavigation(rgScopes, btnCancel, btnConfirm)
        scrollMessage?.let {
            registerDpadScroll(
                scrollView = it,
                requestInitialFocus = false,
                entryFocusView = { topInteractiveControl(rgScopes, btnCancel) },
            )
        }

        btnCancel?.setOnClickListener {
            onCancel?.invoke()
            dismiss()
        }
        btnConfirm?.setOnClickListener {
            val chosen = spec.scopes.getOrNull(selectedScopeIndex) ?: spec.scopes.first()
            dismiss()
            onConfirm(chosen)
        }

        applySoftkeyProfile(
            DialogSoftkeyProfile.Destructive(
                onCenter = {
                    val focused = currentFocus
                    when (focused) {
                        is RadioButton -> {
                            focused.isChecked = true
                        }
                        null -> {
                            btnCancel?.performClick()
                        }
                        else -> {
                            focused.performClick()
                        }
                    }
                },
                onCancel = {
                    onCancel?.invoke()
                    dismiss()
                },
            ),
        )

        // Always place initial keypad focus on Cancel to prevent accidental execution on double press.
        btnCancel?.requestFocus()
        btnCancel?.post {
            btnCancel.requestFocus()
            btnCancel.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED)
            val scopeAnnouncement =
                if (spec.scopes.size > 1) {
                    " Scope options: ${spec.scopes.joinToString(", ") { it.label }}."
                } else {
                    ""
                }
            AccessibilityAnnouncer.announce(
                btnCancel,
                "${spec.title} ${spec.message}$scopeAnnouncement Focus is on ${spec.cancelLabel}.",
            )
        }
    }

    private fun setupScopeSelector(
        rgScopes: RadioGroup?,
        tvScopeDesc: TextView?,
    ) {
        if (spec.scopes.size > 1 && rgScopes != null) {
            rgScopes.visibility = View.VISIBLE
            val textColor = resolveThemeColor(R.attr.tfTextPrimary)
            spec.scopes.forEachIndexed { index, option ->
                val rb =
                    RadioButton(context).apply {
                        id = View.generateViewId()
                        text = option.label
                        setTextColor(textColor)
                        textSize = 14f
                        isFocusable = true
                        isFocusableInTouchMode = true
                        contentDescription = "${option.label}. ${option.description}"
                        setBackgroundResource(R.drawable.bg_item_selector)
                        setPadding(8, 8, 8, 8)
                    }
                rgScopes.addView(rb)
                if (index == selectedScopeIndex) {
                    rb.isChecked = true
                }
                rb.setOnCheckedChangeListener { buttonView, isChecked ->
                    if (isChecked) {
                        selectedScopeIndex = index
                        tvScopeDesc?.text = option.description
                        AccessibilityAnnouncer.announce(buttonView, "Selected: ${option.label}. ${option.description}")
                    }
                }
            }
            tvScopeDesc?.text = spec.scopes.getOrNull(selectedScopeIndex)?.description.orEmpty()
        } else {
            rgScopes?.visibility = View.GONE
            val singleDesc = spec.scopes.firstOrNull()?.description.orEmpty()
            tvScopeDesc?.text = singleDesc
            tvScopeDesc?.visibility = if (singleDesc.isBlank()) View.GONE else View.VISIBLE
        }
    }

    private fun topInteractiveControl(
        rgScopes: RadioGroup?,
        btnCancel: Button?,
    ): View? {
        if (rgScopes != null && rgScopes.visibility == View.VISIBLE && rgScopes.childCount > 0) {
            return rgScopes.getChildAt(0)
        }
        return btnCancel
    }

    private fun configureInteractiveFocusNavigation(
        rgScopes: RadioGroup?,
        btnCancel: Button?,
        btnConfirm: Button?,
    ) {
        val controls = mutableListOf<View>()
        if (rgScopes != null && rgScopes.visibility == View.VISIBLE) {
            for (i in 0 until rgScopes.childCount) {
                controls.add(rgScopes.getChildAt(i))
            }
        }
        if (btnCancel != null) controls.add(btnCancel)
        if (btnConfirm != null) controls.add(btnConfirm)
        if (controls.size <= 1) return

        controls.forEachIndexed { index, view ->
            val prev = controls[(index - 1 + controls.size) % controls.size]
            val next = controls[(index + 1) % controls.size]
            view.nextFocusUpId = prev.id
            view.nextFocusDownId = next.id
        }
    }

    private fun resolveThemeColor(attrRes: Int): Int {
        val typedValue = TypedValue()
        return if (context.theme.resolveAttribute(attrRes, typedValue, true)) {
            typedValue.data
        } else {
            android.graphics.Color.WHITE
        }
    }

    override fun handleBackPress() {
        onCancel?.invoke()
        dismiss()
    }
}
