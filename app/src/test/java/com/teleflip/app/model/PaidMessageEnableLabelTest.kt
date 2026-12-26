package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaidMessageEnableLabelTest {
    @Test
    fun canEnableShowsSuffixAndSpokenForm() {
        assertEquals(" \u00b7 can enable paid messages", PaidMessageEnableLabel.metaSuffix(true).resolveForTest())
        assertEquals("you can enable paid messages", PaidMessageEnableLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun cannotEnableRendersNothing() {
        assertNull(PaidMessageEnableLabel.metaSuffix(false).resolveForTest())
        assertNull(PaidMessageEnableLabel.contentDescription(false).resolveForTest())
    }
}
