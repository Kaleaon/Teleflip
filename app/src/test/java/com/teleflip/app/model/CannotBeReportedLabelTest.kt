package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CannotBeReportedLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(CannotBeReportedLabel.metaSuffix(false).resolveForTest())
        assertNull(CannotBeReportedLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · cannot be reported",
            CannotBeReportedLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "cannot be reported",
            CannotBeReportedLabel.contentDescription(true).resolveForTest(),
        )
    }
}
