// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Email transport for queued bug reports (queue item 6: automatic
 * bug reporting; Joe's order Dec 4, 2026 — "gonna use your email
 * to collect all bug reports, have it auto filled").
 *
 * This is the FALLBACK transport: the hands-off endpoint
 * (~/workspace/bug-report-endpoint/) is the primary once its public
 * leg deploys (Joe, Dec 4, 2026 — email is not hands-off enough);
 * the composer stays for when the endpoint is unreachable or the
 * phone has no route to it. There is no network send and no
 * embedded mail credential: the app opens the phone's mail composer
 * with To / Subject / Body auto-filled and Joe taps Send. [bodyFor] is the full body for
 * the native composer (`ACTION_SEND` `EXTRA_TEXT`, with the report
 * JSON attached); [mailtoUri] is the fallback for handlers that
 * only take a `mailto:` link, and carries the summary only because
 * mail handlers truncate long bodies. Reports stay queued until
 * the shell confirms the mail was sent — [ReportQueue.remove]
 * drops the ids that were sent.
 *
 * Every text field is redacted through [ReportRedactor] before it
 * reaches a subject, body, or URI, so this helper is safe by
 * construction even when handed a report that was never enqueued.
 * Pure JVM: no `android.*` imports, so it runs in plain JUnit.
 */
object BugReportEmail {
    /** Collection inbox: Tinker's Muse Mail. */
    const val RECIPIENT: String = "tinker-ai@muse.ai"

    /** App name as it appears in the subject line. */
    const val APP_NAME: String = "TeleFlip"

    /**
     * Maximum body characters carried in a `mailto:` URI. Mail
     * handlers truncate long bodies (~1,800 chars is the safe core
     * limit); the full body goes through the native composer
     * ([bodyFor]) instead.
     */
    const val MAX_MAILTO_BODY_CHARS: Int = 1500

    /** `[Bug Report] TeleFlip <version> Android <kind>: <component>`. */
    fun subjectFor(report: BugReport): String {
        val redacted = redacted(report)
        return "[Bug Report] $APP_NAME ${redacted.appVersion} Android ${redacted.kind}: ${redacted.component}"
    }

    /**
     * Full body for the native mail composer: human-readable header
     * + context + detail + log tail, then the full report JSON under
     * `--- Report JSON ---`.
     */
    fun bodyFor(report: BugReport): String {
        val redacted = redacted(report)
        val out = StringBuilder()
        out.append("TeleFlip bug report\n")
        out.append("\n")
        out.append("App: $APP_NAME ${redacted.appVersion} (${redacted.appVersionCode})\n")
        out.append("Device: ${redacted.deviceModel}, Android API ${redacted.deviceApi}\n")
        out.append("Kind: ${redacted.kind}\n")
        out.append("Component: ${redacted.component}\n")
        out.append("Time: ${formatTime(redacted.epochMs)}\n")
        out.append("Message: ${redacted.message}\n")
        if (redacted.stackTrace != null) {
            out.append("\nStack trace:\n")
            out.append(redacted.stackTrace)
            out.append("\n")
        }
        if (redacted.logTail.isNotEmpty()) {
            out.append("\n--- Log tail ---\n")
            redacted.logTail.forEach { line -> out.append(line).append("\n") }
        }
        out.append("\n--- Report JSON ---\n")
        out.append(BugReportJson.encode(redacted))
        out.append("\n")
        return out.toString()
    }

    /**
     * Short body for a `mailto:` URI: header + message only, cut at
     * a line boundary inside [MAX_MAILTO_BODY_CHARS]. The stack
     * trace, log tail, and report JSON travel with the native
     * composer ([bodyFor]), not with the link.
     */
    fun mailtoBodyFor(report: BugReport): String {
        val redacted = redacted(report)
        val lines =
            listOf(
                "TeleFlip bug report",
                "App: $APP_NAME ${redacted.appVersion} (${redacted.appVersionCode})",
                "Device: ${redacted.deviceModel}, Android API ${redacted.deviceApi}",
                "Kind: ${redacted.kind}",
                "Component: ${redacted.component}",
                "Message: ${redacted.message}",
                "",
                "Full stack trace, log tail and report JSON travel with the native mail composer — this link carries the summary only.",
            )
        val full = lines.joinToString("\n")
        if (full.length <= MAX_MAILTO_BODY_CHARS) return full
        val cut = full.take(MAX_MAILTO_BODY_CHARS)
        val boundary = cut.lastIndexOf('\n')
        val head = if (boundary > 0) cut.substring(0, boundary) else cut
        return "$head\n… (truncated — full report in the queued copy)"
    }

    /** `mailto:` URI opening the composer with To / Subject / Body filled. */
    fun mailtoUri(report: BugReport): String {
        val subject = encode(subjectFor(report))
        val body = encode(mailtoBodyFor(report))
        return "mailto:$RECIPIENT?subject=$subject&body=$body"
    }

    /** The report with every text field redacted. */
    private fun redacted(report: BugReport): BugReport =
        report.copy(
            component = ReportRedactor.redact(report.component),
            message = ReportRedactor.redact(report.message),
            stackTrace = report.stackTrace?.let { ReportRedactor.redact(it) },
            logTail = report.logTail.map { ReportRedactor.redact(it) },
        )

    private fun formatTime(epochMs: Long): String {
        val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return "${format.format(Date(epochMs))} UTC"
    }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())
}
