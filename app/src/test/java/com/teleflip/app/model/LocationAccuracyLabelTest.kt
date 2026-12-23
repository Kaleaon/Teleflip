package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocationAccuracyLabelTest {
    @Test
    fun unknownAccuracyHasNoSuffix() {
        assertNull(LocationAccuracyLabel.suffix(0.0))
        assertNull(LocationAccuracyLabel.suffix(-5.0))
        assertNull(LocationAccuracyLabel.suffix(Double.NaN))
        assertNull(LocationAccuracyLabel.suffix(Double.POSITIVE_INFINITY))
    }

    @Test
    fun metersRoundToWhole() {
        assertEquals("±12 m", LocationAccuracyLabel.suffix(12.4))
        assertEquals("±13 m", LocationAccuracyLabel.suffix(12.5))
        assertEquals("±999 m", LocationAccuracyLabel.suffix(999.4))
    }

    @Test
    fun kilometersUseOneDecimal() {
        assertEquals("±1.0 km", LocationAccuracyLabel.suffix(1000.0))
        assertEquals("±2.5 km", LocationAccuracyLabel.suffix(2500.0))
    }

    @Test
    fun venueRowShowsAccuracyOnlyWhenKnown() {
        assertEquals(
            "📍 Diner\n12 Main St\n40.6900, -89.5800 • ±30 m",
            VenuePolicy.rowLabel("Diner", "12 Main St", 40.69, -89.58, accuracyMeters = 30.0),
        )
        assertEquals(
            "📍 Diner\n12 Main St\n40.6900, -89.5800",
            VenuePolicy.rowLabel("Diner", "12 Main St", 40.69, -89.58),
        )
    }
}
