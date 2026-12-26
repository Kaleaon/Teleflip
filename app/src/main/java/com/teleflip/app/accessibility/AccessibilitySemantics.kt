package com.teleflip.app.accessibility

import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.CheckBox
import android.widget.RadioButton
import android.widget.Switch
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.AppCompatButton
import androidx.core.view.AccessibilityDelegateCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.core.view.accessibility.AccessibilityNodeProviderCompat
import com.google.android.material.button.MaterialButton
import com.teleflip.app.R
import com.teleflip.app.report.AdbReporter

/**
 * Shared accessibility semantics helper for custom toggles, mutually exclusive
 * option buttons, and clickable non-button controls (e.g. softkey TextViews).
 *
 * Uses a tag-backed [SemanticState] and a single reusable
 * [AccessibilityDelegateCompat] per view (matching [AccessibilityActionManager])
 * and [ViewCompat.setStateDescription] for minSdk 26 compatibility.
 */
object AccessibilitySemantics {
    private const val TAG = "AccessibilitySemantics"
    private const val RADIO_CHECK_PADDING_DP = 4

    enum class ToggleRole(val className: String) {
        CHECK_BOX(CheckBox::class.java.name),
        SWITCH(Switch::class.java.name),
    }

    private class SemanticState(
        var className: String,
        var checkable: Boolean = false,
        var checked: Boolean = false,
        var selected: Boolean? = null,
    )

    private class SemanticAccessibilityDelegate(
        private val state: SemanticState,
    ) : AccessibilityDelegateCompat() {
        override fun onInitializeAccessibilityNodeInfo(
            host: View,
            info: AccessibilityNodeInfoCompat,
        ) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            applyStateToNodeInfo(info)
        }

        override fun onInitializeAccessibilityEvent(
            host: View,
            event: AccessibilityEvent,
        ) {
            super.onInitializeAccessibilityEvent(host, event)
            event.className = state.className
            if (state.checkable) {
                event.isChecked = state.checked
            }
        }

        override fun getAccessibilityNodeProvider(host: View): AccessibilityNodeProviderCompat? {
            // AppCompatButton.onInitializeAccessibilityNodeInfo unconditionally overwrites
            // info.className with "android.widget.Button" AFTER calling super (where this
            // delegate runs). Providing a thin host-only AccessibilityNodeProviderCompat
            // re-applies our semantic role/state after AppCompatButton finishes initializing.
            if (host !is AppCompatButton) {
                return super.getAccessibilityNodeProvider(host)
            }
            return object : AccessibilityNodeProviderCompat() {
                override fun createAccessibilityNodeInfo(virtualViewId: Int): AccessibilityNodeInfoCompat? {
                    if (virtualViewId != HOST_VIEW_ID) return null
                    val info = AccessibilityNodeInfoCompat.obtain(host)
                    host.onInitializeAccessibilityNodeInfo(info.unwrap())
                    applyStateToNodeInfo(info)
                    return info
                }

                override fun performAction(
                    virtualViewId: Int,
                    action: Int,
                    arguments: Bundle?,
                ): Boolean {
                    if (virtualViewId != HOST_VIEW_ID) return false
                    return host.performAccessibilityAction(action, arguments)
                }
            }
        }

        private fun applyStateToNodeInfo(info: AccessibilityNodeInfoCompat) {
            info.className = state.className
            info.isCheckable = state.checkable
            info.isChecked = state.checked
            state.selected?.let { info.isSelected = it }
        }
    }

    fun applyToggle(
        view: View?,
        checked: Boolean,
        role: ToggleRole = ToggleRole.CHECK_BOX,
        label: CharSequence? = null,
        stateDescription: CharSequence? = null,
    ) {
        view ?: return
        val resolvedState =
            stateDescription ?: when (role) {
                ToggleRole.CHECK_BOX -> if (checked) "Checked" else "Not checked"
                ToggleRole.SWITCH -> if (checked) "On" else "Off"
            }
        updateState(
            view = view,
            className = role.className,
            checkable = true,
            checked = checked,
            selected = null,
        )
        if (label != null) {
            view.contentDescription = label
        }
        setStateDescriptionSafe(view, resolvedState)
    }

    fun applyTabSelection(
        view: TextView?,
        selected: Boolean,
    ) {
        view ?: return
        view.isSelected = selected
        view.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
    }

    fun applyRadioOption(
        view: View?,
        selected: Boolean,
        label: CharSequence? = null,
        stateDescription: CharSequence? = null,
    ) {
        view ?: return
        val resolvedState = stateDescription ?: if (selected) "Selected" else "Not selected"
        updateState(
            view = view,
            className = RadioButton::class.java.name,
            checkable = true,
            checked = selected,
            selected = selected,
        )
        view.isSelected = selected
        if (view is TextView) {
            view.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
            val checkDrawable =
                if (selected) {
                    AppCompatResources.getDrawable(view.context, R.drawable.ic_selected_check)
                } else {
                    null
                }
            val existing = view.compoundDrawablesRelative
            view.setCompoundDrawablesRelativeWithIntrinsicBounds(
                checkDrawable,
                existing[1],
                existing[2],
                existing[3],
            )
            if (selected) {
                view.compoundDrawablePadding =
                    (RADIO_CHECK_PADDING_DP * view.resources.displayMetrics.density).toInt()
            }
        }
        if (label != null) {
            view.contentDescription = label
        }
        setStateDescriptionSafe(view, resolvedState)
    }

    fun applyButtonRole(
        view: View?,
        label: CharSequence? = null,
    ) {
        view ?: return
        updateState(
            view = view,
            className = Button::class.java.name,
            checkable = false,
            checked = false,
            selected = null,
        )
        view.isSelected = false
        if (label != null) {
            view.contentDescription = label
        }
        setStateDescriptionSafe(view, null)
    }

    private fun updateState(
        view: View,
        className: String,
        checkable: Boolean,
        checked: Boolean,
        selected: Boolean?,
    ) {
        syncMaterialButtonState(view, checkable, checked)
        val existing = view.getTag(R.id.tag_accessibility_semantics_state) as? SemanticState
        if (existing != null) {
            existing.className = className
            existing.checkable = checkable
            existing.checked = checked
            existing.selected = selected
            return
        }

        val state =
            SemanticState(
                className = className,
                checkable = checkable,
                checked = checked,
                selected = selected,
            )
        try {
            ViewCompat.setAccessibilityDelegate(view, SemanticAccessibilityDelegate(state))
            view.setTag(R.id.tag_accessibility_semantics_state, state)
        } catch (e: Exception) {
            AdbReporter.reportError(TAG, "Failed to install accessibility semantics delegate on view", e)
        }
    }

    private fun syncMaterialButtonState(
        view: View,
        checkable: Boolean,
        checked: Boolean,
    ) {
        if (view !is MaterialButton) return
        view.isToggleCheckedStateOnClick = false
        view.isCheckable = checkable
        view.isChecked = checkable && checked
    }

    private fun setStateDescriptionSafe(
        view: View,
        stateDescription: CharSequence?,
    ) {
        try {
            ViewCompat.setStateDescription(view, stateDescription)
        } catch (e: Exception) {
            AdbReporter.reportError(TAG, "Failed to update accessibility state description", e)
        }
    }
}
