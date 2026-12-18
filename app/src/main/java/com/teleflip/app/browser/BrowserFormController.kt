package com.teleflip.app.browser

import android.app.Activity
import android.content.Context
import android.webkit.WebView
import com.teleflip.app.input.InputMode
import com.teleflip.app.ui.KeypadTextDialog
import com.teleflip.app.ui.MenuOption
import com.teleflip.app.ui.OptionsMenuDialog
import com.teleflip.app.ui.findDialogHost

/**
 * Coordinates web form control activation in link-jump mode.
 *
 * Inspects the highlighted DOM element via [BrowserFocusIndexer], classifies
 * it with [BrowserFormParser], and either clicks actionable elements directly
 * or opens native [KeypadTextDialog] / [OptionsMenuDialog] modals that write
 * submitted values back to the DOM and restore focus to [WebView].
 *
 * Lives outside [BrowserActivity] to keep the Activity under Detekt's
 * LargeClass and TooManyFunctions thresholds.
 */
class BrowserFormController(
    private val context: Context,
    private val webView: WebView,
    private val onReturnFocus: () -> Unit,
) {
    /** Inspects element [index] and dispatches either a direct click or a native form dialog. */
    fun activateElement(index: Int) {
        BrowserFocusIndexer.inspect(webView, index) { rawJson ->
            handleInspectionResult(index, rawJson)
        }
    }

    /** Handles raw inspection JSON for element [index]. Visible for Robolectric tests. */
    internal fun handleInspectionResult(
        index: Int,
        rawJson: String?,
    ) {
        if (isHostUnavailable()) return
        val element = BrowserFormParser.parseMetadata(rawJson)
        when (val action = BrowserFormParser.classify(element)) {
            BrowserFormAction.Click -> BrowserFocusIndexer.click(webView, index)
            is BrowserFormAction.OpenTextDialog -> showTextDialog(index, action.config)
            is BrowserFormAction.OpenSelectDialog -> showSelectDialog(index, action)
        }
    }

    private fun showTextDialog(
        index: Int,
        config: KeypadInputConfig,
    ) {
        KeypadTextDialog(
            context = context,
            title = config.title,
            initial = config.initialValue,
            secret = config.secret,
            numeric = config.numeric,
            numericProfile = config.inputType,
            initialMode = if (config.preferLowercase) InputMode.LOWER else InputMode.CAP_FIRST,
            multiline = config.multiline,
            onSubmit = { submitted ->
                BrowserFocusIndexer.setValue(webView, index, submitted)
            },
        ).apply {
            if (context.findDialogHost() == null) {
                setOnDismissListener { onReturnFocus() }
            }
            show()
        }
    }

    private fun showSelectDialog(
        index: Int,
        action: BrowserFormAction.OpenSelectDialog,
    ) {
        val menuOptions =
            action.options.mapIndexed { pos, option ->
                MenuOption(pos + 1, BrowserFormParser.formatOptionLabel(option)) {
                    BrowserFocusIndexer.selectOption(webView, index, option.index)
                }
            }
        OptionsMenuDialog(
            context = context,
            title = action.title,
            options = menuOptions,
            initialPage = action.initialPage,
        ).apply {
            if (context.findDialogHost() == null) {
                setOnDismissListener { onReturnFocus() }
            }
            show()
        }
    }

    private fun isHostUnavailable(): Boolean = context is Activity && (context.isFinishing || context.isDestroyed)
}
