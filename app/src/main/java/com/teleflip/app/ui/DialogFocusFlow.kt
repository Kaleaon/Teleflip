package com.teleflip.app.ui

import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import androidx.appcompat.app.AppCompatActivity

/**
 * Dialog focus capture and restore for the keypad UI: the first
 * dialog to open remembers the focused view (and hides the softkey
 * bar), nested dialogs only bump the count, and dismissing the last
 * dialog restores focus to the remembered view — or to an interactive
 * control on the active screen when it is gone. Extracted verbatim
 * from `MainActivity` (CODE-01 slice 47); delegating properties and
 * stubs there keep the test-visible surface and the `BaseDialog` call
 * sites unchanged, and live views arrive as providers so constructing
 * this holder forces nothing early.
 */
class DialogFocusFlow(
    private val activity: AppCompatActivity,
    private val softkeyManager: () -> SoftkeyManager,
    private val mainContainer: () -> ViewGroup,
    private val focusCurrentScreenTopTarget: () -> Unit,
    private val updateActiveCallOverlay: () -> Unit = {},
    private val updateUndoBannerAndSoftkey: () -> Unit = {},
) {
    var activeDialogCount = 0

    var savedFocusView: View? = null

    private var pendingRestoreRunnable: Runnable? = null
    private var pendingRestoreContainer: View? = null
    private var pendingRestoreTarget: View? = null
    private var restoreGeneration: Long = 0L

    fun captureFocusForDialog() {
        val inheritedTarget = cancelPendingRestore()
        if (activeDialogCount == 0 && savedFocusView == null) {
            savedFocusView = inheritedTarget ?: currentFocusedView()
        }
    }

    fun onDialogShown() {
        val inheritedTarget = cancelPendingRestore()
        if (activeDialogCount == 0 && savedFocusView == null) {
            savedFocusView = inheritedTarget ?: currentFocusedView()
        }
        activeDialogCount++
        softkeyManager().setSoftkeyBarVisible(false)
        updateActiveCallOverlay()
        updateUndoBannerAndSoftkey()
    }

    fun onDialogDismissed() {
        activeDialogCount--
        if (activeDialogCount <= 0) {
            activeDialogCount = 0
            softkeyManager().setSoftkeyBarVisible(true)
            val targetView = savedFocusView
            savedFocusView = null
            cancelPendingRestore()
            val generation = restoreGeneration
            val postContainer = targetView?.takeIf { it.isAttachedToWindow } ?: mainContainer()
            val restoreRunnable =
                Runnable {
                    if (activeDialogCount > 0 || restoreGeneration != generation) {
                        return@Runnable
                    }
                    pendingRestoreRunnable = null
                    pendingRestoreContainer = null
                    pendingRestoreTarget = null
                    val container = mainContainer()
                    val focusedView =
                        if (canRestoreFocusTo(targetView) && targetView?.requestFocus() == true) {
                            targetView
                        } else {
                            focusCurrentScreenTopTarget()
                            val current = container.findFocus()
                            if (current == null || current == container) {
                                focusFirstVisibleDescendant(container)
                            } else {
                                current
                            }
                        }
                    focusedView?.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED)
                }
            pendingRestoreTarget = targetView
            pendingRestoreContainer = postContainer
            pendingRestoreRunnable = restoreRunnable
            postContainer.post(restoreRunnable)
        }
        updateActiveCallOverlay()
        updateUndoBannerAndSoftkey()
    }

    private fun cancelPendingRestore(): View? {
        pendingRestoreRunnable?.let { runnable ->
            pendingRestoreContainer?.removeCallbacks(runnable)
        }
        val inheritedTarget = pendingRestoreTarget
        pendingRestoreRunnable = null
        pendingRestoreContainer = null
        pendingRestoreTarget = null
        restoreGeneration++
        return inheritedTarget
    }

    private fun currentFocusedView(): View? = activity.currentFocus ?: activity.window?.decorView?.findFocus()

    private fun canRestoreFocusTo(view: View?): Boolean = view != null && view.isAttachedToWindow && view.isShown

    private fun isFocusableControl(view: View): Boolean = view.isShown && view.isEnabled && (view.isFocusable || view.isFocusableInTouchMode)

    private fun focusFirstVisibleDescendant(root: ViewGroup): View? {
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            if (!child.isShown) continue
            val focused = focusVisibleViewOrDescendant(child)
            if (focused != null) return focused
        }
        return null
    }

    private fun focusVisibleViewOrDescendant(view: View): View? {
        if (view !is ViewGroup) {
            return if (isFocusableControl(view) && view.requestFocus()) view else null
        }
        return when (view.descendantFocusability) {
            ViewGroup.FOCUS_BLOCK_DESCENDANTS -> {
                if (isFocusableControl(view) && view.requestFocus()) view else null
            }
            ViewGroup.FOCUS_AFTER_DESCENDANTS -> {
                focusFirstVisibleDescendant(view)
                    ?: if (isFocusableControl(view) && view.requestFocus()) view else null
            }
            else -> {
                if (isFocusableControl(view) && view.requestFocus()) {
                    view
                } else {
                    focusFirstVisibleDescendant(view)
                }
            }
        }
    }
}
