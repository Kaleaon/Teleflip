package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocationAccuracyLabelTest {
    @Test
    fun unknownAccuracyHasNoSuffix() {
        assertNull(LocationAccuracyLabel.suffix(0.0).resolveForTest())
        assertNull(LocationAccuracyLabel.suffix(-5.0).resolveForTest())
        assertNull(LocationAccuracyLabel.suffix(Double.NaN).resolveForTest())
        assertNull(LocationAccuracyLabel.suffix(Double.POSITIVE_INFINITY).resolveForTest())
    }

    @Test
    fun metersRoundToWhole() {
        assertEquals("±12 m", LocationAccuracyLabel.suffix(12.4).resolveForTest())
        assertEquals("±13 m", LocationAccuracyLabel.suffix(12.5).resolveForTest())
        assertEquals("±999 m", LocationAccuracyLabel.suffix(999.4).resolveForTest())
    }

    @Test
    fun kilometersUseOneDecimal() {
        assertEquals("±1.0 km", LocationAccuracyLabel.suffix(1000.0).resolveForTest())
        assertEquals("±2.5 km", LocationAccuracyLabel.suffix(2500.0).resolveForTest())
    }

    @Test
    fun venueRowShowsAccuracyOnlyWhenKnown() {
        assertEquals(
            "📍 Diner\n12 Main St\n40.6900, -89.5800 • ±30 m",
            VenuePolicy.rowLabel("Diner", "12 Main St", 40.69, -89.58, accuracyMeters = 30.0).resolveForTest(),
        )
        assertEquals(
            "📍 Diner\n12 Main St\n40.6900, -89.5800",
            VenuePolicy.rowLabel("Diner", "12 Main St", 40.69, -89.58).resolveForTest(),
        )
    }
}
