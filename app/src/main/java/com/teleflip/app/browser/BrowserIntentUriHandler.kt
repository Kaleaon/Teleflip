// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import com.teleflip.app.ui.StatusMessageDispatcher
import java.net.URI
import java.net.URISyntaxException

/**
 * Parses, sanitizes, and launches `intent:` URIs from the in-app browser with
 * safe `http`/`https` `S.browser_fallback_url` support.
 *
 * Lives outside [BrowserActivity] to keep the activity under Detekt's
 * LargeClass threshold.
 */
object BrowserIntentUriHandler {
    const val EXTRA_BROWSER_FALLBACK_URL = "browser_fallback_url"

    private const val MSG_NO_APP = "No app can open this link"
    private const val MSG_UNSUPPORTED_LINK = "Unsupported link type"

    private const val GRANT_URI_PERMISSION_FLAGS =
        Intent.FLAG_GRANT_READ_URI_PERMISSION or
            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
            Intent.FLAG_GRANT_PREFIX_URI_PERMISSION

    private val BLOCKED_DATA_SCHEMES =
        setOf("intent", "file", "javascript", "data", "content")

    /** Allows only a missing action or [Intent.ACTION_VIEW]. */
    internal fun isAllowedAction(action: String?): Boolean = action == null || action == Intent.ACTION_VIEW

    /** Rejects nested `intent:` and dangerous local/script schemes. */
    internal fun isAllowedDataScheme(scheme: String?): Boolean {
        if (scheme.isNullOrBlank()) return true
        return scheme.trim().lowercase() !in BLOCKED_DATA_SCHEMES
    }

    /**
     * Returns [rawUrl] trimmed only when it is a valid `http` or `https` URL
     * with a non-blank host; rejects `about:blank`, `file:`, `javascript:`,
     * `data:`, `content:`, `intent:`, and malformed URLs.
     */
    internal fun safeFallbackUrl(rawUrl: String?): String? {
        val url = rawUrl?.trim().orEmpty()
        if (url.isEmpty()) return null
        if (url.any { it.isWhitespace() || it.isISOControl() }) return null
        val uri =
            try {
                URI(url)
            } catch (_: URISyntaxException) {
                return null
            }
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank()) return null
        return url
    }

    /**
     * Parses [rawUrl] as an `intent:` URI, strips dangerous fields, enforces
     * [Intent.CATEGORY_BROWSABLE], and launches it. On
     * [ActivityNotFoundException], invokes [onFallbackUrl] when a safe
     * `http`/`https` `S.browser_fallback_url` is present, or shows an error
     * status otherwise.
     */
    fun handleIntentUri(
        context: Context,
        rawUrl: String,
        onFallbackUrl: (String) -> Unit,
    ) {
        val parsed =
            try {
                Intent.parseUri(rawUrl.trim(), Intent.URI_INTENT_SCHEME)
            } catch (_: URISyntaxException) {
                StatusMessageDispatcher.showStatus(context, MSG_UNSUPPORTED_LINK, isError = true)
                return
            } catch (_: IllegalArgumentException) {
                StatusMessageDispatcher.showStatus(context, MSG_UNSUPPORTED_LINK, isError = true)
                return
            }

        if (!isAllowedAction(parsed.action) || !isAllowedDataScheme(parsed.data?.scheme)) {
            StatusMessageDispatcher.showStatus(context, MSG_UNSUPPORTED_LINK, isError = true)
            return
        }

        val fallbackUrl = safeFallbackUrl(parsed.getStringExtra(EXTRA_BROWSER_FALLBACK_URL))
        sanitizeIntent(parsed)

        try {
            context.startActivity(parsed)
        } catch (_: ActivityNotFoundException) {
            if (fallbackUrl != null) {
                onFallbackUrl(fallbackUrl)
            } else {
                StatusMessageDispatcher.showStatus(context, MSG_NO_APP, isError = true)
            }
        } catch (_: SecurityException) {
            StatusMessageDispatcher.showStatus(context, MSG_NO_APP, isError = true)
        }
    }

    private fun sanitizeIntent(intent: Intent) {
        intent.component = null
        intent.selector = null
        intent.flags = intent.flags and GRANT_URI_PERMISSION_FLAGS.inv()
        intent.addCategory(Intent.CATEGORY_BROWSABLE)
    }
}
