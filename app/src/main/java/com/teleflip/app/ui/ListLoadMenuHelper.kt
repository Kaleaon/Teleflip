// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ListLoadOutcome
import com.teleflip.app.model.UiText

@Suppress("LongParameterList")
internal fun <T> showOutcomeMenuDialog(
    activity: AppCompatActivity,
    baseTitle: String,
    loadingLabel: String,
    staleNoun: String,
    load: ((ListLoadOutcome<T>) -> Unit) -> Unit,
    successTitle: (T) -> String,
    buildItems: (T, Int) -> List<MenuOption>,
    extraFailureOptions: List<MenuOption> = emptyList(),
    onSuccess: ((T) -> Unit)? = null,
) {
    if (activity.isFinishing || activity.isDestroyed) return
    val dialog =
        OptionsMenuDialog(
            activity,
            baseTitle,
            listOf(AsyncOptionsMenuController.nonInteractiveRow(1, loadingLabel)),
        )
    var cancelled = false
    dialog.setOnDismissListener { cancelled = true }
    dialog.show()

    fun isInactive(): Boolean = cancelled || !dialog.isShowing || activity.isFinishing || activity.isDestroyed

    fun loadIntoDialog() {
        val retryInPlace = {
            dialog.subtitleBanner = null
            dialog.setLeftSoftkey("", null)
            dialog.updateOptions(
                listOf(AsyncOptionsMenuController.nonInteractiveRow(1, loadingLabel)),
                newTitle = baseTitle,
                focusPosition = 0,
            )
            loadIntoDialog()
        }
        val reopen = {
            showOutcomeMenuDialog(
                activity = activity,
                baseTitle = baseTitle,
                loadingLabel = loadingLabel,
                staleNoun = staleNoun,
                load = load,
                successTitle = successTitle,
                buildItems = buildItems,
                extraFailureOptions = extraFailureOptions,
                onSuccess = onSuccess,
            )
        }
        load { outcome ->
            if (isInactive()) return@load
            when (outcome) {
                is ListLoadOutcome.Success -> {
                    if (onSuccess != null) {
                        dialog.dismiss()
                        onSuccess(outcome.data)
                    } else {
                        dialog.subtitleBanner = null
                        dialog.setLeftSoftkey("", null)
                        dialog.updateOptions(
                            buildItems(outcome.data, 1),
                            newTitle = successTitle(outcome.data),
                            focusPosition = 0,
                        )
                    }
                }
                is ListLoadOutcome.StaleWithError -> {
                    dialog.subtitleBanner = outcome.error.staleBannerFor(staleNoun)
                    dialog.setLeftSoftkey("Retry", retryInPlace)
                    dialog.updateOptions(
                        listOf(
                            MenuOption(
                                1,
                                UiText.resource(R.string.menu_list_load_retry_refresh),
                                action = reopen,
                            ),
                        ) + buildItems(outcome.data, 2),
                        newTitle = baseTitle,
                        focusPosition = 0,
                    )
                }
                is ListLoadOutcome.Failure -> {
                    dialog.subtitleBanner = null
                    dialog.setLeftSoftkey("Retry", retryInPlace)
                    val failureOptions =
                        listOf(
                            AsyncOptionsMenuController.nonInteractiveRow(
                                1,
                                "⚠ ${outcome.error.title}",
                                subtitle = outcome.error.detail,
                            ),
                            MenuOption(2, UiText.resource(R.string.menu_async_options_retry), action = reopen),
                        ) + extraFailureOptions
                    dialog.updateOptions(
                        failureOptions,
                        newTitle = baseTitle,
                        focusPosition = 1,
                    )
                }
            }
        }
    }
    loadIntoDialog()
}
