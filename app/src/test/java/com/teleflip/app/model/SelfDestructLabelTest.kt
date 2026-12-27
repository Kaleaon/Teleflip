package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SelfDestructLabelTest {
    @Test
    fun noCountdownRendersNothing() {
        assertNull(SelfDestructLabel.metaSuffix(0.0).resolveForTest())
        assertNull(SelfDestructLabel.contentDescription(0.0).resolveForTest())
        assertNull(SelfDestructLabel.metaSuffix(-5.0).resolveForTest())
        assertNull(SelfDestructLabel.metaSuffix(Double.NaN).resolveForTest())
    }

    @Test
    fun secondsLeftAreNamed() {
        assertEquals(
            " · self-destructs in 12 seconds",
            SelfDestructLabel.metaSuffix(12.0).resolveForTest(),
        )
        assertEquals(
            "self-destructs in 1 second",
            SelfDestructLabel.contentDescription(0.4).resolveForTest(),
        )
    }

    @Test
    fun largerUnitsRoundUp() {
        assertEquals(
            " · self-destructs in 2 minutes",
            SelfDestructLabel.metaSuffix(61.0).resolveForTest(),
        )
        assertEquals(
            " · self-destructs in 1 hour",
            SelfDestructLabel.metaSuffix(3600.0).resolveForTest(),
        )
    }
}
