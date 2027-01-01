// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

/**
 * Pure routing and package-filtering rules for handing outbound web links to
 * installed non-browser native Android apps.
 *
 * Kept free of `android.*` imports so plain JUnit tests cover every rule.
 */
object NativeAppHandoffPolicy {
    /**
     * Benign RFC 2606 HTTPS URL used on API 26–29 to discover generic web
     * browser packages via `PackageManager.queryIntentActivities`.
     */
    const val BROWSER_PROBE_URL: String = "https://example.com/"

    /** System chooser/resolver package that is never a target native app. */
    private const val ANDROID_SYSTEM_PACKAGE: String = "android"

    /** Minimal platform-neutral description of a resolved `ACTION_VIEW` activity. */
    data class ResolvedHandler(
        val packageName: String,
        val activityName: String,
        val exported: Boolean = true,
    )

    /**
     * Returns `true` only for non-empty `http://` and `https://` URLs with a
     * non-blank authority/remainder. Rejects `about:blank`, `tg://`, `tel:`,
     * `mailto:`, `intent:`, `file:`, `javascript:`, `data:`, and schemeless
     * strings.
     */
    fun isWebUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        val schemeSep = trimmed.indexOf("://")
        if (schemeSep <= 0) return false
        val scheme = trimmed.substring(0, schemeSep).lowercase()
        if (scheme != "http" && scheme != "https") return false
        return trimmed.substring(schemeSep + 3).isNotBlank()
    }

    /**
     * Selects the highest-priority non-browser native app handler on API 26–29
     * by excluding generic browser packages, TeleFlip's own package, system
     * resolver entries, non-exported activities, and blank descriptors.
     */
    fun selectNonBrowserHandler(
        candidates: List<ResolvedHandler>,
        browserPackages: Set<String>,
        ownPackageName: String,
    ): ResolvedHandler? =
        candidates.firstOrNull { candidate ->
            candidate.exported &&
                candidate.packageName.isNotBlank() &&
                candidate.activityName.isNotBlank() &&
                candidate.packageName != ownPackageName &&
                candidate.packageName != ANDROID_SYSTEM_PACKAGE &&
                candidate.packageName !in browserPackages
        }
}
