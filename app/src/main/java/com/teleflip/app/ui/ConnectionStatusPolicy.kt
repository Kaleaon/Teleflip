package com.teleflip.app.ui

import android.content.Context
import com.teleflip.app.R
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramManager

/**
 * Helpers for classifying degraded TDLib connection states and opening
 * inline connection/proxy recovery actions from chat screens.
 */
object ConnectionStatusPolicy {
    private val HEALTHY_STATES =
        setOf(
            "Online",
            "Online via Proxy",
            "Connected",
            "Ready",
        )

    /**
     * Returns true when [status] represents a non-online / degraded state
     * (e.g. "Offline", "Waiting for network", "Connecting...", "Connecting via Proxy...",
     * "Proxy...", "Updating...", "Init error").
     */
    fun isDegraded(status: String): Boolean = status.isNotBlank() && status !in HEALTHY_STATES

    /**
     * Opens a compact recovery menu offering manual reconnect and direct
     * access to [ProxySettingsDialog] without leaving the current screen.
     */
    fun showConnectionRecoveryMenu(
        context: Context,
        telegramManager: TelegramManager,
        notify: ((String, Boolean) -> Unit)? = null,
    ) {
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_connection_status_policy_reconnect)) {
                    telegramManager.retryConnection()
                    if (notify != null) {
                        notify("Reconnecting...", false)
                    } else {
                        StatusMessageDispatcher.showStatus(context, "Reconnecting...", isError = false)
                    }
                },
                MenuOption(2, UiText.resource(R.string.menu_connection_status_policy_proxy_settings)) {
                    ProxySettingsDialog(
                        context = context,
                        telegramManager = telegramManager,
                        timeoutMs = telegramManager.keypadTimeoutMs,
                    ).show()
                },
            )
        OptionsMenuDialog(context, "Connection & Proxy", options).show()
    }
}
