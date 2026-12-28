package com.teleflip.app.model

import com.teleflip.app.R
import java.util.Locale

object LiveLocationLabel {
    fun format(
        latitude: Double,
        longitude: Double,
        livePeriodSeconds: Int,
        liveExpiresInSeconds: Int,
        accuracyMeters: Double = 0.0,
        headingDegrees: Int = 0,
        proximityRadiusMeters: Int = 0,
    ): UiText {
        val coords = String.format(Locale.US, "%.4f, %.4f", latitude, longitude)
        val accuracy =
            LocationAccuracyLabel.suffix(accuracyMeters)
                ?.let { UiText.resource(R.string.label_live_location_bullet_suffix, it) }
                ?: UiText.of("")
        val heading = headingSuffix(headingDegrees)
        val proximity = proximitySuffix(proximityRadiusMeters)
        return when {
            livePeriodSeconds <= 0 ->
                UiText.resource(R.string.label_live_location_static, coords, accuracy)
            liveExpiresInSeconds > 0 ->
                UiText.resource(
                    R.string.label_live_location_active,
                    coords,
                    accuracy,
                    heading,
                    proximity,
                    remaining(liveExpiresInSeconds),
                )
            else ->
                UiText.resource(R.string.label_live_location_ended, coords, accuracy, heading)
        }
    }

    fun headingSuffix(headingDegrees: Int): UiText {
        if (headingDegrees <= 0) return UiText.of("")
        val normalized = headingDegrees % 360
        val point = COMPASS_POINTS[(normalized + 22) / 45 % COMPASS_POINTS.size]
        return UiText.resource(R.string.label_live_location_heading, point, headingDegrees)
    }

    fun proximitySuffix(proximityRadiusMeters: Int): UiText =
        if (proximityRadiusMeters > 0) {
            UiText.resource(R.string.label_live_location_proximity, proximityRadiusMeters)
        } else {
            UiText.of("")
        }

    private val COMPASS_POINTS = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    fun remaining(seconds: Int): UiText =
        when {
            seconds < 60 -> UiText.resource(R.string.label_live_location_rem_s, seconds)
            seconds < 3600 -> UiText.resource(R.string.label_live_location_rem_m, seconds / 60)
            seconds % 3600 == 0 -> UiText.resource(R.string.label_live_location_rem_h, seconds / 3600)
            else -> UiText.resource(R.string.label_live_location_rem_hm, seconds / 3600, (seconds % 3600) / 60)
        }
}
