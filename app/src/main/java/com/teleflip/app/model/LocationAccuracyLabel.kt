package com.teleflip.app.model

import com.teleflip.app.R
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Pin precision suffix (slice 583): TDLib's
 * `Location.horizontalAccuracy` is the radius in meters the real
 * position is expected to fall within; 0 means unknown. TeleFlip
 * used to drop it, so a vague cell-tower pin read exactly like a
 * precise GPS fix. Unknown, non-positive, or non-finite values
 * produce no suffix at all — precision is never invented.
 * Display only; never fetched, opened, or marked read.
 */
object LocationAccuracyLabel {
    fun suffix(accuracyMeters: Double): UiText? =
        when {
            !accuracyMeters.isFinite() || accuracyMeters <= 0.0 -> null
            accuracyMeters < 1000.0 -> UiText.resource(R.string.label_location_accuracy_m, accuracyMeters.roundToLong())
            else -> UiText.resource(R.string.label_location_accuracy_km, String.format(Locale.US, "%.1f", accuracyMeters / 1000.0))
        }
}
