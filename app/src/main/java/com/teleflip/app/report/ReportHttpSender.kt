// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import java.net.HttpURLConnection
import java.net.URL

/**
 * Outcome of one [ReportHttpSender.send] attempt, mapped from the
 * endpoint's status handling (WIRING §0). The caller — the flush in
 * `AdbReporter`, step 2 — drops the report on [Sent] and
 * [DropTooLarge], keeps it queued on [KeepQueued], and keeps it
 * queued with a local log on [KeepQueuedRejected].
 */
sealed interface SendResult {
    /** 2xx — stored (includes the duplicate-200: retries are idempotent by design). */
    data object Sent : SendResult

    /** 401 / 5xx / network error — keep queued, retry on the next flush trigger. */
    data object KeepQueued : SendResult

    /**
     * 422 — the server says the report still contains a secret.
     * Keep queued for a redactor-gap fix to resend later; the
     * caller logs it locally. Never silently dropped: a 422 means
     * the redactor has a hole.
     */
    data object KeepQueuedRejected : SendResult

    /** Still 413 after one truncated retry — drop it; the caller logs it locally. */
    data object DropTooLarge : SendResult
}

/**
 * Silent background sender for queued bug reports (queue item 6:
 * automatic bug reporting; Joe's order Dec 6, 2026 — reports send
 * automatically, no email composer, no tap, no Vercel in any form).
 *
 * Pure Kotlin + java.net only: no Android imports, so this file is
 * plain-JUnit testable off-Gradle, like [UpdateDownloader] — and the
 * injectable [connectionFactory] seam is copied from it, so tests
 * fake 200/401/413/422/500 and thrown exceptions without a network.
 * The sender never throws: any failure returns a [SendResult] the
 * caller maps. It never runs on the UI thread (callers use a
 * background thread; the crash path never flushes from the dying
 * thread).
 *
 * The sender posts only what the queue already holds: every queued
 * report was redacted at enqueue ([ReportQueue.enqueue]), and the
 * wire body is built from that redacted report — nothing
 * credential/session/phone/message-content ever leaves the phone.
 * A blank endpoint or a blank key is a silent no-op (queue-only,
 * never a crash) — the rollback valve (WIRING §9).
 */
object ReportHttpSender {
    /** POST target for every queued report. Blank = no-op valve (WIRING §9). */
    const val DEFAULT_ENDPOINT: String = "https://bug-report-endpoint.kalaeon.workers.dev/report"

    /** Connect timeout for the report POST (the UpdateDownloader value). */
    const val CONNECT_TIMEOUT_MS: Int = 10_000

    /** Read timeout for the report POST (the UpdateDownloader value). */
    const val READ_TIMEOUT_MS: Int = 15_000

    /** No `HttpURLConnection` constant exists for 422. */
    private const val HTTP_UNPROCESSABLE_ENTITY: Int = 422

    /** Detail cap on the single truncated retry after a 413. */
    internal const val TRUNCATED_DETAIL_MAX_CHARS: Int = 32_768

    /** logTail cap (last lines kept) on the single truncated retry after a 413. */
    internal const val TRUNCATED_LOG_TAIL_MAX_LINES: Int = 50

    /** Breadcrumb lines appended to `detail` (crash-report port P-04, spec §3: last 20). */
    internal const val DETAIL_BREADCRUMB_MAX_LINES: Int = 20

    /**
     * POSTs one queued [report] to [endpoint] with
     * `Authorization: Bearer <appKey>`. A 413 truncates `detail` /
     * `logTail` and retries once; a second 413 drops the report
     * ([SendResult.DropTooLarge]). A blank [appKey] or [endpoint]
     * sends nothing and keeps the report queued.
     */
    fun send(
        report: BugReport,
        appKey: String,
        endpoint: String = DEFAULT_ENDPOINT,
        connectionFactory: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    ): SendResult {
        if (appKey.isBlank() || endpoint.isBlank()) return SendResult.KeepQueued
        return try {
            when (val code = post(report, appKey, endpoint, connectionFactory, truncated = false)) {
                in HttpURLConnection.HTTP_OK..299 -> SendResult.Sent
                HttpURLConnection.HTTP_ENTITY_TOO_LARGE ->
                    when (post(report, appKey, endpoint, connectionFactory, truncated = true)) {
                        in HttpURLConnection.HTTP_OK..299 -> SendResult.Sent
                        HttpURLConnection.HTTP_ENTITY_TOO_LARGE -> SendResult.DropTooLarge
                        else -> SendResult.KeepQueued
                    }
                HTTP_UNPROCESSABLE_ENTITY -> SendResult.KeepQueuedRejected
                else -> SendResult.KeepQueued
            }
        } catch (_: Exception) {
            SendResult.KeepQueued
        }
    }

