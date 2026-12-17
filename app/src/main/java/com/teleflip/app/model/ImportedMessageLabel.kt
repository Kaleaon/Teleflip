package com.teleflip.app.model

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * Display label for an imported message's origin. TDLib
 * carries it in `Message.importInfo` (the original sender
 * name and original send date for history imported from
 * another app); it was dropped everywhere, so imported
 * history looked like ordinary messages from the importer.
 * No import info renders nothing. Display only.
 */
object ImportedMessageLabel {
    /**
     * Meta-line suffix appended after the time, e.g.
     * " · imported from Alice" — or null when the message
     * was not imported.
     */
    fun metaSuffix(
        importedSenderName: String,
        importedDateSeconds: Int,
    ): String? {
        val name = flatten(importedSenderName)
        return when {
            name != null -> " · imported from $name"
            importedDateSeconds > 0 -> " · imported"
            else -> null
        }
    }

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(
        importedSenderName: String,
        importedDateSeconds: Int,
    ): String? {
        val name = flatten(importedSenderName)
        val date =
            if (importedDateSeconds > 0) {
                DATE_FORMAT.format(
                    Instant.ofEpochSecond(importedDateSeconds.toLong()),
                )
            } else {
                null
            }
        return when {
            name != null && date != null ->
                "imported message from $name, originally sent $date"
            name != null -> "imported message from $name"
            date != null ->
                "imported message, originally sent $date"
            else -> null
        }
    }

    private fun flatten(text: String): String? {
        val flat = text.replace(Regex("\\s+"), " ").trim()
        if (flat.isEmpty()) return null
        return if (flat.length > MAX_NAME_LENGTH) {
            flat.take(MAX_NAME_LENGTH).trimEnd() + "…"
        } else {
            flat
        }
    }

    private const val MAX_NAME_LENGTH = 40

    private val DATE_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ISO_LOCAL_DATE.withZone(ZoneOffset.UTC)
}
