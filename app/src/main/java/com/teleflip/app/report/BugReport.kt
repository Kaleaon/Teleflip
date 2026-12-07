// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import java.util.Locale
import java.util.UUID

/**
 * Structured bug report, schema v1 (queue item 6: automatic bug
 * reporting).
 *
 * A report is a single crash or error the app captured, plus the
 * context needed to diagnose it — and nothing that identifies Joe or
 * his account. By construction a report NEVER carries chat/message
 * content, a phone number, a login code, an API credential, or a
 * session key: [ReportRedactor] is applied to every text field when
 * the report is enqueued ([ReportQueue.enqueue]), and the fields
 * below hold no such values in the first place.
 *
 * Serialized as one JSON object per line ([BugReportJson]) so the
 * on-device queue ([ReportQueue]) is a plain append-only
 * `bug_reports_queue.jsonl` file. Queued reports flush
 * automatically to the bug-report endpoint ([ReportHttpSender]) —
 * at launch, right after capture, and when connectivity returns —
 * and the mail composer via [BugReportEmail] is the manual fallback
 * only, auto-filling To / Subject / Body from a queued report.
 * (The planned Vercel ingest endpoint was removed entirely by
 * Joe's order, Dec 4, 2026; the endpoint here is the hands-off
 * Cloudflare Worker, never Vercel.) Hand-rolled JSON on
 * purpose: `org.json` lives in `android.jar`, whose methods throw in
 * plain-JUnit tests (same reason as `McpJsonRpc`).
 */
enum class ReportKind {
    CRASH,
    ERROR,
}

/**
 * The fields [BugReport.create] needs, grouped so the factory stays
 * under the LongParameterList threshold (detekt T3 #12). A data
 * class, so its own 10-field constructor is not flagged either
 * (detekt ignores data-class constructors here).
 */
data class BugReportDetails(
    val kind: ReportKind,
    val component: String,
    val message: String,
    val stackTrace: String?,
    val logTail: List<String>,
    val appVersion: String,
    val appVersionCode: Int,
    val deviceModel: String,
    val deviceApi: Int,
    /** Breadcrumbs recorded up to the capture (crash-report port P-04, spec §5.3). */
    val breadcrumbs: List<String> = emptyList(),
)

data class BugReport(
    val id: String,
    val epochMs: Long,
    val kind: ReportKind,
    val component: String,
    val message: String,
    val stackTrace: String?,
    val logTail: List<String>,
    val appVersion: String,
    val appVersionCode: Int,
    val deviceModel: String,
    val deviceApi: Int,
    /**
     * Crash fingerprint (crash-report port P-03, spec §5.5): a
     * stable short hash of the crash's identity, computed in
     * [create]; the queue dedups on it (spec step 3). Empty on
     * reports decoded from queue lines written before the port.
     */
    val fingerprint: String = "",
    /**
     * Times this crash identity was seen (crash-report port P-03,
     * spec §5.5). Starts at 1; the queue bumps it on a repeat
     * (spec step 3) instead of appending a duplicate line.
     */
    val occurrenceCount: Int = 1,
    /**
     * Breadcrumb trail recorded up to the capture (crash-report
     * port P-04, spec §5.3): at most 60 entries, each already
     * sanitized and capped at 240 chars at record time.
     */
    val breadcrumbs: List<String> = emptyList(),
) {
    companion object {
        /** Schema version carried in every serialized report. */
        const val SCHEMA_VERSION: Int = 1

        /**
         * Builds a report with a fresh id and the current time.
         * Prefer the primary constructor in tests so ids and times
         * are deterministic.
         */
        fun create(details: BugReportDetails): BugReport =
            BugReport(
                id = UUID.randomUUID().toString(),
                epochMs = System.currentTimeMillis(),
                kind = details.kind,
                component = details.component,
                message = details.message,
                stackTrace = details.stackTrace,
                logTail = details.logTail,
                appVersion = details.appVersion,
                appVersionCode = details.appVersionCode,
                deviceModel = details.deviceModel,
                deviceApi = details.deviceApi,
                fingerprint = CrashFingerprint.compute(details.kind, details.component, details.stackTrace),
                occurrenceCount = 1,
                breadcrumbs = details.breadcrumbs,
            )
    }
}

