package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessLocationLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(BusinessLocationLabel.metaSuffix(false))
        assertNull(BusinessLocationLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · business location",
            BusinessLocationLabel.metaSuffix(true),
        )
        assertEquals(
            "business location",
            BusinessLocationLabel.contentDescription(true),
        )
    }

    @Test
    fun statePacksAddressAndPinPresence() {
        assertEquals(0, BusinessLocationLabel.stateOf(false, true, true))
        assertEquals(1, BusinessLocationLabel.stateOf(true, false, false))
        assertEquals(2, BusinessLocationLabel.stateOf(true, true, false))
        assertEquals(3, BusinessLocationLabel.stateOf(true, false, true))
        assertEquals(4, BusinessLocationLabel.stateOf(true, true, true))
        assertEquals(0, BusinessLocationLabel.detailCodeOf(0))
        assertEquals(0, BusinessLocationLabel.detailCodeOf(1))
        assertEquals(1, BusinessLocationLabel.detailCodeOf(2))
        assertEquals(2, BusinessLocationLabel.detailCodeOf(3))
        assertEquals(3, BusinessLocationLabel.detailCodeOf(4))
        assertEquals(0, BusinessLocationLabel.stateOfDetail(false, 3))
        assertEquals(1, BusinessLocationLabel.stateOfDetail(true, 0))
        assertEquals(4, BusinessLocationLabel.stateOfDetail(true, 3))
        assertEquals(1, BusinessLocationLabel.stateOfDetail(true, 9))
    }

    @Test
    fun detailRendersSuffixAndSpokenForm() {
        assertNull(BusinessLocationLabel.detailMetaSuffix(0))
        assertNull(BusinessLocationLabel.detailContentDescription(0))
        assertEquals(" \u00b7 business address published", BusinessLocationLabel.detailMetaSuffix(1))
        assertEquals(" \u00b7 business map pin published", BusinessLocationLabel.detailMetaSuffix(2))
        assertEquals(" \u00b7 business address and map pin published", BusinessLocationLabel.detailMetaSuffix(3))
        assertEquals("business address published", BusinessLocationLabel.detailContentDescription(1))
        assertEquals("business map pin published", BusinessLocationLabel.detailContentDescription(2))
        assertEquals("business address and map pin published", BusinessLocationLabel.detailContentDescription(3))
    }
}
