package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CannotBeCalledLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(CannotBeCalledLabel.metaSuffix(false))
        assertNull(CannotBeCalledLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · cannot be called",
            CannotBeCalledLabel.metaSuffix(true),
        )
        assertEquals(
            "they cannot be called",
            CannotBeCalledLabel.contentDescription(true),
        )
    }
}
