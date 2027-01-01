// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.UiText
import com.teleflip.app.storage.NetworkScopeUsage
import com.teleflip.app.storage.NetworkUsagePolicy
import com.teleflip.app.storage.NetworkUsageSummary
import com.teleflip.app.telegram.TelegramManager

/**
 * D-pad / keypad Network Usage dialog flow backed by TDLib
 * [TelegramManager.getNetworkStatistics] and [TelegramManager.resetNetworkStatistics].
 */
class NetworkUsageSettingsDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
) {
    fun showNetworkUsageDialog() {
        AsyncOptionsMenu.showWithController(
            activity = activity,
            config =
                AsyncMenuConfig(
                    title = activity.getString(R.string.menu_network_usage_title),
                    loadingLabel = activity.getString(R.string.menu_network_usage_loading),
                    loadingSubtitle = activity.getString(R.string.menu_network_usage_loading_subtitle),
                    centerSoftkeyLabel = activity.getString(R.string.menu_network_usage_open),
                ),
        ) { controller, complete ->
            telegramManager.getNetworkStatistics { summary, error ->
                if (!controller.isActive()) return@getNetworkStatistics
                if (error != null || summary == null) {
                    controller.dialog.subtitleBanner = null
                    controller.dialog.secondaryHint = null
                    val message = error?.takeIf { it.isNotBlank() } ?: activity.getString(R.string.menu_network_usage_load_error)
                    complete(AsyncMenuResult.Error(message))
                } else {
                    val options = buildOverviewOptions(summary)
                    controller.dialog.subtitleBanner =
                        NetworkUsagePolicy.formatSinceDate(summary.sinceDateSeconds).ifBlank { null }
                    controller.dialog.secondaryHint =
                        activity.getString(R.string.menu_network_usage_hint, options.size)
                    complete(
                        AsyncMenuResult.Loaded(
                            options = options,
                            title = NetworkUsagePolicy.formatOverviewTitle(summary.all.totalBytes),
                        ),
                    )
                }
            }
        }
    }

    private fun buildOverviewOptions(summary: NetworkUsageSummary): List<MenuOption> {
        val openLabel = activity.getString(R.string.menu_network_usage_open)
        val options = mutableListOf<MenuOption>()
        summary.visibleScopes().forEach { scopeUsage ->
            options.add(
                MenuOption(
                    id = options.size + 1,
                    title = NetworkUsagePolicy.formatScopeRowTitle(scopeUsage),
                    subtitle = NetworkUsagePolicy.formatScopeRowSubtitle(scopeUsage),
                    centerSoftkeyLabel = openLabel,
                ) {
                    showScopeBreakdownDialog(scopeUsage)
                },
            )
        }
        options.add(
            MenuOption(
                id = options.size + 1,
                title = UiText.resource(R.string.menu_network_usage_reset_title),
                isDestructive = true,
                subtitle = activity.getString(R.string.menu_network_usage_reset_subtitle),
                centerSoftkeyLabel = activity.getString(R.string.menu_network_usage_reset_softkey),
                requiresConfirmation = true,
                confirmTitle = activity.getString(R.string.menu_network_usage_reset_confirm_title),
                confirmMessage = activity.getString(R.string.menu_network_usage_reset_confirm_message),
                confirmLabel = activity.getString(R.string.menu_network_usage_reset_softkey),
            ) {
                runResetNetworkStatistics()
            },
        )
        return options
    }

    private fun showScopeBreakdownDialog(scopeUsage: NetworkScopeUsage) {
        val options =
            if (scopeUsage.byCategory.isEmpty()) {
                listOf(
                    AsyncOptionsMenuController.nonInteractiveRow(
                        id = 1,
                        title = activity.getString(R.string.menu_network_usage_no_data),
                    ),
                )
            } else {
                scopeUsage.byCategory.mapIndexed { idx, categoryUsage ->
                    AsyncOptionsMenuController.nonInteractiveRow(
                        id = idx + 1,
                        title = NetworkUsagePolicy.formatCategoryRowTitle(categoryUsage),
                        subtitle = NetworkUsagePolicy.formatCategoryRowSubtitle(categoryUsage),
                    )
                }
            }
        OptionsMenuDialog(
            context = activity,
            title = NetworkUsagePolicy.formatScopeTitle(scopeUsage),
            options = options,
            onCancel = { showNetworkUsageDialog() },
            dismissOnSelect = false,
            centerSoftkeyLabel = "",
        ).apply {
            subtitleBanner = NetworkUsagePolicy.formatScopeRowSubtitle(scopeUsage)
        }.show()
    }

    private fun runResetNetworkStatistics() {
        if (activity.isFinishing || activity.isDestroyed) return
        val progressDialog =
            OptionsMenuDialog(
                activity,
                activity.getString(R.string.menu_network_usage_resetting_title),
                listOf(
                    MenuOption(
                        id = 1,
                        title = UiText.resource(R.string.menu_network_usage_resetting_row),
                        isInteractive = false,
                    ) {},
                ),
            )
        var cancelled = false
        progressDialog.setOnDismissListener { cancelled = true }
        progressDialog.show()

        telegramManager.resetNetworkStatistics { ok, error ->
            val wasCancelled = cancelled
            progressDialog.setOnDismissListener(null)
            if (progressDialog.isShowing) {
                progressDialog.dismiss()
            }
            if (activity.isFinishing || activity.isDestroyed) return@resetNetworkStatistics
            if (ok) {
                notify(activity.getString(R.string.menu_network_usage_reset_success), false)
            } else {
                val msg = error?.takeIf { it.isNotBlank() } ?: activity.getString(R.string.menu_network_usage_reset_error)
                notify(msg, true)
            }
            if (!wasCancelled) {
                showNetworkUsageDialog()
            }
        }
    }
}
