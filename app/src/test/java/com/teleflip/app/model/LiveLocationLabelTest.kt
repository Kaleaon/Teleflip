package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveLocationLabelTest {
    @Test
    fun staticPinKeepsExistingForm() {
        assertEquals(
            "📍 [Location: 40.6936, -89.5890]",
            LiveLocationLabel.format(40.6936, -89.5890, livePeriodSeconds = 0, liveExpiresInSeconds = 0),
        )
    }

    @Test
    fun liveShareShowsTimeLeft() {
        assertEquals(
            "📍 [Live location: 40.6936, -89.5890 • 12m left]",
            LiveLocationLabel.format(40.6936, -89.5890, livePeriodSeconds = 3600, liveExpiresInSeconds = 754),
        )
    }

    @Test
    fun endedShareSaysSo() {
        assertEquals(
            "📍 [Live location ended: 40.6936, -89.5890]",
            LiveLocationLabel.format(40.6936, -89.5890, livePeriodSeconds = 3600, liveExpiresInSeconds = 0),
        )
    }

    @Test
    fun knownAccuracyIsShownAndUnknownIsNot() {
        assertEquals(
            "📍 [Location: 40.6936, -89.5890 • ±12 m]",
            LiveLocationLabel.format(
                40.6936,
                -89.5890,
                livePeriodSeconds = 0,
                liveExpiresInSeconds = 0,
                accuracyMeters = 12.4,
            ),
        )
        assertEquals(
            "📍 [Location: 40.6936, -89.5890]",
            LiveLocationLabel.format(
                40.6936,
                -89.5890,
                livePeriodSeconds = 0,
                liveExpiresInSeconds = 0,
                accuracyMeters = 0.0,
            ),
        )
    }

    @Test
    fun knownHeadingIsShownAndUnknownIsNot() {
        assertEquals(
            "📍 [Live location: 40.6936, -89.5890 • heading NE (45°) • 12m left]",
            LiveLocationLabel.format(
                40.6936,
                -89.5890,
                livePeriodSeconds = 3600,
                liveExpiresInSeconds = 754,
                headingDegrees = 45,
            ),
        )
        assertEquals(
            "📍 [Live location ended: 40.6936, -89.5890 • heading N (360°)]",
            LiveLocationLabel.format(
                40.6936,
                -89.5890,
                livePeriodSeconds = 3600,
                liveExpiresInSeconds = 0,
                headingDegrees = 360,
            ),
        )
        assertEquals(
            "📍 [Live location: 40.6936, -89.5890 • 12m left]",
            LiveLocationLabel.format(
                40.6936,
                -89.5890,
                livePeriodSeconds = 3600,
                liveExpiresInSeconds = 754,
                headingDegrees = 0,
            ),
        )
        assertEquals(
            "📍 [Location: 40.6936, -89.5890]",
            LiveLocationLabel.format(
                40.6936,
                -89.5890,
                livePeriodSeconds = 0,
                liveExpiresInSeconds = 0,
                headingDegrees = 45,
            ),
        )
    }

    @Test
    fun proximityAlertIsShownOnlyWhileLive() {
        assertEquals(
            "📍 [Live location: 40.6936, -89.5890 • proximity alert within 500 m • 12m left]",
            LiveLocationLabel.format(
                40.6936,
                -89.5890,
                livePeriodSeconds = 3600,
                liveExpiresInSeconds = 754,
                proximityRadiusMeters = 500,
            ),
        )
        assertEquals(
            "📍 [Live location ended: 40.6936, -89.5890]",
            LiveLocationLabel.format(
                40.6936,
                -89.5890,
                livePeriodSeconds = 3600,
                liveExpiresInSeconds = 0,
                proximityRadiusMeters = 500,
            ),
        )
        assertEquals(
            "📍 [Live location: 40.6936, -89.5890 • 12m left]",
            LiveLocationLabel.format(
                40.6936,
                -89.5890,
                livePeriodSeconds = 3600,
                liveExpiresInSeconds = 754,
                proximityRadiusMeters = 0,
            ),
        )
        assertEquals(
            "📍 [Location: 40.6936, -89.5890]",
            LiveLocationLabel.format(
                40.6936,
                -89.5890,
                livePeriodSeconds = 0,
                liveExpiresInSeconds = 0,
                proximityRadiusMeters = 500,
            ),
        )
    }

    @Test
    fun remainingFormatsCompactly() {
        assertEquals("45s", LiveLocationLabel.remaining(45))
        assertEquals("1m", LiveLocationLabel.remaining(60))
        assertEquals("59m", LiveLocationLabel.remaining(3599))
        assertEquals("1h", LiveLocationLabel.remaining(3600))
        assertEquals("1h 5m", LiveLocationLabel.remaining(3900))
        assertEquals("8h", LiveLocationLabel.remaining(28800))
    }
}
