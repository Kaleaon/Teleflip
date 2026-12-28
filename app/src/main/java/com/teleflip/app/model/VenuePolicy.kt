package com.teleflip.app.model

import java.util.Locale

/**
 * Telegram venues (parity queue C9): a named place — title plus
 * address — pinned at a location. Sending is `InputMessageVenue`
 * with a hand-entered [title]/[address] at the phone's current
 * position; provider/id/type stay empty because TeleFlip has no
 * places database to look a venue up in. Received venues render
 * through [label] so the name is never hidden behind a bare pin.
 */
object VenuePolicy {
    const val MAX_TITLE_LENGTH = 128
    const val MAX_ADDRESS_LENGTH = 256
    const val MAX_TYPE_LENGTH = 64

    fun cleanTitle(raw: String): String = raw.trim().take(MAX_TITLE_LENGTH)

    fun cleanAddress(raw: String): String = raw.trim().take(MAX_ADDRESS_LENGTH)

    /** Provider category, single-line; blank stays blank. */
    fun cleanType(raw: String): String = raw.replace(Regex("\\s+"), " ").trim().take(MAX_TYPE_LENGTH)

    /**
     * Why this venue cannot be sent yet, or null when it can. A
     * venue needs a name and a real position; the address is
     * optional (a named pin is still a venue).
     */
    fun sendError(
        title: String,
        latitude: Double,
        longitude: Double,
    ): String? =
        when {
            cleanTitle(title).isEmpty() -> "Give the place a name first"
            latitude !in -90.0..90.0 || longitude !in -180.0..180.0 ->
                "That position is not on the map"
            latitude == 0.0 && longitude == 0.0 ->
                "No GPS position yet — try again in a moment"
            else -> null
        }

    /**
     * Message text for a venue, e.g.
     * "📍 Joe's Diner (restaurant)\n12 Main St". The provider
     * category rides in parentheses after the name (or the
     * address / placeholder when there is no name) so a
     * received venue says what kind of place it is; blank
     * type changes nothing.
     */
    fun label(
        title: String,
        address: String,
        type: String = "",
    ): String {
        val name = cleanTitle(title)
        val where = cleanAddress(address)
        val kind = cleanType(type)
        val suffix = if (kind.isEmpty()) "" else " ($kind)"
        return when {
            name.isEmpty() && where.isEmpty() -> "📍 [Venue]$suffix"
            name.isEmpty() -> "📍 $where$suffix"
            where.isEmpty() -> "📍 $name$suffix"
            else -> "📍 $name$suffix\n$where"
        }
    }

    /** Message-row label: the venue label plus its coordinates. */
    fun rowLabel(
        title: String,
        address: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Double = 0.0,
        type: String = "",
    ): UiText {
        val coords = String.format(Locale.US, "%.4f, %.4f", latitude, longitude)
        val base = UiText.of("${label(title, address, type)}\n$coords")
        val accuracy = LocationAccuracyLabel.suffix(accuracyMeters)
        return if (accuracy == null) {
            base
        } else {
            UiText.joined(listOf(base, accuracy), UiText.of(" • "))
        }
    }
}