/**
 * Minimal JSON encode/decode for [BugReport] — exactly this shape,
 * nothing general. [decode] returns null for any line that is not a
 * well-formed schema-v1 report, so a corrupt queue line is skipped,
 * never fatal.
 */
object BugReportJson {
    fun encode(report: BugReport): String {
        val out = StringBuilder()
        out.append("{")
        fieldRaw(out, "schema", BugReport.SCHEMA_VERSION.toString(), first = true)
        field(out, "id", report.id)
        fieldRaw(out, "epochMs", report.epochMs.toString())
        field(out, "kind", report.kind.name)
        field(out, "component", report.component)
        field(out, "message", report.message)
        if (report.stackTrace != null) {
            field(out, "stackTrace", report.stackTrace)
        }
        out.append(",\"logTail\":[")
        report.logTail.forEachIndexed { index, line ->
            if (index > 0) out.append(",")
            out.append(escape(line))
        }
        out.append("]")
        field(out, "appVersion", report.appVersion)
        fieldRaw(out, "appVersionCode", report.appVersionCode.toString())
        field(out, "deviceModel", report.deviceModel)
        fieldRaw(out, "deviceApi", report.deviceApi.toString())
        field(out, "fingerprint", report.fingerprint)
        fieldRaw(out, "occurrenceCount", report.occurrenceCount.toString())
        out.append(",\"breadcrumbs\":[")
        report.breadcrumbs.forEachIndexed { index, line ->
            if (index > 0) out.append(",")
            out.append(escape(line))
        }
        out.append("]")
        out.append("}")
        return out.toString()
    }

