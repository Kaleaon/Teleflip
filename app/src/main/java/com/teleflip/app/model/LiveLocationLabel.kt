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
    ): String {
        val coords = String.format(Locale.US, "%.4f, %.4f", latitude, longitude)
        val accuracy =
            LocationAccuracyLabel.suffix(accuracyMeters)?.let { " • $it" }.orEmpty()
        return when {
            livePeriodSeconds <= 0 -> "📍 [Location: $coords$accuracy]"
            liveExpiresInSeconds > 0 ->
                "📍 [Live location: $coords$accuracy • ${remaining(liveExpiresInSeconds)} left]"
            else -> "📍 [Live location ended: $coords$accuracy]"
        }
    }

    /** Compact remaining-time text: 45s, 12m, 1h 5m, 8h. */
    fun remaining(seconds: Int): String =
        when {
            seconds < 60 -> "${seconds}s"
            seconds < 3600 -> "${seconds / 60}m"
            seconds % 3600 == 0 -> "${seconds / 3600}h"
            else -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
        }
}
