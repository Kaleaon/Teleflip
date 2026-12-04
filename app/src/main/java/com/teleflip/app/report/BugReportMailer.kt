// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Opens the phone's mail composer for a queued bug report (queue
 * item 6: automatic bug reporting; Joe's Dec 4 order — the mail
 * composer with To / Subject / Body auto-filled).
 *
 * This is the FALLBACK transport: the hands-off endpoint
 * (~/workspace/bug-report-endpoint/) is the primary once its public
 * leg deploys; email stays for when the endpoint is unreachable or
 * the phone has no route to it. There is no network send and no
 * embedded mail credential here — [BugReportEmail.mailtoUri] builds
 * the `mailto:` link and the OS hands it to the mail app; Joe taps
 * Send. The report stays queued until the caller confirms the mail
 * was sent ([AdbReporter.dropReport]).
 *
 * [openComposer] never throws: no mail app on the phone is a normal
 * outcome on a Go device, reported as false so the caller can say
 * so in plain language and keep the report queued.
 */
object BugReportMailer {
    /**
     * Opens the mail composer for [mailtoUri]. Returns true when a
     * mail app opened, false when none is installed (or the launch
     * failed another way) — the caller keeps the report queued.
     */
    fun openComposer(
        context: Context,
        mailtoUri: String,
    ): Boolean =
        try {
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse(mailtoUri))
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
}
