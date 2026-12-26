package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PreviewHiddenLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(PreviewHiddenLabel.metaSuffix(false).resolveForTest())
        assertNull(PreviewHiddenLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun hiddenRendersSuffixAndSpokenForm() {
        assertEquals(
            " · preview hidden",
            PreviewHiddenLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "notification previews are hidden",
            PreviewHiddenLabel.contentDescription(true).resolveForTest(),
        )
    }
}
