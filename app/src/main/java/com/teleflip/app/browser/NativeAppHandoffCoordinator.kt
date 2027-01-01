// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

/**
 * Stateless cross-API coordinator for handing outbound `http`/`https` links to
 * installed non-browser native Android apps before falling back to
 * [BrowserActivity] or the external browser.
 *
 * Kept stateless so both the main process and [BrowserActivity]'s `:browser`
 * process can invoke it safely without shared state or IPC.
 *
 * - API 30+ (Android 11–15): launches `ACTION_VIEW` with
 *   [Intent.CATEGORY_BROWSABLE] and [Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER],
 *   catching [ActivityNotFoundException] to trigger fallback without requiring
 *   `QUERY_ALL_PACKAGES`.
 * - API 26–29 (Android 8.0–10, including Schok SC3218 Android 8.1 Go): queries
 *   [PackageManager.queryIntentActivities] with [NativeAppHandoffPolicy.BROWSER_PROBE_URL]
 *   to identify generic browsers, filters them and TeleFlip itself out of the
 *   target URL's resolved activities, and launches the matching non-browser
 *   activity with [Intent.CATEGORY_BROWSABLE].
 */
object NativeAppHandoffCoordinator {
    /**
     * Builds an `ACTION_VIEW` intent that always carries
     * [Intent.CATEGORY_BROWSABLE] so external launches stay constrained to
     * browsable components.
     */
    @SuppressLint("InlinedApi")
    fun buildExternalViewIntent(
        url: String,
        requireNonBrowser: Boolean = false,
        addNewTaskFlag: Boolean = false,
    ): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse(url.trim())).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            if (requireNonBrowser) {
                addFlags(Intent.FLAG_ACTIVITY_REQUIRE_NON_BROWSER)
            }
            if (addNewTaskFlag) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }

    /**
     * Launches an external `ACTION_VIEW` intent with [Intent.CATEGORY_BROWSABLE].
     * Never throws: returns `false` if no handler exists or launch fails.
     */
    fun openExternally(
        context: Context,
        url: String,
    ): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        val intent =
            buildExternalViewIntent(
                url = trimmed,
                requireNonBrowser = false,
                addNewTaskFlag = context !is Activity,
            )
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Attempts to hand off an `http`/`https` [url] to an installed non-browser
     * native Android app. Returns `true` if a native app was launched, or
     * `false` if the caller should fall back to [BrowserActivity] / WebView or
     * external browser launch.
     */
    fun tryOpenInNativeApp(
        context: Context,
        url: String,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Boolean {
        val trimmed = url.trim()
        if (!NativeAppHandoffPolicy.isWebUrl(trimmed)) return false
        return if (sdkInt >= Build.VERSION_CODES.R) {
            tryOpenApi30Plus(context, trimmed)
        } else {
            tryOpenLegacy(context, trimmed)
        }
    }

    private fun tryOpenApi30Plus(
        context: Context,
        url: String,
    ): Boolean {
        val intent =
            buildExternalViewIntent(
                url = url,
                requireNonBrowser = true,
                addNewTaskFlag = context !is Activity,
            )
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("QueryPermissionsNeeded")
    private fun tryOpenLegacy(
        context: Context,
        url: String,
    ): Boolean {
        // Only invoked on API 26–29 where package visibility filtering does
        // not apply and QUERY_ALL_PACKAGES is neither needed nor declared.
        val pm = context.packageManager ?: return false
        val probeIntent = buildExternalViewIntent(NativeAppHandoffPolicy.BROWSER_PROBE_URL)
        val browserPackages =
            pm
                .queryIntentActivities(probeIntent, PackageManager.MATCH_DEFAULT_ONLY)
                .mapNotNull { it.activityInfo?.packageName }
                .toSet()

        val targetIntent = buildExternalViewIntent(url)
        val candidates =
            pm
                .queryIntentActivities(targetIntent, PackageManager.MATCH_DEFAULT_ONLY)
                .mapNotNull { resolveInfo ->
                    val info = resolveInfo.activityInfo ?: return@mapNotNull null
                    NativeAppHandoffPolicy.ResolvedHandler(
                        packageName = info.packageName.orEmpty(),
                        activityName = info.name.orEmpty(),
                        exported = info.exported,
                    )
                }

        val target =
            NativeAppHandoffPolicy.selectNonBrowserHandler(
                candidates = candidates,
                browserPackages = browserPackages,
                ownPackageName = context.packageName,
            ) ?: return false

        val launchIntent =
            buildExternalViewIntent(
                url = url,
                requireNonBrowser = false,
                addNewTaskFlag = context !is Activity,
            ).apply {
                setClassName(target.packageName, target.activityName)
            }
        return try {
            context.startActivity(launchIntent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }
}
