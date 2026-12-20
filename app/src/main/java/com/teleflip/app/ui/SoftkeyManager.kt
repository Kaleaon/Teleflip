package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import android.widget.TextView
import com.teleflip.app.accessibility.AccessibilitySemantics

class SoftkeyManager(
    private val softkeyBar: View? = null,
    private val tvLeft: TextView,
    private val tvCenter: TextView,
    private val tvRight: TextView,
) {
    constructor(
        tvLeft: TextView,
        tvCenter: TextView,
        tvRight: TextView,
    ) : this(null, tvLeft, tvCenter, tvRight)

    private var baseLeftLabel: String = ""
    private var leftOverrideLabel: String? = null
    private var leftOverrideClick: (() -> Unit)? = null

    private var baseRightLabel: String = ""
    private var rightOverrideLabel: String? = null
    private var rightOverrideClick: (() -> Unit)? = null

    private var onLeftClick: (() -> Unit)? = null
    private var onCenterClick: (() -> Unit)? = null
    private var onRightClick: (() -> Unit)? = null

    init {
        AccessibilitySemantics.applyButtonRole(tvLeft)
        AccessibilitySemantics.applyButtonRole(tvCenter)
        AccessibilitySemantics.applyButtonRole(tvRight)
        tvLeft.setOnClickListener { (leftOverrideClick ?: onLeftClick)?.invoke() }
        tvCenter.setOnClickListener { onCenterClick?.invoke() }
        tvRight.setOnClickListener { (rightOverrideClick ?: onRightClick)?.invoke() }
    }

    fun setSoftkeyBarVisible(visible: Boolean) {
        softkeyBar?.visibility = if (visible) View.VISIBLE else View.GONE
    }

    fun setLeftOverride(
        label: String,
        onClick: () -> Unit,
    ) {
        leftOverrideLabel = label
        leftOverrideClick = onClick
        applyLeftSoftkey()
    }

    fun clearLeftOverride() {
        leftOverrideLabel = null
        leftOverrideClick = null
        applyLeftSoftkey()
    }

    fun setRightOverride(
        label: String,
        onClick: () -> Unit,
    ) {
        rightOverrideLabel = label
        rightOverrideClick = onClick
        applyRightSoftkey()
    }

    fun clearRightOverride() {
        rightOverrideLabel = null
        rightOverrideClick = null
        applyRightSoftkey()
    }

    fun updateCenterLabel(center: String) {
        tvCenter.text = center
        tvCenter.contentDescription = if (center.isNotBlank()) "$center softkey" else ""
    }

    fun updateRightLabel(right: String) {
        baseRightLabel = right
        applyRightSoftkey()
    }

    private fun applyLeftSoftkey() {
        val effectiveLeft = leftOverrideLabel ?: baseLeftLabel
        val hasAction = (leftOverrideClick ?: onLeftClick) != null
        applySoftkeySlot(tvLeft, effectiveLeft, hasAction)
    }

    private fun applyRightSoftkey() {
        val effectiveRight = rightOverrideLabel ?: baseRightLabel
        val hasAction = (rightOverrideClick ?: onRightClick) != null
        applySoftkeySlot(tvRight, effectiveRight, hasAction)
    }

    private fun applySoftkeySlot(
        view: TextView,
        label: String,
        hasAction: Boolean,
    ) {
        val isActive = label.isNotBlank() && hasAction
        view.text = label
        view.contentDescription = if (label.isNotBlank()) "$label softkey" else ""
        view.isClickable = isActive
        view.isEnabled = isActive
        view.importantForAccessibility =
            if (isActive) {
                View.IMPORTANT_FOR_ACCESSIBILITY_YES
            } else {
                View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
    }

    fun update(
        left: String = "",
        center: String = "",
        right: String = "",
        onLeft: (() -> Unit)? = null,
        onCenter: (() -> Unit)? = null,
        onRight: (() -> Unit)? = null,
    ) {
        this.onLeftClick = onLeft
        this.onCenterClick = onCenter
        this.onRightClick = onRight

        baseLeftLabel = left
        applyLeftSoftkey()
        applySoftkeySlot(tvCenter, center, onCenter != null)
        baseRightLabel = right
        applyRightSoftkey()
    }

    fun handleKeyEvent(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        val action = event.action
        if (action != KeyEvent.ACTION_DOWN && action != KeyEvent.ACTION_UP) return false
        val isInitialDown = action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        return dispatchKey(keyCode, isInitialDown)
    }

    private fun dispatchKey(
        keyCode: Int,
        isInitialDown: Boolean,
    ): Boolean {
        val callback =
            when {
                SoftkeyUtils.isSoftLeftKey(keyCode) -> leftOverrideClick ?: onLeftClick
                SoftkeyUtils.isSoftRightKey(keyCode) -> rightOverrideClick ?: onRightClick
                keyCode == KeyEvent.KEYCODE_CALL -> onCenterClick
                SoftkeyUtils.isCenterKey(keyCode) && onCenterClick != null -> onCenterClick
                else -> return false
            }
        if (isInitialDown) callback?.invoke()
        return true
    }
}
