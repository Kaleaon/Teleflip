package com.teleflip.app.ui

import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.RecyclerView

/**
 * Dialog focus capture and restore for the keypad UI: the first
 * dialog to open remembers the focused view (and hides the softkey
 * bar), nested dialogs only bump the count, and dismissing the last
 * dialog restores focus to the remembered view — or to the chat list
 * when it is gone. Extracted verbatim from `MainActivity` (CODE-01
 * slice 47); delegating properties and stubs there keep the
 * test-visible surface and the `BaseDialog` call sites unchanged,
 * and live views arrive as providers so constructing this holder
 * forces nothing early.
 */
class DialogFocusFlow(
    private val activity: AppCompatActivity,
    private val softkeyManager: () -> SoftkeyManager,
    private val mainContainer: () -> FrameLayout,
    private val rvChats: () -> RecyclerView?,
    private val updateActiveCallOverlay: () -> Unit,
    private val updateUndoBannerAndSoftkey: () -> Unit,
) {
    var activeDialogCount = 0

    var savedFocusView: View? = null

    fun captureFocusForDialog() {
        if (activeDialogCount == 0 && savedFocusView == null) {
            savedFocusView = activity.currentFocus ?: activity.window?.decorView?.findFocus()
        }
    }

    fun onDialogShown() {
        if (activeDialogCount == 0 && savedFocusView == null) {
            savedFocusView = activity.currentFocus ?: activity.window?.decorView?.findFocus()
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
            val postContainer = targetView?.takeIf { it.isAttachedToWindow } ?: mainContainer()
            postContainer.post {
                if (targetView != null && targetView.isAttachedToWindow) {
                    targetView.requestFocus()
                    targetView.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED)
                } else {
                    val fallbackView =
                        rvChats()?.takeIf { it.isAttachedToWindow && it.visibility == View.VISIBLE }
                            ?: mainContainer().takeIf { it.isAttachedToWindow }
                    fallbackView?.isFocusable = true
                    fallbackView?.isFocusableInTouchMode = true
                    fallbackView?.requestFocus()
                    fallbackView?.sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_FOCUSED)
                }
            }
        }
        updateActiveCallOverlay()
        updateUndoBannerAndSoftkey()
    }
}