    /**
     * One POST of [report]'s wire JSON; returns the response code.
     * The body is the §3 wire shape ([toWireJson]); the truncated
     * retry sends the smaller shape instead of the same bytes.
     */
    private fun post(
        report: BugReport,
        appKey: String,
        endpoint: String,
        connectionFactory: (URL) -> HttpURLConnection,
        truncated: Boolean,
    ): Int {
        val body = toWireJson(report, truncated).toByteArray(Charsets.UTF_8)
        val connection = connectionFactory(URL(endpoint))
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $appKey")
            connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            consumeResponse(connection, code)
            return code
        } finally {
            connection.disconnect()
        }
    }

    /** Drains the response body (best-effort; the result is already decided). */
    private fun consumeResponse(
        connection: HttpURLConnection,
        responseCode: Int,
    ) {
        try {
            val stream =
                if (responseCode in HttpURLConnection.HTTP_OK..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }
            stream?.close()
        } catch (_: Exception) {
            // Best-effort only; a failed drain never fails the send.
        }
    }

    /**
     * The §3 wire shape for [report]: TeleFlip's queue shape mapped
     * onto schema v1 — `platform` is the constant `"android"`,
     * `title` is `"<KIND> in <component>"`, `detail` is the message
     * plus the stack trace, `occurrenceCount` is the queue-dedup
     * count (crash-report port §9 item 4: a repeat crash arrives
     * as one report whose count says how many times it fired),
     * and `context` carries `app: "TeleFlip"` plus the device/app
     * diagnostics. The queue file keeps TeleFlip's own shape (no
     * migration of queued reports); the mapping happens here, at
     * send time. Hand-rolled JSON on purpose: `org.json` throws
     * in plain JUnit (same reason as [BugReportJson]).
     */
    internal fun toWireJson(
        report: BugReport,
        truncated: Boolean = false,
    ): String {
        val detail = detailOf(report)
        val shownDetail = if (truncated) truncateDetail(detail) else detail
        val shownLogTail =
            if (truncated) report.logTail.takeLast(TRUNCATED_LOG_TAIL_MAX_LINES) else report.logTail
        val out = StringBuilder()
        out.append("{")
        fieldRaw(out, "schema", BugReport.SCHEMA_VERSION.toString(), first = true)
        field(out, "id", report.id)
        fieldRaw(out, "epochMs", report.epochMs.toString())
        field(out, "platform", "android")
        field(out, "appVersion", report.appVersion)
        field(out, "kind", report.kind.name)
        fieldRaw(out, "occurrenceCount", report.occurrenceCount.toString())
        field(out, "title", "${report.kind.name} in ${report.component}")
        field(out, "detail", shownDetail)
        out.append(",\"logTail\":[")
        shownLogTail.forEachIndexed { index, line ->
            if (index > 0) out.append(",")
            out.append(BugReportJson.escape(line))
        }
        out.append("]")
        out.append(",\"context\":{")
        field(out, "app", "TeleFlip", first = true)
        field(out, "deviceModel", report.deviceModel)
        fieldRaw(out, "deviceApi", report.deviceApi.toString())
        fieldRaw(out, "appVersionCode", report.appVersionCode.toString())
        out.append("}")
        out.append("}")
        return out.toString()
    }

    /**
     * `message` plus the stack trace, when present — the wire
     * `detail`. Crash reports carry a trailing `Breadcrumbs:`
     * section with the last 20 trail lines (crash-report port
     * P-04, spec §3); a report with no breadcrumbs sends the
     * plain message + trace, so the pre-port shape is unchanged.
     */
    private fun detailOf(report: BugReport): String {
        val base = report.message + (report.stackTrace?.let { "\n$it" } ?: "")
        val crumbs = report.breadcrumbs.takeLast(DETAIL_BREADCRUMB_MAX_LINES)
        return if (crumbs.isEmpty()) {
            base
        } else {
            base + "\nBreadcrumbs:\n" + crumbs.joinToString("\n")
        }
    }

    /** Caps [detail] for the truncated retry, marked so the reader knows it was cut. */
    private fun truncateDetail(detail: String): String =
        if (detail.length <= TRUNCATED_DETAIL_MAX_CHARS) {
            detail
        } else {
            detail.take(TRUNCATED_DETAIL_MAX_CHARS) + "\n[truncated for retry]"
        }

    /** Appends a raw (already JSON-valid, e.g. numeric) field. */
    private fun fieldRaw(
        out: StringBuilder,
        name: String,
        value: String,
        first: Boolean = false,
    ) {
        if (!first) out.append(",")
        out.append("\"").append(name).append("\":")
        out.append(value)
    }

    /** Appends a string field, JSON-escaped. */
    private fun field(
        out: StringBuilder,
        name: String,
        value: String,
        first: Boolean = false,
    ) {
        fieldRaw(out, name, BugReportJson.escape(value), first = first)
    }
}
