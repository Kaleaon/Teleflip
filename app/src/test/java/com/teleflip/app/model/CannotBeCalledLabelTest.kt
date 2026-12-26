package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CannotBeCalledLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(CannotBeCalledLabel.metaSuffix(false).resolveForTest())
        assertNull(CannotBeCalledLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · cannot be called",
            CannotBeCalledLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "they cannot be called",
            CannotBeCalledLabel.contentDescription(true).resolveForTest(),
        )
    }
}
