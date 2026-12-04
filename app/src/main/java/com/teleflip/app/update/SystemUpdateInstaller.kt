// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/*
 * System-installer half of the self-update flow (1.0.7, Phase 1.0.7
 * spec §2 step 6 / §4).
 *
 * Opens the system installer for a verified APK through the
 * FileProvider the app already declares (`${applicationId}.files` —
 * same authority the attachment opener uses). The install only
 * launches when the system allows this app to request installs
 * (`canRequestPackageInstalls()`); when it does not, [install]
 * returns false and the caller — the UpdateDialog step — deep-links
 * Joe once to the per-app unknown-sources toggle via
 * [unknownAppSourcesIntent] instead of looping him there. Any
 * failure to build or launch the intent returns false, never throws.
 * Only ever called after the SHA-256 + signer gates passed.
 */

/** [UpdateInstaller] that hands a verified APK to the system installer. */
class SystemUpdateInstaller(
    private val context: Context,
) : UpdateInstaller {
    override fun install(apkFile: File): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) return false
        return try {
            val uri: Uri =
                FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.files",
                    apkFile,
                )
            val intent =
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, APK_MIME_TYPE)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        /** MIME type the system installer expects for an APK. */
        const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    }
}

/**
 * Intent that opens this app's "install unknown apps" toggle
 * (Android 8.1 per-app setting). The UpdateDialog shows it with a
 * one-line explanation when [SystemUpdateInstaller.install] reports
 * installs are not allowed yet.
 */
fun unknownAppSourcesIntent(context: Context): Intent =
    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
        data = Uri.parse("package:${context.packageName}")
    }
