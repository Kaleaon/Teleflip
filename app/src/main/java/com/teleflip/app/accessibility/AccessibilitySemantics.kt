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
 * option buttons, tab strips, filter chips, and clickable non-button controls
 * (e.g. softkey TextViews and Settings Hub rows).
 *
 * Uses a tag-backed [SemanticState] and a single reusable
 * [AccessibilityDelegateCompat] per view (matching [AccessibilityActionManager])
 * and [ViewCompat.setStateDescription] for minSdk 26 compatibility.
 */
object AccessibilitySemantics {
    private const val TAG = "AccessibilitySemantics"
    const val TAB_WIDGET_CLASS_NAME = "android.widget.TabWidget"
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
        var roleDescription: CharSequence? = null,
        var collectionTabCount: Int? = null,
        var collectionItemIndex: Int? = null,
    ) {
        fun copyFrom(other: SemanticState) {
            className = other.className
            checkable = other.checkable
            checked = other.checked
            selected = other.selected
            roleDescription = other.roleDescription
            collectionTabCount = other.collectionTabCount
            collectionItemIndex = other.collectionItemIndex
        }
    }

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
            state.roleDescription?.let { info.roleDescription = it }
            state.collectionTabCount?.let { count ->
                info.setCollectionInfo(
                    AccessibilityNodeInfoCompat.CollectionInfoCompat.obtain(
                        1,
                        count,
                        false,
                        AccessibilityNodeInfoCompat.CollectionInfoCompat.SELECTION_MODE_SINGLE,
                    ),
                )
            }
            state.collectionItemIndex?.let { index ->
                info.setCollectionItemInfo(
                    AccessibilityNodeInfoCompat.CollectionItemInfoCompat.obtain(
                        0,
                        1,
                        index,
                        1,
                        false,
                        state.selected == true,
                    ),
                )
            }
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
            newState =
                SemanticState(
                    className = role.className,
                    checkable = true,
                    checked = checked,
                    selected = null,
                ),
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
            newState =
                SemanticState(
                    className = RadioButton::class.java.name,
                    checkable = true,
                    checked = selected,
                    selected = selected,
                ),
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
            newState =
                SemanticState(
                    className = Button::class.java.name,
                    checkable = false,
                    checked = false,
                    selected = null,
                ),
        )
        view.isSelected = false
        if (label != null) {
            view.contentDescription = label
        }
        setStateDescriptionSafe(view, null)
    }

    fun applyTabContainer(
        container: View?,
        tabCount: Int,
    ) {
        container ?: return
        updateState(
            view = container,
            newState =
                SemanticState(
                    className = TAB_WIDGET_CLASS_NAME,
                    collectionTabCount = tabCount.coerceAtLeast(0),
                ),
        )
        setStateDescriptionSafe(container, null)
    }

    fun applyTabRole(
        view: View?,
        selected: Boolean,
        index: Int,
        label: CharSequence? = null,
    ) {
        view ?: return
        updateState(
            view = view,
            newState =
                SemanticState(
                    className = Button::class.java.name,
                    checkable = false,
                    checked = false,
                    selected = selected,
                    roleDescription = "Tab",
                    collectionItemIndex = index.coerceAtLeast(0),
                ),
        )
        view.isSelected = selected
        if (label != null) {
            view.contentDescription = label
        }
        setStateDescriptionSafe(view, if (selected) "Selected" else "Not selected")
    }

    fun applyFilterChipRole(
        view: View?,
        active: Boolean,
        label: CharSequence? = null,
        stateDescription: CharSequence? = null,
    ) {
        view ?: return
        val resolvedState = stateDescription ?: if (active) "Active" else "Inactive"
        updateState(
            view = view,
            newState =
                SemanticState(
                    className = Button::class.java.name,
                    checkable = false,
                    checked = false,
                    selected = active,
                ),
        )
        view.isSelected = active
        if (label != null) {
            view.contentDescription = label
        }
        setStateDescriptionSafe(view, resolvedState)
    }

    private fun updateState(
        view: View,
        newState: SemanticState,
    ) {
        syncMaterialButtonState(view, newState.checkable, newState.checked)
        val existing = view.getTag(R.id.tag_accessibility_semantics_state) as? SemanticState
        if (existing != null) {
            existing.copyFrom(newState)
            return
        }

        try {
            ViewCompat.setAccessibilityDelegate(view, SemanticAccessibilityDelegate(newState))
            view.setTag(R.id.tag_accessibility_semantics_state, newState)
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
