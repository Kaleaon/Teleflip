// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import java.security.MessageDigest

/**
 * Crash fingerprint (crash-report port P-03, spec §5.5): a stable
 * short hash of a crash's identity, so the queue can dedup repeats
 * (spec step 3) instead of filling with identical reports.
 * Linkpoint's `BugReportSanitizer.fingerprint` shape, with
 * TeleFlip's [ReportKind] in place of Linkpoint's severity: the
 * seed is `kind|exceptionClass-or-title|top-5 "at " frames-or-title`,
 * SHA-256, first 12 bytes as 24 hex chars. The message text is
 * deliberately NOT in the seed — the same crash site throwing a
 * different message is the same crash. Pure JVM, no Android
 * classes, so the off-Gradle pure suite covers it.
 */
object CrashFingerprint {
    /** Hex chars of a fingerprint (12 bytes). */
    const val LENGTH: Int = 24

    /**
     * Fingerprint for a report: [kind] + [component] (via the
     * `"<KIND> in <component>"` title) + [stackTrace]. A missing
     * or frameless stack trace falls back to the title for both
     * seed segments, so a message-only report still fingerprints
     * stably.
     */
    fun compute(
        kind: ReportKind,
        component: String,
        stackTrace: String?,
    ): String {
        val title = "${kind.name} in $component"
        val exceptionClass = exceptionClassOf(stackTrace) ?: title
        val frames = topFramesOf(stackTrace) ?: title
        val seed = "$kind|$exceptionClass|$frames"
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { byte -> byte.toHexPair() }
    }

    /** First line's class name (`"java.lang.X"`), or null when there is no usable first line. */
    private fun exceptionClassOf(stackTrace: String?): String? {
        val firstLine = stackTrace?.lineSequence()?.firstOrNull { it.isNotBlank() } ?: return null
        return firstLine.substringBefore(':').trim().ifEmpty { null }
    }

    /** First five `"at "` frames, joined, or null when the trace has none. */
    private fun topFramesOf(stackTrace: String?): String? {
        val frames =
            stackTrace
                ?.lineSequence()
                ?.map { it.trim() }
                ?.filter { it.startsWith("at ") }
                ?.take(5)
                ?.toList()
                .orEmpty()
        return frames.ifEmpty { null }?.joinToString("|")
    }

    /** Two lowercase hex chars for one byte, without `String.format` (locale-free). */
    private fun Byte.toHexPair(): String {
        val value = toInt() and 0xFF
        return "${HEX_DIGITS[value ushr 4]}${HEX_DIGITS[value and 0x0F]}"
    }

    private const val HEX_DIGITS: String = "0123456789abcdef"
}
