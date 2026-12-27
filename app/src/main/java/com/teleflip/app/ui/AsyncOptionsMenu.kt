// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.os.Looper
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.UiText

data class AsyncMenuConfig(
    val title: String,
    val loadingLabel: String,
    val loadingSubtitle: String = "",
    val onCancel: (() -> Unit)? = null,
    val dismissOnSelect: Boolean = true,
    val centerSoftkeyLabel: String = if (dismissOnSelect) "Select" else "Toggle",
)

sealed class AsyncMenuResult {
    data class Loaded(
        val options: List<MenuOption>,
        val title: String? = null,
    ) : AsyncMenuResult()

    data class Empty(
        val message: String,
        val title: String? = null,
        val extraOptions: List<MenuOption> = emptyList(),
    ) : AsyncMenuResult()

    data class Error(
        val message: String,
        val title: String? = null,
    ) : AsyncMenuResult()
}

class AsyncOptionsMenuController internal constructor(
    private val activity: AppCompatActivity,
    private val config: AsyncMenuConfig,
    private val loader: (AsyncOptionsMenuController, (AsyncMenuResult) -> Unit) -> Unit,
) {
    private var cancelled: Boolean = false
    private var loading: Boolean = false
    private var requestGeneration: Int = 0

    val dialog: OptionsMenuDialog =
        OptionsMenuDialog(
            context = activity,
            title = config.title,
            options = loadingOptions(),
            onCancel = config.onCancel,
            dismissOnSelect = config.dismissOnSelect,
            centerSoftkeyLabel = config.centerSoftkeyLabel,
        ).apply {
            setOnDismissListener { cancelled = true }
        }

    fun isActive(): Boolean = !cancelled && dialog.isShowing && !activity.isFinishing && !activity.isDestroyed

    fun runIfActive(block: () -> Unit) {
        runOnMain {
            if (isActive()) {
                block()
            }
        }
    }

    internal fun start() {
        dialog.show()
        beginLoad(showLoadingRow = false)
    }

    fun retry() {
        if (loading || !isActive()) return
        beginLoad(showLoadingRow = true)
    }

    fun updateInPlace(
        options: List<MenuOption>,
        title: String? = null,
        preserveFocus: Boolean = false,
    ): Boolean {
        if (!isActive()) return false
        dialog.updateOptions(options, newTitle = title, preserveFocus = preserveFocus)
        return true
    }

    private fun beginLoad(showLoadingRow: Boolean) {
        if (!isActive()) return
        loading = true
        val generation = ++requestGeneration
        if (showLoadingRow) {
            dialog.updateOptions(loadingOptions(), newTitle = config.title)
        }
        loader(this) { result ->
            runOnMain {
                applyResult(generation, result)
            }
        }
    }

    private fun applyResult(
        generation: Int,
        result: AsyncMenuResult,
    ) {
        if (generation != requestGeneration || !isActive()) return
        loading = false
        when (result) {
            is AsyncMenuResult.Loaded -> {
                val options =
                    result.options.ifEmpty {
                        listOf(nonInteractiveRow(1, "✓ Nothing to show"))
                    }
                dialog.updateOptions(options, newTitle = result.title)
            }
            is AsyncMenuResult.Empty -> {
                val options = listOf(nonInteractiveRow(1, result.message)) + result.extraOptions
                dialog.updateOptions(options, newTitle = result.title)
            }
            is AsyncMenuResult.Error -> {
                val message = result.message.trim().ifBlank { "Unable to load menu" }
                val options =
                    listOf(
                        nonInteractiveRow(1, "⚠ $message"),
                        MenuOption(
                            id = 2,
                            title = UiText.resource(R.string.menu_async_options_retry),
                            centerSoftkeyLabel = "Retry",
                            dismissOnSelect = false,
                        ) {
                            retry()
                        },
                    )
                dialog.updateOptions(options, newTitle = result.title)
            }
        }
    }

    private fun loadingOptions(): List<MenuOption> =
        listOf(
            nonInteractiveRow(
                id = 1,
                title = config.loadingLabel,
                subtitle = config.loadingSubtitle,
            ),
        )

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            activity.runOnUiThread(block)
        }
    }

    companion object {
        fun nonInteractiveRow(
            id: Int,
            title: String,
            subtitle: String = "",
        ): MenuOption =
            MenuOption(
                id = id,
                title = title,
                subtitle = subtitle,
                isInteractive = false,
            ) {}
    }
}

object AsyncOptionsMenu {
    fun show(
        activity: AppCompatActivity,
        config: AsyncMenuConfig,
        load: ((AsyncMenuResult) -> Unit) -> Unit,
    ): AsyncOptionsMenuController? = showWithController(activity, config) { _, complete -> load(complete) }

    fun showWithController(
        activity: AppCompatActivity,
        config: AsyncMenuConfig,
        load: (AsyncOptionsMenuController, (AsyncMenuResult) -> Unit) -> Unit,
    ): AsyncOptionsMenuController? {
        if (activity.isFinishing || activity.isDestroyed) return null
        val controller = AsyncOptionsMenuController(activity, config, load)
        controller.start()
        return controller
    }
}
