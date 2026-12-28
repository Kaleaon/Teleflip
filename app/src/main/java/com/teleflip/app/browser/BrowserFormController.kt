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
    fun activateElement(
        index: Int,
        onCompleted: (() -> Unit)? = null,
    ) {
        BrowserFocusIndexer.inspect(webView, index) { rawJson ->
            handleInspectionResult(index, rawJson, onCompleted)
        }
    }

    /** Handles raw inspection JSON for element [index]. Visible for Robolectric tests. */
    internal fun handleInspectionResult(
        index: Int,
        rawJson: String?,
        onCompleted: (() -> Unit)? = null,
    ) {
        val element = BrowserFormParser.parseMetadata(rawJson)
        val targetToken = element?.targetToken.orEmpty()
        if (isHostUnavailable()) {
            if (targetToken.isNotEmpty()) clearBrowserFormTarget(webView, targetToken)
            return
        }
        when (val action = BrowserFormParser.classify(element)) {
            BrowserFormAction.Click -> {
                if (targetToken.isNotEmpty()) clearBrowserFormTarget(webView, targetToken)
                BrowserFocusIndexer.click(webView, index)
                onCompleted?.invoke()
            }
            is BrowserFormAction.OpenTextDialog ->
                showTextDialog(index, element, action.config, targetToken, onCompleted)
            is BrowserFormAction.OpenSelectDialog ->
                if (action.multiple) {
                    showMultiSelectDialog(index, action, targetToken, onCompleted)
                } else {
                    showSelectDialog(index, action, targetToken, onCompleted)
                }
        }
    }

    private fun showTextDialog(
        index: Int,
        element: BrowserFormElement?,
        config: KeypadInputConfig,
        targetToken: String,
        onCompleted: (() -> Unit)?,
    ) {
        pauseBrowserDomObserver(webView, targetToken)
        KeypadTextDialog(
            context = context,
            title = config.title,
            initial = config.initialValue,
            secret = config.secret,
            numeric = config.numeric,
            hint = config.hint,
            numericProfile = config.inputType,
            initialMode = if (config.preferLowercase) InputMode.LOWER else InputMode.CAP_FIRST,
            multiline = config.multiline,
            onSubmit = { submitted ->
                val normalized = BrowserFormParser.normalizeInputValue(element, submitted)
                BrowserFocusIndexer.setValue(webView, index, normalized, targetToken)
            },
        ).apply {
            setOnDismissListener { onDialogDismissed(targetToken, onCompleted) }
            show()
        }
    }

    private fun showSelectDialog(
        index: Int,
        action: BrowserFormAction.OpenSelectDialog,
        targetToken: String,
        onCompleted: (() -> Unit)?,
    ) {
        pauseBrowserDomObserver(webView, targetToken)
        val menuOptions =
            action.options.mapIndexed { pos, option ->
                MenuOption(pos + 1, BrowserFormParser.formatOptionLabel(option)) {
                    BrowserFocusIndexer.selectOption(webView, index, option.index, targetToken)
                }
            }
        OptionsMenuDialog(
            context = context,
            title = action.title,
            options = menuOptions,
            initialPage = action.initialPage,
        ).apply {
            setOnDismissListener { onDialogDismissed(targetToken, onCompleted) }
            show()
        }
    }

    private fun showMultiSelectDialog(
        index: Int,
        action: BrowserFormAction.OpenSelectDialog,
        targetToken: String,
        onCompleted: (() -> Unit)?,
    ) {
        pauseBrowserDomObserver(webView, targetToken)
        val selectedIndices = action.options.filter { it.selected }.map { it.index }.toMutableSet()
        var dialog: OptionsMenuDialog? = null

        fun buildMenuOptions(): List<MenuOption> =
            action.options.mapIndexed { pos, option ->
                val current = option.copy(selected = option.index in selectedIndices)
                MenuOption(pos + 1, BrowserFormParser.formatOptionLabel(current)) {
                    if (!selectedIndices.add(option.index)) {
                        selectedIndices.remove(option.index)
                    }
                    dialog?.updateOptions(buildMenuOptions(), preserveFocus = true)
                }
            }

        dialog =
            OptionsMenuDialog(
                context = context,
                title = action.title,
                options = buildMenuOptions(),
                initialPage = action.initialPage,
                dismissOnSelect = false,
                leftLabel = "Done",
                onLeft = {
                    val ordered = action.options.map { it.index }.filter { it in selectedIndices }
                    setBrowserSelectedOptions(webView, index, ordered, targetToken)
                    dialog?.dismiss()
                },
            ).apply {
                setOnDismissListener { onDialogDismissed(targetToken, onCompleted) }
                show()
            }
    }

    private fun onDialogDismissed(
        targetToken: String,
        onCompleted: (() -> Unit)?,
    ) {
        if (targetToken.isNotEmpty()) clearBrowserFormTarget(webView, targetToken)
        resumeBrowserDomObserver(webView)
        if (context.findDialogHost() == null) {
            onReturnFocus()
        }
        onCompleted?.invoke()
    }

    private fun isHostUnavailable(): Boolean = context is Activity && (context.isFinishing || context.isDestroyed)
}
