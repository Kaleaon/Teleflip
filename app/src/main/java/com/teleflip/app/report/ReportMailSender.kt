// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * Opens the phone's mail composer for a queued bug report (queue item 6:
 * automatic bug reporting; Joe's order Dec 4, 2026 — reports leave the
 * phone only through his mail composer, with To / Subject / Body
 * auto-filled by [BugReportEmail]).
 *
 * Primary route is `ACTION_SEND` (`message/rfc822`, so only mail apps
 * answer) carrying the full body ([BugReportEmail.bodyFor]); when no
 * mail app answers that, it falls back to `ACTION_SENDTO` with the
 * `mailto:` link ([BugReportEmail.mailtoUri], summary only). The report
 * stays queued until the shell confirms the mail was sent — the caller
 * drops it with [ReportQueue.remove] after Joe confirms; this sender
 * never removes anything itself. Every method never throws: a failed
 * launch is a false return, never a crash on the report path.
 */
object ReportMailSender {
    /**
     * True when some app on the phone handles mail. Probe is a
     * `mailto:` intent to the collection inbox, which any mail app
     * answers.
     */
    fun hasMailApp(context: Context): Boolean =
        try {
            val probe =
                Intent(
                    Intent.ACTION_SENDTO,
                    Uri.parse("mailto:${BugReportEmail.RECIPIENT}"),
                )
            context.getPackageManager().resolveActivity(probe, 0) != null
        } catch (_: Exception) {
            false
        }

    /**
     * Opens the mail composer for [report]. Returns true when a
     * composer was launched, false when no mail app answered or the
     * launch failed. Never throws.
     */
    fun sendReport(
        context: Context,
        report: BugReport,
    ): Boolean {
        val send =
            Intent(Intent.ACTION_SEND).apply {
                setType("message/rfc822")
                putExtra(Intent.EXTRA_EMAIL, arrayOf(BugReportEmail.RECIPIENT))
                putExtra(Intent.EXTRA_SUBJECT, BugReportEmail.subjectFor(report))
                putExtra(Intent.EXTRA_TEXT, BugReportEmail.bodyFor(report))
            }
        if (launch(context, send)) return true
        val mailto =
            Intent(
                Intent.ACTION_SENDTO,
                Uri.parse(BugReportEmail.mailtoUri(report)),
            )
        return launch(context, mailto)
    }

    /**
     * Opens the composer for the oldest queued report and returns
     * that report, or null when the queue is empty or no mail app
     * answered. The caller drops the returned report with
     * [ReportQueue.remove] only after Joe confirms the mail was sent.
     */
    fun sendOldestPending(
        context: Context,
        queue: ReportQueue,
    ): BugReport? {
        val report = queue.pending().firstOrNull() ?: return null
        return if (sendReport(context, report)) report else null
    }

    private fun launch(
        context: Context,
        intent: Intent,
    ): Boolean {
        return try {
            if (context.getPackageManager().resolveActivity(intent, 0) == null) {
                return false
            }
            if (context !is Activity) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
