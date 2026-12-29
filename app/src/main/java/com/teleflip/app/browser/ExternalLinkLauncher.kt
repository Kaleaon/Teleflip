// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.teleflip.app.storage.BrowserStorage

/**
 * Shared Android intent handoff for outbound `http`/`https` links across
 * chat messages, profile bios, the in-app browser, and Mini Apps.
 *
 * Kept outside [BrowserActivity] and [BrowserModeControllers] so both stay
 * under Detekt complexity limits. Every URL passes through
 * [BrowserOpenExternal.openableUrl] first so non-web schemes (`file:`,
 * `javascript:`, `data:`, `intent:`) can never be launched.
 */
object ExternalLinkLauncher {
    private const val GENERIC_BROWSER_PROBE_URL = "https://example.com/"

    /**
     * Resolves the active [LinkRoutingMode], honoring the cross-process
     * [BrowserActivity.EXTRA_LINK_ROUTING_MODE] intent extra when present
     * so `:browser` never relies on stale `SharedPreferences`.
     */
    fun resolveLinkRoutingMode(context: Context): LinkRoutingMode {
        val extra = (context as? Activity)?.intent?.getStringExtra(BrowserActivity.EXTRA_LINK_ROUTING_MODE)
        return if (!extra.isNullOrBlank()) {
            LinkRoutingMode.fromId(extra)
        } else {
            BrowserStorage.getLinkRoutingMode(context)
        }
    }

    /**
     * Attempts to launch a non-browser native app for [rawUrl].
     *
     * Uses `Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER` on Android 11+ (API 30+),
     * and filters generic browser packages via `PackageManager` on Android 8.1–10
     * (API 27–29) without requiring `QUERY_ALL_PACKAGES`.
     *
     * Returns `true` if a native app was launched, `false` if none claimed the URL.
     */
    fun tryLaunchNativeApp(
        context: Context,
        rawUrl: String,
    ): Boolean {
        val safeUrl = BrowserOpenExternal.openableUrl(rawUrl) ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            launchWithRequireNonBrowserFlag(context, safeUrl)
        } else {
            launchFirstNonBrowserPackage(context, safeUrl)
        }
    }

    /**
     * Opens [rawUrl] in an external app:
     * - When `!forceChooser && mode == LinkRoutingMode.NATIVE_APPS_FIRST`, tries a
     *   non-browser native app first before falling back to the default app handler.
     * - Otherwise honors the device default app handler directly (`ACTION_VIEW` +
     *   `CATEGORY_BROWSABLE`) and wraps in `Intent.createChooser` only when
     *   [forceChooser] is `true`.
     *
     * Returns `true` if an activity was started, `false` if [rawUrl] is not an
     * openable web URL or no app can handle it.
     */
    fun openInExternalApp(
        context: Context,
        rawUrl: String,
        mode: LinkRoutingMode,
        forceChooser: Boolean = false,
    ): Boolean {
        val safeUrl = BrowserOpenExternal.openableUrl(rawUrl) ?: return false
        if (!forceChooser && mode == LinkRoutingMode.NATIVE_APPS_FIRST && tryLaunchNativeApp(context, safeUrl)) {
            return true
        }
        val viewIntent = buildViewIntent(context, safeUrl)
        val launchIntent =
            if (forceChooser) {
                Intent.createChooser(viewIntent, BrowserOpenExternal.chooserTitle(safeUrl)).apply {
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                viewIntent
            }
        return try {
            context.startActivity(launchIntent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    private fun launchWithRequireNonBrowserFlag(
        context: Context,
        safeUrl: String,
    ): Boolean {
        val intent =
            buildViewIntent(context, safeUrl).apply {
                addFlags(Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER)
            }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    private fun launchFirstNonBrowserPackage(
        context: Context,
        safeUrl: String,
    ): Boolean {
        val pm = context.packageManager
        val probeIntent = Intent(Intent.ACTION_VIEW, Uri.parse(GENERIC_BROWSER_PROBE_URL)).addCategory(Intent.CATEGORY_BROWSABLE)
        val genericBrowserPackages =
            pm
                .queryIntentActivities(probeIntent, PackageManager.MATCH_DEFAULT_ONLY)
                .mapNotNull { it.activityInfo?.packageName }
                .toSet()

        val urlIntent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).addCategory(Intent.CATEGORY_BROWSABLE)
        val urlHandlerPackages =
            pm
                .queryIntentActivities(urlIntent, PackageManager.MATCH_DEFAULT_ONLY)
                .mapNotNull { it.activityInfo?.packageName }

        val nativePackages =
            BrowserOpenExternal.filterNonBrowserPackages(
                urlHandlerPackages = urlHandlerPackages,
                genericBrowserPackages = genericBrowserPackages,
                selfPackage = context.packageName,
            )
        val targetPackage = nativePackages.firstOrNull() ?: return false
        val targetIntent = buildViewIntent(context, safeUrl).setPackage(targetPackage)
        return try {
            context.startActivity(targetIntent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        }
    }

    private fun buildViewIntent(
        context: Context,
        safeUrl: String,
    ): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}
