package com.teleflip.app.model

import java.util.Locale

/**
 * Row label for static and live location messages (parity queue B3).
 * TDLib splits the two: MessageLocation is a fixed pin, while
 * MessageLiveLocation carries a LiveLocation (livePeriod = total
 * sharing window) plus expiresIn (seconds left, 0 once sharing has
 * ended). TeleFlip used to drop the live type entirely — it rendered
 * as a generic "[Message]" with no coordinates and no way to open it.
 *
 * The label keeps the existing static form byte-identical and adds
 * the live state in words a keypad user can act on: still sharing
 * (with time left) or ended (last known pin). Coordinates stay in
 * the label so the row is useful even without opening a maps app.
 */
object LiveLocationLabel {
    fun format(
        latitude: Double,
        longitude: Double,
        livePeriodSeconds: Int,
        liveExpiresInSeconds: Int,
        accuracyMeters: Double = 0.0,
        headingDegrees: Int = 0,
        proximityRadiusMeters: Int = 0,
    ): String {
        val coords = String.format(Locale.US, "%.4f, %.4f", latitude, longitude)
        val accuracy =
            LocationAccuracyLabel.suffix(accuracyMeters)?.let { " • $it" }.orEmpty()
        val heading = headingSuffix(headingDegrees)
        val proximity = proximitySuffix(proximityRadiusMeters)
        return when {
            livePeriodSeconds <= 0 -> "📍 [Location: $coords$accuracy]"
            liveExpiresInSeconds > 0 ->
                "📍 [Live location: $coords$accuracy$heading$proximity • ${remaining(liveExpiresInSeconds)} left]"
            else -> "📍 [Live location ended: $coords$accuracy$heading]"
        }
    }

    /**
     * Direction of travel (LiveLocation.heading, slice 589):
     * TDLib reports 1-360 degrees, 0 when unknown, so only a
     * positive heading is shown, as compass point plus degrees
     * a keypad user can read at a glance. Display only.
     */
    fun headingSuffix(headingDegrees: Int): String {
        if (headingDegrees <= 0) return ""
        val normalized = headingDegrees % 360
        val point = COMPASS_POINTS[(normalized + 22) / 45 % COMPASS_POINTS.size]
        return " • heading $point ($headingDegrees°)"
    }

    /**
     * Proximity alert (LiveLocation
     * .proximityAlertRadius, slice 590): a
     * positive radius means an alert fires when
     * another chat member comes within it, so
     * only a live share claims one — an ended
     * share or static pin never does, and 0
     * (no alert / legacy cache) stays silent.
     * Display only; nothing is fetched.
     */
    fun proximitySuffix(proximityRadiusMeters: Int): String = if (proximityRadiusMeters > 0) " • proximity alert within $proximityRadiusMeters m" else ""

    private val COMPASS_POINTS = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    /** Compact remaining-time text: 45s, 12m, 1h 5m, 8h. */
    fun remaining(seconds: Int): String =
        when {
            seconds < 60 -> "${seconds}s"
            seconds < 3600 -> "${seconds / 60}m"
            seconds % 3600 == 0 -> "${seconds / 3600}h"
            else -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
        }
}
