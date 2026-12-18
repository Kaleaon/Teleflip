// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.browser.MiniAppBridge
import com.teleflip.app.browser.parseMiniAppInvoiceSlug
import com.teleflip.app.security.PasscodeManager
import com.teleflip.app.telegram.AuthState
import com.teleflip.app.telegram.MiniAppInvoiceBridge
import com.teleflip.app.telegram.TelegramManager

/**
 * Main-process host Activity for Mini App invoice checkout (`web_app_open_invoice`).
 *
 * Kept separate from `MainActivity` (`launchMode="singleTask"`) so launching
 * checkout over `BrowserActivity` (`:browser`) does not clear `BrowserActivity`
 * from the back stack, preserving the Mini App WebView state while payment
 * confirmation runs in the main process.
 */
class MiniAppInvoiceActivity : AppCompatActivity() {
    private var requestId: String? = null
    private var finishedReporting = false

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeApplier.applyTheme(this)
        super.onCreate(savedInstanceState)

        requestId = intent?.getStringExtra(EXTRA_REQUEST_ID)
        val slug = parseMiniAppInvoiceSlug(intent?.getStringExtra(EXTRA_INVOICE_SLUG))
        val manager = TelegramManager.getInstance(applicationContext)
        if (slug == null || PasscodeManager.isLocked(this) || manager.authState.value !is AuthState.Ready) {
            StatusMessageDispatcher.showStatus(this, "Sign in and unlock TeleFlip to complete payment", isError = true)
            reportAndFinish(MiniAppBridge.INVOICE_STATUS_FAILED)
            return
        }

        val menus =
            InvoicePaymentMenus(
                activity = this,
                manager = manager,
                menu = { title, options ->
                    OptionsMenuDialog(this, title, options).show()
                },
                notify = { message, isError ->
                    StatusMessageDispatcher.showStatus(this, message, isError = isError)
                },
            )
        menus.openInvoiceBySlug(slug) { status ->
            reportAndFinish(status)
        }
    }

    override fun onDestroy() {
        if (!finishedReporting) {
            MiniAppInvoiceBridge.complete(requestId, MiniAppBridge.INVOICE_STATUS_CANCELLED)
            finishedReporting = true
        }
        super.onDestroy()
    }

    private fun reportAndFinish(status: String) {
        if (!finishedReporting) {
            finishedReporting = true
            MiniAppInvoiceBridge.complete(requestId, status)
        }
        if (!isFinishing) finish()
    }

    companion object {
        const val EXTRA_INVOICE_SLUG = "com.teleflip.app.MINI_APP_INVOICE_SLUG"
        const val EXTRA_REQUEST_ID = "com.teleflip.app.MINI_APP_INVOICE_REQUEST_ID"

        fun buildIntent(
            context: Context,
            slug: String,
            requestId: String,
        ): Intent =
            Intent(context, MiniAppInvoiceActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(EXTRA_INVOICE_SLUG, slug)
                putExtra(EXTRA_REQUEST_ID, requestId)
            }
    }
}
