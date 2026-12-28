package com.teleflip.app.ui

import android.app.Activity
import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.widget.Toast
import com.google.android.material.snackbar.Snackbar
import com.teleflip.app.R
import com.teleflip.app.accessibility.AccessibilityAnnouncer
import com.teleflip.app.model.UserErrorFormatter
import com.teleflip.app.report.AdbReporter
import java.lang.ref.WeakReference

object StatusMessageDispatcher {
    data class DispatchedStatus(
        val message: String,
        val isError: Boolean,
        val actionLabel: String? = null,
    )

    private const val MAX_RECORDED_STATUSES = 20
    private const val SNACKBAR_CORNER_RADIUS_DP = 4f
    private const val ERROR_ACCENT_WIDTH_DP = 3f
    private const val SNACKBAR_STROKE_WIDTH_DP = 1f
    private const val SNACKBAR_MAX_LINES = 3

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
    private val dispatchedStatuses = ArrayDeque<DispatchedStatus>()

    fun showStatus(
        activity: Activity,
        message: String,
        isError: Boolean = false,
        actionLabel: String? = null,
        onAction: (() -> Unit)? = null,
    ) {
        val displayMessage = sanitizeStatusForDisplay(message, isError)
        val rootView = activity.findViewById<View>(android.R.id.content) ?: activity.window?.decorView
        if (rootView != null) {
            showStatus(rootView, displayMessage, isError, actionLabel, onAction)
        } else {
            recordDispatchedStatus(displayMessage, isError, actionLabel)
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
        val displayMessage = sanitizeStatusForDisplay(message, isError)
        val activity = context.findActivity()
        if (activity != null) {
            showStatus(activity, displayMessage, isError, actionLabel, onAction)
        } else {
            recordDispatchedStatus(displayMessage, isError, actionLabel)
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
        val displayMessage = sanitizeStatusForDisplay(message, isError)
        recordDispatchedStatus(displayMessage, isError, actionLabel)
        // Ensure screen readers immediately announce status updates
        AccessibilityAnnouncer.announce(view, displayMessage)

        try {
            val hasCustomAction = !actionLabel.isNullOrBlank() && onAction != null
            val plain = !isError && !hasCustomAction
            if (tryReusePlainSnackbar(view, displayMessage, plain)) {
                return
            }
            val existing = currentSnackbar?.get()
            if (existing != null && existing.isShownOrQueued) {
                existing.dismiss()
            }
            val snackbar = buildAndStyleSnackbar(view, displayMessage, isError, actionLabel, onAction)
            currentSnackbar = WeakReference(snackbar)
            currentParent = WeakReference(view)
            currentPlain = plain
            snackbar.show()
        } catch (e: Exception) {
            // Fallback for environment without Material theme or valid decor view in tests
            Toast.makeText(view.context, displayMessage, if (isError) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
        }
    }

    fun latestDispatchedStatusForTesting(): DispatchedStatus? = dispatchedStatuses.lastOrNull()

    fun latestDispatchedMessageForTesting(): String? = dispatchedStatuses.lastOrNull()?.message

    fun clearDispatchedStatusesForTesting() {
        dispatchedStatuses.clear()
        currentSnackbar?.get()?.dismiss()
        currentSnackbar = null
        currentParent = null
        currentPlain = false
    }

    private fun recordDispatchedStatus(
        message: String,
        isError: Boolean,
        actionLabel: String?,
    ) {
        if (dispatchedStatuses.size >= MAX_RECORDED_STATUSES) {
            dispatchedStatuses.removeFirst()
        }
        dispatchedStatuses.addLast(DispatchedStatus(message, isError, actionLabel))
    }

    private fun tryReusePlainSnackbar(
        view: View,
        message: String,
        plain: Boolean,
    ): Boolean {
        val existing = currentSnackbar?.get()
        val reusable = plain && currentPlain && currentParent?.get() === view
        if (!reusable || existing == null || !existing.isShown) {
            return false
        }
        // Latest status wins immediately; show() again
        // re-arms the manager timeout for the new text.
        existing.setText(message)
        val anchor = view.rootView?.findViewById<View>(R.id.softkey_bar)
        if (anchor != null && anchor.visibility == View.VISIBLE) {
            existing.anchorView = anchor
        }
        existing.show()
        return true
    }

    private fun buildAndStyleSnackbar(
        view: View,
        message: String,
        isError: Boolean,
        actionLabel: String?,
        onAction: (() -> Unit)?,
    ): Snackbar {
        val hasCustomAction = !actionLabel.isNullOrBlank() && onAction != null
        val duration = if (isError || hasCustomAction) Snackbar.LENGTH_LONG else Snackbar.LENGTH_SHORT
        val snackbar = Snackbar.make(view, message, duration)
        val anchor = view.rootView?.findViewById<View>(R.id.softkey_bar)
        if (anchor != null && anchor.visibility == View.VISIBLE) {
            snackbar.anchorView = anchor
        }
        if (hasCustomAction) {
            snackbar.setAction(actionLabel) {
                onAction?.invoke()
                snackbar.dismiss()
            }
        } else if (isError) {
            snackbar.setAction("OK") { snackbar.dismiss() }
        }
        styleSnackbar(snackbar, view, isError)
        return snackbar
    }

    private fun styleSnackbar(
        snackbar: Snackbar,
        view: View,
        isError: Boolean,
    ) {
        val context = view.context
        val density = context.resources.displayMetrics.density
        val surfaceColor = ThemeApplier.resolveColor(context, R.attr.tfSurface)
        val textColor = ThemeApplier.resolveColor(context, R.attr.tfTextPrimary)
        val actionColor = ThemeApplier.resolveColor(context, R.attr.tfFocusGold)
        val dividerColor = ThemeApplier.resolveColor(context, R.attr.tfSoftkeyDivider)
        val cornerRadiusPx = SNACKBAR_CORNER_RADIUS_DP * density
        val strokePx = maxOf(1, (SNACKBAR_STROKE_WIDTH_DP * density).toInt())

        val surfaceDrawable =
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = cornerRadiusPx
                setColor(surfaceColor)
                if (!isError) {
                    setStroke(strokePx, dividerColor)
                }
            }
        val backgroundDrawable: Drawable =
            if (isError) {
                val errorColor = ThemeApplier.resolveColor(context, R.attr.tfTextError)
                val accentWidthPx = maxOf(2, (ERROR_ACCENT_WIDTH_DP * density).toInt())
                val accentDrawable =
                    GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = cornerRadiusPx
                        setColor(errorColor)
                    }
                LayerDrawable(arrayOf(accentDrawable, surfaceDrawable)).apply {
                    setLayerInset(1, accentWidthPx, 0, 0, 0)
                }
            } else {
                surfaceDrawable
            }

        snackbar.view.backgroundTintList = null
        snackbar.view.background = backgroundDrawable
        snackbar.setTextColor(textColor)
        snackbar.setActionTextColor(actionColor)
        snackbar.setTextMaxLines(SNACKBAR_MAX_LINES)
    }
}

private fun sanitizeStatusForDisplay(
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
