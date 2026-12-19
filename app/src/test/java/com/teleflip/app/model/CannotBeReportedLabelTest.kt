package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CannotBeReportedLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(CannotBeReportedLabel.metaSuffix(false))
        assertNull(CannotBeReportedLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · cannot be reported",
            CannotBeReportedLabel.metaSuffix(true),
        )
        assertEquals(
            "cannot be reported",
            CannotBeReportedLabel.contentDescription(true),
        )
    }
}
