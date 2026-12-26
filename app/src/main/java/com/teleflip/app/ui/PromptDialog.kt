package com.teleflip.app.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.ScrollView
import android.widget.TextView
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilityAnnouncer

data class PromptAction(
    val label: String,
    val onClick: (() -> Unit)? = null,
)

data class PromptSpec(
    val title: String,
    val message: String,
    val positive: PromptAction? = PromptAction("OK"),
    val negative: PromptAction? = null,
    val neutral: PromptAction? = null,
    val destructive: Boolean = false,
    val onCancel: (() -> Unit)? = null,
    val onStepLeft: (() -> Boolean)? = null,
    val onStepRight: (() -> Boolean)? = null,
    val onMenu: (() -> Unit)? = null,
    val menuLabel: String = "Actions",
)

class PromptDialog(
    context: Context,
    private val spec: PromptSpec,
) : BaseDialog(context) {
    private lateinit var btnPositive: Button
    private lateinit var btnNeutral: Button
    private lateinit var btnNegative: Button
    private var bodyScrollController: DialogDpadScrollController? = null
    private var completed = false

    override fun onStart() {
        super.onStart()
        window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dialog_prompt)

        findViewById<TextView>(R.id.tv_prompt_title).text = spec.title
        findViewById<TextView>(R.id.tv_prompt_message).text = spec.message

        btnPositive = findViewById(R.id.btn_prompt_positive)
        btnNeutral = findViewById(R.id.btn_prompt_neutral)
        btnNegative = findViewById(R.id.btn_prompt_negative)
        bodyScrollController = findViewById<ScrollView>(R.id.scroll_prompt_body)?.let { DialogDpadScrollController(it) }

        configureButtons()
        configureFocusNavigation()
        configureSoftkeys()
        configureCenterSoftkeyFocusSync()
        applyInitialFocus()
    }

    private fun configureButtons() {
        bindActionButton(btnPositive, spec.positive) { triggerAction(spec.positive?.onClick) }
        bindActionButton(btnNeutral, spec.neutral) { triggerAction(spec.neutral?.onClick) }
        bindActionButton(btnNegative, spec.negative) { triggerNegative() }

        if (spec.destructive && spec.positive != null) {
            btnPositive.setTextColor(resolveThemeColor(R.attr.tfTextError))
            btnPositive.setTypeface(null, Typeface.BOLD)
        }
    }

    private fun bindActionButton(
        button: Button,
        action: PromptAction?,
        onClick: () -> Unit,
    ) {
        if (action == null) {
            button.visibility = View.GONE
            button.setOnClickListener(null)
        } else {
            button.visibility = View.VISIBLE
            button.text = action.label
            button.setOnClickListener { onClick() }
        }
    }

    private fun visibleButtons(): List<Button> = listOf(btnPositive, btnNeutral, btnNegative).filter { it.visibility == View.VISIBLE }

    private fun configureFocusNavigation() {
        val buttons = visibleButtons()
        if (buttons.isEmpty()) return
        if (buttons.size == 1) {
            buttons[0].nextFocusUpId = buttons[0].id
            buttons[0].nextFocusDownId = buttons[0].id
            return
        }
        buttons.forEachIndexed { index, button ->
            val prev = buttons[(index - 1 + buttons.size) % buttons.size]
            val next = buttons[(index + 1) % buttons.size]
            button.nextFocusUpId = prev.id
            button.nextFocusDownId = next.id
            if (!hasHorizontalStepping()) {
                button.nextFocusLeftId = next.id
                button.nextFocusRightId = prev.id
            }
        }
    }

    private fun resolveLeftSoftkey(fallbackAction: PromptAction?): Pair<String, (() -> Unit)?> =
        when {
            spec.onMenu != null -> spec.menuLabel to { if (!completed) spec.onMenu.invoke() }
            fallbackAction != null -> fallbackAction.label to { triggerAction(fallbackAction.onClick) }
            else -> "" to null
        }

    private fun configureSoftkeys() {
        val rightLabel = spec.negative?.label ?: "Back"
        if (hasHorizontalStepping()) {
            val (leftLabel, onLeft) = resolveLeftSoftkey(spec.neutral)
            setupSoftkeys(
                left = leftLabel,
                center = centerTargetButton()?.text?.toString().orEmpty(),
                right = rightLabel,
                onLeft = onLeft,
                onCenter = { triggerFocusedOrFallback(defaultFocusButton()) },
                onRight = { triggerNegative() },
            )
            return
        }

        val hasNegative = spec.negative != null
        val positiveLabel = spec.positive?.label.orEmpty()

        if (spec.destructive && hasNegative) {
            applySoftkeyProfile(
                DialogSoftkeyProfile.Destructive(
                    onCenter = { triggerFocusedOrFallback(btnNegative) },
                    onCancel = { triggerNegative() },
                ),
            )
        } else {
            val (leftLabel, onLeft) = resolveLeftSoftkey(spec.positive)
            setupSoftkeys(
                left = leftLabel,
                center = if (hasNegative) "Select" else positiveLabel,
                right = rightLabel,
                onLeft = onLeft,
                onCenter = { triggerFocusedOrFallback(defaultFocusButton()) },
                onRight = { triggerNegative() },
            )
        }
    }

    private fun configureCenterSoftkeyFocusSync() {
        if (!hasHorizontalStepping()) return
        val listener =
            View.OnFocusChangeListener { _, _ ->
                configureSoftkeys()
            }
        btnPositive.onFocusChangeListener = listener
        btnNeutral.onFocusChangeListener = listener
        btnNegative.onFocusChangeListener = listener
        findViewById<ScrollView>(R.id.scroll_prompt_body)?.onFocusChangeListener = listener
    }

    private fun centerTargetButton(): Button? {
        val focused = focusedView()
        return if (focused is Button && focused.visibility == View.VISIBLE) {
            focused
        } else {
            defaultFocusButton()
        }
    }

    private fun defaultFocusButton(): Button? =
        when {
            spec.destructive && btnNegative.visibility == View.VISIBLE -> btnNegative
            btnPositive.visibility == View.VISIBLE -> btnPositive
            else -> visibleButtons().firstOrNull()
        }

    private fun applyInitialFocus() {
        val target = defaultFocusButton() ?: return
        target.requestFocus()
        target.post {
            target.requestFocus()
            target.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED)
            if (spec.destructive) {
                AccessibilityAnnouncer.announce(target, "${spec.title} ${spec.message} Focus is on ${target.text}.")
            }
        }
    }

    private fun triggerFocusedOrFallback(fallback: Button?) {
        val focused = focusedView()
        if (focused is Button && focused.visibility == View.VISIBLE) {
            focused.performClick()
        } else {
            fallback?.performClick()
        }
    }

    private fun triggerAction(action: (() -> Unit)?) {
        if (completed) return
        completed = true
        dismiss()
        action?.invoke()
    }

    private fun triggerNegative() {
        if (completed) return
        completed = true
        val callback = spec.negative?.onClick ?: spec.onCancel
        dismiss()
        callback?.invoke()
    }

    private fun hasHorizontalStepping(): Boolean = spec.onStepLeft != null || spec.onStepRight != null

    private fun handleStepLeft(): Boolean {
        val handler = spec.onStepLeft ?: return false
        if (completed) return true
        if (handler.invoke()) {
            completed = true
            dismiss()
        }
        return true
    }

    private fun handleStepRight(): Boolean {
        val handler = spec.onStepRight ?: return false
        if (completed) return true
        if (handler.invoke()) {
            completed = true
            dismiss()
        }
        return true
    }

    private fun topVisibleButton(): Button? = visibleButtons().firstOrNull()

    private fun focusedView(): View? = currentFocus ?: window?.decorView?.findFocus()

    private fun handleDpadUp(): Boolean {
        val controller = bodyScrollController ?: return false
        if (controller.isFocused()) {
            return controller.handleDpadUpWhenFocused()
        }
        val topButton = topVisibleButton()
        if (topButton != null && focusedView() == topButton && controller.canScroll()) {
            controller.focus()
            return true
        }
        return false
    }

    private fun handleDpadDown(): Boolean {
        val controller = bodyScrollController ?: return false
        if (!controller.isFocused()) return false
        return controller.handleDpadDownWhenFocused {
            topVisibleButton()?.requestFocus()
            true
        }
    }

    private fun handlePromptKeyDown(keyCode: Int): Boolean =
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> spec.onStepLeft != null && handleStepLeft()
            KeyEvent.KEYCODE_DPAD_RIGHT -> spec.onStepRight != null && handleStepRight()
            KeyEvent.KEYCODE_DPAD_UP -> handleDpadUp()
            KeyEvent.KEYCODE_DPAD_DOWN -> handleDpadDown()
            else -> false
        }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && handlePromptKeyDown(event.keyCode)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (handlePromptKeyDown(keyCode)) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun handleBackPress() {
        if (completed) return
        completed = true
        dismiss()
        spec.onCancel?.invoke()
    }

    private fun resolveThemeColor(attrRes: Int): Int {
        val typedValue = TypedValue()
        return if (context.theme.resolveAttribute(attrRes, typedValue, true)) {
            typedValue.data
        } else {
            Color.WHITE
        }
    }
}

fun showDestructiveConfirmation(
    context: Context,
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onCancel: (() -> Unit)? = null,
): PromptDialog {
    val dialog =
        PromptDialog(
            context = context,
            spec =
                PromptSpec(
                    title = title,
                    message = message,
                    positive = PromptAction(confirmLabel, onConfirm),
                    negative = PromptAction("Cancel"),
                    destructive = true,
                    onCancel = onCancel,
                ),
        )
    dialog.show()
    return dialog
}
