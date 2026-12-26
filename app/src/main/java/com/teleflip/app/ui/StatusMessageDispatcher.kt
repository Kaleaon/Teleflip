package com.teleflip.app.ui

import android.app.Activity
import android.content.Context
import android.view.View
import android.widget.Toast
import com.google.android.material.snackbar.Snackbar
import com.teleflip.app.model.UserErrorFormatter
import com.teleflip.app.report.AdbReporter
import java.lang.ref.WeakReference

object StatusMessageDispatcher {
    // The plain (no action, not error) snackbar currently on screen,
    // so a rapid follow-up status can replace its text in place.
    // Material queues a second Snackbar behind the first and only
    // shows it after the dismiss transition, so back-to-back mode
    // toggles (browser * link/scroll) left the newest status
    // invisible until the old one timed out — and under Robolectric
    // the transition race left no visible status at all (CI #2198/
    // #2199). Weak refs: never keep a dead activity's view alive.
    private var currentSnackbar: WeakReference<Snackbar>? = null
    private var currentParent: WeakReference<View>? = null
    private var currentPlain: Boolean = false

    fun showStatus(
        activity: Activity,
        message: String,
        isError: Boolean = false,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
    ) {
        val displayMessage = sanitizeForDisplay(message, isError)
        val rootView = activity.findViewById<View>(android.R.id.content) ?: activity.window?.decorView
        if (rootView != null) {
            showStatus(rootView, displayMessage, isError, actionLabel, onAction)
        } else {
            Toast.makeText(activity, displayMessage, if (isError) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
        }
    }

    fun showStatus(
        context: Context,
        message: String,
        isError: Boolean = false,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
    ) {
        val displayMessage = sanitizeForDisplay(message, isError)
        val activity = context.findActivity()
        if (activity != null) {
            showStatus(activity, displayMessage, isError, actionLabel, onAction)
        } else {
            Toast.makeText(context, displayMessage, if (isError) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
        }
    }

    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    fun showStatus(
        view: View,
        message: String,
        isError: Boolean = false,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
    ) {
        val displayMessage = sanitizeForDisplay(message, isError)
        // Ensure screen readers immediately announce status updates
        view.announceForAccessibility(displayMessage)

        try {
            val hasCustomAction = !actionLabel.isNullOrBlank() && onAction != null
            val plain = !isError && !hasCustomAction
            val existing = currentSnackbar?.get()
            val reusable = plain && currentPlain && currentParent?.get() === view
            if (reusable && existing != null && existing.isShown) {
                // Latest status wins immediately; show() again
                // re-arms the manager timeout for the new text.
                existing.setText(displayMessage)
                existing.show()
                return
            }
            val duration = if (isError || hasCustomAction) Snackbar.LENGTH_LONG else Snackbar.LENGTH_SHORT
            val snackbar = Snackbar.make(view, displayMessage, duration)
            if (hasCustomAction) {
                snackbar.setAction(actionLabel) {
                    onAction?.invoke()
                    snackbar.dismiss()
                }
            } else if (isError) {
                snackbar.setAction("OK") { snackbar.dismiss() }
            }
            currentSnackbar = WeakReference(snackbar)
            currentParent = WeakReference(view)
            currentPlain = plain
            snackbar.show()
        } catch (e: Exception) {
            // Fallback for environment without Material theme or valid decor view in tests
            Toast.makeText(view.context, displayMessage, if (isError) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
        }
    }

    private fun sanitizeForDisplay(
        message: String,
        isError: Boolean,
    ): String {
        if (!isError) return message
        val sanitized = UserErrorFormatter.sanitizeErrorAlert(message)
        if (sanitized != message) {
            runCatching { AdbReporter.reportPopup("StatusMessageDispatcher", message, isError = true) }
        }
        return sanitized
    }
}
