package com.teleflip.app.ui

import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ConnectedWebsiteModel
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramManager

/**
 * Connected Websites (Telegram Login) management flow in Settings:
 * lists authorized third-party websites, inspects metadata, and
 * revokes one website or all websites with destructive confirmations.
 */
class ConnectedWebsitesDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
) {
    fun showConnectedWebsitesMenu() {
        if (isActivityGone()) return
        commitInputEngines()
        telegramManager.loadConnectedWebsites { websites, error ->
            if (isActivityGone()) return@loadConnectedWebsites
            if (error != null) {
                notify("Error: $error", true)
                restoreSettingsButtonFocus()
                return@loadConnectedWebsites
            }
            if (websites.isEmpty()) {
                showEmptyStateDialog()
                return@loadConnectedWebsites
            }
            showWebsitesListDialog(websites)
        }
    }

    private fun showEmptyStateDialog() {
        PromptDialog(
            activity,
            PromptSpec(
                title = "Connected Websites",
                message = "No connected websites",
                positive = null,
                negative = PromptAction("Back") { restoreSettingsButtonFocus() },
                onCancel = { restoreSettingsButtonFocus() },
            ),
        ).showSingleInstance("connected-websites")
    }

    private fun showWebsitesListDialog(websites: List<ConnectedWebsiteModel>) {
        val options = mutableListOf<MenuOption>()
        options.add(
            MenuOption(
                id = 1,
                title = UiText.resource(R.string.menu_connected_websites_disconnect_all),
                isDestructive = true,
                singleLineTitle = true,
            ) {
                confirmDisconnectAllWebsites(websites.size)
            },
        )
        websites.forEachIndexed { idx, website ->
            options.add(
                MenuOption(
                    id = idx + 2,
                    title = formatWebsiteRowSummary(website),
                    singleLineTitle = true,
                ) {
                    confirmDisconnectWebsite(website)
                },
            )
        }
        OptionsMenuDialog(
            context = activity,
            title = "Connected Websites (${websites.size})",
            options = options,
            onCancel = { restoreSettingsButtonFocus() },
        ).showSingleInstance("connected-websites")
    }

    private fun confirmDisconnectWebsite(website: ConnectedWebsiteModel) {
        if (isActivityGone()) return
        val domain = website.domainName.ifBlank { "Website #${website.id}" }
        PromptDialog(
            activity,
            PromptSpec(
                title = "Disconnect Website?",
                message = formatWebsiteDetails(website),
                positive =
                    PromptAction("Disconnect") {
                        telegramManager.disconnectWebsite(website.id) { ok, err ->
                            if (isActivityGone()) return@disconnectWebsite
                            if (ok) {
                                notify("Disconnected $domain", false)
                            } else {
                                notify("Error: ${err ?: "Failed to disconnect website"}", true)
                            }
                            showConnectedWebsitesMenu()
                        }
                    },
                negative = PromptAction("Cancel") { showConnectedWebsitesMenu() },
                destructive = true,
                onCancel = { showConnectedWebsitesMenu() },
            ),
        ).show()
    }

    private fun confirmDisconnectAllWebsites(count: Int) {
        if (isActivityGone()) return
        val message =
            if (count == 1) {
                "Log out of 1 connected website? You will need to log in again on that site."
            } else {
                "Log out of all $count connected websites? You will need to log in again on those sites."
            }
        PromptDialog(
            activity,
            PromptSpec(
                title = "Disconnect All Websites?",
                message = message,
                positive =
                    PromptAction("Disconnect All") {
                        telegramManager.disconnectAllWebsites { ok, err ->
                            if (isActivityGone()) return@disconnectAllWebsites
                            if (ok) {
                                notify("All websites disconnected", false)
                            } else {
                                notify("Error: ${err ?: "Failed to disconnect websites"}", true)
                            }
                            showConnectedWebsitesMenu()
                        }
                    },
                negative = PromptAction("Cancel") { showConnectedWebsitesMenu() },
                destructive = true,
                onCancel = { showConnectedWebsitesMenu() },
            ),
        ).show()
    }

    private fun restoreSettingsButtonFocus() {
        if (isActivityGone()) return
        activity.findViewById<View>(R.id.btn_connected_websites)?.let { btn ->
            // Post, don't request inline (slice 1017): dialog callbacks
            // run during dismiss, and DialogFocusFlow's generic
            // restore-to-pre-dialog-focus is itself posted from
            // onDialogDismissed — an inline request here is clobbered
            // when that runnable lands. Queuing after it makes this
            // flow's explicit target win. Exposed by slice 1016's
            // keyed replacement: the empty-state dialog now replaces
            // the list, so the count reaches zero and the generic
            // restore fires where it previously never did.
            btn.post {
                if (!isActivityGone() && btn.visibility == View.VISIBLE) {
                    btn.requestFocus()
                }
            }
        }
    }

    private fun isActivityGone(): Boolean = activity.isFinishing || activity.isDestroyed

    companion object {
        internal fun formatWebsiteRowSummary(website: ConnectedWebsiteModel): String {
            val domain = website.domainName.ifBlank { "Website #${website.id}" }
            return listOf(domain, website.browser, website.platform, website.ipAddress)
                .filter { it.isNotBlank() }
                .joinToString(" • ")
        }

        internal fun formatWebsiteDetails(website: ConnectedWebsiteModel): String {
            val domain = website.domainName.ifBlank { "Website #${website.id}" }
            val lines = mutableListOf(domain)
            if (website.browser.isNotBlank()) lines.add("Browser: ${website.browser}")
            if (website.platform.isNotBlank()) lines.add("Platform: ${website.platform}")
            if (website.ipAddress.isNotBlank()) lines.add("IP: ${website.ipAddress}")
            if (website.location.isNotBlank()) lines.add("Location: ${website.location}")
            if (website.loginDate.isNotBlank()) lines.add("Logged in: ${website.loginDate}")
            if (website.lastActiveDate.isNotBlank()) lines.add("Last active: ${website.lastActiveDate}")
            return lines.joinToString("\n")
        }
    }
}
