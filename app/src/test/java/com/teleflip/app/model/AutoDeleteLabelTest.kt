package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoDeleteLabelTest {
    @Test
    fun noTimerRendersNothing() {
        assertNull(AutoDeleteLabel.metaSuffix(0.0).resolveForTest())
        assertNull(AutoDeleteLabel.contentDescription(0.0).resolveForTest())
        assertNull(AutoDeleteLabel.metaSuffix(-5.0).resolveForTest())
        assertNull(AutoDeleteLabel.metaSuffix(Double.NaN).resolveForTest())
    }

    @Test
    fun secondsAndMinutes() {
        assertEquals(" · deletes in 1 second", AutoDeleteLabel.metaSuffix(0.4).resolveForTest())
        assertEquals(" · deletes in 45 seconds", AutoDeleteLabel.metaSuffix(45.0).resolveForTest())
        assertEquals(" · deletes in 1 minute", AutoDeleteLabel.metaSuffix(60.0).resolveForTest())
        assertEquals(" · deletes in 2 minutes", AutoDeleteLabel.metaSuffix(61.0).resolveForTest())
    }

    @Test
    fun hoursDaysAndWeeks() {
        assertEquals(" · deletes in 1 hour", AutoDeleteLabel.metaSuffix(3600.0).resolveForTest())
        assertEquals(" · deletes in 2 days", AutoDeleteLabel.metaSuffix(172800.0).resolveForTest())
        assertEquals(
            "auto-deletes in 1 week",
            AutoDeleteLabel.contentDescription(604800.0).resolveForTest(),
        )
        assertEquals(
            "auto-deletes in 4 weeks",
            AutoDeleteLabel.contentDescription(2419200.0).resolveForTest(),
        )
    }
}
