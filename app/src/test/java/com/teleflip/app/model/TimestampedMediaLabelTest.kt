package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TimestampedMediaLabelTest {
    @Test
    fun noTimestampedMediaRendersNothing() {
        assertNull(TimestampedMediaLabel.metaSuffix(false))
        assertNull(TimestampedMediaLabel.contentDescription(false))
    }

    @Test
    fun timestampedMediaRendersMetaAndSpokenForm() {
        assertEquals(
            " · timestamp links",
            TimestampedMediaLabel.metaSuffix(true),
        )
        assertEquals(
            "timestamp links point to this message's media",
            TimestampedMediaLabel.contentDescription(true),
        )
    }
}