    fun decode(line: String): BugReport? {
        return try {
            val parsed = JsonReader(line).readObject() ?: return null
            val schema = requiredLong(parsed, "schema")
            if (schema != BugReport.SCHEMA_VERSION.toLong()) return null
            val id = requiredString(parsed, "id")
            val epochMs = requiredLong(parsed, "epochMs")
            val kindName = requiredString(parsed, "kind")
            val kind = parseKind(kindName) ?: return null
            val component = requiredString(parsed, "component")
            val message = requiredString(parsed, "message")
            val stackTrace = parsed["stackTrace"] as? String

            @Suppress("UNCHECKED_CAST")
            val logTail = parsed["logTail"] as? List<String> ?: return null
            val appVersion = requiredString(parsed, "appVersion")
            val appVersionCode = requiredLong(parsed, "appVersionCode")
            val deviceModel = requiredString(parsed, "deviceModel")
            val deviceApi = requiredLong(parsed, "deviceApi")
            // Crash-report port (P-03/P-04): the new fields are
            // optional on decode, so queue lines written before
            // the port still read — a missing fingerprint is "",
            // a missing count is 1, missing breadcrumbs are empty.
            val fingerprint = parsed["fingerprint"] as? String ?: ""
            val occurrenceCount = (parsed["occurrenceCount"] as? Long)?.toInt() ?: 1

            @Suppress("UNCHECKED_CAST")
            val breadcrumbs = parsed["breadcrumbs"] as? List<String> ?: emptyList()
            BugReport(
                id = id,
                epochMs = epochMs,
                kind = kind,
                component = component,
                message = message,
                stackTrace = stackTrace,
                logTail = logTail,
                appVersion = appVersion,
                appVersionCode = appVersionCode.toInt(),
                deviceModel = deviceModel,
                deviceApi = deviceApi.toInt(),
                fingerprint = fingerprint,
                occurrenceCount = occurrenceCount,
                breadcrumbs = breadcrumbs,
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * A required string field. Throws when it is absent or the wrong
     * type; [decode]'s outer catch turns that into a null report,
     * exactly as the old `?: return null` guards did.
     */
    private fun requiredString(
        fields: Map<String, Any?>,
        key: String,
    ): String = requireNotNull(fields[key] as? String) { "missing field: $key" }

    /**
     * A required long field. Throws when it is absent or the wrong
     * type; see [requiredString].
     */
    private fun requiredLong(
        fields: Map<String, Any?>,
        key: String,
    ): Long = requireNotNull(fields[key] as? Long) { "missing field: $key" }

    /** A [ReportKind] by name, or null when the name is unknown. */
    private fun parseKind(name: String): ReportKind? =
        try {
            ReportKind.valueOf(name)
        } catch (_: IllegalArgumentException) {
            null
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
    ) {
        fieldRaw(out, name, escape(value), first = false)
    }

    /** JSON string literal for [value], quotes included. */
    internal fun escape(value: String): String {
        val out = StringBuilder(value.length + 2)
        out.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                '\b' -> out.append("\\b")
                '' -> out.append("\\f")
                else -> {
                    if (ch.code < 0x20) {
                        out.append(String.format(Locale.US, "\\u%04x", ch.code))
                    } else {
                        out.append(ch)
                    }
                }
            }
        }
        out.append('"')
        return out.toString()
    }

    /** Tiny reader for the flat objects [encode] produces. */
    private class JsonReader(
        private val text: String,
    ) {
        private var pos: Int = 0

        fun readObject(): Map<String, Any?>? {
            skipWs()
            if (!consume('{')) return null
            val map = linkedMapOf<String, Any?>()
            skipWs()
            if (consume('}')) return map
            while (true) {
                skipWs()
                val key = readString() ?: return null
                skipWs()
                if (!consume(':')) return null
                val value = readValue() ?: return null
                map[key] = value
                skipWs()
                if (consume('}')) return map
                if (!consume(',')) return null
            }
        }

        private fun readValue(): Any? {
            skipWs()
            if (pos >= text.length) return null
            return when (text[pos]) {
                '"' -> readString()
                '[' -> readStringArray()
                't' -> if (consumeLiteral("true")) true else null
                'f' -> if (consumeLiteral("false")) false else null
                'n' -> if (consumeLiteral("null")) null else null
                else -> readLong()
            }
        }

        private fun readStringArray(): List<String>? {
            if (!consume('[')) return null
            val list = mutableListOf<String>()
            skipWs()
            if (consume(']')) return list
            while (true) {
                skipWs()
                val item = readString() ?: return null
                list.add(item)
                skipWs()
                if (consume(']')) return list
                if (!consume(',')) return null
            }
        }

        private fun readString(): String? {
            if (!consume('"')) return null
            val out = StringBuilder()
            while (pos < text.length) {
                val ch = text[pos++]
                when (ch) {
                    '"' -> return out.toString()
                    '\\' -> {
                        val escaped = readEscape() ?: return null
                        out.append(escaped)
                    }
                    else -> out.append(ch)
                }
            }
            return null
        }

        /**
         * The character a `\` escape stands for, or null on a bad
         * escape. Consumes the escape letter (and the four hex
         * digits for `\uXXXX`).
         */
        private fun readEscape(): Char? {
            if (pos >= text.length) return null
            return when (val esc = text[pos++]) {
                '"' -> '"'
                '\\' -> '\\'
                '/' -> '/'
                'b' -> '\b'
                'f' -> ''
                'n' -> '\n'
                'r' -> '\r'
                't' -> '\t'
                'u' -> {
                    if (pos + 4 > text.length) return null
                    val hex = text.substring(pos, pos + 4)
                    val code = hex.toIntOrNull(16) ?: return null
                    pos += 4
                    code.toChar()
                }
                else -> null
            }
        }

        private fun readLong(): Long? {
            val start = pos
            if (pos < text.length && text[pos] == '-') pos++
            while (pos < text.length && text[pos].isDigit()) pos++
            if (pos == start) return null
            return text.substring(start, pos).toLongOrNull()
        }

        private fun consumeLiteral(literal: String): Boolean {
            if (!text.startsWith(literal, pos)) return false
            pos += literal.length
            return true
        }

        private fun skipWs() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }

        private fun consume(ch: Char): Boolean {
            if (pos < text.length && text[pos] == ch) {
                pos++
                return true
            }
            return false
        }
    }
}
