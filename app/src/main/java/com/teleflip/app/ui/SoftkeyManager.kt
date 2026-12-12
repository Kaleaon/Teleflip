package com.teleflip.app.ui

import android.view.KeyEvent
import android.view.View
import android.widget.TextView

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

    private var baseRightLabel: String = ""
    private var rightOverrideLabel: String? = null
    private var rightOverrideClick: (() -> Unit)? = null

    private var onLeftClick: (() -> Unit)? = null
    private var onCenterClick: (() -> Unit)? = null
    private var onRightClick: (() -> Unit)? = null

    init {
        tvLeft.setOnClickListener { onLeftClick?.invoke() }
        tvCenter.setOnClickListener { onCenterClick?.invoke() }
        tvRight.setOnClickListener { (rightOverrideClick ?: onRightClick)?.invoke() }
    }

    fun setSoftkeyBarVisible(visible: Boolean) {
        softkeyBar?.visibility = if (visible) View.VISIBLE else View.GONE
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

    private fun applyRightSoftkey() {
        val effectiveRight = rightOverrideLabel ?: baseRightLabel
        tvRight.text = effectiveRight
        tvRight.contentDescription = if (effectiveRight.isNotBlank()) "$effectiveRight softkey" else ""
    }

    fun update(
        left: String = "",
        center: String = "",
        right: String = "",
        onLeft: (() -> Unit)? = null,
        onCenter: (() -> Unit)? = null,
        onRight: (() -> Unit)? = null,
    ) {
        tvLeft.text = left
        tvCenter.text = center
        baseRightLabel = right

        tvLeft.contentDescription = if (left.isNotBlank()) "$left softkey" else ""
        tvCenter.contentDescription = if (center.isNotBlank()) "$center softkey" else ""
        applyRightSoftkey()

        this.onLeftClick = onLeft
        this.onCenterClick = onCenter
        this.onRightClick = onRight
    }

    fun handleKeyEvent(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false

        // Top Left Button (Soft Left)
        if (SoftkeyUtils.isSoftLeftKey(keyCode)) {
            onLeftClick?.let {
                it.invoke()
                return true
            }
        }

        // Top Right Button (Soft Right)
        if (SoftkeyUtils.isSoftRightKey(keyCode)) {
            (rightOverrideClick ?: onRightClick)?.let {
                it.invoke()
                return true
            }
        }

        // Center / Enter Key
        if (SoftkeyUtils.isCenterKey(keyCode)) {
            onCenterClick?.let {
                it.invoke()
                return true
            }
        }

        // Call button
        if (keyCode == KeyEvent.KEYCODE_CALL) {
            onCenterClick?.let {
                it.invoke()
                return true
            }
        }

        return false
    }
}
