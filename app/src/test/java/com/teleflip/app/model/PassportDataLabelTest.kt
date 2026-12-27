package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PassportDataLabelTest {
    @Test
    fun savedPassportDataShowsHeaderLine() {
        assertEquals(
            "Passport data: Saved",
            PassportDataLabel.headerLine(true).resolveForTest(),
        )
    }

    @Test
    fun noPassportDataRendersNothing() {
        assertNull(PassportDataLabel.headerLine(false).resolveForTest())
    }
}
