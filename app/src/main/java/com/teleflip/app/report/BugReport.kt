// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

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
 * `bug_reports_queue.jsonl` file. Reports stay on-device only —
 * no network transport sends them anywhere (the planned Vercel
 * ingest endpoint was removed entirely by Joe's order, Dec 4,
 * 2026); the only way out is the user's mail composer via
 * [BugReportEmail], which auto-fills To / Subject / Body from a
 * queued report. Hand-rolled JSON on
 * purpose: `org.json` lives in `android.jar`, whose methods throw in
 * plain-JUnit tests (same reason as `McpJsonRpc`).
 */
enum class ReportKind {
    CRASH,
    ERROR,
}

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
) {
    companion object {
        /** Schema version carried in every serialized report. */
        const val SCHEMA_VERSION: Int = 1

        /**
         * Builds a report with a fresh id and the current time.
         * Prefer the primary constructor in tests so ids and times
         * are deterministic.
         */
        fun create(
            kind: ReportKind,
            component: String,
            message: String,
            stackTrace: String?,
            logTail: List<String>,
            appVersion: String,
            appVersionCode: Int,
            deviceModel: String,
            deviceApi: Int,
        ): BugReport =
            BugReport(
                id = UUID.randomUUID().toString(),
                epochMs = System.currentTimeMillis(),
                kind = kind,
                component = component,
                message = message,
                stackTrace = stackTrace,
                logTail = logTail,
                appVersion = appVersion,
                appVersionCode = appVersionCode,
                deviceModel = deviceModel,
                deviceApi = deviceApi,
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
        out.append("}")
        return out.toString()
    }

    fun decode(line: String): BugReport? {
        return try {
            val parsed = JsonReader(line).readObject() ?: return null
            val schema = parsed["schema"] as? Long ?: return null
            if (schema != BugReport.SCHEMA_VERSION.toLong()) return null
            val id = parsed["id"] as? String ?: return null
            val epochMs = parsed["epochMs"] as? Long ?: return null
            val kindName = parsed["kind"] as? String ?: return null
            val kind =
                try {
                    ReportKind.valueOf(kindName)
                } catch (_: IllegalArgumentException) {
                    return null
                }
            val component = parsed["component"] as? String ?: return null
            val message = parsed["message"] as? String ?: return null
            val stackTrace = parsed["stackTrace"] as? String

            @Suppress("UNCHECKED_CAST")
            val logTail = parsed["logTail"] as? List<String> ?: return null
            val appVersion = parsed["appVersion"] as? String ?: return null
            val appVersionCode = parsed["appVersionCode"] as? Long ?: return null
            val deviceModel = parsed["deviceModel"] as? String ?: return null
            val deviceApi = parsed["deviceApi"] as? Long ?: return null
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
            )
        } catch (_: Exception) {
            null
        }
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
                        out.append(String.format("\\u%04x", ch.code))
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
                        if (pos >= text.length) return null
                        when (val esc = text[pos++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (pos + 4 > text.length) return null
                                val hex = text.substring(pos, pos + 4)
                                val code = hex.toIntOrNull(16) ?: return null
                                out.append(code.toChar())
                                pos += 4
                            }
                            else -> return null
                        }
                    }
                    else -> out.append(ch)
                }
            }
            return null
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
