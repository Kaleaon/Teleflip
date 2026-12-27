package com.teleflip.app.model

import com.teleflip.app.R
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
    ): UiText? {
        val name = flatten(importedSenderName)
        return when {
            name != null -> UiText.resource(R.string.label_imported_message_imported_from, name)
            importedDateSeconds > 0 -> UiText.resource(R.string.label_imported_message_imported)
            else -> null
        }
    }

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(
        importedSenderName: String,
        importedDateSeconds: Int,
    ): UiText? {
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
                UiText.resource(R.string.label_imported_message_imported_message_from_originally_sen, name, date)
            name != null -> UiText.resource(R.string.label_imported_message_imported_message_from, name)
            date != null ->
                UiText.resource(R.string.label_imported_message_imported_message_originally_sent, date)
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
