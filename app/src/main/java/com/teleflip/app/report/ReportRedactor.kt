// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

/**
 * Redacts credentials and personal identifiers from bug-report text
 * (queue item 6 automatic bug reporting; bug-reporting spec
 * `ReportRedactor`).
 *
 * SEC-01/SEC-02 removed the two call sites that logged login input
 * and phone numbers verbatim, but any future `reportError` /
 * `reportInfo` call — or a stack trace carrying a value — could still
 * put a secret into `teleflip_reports.log` (the on-device queue) and
 * logcat. This is the systematic guard: [AdbReporter] runs every
 * queued line and every stack trace through [redact] before it is
 * written anywhere, so a report can never carry a credential, a
 * session key, or a phone number, whatever the caller passed.
 *
 * What is stripped (key names are kept, values become `***`, so the
 * log stays debuggable — `api_hash=***` says which field leaked):
 * - assignments to sensitive keys: `api_id`, `api_hash`, `api_key`,
 *   `password` / `passwd`, `passcode`, `pin`, `token` (any `*_token`,
 *   e.g. `csrf_token`), `secret`, `auth_token` / `access_token`,
 *   `session_id` / `secure_session_id`, `sms_code` /
 *   `verification_code` / `auth_code`, `otp`, `phone` /
 *   `phone_number` — in `key=value`, `key: value`, JSON
 *   `"key": "value"` and quoted-value forms (`api_key "..."`).
 * - `Authorization:` headers (the whole value, including a
 *   `Bearer <token>`), and bare `Bearer <token>` occurrences.
 * - E.164 phone numbers (`+` followed by 7–15 digits).
 * - Proxy endpoints in the failover log phrasing (`Proxy benchmark:
 *   host:port`, `Selected best proxy: host:port`) — a user's private
 *   MTProto/SOCKS5 host is config worth keeping out of reports even
 *   though the call sites no longer log it (SEC-01/02 residual).
 *
 * What is deliberately NOT stripped: bare numbers (chat/message ids,
 * timestamps, versions), bare hex strings (commit shas in a stack
 * trace are harmless and useful), and ordinary words — a key only
 * counts when it appears as a whole token (`shipping: fast` is not
 * a `pin` leak).
 *
 * Pure JVM (no Android classes) so it is covered by the off-Gradle
 * pure suite. Never throws: on any unexpected failure the input is
 * returned unchanged so logging itself keeps working.
 */
object ReportRedactor {
    /** Replacement for a redacted value. */
    const val REDACTED = "***"

    /** Keys whose value is always a secret, matched exactly (after normalising `-`/`_`). */
    private val SENSITIVE_KEYS =
        setOf(
            "password",
            "passwd",
            "passcode",
            "pin",
            "token",
            "secret",
            "otp",
            "2fa",
            "phone",
        )

    /** Key suffixes whose value is always a secret (after joining `-`/`_` segments). */
    private val SENSITIVE_SUFFIXES =
        listOf(
            "apiid",
            "apihash",
            "apikey",
            "authtoken",
            "accesstoken",
            "sessionid",
            "securesessionid",
            "smscode",
            "verificationcode",
            "authcode",
            "2facode",
            "recoverycode",
            "phonenumber",
        )

    /**
     * `key [: =] value` candidates: a whole key token, an optional
     * closing quote (JSON `"key": "value"`), a separator, and a quoted
     * or bare value. The lambda decides sensitivity, so a
     * non-sensitive key (username, chat_id, version) passes through
     * byte-identical. The key is length-bounded: unbounded, a long
     * unbroken token (base64 blob, hash, URL) with no separator
     * makes the engine backtrack one character at a time from
     * every start position — quadratic, minutes on a 40k token
     * (found Dec 12, 2026 by a queue byte-cap test hanging the
     * pure suite). No real key exceeds the bound, and a longer
     * token still matches from its last 128 characters, so a
     * sensitive suffix is still caught.
     */
    private val KEY_VALUE_REGEX =
        Regex("""([A-Za-z_][A-Za-z0-9_-]{0,127})(['"]?)(\s*[:=]\s*)("[^"\n]*"|'[^'\n]*'|[^\s,;\n]+)""")

    /**
     * Space-separated quoted value (`api_key "..."` — the form the
     * Linkpoint redactor missed first). Bare values after a space are
     * NOT matched: `token expired` is prose, not an assignment.
     * Same group layout as [KEY_VALUE_REGEX] (key, quote, separator,
     * value) so one replacement function serves both.
     */
    private val KEY_QUOTED_REGEX =
        Regex("""([A-Za-z_][A-Za-z0-9_-]{0,127})(['"]?)(\s+)("[^"\n]*"|'[^'\n]*')""")

    /** `Authorization: <anything to end of line / comma / semicolon>`. */
    private val AUTHORIZATION_REGEX = Regex("""(?i)(authorization\s*:\s*)[^\n,;]+""")

    /** Bare `Bearer <token>`. */
    private val BEARER_REGEX = Regex("""(?i)(\bbearer\s+)[^\s,;]+""")

    /** E.164 phone number: `+` followed by 7–15 digits. */
    private val PHONE_REGEX = Regex("""\+\d{7,15}""")

    /**
     * Proxy endpoint after the failover log labels: `host:port` where
     * host is a hostname or IPv4 literal. Anchored to the label so
     * ordinary `word:1234` text (times, ratios) passes through.
     */
    private val PROXY_ENDPOINT_REGEX =
        Regex("""(?i)((?:proxy benchmark|selected best proxy):\s*)[A-Za-z0-9._-]+:\d{1,5}""")

    /**
     * True when [key] names a secret: any `-`/`_` segment is a
     * sensitive key (`csrf_token`, `phone_number`), or the joined
     * key ends with a sensitive suffix (`apiId`, `api_hash`,
     * `secure_session_id`). Whole-segment matching is what keeps
     * `shipping` (no `pin` segment) and `mapping` out.
     */
    private fun isSensitiveKey(key: String): Boolean {
        val segments = key.lowercase().split('-', '_').filter { it.isNotEmpty() }
        if (segments.any { it in SENSITIVE_KEYS }) {
            return true
        }
        val joined = segments.joinToString("")
        return SENSITIVE_SUFFIXES.any { joined.endsWith(it) }
    }

    private fun quoteAwareReplacement(match: MatchResult): String {
        val key = match.groupValues[1]
        if (!isSensitiveKey(key)) {
            return match.value
        }
        val value = match.groupValues[4]
        val replacement =
            when {
                value.startsWith("\"") -> "\"$REDACTED\""
                value.startsWith("'") -> "'$REDACTED'"
                else -> REDACTED
            }
        return key + match.groupValues[2] + match.groupValues[3] + replacement
    }

    /** Returns [text] with every credential / phone number replaced by `***`. Never throws. */
    fun redact(text: String): String =
        try {
            var out = KEY_VALUE_REGEX.replace(text, ::quoteAwareReplacement)
            out = KEY_QUOTED_REGEX.replace(out, ::quoteAwareReplacement)
            out = AUTHORIZATION_REGEX.replace(out) { match -> match.groupValues[1] + REDACTED }
            out = BEARER_REGEX.replace(out) { match -> match.groupValues[1] + REDACTED }
            out = PHONE_REGEX.replace(out, "+$REDACTED")
            out = PROXY_ENDPOINT_REGEX.replace(out) { match -> match.groupValues[1] + REDACTED }
            out
        } catch (_: Exception) {
            text
        } catch (_: OutOfMemoryError) {
            // Never hand back the unredacted text on OOM: the
            // caller queues what redact returns.
            REDACTED
        }
}
