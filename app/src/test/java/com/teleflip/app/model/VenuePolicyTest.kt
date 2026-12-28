package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class VenuePolicyTest {
    @Test
    fun `title and address are trimmed and capped`() {
        assertEquals("Joe's Diner", VenuePolicy.cleanTitle("  Joe's Diner  "))
        assertEquals("12 Main St", VenuePolicy.cleanAddress(" 12 Main St "))
        assertEquals(
            VenuePolicy.MAX_TITLE_LENGTH,
            VenuePolicy.cleanTitle("x".repeat(500)).length,
        )
        assertEquals(
            VenuePolicy.MAX_ADDRESS_LENGTH,
            VenuePolicy.cleanAddress("y".repeat(500)).length,
        )
    }

    @Test
    fun `a named venue at a real position can be sent`() {
        assertNull(VenuePolicy.sendError("Joe's Diner", 40.69, -89.58))
        assertNull(VenuePolicy.sendError("North Pole", 90.0, 180.0))
    }

    @Test
    fun `blank names and missing positions are refused plainly`() {
        assertNotNull(VenuePolicy.sendError("", 40.69, -89.58))
        assertNotNull(VenuePolicy.sendError("   ", 40.69, -89.58))
        assertNotNull(VenuePolicy.sendError("Diner", 0.0, 0.0))
        assertNotNull(VenuePolicy.sendError("Diner", 91.0, 0.0))
        assertNotNull(VenuePolicy.sendError("Diner", 40.0, -181.0))
    }

    @Test
    fun `labels name the place and keep the address`() {
        assertEquals(
            "📍 Joe's Diner\n12 Main St",
            VenuePolicy.label("Joe's Diner", "12 Main St"),
        )
        assertEquals("📍 Joe's Diner", VenuePolicy.label("Joe's Diner", ""))
        assertEquals("📍 12 Main St", VenuePolicy.label("", "12 Main St"))
        assertEquals("📍 [Venue]", VenuePolicy.label("", ""))
    }

    @Test
    fun `row labels carry the coordinates`() {
        assertEquals(
            "📍 Diner\n12 Main St\n40.6900, -89.5800",
            VenuePolicy.rowLabel("Diner", "12 Main St", 40.69, -89.58).resolveForTest(),
        )
    }

    @Test
    fun `labels carry the provider category when present`() {
        assertEquals(
            "📍 Joe's Diner (restaurant)\n12 Main St",
            VenuePolicy.label("Joe's Diner", "12 Main St", "restaurant"),
        )
        assertEquals(
            "📍 12 Main St (cafe)",
            VenuePolicy.label("", "12 Main St", "cafe"),
        )
        assertEquals("📍 [Venue] (park)", VenuePolicy.label("", "", "park"))
        assertEquals(
            "📍 Diner\n12 Main St",
            VenuePolicy.label("Diner", "12 Main St", "  "),
        )
        assertEquals("fast food", VenuePolicy.cleanType("  fast\n food "))
        assertEquals(
            VenuePolicy.MAX_TYPE_LENGTH,
            VenuePolicy.cleanType("z".repeat(500)).length,
        )
        assertEquals(
            "📍 Diner (restaurant)\n12 Main St\n40.6900, -89.5800",
            VenuePolicy.rowLabel("Diner", "12 Main St", 40.69, -89.58, type = "restaurant").resolveForTest(),
        )
    }

    @Test
    fun `labels trim what other clients sent`() {
        assertEquals(
            "📍 Diner\n12 Main St",
            VenuePolicy.label("  Diner ", " 12 Main St  "),
        )
    }
}
