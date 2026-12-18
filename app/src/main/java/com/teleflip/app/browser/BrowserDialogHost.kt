package com.teleflip.app.browser

import com.teleflip.app.ui.DialogFocusFlow

/**
 * Constructs a [DialogFocusFlow] for [BrowserActivity] so all browser dialogs
 * hide/restore the permanent softkey bar, preserve focus across nested modals,
 * and emit [android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED].
 *
 * Lives outside [BrowserActivity] to keep the Activity within Detekt's
 * LargeClass and TooManyFunctions thresholds.
 */
internal fun createBrowserDialogFocusFlow(activity: BrowserActivity): DialogFocusFlow =
    DialogFocusFlow(
        activity = activity,
        softkeyManager = { activity.softkeyManager },
        mainContainer = { activity.webViewContainer },
        focusCurrentScreenTopTarget = { activity.focusWebView() },
        updateUndoBannerAndSoftkey = {
            if (activity.dialogFocusFlow.activeDialogCount == 0) {
                activity.updateSoftkeys()
            }
        },
    )
